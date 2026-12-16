package com.flowlynx.browser.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryFilterTest {

    private val sampleSnapshot = HistoryInspector.HistorySnapshot(
        entries = listOf(
            HistoryInspector.HistoryEntry("https://alpha.example/path?secret=token1", "alpha.example", 0),
            HistoryInspector.HistoryEntry("https://docs.mozilla.org/guide?q=gecko", "docs.mozilla.org", 2),
            HistoryInspector.HistoryEntry("https://news.example/top", "news.example", 3),
            HistoryInspector.HistoryEntry("about:blank", "", 4),
        ),
        currentIndex = 1,
        currentEngineOffset = 2,
    )

    @Test
    fun blankQuery_returnsAllEntriesWithOriginalIndicesAndCurrentFlag() {
        val all = HistoryFilter.filter(sampleSnapshot, "   ")
        assertEquals(4, all.size)
        assertEquals(listOf(0, 1, 2, 3), all.map { it.originalIndex })
        assertFalse(all[0].isCurrent)
        assertTrue(all[1].isCurrent)
        assertEquals("New Tab", all[3].displayDomain)
    }

    @Test
    fun domainFilter_matchesCaseInsensitiveAndPreservesOriginalIndex() {
        val filtered = HistoryFilter.filter(sampleSnapshot, "EXAMPLE")
        assertEquals(2, filtered.size)
        assertEquals(0, filtered[0].originalIndex)
        assertEquals("alpha.example", filtered[0].displayDomain)
        assertEquals(2, filtered[1].originalIndex)
        assertEquals("news.example", filtered[1].displayDomain)
    }

    @Test
    fun domainFilter_neverMatchesUrlPathOrQueryParams() {
        assertTrue(HistoryFilter.filter(sampleSnapshot, "token1").isEmpty())
        assertTrue(HistoryFilter.filter(sampleSnapshot, "gecko").isEmpty())
        assertTrue(HistoryFilter.filter(sampleSnapshot, "guide").isEmpty())
    }

    @Test
    fun domainFilter_emptyMatchReturnsEmptyList() {
        assertTrue(HistoryFilter.filter(sampleSnapshot, "nonexistent.invalid").isEmpty())
    }

    @Test
    fun sanitizeQuery_trimsAndCapsLength() {
        assertEquals("", HistoryFilter.sanitizeQuery(null))
        assertEquals("mozilla", HistoryFilter.sanitizeQuery("  mozilla  "))
        val longQuery = "a".repeat(250)
        assertEquals(HistoryFilter.MAX_QUERY_LENGTH, HistoryFilter.sanitizeQuery(longQuery).length)
    }
}
