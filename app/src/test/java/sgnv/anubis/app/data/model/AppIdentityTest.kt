package sgnv.anubis.app.data.model

import org.junit.Assert.*
import org.junit.Test

class AppIdentityTest {
    @Test fun samePackageHasIndependentProfileKeys() {
        assertNotEquals(AppIdentity("com.example.app", 7, 2).key, AppIdentity("com.example.app", 13, 3).key)
    }
    @Test fun recycledUserIdCannotMatchOldProfile() {
        assertNotEquals(AppIdentity("com.example.app", 13, 3), AppIdentity("com.example.app", 13, 4))
    }
    @Test fun serializationPreservesNonDefaultUserAndSerial() {
        val target = AppIdentity("com.example_app.test", 27, 9876543210)
        assertEquals(target, AppIdentity.parse(target.key))
    }
    @Test fun invalidOrAmbiguousTargetsAreRejected() {
        listOf("com.example.app", "0:1:com.example.app:10", "-1:2:com.example.app",
            "10:-1:com.example.app", "10:1:com.example.app;reboot", "bad:1:com.example.app").forEach {
            assertTrue(it, runCatching { AppIdentity.parse(it) }.isFailure)
        }
    }
    @Test fun policiesStayIndependentForSamePackage() {
        val personal = AppIdentity("com.example.app", 2, 8)
        val work = AppIdentity("com.example.app", 13, 9)
        val policies = mapOf(personal to AppGroup.LOCAL, work to AppGroup.VPN_ONLY)
        assertEquals(AppGroup.LOCAL, policies[personal])
        assertEquals(AppGroup.VPN_ONLY, policies[work])
        assertNull(policies[work.copy(serial = 10)])
    }
}
