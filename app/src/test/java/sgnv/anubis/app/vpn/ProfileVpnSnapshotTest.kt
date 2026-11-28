package sgnv.anubis.app.vpn

import org.junit.Assert.*
import org.junit.Test

class ProfileVpnSnapshotTest {
    private val dump = "VPNs:\n  2: com.example.vpn\n    Active vpn type: 1\n  13: [Legacy VPN]\n    Active vpn type: -1\n"
    @Test fun distinguishesPersonalAndWorkVpn() {
        assertEquals(1, ProfileVpnSnapshot.activeType(dump, 2))
        assertEquals(-1, ProfileVpnSnapshot.activeType(dump, 13))
    }
    @Test fun missingProfileDoesNotFallBackToPersonal() {
        assertTrue(runCatching { ProfileVpnSnapshot.activeType(dump, 10) }.isFailure)
    }
    @Test fun missingCurrentStateDoesNotUseHistoricalLogs() {
        assertTrue(runCatching { ProfileVpnSnapshot.activeType("VPNs:\n  13: vpn\n    history: Active vpn type: 1", 13) }.isFailure)
    }
    @Test fun unknownFormatFailsClosed() {
        assertTrue(runCatching { ProfileVpnSnapshot.activeType("Permission denied", 13) }.isFailure)
    }
}
