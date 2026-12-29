package com.flowlynx.browser.release

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckPolicyTest {

    @Test
    fun playStoreDetection_hidesAndDisablesUpdatesOnlyForPlayStore() {
        assertTrue(UpdateCheckPolicy.isPlayStoreInstall("com.android.vending"))
        assertFalse(UpdateCheckPolicy.isUpdateUiVisible("com.android.vending"))

        assertFalse(UpdateCheckPolicy.isPlayStoreInstall(null))
        assertTrue(UpdateCheckPolicy.isUpdateUiVisible(null))
        assertTrue(UpdateCheckPolicy.isUpdateUiVisible("com.google.android.packageinstaller"))
        assertTrue(UpdateCheckPolicy.isUpdateUiVisible("com.orion.store"))
    }

    @Test
    fun autoUpdateCheckThrottle_respects12HourIntervalAndPlayStore() {
        val now = 2_000_000_000_000L
        val twelveHours = UpdateCheckPolicy.AUTO_CHECK_INTERVAL_MS

        assertFalse(UpdateCheckPolicy.shouldRunAutoUpdateCheck("com.android.vending", true, 0L, now))
        assertFalse(UpdateCheckPolicy.shouldRunAutoUpdateCheck(null, false, 0L, now))
        assertTrue(UpdateCheckPolicy.shouldRunAutoUpdateCheck(null, true, 0L, now))
        assertFalse(UpdateCheckPolicy.shouldRunAutoUpdateCheck(null, true, now - twelveHours + 1_000L, now))
        assertTrue(UpdateCheckPolicy.shouldRunAutoUpdateCheck(null, true, now - twelveHours, now))
    }

    @Test
    fun semVerComparison_ignoresPrereleasesAndDetectsNewerStableReleases() {
        assertNotNull(UpdateCheckPolicy.parseStableVersion("v1.3.0"))
        assertNull(UpdateCheckPolicy.parseStableVersion("v1.4.0-beta1"))
        assertNull(UpdateCheckPolicy.parseStableVersion("not-a-version"))

        assertTrue(UpdateCheckPolicy.isRemoteVersionNewer("1.3.0", "v1.3.1"))
        assertTrue(UpdateCheckPolicy.isRemoteVersionNewer("1.3.0", "v1.4.0"))
        assertTrue(UpdateCheckPolicy.isRemoteVersionNewer("1.3.0", "2.0.0"))
        assertFalse(UpdateCheckPolicy.isRemoteVersionNewer("1.3.0", "v1.3.0"))
        assertFalse(UpdateCheckPolicy.isRemoteVersionNewer("1.3.0", "v1.2.9"))
        assertFalse(UpdateCheckPolicy.isRemoteVersionNewer("1.3.0", "v1.4.0-rc1"))
    }

    @Test
    fun parseLatestReleaseJson_validatesTagDraftPrereleaseAndUrlOrigin() {
        val newerJson = """
            {
              "tag_name": "v1.3.1",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/JorgeAlmeida04/flowlynx/releases/tag/v1.3.1"
            }
        """.trimIndent()
        val res = UpdateCheckPolicy.parseLatestReleaseJson(newerJson, "1.3.0")
        assertTrue(res is UpdateCheckPolicy.UpdateCheckResult.UpdateAvailable)
        val avail = res as UpdateCheckPolicy.UpdateCheckResult.UpdateAvailable
        assertEquals("v1.3.1", avail.latestTag)
        assertEquals("https://github.com/JorgeAlmeida04/flowlynx/releases/tag/v1.3.1", avail.releaseUrl)

        val untrustedUrlJson = """
            {
              "tag_name": "v1.4.0",
              "draft": false,
              "prerelease": false,
              "html_url": "https://evil.example/payload.apk"
            }
        """.trimIndent()
        val safeRes = UpdateCheckPolicy.parseLatestReleaseJson(untrustedUrlJson, "1.3.0")
            as UpdateCheckPolicy.UpdateCheckResult.UpdateAvailable
        assertEquals(UpdateCheckPolicy.GITHUB_RELEASES_PAGE_URL, safeRes.releaseUrl)

        val prereleaseJson = """{"tag_name":"v1.4.0","draft":false,"prerelease":true}"""
        assertTrue(
            UpdateCheckPolicy.parseLatestReleaseJson(prereleaseJson, "1.3.0")
                is UpdateCheckPolicy.UpdateCheckResult.UpToDate,
        )
    }

    @Test
    fun releaseNotes_adaptNonPlayDisclosure() {
        val playEntries = ReleaseNotesPolicy.entries(isPlayStoreInstall = true)
        val nonPlayEntries = ReleaseNotesPolicy.entries(isPlayStoreInstall = false)
        assertEquals("1.4.0", playEntries.first().versionName)
        assertFalse(playEntries.first().highlights.any { it.contains("GitHub update", ignoreCase = true) })
        assertTrue(nonPlayEntries.first().highlights.any { it.contains("GitHub update", ignoreCase = true) })
    }
}
