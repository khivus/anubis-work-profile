package sgnv.anubis.app.service

import android.app.Activity
import android.os.Bundle
import sgnv.anubis.app.AnubisApp

/** Private, invisible launcher control. Work continues in the existing service. */
class ControlShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            when (intent.action) {
                "vpn", "shelter_vpn" -> StealthWidgetService.toggle(this)
                "pause" -> {
                    val app = application as AnubisApp
                    app.orchestrator.setPaused(!app.orchestrator.paused.value)
                }
            }
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
