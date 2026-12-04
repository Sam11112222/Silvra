package xyz.sam1112220.silvra

import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.sam1112220.silvra.core.Positions
import xyz.sam1112220.silvra.core.library.TitleParser
import xyz.sam1112220.silvra.core.model.MediaItem
import xyz.sam1112220.silvra.core.model.VideoFile
import xyz.sam1112220.silvra.core.player.EngineOptions
import xyz.sam1112220.silvra.core.player.PlayEntry
import xyz.sam1112220.silvra.core.player.PlayerController
import xyz.sam1112220.silvra.core.remote.RemoteSubtitle
import xyz.sam1112220.silvra.data.Prefs
import xyz.sam1112220.silvra.data.Repo
import xyz.sam1112220.silvra.data.SubtitleSearch
import xyz.sam1112220.silvra.ui.SilvraTheme

/**
 * Full-format player: hardware video with FFmpeg audio (DTS, DTS-HD MA, TrueHD, AC3, E-AC3, MLP, FLAC…), LibVLC software
 * video for formats like MPEG-2, stereo downmix with balanced loudness, live audio / subtitle switching and the
 * subtitle engine (sidecar files first, then online search).
 */
class PlayerActivity : ComponentActivity(), PlayerController.Host {

    companion object {
        const val EXTRA_ITEM = "item"
        const val EXTRA_FILE = "file"
        const val EXTRA_URL = "url"
        const val EXTRA_TITLE = "title"
    }

    override lateinit var container: FrameLayout
    private lateinit var controller: PlayerController
    private var item: MediaItem? = null
    private var file: VideoFile? = null
    private var index = 0
    private var tick by mutableIntStateOf(0)
    private var controls by mutableStateOf(true)
    private var subtitle by mutableStateOf<String?>(null)
    private var failure by mutableStateOf<String?>(null)
    private var sheet by mutableStateOf<String?>(null)
    private var autoSubNote by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        container = FrameLayout(this)
        controller = PlayerController(this, EngineOptions(ffmpegAudio = true, passthrough = false, downmix = true, dialogueBoost = Prefs.dialogueBoost),
            softwareAllowed = true, forceSoftware = false, userAgent = Repo.userAgent, host = this, accelThreads = Prefs.accelThreadCount)
        val m = intent.getStringExtra(EXTRA_ITEM)?.let { Repo.find(it) }
        if (m != null) {
            item = m
            index = m.files.indexOfFirst { it.url == intent.getStringExtra(EXTRA_FILE) }.coerceAtLeast(0)
        } else {
            val url = intent.getStringExtra(EXTRA_URL) ?: run { finish(); return }
            file = VideoFile(url, url.substringAfterLast('/'), 0)
        }
        setContent { SilvraTheme(dark = true) { Ui() } }
        open(index)
        lifecycleScope.launch { while (true) { delay(500); tick++ } }
    }

    private fun currentFile(): VideoFile = item?.files?.getOrNull(index) ?: file!!

    private fun open(i: Int) {
        index = i
        val f = currentFile()
        val title = item?.title ?: intent.getStringExtra(EXTRA_TITLE) ?: TitleParser.cleanTitle(f.name)
        controller.open(PlayEntry(f.url, f.url, title, if (item?.isSeries == true) f.label() else null), Positions.get(this, f.url))
        loadSubtitles(f)
    }

    /** Sidecar subtitles in the folder first; otherwise (optional) an automatic online match. */
    private fun loadSubtitles(f: VideoFile) {
        lifecycleScope.launch {
            val side = withContext(Dispatchers.IO) { SubtitleSearch.sidecars(f) }
            side.forEachIndexed { i, r ->
                controller.addSubtitle(RemoteSubtitle(r.ref, null, r.format, r.lang.code, r.langLabel + " · " + r.title, i == 0), i == 0)
            }
            if (side.isNotEmpty() || !Prefs.autoSubtitles) return@launch
            if (Prefs.openSubtitlesKey.isBlank() && Prefs.assrtToken.isBlank()) return@launch
            val best = withContext(Dispatchers.IO) {
                try { SubtitleSearch.search(f, query(f)).firstOrNull() } catch (t: Throwable) { null }
            } ?: return@launch
            val sub = withContext(Dispatchers.IO) { try { SubtitleSearch.download(this@PlayerActivity, best) } catch (t: Throwable) { null } } ?: return@launch
            controller.addSubtitle(sub, true)
            autoSubNote = getString(R.string.sub_auto_loaded, best.source, best.langLabel)
        }
    }

    private fun query(f: VideoFile) = SubtitleSearch.Query(item?.originalTitle ?: item?.title ?: TitleParser.cleanTitle(f.name),
        if (item?.isSeries == true) f.season else -1, if (item?.isSeries == true) f.episode else -1, item?.year ?: 0,
        Prefs.subtitleLanguages.mapNotNull { code -> SubtitleSearch.Lang.values().firstOrNull { it.code == code } }.toSet())

    private fun save() {
        val e = controller.engine ?: return
        if (controller.ready && e.position > 0) Positions.save(this, currentFile().url, e.position, e.duration)
    }

    private fun toast(text: String) = runOnUiThread { android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show() }

    override fun onChanged() { tick++ }
    override fun onSubtitle(text: String?) { subtitle = text }
    override fun onFailed(message: String, needSoftware: Boolean) { failure = getString(R.string.err_play, message) }
    override fun onEnded() {
        Positions.clear(this, currentFile().url)
        val m = item
        if (m != null && index + 1 < m.files.size) open(index + 1) else finish()
    }

    override fun onPause() {
        super.onPause()
        save()
        controller.engine?.pause()
    }

    override fun onDestroy() {
        controller.release()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ UI

    @Composable
    private fun Ui() {
        @Suppress("UNUSED_VARIABLE") val t = tick
        val e = controller.engine
        Box(Modifier.fillMaxSize().background(Color.Black).clickable(remember { MutableInteractionSource() }, null) { controls = !controls }) {
            AndroidView({ container }, Modifier.fillMaxSize())
            if (!controller.ready || controller.buffering) CircularProgressIndicator(Modifier.align(Alignment.Center))
            subtitle?.let {
                Text(it, Modifier.align(Alignment.BottomCenter).padding(start = 48.dp, end = 48.dp, bottom = if (controls) 96.dp else 24.dp)
                    .clip(RoundedCornerShape(4.dp)).background(Color(0x66000000)).padding(horizontal = 8.dp, vertical = 2.dp),
                    color = Color.White, fontSize = 20.sp, textAlign = TextAlign.Center)
            }
            if (controls && e != null) {
                Row(Modifier.align(Alignment.TopStart).fillMaxWidth().background(Color(0x88000000)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { finish() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, tint = Color.White) }
                    Text(listOfNotNull(controller.entry?.title, controller.entry?.label).joinToString(" · "), Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { sheet = "audio" }) { Icon(Icons.Outlined.Audiotrack, stringResource(R.string.audio), tint = Color.White) }
                    IconButton(onClick = { sheet = "subs" }) { Icon(Icons.Outlined.ClosedCaption, stringResource(R.string.subtitles), tint = Color.White) }
                }
                Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { e.seekTo(e.position - 10_000) }) { Icon(Icons.Outlined.Replay10, null, tint = Color.White, modifier = Modifier.size(36.dp)) }
                    IconButton(onClick = { if (e.isPlaying) e.pause() else e.play() }, Modifier.size(72.dp)) {
                        Icon(if (e.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, tint = Color.White, modifier = Modifier.size(56.dp))
                    }
                    IconButton(onClick = { e.seekTo(e.position + 10_000) }) { Icon(Icons.Outlined.Forward10, null, tint = Color.White, modifier = Modifier.size(36.dp)) }
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x88000000)).padding(horizontal = 16.dp, vertical = 8.dp)) {
                    var scrub by remember { mutableStateOf<Float?>(null) }
                    val dur = e.duration.coerceAtLeast(1)
                    Slider(value = scrub ?: (e.position.toFloat() / dur).coerceIn(0f, 1f), onValueChange = { scrub = it },
                        onValueChangeFinished = { scrub?.let { e.seekTo((it * dur).toLong()) }; scrub = null })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(Positions.format(scrub?.let { (it * dur).toLong() } ?: e.position) + " / " + Positions.format(e.duration), color = Color.White, modifier = Modifier.weight(1f))
                        Text(listOf(e.videoSize(), e.name).filter { it.isNotEmpty() }.joinToString(" · "), color = Color(0xFFBBBBBB), style = MaterialTheme.typography.bodySmall)
                        val m = item
                        if (m != null && index + 1 < m.files.size) IconButton(onClick = { save(); open(index + 1) }) { Icon(Icons.Outlined.SkipNext, stringResource(R.string.next_episode), tint = Color.White) }
                    }
                }
            }
            autoSubNote?.let { n ->
                Text(n, Modifier.align(Alignment.TopCenter).padding(top = 64.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xCC000000)).padding(8.dp), color = Color.White)
                androidx.compose.runtime.LaunchedEffect(n) { delay(3000); autoSubNote = null }
            }
        }
        when (sheet) {
            "audio" -> AudioSheet()
            "subs" -> SubtitleSheet()
        }
        failure?.let { msg ->
            AlertDialog(onDismissRequest = { finish() }, title = { Text(stringResource(R.string.error_title)) }, text = { Text(msg) },
                confirmButton = { TextButton(onClick = { finish() }) { Text(stringResource(R.string.ok)) } })
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun AudioSheet() {
        val e = controller.engine ?: return
        ModalBottomSheet(onDismissRequest = { sheet = null }) {
            LazyColumn {
                items(e.audioTracks(), key = { it.id }) { t ->
                    ListItem(headlineContent = { Text((if (t.id == e.selectedAudio()) "✓ " else "") + t.name) }, modifier = Modifier.clickable { e.selectAudio(t.id); sheet = null })
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun SubtitleSheet() {
        val e = controller.engine ?: return
        var tab by remember { mutableIntStateOf(0) }
        ModalBottomSheet(onDismissRequest = { sheet = null }) {
            TabRow(selectedTabIndex = tab) {
                listOf(R.string.sub_tracks, R.string.sub_search, R.string.sub_timing).forEachIndexed { i, l -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(stringResource(l)) }) }
            }
            when (tab) {
                0 -> LazyColumn {
                    item { ListItem(headlineContent = { Text((if (e.selectedSubtitle() == null) "✓ " else "") + stringResource(R.string.off)) }, modifier = Modifier.clickable { e.selectSubtitle(null); subtitle = null; sheet = null }) }
                    items(e.subtitleTracks(), key = { it.id }) { t ->
                        ListItem(headlineContent = { Text((if (t.id == e.selectedSubtitle()) "✓ " else "") + t.name) }, modifier = Modifier.clickable { e.selectSubtitle(t.id); sheet = null })
                    }
                }
                1 -> SearchTab()
                else -> Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { e.subtitleDelayMs -= 500; tick++ }) { Text("−0.5 s") }
                    Text(stringResource(R.string.sub_delay, e.subtitleDelayMs / 1000.0))
                    OutlinedButton(onClick = { e.subtitleDelayMs += 500; tick++ }) { Text("+0.5 s") }
                }
            }
        }
    }

    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    @Composable
    private fun SearchTab() {
        val f = currentFile()
        val scope = rememberCoroutineScope()
        val initial = remember { query(f) }
        var keywords by remember { mutableStateOf(initial.keywords) }
        var langs by remember { mutableStateOf(initial.langs) }
        var results by remember { mutableStateOf<List<SubtitleSearch.Result>?>(null) }
        var busy by remember { mutableStateOf(false) }
        var saveToFolder by remember { mutableStateOf(false) }
        Column(Modifier.padding(horizontal = 16.dp)) {
            xyz.sam1112220.silvra.ui.Field(stringResource(R.string.sub_keywords), keywords, { keywords = it })
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SubtitleSearch.Lang.values().filter { it != SubtitleSearch.Lang.OTHER }.forEach { l ->
                    FilterChip(selected = l in langs, onClick = { langs = if (l in langs) langs - l else langs + l }, label = { Text(SubtitleSearch.labelOf(l)) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(saveToFolder, { saveToFolder = it }); Text(stringResource(R.string.sub_save_folder))
            }
            OutlinedButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    results = withContext(Dispatchers.IO) {
                        SubtitleSearch.sidecars(f) + try { SubtitleSearch.search(f, initial.copy(keywords = keywords, langs = langs)) } catch (t: Throwable) { emptyList() }
                    }
                    busy = false
                }
            }) { Text(stringResource(if (busy) R.string.searching else R.string.sub_search_button)) }
            if (Prefs.openSubtitlesKey.isBlank() && Prefs.assrtToken.isBlank()) Text(stringResource(R.string.sub_no_providers), style = MaterialTheme.typography.bodySmall)
            LazyColumn(Modifier.fillMaxWidth()) {
                results?.let { r -> if (r.isEmpty()) item { Text(stringResource(R.string.sub_none), Modifier.padding(8.dp)) } }
                items(results.orEmpty(), key = { it.source + it.ref }) { r ->
                    ListItem(headlineContent = { Text(r.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(listOfNotNull(r.source, r.langLabel, r.format.uppercase(), if (r.hashMatch && r.source != "local") stringResource(R.string.sub_exact) else null,
                            r.downloads.takeIf { it > 0 }?.let { "↓$it" }).joinToString(" · ")) },
                        modifier = Modifier.clickable {
                            scope.launch {
                                val sub = withContext(Dispatchers.IO) { try { SubtitleSearch.download(this@PlayerActivity, r) } catch (t: Throwable) { toast(Repo.friendly(t)); null } }
                                    ?: return@launch
                                controller.addSubtitle(sub, true)
                                sheet = null
                                if (saveToFolder && r.source != "local") launch(Dispatchers.IO) {
                                    try { SubtitleSearch.saveToFolder(f, sub) } catch (t: Throwable) { toast(getString(R.string.sub_save_failed, Repo.friendly(t))) }
                                }
                            }
                        })
                }
            }
        }
    }
}
