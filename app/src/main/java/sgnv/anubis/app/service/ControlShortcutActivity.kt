package sgnv.anubis.app.service

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.ResultReceiver
import android.widget.Toast
import sgnv.anubis.app.AnubisApp

/** Private, invisible launcher control. Work continues in the existing service. */
class ControlShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            when (intent.action) {
                "vpn", "shelter_vpn" -> {
                    val appContext = applicationContext
                    StealthWidgetService.toggle(this, object : ResultReceiver(Handler(mainLooper)) {
                        override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                            resultData?.getString(StealthWidgetService.RESULT_MESSAGE)?.let { message ->
                                Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
                            }
                        }
                    })
                }
                "pause" -> {
                    val app = application as AnubisApp
                    val paused = !app.orchestrator.paused.value
                    app.orchestrator.setPaused(paused)
                    Toast.makeText(this, LauncherControls.label("pause", !paused), Toast.LENGTH_SHORT).show()
                }
            }
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
