package xyz.sam1112220.silvra.remote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import xyz.sam1112220.silvra.core.Http
import xyz.sam1112220.silvra.core.Silvra
import xyz.sam1112220.silvra.core.player.StreamProxy
import xyz.sam1112220.silvra.core.remote.RemoteItem
import xyz.sam1112220.silvra.core.remote.Rpc
import xyz.sam1112220.silvra.core.remote.RpcException
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * A Silvra TV (Legacy or modern) the phone knows about. Saved TVs carry their pairing [token], an optional name the
 * user gave them ([customName]) and when they were last controlled ([lastUsedAt], for the "已配对设备" order).
 */
data class TvDevice(
    val id: String, val name: String, val host: String, val port: Int, val app: String = "", val version: String = "", val token: String? = null,
    val customName: String? = null, val lastUsedAt: Long = 0,
) {
    val base get() = "http://$host:$port"

    /** The user's own name for this TV, else the name the TV reports, else its address. */
    val displayName: String get() = customName?.takeIf { it.isNotBlank() } ?: name.ifBlank { host }

    fun toJson() = JSONObject().put("id", id).put("name", name).put("host", host).put("port", port).put("app", app).put("version", version)
        .put("token", token ?: "").put("customName", customName ?: "").put("lastUsedAt", lastUsedAt)

    companion object {
        fun fromJson(o: JSONObject) = TvDevice(o.getString("id"), o.optString("name"), o.getString("host"), o.optInt("port", Silvra.REMOTE_DEFAULT_PORT),
            o.optString("app"), o.optString("version"), o.optString("token").ifEmpty { null },
            o.optString("customName").ifEmpty { null }, o.optLong("lastUsedAt", 0))
    }
}

/** Outcome of connecting to a saved TV. */
sealed interface ConnectResult {
    data class Connected(val device: TvDevice) : ConnectResult
    /** Reachable, but this phone is not (or no longer) paired: run the code flow. */
    data class NeedsPairing(val device: TvDevice) : ConnectResult
    /** Nothing answered at the saved address (TV off, app closed, remote disabled, or a new IP not seen yet). */
    data class Unreachable(val device: TvDevice) : ConnectResult
    /** The saved address now answers as a different TV. */
    data class OtherTv(val device: TvDevice, val other: String) : ConnectResult
}

/** Live state of the connected TV, kept in sync by WebSocket notifications (or polling as fallback). */
data class NowPlaying(
    val active: Boolean = false, val title: String = "", val label: String? = null, val poster: String? = null,
    val time: Long = 0, val total: Long = 0, val playing: Boolean = false, val position: Int = -1, val queueLength: Int = 0,
    val audio: List<Pair<Int, String>> = emptyList(), val currentAudio: Int = -1,
    val subtitles: List<Pair<Int, String>> = emptyList(), val currentSubtitle: Int = -1, val subtitlesOn: Boolean = false,
    val volume: Int = -1, val muted: Boolean = false,
)

/**
 * Kore-style remote control client (PROTOCOL.md §2): mDNS discovery, manual IP/port, pairing, JSON-RPC over HTTP for
 * commands and a WebSocket for live state. All network calls run off the main thread.
 */
object TvRemote {
    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, t ->
        android.util.Log.e("TvRemote", "remote task failed", t)
    })
    private val main = Handler(Looper.getMainLooper())
    private val ids = AtomicInteger(1)
    private val JSON = "application/json; charset=utf-8".toMediaType()

    /** Paired / saved TVs (persisted), most recently used first. */
    val devices = MutableStateFlow<List<TvDevice>>(emptyList())
    val discovered = MutableStateFlow<List<TvDevice>>(emptyList())
    /** The TV being controlled in this app session; memory only, so every launch starts at device selection. */
    val current = MutableStateFlow<TvDevice?>(null)
    private val _now = MutableStateFlow(NowPlaying())
    val now: StateFlow<NowPlaying> = _now
    val connected = MutableStateFlow(false)

    private var socket: WebSocket? = null
    private var reconnectDelay = 1000L
    private var nsd: NsdManager? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private var multicast: WifiManager.MulticastLock? = null
    private val resolveQueue = ConcurrentLinkedQueue<NsdServiceInfo>()
    @Volatile private var resolving = false
    private val lanProxy by lazy { StreamProxy(Http.client(), "Silvra", lan = true) }

    /** Loads the saved TVs. Nothing is connected: the active TV is chosen anew in every app session. */
    fun init(c: Context) {
        app = c.applicationContext
        devices.value = load()
    }

    private const val SCHEMA = 2
    private fun prefs() = app.getSharedPreferences("tvs", Context.MODE_PRIVATE)

    private fun parse(text: String?): List<TvDevice> = try {
        val a = JSONArray(text ?: "[]")
        (0 until a.length()).mapNotNull { i -> try { TvDevice.fromJson(a.getJSONObject(i)) } catch (t: Throwable) { null } }
    } catch (t: Throwable) { emptyList() }

    /**
     * Saved TVs, migrating schema 1 (a list without lastUsedAt plus one "last device" id that was reconnected at every
     * launch): the last device becomes the most recent entry, the others keep their order behind it.
     */
    private fun load(): List<TvDevice> {
        val p = prefs()
        var list = parse(p.getString("list", "[]")).distinctBy { it.id }
        if (p.getInt("schema", 1) < SCHEMA) {
            val last = try { xyz.sam1112220.silvra.data.Prefs.lastDeviceId } catch (t: Throwable) { "" }
            val now = System.currentTimeMillis()
            list = list.mapIndexed { i, d ->
                if (d.lastUsedAt > 0) d else d.copy(lastUsedAt = if (d.id == last) now else now - (list.size - i) * 1000L)
            }
            p.edit().putString("list", toJson(list)).putInt("schema", SCHEMA).apply()
            try { xyz.sam1112220.silvra.data.Prefs.lastDeviceId = "" } catch (t: Throwable) { }
        }
        return sorted(list)
    }

    private fun sorted(list: List<TvDevice>) = list.sortedByDescending { it.lastUsedAt }

    private fun toJson(list: List<TvDevice>) = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

    @Synchronized
    private fun store(list: List<TvDevice>) {
        val s = sorted(list)
        devices.value = s
        prefs().edit().putString("list", toJson(s)).putInt("schema", SCHEMA).apply()
    }

    /**
     * Adds or updates a saved TV in place: same id, or the same address and name (the TV app was reinstalled and got a
     * new id). Keeps the user's name for it and the newest lastUsedAt; never creates a duplicate.
     */
    @Synchronized
    fun save(d: TvDevice): TvDevice {
        val old = devices.value.filter { it.id == d.id || (it.host == d.host && it.port == d.port && it.name == d.name) }
        val keep = old.firstOrNull { it.id == d.id } ?: old.firstOrNull()
        val merged = d.copy(
            customName = d.customName ?: keep?.customName,
            lastUsedAt = maxOf(d.lastUsedAt, keep?.lastUsedAt ?: 0),
            token = d.token ?: keep?.token?.takeIf { keep.id == d.id },
        )
        store(devices.value.filter { it !in old } + merged)
        return merged
    }

    /** Unpairs: removes the saved TV (and disconnects if it is the active one). */
    fun forget(d: TvDevice) {
        store(devices.value.filter { it.id != d.id })
        if (current.value?.id == d.id) disconnect()
    }

    /** Renames a saved TV; an empty name goes back to the TV's own name. */
    fun rename(d: TvDevice, name: String) {
        val saved = devices.value.firstOrNull { it.id == d.id } ?: return
        val updated = saved.copy(customName = name.trim().ifEmpty { null })
        store(devices.value.map { if (it.id == d.id) updated else it })
        if (current.value?.id == d.id) current.value = updated
    }

    /**
     * Connects to a saved TV (IO): checks that it answers, follows it to a new address when discovery has seen it
     * there, makes sure it is the same TV, and that the pairing is still valid. On success it becomes the active TV.
     */
    suspend fun connect(d: TvDevice): ConnectResult = kotlinx.coroutines.withContext(Dispatchers.IO) {
        var target = d
        var info = probe(target)
        if (info == null) {
            discovered.value.firstOrNull { it.id == d.id && (it.host != d.host || it.port != d.port) }?.let { moved ->
                target = d.copy(host = moved.host, port = moved.port)
                info = probe(target)
            }
        }
        val i = info ?: return@withContext ConnectResult.Unreachable(d)
        val id = i.optString("deviceId")
        if (id.isNotEmpty() && id != d.id) return@withContext ConnectResult.OtherTv(d, i.optString("deviceName", target.host))
        target = target.copy(name = i.optString("deviceName", target.name).ifEmpty { target.name }, app = i.optString("app", target.app),
            version = i.optString("version", target.version))
        if (target.token == null) return@withContext ConnectResult.NeedsPairing(target)
        try {
            call(target, "Application.GetProperties", JSONObject().put("properties", JSONArray().put("volume")), readTimeoutSec = 5)
        } catch (e: RpcException) {
            if (e.code == Rpc.NOT_PAIRED) return@withContext ConnectResult.NeedsPairing(target.copy(token = null))
        } catch (t: Throwable) {
            return@withContext ConnectResult.Unreachable(d)
        }
        val saved = save(target.copy(lastUsedAt = System.currentTimeMillis()))
        kotlinx.coroutines.withContext(Dispatchers.Main) { select(saved) }
        ConnectResult.Connected(saved)
    }

    /** Silvra.GetInfo of whatever answers at the address, or null (short timeouts: a TV that is off must not freeze). */
    private fun probe(d: TvDevice): JSONObject? = try {
        if (call(d, "JSONRPC.Ping", JSONObject(), readTimeoutSec = 4) != "pong") null
        else call(d, "Silvra.GetInfo", JSONObject(), readTimeoutSec = 4) as? JSONObject
    } catch (t: Throwable) {
        null
    }

    val clientId: String get() = prefs().getString("client_id", null) ?: UUID.randomUUID().toString().also { prefs().edit().putString("client_id", it).apply() }

    // ------------------------------------------------------------------ discovery (mDNS / ZeroConf)

    fun startDiscovery() {
        stopDiscovery()
        try {
            val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
            multicast = wifi.createMulticastLock("silvra-discovery").apply { setReferenceCounted(false); acquire() }
            val m = app.getSystemService(Context.NSD_SERVICE) as NsdManager
            nsd = m
            discovered.value = emptyList()
            discovery = object : NsdManager.DiscoveryListener {
                override fun onStartDiscoveryFailed(t: String?, e: Int) = Unit
                override fun onStopDiscoveryFailed(t: String?, e: Int) = Unit
                override fun onDiscoveryStarted(t: String?) = Unit
                override fun onDiscoveryStopped(t: String?) = Unit
                override fun onServiceFound(info: NsdServiceInfo) { resolveQueue.add(info); nextResolve() }
                override fun onServiceLost(info: NsdServiceInfo) { discovered.value = discovered.value.filter { it.name != info.serviceName } }
            }.also { m.discoverServices(Silvra.REMOTE_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, it) }
        } catch (t: Throwable) { }
    }

    /** Android resolves one service at a time. */
    private fun nextResolve() {
        if (resolving) return
        val info = resolveQueue.poll() ?: return
        resolving = true
        try {
            @Suppress("DEPRECATION")
            nsd?.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(i: NsdServiceInfo?, e: Int) { resolving = false; nextResolve() }
                override fun onServiceResolved(i: NsdServiceInfo) {
                    resolving = false
                    @Suppress("DEPRECATION") val host = i.host?.hostAddress
                    if (host != null) scope.launch { identify(host, i.port, i.serviceName) }
                    nextResolve()
                }
            })
        } catch (t: Throwable) { resolving = false }
    }

    /** Asks Silvra.GetInfo (the authoritative identity; TXT records are only a hint). */
    private fun identify(host: String, port: Int, name: String) {
        try {
            val info = call(TvDevice("", name, host, port), "Silvra.GetInfo", JSONObject()) as JSONObject
            val id = info.getString("deviceId")
            val known = devices.value.firstOrNull { it.id == id }
            val d = TvDevice(id, info.optString("deviceName", name), host, port, info.optString("app"), info.optString("version"), known?.token,
                known?.customName, known?.lastUsedAt ?: 0)
            // A saved TV seen at a new address: update it in place (keeps its token, name and order).
            if (known != null && (known.host != host || known.port != port)) save(d)
            discovered.value = discovered.value.filter { it.id != id } + d
        } catch (t: Throwable) { }
    }

    fun stopDiscovery() {
        try { discovery?.let { nsd?.stopServiceDiscovery(it) } } catch (t: Throwable) { }
        discovery = null
        try { multicast?.release() } catch (t: Throwable) { }
        multicast = null
    }

    /** Manual entry: tests the address and returns the TV, or throws a friendly error. */
    fun test(host: String, port: Int): TvDevice {
        val probe = TvDevice("", host, host.trim(), port)
        if (call(probe, "JSONRPC.Ping", JSONObject()) != "pong") throw java.io.IOException("Not a Silvra TV")
        val info = call(probe, "Silvra.GetInfo", JSONObject()) as JSONObject
        val id = info.getString("deviceId")
        val known = devices.value.firstOrNull { it.id == id }
        return TvDevice(id, info.optString("deviceName", host), host.trim(), port, info.optString("app"), info.optString("version"), known?.token,
            known?.customName, known?.lastUsedAt ?: 0)
    }

    // ------------------------------------------------------------------ pairing and connection

    /** Starts pairing; the TV shows a 6-digit code. */
    fun requestCode(d: TvDevice) {
        val r = call(d, "Silvra.Pair", JSONObject().put("clientId", clientId).put("clientName", Build.MODEL ?: "Phone")) as JSONObject
        if (r.optString("status") == "paired") return
    }

    fun pair(d: TvDevice, code: String): TvDevice {
        val r = call(d, "Silvra.Pair", JSONObject().put("clientId", clientId).put("clientName", Build.MODEL ?: "Phone").put("code", code.trim())) as JSONObject
        // Re-pairing a known TV updates its entry (address, token, lastUsedAt) instead of adding a second one.
        return save(d.copy(token = r.getString("token"), lastUsedAt = System.currentTimeMillis()))
    }

    /** Makes [d] the active TV for this session (memory only) and opens its live-state socket. */
    fun select(d: TvDevice) {
        disconnect()
        current.value = d
        if (d.token != null) openSocket(d)
    }

    fun disconnect() {
        socket?.close(1000, "bye")
        socket = null
        connected.value = false
        current.value = null
        _now.value = NowPlaying()
    }

    private fun openSocket(d: TvDevice) {
        val req = Request.Builder().url("ws://${d.host}:${d.port}${Silvra.REMOTE_WS_PATH}").build()
        val client = Http.client().newBuilder().pingInterval(15, TimeUnit.SECONDS).build()
        socket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                ws.send(JSONObject().put("jsonrpc", "2.0").put("id", ids.getAndIncrement()).put("method", "Silvra.Auth").put("params", JSONObject().put("token", d.token)).toString())
                connected.value = true
                reconnectDelay = 1000
                scope.launch { refreshState() }
            }
            override fun onMessage(ws: WebSocket, text: String) {
                val o = try { JSONObject(text) } catch (t: Throwable) { return }
                val method = o.optString("method")
                if (method.isEmpty()) return
                val data = o.optJSONObject("params")?.optJSONObject("data") ?: JSONObject()
                when (method) {
                    "Silvra.OnProgress" -> _now.value = _now.value.copy(active = true, time = Rpc.timeToMs(data.optJSONObject("time") ?: JSONObject()),
                        total = Rpc.timeToMs(data.optJSONObject("totaltime") ?: JSONObject()), playing = data.optInt("speed") == 1, position = data.optInt("position", _now.value.position))
                    "Player.OnPause" -> _now.value = _now.value.copy(playing = false)
                    "Player.OnResume" -> _now.value = _now.value.copy(playing = true)
                    "Player.OnStop" -> _now.value = NowPlaying(volume = _now.value.volume, muted = _now.value.muted)
                    "Application.OnVolumeChanged" -> _now.value = _now.value.copy(volume = data.optInt("volume", -1), muted = data.optBoolean("muted"))
                    else -> scope.launch { refreshState() }     // OnPlay, OnAVChange, OnSeek, OnPropertyChanged
                }
            }
            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) = retry(d)
            override fun onClosed(ws: WebSocket, code: Int, reason: String) { if (code != 1000) retry(d) }
        })
    }

    private fun retry(d: TvDevice) {
        connected.value = false
        if (current.value?.id != d.id) return
        main.postDelayed({ if (current.value?.id == d.id && !connected.value) openSocket(d) }, reconnectDelay)
        reconnectDelay = minOf(10_000, reconnectDelay * 2)
    }

    /** Reads the full player state (item, time, tracks, volume). */
    fun refreshState() {
        val d = current.value ?: return
        try {
            val players = call(d, "Player.GetActivePlayers", JSONObject()) as JSONArray
            val app = call(d, "Application.GetProperties", JSONObject().put("properties", JSONArray(listOf("volume", "muted")))) as JSONObject
            if (players.length() == 0) { _now.value = NowPlaying(volume = app.optInt("volume", -1), muted = app.optBoolean("muted")); return }
            val item = (call(d, "Player.GetItem", JSONObject().put("playerid", 1)) as JSONObject).getJSONObject("item")
            val p = call(d, "Player.GetProperties", JSONObject().put("playerid", 1).put("properties", JSONArray(listOf("time", "totaltime", "speed",
                "position", "audiostreams", "currentaudiostream", "subtitles", "currentsubtitle", "subtitleenabled")))) as JSONObject
            fun tracks(k: String) = p.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getJSONObject(it).let { t -> t.optInt("index") to t.optString("name") } } }.orEmpty()
            val s = item.optJSONObject("silvra")
            _now.value = NowPlaying(true, item.optString("title"), s?.optString("episodeLabel")?.takeIf { it.isNotEmpty() && it != "null" },
                item.optJSONObject("art")?.optString("poster")?.ifEmpty { null }, Rpc.timeToMs(p.optJSONObject("time") ?: JSONObject()),
                Rpc.timeToMs(p.optJSONObject("totaltime") ?: JSONObject()), p.optInt("speed") == 1, p.optInt("position", -1), s?.optInt("queueLength") ?: 0,
                tracks("audiostreams"), p.optJSONObject("currentaudiostream")?.optInt("index", -1) ?: -1,
                tracks("subtitles"), p.optJSONObject("currentsubtitle")?.optInt("index", -1) ?: -1, p.optBoolean("subtitleenabled"),
                app.optInt("volume", -1), app.optBoolean("muted"))
        } catch (t: Throwable) { }
    }

    // ------------------------------------------------------------------ commands

    /** One JSON-RPC call over HTTP. Errors come back as [RpcException] with the protocol code. */
    fun call(d: TvDevice, method: String, params: JSONObject, readTimeoutSec: Long = 25): Any? {
        val body = JSONObject().put("jsonrpc", "2.0").put("id", ids.getAndIncrement()).put("method", method).put("params", params).toString()
        val b = Request.Builder().url(d.base + Silvra.REMOTE_HTTP_PATH).post(body.toRequestBody(JSON))
        d.token?.let { b.header("Authorization", "Bearer $it") }
        val client = Http.client().newBuilder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(readTimeoutSec, TimeUnit.SECONDS).build()
        client.newCall(b.build()).execute().use { r ->
            val o = JSONObject(r.body?.string() ?: throw java.io.IOException("empty answer"))
            o.optJSONObject("error")?.let { throw RpcException(it.optInt("code"), it.optString("message")) }
            return o.opt("result")
        }
    }

    /** Fire-and-forget command on the current TV; failures go to {@code onError}. */
    fun send(method: String, params: JSONObject = JSONObject(), onError: (Throwable) -> Unit = {}) {
        val d = current.value ?: return
        scope.launch {
            try {
                call(d, method, params)
                if (method.startsWith("Player.") || method.startsWith("Application.")) refreshState()
            } catch (t: Throwable) { main.post { onError(t) } }
        }
    }

    /**
     * Input.SendText (PROTOCOL.md §2.6): writes [text] into the text field that has focus on the TV, which commits and
     * saves it. Returns whether the TV field saved it; throws [RpcException] (-32010 when no field has focus).
     */
    suspend fun sendText(text: String): Boolean = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val d = current.value ?: throw java.io.IOException("No TV selected")
        val r = call(d, "Input.SendText", JSONObject().put("text", text).put("done", true), readTimeoutSec = 10)
        (r as? JSONObject)?.optBoolean("saved") ?: false
    }

    /** Player.Open with a queue (PROTOCOL.md §2.6). */
    fun open(queue: List<RemoteItem>, position: Int, resumeMs: Long) {
        val d = current.value ?: throw IllegalStateException("No TV selected")
        val params = JSONObject().put("item", JSONObject().put("queue", JSONArray().apply { queue.forEach { put(it.toJson()) } }).put("position", position))
            .put("options", JSONObject().put("resume", if (resumeMs > 0) resumeMs else true))
        call(d, "Player.Open", params)
    }

    /** LAN address of an SMB file streamed through this phone (for a TV that has no access to the share). */
    fun lanUrl(smbUrl: String): String {
        val ip = localIp() ?: throw java.io.IOException("No local network address")
        return lanProxy.urlFor(smbUrl, host = ip)
    }

    fun localIp(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    } catch (t: Throwable) { null }
}
