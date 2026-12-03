package xyz.sam1112220.silvra.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.sam1112220.silvra.R
import xyz.sam1112220.silvra.core.Http
import xyz.sam1112220.silvra.core.meta.Tmdb
import xyz.sam1112220.silvra.core.model.SourceConfig
import xyz.sam1112220.silvra.core.player.StereoDownmixProcessor
import xyz.sam1112220.silvra.data.EpisodeParsing
import xyz.sam1112220.silvra.data.Prefs
import xyz.sam1112220.silvra.data.Repo
import java.util.Locale

/** Settings: sources, APIs (edit and re-sync to every library at any time), playback, About at the bottom. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(openCloudflare: () -> Unit) {
    var version by remember { mutableIntStateOf(0) }
    var editor by remember { mutableStateOf<Pair<SourceConfig?, SourceConfig.Type>?>(null) }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text(stringResource(R.string.tab_settings)) })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SectionHeader(stringResource(R.string.settings_sources))
            key(version) {
                Repo.sources().forEach { s ->
                    ListItem(headlineContent = { Text(s.name) }, supportingContent = { Text(if (s.type == SourceConfig.Type.SMB) s.rootUrl() else s.alistBase() + "/" + s.folder) },
                        leadingContent = { Icon(Icons.Outlined.Storage, null) }, modifier = Modifier.clickable { editor = s to s.type })
                }
            }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { editor = null to SourceConfig.Type.SMB }) { Text(stringResource(R.string.add_smb)) }
                OutlinedButton(onClick = { editor = null to SourceConfig.Type.ALIST }) { Text(stringResource(R.string.add_alist)) }
            }
            CloudflareEntry(openCloudflare)
            ApiEditor(onSaved = { Repo.refresh() })
            PlaybackPrefs()
            SyncRow()
            UpdateEntry()
            AboutCard()
            Spacer(Modifier.height(24.dp))
        }
    }
    editor?.let { (s, t) -> SourceEditorDialog(s, t, onDismiss = { editor = null }, onSaved = { editor = null; version++; Repo.refresh() }) }
}

@Composable
private fun key(v: Int, content: @Composable () -> Unit) = androidx.compose.runtime.key(v) { content() }

/** Poster API, subtitle APIs and the optional AI API; "Save and sync" writes them into every library's config file. */
@Composable
fun ApiEditor(onSaved: () -> Unit, saveLabel: Int = R.string.save_and_sync) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var poster by remember { mutableStateOf(Prefs.posterKey) }
    var lang by remember { mutableStateOf(Prefs.posterLanguage.ifEmpty { Tmdb.languageFor(Locale.getDefault()) }) }
    var aiBase by remember { mutableStateOf(Prefs.aiBaseUrl) }
    var aiKey by remember { mutableStateOf(Prefs.aiKey) }
    var aiModel by remember { mutableStateOf(Prefs.aiModel) }
    var osKey by remember { mutableStateOf(Prefs.openSubtitlesKey) }
    var osUser by remember { mutableStateOf(Prefs.openSubtitlesUser) }
    var osPass by remember { mutableStateOf(Prefs.openSubtitlesPassword) }
    var assrt by remember { mutableStateOf(Prefs.assrtToken) }
    var result by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    fun store() {
        Prefs.posterKey = poster; Prefs.posterLanguage = lang; Prefs.aiBaseUrl = aiBase; Prefs.aiKey = aiKey; Prefs.aiModel = aiModel
        Prefs.openSubtitlesKey = osKey; Prefs.openSubtitlesUser = osUser; Prefs.openSubtitlesPassword = osPass; Prefs.assrtToken = assrt
    }
    Column(Modifier.padding(horizontal = 16.dp)) {
        SectionHeader(stringResource(R.string.api_poster), Modifier.padding(start = 0.dp))
        Field(stringResource(R.string.api_tmdb_key), poster, { poster = it }, password = true)
        Field(stringResource(R.string.api_language), lang, { lang = it }, hint = "zh-CN")
        Text(stringResource(R.string.api_poster_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SectionHeader(stringResource(R.string.api_subtitles), Modifier.padding(start = 0.dp))
        Field(stringResource(R.string.api_os_key), osKey, { osKey = it }, password = true)
        Field(stringResource(R.string.api_os_user), osUser, { osUser = it })
        Field(stringResource(R.string.api_os_password), osPass, { osPass = it }, password = true)
        Field(stringResource(R.string.api_assrt), assrt, { assrt = it }, password = true)
        SectionHeader(stringResource(R.string.api_ai), Modifier.padding(start = 0.dp))
        Field(stringResource(R.string.api_ai_base), aiBase, { aiBase = it }, hint = "https://api.openai.com/v1")
        Field(stringResource(R.string.api_ai_key), aiKey, { aiKey = it }, password = true)
        Field(stringResource(R.string.api_ai_model), aiModel, { aiModel = it }, hint = stringResource(R.string.api_ai_model_hint))
        Text(stringResource(R.string.api_ai_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(R.string.api_plain_text_note), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { store(); onSaved(); result = c.getString(R.string.saved_syncing) }) { Text(stringResource(saveLabel)) }
            OutlinedButton(enabled = !testing, onClick = {
                store()
                testing = true
                scope.launch {
                    result = withContext(Dispatchers.IO) { testApis(c) }
                    testing = false
                }
            }) { Text(stringResource(R.string.api_test)) }
            if (testing) CircularProgressIndicator(Modifier.height(20.dp))
        }
        result?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface) }
    }
}

/** Checks each configured API once and reports in one line per API. */
private fun testApis(c: android.content.Context): String {
    val lines = ArrayList<String>()
    if (Prefs.posterKey.isNotBlank()) lines += "TMDB: " + try {
        Tmdb(Http.client(), Prefs.posterKey, "en-US").search("Inception", 2010, false); c.getString(R.string.api_ok)
    } catch (t: Tmdb.AuthException) { c.getString(R.string.api_bad_key) } catch (t: Throwable) { t.message ?: "?" }
    if (Prefs.aiConfigured) lines += "AI: " + try {
        EpisodeParsing.chat("{\"folder\":\"Shows/Test\",\"folderName\":\"Test\",\"seasonFolder\":null,\"files\":[\"Test.S01E02.mkv\"]}"); c.getString(R.string.api_ok)
    } catch (t: Throwable) { t.message ?: "?" }
    if (Prefs.openSubtitlesKey.isNotBlank()) lines += "OpenSubtitles: " + try {
        xyz.sam1112220.silvra.data.SubtitleSearch.search(null, xyz.sam1112220.silvra.data.SubtitleSearch.Query("inception", -1, -1, 2010, emptySet()))
        c.getString(R.string.api_ok)
    } catch (t: Throwable) { t.message ?: "?" }
    return lines.joinToString("\n").ifEmpty { c.getString(R.string.api_nothing) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaybackPrefs() {
    var auto by remember { mutableStateOf(Prefs.autoSubtitles) }
    var boost by remember { mutableIntStateOf(Prefs.dialogueBoost) }
    var langs by remember { mutableStateOf(Prefs.subtitleLanguages) }
    SectionHeader(stringResource(R.string.settings_playback))
    ListItem(headlineContent = { Text(stringResource(R.string.auto_subtitles)) }, supportingContent = { Text(stringResource(R.string.auto_subtitles_note)) },
        trailingContent = { Switch(auto, { auto = it; Prefs.autoSubtitles = it }) })
    Text(stringResource(R.string.subtitle_languages), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium)
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("zh-Hans" to R.string.lang_hans, "zh-Hant" to R.string.lang_hant, "zh-bi" to R.string.lang_bilingual, "en" to R.string.lang_en).forEach { (code, label) ->
            FilterChip(selected = code in langs, onClick = {
                langs = if (code in langs) langs - code else langs + code
                Prefs.subtitleLanguages = langs
            }, label = { Text(stringResource(label)) })
        }
    }
    Text(stringResource(R.string.dialogue_boost), Modifier.padding(start = 16.dp, top = 12.dp), style = MaterialTheme.typography.bodyMedium)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        listOf(StereoDownmixProcessor.BOOST_OFF to R.string.off, StereoDownmixProcessor.BOOST_LOW to R.string.boost_low, StereoDownmixProcessor.BOOST_HIGH to R.string.boost_high)
            .forEachIndexed { i, (v, label) ->
                SegmentedButton(selected = boost == v, onClick = { boost = v; Prefs.dialogueBoost = v }, shape = SegmentedButtonDefaults.itemShape(i, 3)) { Text(stringResource(label)) }
            }
    }
}

@Composable
private fun SyncRow() {
    val state by Repo.state.collectAsState()
    ListItem(headlineContent = { Text(stringResource(R.string.sync_now)) },
        supportingContent = { Text(state.progress?.takeIf { state.syncing } ?: stringResource(R.string.sync_note)) },
        trailingContent = { if (state.syncing) CircularProgressIndicator(Modifier.height(24.dp)) else OutlinedButton(onClick = { Repo.refresh() }) { Text(stringResource(R.string.sync)) } })
}

// ------------------------------------------------------------------ first launch (OOBE)

/** Step-by-step first launch: welcome → sources → APIs → first scan, parse and config upload → done. */
@Composable
fun OobeScreen(onDone: () -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    var editor by remember { mutableStateOf<Pair<SourceConfig?, SourceConfig.Type>?>(null) }
    var sourcesVersion by remember { mutableIntStateOf(0) }
    val state by Repo.state.collectAsState()
    val cs = MaterialTheme.colorScheme
    // Own Scaffold (like the main screens): background and onBackground come from the theme, never the window.
    Scaffold(containerColor = cs.background, contentColor = cs.onBackground) { pad ->
    Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp)) {
        Text(stringResource(R.string.oobe_step, step + 1, 4), style = MaterialTheme.typography.labelLarge, color = cs.primary)
        LinearProgressIndicator(progress = { (step + 1) / 4f }, color = cs.primary, trackColor = cs.surfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp))
        when (step) {
            0 -> {
                Icon(Icons.Outlined.Movie, null, tint = cs.primary, modifier = Modifier.size(48.dp))
                Text(stringResource(R.string.oobe_welcome_title), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold, color = cs.onBackground)
                Text(stringResource(R.string.oobe_welcome_text), Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
                Button(onClick = { step = 1 }) { Text(stringResource(R.string.next)) }
            }
            1 -> {
                Text(stringResource(R.string.oobe_sources_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = cs.onBackground)
                Text(stringResource(R.string.oobe_sources_text), Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                androidx.compose.runtime.key(sourcesVersion) {
                    Repo.sources().forEach { s ->
                        ElevatedCard(onClick = { editor = s to s.type }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            colors = CardDefaults.elevatedCardColors(containerColor = cs.surfaceContainerHigh, contentColor = cs.onSurface)) {
                            ListItem(headlineContent = { Text(s.name, color = cs.onSurface) },
                                supportingContent = { Text(if (s.type == SourceConfig.Type.SMB) "SMB · " + s.rootUrl() else "AList · " + s.alistBase(), color = cs.onSurfaceVariant) },
                                leadingContent = { Icon(Icons.Outlined.Storage, null, tint = cs.primary) },
                                colors = ListItemDefaults.colors(containerColor = cs.surfaceContainerHigh))
                        }
                    }
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { editor = null to SourceConfig.Type.SMB }) { Text(stringResource(R.string.add_smb)) }
                    OutlinedButton(onClick = { editor = null to SourceConfig.Type.ALIST }) { Text(stringResource(R.string.add_alist)) }
                }
                Button(onClick = { step = 2 }, enabled = Repo.sources().isNotEmpty(), modifier = Modifier.padding(top = 16.dp)) { Text(stringResource(R.string.next)) }
            }
            2 -> {
                Text(stringResource(R.string.oobe_apis_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = cs.onBackground)
                Text(stringResource(R.string.oobe_apis_text), Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                ElevatedCard(Modifier.fillMaxWidth(), colors = CardDefaults.elevatedCardColors(containerColor = cs.surfaceContainerLow, contentColor = cs.onSurface)) {
                    ApiEditor(onSaved = { step = 3; Repo.refresh() }, saveLabel = R.string.oobe_save_and_scan)
                }
                OutlinedButton(onClick = { step = 3; Repo.refresh() }, modifier = Modifier.padding(top = 12.dp)) { Text(stringResource(R.string.oobe_skip)) }
            }
            else -> {
                Text(stringResource(R.string.oobe_scan_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = cs.onBackground)
                Text(if (state.syncing) state.progress ?: stringResource(R.string.syncing) else stringResource(R.string.oobe_scan_done, state.items.size),
                    Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodyLarge, color = cs.onSurface)
                if (state.syncing) CircularProgressIndicator(color = cs.primary, trackColor = cs.surfaceVariant)
                Text(stringResource(R.string.oobe_scan_note), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                Button(onClick = onDone, enabled = !state.syncing, modifier = Modifier.padding(top = 16.dp)) { Text(stringResource(R.string.oobe_start)) }
            }
        }
    }
    }
    editor?.let { (s, t) -> SourceEditorDialog(s, t, onDismiss = { editor = null }, onSaved = { editor = null; sourcesVersion++ }) }
}
