package sgnv.anubis.app.service

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Icon
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import sgnv.anubis.app.AnubisApp
import sgnv.anubis.app.R
import sgnv.anubis.app.i18n.AppText
import sgnv.anubis.app.util.AppLogger

object LauncherControls {
    private val actions = setOf("vpn", "pause", "shelter_vpn")

    fun label(action: String, active: Boolean): String = AppText.get(
        if (action == "pause") {
            if (active) R.string.pause_widget_label_active else R.string.paused_banner_title
        } else {
            if (active) R.string.widget_vpn_on else R.string.widget_vpn_off
        }
    )

    fun shortcut(context: Context, action: String, active: Boolean): ShortcutInfo {
        val bitmap = createBitmap(108, 108)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor(if (active) "#3659B8" else "#505661"))
        val drawable = context.getDrawable(if (action == "pause") R.drawable.ic_pause else R.drawable.ic_shield)!!
        drawable.setBounds(30, 30, 78, 78)
        drawable.draw(canvas)
        return ShortcutInfo.Builder(context, "control_" + action)
            .setShortLabel(label(action, active))
            .setIcon(Icon.createWithAdaptiveBitmap(bitmap))
            .setIntent(Intent(context, ControlShortcutActivity::class.java).setAction(action))
            .build()
    }

    suspend fun observe(app: AnubisApp) {
        val manager = app.getSystemService(ShortcutManager::class.java) ?: return
        combine(app.vpnClientManager.vpnActive, app.orchestrator.paused) { vpn, paused -> vpn to paused }
            .collectLatest { (vpn, paused) ->
                while (true) {
                    val updated = try {
                        val controls = manager.pinnedShortcuts.mapNotNull { pinned ->
                            val action = pinned.id.removePrefix("control_")
                            if (!pinned.id.startsWith("control_") || action !in actions || pinned.isImmutable) null
                            else shortcut(app, action, if (action == "pause") !paused else vpn)
                        }
                        controls.isEmpty() || manager.updateShortcuts(controls)
                    } catch (error: IllegalStateException) {
                        // The launcher may be temporarily unavailable while the user is locked.
                        AppLogger.i("LauncherControls", error.message.orEmpty())
                        false
                    }
                    if (updated) break
                    delay(30_000)
                }
            }
    }
}
