package sgnv.anubis.app

import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import kotlinx.coroutines.*
import sgnv.anubis.app.data.model.AppGroup
import sgnv.anubis.app.data.model.AppIdentity
import sgnv.anubis.app.data.model.ProfileState
import sgnv.anubis.app.service.ShortcutActivity
import sgnv.anubis.app.settings.AppSettings

/** Disposable emulator test with Shelter auto-freeze CheckVPN and configured v2rayNG. */
class AutomaticShelterIntegration : Instrumentation() {
    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); start() }
    override fun onStart() {
        waitForIdleSync()
        val report = StringBuilder()
        val result = runCatching {
            runBlocking {
                val app = targetContext.applicationContext as AnubisApp
                repeat(40) { if (!app.shizukuManager.hasPermission()) delay(100) }
                val access = app.shizukuManager.profiles
                val profiles = access.profiles()
                val work = profiles.single { it.type.contains("MANAGED") }
                val target = AppIdentity("com.example.checkvpn", work.userId, work.serial)
                check(work.state == ProfileState.ACTIVE)
                app.vpnClientManager.refreshVpnState()
                check(!app.vpnClientManager.vpnActive.value)
                // Remove only stale test configuration from the explicitly deleted old emulator profile.
                for (group in AppGroup.entries) {
                    app.appRepository.getAppsByGroup(group).filter { old ->
                        profiles.none { it.userId == old.userId && it.serial == old.userSerial }
                    }.forEach { app.appRepository.removeApp(it.key) }
                }
                val policyPrefs = app.getSharedPreferences("profile_policies", 0)
                val liveKeys = profiles.map { it.userId.toString() + ":" + it.serial }.toSet()
                policyPrefs.edit().putStringSet("no_vpn",
                    policyPrefs.getStringSet("no_vpn", emptySet())!!.intersect(liveKeys)).commit()

                val settings = AppSettings.prefs(app)
                val oldEnabled = settings.getBoolean(AppSettings.KEY_SHELTER_FREEZE_BEFORE_VPN, false)
                val oldDelay = settings.getInt(AppSettings.KEY_SHELTER_FREEZE_DELAY, 3)
                val oldGroup = app.appRepository.getAppGroup(target.key)
                val oldMode = app.profilePolicies.isEnabled(work)
                val client = AppSettings.loadSelectedVpnClient(app)
                try {
                    settings.edit().putBoolean(AppSettings.KEY_SHELTER_FREEZE_BEFORE_VPN, true)
                        .putInt(AppSettings.KEY_SHELTER_FREEZE_DELAY, 3).commit()
                    app.appRepository.setAppGroup(target.key, AppGroup.LOCAL)
                    app.profilePolicies.configure(work, true)
                    val started = SystemClock.elapsedRealtime()
                    app.orchestrator.enable(client)
                    check(app.orchestrator.lastError.value == null) { app.orchestrator.lastError.value.orEmpty() }
                    check(SystemClock.elapsedRealtime() - started >= 3000)
                    check(app.vpnClientManager.vpnActive.value)
                    check(access.profiles().single { it.serial == work.serial }.state == ProfileState.PAUSED)
                    val packages = app.shizukuManager.runCommandWithOutput("dumpsys", "package", target.packageName).orEmpty()
                    val workState = packages.substringAfter("User " + work.userId + ":").lineSequence().first()
                    check(workState.contains("hidden=true")) { workState }
                    report.appendLine("PASS automatic Shelter freeze, 3-second delay, Work pause and real VPN startup")
                    runOnMainSync {
                        targetContext.startActivity(Intent(targetContext, ShortcutActivity::class.java)
                            .putExtra("package", target.key).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    withTimeout(25_000) {
                        while (true) {
                            app.vpnClientManager.refreshVpnState()
                            val current = access.profiles().single { it.serial == work.serial }
                            val visible = app.shizukuManager.runCommandWithOutput("dumpsys", "package", target.packageName)
                                .orEmpty().substringAfter("User " + work.userId + ":").lineSequence().first()
                            if (!app.vpnClientManager.vpnActive.value && current.state == ProfileState.ACTIVE &&
                                visible.contains("hidden=false")) break
                            delay(200)
                        }
                    }
                    check(app.orchestrator.lastError.value == null) { app.orchestrator.lastError.value.orEmpty() }
                    report.appendLine("PASS app shortcut disconnects VPN, resumes Work and delegates unfreeze to Shelter")
                } finally {
                    app.vpnClientManager.refreshVpnState()
                    if (app.vpnClientManager.vpnActive.value) app.orchestrator.disable(client, null)
                    app.profilePolicies.applyVpnState(false).getOrThrow()
                    app.profilePolicies.configure(work, oldMode)
                    if (oldGroup == null) app.appRepository.removeApp(target.key)
                    else app.appRepository.setAppGroup(target.key, oldGroup)
                    settings.edit().putBoolean(AppSettings.KEY_SHELTER_FREEZE_BEFORE_VPN, oldEnabled)
                        .putInt(AppSettings.KEY_SHELTER_FREEZE_DELAY, oldDelay).commit()
                }
            }
        }
        result.exceptionOrNull()?.let { report.appendLine("FAIL: " + android.util.Log.getStackTraceString(it)) }
        finish(if (result.isSuccess) 0 else 1, Bundle().apply { putString("stream", report.toString()) })
    }
}
