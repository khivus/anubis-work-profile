package sgnv.anubis.app.ui.screens

import sgnv.anubis.app.i18n.AppText

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import sgnv.anubis.app.R
import sgnv.anubis.app.data.backup.ImportMode
import sgnv.anubis.app.shizuku.SHIZUKU_PACKAGE
import sgnv.anubis.app.shizuku.ShizukuStatus
import sgnv.anubis.app.ui.MainViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    onOpenRecovery: () -> Unit = {},
    onOpenJournal: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val shizukuStatus by viewModel.shizukuStatus.collectAsState()
    val launcherSafeMode by viewModel.launcherSafeMode.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(AppText.get(R.string.text_settings), style = typography.headlineSmall, fontWeight = FontWeight.Bold)

        Spacer(Modifier.height(24.dp))

        val languageContext = LocalContext.current
        val activity = generateSequence(languageContext as android.content.Context?) {
            (it as? android.content.ContextWrapper)?.baseContext
        }.filterIsInstance<android.app.Activity>().firstOrNull()
        val selectedLanguage = sgnv.anubis.app.i18n.AppLanguage.selected(languageContext)
        var languageMenuExpanded by remember { mutableStateOf(false) }
        androidx.compose.material3.ExposedDropdownMenuBox(
            expanded = languageMenuExpanded,
            onExpandedChange = { languageMenuExpanded = it },
            modifier = Modifier.fillMaxWidth()
        ) {
            androidx.compose.material3.OutlinedTextField(
                value = if (selectedLanguage == "ru") "Русский" else "English",
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                label = { Text(stringResource(R.string.settings_language)) },
                trailingIcon = {
                    androidx.compose.material3.ExposedDropdownMenuDefaults.TrailingIcon(languageMenuExpanded)
                },
                modifier = Modifier.menuAnchor().fillMaxWidth()
            )
            ExposedDropdownMenu(
                expanded = languageMenuExpanded,
                onDismissRequest = { languageMenuExpanded = false }
            ) {
                listOf("ru" to "Русский", "en" to "English").forEach { (tag, label) ->
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(label) },
                        onClick = {
                            languageMenuExpanded = false
                            if (tag != selectedLanguage) {
                                activity?.let { sgnv.anubis.app.i18n.AppLanguage.set(it, tag) }
                            }
                        }
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Text(stringResource(R.string.control_shortcuts), style = typography.titleMedium, fontWeight = FontWeight.Bold)
        listOf(
            "vpn" to R.string.control_vpn,
            "pause" to R.string.control_pause
        ).forEach { (action, labelId) ->
            val label = stringResource(labelId)
            TextButton(onClick = { viewModel.createControlShortcut(action) }) { Text(label) }
        }
        Spacer(Modifier.height(24.dp))
        val shelterPrefs = remember { sgnv.anubis.app.settings.AppSettings.prefs(languageContext) }
        var shelterEnabled by remember { mutableStateOf(shelterPrefs.getBoolean(
            sgnv.anubis.app.settings.AppSettings.KEY_SHELTER_FREEZE_BEFORE_VPN, false)) }
        var shelterDelay by remember { mutableStateOf(shelterPrefs.getInt(
            sgnv.anubis.app.settings.AppSettings.KEY_SHELTER_FREEZE_DELAY, 3).coerceIn(1, 30)) }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.shelter_freeze_setting), modifier = Modifier.weight(1f),
                        style = typography.titleMedium)
                    androidx.compose.material3.Switch(checked = shelterEnabled, onCheckedChange = {
                        shelterEnabled = it
                        shelterPrefs.edit().putBoolean(sgnv.anubis.app.settings.AppSettings.KEY_SHELTER_FREEZE_BEFORE_VPN, it).apply()
                    })
                }
                Text(stringResource(R.string.shelter_freeze_help), style = typography.bodySmall)
                if (shelterEnabled) {
                    var delayInput by androidx.compose.runtime.saveable.rememberSaveable(shelterDelay) {
                        mutableStateOf(shelterDelay.toString())
                    }
                    val seconds = delayInput.toIntOrNull()?.takeIf { it in 1..30 }
                    androidx.compose.material3.OutlinedTextField(
                        value = delayInput,
                        onValueChange = { if (it.length <= 2 && it.all { c -> c in '0'..'9' }) delayInput = it },
                        label = { Text(stringResource(R.string.shelter_delay_input)) },
                        supportingText = { Text("1–30") },
                        isError = delayInput.isNotEmpty() && seconds == null,
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                        )
                    )
                    TextButton(enabled = seconds != null && seconds != shelterDelay, onClick = {
                        seconds?.let {
                            shelterPrefs.edit().putInt(sgnv.anubis.app.settings.AppSettings.KEY_SHELTER_FREEZE_DELAY, it).apply()
                            shelterDelay = it
                        }
                    }) { Text(stringResource(R.string.shelter_delay_save)) }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        // Background monitoring
        Text(AppText.get(R.string.text_monitoring), style = typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))

        val bgMonitoring by viewModel.backgroundMonitoring.collectAsState()
        val paused by viewModel.paused.collectAsState()

        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(AppText.get(R.string.text_background_vpn_monitoring), style = typography.bodyMedium)
                    Text(
                        AppText.get(R.string.text_keeps_anubis_running_through_an_ongoing_notification) +
                            AppText.get(R.string.text_without_it_vpn_state_changes_may_be_handled_late) +
                            AppText.get(R.string.text_or_missed_while_the_application_is_closed_to_pause_reactions) +
                            AppText.get(R.string.text_use_pause_anubis_below),
                        style = typography.bodySmall,
                        color = colorScheme.onSurfaceVariant
                    )
                }
                androidx.compose.material3.Switch(
                    checked = bgMonitoring,
                    onCheckedChange = { viewModel.setBackgroundMonitoring(it) }
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.settings_pause_title),
                        style = typography.bodyMedium
                    )
                    Text(
                        stringResource(R.string.settings_pause_description),
                        style = typography.bodySmall,
                        color = colorScheme.onSurfaceVariant
                    )
                }
                androidx.compose.material3.Switch(
                    checked = paused,
                    onCheckedChange = { viewModel.setPaused(it) }
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.settings_launcher_safe_mode_title),
                        style = typography.bodyMedium
                    )
                    Text(
                        stringResource(R.string.settings_launcher_safe_mode_description),
                        style = typography.bodySmall,
                        color = colorScheme.onSurfaceVariant
                    )
                }
                androidx.compose.material3.Switch(
                    checked = launcherSafeMode,
                    onCheckedChange = { viewModel.setLauncherSafeMode(it) }
                )
            }
        }

        Spacer(Modifier.height(24.dp))

        // Shizuku status — clickable when not ready: opens Shizuku activity, the download page,
        // or requests permission depending on the state (issue #84).
        Text("Shizuku", style = typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        val shizukuContext = LocalContext.current
        val shizukuCardModifier = when (shizukuStatus) {
            ShizukuStatus.READY -> Modifier.fillMaxWidth()
            ShizukuStatus.NO_PERMISSION -> Modifier.fillMaxWidth().clickable { viewModel.requestShizukuPermission() }
            ShizukuStatus.NOT_RUNNING -> Modifier.fillMaxWidth().clickable {
                val launch = shizukuContext.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
                if (launch != null) shizukuContext.startActivity(launch)
            }
            ShizukuStatus.NOT_INSTALLED -> Modifier.fillMaxWidth().clickable {
                shizukuContext.startActivity(
                    Intent(Intent.ACTION_VIEW, SettingsScreenConstants.SHIZUKU_DOWNLOAD_URL.toUri())
                )
            }
        }
        Card(modifier = shizukuCardModifier) {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_shizuku_status_label), style = typography.bodyMedium)
                    if (shizukuStatus != ShizukuStatus.READY) {
                        val hintRes = when (shizukuStatus) {
                            ShizukuStatus.NOT_INSTALLED -> R.string.settings_shizuku_hint_not_installed
                            ShizukuStatus.NOT_RUNNING -> R.string.settings_shizuku_hint_not_running
                            ShizukuStatus.NO_PERMISSION -> R.string.settings_shizuku_hint_no_permission
                            ShizukuStatus.READY -> null
                        }
                        hintRes?.let {
                            Text(
                                stringResource(it),
                                style = typography.bodySmall,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Text(
                    stringResource(
                        when (shizukuStatus) {
                            ShizukuStatus.READY -> R.string.settings_shizuku_value_ready
                            ShizukuStatus.NO_PERMISSION -> R.string.settings_shizuku_value_no_permission
                            ShizukuStatus.NOT_RUNNING -> R.string.settings_shizuku_value_not_running
                            ShizukuStatus.NOT_INSTALLED -> R.string.settings_shizuku_value_not_installed
                        }
                    ),
                    style = typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (shizukuStatus == ShizukuStatus.READY) colorScheme.primary else colorScheme.error
                )
            }
        }

        Spacer(Modifier.height(24.dp))

        // Journal toggle — disable journaling entirely if user doesn't need it.
        // Existing entries stay viewable; only new appends are gated.
        val journalEnabled by viewModel.journalEnabled.collectAsState()
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.settings_journal_enabled_title),
                        style = typography.bodyMedium
                    )
                    Text(
                        stringResource(R.string.settings_journal_enabled_description),
                        style = typography.bodySmall,
                        color = colorScheme.onSurfaceVariant
                    )
                }
                androidx.compose.material3.Switch(
                    checked = journalEnabled,
                    onCheckedChange = { viewModel.setJournalEnabled(it) }
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // Journal viewer entry — kept available even when journaling is off so users
        // can still review and share previously captured entries.
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenJournal() }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.settings_journal_title),
                        style = typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        stringResource(R.string.settings_journal_description),
                        style = typography.bodySmall,
                        color = colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // Backup / restore — issue #131. Tunguska automation tokens are intentionally
        // excluded from export so the JSON file is safe to share or store unencrypted.
        var pendingImportUri by remember { mutableStateOf<Uri?>(null) }

        val exportLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri -> uri?.let { viewModel.exportConfig(it) } }

        val importLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri -> if (uri != null) pendingImportUri = uri }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    val date = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                    exportLauncher.launch("anubis-config-$date.json")
                }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(AppText.get(R.string.text_export_configuration), style = typography.bodyLarge, fontWeight = FontWeight.Medium)
                    Text(
                        AppText.get(R.string.text_save_groups_and_settings_to_a_json_file),
                        style = typography.bodySmall,
                        color = colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { importLauncher.launch(arrayOf("application/json")) }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(AppText.get(R.string.text_import_configuration), style = typography.bodyLarge, fontWeight = FontWeight.Medium)
                    Text(
                        AppText.get(R.string.text_restore_groups_and_settings_from_a_file),
                        style = typography.bodySmall,
                        color = colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant
                )
            }
        }

        pendingImportUri?.let { uri ->
            AlertDialog(
                onDismissRequest = { pendingImportUri = null },
                title = { Text(AppText.get(R.string.text_import_configuration)) },
                text = {
                    Text(
                        AppText.get(R.string.text_replace_clears_the_current_groups_and_applies_the_imported_config) +
                            AppText.get(R.string.text_merge_adds_only_applications_that_are_not_already_assigned) +
                            AppText.get(R.string.text_both_modes_apply_settings_from_the_file)
                    )
                },
                confirmButton = {
                    Row {
                        TextButton(onClick = {
                            viewModel.importConfig(uri, ImportMode.MERGE)
                            pendingImportUri = null
                        }) { Text(AppText.get(R.string.text_merge)) }
                        TextButton(onClick = {
                            viewModel.importConfig(uri, ImportMode.REPLACE)
                            pendingImportUri = null
                        }) { Text(AppText.get(R.string.text_replace)) }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingImportUri = null }) { Text(AppText.get(R.string.text_cancel)) }
                }
            )
        }

        Spacer(Modifier.height(12.dp))

        // Recovery entry
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenRecovery() }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.recovery_title),
                        style = typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        stringResource(R.string.settings_recovery_description),
                        style = typography.bodySmall,
                        color = colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(24.dp))

        // About
        Text(AppText.get(R.string.text_about), style = typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Anubis v${sgnv.anubis.app.BuildConfig.VERSION_NAME}",
                    style = typography.bodyLarge, fontWeight = FontWeight.Bold)
                Text(
                    AppText.get(R.string.text_manages_application_groups_and_vpn_connections_to_control_when_ap),
                    style = typography.bodySmall,
                    color = colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))

                val updateCheckEnabled by viewModel.updateCheckEnabled.collectAsState()
                val updateIncludePrereleases by viewModel.updateIncludePrereleases.collectAsState()
                val updateCheckInProgress by viewModel.updateCheckInProgress.collectAsState()
                val updateInfo by viewModel.updateInfo.collectAsState()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(AppText.get(R.string.text_check_for_updates), style = typography.bodyMedium)
                        Text(
                            AppText.get(R.string.text_check_automatically_at_startup),
                            style = typography.bodySmall,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                    androidx.compose.material3.Switch(
                        checked = updateCheckEnabled,
                        onCheckedChange = { viewModel.setUpdateCheckEnabled(it) }
                    )
                }

                // Nightly always follows the nightly channel; the beta switch does not apply.
                if (updateCheckEnabled && !sgnv.anubis.app.BuildConfig.IS_NIGHTLY) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(AppText.get(R.string.text_include_beta_versions), style = typography.bodyMedium)
                            Text(
                                AppText.get(R.string.text_notify_about_prerelease_builds),
                                style = typography.bodySmall,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                        androidx.compose.material3.Switch(
                            checked = updateIncludePrereleases,
                            onCheckedChange = { viewModel.setUpdateIncludePrereleases(it) }
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = { viewModel.checkForUpdatesNow() },
                        enabled = !updateCheckInProgress
                    ) {
                        Text(
                            if (updateCheckInProgress) AppText.get(R.string.text_checking_2) else AppText.get(R.string.text_check_now),
                            style = typography.labelMedium
                        )
                    }
                    updateInfo?.let { info ->
                        if (!info.isUpdateAvailable) {
                            Text(
                                AppText.get(R.string.text_you_have_the_latest_version),
                                style = typography.bodySmall,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                val context = LocalContext.current
                Column {
                    TextButton(onClick = {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, SettingsScreenConstants.GITHUB_URL.toUri())
                        )
                    }) {
                        Text("GitHub", style = typography.labelMedium)
                    }
                    TextButton(onClick = {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, SettingsScreenConstants.TELEGRAM_URL.toUri())
                        )
                    }) {
                        Text("Telegram", style = typography.labelMedium)
                    }
                }
            }
        }
    }
}

private object SettingsScreenConstants {
    const val SHIZUKU_DOWNLOAD_URL = "https://shizuku.rikka.app/download/"
    const val GITHUB_URL = "https://github.com/sogonov/anubis"
    const val TELEGRAM_URL = "https://t.me/anubis_app"
}
