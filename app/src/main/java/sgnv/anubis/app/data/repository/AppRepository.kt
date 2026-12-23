package sgnv.anubis.app.data.repository

import kotlinx.coroutines.sync.withLock
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sgnv.anubis.app.AnubisApp
import sgnv.anubis.app.data.DefaultRestrictedApps
import sgnv.anubis.app.data.db.ManagedAppDao
import sgnv.anubis.app.data.model.*
import sgnv.anubis.app.policy.FreezeSafetyPolicy
import sgnv.anubis.app.i18n.ProfileLabels

class AppRepository(private val dao: ManagedAppDao, private val context: Context) {
    val profileSnapshot = kotlinx.coroutines.flow.MutableStateFlow<List<AndroidProfile>>(emptyList())
    val discoveryError = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    private val shizuku get() = (context.applicationContext as AnubisApp).shizukuManager
    private val access get() = shizuku.profiles
    fun canonicalKey(key: String): String = target(key).key
    private fun target(key: String) = access.identity(key)
    suspend fun getPackagesByGroup(group: AppGroup): Set<String> = dao.getByGroup(group).map { it.key }.toSet()
    suspend fun getAllManagedPackages(): List<String> = dao.getAll().map { it.key }
    suspend fun getAppsByGroup(group: AppGroup): List<ManagedApp> = dao.getByGroup(group)
    suspend fun getAppGroup(packageName: String): AppGroup? {
        val id = target(packageName)
        return dao.get(id.packageName, id.userId, id.serial)?.group
    }
    suspend fun setAppGroup(packageName: String, group: AppGroup) {
        val id = target(packageName)
        val policies = (context.applicationContext as AnubisApp).profilePolicies
        policies.policyMutex.withLock {
            policies.checkAssignment(id, group)
            dao.insert(ManagedApp(id.packageName, group, id.userId, id.serial))
        }
    }
    suspend fun removeApp(packageName: String) {
        val id = target(packageName)
        dao.delete(id.packageName, id.userId, id.serial)
    }
    suspend fun cycleGroup(packageName: String) {
        val group = getAppGroup(packageName)
        if ((context.applicationContext as AnubisApp).profilePolicies.isEnabled(target(packageName))) {
            if (group == null) setAppGroup(packageName, AppGroup.LOCAL) else removeApp(packageName)
            return
        }
        val next = when (group) {
            null -> AppGroup.LOCAL
            AppGroup.LOCAL -> AppGroup.LOCAL_AUTO_UNFREEZE
            AppGroup.LOCAL_AUTO_UNFREEZE -> AppGroup.VPN_ONLY
            AppGroup.VPN_ONLY -> AppGroup.LAUNCH_VPN
            AppGroup.LAUNCH_VPN -> null
        }
        if (next == null) removeApp(packageName) else setAppGroup(packageName, next)
    }
    suspend fun autoSelectRestricted(): Int {
        // Preserve historical scope: never copy automatic selections to other profiles.
        val candidates = getInstalledApps().filter {
            it.identity.userId == access.ownUserId && DefaultRestrictedApps.isKnownRestricted(it.packageName) &&
                !it.isSystem && !FreezeSafetyPolicy.isProtected(it.packageName) && it.group == null
        }
        candidates.forEach { setAppGroup(it.key, AppGroup.LOCAL) }
        return candidates.size
    }
    suspend fun getInstalledApps(): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        discoveryError.value = null
        val managed = dao.getAll().associateBy { it.key }
        val pm = context.packageManager
        val result = mutableListOf<InstalledAppInfo>()
        val profiles = if (shizuku.isAvailable() && shizuku.hasPermission()) {
            try { access.profiles() } catch (e: Exception) {
                discoveryError.value = e.cause?.message ?: e.message
                emptyList()
            }
        } else {
            val own = access.ownIdentity(context.packageName)
            listOf(AndroidProfile(own.userId, own.serial, "User ${own.userId}", "", ProfileState.ACTIVE))
        }
        profileSnapshot.value = profiles
        val shortcutNames = ProfileLabels.shortcutNames(profiles.associate { profile ->
            profile.userId to ProfileLabels.label(profile, access.ownUserId).ifBlank { profile.userId.toString() }
        })
        profiles.forEach { profile ->
            val applications = try {
                if (shizuku.isAvailable() && shizuku.hasPermission()) access.applications(profile)
                else pm.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS)
            } catch (e: Exception) {
                sgnv.anubis.app.util.AppLogger.e("Profiles", "Cannot query profile ${profile.userId}", e)
                discoveryError.value = "${profile.name}: ${e.cause?.message ?: e.message}"
                emptyList()
            }
            applications.forEach { info ->
                val id = AppIdentity(info.packageName, profile.userId, profile.serial)
                result += InstalledAppInfo(info.packageName,
                    runCatching { info.loadLabel(pm).toString() }.getOrDefault(info.packageName),
                    info.flags and ApplicationInfo.FLAG_SYSTEM != 0, managed[id.key]?.group,
                    !info.enabled, id, shortcutNames.getValue(profile.userId))
            }
        }
        result.sortedWith(compareBy({ it.label.lowercase() }, { it.identity.userId }))
    }
}
