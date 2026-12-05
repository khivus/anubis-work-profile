package sgnv.anubis.app.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateSelectionTest {
    @Test
    fun acceptsReleaseUrlsFromTheRenamedRepository() {
        assertTrue(isReleaseUrl("https://github.com/khivus/anubis-work-profile/releases/tag/v0.2.0"))
        assertTrue(isReleaseUrl("https://github.com/khivus/anubis-work-profile/releases/download/v0.2.0/anubis.apk"))
        assertTrue(isReleaseUrl("https://github.com/khivus/anubis/releases/tag/v0.1.8"))
        assertFalse(isReleaseUrl("https://github.com/sogonov/anubis/releases/tag/v0.2.0"))
        assertFalse(isReleaseUrl("https://github.com/khivus/anubis-work-profile-copy/releases/tag/v0.2.0"))
    }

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
