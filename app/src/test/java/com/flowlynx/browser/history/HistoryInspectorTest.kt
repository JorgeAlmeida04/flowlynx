package com.flowlynx.browser.history

import com.flowlynx.browser.recovery.RecoveryJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Spec 3.4 I/O matrix: sanitized in-memory history parsing (allowlist,
 * unsafe-entry omission, index coercion), delta-stepped routing, and the
 * ordered Back resolution (editor -> sheet -> page -> system).
 */
class HistoryInspectorTest {

    private fun state(
        history: List<Any?>,
        index: Any? = null,
    ): String {
        val rawIndex = if (index is Number) index.toInt() + 1 else index ?: history.size
        val root = linkedMapOf<String, Any?>("history" to linkedMapOf("entries" to history, "index" to rawIndex))
        return RecoveryJson.stringify(root)
    }

    private fun entry(url: String): Map<String, Any?> =
        linkedMapOf("url" to url, "title" to "Must Never Surface")

    @Test
    fun parseSnapshot_safeUrlsWithDomainLabels_queryStripped() {
        val raw = state(
            listOf(
                entry("https://example.com/a?x=1#frag"),
                entry("http://other.example/b/c?tok=sekret"),
            ),
            index = 0,
        )
        val snapshot = HistoryInspector.parseSnapshot(raw)!!
        assertEquals(2, snapshot.entries.size)
        assertEquals("https://example.com/a", snapshot.entries[0].url)
        assertEquals("example.com", snapshot.entries[0].domain)
        assertEquals(0, snapshot.entries[0].engineIndex)
        assertEquals("http://other.example/b/c", snapshot.entries[1].url)
        assertEquals(1, snapshot.entries[1].engineIndex)
        assertEquals(0, snapshot.currentIndex)
        assertEquals(0, snapshot.currentEngineOffset)
    }

    @Test
    fun parseSnapshot_unsafeEntriesOmitted_offsetsStillCount() {
        val raw = state(
            listOf(
                entry("https://example.com/ok"),
                entry("https://user:pass@example.com/private"),
                entry("ftp://example.com/f"),
                entry("javascript:alert(1)"),
                entry("about:config"),
                entry("https://second.example/x"),
                linkedMapOf("title" to "no url at all"),
                "not-a-map",
            ),
            index = 5,
        )
        val snapshot = HistoryInspector.parseSnapshot(raw)!!
        assertEquals(2, snapshot.entries.size)
        assertEquals("https://example.com/ok", snapshot.entries[0].url)
        assertEquals(0, snapshot.entries[0].engineIndex)
        assertEquals("https://second.example/x", snapshot.entries[1].url)
        assertEquals(5, snapshot.entries[1].engineIndex)
        assertEquals(1, snapshot.currentIndex)
        assertEquals(5, snapshot.currentEngineOffset)
    }

    @Test
    fun parseSnapshot_allUnsafe_yieldsEmptySnapshot() {
        val raw = state(listOf(entry("ftp://example.com/f")), index = 0)
        val snapshot = HistoryInspector.parseSnapshot(raw)!!
        assertTrue(snapshot.isEmpty)
    }

    @Test
    fun parseSnapshot_parseFailure_yieldsNull() {
        assertNull(HistoryInspector.parseSnapshot(null))
        assertNull(HistoryInspector.parseSnapshot(""))
        assertNull(HistoryInspector.parseSnapshot("not json{{"))
        assertNull(HistoryInspector.parseSnapshot(RecoveryJson.stringify(listOf(1, 2))))
        assertNull(
            HistoryInspector.parseSnapshot(
                RecoveryJson.stringify(linkedMapOf("nada" to 1)),
            ),
        )
    }

    @Test
    fun parseSnapshot_missingIndex_defaultsToLast() {
        val raw = state(
            listOf(entry("https://a.example/"), entry("https://b.example/")),
        )
        val snapshot = HistoryInspector.parseSnapshot(raw)!!
        assertEquals(1, snapshot.currentIndex)
        assertEquals(1, snapshot.currentEngineOffset)
    }

    @Test
    fun parseSnapshot_indexOnOmittedEntry_resolvesToPriorSafeEntry() {
        val raw = state(
            listOf(
                entry("https://a.example/"),
                entry("ftp://unsafe.example/f"),
                entry("https://b.example/"),
            ),
            index = 1,
        )
        val snapshot = HistoryInspector.parseSnapshot(raw)!!
        assertEquals(0, snapshot.currentIndex)
        assertEquals(1, snapshot.currentEngineOffset)
        assertEquals(0, snapshot.entries[0].engineIndex)
        assertEquals(2, snapshot.entries[1].engineIndex)
    }

    @Test
    fun parseSnapshot_invalidIndexRejectsSchema() {
        val history = listOf(entry("https://a.example/"), entry("https://b.example/"))
        assertNull(HistoryInspector.parseSnapshot(state(history, 99)))
        assertNull(HistoryInspector.parseSnapshot(state(history, -5)))
        assertNull(HistoryInspector.parseSnapshot(state(history, "1")))
        assertNull(HistoryInspector.parseSnapshot(state(history, "bogus")))
    }

    @Test
    fun currentUrlSnapshot_safeUrl_onlyEntryMarkedCurrent() {
        val snapshot = HistoryInspector.currentUrlSnapshot("https://example.com/p?q=1#f")
        assertEquals(1, snapshot.entries.size)
        assertEquals("https://example.com/p", snapshot.entries[0].url)
        assertEquals("example.com", snapshot.entries[0].domain)
        assertEquals(0, snapshot.currentIndex)
    }

    @Test
    fun currentUrlSnapshot_unsafeUrl_empty() {
        assertTrue(HistoryInspector.currentUrlSnapshot("ftp://example.com/f").isEmpty)
        assertTrue(HistoryInspector.currentUrlSnapshot(null).isEmpty)
        assertTrue(HistoryInspector.currentUrlSnapshot("").isEmpty)
    }

    @Test
    fun stepsDelta_usesEngineOffsets() {
        // Back across an omitted entry still steps the full engine distance.
        assertEquals(-4, HistoryInspector.stepsDelta(4, 0))
        assertEquals(3, HistoryInspector.stepsDelta(0, 3))
        assertEquals(0, HistoryInspector.stepsDelta(2, 2))
    }

    @Test
    fun resolveSnapshot_nullParsed_fallsBackToCurrentUrl() {
        val snapshot = HistoryInspector.resolveSnapshot(null, "https://example.com/p?q=1#f")
        assertEquals(1, snapshot.entries.size)
        assertEquals("https://example.com/p", snapshot.entries[0].url)
        assertEquals(0, snapshot.currentIndex)
    }

    @Test
    fun resolveSnapshot_nullParsed_unsafeCurrentUrl_yieldsEmpty() {
        assertTrue(HistoryInspector.resolveSnapshot(null, null).isEmpty)
        assertTrue(HistoryInspector.resolveSnapshot(null, "").isEmpty)
        assertTrue(
            HistoryInspector.resolveSnapshot(null, "ftp://example.com/f").isEmpty,
        )
    }

    @Test
    fun resolveSnapshot_allUnsafeParsed_fallsBackToSafeCurrent() {
        val parsed = HistoryInspector.parseSnapshot(
            state(listOf(entry("ftp://example.com/f")), index = 0),
        )!!
        assertTrue(parsed.isEmpty)
        val snapshot = HistoryInspector.resolveSnapshot(parsed, "https://example.com/now")
        assertEquals(1, snapshot.entries.size)
        assertEquals("https://example.com/now", snapshot.entries[0].url)
    }

    @Test
    fun resolveSnapshot_allUnsafeParsed_unsafeCurrent_yieldsEmpty() {
        val parsed = HistoryInspector.parseSnapshot(
            state(listOf(entry("ftp://example.com/f")), index = 0),
        )!!
        assertTrue(
            HistoryInspector.resolveSnapshot(parsed, "javascript:alert(1)").isEmpty,
        )
    }

    @Test
    fun resolveSnapshot_nonEmptyParsed_winsOverCurrentUrl() {
        val parsed = HistoryInspector.parseSnapshot(
            state(listOf(entry("https://a.example/")), index = 0),
        )!!
        val snapshot = HistoryInspector.resolveSnapshot(parsed, "https://other.example/")
        assertEquals(parsed, snapshot)
        assertEquals("https://a.example", snapshot.entries[0].url)
    }

    @Test
    fun fromLiveHistory_omitsUnsafeEntriesAndTracksCurrentIndexAccurately() {
        val live = HistoryInspector.fromLiveHistory(
            rawUrls = listOf(
                "https://example.com/",
                "about:blank",
                "https://duckduckgo.com/?q=test",
                "https://en.wikipedia.org/wiki/Main_Page",
            ),
            rawCurrentIndex = 3,
        )
        assertEquals(3, live.entries.size)
        assertEquals("https://example.com", live.entries[0].url)
        assertEquals(0, live.entries[0].engineIndex)
        assertEquals("https://duckduckgo.com", live.entries[1].url)
        assertEquals(2, live.entries[1].engineIndex)
        assertEquals("https://en.wikipedia.org/wiki/Main_Page", live.entries[2].url)
        assertEquals(3, live.entries[2].engineIndex)
        assertEquals(2, live.currentIndex)
        assertEquals(3, live.currentEngineOffset)
    }

    @Test
    fun preferLiveSnapshot_appendsCurrentPageWhenLaggingCheckpointMissesLatestNavigation() {
        val laggingParsed = HistoryInspector.parseSnapshot(
            state(
                listOf(
                    entry("https://example.com/"),
                    entry("https://duckduckgo.com/"),
                ),
                index = 1,
            ),
        )!!
        val resolved = HistoryInspector.preferLiveSnapshot(
            live = null,
            parsed = laggingParsed,
            currentUrl = "https://en.wikipedia.org/wiki/Android",
        )
        assertEquals(3, resolved.entries.size)
        assertEquals("https://en.wikipedia.org/wiki/Android", resolved.entries[2].url)
        assertEquals("en.wikipedia.org", resolved.entries[2].domain)
        assertEquals(2, resolved.currentIndex)
        assertEquals(2, resolved.currentEngineOffset)
    }

    @Test
    fun preferLiveSnapshot_movesPointerOnBackWithoutDuplicatingEntries() {
        val live = HistoryInspector.fromLiveHistory(
            rawUrls = listOf("https://example.com/", "https://en.wikipedia.org/"),
            rawCurrentIndex = 1,
        )
        val resolved = HistoryInspector.preferLiveSnapshot(
            live = live,
            parsed = null,
            currentUrl = "https://example.com/",
        )
        assertEquals(2, resolved.entries.size)
        assertEquals(0, resolved.currentIndex)
        assertEquals(0, resolved.currentEngineOffset)
    }

    @Test
    fun resolveBack_editorFirst_thenSheet_thenPage_thenSystem() {
        assertEquals(
            HistoryInspector.BackResolution.CANCEL_EDITOR,
            HistoryInspector.resolveBack(
                editorExpanded = true, sheetVisible = true, canGoBack = true,
            ),
        )
        assertEquals(
            HistoryInspector.BackResolution.DISMISS_SHEET,
            HistoryInspector.resolveBack(
                editorExpanded = false, sheetVisible = true, canGoBack = true,
            ),
        )
        assertEquals(
            HistoryInspector.BackResolution.GO_BACK,
            HistoryInspector.resolveBack(
                editorExpanded = false, sheetVisible = false, canGoBack = true,
            ),
        )
        assertEquals(
            HistoryInspector.BackResolution.SYSTEM,
            HistoryInspector.resolveBack(
                editorExpanded = false, sheetVisible = false, canGoBack = false,
            ),
        )
    }

    @Test
    fun resolveBack_fullscreenExitsBeforePageNavigation_butAfterEditorAndSheet() {
        assertEquals(
            HistoryInspector.BackResolution.EXIT_FULLSCREEN,
            HistoryInspector.resolveBack(
                editorExpanded = false,
                sheetVisible = false,
                canGoBack = true,
                isFullscreen = true,
            ),
        )
        assertEquals(
            HistoryInspector.BackResolution.EXIT_FULLSCREEN,
            HistoryInspector.resolveBack(
                editorExpanded = false,
                sheetVisible = false,
                canGoBack = false,
                isFullscreen = true,
            ),
        )
        assertEquals(
            HistoryInspector.BackResolution.CANCEL_EDITOR,
            HistoryInspector.resolveBack(
                editorExpanded = true,
                sheetVisible = false,
                canGoBack = true,
                isFullscreen = true,
            ),
        )
        assertEquals(
            HistoryInspector.BackResolution.DISMISS_SHEET,
            HistoryInspector.resolveBack(
                editorExpanded = false,
                sheetVisible = true,
                canGoBack = true,
                isFullscreen = true,
            ),
        )
    }
}
