package sgnv.anubis.app.ui.screens

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import sgnv.anubis.app.R
import sgnv.anubis.app.ui.MainViewModel

@Composable
fun BatchShortcutsDialog(keys: List<String>, viewModel: MainViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var index by rememberSaveable { mutableIntStateOf(0) }
    val current = keys.getOrNull(index)
    val action = context.packageName + ".SHORTCUT_PINNED"
    DisposableEffect(context, current) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.getStringExtra("key") == current) index++
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.batch_shortcuts)) },
        text = { Text(if (current == null) stringResource(R.string.batch_shortcuts_done)
            else stringResource(R.string.batch_shortcuts_progress, index + 1, keys.size, viewModel.appLabel(current))) },
        confirmButton = {
            TextButton(onClick = {
                if (current == null) onDismiss()
                else {
                    val callback = PendingIntent.getBroadcast(context, current.hashCode(),
                        Intent(action).setPackage(context.packageName).putExtra("key", current),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    viewModel.createShortcut(current, callback.intentSender)
                }
            }) { Text(stringResource(if (current == null) R.string.common_done else R.string.batch_shortcuts_add)) }
        },
        dismissButton = {
            if (current != null) TextButton(onClick = { index++ }) { Text(stringResource(R.string.batch_shortcuts_skip)) }
        })
}