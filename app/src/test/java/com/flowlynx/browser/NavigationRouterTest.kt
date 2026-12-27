package com.flowlynx.browser

import com.flowlynx.browser.storage.AppPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationRouterTest {

    @Test
    fun plainQuery_usesDuckDuckGoEncoded() {
        assertEquals(
            "https://duckduckgo.com/?q=hello%20world",
            NavigationRouter.resolveNavigationUrl("hello world")
        )
    }

    @Test
    fun singleWord_isSearch() {
        assertEquals(
            "https://duckduckgo.com/?q=hello",
            NavigationRouter.resolveNavigationUrl("hello")
        )
    }

    @Test
    fun bareDomain_navigatesDirectly() {
        assertEquals(
            "https://example.com",
            NavigationRouter.resolveNavigationUrl("example.com")
        )
    }

    @Test
    fun fullHttpsUrl_navigatesDirectly() {
        assertEquals(
            "https://example.com/a",
            NavigationRouter.resolveNavigationUrl("https://example.com/a")
        )
    }

    @Test
    fun httpScheme_preserved() {
        assertEquals(
            "http://example.com",
            NavigationRouter.resolveNavigationUrl("http://example.com")
        )
    }

    @Test
    fun domainWithPathQuery_navigatesDirectly() {
        assertEquals(
            "https://example.com/a?b=1",
            NavigationRouter.resolveNavigationUrl("example.com/a?b=1")
        )
    }

    @Test
    fun emptyInput_returnsNull() {
        assertNull(NavigationRouter.resolveNavigationUrl(""))
        assertNull(NavigationRouter.resolveNavigationUrl("   "))
    }

    @Test
    fun credentialAddresses_rejectAtEveryRouterAndSearchEntry() {
        val fixtures = listOf(
            "https://user:pass@example.com", "https://user@example.com",
            "user:pass@example.com", "https://user:pass%40example.com",
            "user%3Apass%40example.com", "https://user:%GG@example.com",
            "https://user:pa ss@example.com", "https://user:pass@bad_host",
            "https : // user:pass@example.com", "https:/user:pass@example.com",
            "https//user:pass@example.com", "https:user:pass@example.com",
            "https://user:pass@", "ftp://user:pass@example.com",
            "//fixture:synthetic@navigation.invalid", "\\\\fixture:synthetic@navigation.invalid",
            "https/user:pass@example.com", "https\\user:pass@example.com",
            "https:://user:pass@example.com", "https::\\\\user:pass@example.com",
        )
        val custom = "https://search.example/search?q=%s"
        fixtures.forEachIndexed { index, input ->
            assertNull("router fixture $index", NavigationRouter.resolveNavigationUrl(input))
            assertNull("custom router fixture $index", NavigationRouter.resolveNavigationUrl(input, custom))
            assertNull("search fixture $index", NavigationRouter.toSearchUrl(input))
            assertNull("custom search fixture $index", NavigationRouter.toSearchUrl(input, custom))
            assertNull("invalid template fixture $index", NavigationRouter.toSearchUrl(input, "invalid"))
        }
    }

    @Test
    fun liveEncodedPathAndActualQueryFragment_remainVerbatim() {
        val live = "https://example.com/a%3Fb%23c%20d%2Fe/%C3%A9%25/@name?q=value#route"
        assertEquals(live, NavigationRouter.resolveNavigationUrl(live))
        assertEquals("https://example.com//path/@name?q=foo@bar.com#route",
            NavigationRouter.resolveNavigationUrl("example.com//path/@name?q=foo@bar.com#route"))
        assertEquals("https://example.com?q=foo@bar.com#route",
            NavigationRouter.resolveNavigationUrl("example.com?q=foo@bar.com#route"))
        assertEquals("https://search.example/search?q=foo%40bar.com",
            NavigationRouter.resolveNavigationUrl("foo@bar.com", "https://search.example/search?q=%s"))
    }

    @Test
    fun emailLikeInput_fallsBackToSearch() {
        val result = NavigationRouter.resolveNavigationUrl("foo@bar.com")!!
        assertEquals(true, result.startsWith("https://duckduckgo.com/?q="))
    }

    @Test
    fun unsupportedScheme_fallsBackToSearch() {
        val ftp = NavigationRouter.resolveNavigationUrl("ftp://example.com")!!
        assertEquals(true, ftp.startsWith("https://duckduckgo.com/?q="))
        val js = NavigationRouter.resolveNavigationUrl("javascript:alert(1)")!!
        assertEquals(true, js.startsWith("https://duckduckgo.com/?q="))
        val about = NavigationRouter.resolveNavigationUrl("about:blank")!!
        assertEquals(true, about.startsWith("https://duckduckgo.com/?q="))
    }

    @Test
    fun trimsWhitespace() {
        assertEquals(
            "https://example.com",
            NavigationRouter.resolveNavigationUrl("  example.com  ")
        )
    }

    @Test
    fun localhost_navigatesDirectly() {
        assertEquals(
            "https://localhost",
            NavigationRouter.resolveNavigationUrl("localhost")
        )
    }

    @Test
    fun queryEncoding_utf8() {
        assertEquals(
            "https://duckduckgo.com/?q=caf%C3%A9",
            NavigationRouter.resolveNavigationUrl("café")
        )
    }

    @Test
    fun ipv4Valid_navigatesDirectly() {
        assertEquals(
            "https://192.168.0.1",
            NavigationRouter.resolveNavigationUrl("192.168.0.1")
        )
    }

    @Test
    fun ipv4OctetOutOfRange_fallsBackToSearch() {
        val over = NavigationRouter.resolveNavigationUrl("999.999.999.999")!!
        assertEquals(true, over.startsWith("https://duckduckgo.com/?q="))
        val high = NavigationRouter.resolveNavigationUrl("256.1.1.1")!!
        assertEquals(true, high.startsWith("https://duckduckgo.com/?q="))
    }

    @Test
    fun localhostWithPort_navigatesDirectly() {
        assertEquals(
            "https://localhost:8080",
            NavigationRouter.resolveNavigationUrl("localhost:8080")
        )
        assertEquals(
            "https://localhost:3000/path",
            NavigationRouter.resolveNavigationUrl("localhost:3000/path")
        )
    }

    @Test
    fun atInPath_navigatesDirectly() {
        assertEquals(
            "https://example.com/@foo",
            NavigationRouter.resolveNavigationUrl("example.com/@foo")
        )
    }

    @Test
    fun trailingDotFqdn_navigatesDirectly() {
        assertEquals(
            "https://example.com.",
            NavigationRouter.resolveNavigationUrl("example.com.")
        )
    }

    @Test
    fun fileScheme_fallsBackToSearch() {
        val result = NavigationRouter.resolveNavigationUrl("file:///etc/hosts")!!
        assertEquals(true, result.startsWith("https://duckduckgo.com/?q="))
    }

    @Test
    fun aboutConfig_routesToEngineConfigPage() {
        assertEquals(
            "chrome://geckoview/content/config.xhtml",
            NavigationRouter.resolveNavigationUrl("about:config")
        )
    }

    @Test
    fun aboutConfig_caseAndWhitespace_routesToEngineConfigPage() {
        assertEquals(
            "chrome://geckoview/content/config.xhtml",
            NavigationRouter.resolveNavigationUrl("  About:Config  ")
        )
        assertEquals(
            "chrome://geckoview/content/config.xhtml",
            NavigationRouter.resolveNavigationUrl("ABOUT:CONFIG")
        )
    }

    @Test
    fun otherInternalPages_keepSearchFallback() {
        val memory = NavigationRouter.resolveNavigationUrl("about:memory")!!
        assertEquals(true, memory.startsWith("https://duckduckgo.com/?q="))
        val chrome = NavigationRouter.resolveNavigationUrl("chrome://geckoview/content/config.xhtml")!!
        assertEquals(true, chrome.startsWith("https://duckduckgo.com/?q="))
        val resource = NavigationRouter.resolveNavigationUrl("resource://android/assets/offline.html")!!
        assertEquals(true, resource.startsWith("https://duckduckgo.com/?q="))
    }

    // --- Spec 6.1 template-driven routing. ---

    @Test
    fun templateOverride_routesSearchThroughTemplate() {
        assertEquals(
            "https://www.startpage.com/sp/search?query=hello%20world",
            NavigationRouter.resolveNavigationUrl(
                "hello world",
                "https://www.startpage.com/sp/search?query=%s",
            ),
        )
        assertEquals(
            "https://www.google.com/search?q=hello",
            NavigationRouter.resolveNavigationUrl(
                "hello",
                "https://www.google.com/search?q=%s",
            ),
        )
    }

    @Test
    fun templateOverride_explicitUrlStillNavigatesDirectly() {
        assertEquals(
            "https://example.com/a",
            NavigationRouter.resolveNavigationUrl(
                "https://example.com/a",
                "https://www.google.com/search?q=%s",
            ),
        )
        assertEquals(
            "https://example.com",
            NavigationRouter.resolveNavigationUrl(
                "example.com",
                "https://www.google.com/search?q=%s",
            ),
        )
    }

    @Test
    fun templateOverride_aboutConfigBypassKept() {
        assertEquals(
            "chrome://geckoview/content/config.xhtml",
            NavigationRouter.resolveNavigationUrl(
                "about:config",
                "https://www.google.com/search?q=%s",
            ),
        )
    }

    @Test
    fun invalidTemplate_fallsBackToDefault() {
        assertEquals(
            "https://duckduckgo.com/?q=hello",
            NavigationRouter.toSearchUrl("hello", "not a url"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=hello",
            NavigationRouter.toSearchUrl("hello", "https://example.com/?q=%s&x=%s"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=hello",
            NavigationRouter.toSearchUrl("hello", "ftp://example.com/?q=%s"),
        )
    }

    @Test
    fun encodeOnce_percentUnicodeAndSpaces() {
        // `%` encodes to %25 exactly once (never %2525).
        assertEquals(
            "https://duckduckgo.com/?q=100%25%20sure",
            NavigationRouter.toSearchUrl("100% sure"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=caf%C3%A9%20au%20lait",
            NavigationRouter.toSearchUrl("café au lait"),
        )
        // URL-like punctuation in plain input stays query text, encoded once.
        val urlLike = NavigationRouter.resolveNavigationUrl("example.com?x=1&y=2 z")!!
        assertEquals(true, urlLike.startsWith("https://duckduckgo.com/?q="))
        assertEquals(false, "%2520" in urlLike)
    }

    @Test
    fun isValidSearchTemplate_matrix() {
        assertEquals(true, NavigationRouter.isValidSearchTemplate("https://duckduckgo.com/?q=%s"))
        assertEquals(true, NavigationRouter.isValidSearchTemplate("http://example.com/s?q=%s"))
        assertEquals(true, NavigationRouter.isValidSearchTemplate("https://example.com/search?query=%s&lang=en"))
        assertEquals(false, NavigationRouter.isValidSearchTemplate("https://example.com/?q="))
        assertEquals(false, NavigationRouter.isValidSearchTemplate("https://example.com/?q=%s&x=%s"))
        assertEquals(false, NavigationRouter.isValidSearchTemplate("ftp://example.com/?q=%s"))
        assertEquals(false, NavigationRouter.isValidSearchTemplate("https://user:pass@example.com/?q=%s"))
        assertEquals(false, NavigationRouter.isValidSearchTemplate("https://user@example.com/?q=%s"))
        assertEquals(false, NavigationRouter.isValidSearchTemplate(""))
        // Hardened: credential-like query params, fragments, host smuggling.
        assertEquals(false, NavigationRouter.isValidSearchTemplate("https://example.com/?q=%s&api_key=SECRET"))
        assertEquals(false, NavigationRouter.isValidSearchTemplate("https://example.com/?q=%s&TOKEN=abc"))
        assertEquals(false, NavigationRouter.isValidSearchTemplate("https://example.com/?q=%s&Auth=x"))
        assertEquals(false, NavigationRouter.isValidSearchTemplate("https://example.com/?q=%s#frag"))
        assertEquals(false, NavigationRouter.isValidSearchTemplate("https://%s.example.com/?q=x"))
    }

    @Test
    fun searxngExpandedTemplate_routesSearch() {
        assertEquals(
            "https://search.example.com/search?q=hello%20world",
            NavigationRouter.resolveNavigationUrl(
                "hello world",
                "https://search.example.com/search?q=%s",
            ),
        )
    }

    // --- Stored-template -> omnibox wiring (production read path). ---

    @Test
    fun storedTemplate_reachesOmniboxRouting() {
        val google = AppPreferences.resolveSearchTemplate("https://www.google.com/search?q=%s")
        assertEquals(
            "https://www.google.com/search?q=hello%20world",
            NavigationRouter.resolveNavigationUrl("hello world", google),
        )
        val startpage = AppPreferences.resolveSearchTemplate("https://www.startpage.com/sp/search?query=%s")
        assertEquals(
            "https://www.startpage.com/sp/search?query=caf%C3%A9",
            NavigationRouter.resolveNavigationUrl("café", startpage),
        )
    }

    @Test
    fun storedTemplate_explicitUrlStillDirect() {
        val template = AppPreferences.resolveSearchTemplate("https://www.google.com/search?q=%s")
        assertEquals(
            "https://example.com/a",
            NavigationRouter.resolveNavigationUrl("https://example.com/a", template),
        )
        assertEquals(
            "https://example.com",
            NavigationRouter.resolveNavigationUrl("example.com", template),
        )
    }

    @Test
    fun storedLegacy_migratesBeforeRouting() {
        val template = AppPreferences.resolveSearchTemplate("https://duckduckgo.com/?q={searchTerms}")
        assertEquals(
            "https://duckduckgo.com/?q=hello",
            NavigationRouter.resolveNavigationUrl("hello", template),
        )
    }

    @Test
    fun searchPreconnectOrigin_extractsSchemeHostAndPortWithoutQuery() {
        assertEquals(
            "https://duckduckgo.com",
            NavigationRouter.searchPreconnectOrigin(AppPreferences.SEARCH_DUCKDUCKGO),
        )
        assertEquals(
            "https://www.google.com",
            NavigationRouter.searchPreconnectOrigin(AppPreferences.SEARCH_GOOGLE),
        )
        assertEquals(
            "https://www.startpage.com",
            NavigationRouter.searchPreconnectOrigin(AppPreferences.SEARCH_STARTPAGE),
        )
        assertEquals(
            "https://search.example.com:8443",
            NavigationRouter.searchPreconnectOrigin("https://search.example.com:8443/search?q=%s"),
        )
        // Invalid or blank template falls back safely to default search engine origin.
        assertEquals(
            "https://duckduckgo.com",
            NavigationRouter.searchPreconnectOrigin("not-a-valid-template"),
        )
    }

    @Test
    fun speculativePreconnect_respectsPrivateModeAndCooldown() {
        assertFalse(
            NavigationRouter.shouldSpeculativePreconnect(
                isPrivate = true,
                origin = "https://duckduckgo.com",
                lastOrigin = null,
                lastPreconnectUptimeMs = -1L,
                nowUptimeMs = 1_000L,
            ),
        )
        assertTrue(
            NavigationRouter.shouldSpeculativePreconnect(
                isPrivate = false,
                origin = "https://duckduckgo.com",
                lastOrigin = null,
                lastPreconnectUptimeMs = -1L,
                nowUptimeMs = 1_000L,
            ),
        )
        // Same origin within 30s cooldown is suppressed.
        assertFalse(
            NavigationRouter.shouldSpeculativePreconnect(
                isPrivate = false,
                origin = "https://duckduckgo.com",
                lastOrigin = "https://duckduckgo.com",
                lastPreconnectUptimeMs = 1_000L,
                nowUptimeMs = 15_000L,
            ),
        )
        // Different origin or expired cooldown proceeds.
        assertTrue(
            NavigationRouter.shouldSpeculativePreconnect(
                isPrivate = false,
                origin = "https://www.google.com",
                lastOrigin = "https://duckduckgo.com",
                lastPreconnectUptimeMs = 1_000L,
                nowUptimeMs = 15_000L,
            ),
        )
        assertTrue(
            NavigationRouter.shouldSpeculativePreconnect(
                isPrivate = false,
                origin = "https://duckduckgo.com",
                lastOrigin = "https://duckduckgo.com",
                lastPreconnectUptimeMs = 1_000L,
                nowUptimeMs = 31_001L,
            ),
        )
    }
}
