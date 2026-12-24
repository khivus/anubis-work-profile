package sgnv.anubis.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import sgnv.anubis.app.data.model.AndroidProfile
import sgnv.anubis.app.data.model.ProfileState
import sgnv.anubis.app.i18n.ProfileLabels
import org.junit.Test
import sgnv.anubis.app.data.model.AppIdentity
import sgnv.anubis.app.data.model.InstalledAppInfo

class AppShortcutsTest {
    private val work = InstalledAppInfo(
        packageName = "example.mail", label = "Mail · Pro", isSystem = false,
        identity = AppIdentity("example.mail", 13, 42), profileName = "Рабочий"
    )
    private val personal = work.copy(
        identity = AppIdentity(work.packageName, 0, 0), profileName = "Основной"
    )

    @Test fun toggleRelabelsBothCopiesWithoutChangingTargets() {
        val apps = listOf(work, personal)
        val plain = mapOf("stealth_13:42:example.mail" to "Mail · Pro", "stealth_0:0:example.mail" to "Mail · Pro")
        assertEquals(plain, AppShortcuts.labels(apps, false))
        assertEquals(mapOf(
            "stealth_13:42:example.mail" to "Mail · Pro · Рабочий",
            "stealth_0:0:example.mail" to "Mail · Pro · Основной"
        ), AppShortcuts.labels(apps, true))
        assertEquals(plain, AppShortcuts.labels(apps, false))
    }

    private val profile = AndroidProfile(13, 42, "Office", "MANAGED", ProfileState.PAUSED)
    private val names = mapOf(13 to "Рабочий")

    @Test fun hiddenWorkPinUsesItsOwnPackageEvenWhenOnlyMainIsListed() {
        val targets = AppShortcuts.Targets(AppShortcuts.labels(listOf(personal), false), listOf(profile), false)
        val pin = AppShortcuts.id(work.key)
        assertEquals("Office Mail", targets.resolve(pin, "Mail · Work · 13", names) {
            assertEquals(work.identity, it)
            "Office Mail"
        })
        assertEquals("Mail · Pro", targets.resolve(AppShortcuts.id(personal.key), "", names) {
            error("Visible app should use the scan")
        })
    }

    @Test fun unavailableWorkPackageCanBeRelabeledInBothDirections() {
        val off = AppShortcuts.Targets(emptyMap(), listOf(profile), false)
        val on = off.copy(showProfile = true)
        val pin = AppShortcuts.id(work.key)
        assertEquals("Mail · Pro", off.resolve(pin, "Mail · Pro · Work · 13", names) { null })
        assertEquals("Mail · Pro · Рабочий", on.resolve(pin, "Mail · Pro", names) { null })
        assertEquals("Mail · Pro · Рабочий", on.resolve(pin, "Mail · Pro · Рабочий", names) { work.packageName })
        assertEquals("Mail · Pro", off.resolve(pin, "Mail · Pro · Рабочий", names) { null })
    }

    @Test fun unknownOrReusedProfileAndControlPinsAreSkipped() {
        val targets = AppShortcuts.Targets(emptyMap(), listOf(profile), true)
        for (id in listOf("stealth_13:41:example.mail", "stealth_14:42:example.mail", "control_pause", "stealth_bad")) {
            assertNull(targets.resolve(id, "Mail", names) { error("Invalid target") })
        }
    }

    @Test fun onlyDuplicateProfileNamesNeedIds() {
        assertEquals(mapOf(0 to "Main", 13 to "Work · 13", 15 to "Work · 15"),
            ProfileLabels.shortcutNames(mapOf(0 to "Main", 13 to "Work", 15 to "Work")))
    }

    @Test fun blankAppNameFallsBackToPackage() {
        val missing = work.copy(label = " ")
        assertEquals("example.mail", missing.shortcutLabel(false))
        assertEquals("example.mail · Рабочий", missing.shortcutLabel(true))
    }
}
