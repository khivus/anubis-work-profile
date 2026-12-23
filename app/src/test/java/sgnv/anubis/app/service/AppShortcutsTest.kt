package sgnv.anubis.app.service

import org.junit.Assert.assertEquals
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
