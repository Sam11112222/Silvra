package xyz.sam1112220.silvra.ui

import androidx.compose.foundation.layout.Spacer
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import xyz.sam1112220.silvra.core.net.CloudflareIp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.sam1112220.silvra.BuildConfig
import xyz.sam1112220.silvra.R
import xyz.sam1112220.silvra.core.Silvra
import xyz.sam1112220.silvra.core.model.MediaItem
import xyz.sam1112220.silvra.core.model.SourceConfig
import xyz.sam1112220.silvra.core.vfs.SmbVfs
import xyz.sam1112220.silvra.data.Repo

/** VidHub-style poster: 2:3 artwork with rounded corners, title (and year) underneath, optional progress bar. */
@Composable
fun Poster(item: MediaItem, width: Dp, onClick: () -> Unit, progress: Float = 0f) {
    Column(Modifier.width(width).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().height(width * 1.5f).clip(RoundedCornerShape(10.dp))
            .background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.surfaceVariant)))) {
            Text(item.title, Modifier.align(Alignment.Center).padding(8.dp), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 4, overflow = TextOverflow.Ellipsis)
            item.posterUrl?.let { AsyncImage(model = it, contentDescription = item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            if (progress > 0f) LinearProgressIndicator(progress = { progress }, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp))
        }
        Text(item.title, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (item.year > 0) Text(item.year.toString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    if (isIos()) {
        // iOS: small grey caption above a group.
        Text(text.uppercase(), modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, letterSpacing = 0.3.sp)
        return
    }
    Text(text, modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
}

@Composable
fun Field(label: String, value: String, onChange: (String) -> Unit, password: Boolean = false, hint: String? = null, number: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        placeholder = hint?.let { { Text(it) } },
        // Every role spelled out from the theme so input text, hints and outlines stay readable in dark mode.
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = cs.onSurface, unfocusedTextColor = cs.onSurface, disabledTextColor = cs.onSurface.copy(alpha = 0.38f),
            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, disabledContainerColor = Color.Transparent,
            cursorColor = cs.primary, focusedBorderColor = cs.primary, unfocusedBorderColor = cs.outline,
            focusedLabelColor = cs.primary, unfocusedLabelColor = cs.onSurfaceVariant,
            focusedPlaceholderColor = cs.onSurfaceVariant, unfocusedPlaceholderColor = cs.onSurfaceVariant,
            errorBorderColor = cs.error, errorLabelColor = cs.error,
        ),
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = when { password -> KeyboardType.Password; number -> KeyboardType.Number; else -> KeyboardType.Uri }),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
}

/** Add / edit an SMB or AList source; "Test and save" lists the folder before storing anything. */
@Composable
fun SourceEditorDialog(source: SourceConfig?, type: SourceConfig.Type, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(source?.name ?: "") }
    var host by remember { mutableStateOf(source?.host ?: "") }
    var share by remember { mutableStateOf(source?.share ?: "") }
    var url by remember { mutableStateOf(source?.url ?: "") }
    var folder by remember { mutableStateOf(source?.folder ?: "") }
    var user by remember { mutableStateOf(source?.user ?: "") }
    var password by remember { mutableStateOf(source?.password ?: "") }
    var domain by remember { mutableStateOf(source?.domain ?: "") }
    var cloudflare by remember { mutableStateOf(source?.isCloudflareProxied ?: false) }
    var result by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val c = LocalContext.current
    StyledAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (type == SourceConfig.Type.SMB) R.string.source_smb else R.string.source_alist)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Field(stringResource(R.string.field_name), name, { name = it })
                if (type == SourceConfig.Type.SMB) {
                    Field(stringResource(R.string.field_host), host, { host = it }, hint = "192.168.1.20")
                    Field(stringResource(R.string.field_share), share, { share = it }, hint = "Movies")
                } else Field(stringResource(R.string.field_alist_url), url, { url = it }, hint = "http://192.168.1.10:5244")
                Field(stringResource(R.string.field_folder), folder, { folder = it })
                Field(stringResource(R.string.field_user), user, { user = it })
                Field(stringResource(R.string.field_password), password, { password = it }, password = true)
                if (type == SourceConfig.Type.SMB) Field(stringResource(R.string.field_domain), domain, { domain = it })
                if (type == SourceConfig.Type.ALIST) {
                    // Orange-cloud servers: DNS for this host answers with the Cloudflare preferred IP from Settings.
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.cf_proxied_toggle)) },
                        supportingContent = {
                            val bareIp = cloudflare && SourceConfig(type = type, name = "", url = url).let { CloudflareIp.serverOf(it) == null && it.alistBase().isNotEmpty() }
                            Text(stringResource(if (bareIp) R.string.cf_proxied_needs_domain else R.string.cf_proxied_note),
                                color = if (bareIp) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        },
                        trailingContent = { StyledSwitch(checked = cloudflare, onCheckedChange = { cloudflare = it }) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { cloudflare = !cloudflare },
                    )
                    Text(stringResource(R.string.alist_note), style = MaterialTheme.typography.bodySmall)
                }
                result?.let { Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                val s = SourceConfig(id = source?.id ?: java.util.UUID.randomUUID().toString(), type = type,
                    name = name.ifBlank { if (type == SourceConfig.Type.SMB) "$host/$share" else url }, host = host, share = share,
                    domain = domain, user = user, password = password, url = url, folder = folder,
                    isCloudflareProxied = type == SourceConfig.Type.ALIST && cloudflare).normalized()
                if (!s.isComplete()) { result = c.getString(R.string.field_missing); return@TextButton }
                busy = true
                result = null
                scope.launch {
                    // Connection test on IO only; every failure (timeout, bad share, wrong password…) becomes a message.
                    val err = withContext(Dispatchers.IO) {
                        try {
                            if (s.type == SourceConfig.Type.SMB) SmbVfs(s).list(s.rootUrl()) else Repo.alistClient(s).list("/" + SourceConfig.trimSlashes(s.folder))
                            null
                        } catch (t: Throwable) { Repo.friendly(t) }
                    }
                    busy = false
                    if (err == null) {
                        Repo.saveSources(Repo.sources().filter { it.id != s.id } + s)
                        onSaved()
                    } else result = err
                }
            }) { Text(stringResource(if (busy) R.string.testing else R.string.test_and_save)) }
        },
        dismissButton = {
            Row {
                if (source != null) TextButton(onClick = { Repo.saveSources(Repo.sources().filter { it.id != source.id }); onSaved() }) { Text(stringResource(R.string.remove)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

/** About card (Material 3): name and version, developer, links that open or copy. */
@Composable
fun AboutCard() {
    val c = LocalContext.current
    val version = try { c.packageManager.getPackageInfo(c.packageName, 0).versionName } catch (t: Throwable) { BuildConfig.VERSION_NAME }
    val rows: @Composable () -> Unit = {
        ListItem(headlineContent = { Text(stringResource(R.string.app_name) + "  " + version, fontWeight = FontWeight.SemiBold) },
            supportingContent = { Text(stringResource(R.string.about_developer, Silvra.DEVELOPER)) },
            leadingContent = { Icon(Icons.Outlined.Info, null) })
        GroupDivider(56.dp)
        LinkRow(stringResource(R.string.about_blog), Silvra.BLOG_URL, Silvra.BLOG_URL)
        GroupDivider(56.dp)
        LinkRow(stringResource(R.string.about_bilibili), Silvra.BILIBILI_LABEL, Silvra.BILIBILI_URL)
    }
    // Pixel: tonal secondary card. iOS: a Liquid Glass group like the rest of Settings.
    if (isIos()) {
        SettingsGroup(null) { rows() }
        Spacer(Modifier.height(16.dp))
        return
    }
    Card(Modifier.fillMaxWidth().padding(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(vertical = 8.dp)) { rows() }
    }
}

@Composable
private fun LinkRow(label: String, text: String, url: String) {
    val c = LocalContext.current
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = { Text(text) },
        trailingContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = { copy(c, url) }) { Icon(Icons.Outlined.ContentCopy, stringResource(R.string.copy_link)) }
                IconButton(onClick = { openLink(c, url) }) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(R.string.open_link)) }
            }
        },
        modifier = Modifier.clickable { openLink(c, url) },
    )
}

/** Opens a link in the browser (or the Bilibili app for b23.tv); never crashes without a browser. */
fun openLink(c: Context, url: String) {
    try {
        c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (t: Throwable) {
        Toast.makeText(c, c.getString(R.string.no_browser, url), Toast.LENGTH_LONG).show()
    }
}

fun copy(c: Context, text: String) {
    try {
        (c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("link", text))
        Toast.makeText(c, R.string.copied, Toast.LENGTH_SHORT).show()
    } catch (t: Throwable) { }
}
