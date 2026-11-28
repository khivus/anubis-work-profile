package sgnv.anubis.app.service

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import kotlinx.coroutines.*
import sgnv.anubis.app.AnubisApp
import sgnv.anubis.app.R
import sgnv.anubis.app.settings.AppSettings

/** Private launcher shortcut target, launched by Android's shortcut service. */
class ControlShortcutActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as AnubisApp
        when (intent.action) {
            "vpn" -> { StealthWidgetService.toggle(this); finish() }
            "pause" -> {
                app.orchestrator.setPaused(!app.orchestrator.paused.value)
                finish()
            }
            "shelter_vpn" -> {
                if (savedInstanceState == null) {
                    try {
                        startActivity(Intent("net.typeblog.shelter.action.PUBLIC_FREEZE_ALL")
                            .setComponent(ComponentName("net.typeblog.shelter", "net.typeblog.shelter.ui.DummyActivity"))
                            .addCategory(Intent.CATEGORY_DEFAULT))
                    } catch (e: Exception) {
                        Toast.makeText(this, R.string.shelter_launch_failed, Toast.LENGTH_LONG).show()
                        finish()
                        return
                    }
                }
                AlertDialog.Builder(this)
                    .setTitle(R.string.control_shelter_vpn)
                    .setMessage(R.string.shelter_freeze_continue)
                    .setPositiveButton(R.string.start_vpn_button) { _, _ ->
                        scope.launch {
                            app.orchestrator.enable(AppSettings.loadSelectedVpnClient(this@ControlShortcutActivity))
                            app.orchestrator.lastError.value?.let {
                                Toast.makeText(this@ControlShortcutActivity, it, Toast.LENGTH_LONG).show()
                            }
                            finish()
                        }
                    }
                    .setNegativeButton(R.string.common_cancel) { _, _ -> finish() }
                    .setOnCancelListener { finish() }.show()
            }
            else -> finish()
        }
    }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}