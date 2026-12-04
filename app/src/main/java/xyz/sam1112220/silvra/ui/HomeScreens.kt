package xyz.sam1112220.silvra.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.sam1112220.silvra.PlayerActivity
import xyz.sam1112220.silvra.R
import xyz.sam1112220.silvra.core.Positions
import xyz.sam1112220.silvra.core.model.Kind
import xyz.sam1112220.silvra.core.model.MediaItem
import xyz.sam1112220.silvra.core.model.VideoFile
import xyz.sam1112220.silvra.core.remote.Rpc
import xyz.sam1112220.silvra.core.remote.RpcException
import xyz.sam1112220.silvra.core.vfs.Sources
import xyz.sam1112220.silvra.data.Repo
import xyz.sam1112220.silvra.remote.Cast
import xyz.sam1112220.silvra.remote.TvRemote

// ------------------------------------------------------------------ home (VidHub-style rows)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(open: (String) -> Unit) {
    val state by Repo.state.collectAsState()
    val c = LocalContext.current
    GlassScreen(topBar = {
        StyledTopBar(title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold) }, actions = {
            if (state.syncing) CircularProgressIndicator(Modifier.size(22.dp).padding(end = 4.dp), strokeWidth = 2.dp)
            else IconButton(onClick = { Repo.refresh() }) { Icon(Icons.Outlined.Refresh, stringResource(R.string.sync_now)) }
        })
        if (state.syncing) state.progress?.let { Text(it, Modifier.padding(horizontal = 16.dp).padding(bottom = if (isIos()) 6.dp else 0.dp), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }) {
        val items = state.items
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(if (state.syncing) R.string.syncing else if (Repo.sources().isEmpty()) R.string.empty_no_sources else R.string.empty_no_videos),
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@GlassScreen
        }
        val continueWatching = items.filter { m -> m.files.any { Positions.get(c, it.url) > 0 } }
            .sortedByDescending { m -> m.files.maxOf { Positions.lastPlayed(c, it.url) } }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = LocalTopInset.current, bottom = 24.dp + LocalBottomInset.current)) {
            if (continueWatching.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.row_continue)) }
                item { PosterRow(continueWatching, open, progress = { m -> m.files.maxOf { Positions.progress(c, it.url) } }) }
            }
            item { SectionHeader(stringResource(R.string.row_recent)) }
            item { PosterRow(items.sortedByDescending { it.addedAt }.take(30), open) }
            val movies = items.filter { it.kind == Kind.MOVIE }
            if (movies.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.row_movies)) }
                item { PosterRow(movies, open) }
            }
            val shows = items.filter { it.kind != Kind.MOVIE }
            if (shows.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.row_shows)) }
                item { PosterRow(shows, open) }
            }
        }
    }
}

@Composable
private fun PosterRow(list: List<MediaItem>, open: (String) -> Unit, progress: (MediaItem) -> Float = { 0f }) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(list, key = { it.id }) { m -> Poster(m, 112.dp, onClick = { open(m.id) }, progress = progress(m)) }
    }
}

// ------------------------------------------------------------------ detail

fun nextFile(c: Context, m: MediaItem): VideoFile {
    m.files.firstOrNull { Positions.get(c, it.url) > 0 }?.let { return it }
    val last = m.files.withIndex().maxByOrNull { Positions.lastPlayed(c, it.value.url) }
    if (last != null && Positions.lastPlayed(c, last.value.url) > 0 && last.index + 1 < m.files.size) return m.files[last.index + 1]
    return m.files.first()
}

fun playLocal(c: Context, m: MediaItem, f: VideoFile) {
    c.startActivity(Intent(c, PlayerActivity::class.java).putExtra(PlayerActivity.EXTRA_ITEM, m.id).putExtra(PlayerActivity.EXTRA_FILE, f.url))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(id: String, back: () -> Unit) {
    val state by Repo.state.collectAsState()
    val m = state.items.firstOrNull { it.id == id }
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val tv by TvRemote.current.collectAsState()
    var castFile by remember { mutableStateOf<Int?>(null) }
    var castError by remember { mutableStateOf<String?>(null) }
    var askSmb by remember { mutableStateOf<Int?>(null) }
    if (m == null || m.files.isEmpty()) {
        LaunchedEffect(Unit) { back() }
        return
    }
    val seasons = m.files.map { if (it.special) -1 else it.season }.distinct().sortedWith(compareBy({ it < 0 }, { it }))
    var season by remember { mutableIntStateOf(0) }
    val next = nextFile(c, m)

    fun cast(index: Int, mode: Cast.SmbMode) {
        castFile = index
        scope.launch {
            val err = withContext(Dispatchers.IO) {
                try { Cast.play(m, index, mode, null, c); null } catch (e: RpcException) {
                    if (e.code == Rpc.SOURCE_NOT_CONFIGURED) "smb" else castMessage(c, e)
                } catch (t: Throwable) { Repo.friendly(t) }
            }
            castFile = null
            if (err == "smb") askSmb = index else castError = err
        }
    }

    GlassScreen(topBar = {
        StyledTopBar(title = { Text(m.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, null) } })
    }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = LocalTopInset.current, bottom = 24.dp + LocalBottomInset.current)) {
            item {
                Row(Modifier.padding(16.dp)) {
                    Poster(m, 120.dp, onClick = {})
                    Column(Modifier.padding(start = 16.dp)) {
                        Text(m.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        m.originalTitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Text(listOfNotNull(m.year.takeIf { it > 0 }?.toString(), m.genres, m.rating.takeIf { it > 0 }?.let { String.format(java.util.Locale.ROOT, "★ %.1f", it) },
                            Sources.config(m.sourceId)?.name).joinToString(" · "), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { playLocal(c, m, next) }) {
                            Icon(Icons.Outlined.PlayArrow, null); Spacer(Modifier.width(6.dp))
                            val pos = Positions.get(c, next.url)
                            Text((if (pos > 0) stringResource(R.string.resume) + " " + Positions.format(pos) else stringResource(R.string.play)) + if (m.isSeries) " · " + next.label() else "")
                        }
                        FilledTonalButton(onClick = { if (tv == null) castError = c.getString(R.string.cast_no_tv) else cast(m.files.indexOf(next), Cast.SmbMode.TV_SOURCE) },
                            enabled = castFile == null) {
                            Icon(Icons.Outlined.Cast, null); Spacer(Modifier.width(6.dp))
                            Text(if (castFile != null) stringResource(R.string.cast_sending) else stringResource(R.string.cast_play_on_tv))
                        }
                    }
                }
            }
            m.plot?.let { item { Text(it, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium) } }
            if (m.isSeries && seasons.size > 1) item {
                ScrollableTabRow(selectedTabIndex = season.coerceIn(0, seasons.size - 1), edgePadding = 16.dp) {
                    seasons.forEachIndexed { i, s ->
                        Tab(selected = season == i, onClick = { season = i }, text = {
                            Text(when { s < 0 -> stringResource(R.string.specials); s == 0 -> stringResource(R.string.other_files); else -> stringResource(R.string.season_n, s) })
                        })
                    }
                }
            }
            item { SectionHeader(stringResource(if (m.isSeries) R.string.episodes else R.string.files)) }
            val shown = if (m.isSeries && seasons.size > 1) m.files.filter { (if (it.special) -1 else it.season) == seasons[season.coerceIn(0, seasons.size - 1)] } else m.files
            items(shown, key = { it.url }) { f ->
                val p = Positions.get(c, f.url)
                ListItem(
                    headlineContent = { Text(if (f.hasEpisodeLabel()) f.label() + "  " + f.listName() else f.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(listOfNotNull(sizeText(f.size), p.takeIf { it > 0 }?.let { c.getString(R.string.watched_to, Positions.format(it)) }).joinToString("  ·  ")) },
                    trailingContent = { if (tv != null) IconButton(onClick = { cast(m.files.indexOf(f), Cast.SmbMode.TV_SOURCE) }) { Icon(Icons.Outlined.Cast, stringResource(R.string.cast_play_on_tv)) } },
                    modifier = Modifier.clickable { playLocal(c, m, f) },
                )
            }
        }
    }
    askSmb?.let { index ->
        StyledAlertDialog(onDismissRequest = { askSmb = null }, title = { Text(stringResource(R.string.cast_smb_title)) },
            text = { Text(stringResource(R.string.cast_smb_text)) },
            confirmButton = { TextButton(onClick = { askSmb = null; cast(index, Cast.SmbMode.PHONE_PROXY) }) { Text(stringResource(R.string.cast_via_phone)) } },
            dismissButton = { TextButton(onClick = { askSmb = null; cast(index, Cast.SmbMode.SEND_CREDENTIALS) }) { Text(stringResource(R.string.cast_send_login)) } })
    }
    castError?.let { e ->
        StyledAlertDialog(onDismissRequest = { castError = null }, title = { Text(stringResource(R.string.cast_play_on_tv)) }, text = { Text(e) },
            confirmButton = { TextButton(onClick = { castError = null }) { Text(stringResource(R.string.ok)) } })
    }
}

fun castMessage(c: Context, e: RpcException): String = when (e.code) {
    Rpc.APP_NOT_FOREGROUND -> c.getString(R.string.cast_open_tv_first)
    Rpc.NOT_PAIRED -> c.getString(R.string.cast_not_paired)
    Rpc.UNSUPPORTED_URL -> c.getString(R.string.cast_unsupported)
    Rpc.BUSY -> c.getString(R.string.cast_busy)
    Rpc.FEATURE_DISABLED -> c.getString(R.string.cast_feature_off, e.message ?: "")
    else -> e.message ?: e.code.toString()
}

fun sizeText(bytes: Long): String? = when {
    bytes <= 0 -> null
    bytes >= 1L shl 30 -> String.format(java.util.Locale.ROOT, "%.1f GB", bytes / 1073741824.0)
    else -> String.format(java.util.Locale.ROOT, "%d MB", bytes / 1048576)
}

// ------------------------------------------------------------------ library-wide search

@Composable
fun SearchScreen(open: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    var server by remember { mutableStateOf<List<Repo.Hit>>(emptyList()) }
    val c = LocalContext.current
    val local = remember(q, Repo.state.collectAsState().value.items) { Repo.search(q) }
    LaunchedEffect(q) {
        server = emptyList()
        if (q.trim().length >= 2) {
            kotlinx.coroutines.delay(400)
            server = withContext(Dispatchers.IO) { Repo.searchAList(q) }
        }
    }
    GlassScreen(floatingBar = true, topBar = {
        if (isIos()) GlassSearchField(q, { q = it }, stringResource(R.string.search_hint))
        else OutlinedTextField(value = q, onValueChange = { q = it }, singleLine = true, placeholder = { Text(stringResource(R.string.search_hint)) },
            modifier = Modifier.fillMaxWidth().padding(16.dp))
    }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = LocalTopInset.current, bottom = LocalBottomInset.current)) {
            items(local, key = { "l" + it.item!!.id }) { h ->
                ListItem(headlineContent = { Text(h.title) }, supportingContent = { Text(h.subtitle) },
                    leadingContent = { Box(Modifier.width(48.dp)) { Poster(h.item!!, 48.dp, onClick = { open(h.item.id) }) } },
                    modifier = Modifier.clickable { open(h.item!!.id) })
            }
            if (server.isNotEmpty()) item { SectionHeader(stringResource(R.string.search_alist)) }
            items(server, key = { "s" + it.fileUrl }) { h ->
                ListItem(headlineContent = { Text(h.title) }, supportingContent = { Text(h.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.clickable { c.startActivity(Intent(c, PlayerActivity::class.java).putExtra(PlayerActivity.EXTRA_URL, h.fileUrl).putExtra(PlayerActivity.EXTRA_TITLE, h.title)) })
            }
            if (q.isNotBlank() && local.isEmpty() && server.isEmpty()) item { Text(stringResource(R.string.search_none), Modifier.padding(16.dp)) }
        }
    }
}
