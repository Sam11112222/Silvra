package xyz.sam1112220.silvra.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.draw.clip
import xyz.sam1112220.silvra.core.remote.Rpc
import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.ui.graphics.Color
import xyz.sam1112220.silvra.remote.ConnectResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.Forward30
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.Replay30
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.automirrored.outlined.VolumeDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import xyz.sam1112220.silvra.R
import xyz.sam1112220.silvra.core.Positions
import xyz.sam1112220.silvra.core.Silvra
import xyz.sam1112220.silvra.core.remote.RpcException
import xyz.sam1112220.silvra.data.Repo
import xyz.sam1112220.silvra.remote.TvDevice
import xyz.sam1112220.silvra.remote.TvRemote

/**
 * TV Remote (modelled on Kore for Kodi). Every app session starts at device selection: the saved "已配对设备"
 * (most recently used first, one tap to connect), "配对新设备" (LAN scan, IP address, 6-digit code) at any time, and
 * "切换设备" in the remote's top bar to go back here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteScreen() {
    val current by TvRemote.current.collectAsState()
    val saved by TvRemote.devices.collectAsState()
    val found by TvRemote.discovered.collectAsState()
    val connected by TvRemote.connected.collectAsState()
    var pairNew by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf<TvDevice?>(null) }
    var manualOpen by remember { mutableStateOf(false) }
    var pairing by remember { mutableStateOf<TvDevice?>(null) }
    var connecting by remember { mutableStateOf<TvDevice?>(null) }
    var failure by remember { mutableStateOf<Pair<TvDevice, String>?>(null) }
    var renaming by remember { mutableStateOf<TvDevice?>(null) }
    val scope = rememberCoroutineScope()
    val c = LocalContext.current

    DisposableEffect(Unit) {
        TvRemote.startDiscovery()
        onDispose { TvRemote.stopDiscovery() }
    }

    /** Asks the TV for a pairing code and opens the code dialog. */
    fun startPairing(d: TvDevice) {
        scope.launch {
            val err = withContext(Dispatchers.IO) { try { TvRemote.requestCode(d); null } catch (t: Throwable) { message(c, t) } }
            if (err == null) pairing = d else failure = d to err
        }
    }

    /** Connects to a saved TV; on success the remote pad opens, otherwise a clear message with next steps. */
    fun connect(d: TvDevice) {
        if (connecting != null) return
        connecting = d
        scope.launch {
            val r = try { TvRemote.connect(d) } catch (t: Throwable) { ConnectResult.Unreachable(d) }
            connecting = null
            when (r) {
                is ConnectResult.Connected -> {}
                is ConnectResult.NeedsPairing -> startPairing(r.device)
                is ConnectResult.Unreachable -> failure = d to c.getString(R.string.remote_err_offline, d.displayName, "${d.host}:${d.port}")
                is ConnectResult.OtherTv -> failure = d to c.getString(R.string.remote_err_other_tv, "${d.host}:${d.port}", r.other, d.displayName)
            }
        }
    }

    /** A TV picked from the network scan: already paired ones connect, new ones start pairing. */
    fun chooseFound(d: TvDevice) {
        pairNew = false
        val known = saved.firstOrNull { it.id == d.id }
        if (known?.token != null) connect(known.copy(host = d.host, port = d.port)) else startPairing(d)
    }

    val tv = current
    GlassScreen(ambient = true, topBar = {
        if (tv != null) {
            StyledTopBar(
                title = {
                    Column {
                        Text(tv.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(if (connected) R.string.remote_connected else R.string.remote_connecting), style = MaterialTheme.typography.bodySmall)
                    }
                },
                actions = {
                    TextButton(onClick = { TvRemote.disconnect() }) {
                        Icon(Icons.Outlined.SwapHoriz, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.remote_switch_device))
                    }
                },
            )
        } else {
            StyledTopBar(title = { Text(stringResource(R.string.remote_pick_tv)) })
        }
    }) {
        if (tv != null) Panel()
        else DeviceSelection(saved, connecting, onConnect = ::connect, onPairNew = { pairNew = true },
            onRename = { renaming = it }, onEdit = { manual = it; manualOpen = true }, onRepair = ::startPairing)
    }

    if (pairNew) PairNewSheet(saved, found, onDismiss = { pairNew = false }, onChoose = ::chooseFound,
        onManual = { pairNew = false; manual = null; manualOpen = true })
    if (manualOpen) ManualDialog(manual, onDismiss = { manualOpen = false }) { d ->
        manualOpen = false
        val known = saved.firstOrNull { it.id == d.id }
        // Same TV at a new address: keep its pairing; otherwise it is a new TV to pair.
        if (known?.token != null) connect(TvRemote.save(known.copy(host = d.host, port = d.port))) else startPairing(d)
    }
    connecting?.let { d ->
        StyledAlertDialog(onDismissRequest = {}, title = { Text(d.displayName) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(14.dp))
                    Text(stringResource(R.string.remote_connecting_dots))
                }
            },
            confirmButton = {})
    }
    failure?.let { (d, text) ->
        val isSaved = saved.any { it.id == d.id }
        StyledAlertDialog(onDismissRequest = { failure = null }, title = { Text(stringResource(R.string.remote_connect_failed_title)) },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { failure = null; if (isSaved) connect(d) else startPairing(d) }) { Text(stringResource(R.string.remote_retry)) } },
            dismissButton = {
                Row {
                    if (isSaved) TextButton(onClick = { failure = null; manual = d; manualOpen = true }) { Text(stringResource(R.string.remote_edit_address)) }
                    if (isSaved) TextButton(onClick = { failure = null; startPairing(d) }) { Text(stringResource(R.string.remote_repair)) }
                    TextButton(onClick = { failure = null }) { Text(stringResource(R.string.cancel)) }
                }
            })
    }
    renaming?.let { d ->
        var name by remember(d.id) { mutableStateOf(d.displayName) }
        StyledAlertDialog(onDismissRequest = { renaming = null }, title = { Text(stringResource(R.string.remote_rename_title)) },
            text = { Field(stringResource(R.string.remote_name), name, { name = it }, hint = d.name) },
            confirmButton = { TextButton(onClick = { TvRemote.rename(d, if (name.trim() == d.name) "" else name); renaming = null }) { Text(stringResource(R.string.remote_save)) } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(stringResource(R.string.cancel)) } })
    }
    pairing?.let { d ->
        var code by remember(d.id) { mutableStateOf("") }
        var busy by remember(d.id) { mutableStateOf(false) }
        StyledAlertDialog(onDismissRequest = { if (!busy) pairing = null }, title = { Text(stringResource(R.string.remote_pair_title)) },
            text = { Column { Text(stringResource(R.string.remote_pair_text)); Field(stringResource(R.string.remote_code), code, { code = it.filter(Char::isDigit).take(6) }, number = true) } },
            confirmButton = {
                TextButton(enabled = code.length == 6 && !busy, onClick = {
                    busy = true
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { try { TvRemote.pair(d, code) } catch (t: Throwable) { Repo.notice(message(c, t)); null } }
                        busy = false
                        if (r != null) { pairing = null; connect(r) }
                    }
                }) { Text(stringResource(R.string.remote_pair)) }
            },
            dismissButton = { TextButton(onClick = { pairing = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

fun message(c: android.content.Context, t: Throwable): String = when (t) {
    is RpcException -> castMessage(c, t)
    else -> c.getString(R.string.remote_unreachable)
}

/** Device selection: "配对新设备" and the saved TVs, most recently used first. */
@Composable
private fun DeviceSelection(
    saved: List<TvDevice>, connecting: TvDevice?, onConnect: (TvDevice) -> Unit, onPairNew: () -> Unit,
    onRename: (TvDevice) -> Unit, onEdit: (TvDevice) -> Unit, onRepair: (TvDevice) -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(LocalTopInset.current))
        if (isIos()) CapsuleButton(Icons.Outlined.Add, stringResource(R.string.remote_pair_new), Modifier.fillMaxWidth().padding(16.dp), onPairNew)
        else Button(onClick = onPairNew, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.remote_pair_new))
        }
        SectionHeader(stringResource(R.string.remote_paired_devices))
        if (saved.isEmpty()) Text(stringResource(R.string.remote_none_paired), Modifier.padding(horizontal = 16.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        saved.forEach { d ->
            SavedDeviceCard(d, busy = connecting?.id == d.id, enabled = connecting == null, onConnect = { onConnect(d) },
                onRename = { onRename(d) }, onEdit = { onEdit(d) }, onRepair = { onRepair(d) }, onForget = { TvRemote.forget(d) })
        }
        Spacer(Modifier.height(24.dp + LocalBottomInset.current))
    }
}

/** One saved TV: tap to connect, ⋮ or long-press for rename / edit address / pair again / unpair. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SavedDeviceCard(
    d: TvDevice, busy: Boolean, enabled: Boolean, onConnect: () -> Unit,
    onRename: () -> Unit, onEdit: () -> Unit, onRepair: () -> Unit, onForget: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var confirmForget by remember { mutableStateOf(false) }
    val c = LocalContext.current
    Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        // Pixel: elevated Material card. iOS: a Liquid Glass card over the ambient light.
        val card: @Composable (@Composable () -> Unit) -> Unit = { body ->
            if (isIos()) Box(Modifier.fillMaxWidth().liquidGlassSurface(RoundedCornerShape(22.dp), elevation = 6.dp)
                .combinedClickable(enabled = enabled, onClick = onConnect, onLongClick = { menu = true })) { body() }
            else ElevatedCard(Modifier.fillMaxWidth().combinedClickable(enabled = enabled, onClick = onConnect, onLongClick = { menu = true })) { body() }
        }
        card {
            ListItem(
                headlineContent = { Text(d.displayName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    Text("${d.host}:${d.port}  ·  " + if (d.lastUsedAt > 0) c.getString(R.string.remote_last_used,
                        DateUtils.getRelativeTimeSpanString(d.lastUsedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)) else c.getString(R.string.remote_never_used))
                },
                leadingContent = { Icon(Icons.Outlined.Tv, null, tint = MaterialTheme.colorScheme.primary) },
                trailingContent = {
                    if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    else IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.remote_more)) }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.remote_rename)) }, leadingIcon = { Icon(Icons.Outlined.Edit, null) }, onClick = { menu = false; onRename() })
            DropdownMenuItem(text = { Text(stringResource(R.string.remote_edit_address)) }, leadingIcon = { Icon(Icons.Outlined.Lan, null) }, onClick = { menu = false; onEdit() })
            DropdownMenuItem(text = { Text(stringResource(R.string.remote_repair)) }, leadingIcon = { Icon(Icons.Outlined.Link, null) }, onClick = { menu = false; onRepair() })
            DropdownMenuItem(text = { Text(stringResource(R.string.remote_unpair)) }, leadingIcon = { Icon(Icons.Outlined.Delete, null) }, onClick = { menu = false; confirmForget = true })
        }
    }
    if (confirmForget) StyledAlertDialog(onDismissRequest = { confirmForget = false }, title = { Text(stringResource(R.string.remote_unpair)) },
        text = { Text(stringResource(R.string.remote_unpair_text, d.displayName)) },
        confirmButton = { TextButton(onClick = { confirmForget = false; onForget() }) { Text(stringResource(R.string.remote_unpair)) } },
        dismissButton = { TextButton(onClick = { confirmForget = false }) { Text(stringResource(R.string.cancel)) } })
}

/** "配对新设备": TVs found on this network (LAN scan) and adding one by IP address. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PairNewSheet(saved: List<TvDevice>, found: List<TvDevice>, onDismiss: () -> Unit, onChoose: (TvDevice) -> Unit, onManual: () -> Unit) {
    StyledBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(stringResource(R.string.remote_pair_new), Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
            SectionHeader(stringResource(R.string.remote_found))
            if (found.isEmpty()) Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.remote_searching_hint), style = MaterialTheme.typography.bodyMedium)
            }
            found.forEach { d ->
                val paired = saved.any { it.id == d.id && it.token != null }
                ListItem(headlineContent = { Text(d.name) },
                    supportingContent = { Text("${d.host}:${d.port}" + (if (d.version.isNotEmpty()) " · ${d.version}" else "") + if (paired) " · " + stringResource(R.string.remote_already_paired) else "") },
                    leadingContent = { Icon(Icons.Outlined.Tv, null) }, modifier = Modifier.clickable { onChoose(d) })
            }
            TextButton(onClick = onManual, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                Icon(Icons.Outlined.Lan, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.remote_add_manual))
            }
        }
    }
}

/** IP address + port, tested before anything is saved; prefilled when editing a saved TV's address. */
@Composable
private fun ManualDialog(edit: TvDevice?, onDismiss: () -> Unit, onFound: (TvDevice) -> Unit) {
    var host by remember { mutableStateOf(edit?.host ?: "") }
    var port by remember { mutableStateOf((edit?.port ?: Silvra.REMOTE_DEFAULT_PORT).toString()) }
    var result by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val c = LocalContext.current
    StyledAlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(if (edit != null) R.string.remote_edit_address else R.string.remote_add_manual)) },
        text = {
            Column {
                Field(stringResource(R.string.remote_ip), host, { host = it }, hint = "192.168.1.30")
                Field(stringResource(R.string.remote_port), port, { port = it.filter(Char::isDigit).take(5) }, number = true)
                result?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && host.isNotBlank(), onClick = {
                busy = true
                scope.launch {
                    val d = withContext(Dispatchers.IO) { try { TvRemote.test(host, port.toIntOrNull() ?: Silvra.REMOTE_DEFAULT_PORT) } catch (t: Throwable) { result = message(c, t); null } }
                    busy = false
                    d?.let(onFound)
                }
            }) { Text(stringResource(if (busy) R.string.testing else R.string.remote_test)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun Panel() {
    val now by TvRemote.now.collectAsState()
    val c = LocalContext.current
    var scrub by remember { mutableStateOf<Float?>(null) }
    var audioMenu by remember { mutableStateOf(false) }
    var subMenu by remember { mutableStateOf(false) }
    var keyboard by remember { mutableStateOf(false) }
    val err: (Throwable) -> Unit = { Repo.notice(message(c, it)) }
    val ios = isIos()
    // Polling fallback while the WebSocket is down (Kore's model).
    LaunchedEffect(Unit) { while (true) { if (!TvRemote.connected.value) withContext(Dispatchers.IO) { TvRemote.refreshState() }; delay(2000) } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(LocalTopInset.current))
        Column(
            (if (ios) Modifier.fillMaxWidth().liquidGlassSurface(RoundedCornerShape(24.dp)) else Modifier.fillMaxWidth().clip(CardDefaults.shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)).padding(16.dp),
        ) {
            Text(if (now.active) now.title else stringResource(R.string.remote_idle), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 2)
            now.label?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (now.active) {
                val total = now.total.coerceAtLeast(1)
                Slider(value = scrub ?: (now.time.toFloat() / total).coerceIn(0f, 1f), onValueChange = { scrub = it },
                    onValueChangeFinished = { scrub?.let { TvRemote.send("Player.Seek", JSONObject().put("playerid", 1).put("value", JSONObject().put("percentage", it * 100.0)), err) }; scrub = null })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(Positions.format(scrub?.let { (it * total).toLong() } ?: now.time), style = MaterialTheme.typography.bodySmall)
                    Text(Positions.format(now.total), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Row(Modifier.padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            RemoteButton(Icons.Outlined.SkipPrevious, stringResource(R.string.remote_previous)) { TvRemote.send("Player.GoTo", JSONObject().put("playerid", 1).put("to", "previous"), err) }
            RemoteButton(Icons.Outlined.Replay30, stringResource(R.string.remote_back30)) { seek(-30, err) }
            RemoteButton(Icons.Outlined.Replay10, stringResource(R.string.remote_back10)) { seek(-10, err) }
            RemoteButton(if (now.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, stringResource(R.string.remote_play_pause), size = 64.dp, primary = true) {
                TvRemote.send("Player.PlayPause", JSONObject().put("playerid", 1).put("play", "toggle"), err)
            }
            RemoteButton(Icons.Outlined.Forward10, stringResource(R.string.remote_fwd10)) { seek(10, err) }
            RemoteButton(Icons.Outlined.Forward30, stringResource(R.string.remote_fwd30)) { seek(30, err) }
            RemoteButton(Icons.Outlined.SkipNext, stringResource(R.string.remote_next)) { TvRemote.send("Player.GoTo", JSONObject().put("playerid", 1).put("to", "next"), err) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            RemoteButton(Icons.Outlined.Stop, stringResource(R.string.remote_stop)) { TvRemote.send("Player.Stop", JSONObject().put("playerid", 1), err) }
            Box {
                RemoteButton(Icons.Outlined.Audiotrack, stringResource(R.string.remote_audio)) { audioMenu = true }
                DropdownMenu(audioMenu, { audioMenu = false }) {
                    if (now.audio.isEmpty()) DropdownMenuItem(text = { Text(stringResource(R.string.remote_no_tracks)) }, onClick = { audioMenu = false })
                    now.audio.forEach { (i, name) ->
                        DropdownMenuItem(text = { Text((if (i == now.currentAudio) "✓ " else "") + name) }, onClick = {
                            audioMenu = false; TvRemote.send("Player.SetAudioStream", JSONObject().put("playerid", 1).put("stream", i), err)
                        })
                    }
                }
            }
            Box {
                RemoteButton(Icons.Outlined.ClosedCaption, stringResource(R.string.remote_subtitles)) { subMenu = true }
                DropdownMenu(subMenu, { subMenu = false }) {
                    DropdownMenuItem(text = { Text((if (!now.subtitlesOn) "✓ " else "") + stringResource(R.string.off)) }, onClick = {
                        subMenu = false; TvRemote.send("Player.SetSubtitle", JSONObject().put("playerid", 1).put("subtitle", "off"), err)
                    })
                    now.subtitles.forEach { (i, name) ->
                        DropdownMenuItem(text = { Text((if (now.subtitlesOn && i == now.currentSubtitle) "✓ " else "") + name) }, onClick = {
                            subMenu = false; TvRemote.send("Player.SetSubtitle", JSONObject().put("playerid", 1).put("subtitle", i).put("enable", true), err)
                        })
                    }
                }
            }
            RemoteButton(Icons.AutoMirrored.Outlined.VolumeDown, stringResource(R.string.remote_volume_down)) { TvRemote.send("Application.SetVolume", JSONObject().put("volume", "decrement"), err) }
            RemoteButton(if (now.muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp, stringResource(R.string.remote_mute)) {
                TvRemote.send("Application.SetMute", JSONObject().put("mute", "toggle"), err)
            }
            RemoteButton(Icons.AutoMirrored.Outlined.VolumeUp, stringResource(R.string.remote_volume_up)) { TvRemote.send("Application.SetVolume", JSONObject().put("volume", "increment"), err) }
        }
        if (now.volume >= 0) Text(stringResource(R.string.remote_volume, now.volume), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(16.dp))
        // Directional pad: Material buttons (Pixel) or one circular Liquid Glass ring with an OK lens (iOS)
        if (ios) {
            GlassDpad(up = { TvRemote.send("Input.Up", onError = err) }, down = { TvRemote.send("Input.Down", onError = err) },
                left = { TvRemote.send("Input.Left", onError = err) }, right = { TvRemote.send("Input.Right", onError = err) },
                ok = { TvRemote.send("Input.Select", onError = err) },
                labels = listOf(stringResource(R.string.remote_up), stringResource(R.string.remote_down), stringResource(R.string.remote_left), stringResource(R.string.remote_right)),
                okLabel = stringResource(R.string.ok))
        } else {
            RemoteButton(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.remote_up), size = 64.dp) { TvRemote.send("Input.Up", onError = err) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RemoteButton(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, stringResource(R.string.remote_left), size = 64.dp) { TvRemote.send("Input.Left", onError = err) }
                RemoteButton(null, stringResource(R.string.ok), size = 80.dp, primary = true) { TvRemote.send("Input.Select", onError = err) }
                RemoteButton(Icons.AutoMirrored.Outlined.KeyboardArrowRight, stringResource(R.string.remote_right), size = 64.dp) { TvRemote.send("Input.Right", onError = err) }
            }
            RemoteButton(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.remote_down), size = 64.dp) { TvRemote.send("Input.Down", onError = err) }
        }
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            RemoteButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.remote_back)) { TvRemote.send("Input.Back", onError = err) }
            RemoteButton(Icons.Outlined.Home, stringResource(R.string.remote_home)) { TvRemote.send("Input.Home", onError = err) }
            RemoteButton(Icons.Outlined.Menu, stringResource(R.string.remote_menu)) { TvRemote.send("Input.ContextMenu", onError = err) }
            RemoteButton(Icons.Outlined.Info, stringResource(R.string.remote_info)) { TvRemote.send("Input.Info", onError = err) }
        }
        // 键盘输入: type on the phone, send once with 发送.
        CapsuleButton(Icons.Outlined.Keyboard, stringResource(R.string.remote_keyboard), Modifier.padding(top = 18.dp).fillMaxWidth()) { keyboard = true }
        Spacer(Modifier.height(8.dp + LocalBottomInset.current))
    }
    if (keyboard) KeyboardSheet(onDismiss = { keyboard = false })
}

/**
 * Phone keyboard for the TV: a normal text box with a clear button and an explicit 发送. Nothing is transmitted
 * while typing; 发送 writes the text into the TV's focused text field, which saves it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KeyboardSheet(onDismiss: () -> Unit) {
    val c = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    StyledBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Text(stringResource(R.string.remote_keyboard_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.remote_keyboard_hint), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            OutlinedTextField(
                value = text, onValueChange = { text = it; status = null },
                label = { Text(stringResource(R.string.remote_keyboard_field)) },
                trailingIcon = {
                    if (text.isNotEmpty()) IconButton(onClick = { text = ""; status = null }) { Icon(Icons.Outlined.Clear, stringResource(R.string.remote_clear)) }
                },
                maxLines = 4,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = cs.onSurface, unfocusedTextColor = cs.onSurface,
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent),
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            )
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                status?.let { (ok, msg) ->
                    Text(msg, Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium, color = if (ok) cs.tertiary else cs.error)
                } ?: Spacer(Modifier.weight(1f))
                OutlinedButton(onClick = { text = ""; status = null }, enabled = text.isNotEmpty() && !sending) { Text(stringResource(R.string.remote_clear)) }
                Spacer(Modifier.width(10.dp))
                Button(enabled = text.isNotEmpty() && !sending, onClick = {
                    sending = true
                    status = null
                    scope.launch {
                        status = try {
                            val saved = TvRemote.sendText(text)
                            true to c.getString(if (saved) R.string.remote_sent_saved else R.string.remote_sent)
                        } catch (e: RpcException) {
                            false to when (e.code) {
                                Rpc.NO_INPUT_FOCUSED -> c.getString(R.string.remote_text_no_field)
                                Rpc.METHOD_NOT_FOUND -> c.getString(R.string.remote_text_unsupported)
                                Rpc.INVALID_PARAMS -> c.getString(R.string.remote_text_too_long)
                                else -> message(c, e)
                            }
                        } catch (t: Throwable) {
                            false to message(c, t)
                        }
                        sending = false
                    }
                }) {
                    if (sending) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = cs.onPrimary)
                    else Icon(Icons.AutoMirrored.Outlined.Send, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(if (sending) R.string.remote_sending else R.string.remote_send))
                }
            }
        }
    }
}

private fun seek(seconds: Int, err: (Throwable) -> Unit) =
    TvRemote.send("Player.Seek", JSONObject().put("playerid", 1).put("value", JSONObject().put("seconds", seconds)), err)
