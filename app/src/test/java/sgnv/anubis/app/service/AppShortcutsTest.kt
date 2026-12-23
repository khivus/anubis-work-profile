package sgnv.anubis.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import sgnv.anubis.app.data.model.AppIdentity
import sgnv.anubis.app.data.model.InstalledAppInfo

class AppShortcutsTest {
    private val work = InstalledAppInfo(
        packageName = "example.mail", label = "Mail · Pro", isSystem = false,
        identity = AppIdentity("example.mail", 13, 42), profileName = "Рабочий · 13",
        isWorkProfile = true
    )
    private val personal = work.copy(
        identity = AppIdentity(work.packageName, 0, 0), profileName = "Main · 0", isWorkProfile = false
    )

    @Test fun onlyWorkPinsOmitProfile() {
        assertEquals("Mail · Pro", work.shortcutLabel)
        assertEquals("Mail · Pro · Main · 0", personal.shortcutLabel)
        assertEquals("example.mail", work.copy(label = " ").shortcutLabel)
    }

    @Test fun refreshMatchesFullIdentityAcrossLanguages() {
        val labels = AppShortcuts.workLabels(listOf(work, personal))
        assertEquals(mapOf("stealth_13:42:example.mail" to "Mail · Pro"), labels)
        assertNull(labels["stealth_13:41:example.mail"])
        assertNull(labels["control_pause"])
        assertEquals(labels, AppShortcuts.workLabels(listOf(work.copy(profileName = "Work · 13"))))
    }
}
