package xyz.sam1112220.silvra.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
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
    GlassScreen(ambient = true, topBar = { StyledTopBar(title = { Text(stringResource(R.string.tab_settings)) }) }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(LocalTopInset.current))
            DesignStylePicker()
            SettingsGroup(stringResource(R.string.settings_sources)) {
                key(version) {
                    Repo.sources().forEachIndexed { i, s ->
                        if (i > 0) GroupDivider(56.dp)
                        ListItem(headlineContent = { Text(s.name) }, supportingContent = { Text(if (s.type == SourceConfig.Type.SMB) s.rootUrl() else s.alistBase() + "/" + s.folder) },
                            leadingContent = { Icon(Icons.Outlined.Storage, null) }, modifier = Modifier.clickable { editor = s to s.type })
                    }
                }
                if (Repo.sources().isNotEmpty()) GroupDivider()
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { editor = null to SourceConfig.Type.SMB }) { Text(stringResource(R.string.add_smb)) }
                    OutlinedButton(onClick = { editor = null to SourceConfig.Type.ALIST }) { Text(stringResource(R.string.add_alist)) }
                }
                GroupDivider()
                CloudflareEntry(openCloudflare)
            }
            SettingsGroup(null) { ApiEditor(onSaved = { Repo.refresh() }) }
            SettingsGroup(stringResource(R.string.settings_playback)) { PlaybackPrefs() }
            SettingsGroup(stringResource(R.string.accel_title), footer = stringResource(R.string.accel_note)) { AccelSettings() }
            SettingsGroup(null) {
                SyncRow()
                GroupDivider()
                UpdateEntry()
            }
            AboutCard()
            Spacer(Modifier.height(24.dp + LocalBottomInset.current))
        }
    }
    editor?.let { (s, t) -> SourceEditorDialog(s, t, onDismiss = { editor = null }, onSaved = { editor = null; version++; Repo.refresh() }) }
}

@Composable
private fun key(v: Int, content: @Composable () -> Unit) = androidx.compose.runtime.key(v) { content() }

/**
 * 软件设计风格: Google Pixel (Material 3 Expressive, default) or iOS 27 (Liquid Glass). Applies at once to every
 * screen, the navigation bar, dialogs and controls; stored in the app settings.
 */
@Composable
private fun DesignStylePicker() {
    val style by Design.style.collectAsState()
    SettingsGroup(stringResource(R.string.design_style), footer = stringResource(R.string.design_style_note)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StyleOption(DesignStyle.PIXEL, stringResource(R.string.design_pixel), stringResource(R.string.design_pixel_note), style == DesignStyle.PIXEL)
            StyleOption(DesignStyle.IOS, stringResource(R.string.design_ios), stringResource(R.string.design_ios_note), style == DesignStyle.IOS)
        }
    }
}

@Composable
private fun RowScope.StyleOption(option: DesignStyle, title: String, note: String, selected: Boolean) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.weight(1f).clip(shape)
            .border(if (selected) 2.dp else 1.dp, if (selected) cs.primary else cs.outlineVariant, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = { Design.set(option) })
            .padding(10.dp),
    ) {
        StylePreview(option, Modifier.fillMaxWidth().height(96.dp))
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (selected) Icons.Filled.CheckCircle else Icons.Outlined.Circle, null, Modifier.size(18.dp),
                tint = if (selected) cs.primary else cs.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, color = cs.onSurface)
        }
        Text(note, Modifier.padding(top = 2.dp, start = 24.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 2)
    }
}

/** Miniature of each style: tonal cards over a docked pill-indicator bar, or grouped cards over a floating glass bar. */
@Composable
private fun StylePreview(option: DesignStyle, modifier: Modifier) {
    Canvas(modifier.clip(RoundedCornerShape(12.dp))) {
        val w = size.width
        val h = size.height
        if (option == DesignStyle.PIXEL) {
            drawRect(Color(0xFFF2EFE4))
            drawRoundRect(Color(0xFFE2DECB), topLeft = Offset(w * 0.08f, h * 0.10f), size = Size(w * 0.84f, h * 0.22f), cornerRadius = CornerRadius(14f))
            drawRoundRect(Color(0xFFE2DECB), topLeft = Offset(w * 0.08f, h * 0.38f), size = Size(w * 0.84f, h * 0.22f), cornerRadius = CornerRadius(14f))
            drawRect(Color(0xFFE8E4D6), topLeft = Offset(0f, h * 0.74f), size = Size(w, h * 0.26f))
            for (k in 0 until 4) {
                val cx = w * (0.125f + k * 0.25f)
                if (k == 0) drawRoundRect(Color(0xFFC8D49A), topLeft = Offset(cx - w * 0.08f, h * 0.79f), size = Size(w * 0.16f, h * 0.09f), cornerRadius = CornerRadius(h))
                drawCircle(Color(0xFF55593F), radius = h * 0.022f, center = Offset(cx, h * 0.835f))
            }
        } else {
            drawRect(Color(0xFFF2F2F7))
            drawRoundRect(Color.White, topLeft = Offset(w * 0.08f, h * 0.10f), size = Size(w * 0.84f, h * 0.42f), cornerRadius = CornerRadius(16f))
            drawLine(Color(0xFFD1D1D6), Offset(w * 0.14f, h * 0.31f), Offset(w * 0.92f, h * 0.31f), strokeWidth = 1.5f)
            val bar = Size(w * 0.80f, h * 0.17f)
            val at = Offset(w * 0.10f, h * 0.72f)
            drawRoundRect(Color.Black.copy(alpha = 0.07f), topLeft = at + Offset(0f, 3f), size = bar, cornerRadius = CornerRadius(h))
            drawRoundRect(Color.White.copy(alpha = 0.92f), topLeft = at, size = bar, cornerRadius = CornerRadius(h))
            drawRoundRect(Color(0xFF007AFF).copy(alpha = 0.16f), topLeft = at + Offset(bar.width * 0.03f, bar.height * 0.14f),
                size = Size(bar.width * 0.24f, bar.height * 0.72f), cornerRadius = CornerRadius(h))
            for (k in 0 until 4) {
                val cx = at.x + bar.width * (0.15f + k * 0.235f)
                drawCircle(if (k == 0) Color(0xFF007AFF) else Color(0xFF8E8E93), radius = h * 0.022f, center = Offset(cx, at.y + bar.height / 2))
            }
        }
    }
}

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
    ListItem(headlineContent = { Text(stringResource(R.string.auto_subtitles)) }, supportingContent = { Text(stringResource(R.string.auto_subtitles_note)) },
        trailingContent = { StyledSwitch(auto, { auto = it; Prefs.autoSubtitles = it }) })
    Text(stringResource(R.string.subtitle_languages), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium)
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("zh-Hans" to R.string.lang_hans, "zh-Hant" to R.string.lang_hant, "zh-bi" to R.string.lang_bilingual, "en" to R.string.lang_en).forEach { (code, label) ->
            StyledFilterChip(selected = code in langs, onClick = {
                langs = if (code in langs) langs - code else langs + code
                Prefs.subtitleLanguages = langs
            }, label = stringResource(label))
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
