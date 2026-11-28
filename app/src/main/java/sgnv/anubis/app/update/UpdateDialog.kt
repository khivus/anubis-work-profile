package sgnv.anubis.app.update

import sgnv.anubis.app.R

import sgnv.anubis.app.i18n.AppText

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import sgnv.anubis.app.BuildConfig

@Composable
fun UpdateDialog(
    info: UpdateInfo,
    onDismiss: () -> Unit,
    onSkip: () -> Unit,
) {
    val context = LocalContext.current
    // Nightly versions read "nightly <sha>", not a number.
    val versionPrefix = if (BuildConfig.IS_NIGHTLY) "" else "v"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(AppText.get(R.string.text_update_available, versionPrefix, info.latestVersion)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    AppText.get(R.string.text_current_version, versionPrefix, info.currentVersion),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (info.releaseNotes.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        info.releaseNotes,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val url = info.apkUrl ?: info.releaseUrl
                context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                onDismiss()
            }) { Text(if (info.apkUrl != null) AppText.get(R.string.text_download_apk) else AppText.get(R.string.text_open_release)) }
        },
        dismissButton = {
            TextButton(onClick = onSkip) { Text(AppText.get(R.string.text_skip)) }
        },
    )
}
