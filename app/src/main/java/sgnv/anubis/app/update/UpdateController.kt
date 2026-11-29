package sgnv.anubis.app.update

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import sgnv.anubis.app.AnubisApp
import sgnv.anubis.app.BuildConfig
import sgnv.anubis.app.R

enum class UpdateOperation { CHECKING, DOWNLOADING, VERIFYING }

data class UpdateState(
    val automatic: Boolean,
    val previews: Boolean,
    val info: UpdateInfo? = null,
    val operation: UpdateOperation? = null,
    val progress: Int = 0,
    val ready: Boolean = false,
    val showBadge: Boolean = false,
    val message: Int? = null,
)

class UpdateController(private val context: AnubisApp, private val scope: CoroutineScope) {
    val currentVersion = if (BuildConfig.IS_NIGHTLY) {
        "nightly ${context.versionName.substringAfter("-nightly.")}"
    } else {
        context.versionName
    }
    private val apk = UpdateApk(context)
    private val mutableState = MutableStateFlow(
        UpdateState(UpdateChecker.isEnabled(context), UpdateChecker.isIncludePrereleases(context, context.versionName))
    )
    val state = mutableState.asStateFlow()
    private var job: Job? = null

    init {
        scope.launch {
            delay(5000)
            if (state.value.automatic && state.value.info == null) check(force = false)
        }
    }

    fun setAutomatic(enabled: Boolean) {
        UpdateChecker.setEnabled(context, enabled)
        mutableState.update { it.copy(automatic = enabled) }
    }

    fun setPreviews(enabled: Boolean) {
        if (job?.isCompleted == false) return
        UpdateChecker.setIncludePrereleases(context, enabled)
        mutableState.update {
            it.copy(previews = enabled, info = null, ready = false, showBadge = false, message = null)
        }
        check()
    }

    fun check(force: Boolean = true) {
        if (!force && !UpdateChecker.isDue(context)) return
        run(UpdateOperation.CHECKING, R.string.update_check_failed, quiet = !force) {
            val info = UpdateChecker.check(context, currentVersion, state.value.previews)
            val asset = info?.asset
            val ready = asset != null && info.isUpdateAvailable && apk.hasCached(asset) && try {
                apk.verifyCached(info)
                true
            } catch (_: ApkException) {
                false
            }
            mutableState.update {
                it.copy(
                    info = info,
                    ready = ready,
                    showBadge = info != null && UpdateChecker.shouldNotify(context, info),
                    message = when {
                        info == null -> R.string.update_no_release
                        !info.isUpdateAvailable -> R.string.text_you_have_the_latest_version
                        else -> null
                    },
                )
            }
        }
    }

    fun skip() {
        val info = state.value.info ?: return
        UpdateChecker.skipVersion(context, info.latestVersion)
        mutableState.update { it.copy(showBadge = false) }
    }

    fun download() {
        val info = state.value.info?.takeIf { it.isUpdateAvailable && it.asset != null } ?: return
        run(UpdateOperation.DOWNLOADING, R.string.update_download_failed) {
            apk.download(info) { percent ->
                mutableState.update {
                    if (percent == null) it.copy(operation = UpdateOperation.VERIFYING)
                    else it.copy(progress = percent)
                }
            }
            mutableState.update { it.copy(ready = true) }
        }
    }

    fun cancelDownload() {
        if (state.value.operation == UpdateOperation.DOWNLOADING) job?.cancel()
    }

    fun install(activityContext: Context, lifecycle: Lifecycle) {
        val info = state.value.info ?: return
        if (!state.value.ready || job?.isCompleted == false) return
        if (!context.packageManager.canRequestPackageInstalls()) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
            val opened = runCatching { activityContext.startActivity(intent) }.isSuccess
            mutableState.update {
                it.copy(message = if (opened) R.string.update_allow_source else R.string.update_install_failed)
            }
            return
        }
        run(UpdateOperation.VERIFYING, R.string.update_install_failed) {
            val file = try {
                apk.verifyCached(info)
            } catch (e: Exception) {
                if (e !is CancellationException) mutableState.update { it.copy(ready = false) }
                throw e
            }
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@run
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            activityContext.startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        }
    }

    fun openRelease(activityContext: Context, url: String) {
        if (runCatching { activityContext.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }.isFailure) {
            mutableState.update { it.copy(message = R.string.update_open_failed) }
        }
    }

    private fun run(
        operation: UpdateOperation,
        errorMessage: Int,
        quiet: Boolean = false,
        action: suspend () -> Unit,
    ) {
        if (job?.isCompleted == false) return
        mutableState.update { it.copy(operation = operation, progress = 0, message = null) }
        job = scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("AnubisUpdates", "Update operation failed", e)
                if (!quiet) {
                    val message = when ((e as? ApkException)?.status) {
                        ApkStatus.MISSING -> R.string.update_apk_missing
                        ApkStatus.INCOMPATIBLE -> R.string.update_apk_incompatible
                        ApkStatus.INVALID -> R.string.update_apk_invalid
                        null -> errorMessage
                    }
                    mutableState.update { it.copy(message = message) }
                }
            } finally {
                mutableState.update { it.copy(operation = null) }
            }
        }
    }
}
