package sgnv.anubis.app.service

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Icon
import androidx.core.graphics.createBitmap
import sgnv.anubis.app.R

object LauncherControls {
    fun icon(context: Context, action: String): Icon {
        val pause = action == "pause"
        val bitmap = createBitmap(108, 108)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor(if (pause) "#C65D18" else "#3659B8"))
        val drawable = context.getDrawable(if (pause) R.drawable.ic_pause else R.drawable.ic_shield)!!
        drawable.setBounds(30, 30, 78, 78)
        drawable.draw(canvas)
        return Icon.createWithAdaptiveBitmap(bitmap)
    }

    /** Refresh already-pinned controls when a new build supplies updated artwork. */
    fun updatePinned(context: Context) {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return
        val controls = manager.pinnedShortcuts.filter { it.id.startsWith("control_") }
        manager.updateShortcuts(controls.map {
            val action = it.id.removePrefix("control_")
            ShortcutInfo.Builder(context, it.id)
                .setShortLabel(context.getString(if (action == "pause") R.string.control_pause else R.string.control_vpn))
                .setIcon(icon(context, action))
                .setIntent(Intent(context, ControlShortcutActivity::class.java).setAction(action))
                .build()
        })
    }
}
