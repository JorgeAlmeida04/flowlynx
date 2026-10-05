package com.flowlynx.browser.settings

import com.flowlynx.browser.storage.AppPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Spec 6.1 pure dialog-logic pins (plain JUnit, no composition): provider
 * classification, endpoint prefill, SearXNG expansion, and the pending-update
 * contract (invalid input never produces a pending value, valid input does).
 */
class SearchSettingsTest {

    @Test
    fun providerFor_classifiesPresets() {
        assertEquals(SearchProvider.DUCKDUCKGO, providerFor(AppPreferences.SEARCH_DUCKDUCKGO))
        assertEquals(SearchProvider.STARTPAGE, providerFor(AppPreferences.SEARCH_STARTPAGE))
        assertEquals(SearchProvider.GOOGLE, providerFor(AppPreferences.SEARCH_GOOGLE))
        assertEquals(SearchProvider.DUCKDUCKGO, providerFor(null))
        assertEquals(SearchProvider.DUCKDUCKGO, providerFor("bogus"))
    }

    @Test
    fun providerFor_customAndSearxng() {
        assertEquals(SearchProvider.CUSTOM, providerFor("https://example.com/?q=%s"))
        assertEquals(
            SearchProvider.SEARXNG,
            providerFor("https://search.example.com/search?q=%s"),
        )
    }

    @Test
    fun endpointHintFor_stripsSuffix() {
        assertEquals(
            "https://search.example.com",
            endpointHintFor("https://search.example.com/search?q=%s"),
        )
        assertEquals("", endpointHintFor(AppPreferences.SEARCH_DUCKDUCKGO))
        assertEquals("", endpointHintFor("https://example.com/?q=%s"))
        assertEquals("", endpointHintFor(null))
    }

    @Test
    fun searxngExpansion_neverDoublesSearchPath() {
        assertEquals(
            "https://search.example.com/search?q=%s",
            AppPreferences.searxngTemplateFor("https://search.example.com/search"),
        )
        assertEquals(
            "https://search.example.com/search?q=%s",
            AppPreferences.searxngTemplateFor("https://search.example.com/search/"),
        )
        assertEquals(
            "https://search.example.com/search?q=%s",
            AppPreferences.searxngTemplateFor("https://search.example.com"),
        )
    }

    @Test
    fun pendingSemantics_invalidNeverUpdatesValidDoes() {
        // Custom slot: invalid keystrokes yield no pending value (the dialog
        // keeps the prior pending and shows the error instead).
        assertNull(customTemplateUpdate("bogus"))
        assertNull(customTemplateUpdate("https://example.com/?q="))
        assertNull(customTemplateUpdate("https://example.com/?q=%s&token=abc"))
        assertEquals(
            "https://example.com/?q=%s",
            customTemplateUpdate("https://example.com/?q=%s"),
        )
        // SearXNG slot: same contract on the endpoint field.
        assertNull(searxngTemplateUpdate("not a url"))
        assertNull(searxngTemplateUpdate("https://user:pass@example.com"))
        assertEquals(
            "https://search.example.com/search?q=%s",
            searxngTemplateUpdate("https://search.example.com"),
        )
    }
}
