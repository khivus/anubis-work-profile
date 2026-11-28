package sgnv.anubis.app

import android.app.Instrumentation
import android.os.Bundle
import kotlinx.coroutines.runBlocking
import sgnv.anubis.app.data.model.AppIdentity

/** Runs against a CheckVPN copy deliberately frozen by Shelter in the test emulator. */
class ShelterLaunchIntegration : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }
    override fun onStart() {
        waitForIdleSync()
        val result = runCatching {
            runBlocking {
                val app = targetContext.applicationContext as AnubisApp
                repeat(40) { if (!app.shizukuManager.hasPermission()) kotlinx.coroutines.delay(100) }
                val access = app.shizukuManager.profiles
                val profile = access.profiles().single { it.type.contains("MANAGED") }
                val target = AppIdentity("com.example.checkvpn", profile.userId, profile.serial)
                check(app.shizukuManager.isAppInstalled(target.key))
                check(runCatching { access.launchViaShelter(target.copy(serial = Long.MAX_VALUE)) }.isFailure)
                app.vpnClientManager.refreshVpnState()
                check(!app.vpnClientManager.vpnActive.value && !access.hasVpn(target))
                val oldGroup = app.appRepository.getAppGroup(target.key)
                try {
                    app.appRepository.setAppGroup(target.key, sgnv.anubis.app.data.model.AppGroup.LOCAL)
                    val launcher = targetContext.getSystemService(android.content.pm.LauncherApps::class.java)
                    val user = android.os.UserHandle.getUserHandleForUid(target.userId * 100_000)
                    check(launcher.getActivityList(target.packageName, user).isEmpty()) { "CheckVPN must start hidden" }
                    runOnMainSync {
                        targetContext.startActivity(android.content.Intent(targetContext,
                            sgnv.anubis.app.service.ShortcutActivity::class.java)
                            .putExtra("package", target.key)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    kotlinx.coroutines.withTimeout(15_000) {
                        while (launcher.getActivityList(target.packageName, user).isEmpty()) kotlinx.coroutines.delay(100)
                    }
                    check(app.orchestrator.lastError.value == null) { app.orchestrator.lastError.value.orEmpty() }
                } finally {
                    if (oldGroup == null) app.appRepository.removeApp(target.key)
                    else app.appRepository.setAppGroup(target.key, oldGroup)
                }
            }
        }
        finish(if (result.isSuccess) 0 else 1, Bundle().apply {
            putString("stream", result.fold(
                { "PASS hidden lookup, serial rejection and Anubis shortcut to Shelter single-app unfreeze handoff" },
                { "FAIL: " + android.util.Log.getStackTraceString(it) }
            ))
        })
    }
}
