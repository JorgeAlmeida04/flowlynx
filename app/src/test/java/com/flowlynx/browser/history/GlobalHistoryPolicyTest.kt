package com.flowlynx.browser.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class GlobalHistoryPolicyTest {

    @Test
    fun prepareVisit_stripsQueryAndFragmentAndRejectsCredentialsAndInternalSchemes() {
        val visit = GlobalHistoryPolicy.prepareVisit(
            rawUrl = "https://Example.COM/articles/android?token=secret&utm=1#section-2",
            rawTitle = "Android Article\n\tGuide",
            isPrivateWorkspace = false,
            isPrivateTab = false,
            workspaceId = "ws-1",
            nowEpochMs = 1_700_000_000_000L,
        )
        assertNotNull(visit)
        assertEquals("https://example.com/articles/android", visit!!.sanitizedUrl)
        assertEquals("example.com", visit.host)
        assertEquals("Android Article Guide", visit.title)
        assertEquals("ws-1", visit.workspaceId)

        // Credentials/userinfo strictly rejected.
        assertNull(
            GlobalHistoryPolicy.prepareVisit(
                rawUrl = "https://user:pass@example.com/account",
                rawTitle = "Account",
                isPrivateWorkspace = false,
                isPrivateTab = false,
                workspaceId = "ws-1",
                nowEpochMs = 1_700_000_000_000L,
            ),
        )

        // Non-http(s) schemes strictly rejected.
        for (blocked in listOf(
            "about:blank",
            "blob:https://example.com/123",
            "data:text/html,<h1>Hi</h1>",
            "javascript:alert(1)",
            "file:///sdcard/secret.txt",
            "moz-extension://uuid/popup.html",
        )) {
            assertNull(
                "Expected $blocked to be rejected",
                GlobalHistoryPolicy.prepareVisit(
                    rawUrl = blocked,
                    rawTitle = "Blocked",
                    isPrivateWorkspace = false,
                    isPrivateTab = false,
                    workspaceId = "ws-1",
                    nowEpochMs = 1_700_000_000_000L,
                ),
            )
        }
    }

    @Test
    fun prepareVisit_excludesPrivateWorkspacesAndPrivateTabs() {
        assertNull(
            GlobalHistoryPolicy.prepareVisit(
                rawUrl = "https://example.com/private",
                rawTitle = "Private",
                isPrivateWorkspace = true,
                isPrivateTab = false,
                workspaceId = "ws-priv",
                nowEpochMs = 1_700_000_000_000L,
            ),
        )
        assertNull(
            GlobalHistoryPolicy.prepareVisit(
                rawUrl = "https://example.com/private",
                rawTitle = "Private",
                isPrivateWorkspace = false,
                isPrivateTab = true,
                workspaceId = "ws-std",
                nowEpochMs = 1_700_000_000_000L,
            ),
        )
    }

    @Test
    fun sanitizeTitle_stripsRawQueryBearingUrlEchoedAsTitle() {
        assertEquals(
            "example.com",
            GlobalHistoryPolicy.sanitizeTitle(
                rawTitle = "https://example.com/search?q=top+secret#frag",
                fallbackHost = "example.com",
            ),
        )
        assertEquals(
            "example.com",
            GlobalHistoryPolicy.sanitizeTitle(rawTitle = "   ", fallbackHost = "example.com"),
        )
        assertEquals(
            "duckduckgo.com",
            GlobalHistoryPolicy.sanitizeTitle(
                rawTitle = "javascript:alert(1) at DuckDuckGo",
                fallbackHost = "duckduckgo.com",
            ),
        )
        assertEquals(
            "google.com",
            GlobalHistoryPolicy.sanitizeTitle(
                rawTitle = "my secret query - Google Search",
                fallbackHost = "google.com",
            ),
        )
    }

    @Test
    fun prepareVisit_skipsSearchEngineResultsPagesCompletely() {
        val serpUrls = listOf(
            "https://duckduckgo.com/?q=javascript%3Aalert(1)&ia=web",
            "https://www.google.com/search?q=sensitive+medical+term",
            "https://www.bing.com/search?q=private+query",
            "https://search.brave.com/search?q=flowlynx",
            "https://www.startpage.com/sp/search?query=secret",
            "https://www.ecosia.org/search?q=trees",
            "https://kagi.com/search?q=kotlin",
            "https://www.qwant.com/?q=privacy",
            "https://search.yahoo.com/search?p=news",
            "https://yandex.com/search/?text=query",
        )
        for (url in serpUrls) {
            assertTrue("Expected SERP URL to be detected: $url", GlobalHistoryPolicy.isSearchEngineResultsUrl(url))
            assertNull(
                "Expected SERP visit to be skipped: $url",
                GlobalHistoryPolicy.prepareVisit(
                    rawUrl = url,
                    rawTitle = "secret at DuckDuckGo",
                    isPrivateWorkspace = false,
                    isPrivateTab = false,
                    workspaceId = "ws-1",
                    nowEpochMs = 1_700_000_000_000L,
                ),
            )
        }
        // Regular destination pages (and search engine homepages without query) remain recordable.
        assertFalse(GlobalHistoryPolicy.isSearchEngineResultsUrl("https://en.wikipedia.org/wiki/DuckDuckGo"))
        assertFalse(GlobalHistoryPolicy.isSearchEngineResultsUrl("https://duckduckgo.com/"))
        assertNotNull(
            GlobalHistoryPolicy.prepareVisit(
                rawUrl = "https://en.wikipedia.org/wiki/DuckDuckGo",
                rawTitle = "DuckDuckGo - Wikipedia",
                isPrivateWorkspace = false,
                isPrivateTab = false,
                workspaceId = "ws-1",
                nowEpochMs = 1_700_000_000_000L,
            ),
        )
    }

    @Test
    fun deduplicationAndRetentionCapWorkPredictably() {
        val latest = GlobalHistoryPolicy.GlobalHistoryItem(
            id = "1",
            sanitizedUrl = "https://news.ycombinator.com/news",
            host = "news.ycombinator.com",
            title = "Hacker News",
            visitedAtEpochMs = 1_000_000L,
            workspaceId = "ws-1",
        )
        assertTrue(
            GlobalHistoryPolicy.shouldDeduplicate(
                latestExisting = latest,
                incomingSanitizedUrl = "https://news.ycombinator.com/news",
                incomingEpochMs = 1_000_000L + 60_000L,
            ),
        )
        assertFalse(
            GlobalHistoryPolicy.shouldDeduplicate(
                latestExisting = latest,
                incomingSanitizedUrl = "https://news.ycombinator.com/news",
                incomingEpochMs = 1_000_000L + GlobalHistoryPolicy.DEDUPE_WINDOW_MS + 1L,
            ),
        )
        assertFalse(
            GlobalHistoryPolicy.shouldDeduplicate(
                latestExisting = latest,
                incomingSanitizedUrl = "https://example.com",
                incomingEpochMs = 1_000_000L + 1_000L,
            ),
        )
        assertEquals(0, GlobalHistoryPolicy.overflowCount(2_000))
        assertEquals(15, GlobalHistoryPolicy.overflowCount(2_015))
    }

    @Test
    fun groupByDateAndFilterPartitionTodayYesterdayEarlier() {
        val tz = TimeZone.getTimeZone("UTC")
        // 2026-12-30 12:00:00 UTC
        val now = 1798632000_000L
        val todayItem = GlobalHistoryPolicy.GlobalHistoryItem(
            id = "t1",
            sanitizedUrl = "https://kotlinlang.org/docs",
            host = "kotlinlang.org",
            title = "Kotlin Docs",
            visitedAtEpochMs = now - 30 * 60_000L,
            workspaceId = "ws-1",
        )
        val yesterdayItem = GlobalHistoryPolicy.GlobalHistoryItem(
            id = "y1",
            sanitizedUrl = "https://developer.android.com",
            host = "developer.android.com",
            title = "Android Developers",
            visitedAtEpochMs = now - 26 * 3_600_000L,
            workspaceId = "ws-1",
        )
        val earlierItem = GlobalHistoryPolicy.GlobalHistoryItem(
            id = "e1",
            sanitizedUrl = "https://mozilla.org",
            host = "mozilla.org",
            title = "Mozilla",
            visitedAtEpochMs = now - 5 * 86_400_000L,
            workspaceId = "ws-1",
        )

        val sections = GlobalHistoryPolicy.groupByDate(
            listOf(todayItem, yesterdayItem, earlierItem),
            nowEpochMs = now,
            timeZone = tz,
        )
        assertEquals(
            listOf(
                GlobalHistoryPolicy.DateBucket.TODAY,
                GlobalHistoryPolicy.DateBucket.YESTERDAY,
                GlobalHistoryPolicy.DateBucket.EARLIER,
            ),
            sections.map { it.bucket },
        )

        val filtered = GlobalHistoryPolicy.filter(listOf(todayItem, yesterdayItem, earlierItem), "kotlin")
        assertEquals(listOf("t1"), filtered.map { it.id })
    }

    @Test
    fun avatarLetterForHost_prefersRegistrableBrandOverSubdomains() {
        assertEquals("W", GlobalHistoryPolicy.avatarLetterForHost("en.wikipedia.org"))
        assertEquals("Y", GlobalHistoryPolicy.avatarLetterForHost("news.ycombinator.com"))
        assertEquals("I", GlobalHistoryPolicy.avatarLetterForHost("www.iana.org"))
        assertEquals("B", GlobalHistoryPolicy.avatarLetterForHost("news.bbc.co.uk"))
        assertEquals("E", GlobalHistoryPolicy.avatarLetterForHost("example.com"))
        assertEquals("É", GlobalHistoryPolicy.avatarLetterForHost("école.fr"))
        assertNull(GlobalHistoryPolicy.avatarLetterForHost(".."))
        assertNull(GlobalHistoryPolicy.avatarLetterForHost("-example"))
    }
}
