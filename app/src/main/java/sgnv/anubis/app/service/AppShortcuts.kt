package sgnv.anubis.app.service

import android.content.Context
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import sgnv.anubis.app.data.model.InstalledAppInfo
import sgnv.anubis.app.util.AppLogger

internal object AppShortcuts {
    fun id(key: String) = "stealth_$key"

    fun workLabels(apps: List<InstalledAppInfo>) = apps.asSequence()
        .filter { it.isWorkProfile }
        .associate { id(it.key) to it.shortcutLabel }

    suspend fun observe(context: Context, apps: Flow<List<InstalledAppInfo>>) {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return
        apps.map(::workLabels).distinctUntilChanged().collectLatest { labels ->
            if (labels.isEmpty()) return@collectLatest
            while (true) {
                try {
                    val updates = manager.pinnedShortcuts.mapNotNull { pin ->
                        val label = labels[pin.id] ?: return@mapNotNull null
                        if (pin.isImmutable || !pin.isEnabled) return@mapNotNull null
                        val longLabel = "$label (Stealth)"
                        if (pin.shortLabel.toString() == label && pin.longLabel.toString() == longLabel) {
                            return@mapNotNull null
                        }
                        // A partial update keeps the original icon, group and profile-specific intent.
                        ShortcutInfo.Builder(context, pin.id)
                            .setShortLabel(label)
                            .setLongLabel(longLabel)
                            .build()
                    }
                    if (updates.isEmpty() || manager.updateShortcuts(updates)) break
                } catch (error: IllegalStateException) {
                    AppLogger.i("AppShortcuts", error.message.orEmpty())
                } catch (error: RuntimeException) {
                    AppLogger.e("AppShortcuts", "Could not refresh pinned app labels", error)
                    break
                }
                delay(30_000)
            }
        }
    }
}
