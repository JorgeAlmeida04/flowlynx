package com.flowlynx.browser.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmoExtensionStoreTest {

    @Test
    fun buildSearchUrl_encodesQueryAndDefaultsToPopularAndroid() {
        val popular = AmoExtensionStore.buildSearchUrl("")
        assertTrue(popular.startsWith("https://addons.mozilla.org/api/v5/addons/search/"))
        assertTrue(popular.contains("app=android"))
        assertTrue(popular.contains("type=extension"))
        assertTrue(popular.contains("sort=users"))

        val search = AmoExtensionStore.buildSearchUrl("dark mode")
        assertTrue(search.contains("app=android"))
        assertTrue(search.contains("q=dark+mode"))
        assertTrue(search.contains("sort=relevance"))
    }

    @Test
    fun parseAmoSearchResponse_parsesValidEntriesAndDropsInsecureOrInvalidXpi() {
        val json = """
            {
              "results": [
                {
                  "guid": "uBlock0@raymondhill.net",
                  "slug": "ublock-origin",
                  "name": { "en-US": "uBlock Origin" },
                  "summary": { "en-US": "<b>Fast</b> blocker &amp; privacy guard.\nLine 2" },
                  "icon_url": "https://addons.mozilla.org/user-media/addon_icons/607/607454-64.png",
                  "icons": { "64": "https://addons.mozilla.org/icons/64.png", "32": "https://addons.mozilla.org/icons/32.png" },
                  "average_daily_users": 9500000,
                  "ratings": { "average": 4.92 },
                  "current_version": {
                    "version": "1.62.0",
                    "file": { "url": "https://addons.mozilla.org/firefox/downloads/file/12345/ublock_origin-1.62.0.xpi?src=api" }
                  }
                },
                {
                  "guid": "bad-http@example.org",
                  "slug": "insecure",
                  "name": "Insecure Addon",
                  "summary": "Should be rejected",
                  "current_version": {
                    "version": "1.0",
                    "file": { "url": "http://example.org/bad.xpi" }
                  }
                }
              ]
            }
        """.trimIndent()

        val items = AmoExtensionStore.parseAmoSearchResponse(json)
        assertEquals(1, items.size)
        val ublock = items.first()
        assertEquals("uBlock0@raymondhill.net", ublock.id)
        assertEquals("uBlock Origin", ublock.name)
        assertEquals("Fast blocker & privacy guard. Line 2", ublock.summary)
        assertEquals("1.62.0", ublock.version)
        assertEquals("https://addons.mozilla.org/icons/64.png", ublock.iconUrl)
        assertEquals(
            "https://addons.mozilla.org/firefox/downloads/file/12345/ublock_origin-1.62.0.xpi",
            ublock.xpiUrl,
        )
        assertTrue(ublock.isBundledUblock)
        assertEquals(9_500_000L, ublock.dailyUsers)
    }

    @Test
    fun curatedFallback_allHaveValidHttpsXpiAndIcons() {
        assertTrue(AmoExtensionStore.curatedFallback.size >= 6)
        for (item in AmoExtensionStore.curatedFallback) {
            assertNotNull("Invalid XPI URL for ${item.name}", ExtensionInstaller.validateRemoteXpiUrl(item.xpiUrl))
            assertNotNull("Invalid icon URL for ${item.name}", AmoExtensionStore.validateHttpsIconUrl(item.iconUrl))
            assertTrue(item.name.isNotBlank())
            assertTrue(item.summary.isNotBlank())
        }
        assertTrue(AmoExtensionStore.curatedFallback.first().isBundledUblock)
        assertFalse(AmoExtensionStore.curatedFallback[1].isBundledUblock)
    }

    @Test
    fun validateHttpsIconUrl_rejectsHttpAndUserInfo() {
        assertNull(AmoExtensionStore.validateHttpsIconUrl("http://addons.mozilla.org/icon.png"))
        assertNull(AmoExtensionStore.validateHttpsIconUrl("https://user:pass@addons.mozilla.org/icon.png"))
        assertNull(AmoExtensionStore.validateHttpsIconUrl("https://addons.mozilla.org/icon with space.png"))
        assertEquals(
            "https://addons.mozilla.org/icon.png",
            AmoExtensionStore.validateHttpsIconUrl("https://addons.mozilla.org/icon.png"),
        )
    }

    @Test
    fun formatUsersCount_formatsCompactly() {
        assertEquals("9.5M", AmoExtensionStore.formatUsersCount(9_500_000L))
        assertEquals("2M", AmoExtensionStore.formatUsersCount(2_000_000L))
        assertEquals("420K", AmoExtensionStore.formatUsersCount(420_000L))
        assertEquals("850", AmoExtensionStore.formatUsersCount(850L))
        assertEquals("", AmoExtensionStore.formatUsersCount(0L))
    }
}
