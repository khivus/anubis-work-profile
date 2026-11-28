package sgnv.anubis.app.service

import android.app.Activity
import android.os.Bundle
import sgnv.anubis.app.AnubisApp

/** Private, invisible launcher control. Work continues in the existing service. */
class ControlShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        if (savedInstanceState == null) {
            when (intent.action) {
                                "vpn", "shelter_vpn" -> {
                    val handler = android.os.Handler(mainLooper)
                    StealthWidgetService.toggle(this, object : android.os.ResultReceiver(handler) {
                        override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                            if (isFinishing || isDestroyed) return
                            resultData?.getString(StealthWidgetService.RESULT_MESSAGE)?.let {
                                android.widget.Toast.makeText(this@ControlShortcutActivity, it,
                                    android.widget.Toast.LENGTH_SHORT).show()
                            }
                            finish()
                        }
                    })
                    handler.postDelayed({ if (!isDestroyed) finish() }, 100_000)
                    return
                }
                "pause" -> {
                    val app = application as AnubisApp
                    val paused = !app.orchestrator.paused.value
                    app.orchestrator.setPaused(paused)
                    android.widget.Toast.makeText(this, LauncherControls.label("pause", !paused),
                        android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
