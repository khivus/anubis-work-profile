package sgnv.anubis.app.service

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import sgnv.anubis.app.AnubisApp
import sgnv.anubis.app.R
import sgnv.anubis.app.data.model.*
import sgnv.anubis.app.data.repository.AppRepository
import sgnv.anubis.app.policy.ProfilePolicyRules
import sgnv.anubis.app.shizuku.ShizukuManager

/** Explicit whole-profile No-VPN policy, with a serial-bound pause ownership journal. */
class ProfilePolicyManager(
    private val context: Context,
    private val shizuku: ShizukuManager,
    private val repository: AppRepository,
) {
    val policyMutex = Mutex()
    private val prefs = context.getSharedPreferences("profile_policies", Context.MODE_PRIVATE)
    private val journal = context.getSharedPreferences("profile_pause_journal", Context.MODE_PRIVATE)
    private val _enabled = MutableStateFlow(prefs.getStringSet("no_vpn", emptySet())!!.toSet())
    val enabled = _enabled.asStateFlow()
    private fun key(user: Int, serial: Long) = "$user:$serial"
    fun isEnabled(target: AppIdentity) = key(target.userId, target.serial) in _enabled.value
    fun isEnabled(profile: AndroidProfile) = key(profile.userId, profile.serial) in _enabled.value
    fun ownsPause(profile: AndroidProfile) = journal.contains(key(profile.userId, profile.serial))
    fun hasOwnedPauses() = journal.all.isNotEmpty()

    private fun resolve(key: String): AndroidProfile {
        val parts = key.split(':')
        check(parts.size == 2)
        return shizuku.profiles.profiles().singleOrNull { it.userId == parts[0].toInt() && it.serial == parts[1].toLong() }
            ?: error(context.getString(R.string.profile_removed_error, parts[0].toInt(), parts[1].toLong()))
    }
    suspend fun checkCompatible(profile: AndroidProfile) {
        val groups = AppGroup.entries.flatMap { repository.getAppsByGroup(it) }
            .filter { it.userId == profile.userId && it.userSerial == profile.serial }.map { it.group }
        check(ProfilePolicyRules.isCompatible(groups)) { context.getString(R.string.profile_policy_conflict) }
    }
    fun checkAssignment(target: AppIdentity, group: AppGroup) {
        check(!isEnabled(target) || ProfilePolicyRules.isCompatible(listOf(group))) {
            context.getString(R.string.profile_policy_conflict)
        }
    }
    suspend fun configure(profile: AndroidProfile, enable: Boolean) = policyMutex.withLock {
        val current = resolve(key(profile.userId, profile.serial))
        check(current.userId != shizuku.profiles.ownUserId && current.type.contains("MANAGED"))
        check(!(context.applicationContext as AnubisApp).orchestrator.startingVpn) { context.getString(R.string.profile_policy_wait_for_vpn) }
        if (enable) checkCompatible(current)
        check(enable || !ownsPause(current)) { context.getString(R.string.profile_policy_restore_first) }
        val next = if (enable) _enabled.value + key(current.userId, current.serial)
            else _enabled.value - key(current.userId, current.serial)
        check(prefs.edit().putStringSet("no_vpn", next).commit())
        _enabled.value = next
    }
    suspend fun applyVpnState(active: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            policyMutex.withLock {
                val keys = if (active) _enabled.value else journal.all.keys.toSet()
                val failures = mutableListOf<String>()
                for (key in keys) {
                    try {
                        val profile = resolve(key)
                        if (active) {
                            checkCompatible(profile)
                            pause(profile)
                        } else restore(profile)
                    } catch (e: Exception) { failures += e.cause?.message ?: e.message ?: key }
                }
                check(failures.isEmpty()) { failures.joinToString("\n") }
            }
        }
    }
    private suspend fun pause(profile: AndroidProfile) {
        // A profile already paused by the user/Shelter is never claimed for automatic resume.
        if (profile.state == ProfileState.PAUSED && !ownsPause(profile)) return
        check(journal.edit().putBoolean(key(profile.userId, profile.serial), true).commit())
        shizuku.profiles.setQuietMode(profile.userId, profile.serial, true)
    }
    private suspend fun restore(profile: AndroidProfile) {
        if (!ownsPause(profile)) return
        val vpn = (context.applicationContext as AnubisApp).vpnClientManager
        vpn.refreshVpnState()
        check(!vpn.vpnActive.value && !(context.applicationContext as AnubisApp).orchestrator.startingVpn) { context.getString(R.string.profile_policy_vpn_active) }
        shizuku.profiles.setQuietMode(profile.userId, profile.serial, false)
        check(journal.edit().remove(key(profile.userId, profile.serial)).commit())
    }
    suspend fun pauseForSafety(target: AppIdentity) = policyMutex.withLock {
        check(isEnabled(target))
        pause(resolve(key(target.userId, target.serial)))
    }
    suspend fun prepareLocalLaunch(target: AppIdentity) = policyMutex.withLock {
        val app = context.applicationContext as AnubisApp
        app.vpnClientManager.refreshVpnState()
        check(!app.vpnClientManager.vpnActive.value && !app.orchestrator.startingVpn) { context.getString(R.string.profile_policy_vpn_active) }
        val profile = resolve(key(target.userId, target.serial))
        checkCompatible(profile)
        restore(profile)
        val current = resolve(key(target.userId, target.serial))
        check(current.state == ProfileState.ACTIVE) { context.getString(R.string.profile_policy_paused_by_user) }
    }
}
