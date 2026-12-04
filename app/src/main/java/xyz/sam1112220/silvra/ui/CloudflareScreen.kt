package xyz.sam1112220.silvra.ui

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import xyz.sam1112220.silvra.R
import xyz.sam1112220.silvra.core.net.CloudflareIp
import xyz.sam1112220.silvra.core.net.CloudflareRanges
import xyz.sam1112220.silvra.core.net.CloudflareScanner
import xyz.sam1112220.silvra.core.net.IpLiteral
import xyz.sam1112220.silvra.data.Repo
import java.util.Locale

/** One line under Settings → Sources that opens the Cloudflare Preferred IP screen. */
@Composable
fun CloudflareEntry(open: () -> Unit) {
    val s by CloudflareIp.settings.collectAsState()
    val active = s.enabled && IpLiteral.isValid(s.ip)
    ListItem(
        headlineContent = { Text(stringResource(R.string.cf_title)) },
        supportingContent = { Text(if (active) stringResource(R.string.cf_entry_note_on, s.ip) else stringResource(R.string.cf_entry_note_off)) },
        leadingContent = { Icon(Icons.Outlined.Bolt, null, tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) },
        modifier = Modifier.clickable(onClick = open),
    )
}

/** Human-readable KiB/s. */
fun speedText(kbps: Int): String = if (kbps >= 1024) String.format(Locale.ROOT, "%.1f MB", kbps / 1024.0) else "$kbps KB"

/**
 * Cloudflare Preferred IP: current IP with on / off and clear, a manual IP, and the auto-find benchmark with its
 * options and results. The benchmark runs in this screen's scope, so leaving the screen stops it.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CloudflareScreen(back: () -> Unit) {
    val c = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val settings by CloudflareIp.settings.collectAsState()
    val scan by CloudflareIp.scan.collectAsState()
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var manual by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var custom by remember { mutableStateOf(settings.customCandidates) }
    var importUrl by remember { mutableStateOf(settings.importUrl) }
    var importing by remember { mutableStateOf(false) }
    // An import replaces the stored candidates: show them.
    LaunchedEffect(settings.customCandidates) { custom = settings.customCandidates }
    fun saveCustom() { if (custom != settings.customCandidates) CloudflareIp.update { it.copy(customCandidates = custom) } }
    DisposableEffect(Unit) {
        onDispose {
            job?.cancel()
            saveCustom()
        }
    }
    val servers = CloudflareIp.servers()
    val valid = IpLiteral.isValid(settings.ip)
    val shown = if (scan.running || scan.top.isNotEmpty()) scan.top else settings.results

    GlassScreen(ambient = true, topBar = {
        StyledTopBar(title = { Text(stringResource(R.string.cf_title)) },
            navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, null) } })
    }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(LocalTopInset.current))
            // ---------------------------------------------------------- current IP
            ElevatedCard(Modifier.fillMaxWidth().padding(16.dp), colors = CardDefaults.elevatedCardColors(containerColor = cs.surfaceContainerHigh, contentColor = cs.onSurface)) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.cf_current)) },
                    supportingContent = {
                        Text(if (valid) settings.ip else stringResource(R.string.cf_none),
                            fontFamily = if (valid) FontFamily.Monospace else null, color = if (valid) cs.onSurface else cs.onSurfaceVariant)
                    },
                    leadingContent = { Icon(Icons.Outlined.Dns, null, tint = cs.primary) },
                    trailingContent = { StyledSwitch(checked = settings.enabled && valid, enabled = valid, onCheckedChange = { CloudflareIp.setEnabled(it) }) },
                    colors = ListItemDefaults.colors(containerColor = cs.surfaceContainerHigh),
                )
                Text(
                    when {
                        servers.isEmpty() -> stringResource(R.string.cf_no_servers)
                        valid && !settings.enabled -> stringResource(R.string.cf_paused)
                        else -> stringResource(R.string.cf_active_for, servers.joinToString(", ") { if (it.port == 443 || it.port == 80) it.host else "${it.host}:${it.port}" })
                    },
                    Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                )
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = settings.ip.isNotEmpty(), onClick = { CloudflareIp.clear(); message = c.getString(R.string.cf_cleared) }) {
                        Text(stringResource(R.string.cf_clear))
                    }
                }
            }

            // ---------------------------------------------------------- manual IP
            SectionHeader(stringResource(R.string.cf_manual))
            Column(Modifier.padding(horizontal = 16.dp)) {
                Field(stringResource(R.string.cf_manual), manual, { manual = it }, hint = stringResource(R.string.cf_manual_hint))
                Button(onClick = {
                    val ip = IpLiteral.normalize(manual)
                    message = when {
                        ip == null -> c.getString(R.string.cf_invalid_ip)
                        else -> {
                            CloudflareIp.select(ip)
                            manual = ""
                            if (ip.contains(':') || CloudflareRanges.isCloudflare(ip)) c.getString(R.string.cf_applied, ip)
                            else c.getString(R.string.cf_applied, ip) + " " + c.getString(R.string.cf_not_cloudflare, ip)
                        }
                    }
                }) { Text(stringResource(R.string.cf_apply)) }
            }
            message?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurface) }

            // ---------------------------------------------------------- auto-find options
            SectionHeader(stringResource(R.string.cf_scan_section))
            Text(stringResource(R.string.cf_sample), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium)
            val sizes = listOf(CloudflareIp.SAMPLE_QUICK to R.string.cf_sample_quick, CloudflareIp.SAMPLE_STANDARD to R.string.cf_sample_standard, CloudflareIp.SAMPLE_DEEP to R.string.cf_sample_deep)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                sizes.forEachIndexed { i, (n, label) ->
                    SegmentedButton(selected = settings.sampleSize == n, enabled = !scan.running, onClick = { CloudflareIp.update { it.copy(sampleSize = n) } },
                        shape = SegmentedButtonDefaults.itemShape(i, sizes.size)) { Text(stringResource(label) + " · " + n) }
                }
            }
            Text(stringResource(R.string.cf_ports), Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), style = MaterialTheme.typography.bodyMedium)
            FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StyledFilterChip(selected = settings.ports.isEmpty(), enabled = !scan.running, onClick = { CloudflareIp.update { it.copy(ports = emptyList()) } },
                    label = stringResource(R.string.cf_ports_auto, CloudflareIp.autoPorts().joinToString(", ") { it.first.toString() }))
                CloudflareRanges.HTTPS_PORTS.forEach { p ->
                    StyledFilterChip(selected = p in settings.ports, enabled = !scan.running, onClick = {
                        CloudflareIp.update { s -> s.copy(ports = if (p in s.ports) s.ports - p else (s.ports + p).takeLast(3)) }
                    }, label = p.toString())
                }
            }
            Text(stringResource(R.string.cf_ports_note), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            ListItem(headlineContent = { Text(stringResource(R.string.cf_builtin)) }, supportingContent = { Text(stringResource(R.string.cf_builtin_note)) },
                trailingContent = { StyledSwitch(settings.builtInRanges, { on -> CloudflareIp.update { it.copy(builtInRanges = on) } }, enabled = !scan.running) })
            ListItem(headlineContent = { Text(stringResource(R.string.cf_speed_test)) }, supportingContent = { Text(stringResource(R.string.cf_speed_test_note)) },
                trailingContent = { StyledSwitch(settings.speedTest, { on -> CloudflareIp.update { it.copy(speedTest = on) } }, enabled = !scan.running) })
            Column(Modifier.padding(horizontal = 16.dp)) {
                OutlinedTextField(
                    value = custom, onValueChange = { custom = it }, label = { Text(stringResource(R.string.cf_custom)) },
                    placeholder = { Text(stringResource(R.string.cf_custom_hint)) }, minLines = 3, maxLines = 8, enabled = !scan.running,
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = cs.onSurface, unfocusedTextColor = cs.onSurface,
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, disabledContainerColor = Color.Transparent),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                )
                val parsed = remember(custom) { CloudflareRanges.parseList(custom) }
                if (custom.isNotBlank()) Text(stringResource(R.string.cf_custom_count, parsed.ips.size, parsed.cidrs.size), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                OutlinedTextField(
                    value = importUrl, onValueChange = { importUrl = it }, label = { Text(stringResource(R.string.cf_import_url)) }, singleLine = true,
                    placeholder = { Text("https://…/ips.txt") }, enabled = !scan.running,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = cs.onSurface, unfocusedTextColor = cs.onSurface,
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, disabledContainerColor = Color.Transparent),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                )
                OutlinedButton(enabled = !importing && !scan.running && importUrl.isNotBlank(), onClick = {
                    importing = true
                    scope.launch {
                        message = try {
                            val p = CloudflareIp.importCandidates(importUrl, Repo.userAgent)
                            c.getString(R.string.cf_imported, p.ips.size, p.cidrs.size)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (t: Throwable) {
                            c.getString(R.string.cf_import_failed, t.message ?: t.javaClass.simpleName)
                        } finally {
                            importing = false
                        }
                    }
                }) { Text(stringResource(R.string.cf_import)) }
            }

            // ---------------------------------------------------------- run
            Column(Modifier.padding(16.dp)) {
                if (scan.running) {
                    OutlinedButton(onClick = { job?.cancel() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.cf_stop)) }
                } else {
                    Button(onClick = {
                        saveCustom()
                        message = null
                        job = scope.launch { CloudflareIp.runScan(Repo.userAgent) }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.Bolt, null, Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.cf_auto_find))
                    }
                }
                ScanStatus(scan)
                if (scan.running) Text(stringResource(R.string.cf_leave_note), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                else if (settings.lastScanAt > 0) Text(stringResource(R.string.cf_last_scan,
                    DateUtils.getRelativeTimeSpanString(settings.lastScanAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()),
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }

            // ---------------------------------------------------------- results
            if (shown.isNotEmpty()) {
                SectionHeader(stringResource(R.string.cf_results))
                Text(stringResource(R.string.cf_pick_note), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                shown.forEach { r ->
                    ResultRow(r, inUse = settings.enabled && r.ip == settings.ip, enabled = !scan.running) {
                        CloudflareIp.select(r.ip)
                        message = c.getString(R.string.cf_applied, r.ip)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ScanStatus(scan: CloudflareIp.ScanState) {
    val cs = MaterialTheme.colorScheme
    if (scan.running) {
        val fraction = if (scan.total > 0) scan.done.toFloat() / scan.total else 0f
        if (scan.phase == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
        else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
        Text(
            when (scan.phase) {
                null -> stringResource(R.string.cf_phase_preparing)
                CloudflareScanner.Phase.LATENCY -> stringResource(R.string.cf_phase_latency, scan.done, scan.total, scan.reachable)
                CloudflareScanner.Phase.SPEED -> stringResource(R.string.cf_phase_speed, scan.done + 1, scan.total)
                CloudflareScanner.Phase.VERIFY -> stringResource(R.string.cf_phase_verify)
            },
            Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = cs.onSurface,
        )
        return
    }
    val text = when (scan.note) {
        CloudflareIp.Note.NONE -> null
        CloudflareIp.Note.SELECTED -> stringResource(R.string.cf_done_selected, scan.detail.orEmpty())
        CloudflareIp.Note.NOTHING_REACHABLE -> stringResource(R.string.cf_done_nothing)
        CloudflareIp.Note.NOT_VERIFIED -> stringResource(R.string.cf_done_unverified, scan.detail.orEmpty())
        CloudflareIp.Note.NO_CANDIDATES -> stringResource(R.string.cf_done_no_candidates)
        CloudflareIp.Note.CANCELLED -> stringResource(R.string.cf_done_cancelled)
        CloudflareIp.Note.FAILED -> stringResource(R.string.cf_done_failed, scan.detail.orEmpty())
    }
    text?.let {
        Text(it, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium,
            color = if (scan.note == CloudflareIp.Note.SELECTED) cs.primary else if (scan.note == CloudflareIp.Note.CANCELLED) cs.onSurfaceVariant else cs.error)
    }
}

@Composable
private fun ResultRow(r: CloudflareScanner.Result, inUse: Boolean, enabled: Boolean, onPick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ListItem(
        headlineContent = { Text(r.ip, fontFamily = FontFamily.Monospace, fontWeight = if (inUse) FontWeight.SemiBold else FontWeight.Normal) },
        supportingContent = {
            Column {
                Text(stringResource(R.string.cf_result_line, r.lossPercent, r.tcpMs, r.tlsMs))
                when {
                    r.speedKBps > 0 -> Text(stringResource(R.string.cf_speed_value, speedText(r.speedKBps)), color = cs.primary)
                    r.speedKBps == 0 -> Text(stringResource(R.string.cf_speed_failed), color = cs.error)
                }
            }
        },
        leadingContent = { if (inUse) Icon(Icons.Outlined.CheckCircle, null, tint = cs.primary) else Spacer(Modifier.size(24.dp)) },
        trailingContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (r.verified == true) AssistChip(onClick = {}, label = { Text(stringResource(R.string.cf_verified)) }, enabled = false)
                if (inUse) Text(stringResource(R.string.cf_in_use), color = cs.primary, style = MaterialTheme.typography.labelMedium)
            }
        },
        modifier = Modifier.clickable(enabled = enabled, onClick = onPick),
    )
}
