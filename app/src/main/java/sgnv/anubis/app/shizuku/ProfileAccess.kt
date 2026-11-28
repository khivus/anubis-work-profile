package sgnv.anubis.app.shizuku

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
        check(serial >= 0) { "Cannot identify current Android user" }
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
        }.minByOrNull { it.parameterCount } ?: error("Android user discovery API unavailable")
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
            context.getString(sgnv.anubis.app.R.string.profile_unavailable_error, profile.name, profile.state.name)
        }
        check(!requireActive || !profile.shellRestricted) {
            context.getString(sgnv.anubis.app.R.string.profile_shell_access_error, profile.name, profile.userId)
        }
        return profile
    }

    private fun pm() = shizuku.asInterface("android.content.pm.IPackageManager", "package")
    private fun flags(value: Int): Any = if (Build.VERSION.SDK_INT >= 33) value.toLong() else value
    fun applications(profile: AndroidProfile): List<ApplicationInfo> {
        val service = pm()
        val slice = call(service, "getInstalledApplications", flags(PackageManager.MATCH_DISABLED_COMPONENTS), profile.userId)
            ?: error("Package query returned no result")
        @Suppress("UNCHECKED_CAST")
        return call(slice, "getList") as List<ApplicationInfo>
    }
    fun application(target: AppIdentity): ApplicationInfo {
        validate(target, requireActive = false)
        return call(pm(), "getApplicationInfo", target.packageName,
            flags(PackageManager.MATCH_DISABLED_COMPONENTS), target.userId) as? ApplicationInfo
            ?: error("Application is not installed in profile ${target.userId}")
    }
    fun enabledState(target: AppIdentity): Int {
        validate(target)
        return call(pm(), "getApplicationEnabledSetting", target.packageName, target.userId) as Int
    }
    fun setEnabled(target: AppIdentity, state: Int) {
        validate(target)
        call(pm(), "setApplicationEnabledSetting", target.packageName, state, 0, target.userId, "com.android.shell")
        check(enabledState(target) == state) { "Android did not apply package state for ${target.key}" }
    }
    private fun resolve(intent: Intent, userId: Int): List<ResolveInfo> {
        val slice = call(pm(), "queryIntentActivities", intent, null,
            flags(0), userId) ?: error("Cannot resolve activity")
        @Suppress("UNCHECKED_CAST")
        return call(slice, "getList") as List<ResolveInfo>
    }
    fun ensureSafeToFreeze(target: AppIdentity, allowIdleVpnClient: Boolean = false) {
        val info = application(target)
        check(info.flags and ApplicationInfo.FLAG_SYSTEM == 0) { "System applications are protected" }
        check(target.packageName != context.packageName && target.packageName != SHIZUKU_PACKAGE) { "Protected application" }
        check(!sgnv.anubis.app.data.NeverRestrictApps.isNeverRestrict(target.packageName)) { "Critical application is protected" }
        check(allowIdleVpnClient || !sgnv.anubis.app.policy.FreezeSafetyPolicy.isProtected(target.packageName)) { "Protected application" }
        val vpn = sgnv.anubis.app.settings.AppSettings.loadSelectedVpnClient(context).packageName
        val activeVpn = (context.applicationContext as sgnv.anubis.app.AnubisApp).vpnClientManager.activeVpnPackage.value
        check(target.packageName != activeVpn) { "Active VPN client is protected" }
        check(allowIdleVpnClient || target.packageName != vpn) { "Selected VPN client is protected" }
        val dpm = shizuku.asInterface("android.app.admin.IDevicePolicyManager", "device_policy")
        val owner = call(dpm, "getProfileOwnerAsUser", target.userId) as? android.content.ComponentName
        check(owner?.packageName != target.packageName) { "Profile owner is protected" }
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        check(resolve(home, target.userId).none { it.activityInfo.packageName == target.packageName }) { "Launcher is protected" }
    }
    fun hasVpn(userId: Int): Boolean {
        val vpn = if (Build.VERSION.SDK_INT >= 31)
            shizuku.asInterface("android.net.IVpnManager", "vpn_management")
        else shizuku.asInterface("android.net.IConnectivityManager", Context.CONNECTIVITY_SERVICE)
        return call(vpn, "getVpnConfig", userId) != null
    }
    fun launch(target: AppIdentity) {
        validate(target)
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(target.packageName)
        val activity = resolve(query, target.userId).firstOrNull()?.activityInfo ?: error("No launcher activity in target profile")
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setClassName(activity.packageName, activity.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val am = shizuku.asInterface("android.app.IActivityManager", Context.ACTIVITY_SERVICE)
        val result = if (Build.VERSION.SDK_INT >= 30) {
            call(am, "startActivityAsUserWithFeature", null, "com.android.shell", null, intent, null, null, null, 0, 0, null, null, target.userId)
        } else {
            call(am, "startActivityAsUser", null, "com.android.shell", intent, null, null, null, 0, 0, null, null, target.userId)
        } as Int
        check(result >= 0) { "Android rejected launch in profile ${target.userId}: $result" }
    }
}
