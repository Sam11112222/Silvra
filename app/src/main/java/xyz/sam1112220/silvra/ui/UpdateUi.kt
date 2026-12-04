package xyz.sam1112220.silvra.ui

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import xyz.sam1112220.silvra.R
import xyz.sam1112220.silvra.core.update.UpdateException
import xyz.sam1112220.silvra.core.update.Updater

/** Settings row: "检查更新" with the installed version; tapping runs a manual check. */
@Composable
fun UpdateEntry() {
    val s by Updater.state.collectAsState()
    val checking = s == Updater.State.Checking
    ListItem(
        headlineContent = { Text(stringResource(R.string.update_check)) },
        supportingContent = { Text(if (checking) stringResource(R.string.update_checking) else stringResource(R.string.update_current, Updater.current)) },
        leadingContent = { Icon(Icons.Outlined.SystemUpdate, null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = { if (checking) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) },
        modifier = Modifier.clickable(enabled = !checking) { Updater.checkNow() },
    )
}

/** Chinese / English message for an update failure. */
fun updateMessage(c: Context, e: UpdateException): String = when (e.kind) {
    UpdateException.Kind.NETWORK -> c.getString(R.string.update_err_network)
    UpdateException.Kind.TIMEOUT -> c.getString(R.string.update_err_timeout)
    UpdateException.Kind.NOT_FOUND -> c.getString(R.string.update_err_not_found)
    UpdateException.Kind.RATE_LIMITED -> c.getString(R.string.update_err_rate_limit)
    UpdateException.Kind.NO_APK -> c.getString(R.string.update_err_no_apk)
    UpdateException.Kind.HTTP -> c.getString(R.string.update_err_http, e.code)
    UpdateException.Kind.STORAGE -> c.getString(R.string.update_err_storage)
    UpdateException.Kind.INCOMPLETE -> c.getString(R.string.update_err_incomplete)
    UpdateException.Kind.WRONG_PACKAGE -> c.getString(R.string.update_err_wrong_package)
    UpdateException.Kind.NOT_NEWER -> c.getString(R.string.update_err_not_newer)
    UpdateException.Kind.INSTALL_FAILED -> c.getString(R.string.update_err_install)
}

/**
 * The update dialogs (Material 3, touch-friendly): new version with scrollable release notes, live download progress
 * with speed and cancel, permission hint for "install unknown apps", and clear failure messages with retry.
 */
@Composable
fun UpdateDialog() {
    val s by Updater.state.collectAsState()
    val c = LocalContext.current
    val activity = c as? Activity
    val appName = stringResource(R.string.app_name)
    when (val st = s) {
        Updater.State.Idle, Updater.State.Checking -> {}
        is Updater.State.UpToDate -> StyledAlertDialog(
            onDismissRequest = { Updater.dismiss() },
            title = { Text(stringResource(R.string.update_up_to_date_title)) },
            text = { Text(stringResource(R.string.update_up_to_date, st.current)) },
            confirmButton = { TextButton(onClick = { Updater.dismiss() }) { Text(stringResource(R.string.update_ok)) } },
        )
        is Updater.State.Available -> StyledAlertDialog(
            onDismissRequest = { Updater.dismiss() },
            icon = { Icon(Icons.Outlined.SystemUpdate, null) },
            title = { Text(stringResource(R.string.update_found_title, st.release.version)) },
            text = {
                Column {
                    Text(stringResource(R.string.update_notes), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Box(Modifier.padding(top = 8.dp).heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                        Text(st.release.notes.ifEmpty { stringResource(R.string.update_no_notes) }, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (st.release.apkSize > 0) Text(Updater.size(st.release.apkSize), Modifier.padding(top = 8.dp),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { Button(onClick = { Updater.download(c, st.release) }) { Text(stringResource(R.string.update_now)) } },
            dismissButton = { TextButton(onClick = { Updater.dismiss() }) { Text(stringResource(R.string.update_later)) } },
        )
        is Updater.State.Downloading -> StyledAlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            title = { Text(stringResource(R.string.update_found_title, st.release.version)) },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    Text(if (st.percent >= 0) stringResource(R.string.update_downloading, st.percent) else stringResource(R.string.update_downloading_plain))
                    if (st.percent >= 0) LinearProgressIndicator(progress = { st.percent / 100f }, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp))
                    else LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
                    Text(stringResource(R.string.update_progress_detail, Updater.size(st.done), if (st.total > 0) Updater.size(st.total) else "?", Updater.size(st.bytesPerSecond)),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { Updater.cancelDownload() }) { Text(stringResource(R.string.update_cancel)) } },
        )
        is Updater.State.Ready -> {
            // Straight to the system installer when the download finishes (once; the dialog stays for a retry).
            LaunchedEffect(st.file, st.launched) { if (!st.launched) activity?.let(Updater::install) }
            StyledAlertDialog(
                onDismissRequest = { Updater.dismiss() },
                title = { Text(stringResource(R.string.update_ready_title)) },
                text = { Text(stringResource(R.string.update_ready_text, st.release.version)) },
                confirmButton = { Button(onClick = { activity?.let(Updater::install) }) { Text(stringResource(R.string.update_install)) } },
                dismissButton = { TextButton(onClick = { Updater.dismiss() }) { Text(stringResource(R.string.update_later)) } },
            )
        }
        is Updater.State.NeedsPermission -> StyledAlertDialog(
            onDismissRequest = { Updater.dismiss() },
            title = { Text(stringResource(R.string.update_permission_title)) },
            text = { Text(if (st.settingsMissing) stringResource(R.string.update_permission_missing, appName) else stringResource(R.string.update_permission_text, appName)) },
            confirmButton = { Button(onClick = { activity?.let(Updater::install) }) { Text(stringResource(R.string.update_permission_open)) } },
            dismissButton = { TextButton(onClick = { Updater.dismiss() }) { Text(stringResource(R.string.update_cancel)) } },
        )
        is Updater.State.Failed -> StyledAlertDialog(
            onDismissRequest = { Updater.dismiss() },
            title = { Text(stringResource(R.string.update_failed_title)) },
            text = { Text(updateMessage(c, st.error)) },
            confirmButton = {
                Button(onClick = { st.release?.let { Updater.download(c, it) } ?: Updater.checkNow() }) { Text(stringResource(R.string.update_retry)) }
            },
            dismissButton = { TextButton(onClick = { Updater.dismiss() }) { Text(stringResource(R.string.update_close)) } },
        )
    }
}
