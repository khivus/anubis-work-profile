package sgnv.anubis.app.update

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import sgnv.anubis.app.BuildConfig
import sgnv.anubis.app.R
import sgnv.anubis.app.i18n.AppText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdatesScreen(updater: UpdateController, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state by updater.state.collectAsState()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val info = state.info?.takeIf { it.isUpdateAvailable }
    val notes = info?.releaseNotes.orEmpty()
    val blocks = remember(notes) { ReleaseMarkdown.blocks(notes) }
    val busy = state.operation != null
    val open: (String) -> Unit = { updater.openRelease(context, it) }
    val versionPrefix = if (BuildConfig.IS_NIGHTLY) "" else "v"
    val current = if (BuildConfig.IS_NIGHTLY) "nightly ${BuildConfig.NIGHTLY_SHA}" else BuildConfig.VERSION_NAME

    Column(modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(AppText.get(R.string.update_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, AppText.get(R.string.update_back))
                }
            },
        )
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(AppText.get(R.string.text_current_version, versionPrefix, current))
            }
            item {
                UpdatePreference(
                    R.string.text_check_automatically_at_startup, state.automatic,
                    onChange = updater::setAutomatic,
                )
            }
            if (!BuildConfig.IS_NIGHTLY) {
                item {
                    UpdatePreference(
                        R.string.text_include_beta_versions, state.previews,
                        enabled = !busy, onChange = updater::setPreviews,
                    )
                }
            }
            if (info != null) {
                item {
                    Text(
                        AppText.get(R.string.text_update_available, versionPrefix, info.latestVersion),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                items(blocks) { ReleaseNoteBlock(it, open) }
                item {
                    TextButton(onClick = { open(info.releaseUrl) }) {
                        Text(AppText.get(R.string.text_open_release))
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val message = when (state.operation) {
                UpdateOperation.CHECKING -> AppText.get(R.string.text_checking_2)
                UpdateOperation.DOWNLOADING -> AppText.get(R.string.update_downloading, state.progress)
                UpdateOperation.VERIFYING -> AppText.get(R.string.update_verifying)
                null -> when {
                    state.message != null -> AppText.get(checkNotNull(state.message))
                    state.ready -> AppText.get(R.string.update_ready)
                    info != null && info.asset == null -> AppText.get(R.string.update_no_apk)
                    else -> null
                }
            }
            if (message != null) Text(message, style = MaterialTheme.typography.bodyMedium)
            if (state.operation == UpdateOperation.DOWNLOADING) {
                LinearProgressIndicator(progress = { state.progress / 100f }, modifier = Modifier.fillMaxWidth())
            } else if (busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (info?.asset != null) {
                Button(
                    onClick = { if (state.ready) updater.install(context, lifecycle) else updater.download() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                ) {
                    Text(AppText.get(if (state.ready) R.string.update_install else R.string.update_download))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.operation == UpdateOperation.DOWNLOADING) {
                    TextButton(onClick = updater::cancelDownload) { Text(AppText.get(R.string.update_cancel)) }
                } else {
                    TextButton(onClick = { updater.check() }, enabled = !busy) {
                        Text(AppText.get(R.string.text_check_now))
                    }
                    if (info != null && state.showBadge) {
                        TextButton(onClick = updater::skip, enabled = !busy) {
                            Text(AppText.get(R.string.update_skip))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdatePreference(label: Int, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(AppText.get(label), modifier = Modifier.weight(1f))
        Switch(checked = checked, enabled = enabled, onCheckedChange = onChange)
    }
}

@Composable
private fun ReleaseNoteBlock(block: MarkdownBlock, open: (String) -> Unit) {
    when (block) {
        is MarkdownBlock.Line -> {
            val style = when (block.heading) {
                1 -> MaterialTheme.typography.headlineSmall
                2 -> MaterialTheme.typography.titleLarge
                in 3..6 -> MaterialTheme.typography.titleMedium
                else -> MaterialTheme.typography.bodyMedium
            }
            MarkdownText(
                block.text,
                open,
                Modifier.padding(start = if (block.quote) 16.dp else 0.dp),
                style,
            )
        }
        is MarkdownBlock.Code -> Text(
            block.text,
            Modifier.horizontalScroll(rememberScrollState()).padding(8.dp),
            fontFamily = FontFamily.Monospace,
        )
        is MarkdownBlock.Table -> Column(Modifier.horizontalScroll(rememberScrollState())) {
            block.rows.forEachIndexed { index, row ->
                Row {
                    row.forEach { cell ->
                        val style = MaterialTheme.typography.bodySmall
                        MarkdownText(
                            cell, open, Modifier.width(160.dp).padding(8.dp),
                            if (index == 0) style.copy(fontWeight = FontWeight.Bold) else style,
                        )
                    }
                }
                HorizontalDivider()
            }
        }
        MarkdownBlock.Divider -> HorizontalDivider()
        MarkdownBlock.Truncated -> Text(AppText.get(R.string.update_notes_truncated))
    }
}

@Composable
private fun MarkdownText(
    value: String,
    open: (String) -> Unit,
    modifier: Modifier,
    style: androidx.compose.ui.text.TextStyle,
) {
    val colors = MaterialTheme.colorScheme
    val text = remember(value, colors) {
        buildAnnotatedString {
            ReleaseMarkdown.spans(value).forEach { span ->
                val url = span.url
                if (url != null) pushStringAnnotation("url", url)
                withStyle(
                    SpanStyle(
                        fontWeight = if (span.bold) FontWeight.Bold else null,
                        fontStyle = if (span.italic) FontStyle.Italic else null,
                        fontFamily = if (span.code) FontFamily.Monospace else null,
                        color = if (url != null) colors.primary else colors.onSurface,
                        textDecoration = if (url != null) TextDecoration.Underline else null,
                    )
                ) { append(span.text) }
                if (url != null) pop()
            }
        }
    }
    if (text.getStringAnnotations("url", 0, text.length).isEmpty()) {
        Text(text, modifier, style = style)
    } else {
        ClickableText(text, modifier, style = style) { offset ->
            text.getStringAnnotations("url", offset, offset).firstOrNull()?.let { open(it.item) }
        }
    }
}
