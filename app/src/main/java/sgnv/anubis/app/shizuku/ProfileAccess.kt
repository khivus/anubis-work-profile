package sgnv.anubis.app.shizuku

import sgnv.anubis.app.R

import sgnv.anubis.app.i18n.AppText

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import android.os.Process
import android.os.UserManager
import org.lsposed.hiddenapibypass.HiddenApiBypass
import sgnv.anubis.app.data.model.*

/** All privileged package queries are explicitly scoped; no cross-profile fallback. */
class ProfileAccess(private val context: Context, private val shizuku: ShizukuManager) {
    val ownUserId = Process.myUid() / 100_000
    fun ownIdentity(pkg: String): AppIdentity {
        val serial = context.getSystemService(UserManager::class.java)
            .getSerialNumberForUser(Process.myUserHandle())
        check(serial >= 0) { AppText.get(R.string.text_cannot_identify_current_android_user) }
        return AppIdentity(pkg, ownUserId, serial)
    }
    fun identity(key: String): AppIdentity =
        if (':' in key) AppIdentity.parse(key) else ownIdentity(key)

    private fun call(service: Any, name: String, vararg args: Any?): Any? =
        HiddenApiBypass.invoke(service.javaClass, service, name, *args)

    fun profiles(): List<AndroidProfile> {
        val um = shizuku.asInterface("android.os.IUserManager", "user")
        val getUsers = um.javaClass.methods.filter { method ->
            method.name == "getUsers" && method.parameterTypes.all { it == Boolean::class.javaPrimitiveType }
        }.minByOrNull { it.parameterCount } ?: error(AppText.get(R.string.text_android_user_discovery_api_unavailable))
        val users = getUsers.invoke(um, *Array<Any>(getUsers.parameterCount) { true })
        return (users as List<*>).map { item ->
            val info = requireNotNull(item)
            fun field(name: String) = info.javaClass.getField(name).get(info)
            val id = field("id") as Int
            val flags = field("flags") as Int
            val serial = (call(um, "getUserSerialNumber", id) as Int).toLong()
            val name = field("name") as? String ?: "User $id"
            val type = runCatching { field("userType") as String }.getOrDefault(
                if (flags and 0x20 != 0) "android.os.usertype.profile.MANAGED" else "android.os.usertype.full.SECONDARY")
            val state = when {
                flags and 0x80 != 0 -> ProfileState.PAUSED
                flags and 0x40 != 0 -> ProfileState.UNAVAILABLE
                !(call(shizuku.asInterface("android.app.IActivityManager", Context.ACTIVITY_SERVICE), "isUserRunning", id, 0) as Boolean) -> ProfileState.UNAVAILABLE
                runCatching { call(um, "isUserUnlocked", id) as Boolean }.getOrDefault(false) -> ProfileState.ACTIVE
                else -> ProfileState.LOCKED
            }
            val restrictions = call(um, "getUserRestrictions", id) as android.os.Bundle
            AndroidProfile(id, serial, name, type, state,
                restrictions.getBoolean(UserManager.DISALLOW_DEBUGGING_FEATURES))
        }
    }

    fun validate(target: AppIdentity, requireActive: Boolean = true): AndroidProfile {
        val profile = profiles().singleOrNull { it.userId == target.userId && it.serial == target.serial }
            ?: error(context.getString(sgnv.anubis.app.R.string.profile_removed_error, target.userId, target.serial))
        check(!requireActive || profile.state == ProfileState.ACTIVE) {
            context.getString(sgnv.anubis.app.R.string.profile_unavailable_error, sgnv.anubis.app.i18n.ProfileLabels.label(profile, ownUserId), sgnv.anubis.app.i18n.ProfileLabels.state(profile.state))
        }
        check(!requireActive || !profile.shellRestricted) {
            context.getString(sgnv.anubis.app.R.string.profile_shell_access_error, sgnv.anubis.app.i18n.ProfileLabels.label(profile, ownUserId), profile.userId)
        }
        return profile
    }

    private fun pm() = shizuku.asInterface("android.content.pm.IPackageManager", "package")
    private fun flags(value: Int): Any = if (Build.VERSION.SDK_INT >= 33) value.toLong() else value
    fun applications(profile: AndroidProfile): List<ApplicationInfo> {
        val service = pm()
        val slice = call(service, "getInstalledApplications", flags(PackageManager.MATCH_DISABLED_COMPONENTS), profile.userId)
            ?: error(AppText.get(R.string.text_package_query_returned_no_result))
        @Suppress("UNCHECKED_CAST")
        return call(slice, "getList") as List<ApplicationInfo>
    }
    fun application(target: AppIdentity): ApplicationInfo {
        validate(target, requireActive = false)
        return call(pm(), "getApplicationInfo", target.packageName,
            flags(PackageManager.MATCH_DISABLED_COMPONENTS or PackageManager.MATCH_UNINSTALLED_PACKAGES), target.userId) as? ApplicationInfo
            ?: error(AppText.get(R.string.text_application_is_not_installed_in_profile, target.userId))
    }
    fun enabledState(target: AppIdentity): Int {
        validate(target)
        return call(pm(), "getApplicationEnabledSetting", target.packageName, target.userId) as Int
    }
    fun setEnabled(target: AppIdentity, state: Int) {
        validate(target)
        call(pm(), "setApplicationEnabledSetting", target.packageName, state, 0, target.userId, "com.android.shell")
        check(enabledState(target) == state) { AppText.get(R.string.text_android_did_not_apply_package_state_for, target.key) }
    }
    private fun resolve(intent: Intent, userId: Int): List<ResolveInfo> {
        val slice = call(pm(), "queryIntentActivities", intent, null,
            flags(0), userId) ?: error(AppText.get(R.string.text_cannot_resolve_activity))
        @Suppress("UNCHECKED_CAST")
        return call(slice, "getList") as List<ResolveInfo>
    }
    fun ensureSafeToFreeze(target: AppIdentity, allowIdleVpnClient: Boolean = false) {
        val info = application(target)
        check(info.flags and ApplicationInfo.FLAG_SYSTEM == 0) { AppText.get(R.string.text_system_applications_are_protected) }
        check(target.packageName != context.packageName && target.packageName != SHIZUKU_PACKAGE) { AppText.get(R.string.text_protected_application) }
        check(!sgnv.anubis.app.data.NeverRestrictApps.isNeverRestrict(target.packageName)) { AppText.get(R.string.text_critical_application_is_protected) }
        check(allowIdleVpnClient || !sgnv.anubis.app.policy.FreezeSafetyPolicy.isProtected(target.packageName)) { AppText.get(R.string.text_protected_application) }
        val vpn = sgnv.anubis.app.settings.AppSettings.loadSelectedVpnClient(context).packageName
        val activeVpn = (context.applicationContext as sgnv.anubis.app.AnubisApp).vpnClientManager.activeVpnPackage.value
        check(target.packageName != activeVpn) { AppText.get(R.string.text_active_vpn_client_is_protected) }
        check(allowIdleVpnClient || target.packageName != vpn) { AppText.get(R.string.text_selected_vpn_client_is_protected) }
        val dpm = shizuku.asInterface("android.app.admin.IDevicePolicyManager", "device_policy")
        val owner = call(dpm, "getProfileOwnerAsUser", target.userId) as? android.content.ComponentName
        check(owner?.packageName != target.packageName) { AppText.get(R.string.text_profile_owner_is_protected) }
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        check(resolve(home, target.userId).none { it.activityInfo.packageName == target.packageName }) { AppText.get(R.string.text_launcher_is_protected) }
    }
    /** Shell can read the per-user VPN summary, while CONTROL_VPN Binder calls are denied. */
    suspend fun hasVpn(target: AppIdentity): Boolean {
        validate(target, requireActive = false)
        check(shizuku.awaitUserService(3000)) { AppText.get(R.string.text_shizuku_diagnostic_service_unavailable) }
        val result = kotlinx.coroutines.withTimeoutOrNull(5000) {
            while (true) {
                val dump = shizuku.runCommandWithOutput("dumpsys", "vpn_management")
                    ?: error(AppText.get(R.string.text_cannot_verify_target_profile_vpn_state))
                check(!dump.startsWith("ERROR:")) { AppText.get(R.string.text_cannot_verify_target_profile_vpn_state) }
                try {
                    return@withTimeoutOrNull sgnv.anubis.app.vpn.ProfileVpnSnapshot.activeType(dump, target.userId) >= 0
                } catch (e: sgnv.anubis.app.vpn.ProfileVpnSnapshot.MissingProfile) {
                    // User-unlocked can precede VPN-manager initialization after quiet mode.
                    kotlinx.coroutines.delay(200)
                } catch (e: IllegalStateException) {
                    error(AppText.get(R.string.text_cannot_verify_target_profile_vpn_state))
                } catch (e: IllegalArgumentException) {
                    error(AppText.get(R.string.text_cannot_verify_target_profile_vpn_state))
                }
            }
            @Suppress("UNREACHABLE_CODE") false
        }
        return result ?: error(AppText.get(R.string.text_android_has_not_initialized_vpn_state_for_profile_retry_after_it_, target.userId))
    }    suspend fun setQuietMode(userId: Int, serial: Long, paused: Boolean) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        fun profile() = profiles().singleOrNull { it.userId == userId && it.serial == serial }
            ?: error(AppText.get(R.string.text_profile_removed_or_replaced, userId, serial))
        val before = profile()
        check(before.type.contains("MANAGED") && userId != ownUserId)
        val um = shizuku.asInterface("android.os.IUserManager", "user")
        val method = um.javaClass.methods.single { it.name == "requestQuietModeEnabled" }
        val accepted = if (method.parameterCount == 5)
            method.invoke(um, "com.android.shell", paused, userId, null, 0) as Boolean
        else method.invoke(um, "com.android.shell", paused, userId, null) as Boolean
        check(accepted) { context.getString(sgnv.anubis.app.R.string.profile_resume_credentials) }
        val confirmed = kotlinx.coroutines.withTimeoutOrNull(10_000) {
            while (true) {
                val current = profile()
                val am = shizuku.asInterface("android.app.IActivityManager", Context.ACTIVITY_SERVICE)
                val running = call(am, "isUserRunning", userId, 0) as Boolean
                if (paused && current.state == ProfileState.PAUSED && !running) return@withTimeoutOrNull true
                if (!paused && current.state == ProfileState.ACTIVE) return@withTimeoutOrNull true
                kotlinx.coroutines.delay(100)
            }
            @Suppress("UNREACHABLE_CODE") false
        }
        check(confirmed == true) { context.getString(sgnv.anubis.app.R.string.profile_transition_timeout) }
    }

    private fun isHidden(target: AppIdentity): Boolean =
        call(pm(), "getApplicationInfo", target.packageName,
            flags(PackageManager.MATCH_DISABLED_COMPONENTS), target.userId) == null

    /** Request Shelter's own auto-freeze list, then wait the user-configured grace period. */
    suspend fun freezeShelterBeforeVpn(waitMillis: Long) {
        val profile = profiles().singleOrNull { it.type.contains("MANAGED") }
            ?: error(AppText.get(R.string.shelter_launch_failed))
        val owner = call(shizuku.asInterface("android.app.admin.IDevicePolicyManager", "device_policy"),
            "getProfileOwnerAsUser", profile.userId) as? android.content.ComponentName
        check(owner?.packageName == "net.typeblog.shelter") { AppText.get(R.string.shelter_launch_failed) }
        if (profile.state == ProfileState.PAUSED) return
        check(profile.state == ProfileState.ACTIVE) { AppText.get(R.string.shelter_launch_failed) }
        val parent = call(shizuku.asInterface("android.os.IUserManager", "user"),
            "getProfileParent", profile.userId) ?: error(AppText.get(R.string.shelter_launch_failed))
        check(parent.javaClass.getField("id").getInt(parent) == ownUserId) {
            AppText.get(R.string.shelter_launch_failed)
        }
        // Shell starts the personal instance even when a widget invoked Anubis in the background.
        val output = shizuku.runCommandWithOutput("am", "start", "-W", "--user", ownUserId.toString(),
            "-n", "net.typeblog.shelter/.ui.DummyActivity",
            "-f", "0x10008000",
            "-a", "net.typeblog.shelter.action.PUBLIC_FREEZE_ALL",
            "-c", Intent.CATEGORY_DEFAULT)
        check(output != null && output.contains("Status: ok") &&
            !output.contains("Error:") && !output.contains("Exception")) {
            AppText.get(R.string.shelter_launch_failed)
        }
        kotlinx.coroutines.delay(waitMillis)
        validate(AppIdentity("net.typeblog.shelter", profile.userId, profile.serial), requireActive = false)
        sgnv.anubis.app.util.AppLogger.i("ShelterPreparation", "Freeze request sent; configured delay elapsed")
    }

    /** Delegate hidden Work apps to their profile owner after VPN/profile preparation. */
    suspend fun launchViaShelter(target: AppIdentity): Boolean {
        val profile = validate(target, requireActive = false)
        if (target.userId == ownUserId || !profile.type.contains("MANAGED")) return false
        check(profile.state == ProfileState.ACTIVE) {
            AppText.get(R.string.profile_policy_paused_by_user)
        }
        val owner = call(shizuku.asInterface("android.app.admin.IDevicePolicyManager", "device_policy"),
            "getProfileOwnerAsUser", target.userId) as? android.content.ComponentName
        if (owner?.packageName != "net.typeblog.shelter") return false
        val hidden = isHidden(target)
        if (!hidden) return false
        val parent = call(shizuku.asInterface("android.os.IUserManager", "user"),
            "getProfileParent", target.userId) ?: error(AppText.get(R.string.shelter_launch_failed))
        check(parent.javaClass.getField("id").getInt(parent) == ownUserId) {
            AppText.get(R.string.shelter_launch_failed)
        }
        check(profiles().count { it.type.contains("MANAGED") } == 1) {
            AppText.get(R.string.shelter_launch_failed)
        }
        val info = application(target)
        check(info.flags and ApplicationInfo.FLAG_INSTALLED != 0 && info.enabled) {
            AppText.get(R.string.shelter_launch_failed)
        }
        val intent = Intent("net.typeblog.shelter.action.PUBLIC_UNFREEZE_AND_LAUNCH")
            .setComponent(android.content.ComponentName(owner.packageName, "net.typeblog.shelter.ui.DummyActivity"))
            .addCategory(Intent.CATEGORY_DEFAULT)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("packageName", target.packageName)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { context.startActivity(intent) }
        val unhidden = kotlinx.coroutines.withTimeoutOrNull(10_000L) {
            while (isHidden(target)) {
                kotlinx.coroutines.delay(100)
                validate(target, requireActive = false).also {
                    check(it.state == ProfileState.ACTIVE) { AppText.get(R.string.shelter_launch_failed) }
                }
            }
            true
        } ?: false
        check(unhidden) { AppText.get(R.string.shelter_launch_failed) }
        return true
    }

    fun launch(target: AppIdentity) {
        val profile = validate(target, requireActive = false)
        check(profile.state == ProfileState.ACTIVE) { context.getString(sgnv.anubis.app.R.string.profile_unavailable_error, sgnv.anubis.app.i18n.ProfileLabels.label(profile, ownUserId), sgnv.anubis.app.i18n.ProfileLabels.state(profile.state)) }
        val user = android.os.UserHandle.getUserHandleForUid(target.userId * 100_000)
        val launcher = context.getSystemService(android.content.pm.LauncherApps::class.java)
        val activity = launcher.getActivityList(target.packageName, user).firstOrNull()
            ?: error(AppText.get(R.string.text_no_available_launcher_activity_in_target_profile_check_its_existi, target.userId))
        launcher.startMainActivity(activity.componentName, user, null, null)
    }
}
