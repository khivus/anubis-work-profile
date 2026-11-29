package sgnv.anubis.app.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateSelectionTest {
    @Test
    fun acceptsPublishedAndGradleApkNamesForTheInstalledVariant() {
        assertTrue(matchesUpdateApk("anubis-work-profile-0.1.6-release.apk", "0.1.6", debug = false))
        assertTrue(matchesUpdateApk("anubis-0.1.6-debug.apk", "0.1.6", debug = true))
        assertFalse(matchesUpdateApk("anubis-work-profile-0.1.6-debug.apk", "0.1.6", debug = false))
        assertFalse(matchesUpdateApk("anubis-work-profile-0.1.5-release.apk", "0.1.6", debug = false))
        assertFalse(matchesUpdateApk("anubis-nightly-a12bc34.apk", "0.1.6", debug = false))
    }

    @Test
    fun comparesPreviewNumbersNumericallyAndRanksStableAbovePreview() {
        assertTrue(UpdateInfo.compareVersions("0.1.6-beta.10", "0.1.6-beta.2") > 0)
        assertTrue(UpdateInfo.compareVersions("0.1.6", "0.1.6-beta.10") > 0)
        assertTrue(UpdateInfo.compareVersions("0.1.7-beta.1", "0.1.6") > 0)
    }
}
