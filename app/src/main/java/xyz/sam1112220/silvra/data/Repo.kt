package xyz.sam1112220.silvra.data

import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import xyz.sam1112220.silvra.BuildConfig
import xyz.sam1112220.silvra.R
import xyz.sam1112220.silvra.core.Http
import xyz.sam1112220.silvra.core.Silvra
import xyz.sam1112220.silvra.core.config.LibraryConfig
import xyz.sam1112220.silvra.core.library.FolderScan
import xyz.sam1112220.silvra.core.library.LibraryScanner
import xyz.sam1112220.silvra.core.library.TitleParser
import xyz.sam1112220.silvra.core.meta.Tmdb
import xyz.sam1112220.silvra.core.model.MediaItem
import xyz.sam1112220.silvra.core.model.SourceConfig
import xyz.sam1112220.silvra.core.vfs.AListClient
import xyz.sam1112220.silvra.core.vfs.AListException
import xyz.sam1112220.silvra.core.vfs.AListVfs
import xyz.sam1112220.silvra.core.vfs.ErrorKind
import xyz.sam1112220.silvra.core.vfs.Errors
import xyz.sam1112220.silvra.core.vfs.Sources
import java.io.File
import java.time.Instant
import java.util.Locale

/**
 * Library sources, scanning, episode parsing, the shared silvra-library.json (generate, merge, atomic upload),
 * poster backfill and library-wide search. All network work runs on IO; failures become friendly notices.
 */
object Repo {
    data class State(val items: List<MediaItem> = emptyList(), val syncing: Boolean = false, val progress: String? = null)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 16)
    /** Non-blocking messages for the snackbar (upload failed, rate limited…). */
    val notices: SharedFlow<String> = _notices
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, t ->
        android.util.Log.e("Repo", "background task failed", t)
        _state.value = _state.value.copy(syncing = false, progress = null)
        notice(friendly(t))
    })
    private var job: Job? = null
    private lateinit var app: Context

    val userAgent get() = Http.userAgent("Silvra", BuildConfig.VERSION_NAME)

    fun init(c: Context) {
        app = c.applicationContext
        register()
        _state.value = State(MediaItem.listFromJson(cacheFile().takeIf { it.exists() }?.readText()).also { applyMeta(it) })
    }

    fun notice(text: String) { _notices.tryEmit(text) }

    private fun cacheFile() = File(app.filesDir, "library.json")
    private fun metaFile() = File(app.filesDir, "meta.json")
    private fun localConfig(id: String) = File(File(app.filesDir, "configs").apply { mkdirs() }, "$id.json")
    private fun prefs() = app.getSharedPreferences("sources", Context.MODE_PRIVATE)

    fun sources(): List<SourceConfig> = SourceConfig.listFromJson(prefs().getString("list", "[]"))

    fun saveSources(list: List<SourceConfig>) {
        // Cheap on the main thread: SMB contexts are only built when a source is first used (on IO).
        prefs().edit().putString("list", SourceConfig.listToJson(list)).apply()
        register()
    }

    fun register() = Sources.register(sources()) { alistClient(it) }

    /** AList client; a source marked "Behind Cloudflare Proxy" goes through the preferred IP (also before it is saved). */
    fun alistClient(s: SourceConfig) = AListClient(xyz.sam1112220.silvra.core.net.CloudflareIp.clientFor(s), s.alistBase(), s.user, s.password, userAgent)

    fun find(id: String) = _state.value.items.firstOrNull { it.id == id }

    /** A sentence explaining the specific cause (bad password, unknown share, timeout…). Never throws. */
    fun friendly(t: Throwable): String = try {
        when (Errors.kindOf(t)) {
            ErrorKind.NOT_FOUND -> app.getString(R.string.err_not_found)
            ErrorKind.RATE_LIMIT -> app.getString(R.string.err_rate_limit)
            ErrorKind.FORBIDDEN -> app.getString(R.string.err_forbidden)
            ErrorKind.AUTH -> app.getString(R.string.err_auth)
            ErrorKind.NETWORK -> app.getString(R.string.err_network)
            ErrorKind.EXISTS -> app.getString(R.string.err_exists)
            ErrorKind.HOST_NOT_FOUND -> app.getString(R.string.err_host_not_found)
            ErrorKind.TIMEOUT -> app.getString(R.string.err_timeout)
            ErrorKind.BAD_SHARE -> app.getString(R.string.err_bad_share)
            ErrorKind.DIALECT -> app.getString(R.string.err_dialect)
            ErrorKind.GUEST_DENIED -> app.getString(R.string.err_guest_denied)
            ErrorKind.ACCOUNT -> app.getString(R.string.err_account)
            ErrorKind.SERVER -> app.getString(R.string.err_server, Errors.detail(t))
        }
    } catch (e: Throwable) {
        t.message ?: t.javaClass.simpleName
    }

    // ------------------------------------------------------------------ sync

    /** Rescans every source, re-parses what changed, refreshes posters and re-uploads the config files. */
    fun refresh(onDone: (() -> Unit)? = null) {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = _state.value.copy(syncing = true)
            val all = ArrayList<MediaItem>()
            for (s in sources()) {
                try {
                    all += sync(s)
                } catch (t: Throwable) {
                    notice(s.name + ": " + friendly(t))
                    all += _state.value.items.filter { it.sourceId == s.id }      // keep what we had
                }
            }
            applyMeta(all)
            all.sortByDescending { it.addedAt }
            try { cacheFile().writeText(MediaItem.listToJson(all)) } catch (t: Throwable) { }
            _state.value = State(all)
            onDone?.invoke()
        }
    }

    private fun progress(text: String) { _state.value = _state.value.copy(progress = text) }

    private fun sync(s: SourceConfig): List<MediaItem> {
        val vfs = Sources.forSource(s.id) ?: return emptyList()
        val root = s.rootUrl()
        val scan = LibraryScanner(vfs, s.id, { n, name -> progress(app.getString(R.string.sync_scanning, s.name, n, name)) }).scan(root)
        val read = readServerConfig(root)
        read.config?.let { Prefs.adoptFrom(it.api) }
        val baseUpdatedAt = read.config?.updatedAt ?: ""          // build() updates the same object
        progress(app.getString(R.string.sync_parsing, s.name))
        val cfg = build(scan.folders, read.config)
        var items = cfg.apply(scan.items, root)
        backfillPosters(cfg, items, root)
        items = cfg.apply(items, root)
        if (read.tooNew) {
            notice(app.getString(R.string.config_too_new, s.name))
        } else {
            progress(app.getString(R.string.sync_uploading, s.name))
            upload(s, root, cfg, read, baseUpdatedAt)
        }
        return items
    }

    private class ServerRead(val config: LibraryConfig?, val exists: Boolean, val malformed: Boolean, val tooNew: Boolean, val bytes: ByteArray?)

    private fun readServerConfig(root: String): ServerRead {
        val url = root + Silvra.CONFIG_FILE
        return try {
            if (!Sources.exists(url)) return ServerRead(null, false, false, false, null)
            val bytes = Sources.readAll(url, Silvra.CONFIG_MAX_BYTES)
            val cfg = LibraryConfig.parse(bytes)
            val tooNew = cfg == null && try { JSONObject(String(bytes, Charsets.UTF_8)).optInt("minReaderVersion", 0) > Silvra.CONFIG_READER_VERSION } catch (t: Throwable) { false }
            ServerRead(cfg, true, cfg == null && !tooNew, tooNew, bytes)
        } catch (t: Throwable) {
            ServerRead(null, false, false, false, null)       // unreadable right now: rebuild from the scan
        }
    }

    /** Builds the new config from the scan, reusing still-valid entries (same file size) and locked ones. */
    private fun build(folders: List<FolderScan>, server: LibraryConfig?): LibraryConfig {
        val cfg = server ?: LibraryConfig()
        Prefs.toApi(cfg.api)
        val keys = folders.map { it.key }.toSet()
        cfg.folders.entries.removeIf { it.key !in keys && !it.value.locked }
        val now = Instant.now().toString()
        for (f in folders) {
            val e = cfg.folders.getOrPut(f.key) { LibraryConfig.FolderEntry(kind = f.kind, title = f.title, year = f.year) }
            if (!e.locked) {
                if (e.parsedBy != "user") e.kind = if (e.parsedBy == "ai" && e.kind != "unknown") e.kind else f.kind
                if (e.title == null) e.title = f.title
                if (e.year == 0 && f.year > 0) e.year = f.year
                e.parent = f.parentKey
                if (e.poster == null) LibraryScanner.findDirPoster(f.images, null)?.let { e.poster = it.substringAfterLast('/') }
            }
            val names = f.videos.map { it.name }
            val sizes = f.videos.associate { it.name to it.size }
            e.files.entries.removeIf { it.key !in names && !it.value.locked }
            val todo = names.filter { n -> val x = e.files[n]; x == null || (!x.locked && x.size >= 0 && sizes[n] != x.size) }
            if (todo.isEmpty()) continue
            val res = EpisodeParsing.parseFolder(f, todo)
            if (!e.locked && e.parsedBy != "user") {
                res.kind?.let { if (f.kind != "movie") e.kind = it }
                res.title?.let { e.title = it }
                if (res.year > 0) e.year = res.year
            }
            for ((n, fe) in res.files) {
                fe.size = sizes[n] ?: -1
                f.videos.firstOrNull { it.name == n }?.modified?.takeIf { it > 0 }?.let { fe.mtime = Instant.ofEpochMilli(it).toString() }
                if (fe.recognized && (e.kind == "series" || e.kind == "variety")) fe.displayTitle = e.title ?: fe.displayTitle
                e.files[n] = fe
            }
            e.parsedBy = if (res.files.values.any { it.parsedBy == "ai" }) "ai" else e.parsedBy ?: "local"
            e.updatedAt = now
        }
        cfg.updatedAt = now
        return cfg
    }

    /** Uploads the config: merged with the current server copy, atomic, non-blocking notice on failure. */
    private fun upload(s: SourceConfig, root: String, cfg: LibraryConfig, read: ServerRead, baseUpdatedAt: String) {
        val url = root + Silvra.CONFIG_FILE
        try {
            if (read.malformed && read.bytes != null) {
                // Keep the damaged file for the user before replacing it.
                try { SourceWriter.forUrl(url).write("$url.corrupt", read.bytes) } catch (t: Throwable) { }
            }
            // Another device wrote the file while we were scanning: merge its newer folders in.
            readServerConfig(root).config?.let { latest -> if (latest.updatedAt > baseUpdatedAt) cfg.mergeFrom(latest) }
            val text = cfg.toJson("Silvra", BuildConfig.VERSION_NAME, Build.MODEL ?: "Android")
            localConfig(s.id).writeText(text)
            AtomicWrite.replace(url, text.toByteArray(Charsets.UTF_8))
        } catch (t: Throwable) {
            notice(app.getString(R.string.config_upload_failed, s.name, friendly(t)))
        }
    }

    // ------------------------------------------------------------------ posters and info (poster API)

    private fun loadMeta(): JSONObject = try { JSONObject(metaFile().readText()) } catch (t: Throwable) { JSONObject() }

    private fun applyMeta(items: List<MediaItem>) {
        val meta = loadMeta()
        for (m in items) {
            val e = meta.optJSONObject(m.id) ?: continue
            if (m.hasNfo) continue
            if (m.plot == null) m.plot = e.optString("plot").ifEmpty { null }
            if (m.rating <= 0) m.rating = e.optDouble("rating", 0.0)
            if (m.genres == null) m.genres = e.optString("genres").ifEmpty { null }
            if (m.originalTitle == null) m.originalTitle = e.optString("orig").ifEmpty { null }?.takeIf { it != m.title }
        }
    }

    /**
     * For titles without artwork: find the poster with the poster API, upload it into the movie folder (sanitised
     * name) so every TV shows it read-only, and remember the TMDB id in the config. Stops on auth / rate-limit errors.
     */
    private fun backfillPosters(cfg: LibraryConfig, items: List<MediaItem>, root: String) {
        val key = Prefs.posterKey.ifEmpty { cfg.api.posterKey }
        if (key.isEmpty()) return
        val lang = Prefs.posterLanguage.ifEmpty { Tmdb.languageFor(Locale.getDefault()) }
        val tmdb = Tmdb(Http.client(), key, lang, cfg.api.posterBaseUrl, cfg.api.posterImageBaseUrl)
        val meta = loadMeta()
        var lookups = 0
        for (m in items) {
            if (lookups >= 80) break
            val needPoster = m.posterUrl == null
            val needInfo = !m.hasNfo && !meta.has(m.id)
            if (!needPoster && !needInfo) continue
            lookups++
            try {
                progress(app.getString(R.string.sync_posters, m.title))
                val match = tmdb.find(m.title, m.year, m.isSeries)
                meta.put(m.id, JSONObject().put("at", System.currentTimeMillis()))
                if (match == null) continue
                tmdb.details(match)
                meta.put(m.id, JSONObject().put("plot", match.overview ?: "").put("rating", match.rating).put("genres", match.genres ?: "")
                    .put("orig", match.originalTitle ?: "").put("tmdb", match.id))
                val key2 = LibraryConfig.relative(m.folderUrl.trimEnd('/'), root)
                val folder = key2?.let { cfg.folder(it) }
                if (folder != null && !folder.locked) { folder.tmdbId = match.id; folder.tmdbType = if (match.tv) "tv" else "movie" }
                val path = match.posterPath ?: continue
                if (!needPoster) continue
                val own = m.isSeries || folder?.kind == "movie"
                val name = if (own) "poster.jpg" else FileNames.sanitize(TitleParser.stripExtension(m.files.first().name) + "-poster.jpg")
                val url = m.folderUrl + name
                val w = SourceWriter.forUrl(url)
                if (!w.exists(url)) AtomicWrite.replace(url, tmdb.posterBytes(path))
                m.posterUrl = url
                if (own && folder != null && !folder.locked) folder.poster = name
            } catch (t: Tmdb.AuthException) {
                notice(app.getString(R.string.poster_bad_key))
                break
            } catch (t: Throwable) {
                val kind = AListException.kindOf(t)
                if (kind == AListException.Kind.RATE_LIMIT || kind == AListException.Kind.FORBIDDEN || t.message?.contains("429") == true) {
                    notice(app.getString(R.string.poster_upload_failed, friendly(t)))
                    break
                }
            }
        }
        try { metaFile().writeText(meta.toString()) } catch (t: Throwable) { }
    }

    // ------------------------------------------------------------------ search

    data class Hit(val item: MediaItem?, val fileUrl: String?, val title: String, val subtitle: String)

    /** Library-wide search over every SMB and AList library (titles, original titles, folders, file names, pinyin). */
    fun search(query: String): List<Hit> {
        val words = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return _state.value.items.filter { m ->
            val hay = m.searchText() + " " + pinyin(m.title)
            words.all { hay.contains(it) }
        }.map { Hit(it, null, it.title, listOfNotNull(it.year.takeIf { y -> y > 0 }?.toString(), Sources.config(it.sourceId)?.name).joinToString(" · ")) }
    }

    /** AList server-side search (when the server's search index is on); returns video files outside the scanned wall too. */
    fun searchAList(query: String): List<Hit> {
        val out = ArrayList<Hit>()
        for (s in sources().filter { it.type == SourceConfig.Type.ALIST }) {
            val vfs = Sources.forSource(s.id) as? AListVfs ?: continue
            try {
                val parent = "/" + SourceConfig.trimSlashes(s.folder)
                for ((path, it) in vfs.client.search(parent, query.trim())) {
                    if (it.dir || !TitleParser.isVideo(it.name)) continue
                    out += Hit(null, vfs.urlOf(path, false), TitleParser.cleanTitle(it.name), s.name + " · " + path)
                }
            } catch (t: Throwable) {
                // Search index off or not reachable: the local results still show.
            }
        }
        return out
    }

    /** First letters of the pinyin of Chinese titles ("流浪地球" → "lldq"), Android 10+. */
    private fun pinyin(s: String): String {
        if (Build.VERSION.SDK_INT < 29 || s.none { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }) return ""
        return try {
            val full = android.icu.text.Transliterator.getInstance("Han-Latin; Latin-ASCII").transliterate(s).lowercase(Locale.ROOT)
            full.replace(" ", "") + " " + full.split(' ').filter { it.isNotEmpty() }.joinToString("") { it.take(1) }
        } catch (t: Throwable) { "" }
    }
}
