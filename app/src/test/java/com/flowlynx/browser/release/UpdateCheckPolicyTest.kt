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
        assertEquals("1.5.1", playEntries.first().versionName)
        assertEquals(7, playEntries.first().versionCode)
        assertFalse(playEntries.first().highlights.any { it.contains("GitHub update", ignoreCase = true) })
        assertTrue(nonPlayEntries.first().highlights.any { it.contains("GitHub update", ignoreCase = true) })
        assertTrue(playEntries.first().highlights.any { it.contains("Global Browsing History", ignoreCase = true) })
        assertTrue(playEntries.first().highlights.any { it.contains("Download Manager", ignoreCase = true) })
        assertTrue(playEntries.first().highlights.any { it.contains("private workspaces", ignoreCase = true) })
        assertTrue(playEntries.first().hasNotificationOptInShortcut)
        assertFalse(playEntries.first().hasMediaSettingsShortcut)
        assertFalse(playEntries.first { it.versionName == "1.5.0" }.hasMediaSettingsShortcut)
        assertFalse(playEntries.first { it.versionName == "1.4.0" }.hasMediaSettingsShortcut)
        assertTrue(playEntries.first { it.versionName == "1.3.0" }.hasMediaSettingsShortcut)
        // Zero em dashes in v1.5.1 release notes.
        assertFalse(playEntries.first().headline.contains("—"))
        assertTrue(playEntries.first().highlights.none { it.contains("—") })
        assertTrue(nonPlayEntries.first().highlights.none { it.contains("—") })
    }

    @Test
    fun directUpdater_selectsMatchedAbiAndVerifiesSha256SumsStrictly() {
        val json = """
            {
              "tag_name": "v1.5.1",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/JorgeAlmeida04/flowlynx/releases/tag/v1.5.1",
              "assets": [
                {
                  "name": "flowlynx-v1.5.1-arm64-v8a.apk",
                  "size": 45000000,
                  "browser_download_url": "https://github.com/JorgeAlmeida04/flowlynx/releases/download/v1.5.1/flowlynx-v1.5.1-arm64-v8a.apk"
                },
                {
                  "name": "flowlynx-v1.5.1-x86_64.apk",
                  "size": 46000000,
                  "browser_download_url": "https://github.com/JorgeAlmeida04/flowlynx/releases/download/v1.5.1/flowlynx-v1.5.1-x86_64.apk"
                },
                {
                  "name": "SHA256SUMS.txt",
                  "size": 256,
                  "browser_download_url": "https://github.com/JorgeAlmeida04/flowlynx/releases/download/v1.5.1/SHA256SUMS.txt"
                },
                {
                  "name": "flowlynx-v1.5.1-armeabi-v7a.apk",
                  "size": 44000000,
                  "browser_download_url": "https://evil.example/releases/download/v1.5.1/flowlynx-v1.5.1-armeabi-v7a.apk"
                }
              ]
            }
        """.trimIndent()

        val res = UpdateCheckPolicy.parseLatestReleaseJson(json, "1.5.0")
            as UpdateCheckPolicy.UpdateCheckResult.UpdateAvailable
        // Untrusted evil.example asset is stripped at parse time.
        assertEquals(3, res.assets.size)

        val armPkg = UpdateCheckPolicy.selectDirectUpdatePackage(res.assets, listOf("arm64-v8a", "armeabi-v7a"))
        assertNotNull(armPkg)
        assertEquals("arm64-v8a", armPkg!!.matchedAbi)
        assertEquals("flowlynx-v1.5.1-arm64-v8a.apk", armPkg.apkAsset.name)
        assertEquals("SHA256SUMS.txt", armPkg.checksumsAsset.name)

        val x86Pkg = UpdateCheckPolicy.selectDirectUpdatePackage(res.assets, listOf("x86_64"))
        assertNotNull(x86Pkg)
        assertEquals("x86_64", x86Pkg!!.matchedAbi)

        // Missing SHA256SUMS.txt must refuse direct update packaging.
        assertNull(
            UpdateCheckPolicy.selectDirectUpdatePackage(
                res.assets.filterNot { it.name == "SHA256SUMS.txt" },
                listOf("arm64-v8a"),
            ),
        )

        // SHA-256 verification: exact match passes; mismatch / missing / malformed rejected.
        val goodHash = "a".repeat(64)
        val badHash = "b".repeat(64)
        val sums = """
            $goodHash  flowlynx-v1.5.1-arm64-v8a.apk
            ${"c".repeat(64)}  flowlynx-v1.5.1-x86_64.apk
        """.trimIndent()
        assertTrue(UpdateCheckPolicy.verifyExpectedSha256(sums, "flowlynx-v1.5.1-arm64-v8a.apk", goodHash.uppercase()))
        assertFalse(UpdateCheckPolicy.verifyExpectedSha256(sums, "flowlynx-v1.5.1-arm64-v8a.apk", badHash))
        assertFalse(UpdateCheckPolicy.verifyExpectedSha256(sums, "unknown.apk", goodHash))
        assertFalse(UpdateCheckPolicy.verifyExpectedSha256(sums, "flowlynx-v1.5.1-arm64-v8a.apk", "short"))

        // Redirect URL & Play suppression checks.
        assertTrue(UpdateCheckPolicy.isAllowedDownloadRedirectUrl("https://objects.githubusercontent.com/github-production-release-asset/123"))
        assertFalse(UpdateCheckPolicy.isAllowedDownloadRedirectUrl("http://objects.githubusercontent.com/insecure"))
        assertFalse(UpdateCheckPolicy.isAllowedDownloadRedirectUrl("https://evil.example/file.apk"))
        assertFalse(UpdateCheckPolicy.isDirectUpdaterAllowed(buildConfigEnabled = false, installerPackageName = null))
        assertFalse(UpdateCheckPolicy.isDirectUpdaterAllowed(buildConfigEnabled = true, installerPackageName = "com.android.vending"))
        assertTrue(UpdateCheckPolicy.isDirectUpdaterAllowed(buildConfigEnabled = true, installerPackageName = null))
    }
}
