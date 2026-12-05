package sgnv.anubis.app.service

import sgnv.anubis.app.R

import sgnv.anubis.app.i18n.AppText

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.ResultReceiver
import android.os.Bundle

import sgnv.anubis.app.shizuku.shizukuUnavailableMessageRes
import sgnv.anubis.app.AnubisApp
import sgnv.anubis.app.settings.AppSettings
import sgnv.anubis.app.shizuku.ShizukuStatus
import sgnv.anubis.app.vpn.SelectedVpnClient
import sgnv.anubis.app.vpn.VpnClientType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Short-lived service for home-screen widget toggle.
 * Mirrors StealthTileService.onClick() and relays orchestrator progress text
 * back to the widget in real time.
 */
class StealthWidgetService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_TOGGLE) doToggle(intent.getParcelableExtra<ResultReceiver>(EXTRA_RESULT_RECEIVER))
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun doToggle(receiver: ResultReceiver?) {
        val app = applicationContext as AnubisApp
        val shizukuManager = app.shizukuManager

        // Bail before the optimistic "Замораживаю..." / "Отключаю VPN..." paint —
        // otherwise the user sees a flash of the working state that immediately
        // reverts to the real VPN state in the finally block.
        if (shizukuManager.status.value != ShizukuStatus.READY) {
            if (receiver != null) shizukuUnavailableMessageRes(shizukuManager.status.value)?.let {
                sendResult(receiver, AppText.get(it))
            }
            stopSelf()
            return
        }

        val willBeActive = !StealthWidgetProvider.isVpnActive(this)

        val vpnClientManager = app.vpnClientManager
        val orchestrator = app.orchestrator

        val prefs = AppSettings.prefs(this)
        val pkg = prefs.getString(AppSettings.KEY_VPN_CLIENT_PACKAGE, null)
            ?: VpnClientType.V2RAY_NG.packageName
        val client = SelectedVpnClient.fromPackage(pkg)

        StealthWidgetProvider.updateAllWidgets(
            this,
            if (willBeActive) AppText.get(R.string.text_freezing) else AppText.get(R.string.text_disconnecting_vpn),
            StealthWidgetProvider.workingColor(this)
        )

        scope.launch {
            var result: String? = null
            try {
                shizukuManager.awaitUserService()

                val progressJob = launch {
                    orchestrator.progressText.filterNotNull().collect { text ->
                        StealthWidgetProvider.updateAllWidgets(
                            this@StealthWidgetService, text, StealthWidgetProvider.workingColor(this@StealthWidgetService)
                        )
                    }
                }

                // Hard ceiling for the entire operation so the widget never gets
                // permanently stuck in an intermediate state if something hangs.
                withTimeoutOrNull(TOTAL_TOGGLE_TIMEOUT_MS + AppSettings.shelterFreezeDelayMillis(this@StealthWidgetService) + 10_000L) {
                    if (willBeActive) {
                        orchestrator.enable(client, fromBackground = true)
                        // join() ensures any in-flight updateAllWidgets() inside
                        // progressJob completes before we overwrite with final state.
                        progressJob.cancel()
                        progressJob.join()
                        if (orchestrator.lastError.value == null) {
                            StealthWidgetProvider.updateAllWidgets(
                                this@StealthWidgetService,
                                AppText.get(R.string.text_connecting),
                                StealthWidgetProvider.workingColor(this@StealthWidgetService)
                            )
                            withTimeoutOrNull(VPN_CONNECT_TIMEOUT_MS) {
                                vpnClientManager.vpnActive.first { it }
                            }
                        }
                    } else {
                        vpnClientManager.refreshVpnState()
                        vpnClientManager.detectActiveVpnClient()
                        val detectedPkg = vpnClientManager.activeVpnPackage.value
                        orchestrator.disable(client, detectedPkg)
                        progressJob.cancel()
                        progressJob.join()
                    }
                }

                progressJob.cancel()
                if (receiver != null) {
                    vpnClientManager.refreshVpnState()
                    result = orchestrator.lastError.value ?: AppText.get(
                        if (vpnClientManager.vpnActive.value) R.string.widget_vpn_on else R.string.widget_vpn_off
                    )
                }
            } finally {
                sendResult(receiver, result)
                // Always reset widget to real VPN state — covers normal completion,
                // timeout, and any unexpected exception.
                StealthWidgetProvider.updateAllWidgets(this@StealthWidgetService)
                stopSelf()
            }
        }
    }

    private fun sendResult(receiver: ResultReceiver?, message: String?) {
        receiver?.send(0, Bundle().apply { putString(RESULT_MESSAGE, message) })
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_TOGGLE = "sgnv.anubis.app.WIDGET_DO_TOGGLE"
        private const val EXTRA_RESULT_RECEIVER = "result_receiver"
        const val RESULT_MESSAGE = "message"
        private const val VPN_CONNECT_TIMEOUT_MS = 15_000L

        // Freeze/unfreeze timeout per app is 5 s (ShizukuManager.BINDER_OP_TIMEOUT_MS).
        // Budget: awaitUserService 500 ms + freeze batch ~10 s + VPN connect 15 s + margin.
        private const val TOTAL_TOGGLE_TIMEOUT_MS = 40_000L

        fun toggle(context: Context, receiver: ResultReceiver? = null) {
            context.startService(
                Intent(context, StealthWidgetService::class.java).apply {
                    action = ACTION_TOGGLE
                    putExtra(EXTRA_RESULT_RECEIVER, receiver)
                }
            )
        }
    }
}
