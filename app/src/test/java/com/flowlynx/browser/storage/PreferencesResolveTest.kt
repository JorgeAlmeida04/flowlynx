package com.flowlynx.browser.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreferencesResolveTest {

    @Test
    fun defaults_matchSpec() {
        assertEquals("COMPACT_LIST", AppPreferences.DEFAULT_TAB_SWITCHER_MODE)
        assertEquals("ACTIVE_WORKSPACE", AppPreferences.DEFAULT_EXTERNAL_INTENT_ROUTING)
        assertTrue(AppPreferences.DEFAULT_SEARCH_ENGINE_URL_VALUE.contains("duckduckgo.com"))
        assertEquals("https://duckduckgo.com/?q=%s", AppPreferences.DEFAULT_SEARCH_ENGINE_URL_VALUE)
        assertEquals(false, AppPreferences.DEFAULT_DESKTOP_SITE)
        assertEquals(0, AppPreferences.DEFAULT_MAX_ACTIVE_SESSIONS)
    }

    @Test
    fun keyNames_areStable() {
        assertEquals("active_workspace_id", AppPreferences.ACTIVE_WORKSPACE_ID.name)
        assertEquals("default_inbox_workspace_id", AppPreferences.DEFAULT_INBOX_WORKSPACE_ID.name)
        assertEquals("tab_switcher_mode", AppPreferences.TAB_SWITCHER_MODE.name)
        assertEquals("external_intent_routing", AppPreferences.EXTERNAL_INTENT_ROUTING.name)
        assertEquals("default_search_engine_url", AppPreferences.DEFAULT_SEARCH_ENGINE_URL.name)
        assertEquals("desktop_site_default", AppPreferences.DESKTOP_SITE_DEFAULT.name)
        assertEquals("max_active_sessions", AppPreferences.MAX_ACTIVE_SESSIONS.name)
        assertEquals("active_tab_abc", AppPreferences.activeTabKey("abc").name)
    }

    @Test
    fun validPointer_isKept() {
        val ordered = listOf("ws-1", "ws-2")
        assertEquals("ws-2", AppPreferences.resolvePointer(ordered, "ws-2"))
    }

    @Test
    fun stalePointer_fallsBackToFirstByOrder() {
        val ordered = listOf("ws-1", "ws-2")
        assertEquals("ws-1", AppPreferences.resolvePointer(ordered, "deleted-workspace"))
        assertEquals("ws-1", AppPreferences.resolvePointer(ordered, null))
        assertEquals("ws-1", AppPreferences.resolvePointer(ordered, ""))
    }

    @Test
    fun emptyWorkspace_yieldsNullPointer() {
        assertNull(AppPreferences.resolvePointer(emptyList(), "ws-1"))
        assertNull(AppPreferences.resolvePointer(emptyList(), null))
    }

    @Test
    fun switcherMode_defaultIsCompactList() {
        assertEquals("COMPACT_LIST", AppPreferences.DEFAULT_TAB_SWITCHER_MODE)
        assertEquals("COMPACT_LIST", AppPreferences.TAB_SWITCHER_COMPACT_LIST)
        assertEquals("VISUAL_CARDS", AppPreferences.TAB_SWITCHER_VISUAL_CARDS)
        assertEquals("COMPACT_LIST", AppPreferences.resolveTabSwitcherMode(null))
    }

    @Test
    fun switcherMode_sanitizeFallback() {
        assertEquals("COMPACT_LIST", AppPreferences.sanitizeTabSwitcherMode(null))
        assertEquals("COMPACT_LIST", AppPreferences.sanitizeTabSwitcherMode(""))
        assertEquals("COMPACT_LIST", AppPreferences.sanitizeTabSwitcherMode("   "))
        assertEquals("COMPACT_LIST", AppPreferences.sanitizeTabSwitcherMode("GRID"))
        assertEquals("COMPACT_LIST", AppPreferences.sanitizeTabSwitcherMode("compact_list"))
        assertEquals("COMPACT_LIST", AppPreferences.sanitizeTabSwitcherMode("COMPACT_LIST"))
        assertEquals("VISUAL_CARDS", AppPreferences.sanitizeTabSwitcherMode("VISUAL_CARDS"))
        assertEquals("VISUAL_CARDS", AppPreferences.sanitizeTabSwitcherMode("  VISUAL_CARDS  "))
    }

    @Test
    fun switcherMode_resolveRoundTrip() {
        // Write path funnels through the sanitizer, so only the two valid
        // tokens ever persist; reads fall back to COMPACT_LIST otherwise.
        assertEquals(
            "COMPACT_LIST",
            AppPreferences.resolveTabSwitcherMode(
                AppPreferences.sanitizeTabSwitcherMode("UNKNOWN_MODE"),
            ),
        )
        assertEquals(
            "VISUAL_CARDS",
            AppPreferences.resolveTabSwitcherMode(
                AppPreferences.sanitizeTabSwitcherMode("VISUAL_CARDS"),
            ),
        )
        assertEquals(
            "COMPACT_LIST",
            AppPreferences.resolveTabSwitcherMode(
                AppPreferences.sanitizeTabSwitcherMode(null),
            ),
        )
    }

    // --- Spec 6.1 search templates. ---

    @Test
    fun searchPresets_areValid() {
        assertEquals(true, AppPreferences.validateSearchTemplate(AppPreferences.SEARCH_DUCKDUCKGO))
        assertEquals(true, AppPreferences.validateSearchTemplate(AppPreferences.SEARCH_STARTPAGE))
        assertEquals(true, AppPreferences.validateSearchTemplate(AppPreferences.SEARCH_GOOGLE))
    }

    @Test
    fun searchTemplate_rejectsBadPlaceholderCount() {
        assertEquals(false, AppPreferences.validateSearchTemplate("https://example.com/?q="))
        assertEquals(false, AppPreferences.validateSearchTemplate("https://example.com/?q=%s&x=%s"))
        assertEquals(false, AppPreferences.validateSearchTemplate("https://example.com/%s/%s"))
    }

    @Test
    fun searchTemplate_rejectsSchemeAndCredentials() {
        assertEquals(false, AppPreferences.validateSearchTemplate("ftp://example.com/?q=%s"))
        assertEquals(false, AppPreferences.validateSearchTemplate("javascript:alert(%s)"))
        assertEquals(false, AppPreferences.validateSearchTemplate("https://user:pass@example.com/?q=%s"))
        assertEquals(false, AppPreferences.validateSearchTemplate("https://user@example.com/?q=%s"))
        assertEquals(false, AppPreferences.validateSearchTemplate("example.com/?q=%s"))
        assertEquals(false, AppPreferences.validateSearchTemplate(null))
        assertEquals(false, AppPreferences.validateSearchTemplate(""))
        assertEquals(false, AppPreferences.validateSearchTemplate("https://example.com/?q=%s with space"))
        // Hardened: credential-like params, fragments, host smuggling.
        assertEquals(false, AppPreferences.validateSearchTemplate("https://example.com/?q=%s&api_key=SECRET"))
        assertEquals(false, AppPreferences.validateSearchTemplate("https://example.com/?q=%s&access_token=x"))
        assertEquals(false, AppPreferences.validateSearchTemplate("https://example.com/?q=%s&password=x"))
        assertEquals(false, AppPreferences.validateSearchTemplate("https://example.com/?q=%s#frag"))
        assertEquals(false, AppPreferences.validateSearchTemplate("https://%s.example.com/?q=x"))
        assertEquals(true, AppPreferences.validateSearchTemplate("https://example.com/search?query=%s&lang=en"))
    }

    @Test
    fun searchTemplate_sanitizeRoundTrip() {
        assertEquals(
            "https://example.com/?q=%s",
            AppPreferences.sanitizeSearchTemplate("  https://example.com/?q=%s  "),
        )
        assertNull(AppPreferences.sanitizeSearchTemplate("https://example.com/?q="))
        assertNull(AppPreferences.sanitizeSearchTemplate("ftp://example.com/?q=%s"))
    }

    @Test
    fun searchTemplate_legacyMigratesOnRead() {
        assertEquals(
            "https://duckduckgo.com/?q=%s",
            AppPreferences.resolveSearchTemplate("https://duckduckgo.com/?q={searchTerms}"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%s",
            AppPreferences.resolveSearchTemplate(null),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%s",
            AppPreferences.resolveSearchTemplate("bogus"),
        )
        assertEquals(
            "https://www.google.com/search?q=%s",
            AppPreferences.resolveSearchTemplate("https://www.google.com/search?q=%s"),
        )
    }

    @Test
    fun searchTemplate_invalidWriteRetainsPrior() {
        val prior = AppPreferences.SEARCH_DUCKDUCKGO
        assertEquals(prior, AppPreferences.nextSearchTemplate(prior, "bogus"))
        assertEquals(prior, AppPreferences.nextSearchTemplate(prior, "https://example.com/?q="))
        assertEquals(prior, AppPreferences.nextSearchTemplate(prior, null))
        assertEquals(
            "https://www.google.com/search?q=%s",
            AppPreferences.nextSearchTemplate(prior, "https://www.google.com/search?q=%s"),
        )
        assertNull(AppPreferences.nextSearchTemplate(null, "bogus"))
    }

    @Test
    fun searchUrl_encodesOnce() {
        assertEquals(
            "https://duckduckgo.com/?q=hello%20world",
            AppPreferences.resolveSearchUrl(AppPreferences.SEARCH_DUCKDUCKGO, "hello world"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=caf%C3%A9",
            AppPreferences.resolveSearchUrl(null, "café"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=100%25%20sure",
            AppPreferences.resolveSearchUrl(AppPreferences.SEARCH_DUCKDUCKGO, "100% sure"),
        )
        // Invalid template falls back to the default, never breaks navigation.
        assertEquals(
            "https://duckduckgo.com/?q=hello",
            AppPreferences.resolveSearchUrl("bogus", "hello"),
        )
    }

    @Test
    fun desktopSiteDefault_resolvesFalseWhenAbsent() {
        assertEquals(false, AppPreferences.DEFAULT_DESKTOP_SITE)
        assertEquals(false, AppPreferences.resolveDesktopSiteDefault(null))
        assertEquals(true, AppPreferences.resolveDesktopSiteDefault(true))
        assertEquals(false, AppPreferences.resolveDesktopSiteDefault(false))
    }

    @Test
    fun searxngEndpoint_validatesAndExpands() {
        assertEquals(
            "https://search.example.com/search?q=%s",
            AppPreferences.searxngTemplateFor("https://search.example.com"),
        )
        assertEquals(
            "https://search.example.com/search?q=%s",
            AppPreferences.searxngTemplateFor("https://search.example.com/"),
        )
        // An endpoint already rooted at /search must not double the path.
        assertEquals(
            "https://search.example.com/search?q=%s",
            AppPreferences.searxngTemplateFor("https://search.example.com/search"),
        )
        assertEquals(
            "https://search.example.com/search?q=%s",
            AppPreferences.searxngTemplateFor("https://search.example.com/search/"),
        )
        assertNull(AppPreferences.searxngTemplateFor("http://user:pass@example.com"))
        assertNull(AppPreferences.searxngTemplateFor("ftp://search.example.com"))
        assertNull(AppPreferences.searxngTemplateFor("https://search.example.com/?q=%s"))
        assertNull(AppPreferences.searxngTemplateFor("not a url"))
        assertNull(AppPreferences.searxngTemplateFor(null))
        assertEquals(true, AppPreferences.validateSearxngEndpoint("http://192.168.0.1:8080"))
    }
}
