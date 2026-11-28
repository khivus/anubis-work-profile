package sgnv.anubis.app

import kotlinx.coroutines.delay
import sgnv.anubis.app.data.model.*

/** Mutates only the emulator's managed profile and restores its original test configuration. */
object WholeProfileSuite {
    suspend fun run(app: AnubisApp, record: (String) -> Unit) {
        val access = app.shizukuManager.profiles
        val profile = access.profiles().single { it.type.contains("MANAGED") }
        check(profile.state == ProfileState.ACTIVE)
        val target = AppIdentity("com.example.checkvpn", profile.userId, profile.serial)
        check(access.application(target).enabled)
        val policies = app.profilePolicies
        check(!policies.isEnabled(profile)) { "Disable existing profile mode before running mutation tests" }
        app.vpnClientManager.refreshVpnState()
        check(!app.vpnClientManager.vpnActive.value) { "Test requires initial VPN-off state" }
        record("Target profile VPN query: ${runCatching { access.hasVpn(target) }}")
        val previous = app.appRepository.getAppGroup(target.key)
        val client = sgnv.anubis.app.settings.AppSettings.loadSelectedVpnClient(app)
        try {
            app.appRepository.setAppGroup(target.key, AppGroup.VPN_ONLY)
            check(runCatching { policies.configure(profile, true) }.isFailure)
            app.appRepository.setAppGroup(target.key, AppGroup.LOCAL)
            policies.configure(profile, true)
            check(runCatching { app.appRepository.setAppGroup(target.key, AppGroup.VPN_ONLY) }.isFailure)
            record("PASS opt-in rejects conflicting groups in both directions")
            val badBackup = """{"version":2,"settings":{},"groups":{"VPN_ONLY":["${target.key}"]}}"""
            val importResult = sgnv.anubis.app.data.backup.BackupRepository(app, app.appRepository)
                .import(badBackup, sgnv.anubis.app.data.backup.ImportMode.REPLACE)
            check(importResult.isFailure && app.appRepository.getAppGroup(target.key) == AppGroup.LOCAL)
            record("PASS conflicting backup rejected before existing assignments are cleared")
            policies.applyVpnState(true).getOrThrow()
            check(access.profiles().single { it.userId == profile.userId }.state == ProfileState.PAUSED)
            check(policies.ownsPause(profile))
            record("PASS whole-profile policy pauses Work and confirms stopped state")
            val recreated = sgnv.anubis.app.service.ProfilePolicyManager(app, app.shizukuManager, app.appRepository)
            check(recreated.isEnabled(profile) && recreated.ownsPause(profile))
            record("PASS mode and pause ownership survive manager recreation")
            app.startActivity(android.content.Intent(app, sgnv.anubis.app.ui.MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            delay(500)
            app.orchestrator.launchLocal(target.key, client, null)
            check(app.orchestrator.lastError.value == null) { app.orchestrator.lastError.value.orEmpty() }
            check(access.profiles().single { it.userId == profile.userId }.state == ProfileState.ACTIVE)
            check(!policies.ownsPause(profile))
            record("PASS local launch resumes owned pause and opens Work via LauncherApps")
            policies.applyVpnState(true).getOrThrow()
            val shortcut = android.content.Intent(app, sgnv.anubis.app.service.ShortcutActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("package", target.key).putExtra("group", "LOCAL")
            app.startActivity(shortcut)
            kotlinx.coroutines.withTimeout(20_000) {
                while (access.profiles().single { it.userId == profile.userId }.state != ProfileState.ACTIVE || policies.ownsPause(profile)) delay(100)
            }
            delay(500)
            check(access.profiles().single { it.userId == profile.userId }.state == ProfileState.ACTIVE)
            check(app.orchestrator.lastError.value == null) { app.orchestrator.lastError.value.orEmpty() }
            record("PASS shortcut resumes and launches the correct Work instance")
            val realClient = sgnv.anubis.app.vpn.SelectedVpnClient.fromKnown(sgnv.anubis.app.vpn.VpnClientType.V2RAY_NG)
            app.orchestrator.enable(realClient)
            check(app.vpnClientManager.vpnActive.value) { app.orchestrator.lastError.value ?: "v2rayNG did not connect" }
            check(access.profiles().single { it.userId == profile.userId }.state == ProfileState.PAUSED)
            record("PASS real v2rayNG VPN activation leaves entire Work profile paused")
            check(policies.applyVpnState(false).isFailure)
            check(access.profiles().single { it.userId == profile.userId }.state == ProfileState.PAUSED)
            record("PASS recovery refuses to resume Work while real VPN remains active")
            app.orchestrator.launchLocal(target.key, realClient, realClient.packageName)
            check(!app.vpnClientManager.vpnActive.value) { "VPN still active after local launch" }
            check(access.profiles().single { it.userId == profile.userId }.state == ProfileState.ACTIVE)
            check(app.orchestrator.lastError.value == null) { app.orchestrator.lastError.value.orEmpty() }
            record("PASS real VPN disconnection precedes Work profile resume and app launch")
            access.setQuietMode(profile.userId, profile.serial, true)
            check(!policies.ownsPause(profile))
            policies.applyVpnState(true).getOrThrow()
            policies.applyVpnState(false).getOrThrow()
            check(access.profiles().single { it.userId == profile.userId }.state == ProfileState.PAUSED)
            app.orchestrator.launchLocal(target.key, client, null)
            check(app.orchestrator.lastError.value != null)
            record("PASS user/manager-owned pause is neither claimed nor automatically resumed")
        } finally {
            app.vpnClientManager.refreshVpnState()
            if (app.vpnClientManager.vpnActive.value) {
                val cleanupClient = sgnv.anubis.app.vpn.SelectedVpnClient.fromKnown(sgnv.anubis.app.vpn.VpnClientType.V2RAY_NG)
                app.orchestrator.disable(cleanupClient, cleanupClient.packageName)
            }
            check(!app.vpnClientManager.vpnActive.value)
            access.setQuietMode(profile.userId, profile.serial, false)
            policies.applyVpnState(false).getOrThrow()
            if (policies.isEnabled(profile)) policies.configure(profile, false)
            if (previous == null) app.appRepository.removeApp(target.key)
            else app.appRepository.setAppGroup(target.key, previous)
        }
        val restored = access.profiles().single { it.userId == profile.userId }
        check(restored.serial == profile.serial && restored.shellRestricted == profile.shellRestricted)
        record("PASS original active profile, owner policy and app assignment restored")
    }
}
