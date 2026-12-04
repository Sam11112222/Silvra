package xyz.sam1112220.silvra.ui

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.sam1112220.silvra.PlayerActivity
import xyz.sam1112220.silvra.R
import xyz.sam1112220.silvra.core.library.TitleParser
import xyz.sam1112220.silvra.core.model.SourceConfig
import xyz.sam1112220.silvra.core.vfs.Entry
import xyz.sam1112220.silvra.core.vfs.Sources
import xyz.sam1112220.silvra.data.FileNames
import xyz.sam1112220.silvra.data.Repo
import xyz.sam1112220.silvra.data.SourceWriter

/**
 * Browse every SMB share and AList server, and manage files: new folder, upload, replace, rename and delete.
 * On AList this goes through AList's own API (cloud drives mounted there included); rate limits, read-only drives
 * and permission errors show a friendly message instead of crashing.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun BrowseScreen() {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf<SourceConfig?>(null) }
    var path by remember { mutableStateOf<List<String>>(emptyList()) }       // folder URLs, deepest last
    var entries by remember { mutableStateOf<List<Entry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var menuFor by remember { mutableStateOf<Entry?>(null) }
    var renaming by remember { mutableStateOf<Entry?>(null) }
    var deleting by remember { mutableStateOf<Entry?>(null) }
    var newFolder by remember { mutableStateOf(false) }
    var replacing by remember { mutableStateOf<Entry?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var editor by remember { mutableStateOf<Pair<SourceConfig?, SourceConfig.Type>?>(null) }
    val dir = path.lastOrNull()

    fun op(label: String, block: () -> Unit) {
        busy = label
        scope.launch {
            val err = withContext(Dispatchers.IO) { try { block(); null } catch (t: Throwable) { Repo.friendly(t) } }
            busy = null
            if (err != null) Repo.notice(err) else reload++
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val target = dir ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        val replace = replacing
        replacing = null
        var name = "upload"
        var size = -1L
        c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cur ->
            if (cur.moveToFirst()) { name = cur.getString(0) ?: name; size = cur.getLong(1) }
        }
        val url = replace?.url ?: (target + FileNames.sanitize(name))
        op(c.getString(R.string.uploading, replace?.name ?: name)) {
            c.contentResolver.openInputStream(uri)?.use { SourceWriter.forUrl(url).upload(url, it, size) } ?: throw java.io.IOException("Cannot read the file")
        }
    }

    LaunchedEffect(dir, reload) {
        if (dir == null) return@LaunchedEffect
        loading = true
        error = null
        entries = withContext(Dispatchers.IO) {
            try { Sources.forUrl(dir).list(dir).sortedWith(compareBy({ !it.dir }, { it.name.lowercase() })) } catch (t: Throwable) { error = Repo.friendly(t); emptyList() }
        }
        loading = false
    }
    BackHandler(enabled = source != null) { if (path.size > 1) path = path.dropLast(1) else { source = null; path = emptyList() } }

    GlassScreen(topBar = {
        StyledTopBar(
            title = { Text(if (source == null) stringResource(R.string.tab_library) else dir!!.trimEnd('/').substringAfterLast('/').ifEmpty { source!!.name }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { if (source != null) IconButton(onClick = { if (path.size > 1) path = path.dropLast(1) else { source = null; path = emptyList() } }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, null) } },
            actions = {
                if (source != null) {
                    IconButton(onClick = { newFolder = true }) { Icon(Icons.Outlined.CreateNewFolder, stringResource(R.string.new_folder)) }
                    IconButton(onClick = { picker.launch(arrayOf("*/*")) }) { Icon(Icons.Outlined.Upload, stringResource(R.string.upload)) }
                } else {
                    var add by remember { mutableStateOf(false) }
                    IconButton(onClick = { add = true }) { Icon(Icons.Outlined.Add, stringResource(R.string.add_source)) }
                    DropdownMenu(add, { add = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.source_smb)) }, onClick = { add = false; editor = null to SourceConfig.Type.SMB })
                        DropdownMenuItem(text = { Text(stringResource(R.string.source_alist)) }, onClick = { add = false; editor = null to SourceConfig.Type.ALIST })
                    }
                }
            },
        )
        if (loading || busy != null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        busy?.let { Text(it, Modifier.padding(horizontal = 16.dp).padding(bottom = if (isIos()) 6.dp else 0.dp)) }
    }) {
        if (source == null) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(top = LocalTopInset.current, bottom = LocalBottomInset.current)) {
                items(Repo.sources(), key = { it.id }) { s ->
                    ListItem(headlineContent = { Text(s.name) },
                        supportingContent = { Text((if (s.type == SourceConfig.Type.SMB) "SMB · " + s.rootUrl() else "AList · " + s.alistBase() + "/" + s.folder)) },
                        leadingContent = { Icon(Icons.Outlined.Storage, null) },
                        modifier = Modifier.combinedClickable(onClick = { source = s; path = listOf(s.rootUrl()) }, onLongClick = { editor = s to s.type }))
                }
                if (Repo.sources().isEmpty()) item { Text(stringResource(R.string.empty_no_sources), Modifier.padding(16.dp)) }
            }
        } else {
            error?.let { Text(it, Modifier.padding(top = LocalTopInset.current).padding(16.dp)) }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(
                top = if (error == null) LocalTopInset.current else 0.dp, bottom = LocalBottomInset.current)) {
                items(entries, key = { it.url }) { e ->
                    Box {
                        ListItem(
                            headlineContent = { Text(e.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { if (!e.dir) Text(sizeText(e.size) ?: "") },
                            leadingContent = { Icon(when { e.dir -> Icons.Outlined.Folder; TitleParser.isVideo(e.name) -> Icons.Outlined.Movie; else -> Icons.Outlined.Description }, null) },
                            modifier = Modifier.combinedClickable(onClick = {
                                when {
                                    e.dir -> path = path + e.url
                                    TitleParser.isVideo(e.name) -> c.startActivity(Intent(c, PlayerActivity::class.java).putExtra(PlayerActivity.EXTRA_URL, e.url).putExtra(PlayerActivity.EXTRA_TITLE, TitleParser.cleanTitle(e.name)))
                                    else -> menuFor = e
                                }
                            }, onLongClick = { menuFor = e }),
                        )
                        DropdownMenu(menuFor == e, { menuFor = null }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.rename)) }, onClick = { menuFor = null; renaming = e })
                            if (!e.dir) DropdownMenuItem(text = { Text(stringResource(R.string.replace_file)) }, onClick = { menuFor = null; replacing = e; picker.launch(arrayOf("*/*")) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = { menuFor = null; deleting = e })
                        }
                    }
                }
            }
        }
    }

    editor?.let { (s, t) -> SourceEditorDialog(s, t, onDismiss = { editor = null }, onSaved = { editor = null; Repo.refresh() }) }
    if (newFolder) NameDialog(stringResource(R.string.new_folder), "", onDismiss = { newFolder = false }) { n ->
        newFolder = false
        val target = dir!! + FileNames.sanitize(n) + "/"
        op(c.getString(R.string.new_folder)) { SourceWriter.forUrl(target).mkdir(target) }
    }
    renaming?.let { e ->
        NameDialog(stringResource(R.string.rename), e.name, onDismiss = { renaming = null }) { n ->
            renaming = null
            op(c.getString(R.string.rename)) { SourceWriter.forUrl(e.url).rename(e.url, FileNames.sanitize(n)) }
        }
    }
    deleting?.let { e ->
        StyledAlertDialog(onDismissRequest = { deleting = null }, title = { Text(stringResource(R.string.delete)) },
            text = { Text(stringResource(R.string.delete_confirm, e.name)) },
            confirmButton = { TextButton(onClick = { deleting = null; op(c.getString(R.string.delete)) { SourceWriter.forUrl(e.url).delete(e.url) } }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    StyledAlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { Field(stringResource(R.string.field_name), v, { v = it }) },
        confirmButton = { TextButton(enabled = v.isNotBlank(), onClick = { onOk(v.trim()) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}
