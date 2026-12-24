package sgnv.anubis.app.service

import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import sgnv.anubis.app.AnubisApp
import sgnv.anubis.app.data.model.AndroidProfile
import sgnv.anubis.app.data.model.AppIdentity
import sgnv.anubis.app.data.model.InstalledAppInfo
import sgnv.anubis.app.i18n.ProfileLabels
import sgnv.anubis.app.util.AppLogger

internal object AppShortcuts {
    fun id(key: String) = "stealth_$key"

    fun labels(apps: List<InstalledAppInfo>, showProfile: Boolean) =
        apps.associate { id(it.key) to it.shortcutLabel(showProfile) }

    internal data class Targets(
        val visible: Map<String, String>,
        val profiles: List<AndroidProfile>,
        val showProfile: Boolean
    ) {
        fun resolve(
            pinId: String,
            current: String,
            names: Map<Int, String>,
            lookup: (AppIdentity) -> String?
        ): String? {
            visible[pinId]?.let { return it }
            if (!pinId.startsWith("stealth_")) return null
            val target = runCatching { AppIdentity.parse(pinId.removePrefix("stealth_")) }.getOrNull()
                ?: return null
            val profile = profiles.singleOrNull { it.userId == target.userId && it.serial == target.serial }
                ?: return null
            val name = names[profile.userId] ?: return null
            // Shelter can hide a pinned package from the installed-app scan.
            val loaded = lookup(target)
            val base = if (!loaded.isNullOrBlank() && loaded != target.packageName) loaded else {
                val shortName = name.removeSuffix(" · ${profile.userId}")
                val previousNames = if (profile.type.contains("MANAGED")) {
                    listOf(shortName, "Work", "Work Profile", "Рабочий", "Рабочий профиль", profile.name)
                } else listOf(shortName)
                val suffix = previousNames.flatMap { listOf(" · $it · ${profile.userId}", " · $it") }
                    .firstOrNull { current.endsWith(it) }
                current.removeSuffix(suffix.orEmpty()).ifBlank { target.packageName }
            }
            return if (showProfile) "$base · $name" else base
        }
    }

    suspend fun observe(context: AnubisApp, apps: Flow<List<InstalledAppInfo>>, showProfile: Flow<Boolean>) {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return
        val access = context.shizukuManager.profiles
        combine(apps, showProfile, context.appRepository.profileSnapshot) { installed, show, profiles ->
            Targets(labels(installed, show), profiles, show)
        }.distinctUntilChanged().collectLatest { targets ->
            if (targets.visible.isEmpty() && targets.profiles.isEmpty()) return@collectLatest
            val names = ProfileLabels.shortcutNames(targets.profiles, access.ownUserId)
            while (true) {
                try {
                    val updates = manager.pinnedShortcuts.mapNotNull { pin ->
                        if (pin.isImmutable || !pin.isEnabled) return@mapNotNull null
                        val label = targets.resolve(pin.id, pin.shortLabel?.toString().orEmpty(), names) { target ->
                            try {
                                access.application(target).loadLabel(context.packageManager).toString()
                            } catch (error: Exception) {
                                AppLogger.i("AppShortcuts", "Using pinned label for user ${target.userId}")
                                null
                            }
                        } ?: return@mapNotNull null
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
