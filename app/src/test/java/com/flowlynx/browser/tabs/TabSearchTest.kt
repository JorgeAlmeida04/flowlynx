package com.flowlynx.browser.tabs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabSearchTest {
    private val workspaces = listOf(
        TabSearch.WorkspaceInput(
            id = "w1",
            name = "Work",
            isPrivate = false,
            tabs = listOf(
                TabSearch.TabInput("t1", "Design Docs", "docs.example.com"),
                TabSearch.TabInput("t2", "Inbox", "mail.example.com"),
            ),
        ),
        TabSearch.WorkspaceInput(
            id = "w2",
            name = "Research",
            isPrivate = false,
            tabs = listOf(
                TabSearch.TabInput("t3", "AI Notes", "research.example.org"),
            ),
        ),
        TabSearch.WorkspaceInput(
            id = "wp",
            name = "Private",
            isPrivate = true,
            tabs = listOf(
                TabSearch.TabInput("tp1", "Secret Journal", "secret.example.net", isPrivate = true),
            ),
        ),
    )

    private val pins = listOf(
        TabSearch.PinInput("t3", "AI Notes", "research.example.org", "w2", "Research"),
        TabSearch.PinInput("t1", "Design Docs", "docs.example.com", "w1", "Work"),
    )

    private val history = listOf(
        TabSearch.HistoryInput("t1", "docs.example.com", "docs.example.com", "https://docs.example.com/guide?secret=1#frag"),
        TabSearch.HistoryInput("t1", "docs.example.com", "docs.example.com", "https://docs.example.com/guide?another=2"),
        TabSearch.HistoryInput("t2", "mail.example.com", "mail.example.com", "https://mail.example.com/inbox"),
        TabSearch.HistoryInput("t2", "unsafe", "evil.example", "https://user:pass@evil.example/private"),
        TabSearch.HistoryInput("t2", "script", "javascript", "javascript:alert(1)"),
        TabSearch.HistoryInput("tp1", "secret.example.net", "secret.example.net", "https://secret.example.net/log", isPrivate = true),
    )

    @Test fun sanitizeQueryTrimsAndCapsLength() {
        assertEquals("", TabSearch.sanitizeQuery(null))
        assertEquals("", TabSearch.sanitizeQuery("   "))
        assertEquals("hello", TabSearch.sanitizeQuery("  hello  "))
        assertEquals(TabSearch.QUERY_MAX_LENGTH, TabSearch.sanitizeQuery("x".repeat(500)).length)
    }

    @Test fun orderIsOpenTabsThenPinsThenHistoryWithExpectedBadges() {
        val results = TabSearch.search(
            query = "",
            workspaces = workspaces,
            activeWorkspaceId = "w1",
            activeIsPrivate = false,
            secure = true,
            pins = pins,
            history = history,
        )
        assertEquals(
            listOf("t1", "t2", "t3", "t3", "t1"),
            results.map { it.id },
        )
        assertEquals(
            listOf(TabSearch.Kind.TAB, TabSearch.Kind.TAB, TabSearch.Kind.TAB, TabSearch.Kind.PIN, TabSearch.Kind.PIN),
            results.map { it.kind },
        )
        assertEquals(listOf("Work", "Work", "Research", "Pin", "Pin"), results.map { it.badge })
        // Blank query omits history entirely.
        assertTrue(results.none { it.kind == TabSearch.Kind.HISTORY })
        // Standard search never exposes private workspace tabs.
        assertTrue(results.none { it.isPrivate || it.id == "tp1" })
    }

    @Test fun typedQueryMatchesTitleDomainWorkspaceAndOwnerAndAddsHistory() {
        val byTitle = TabSearch.search("journal", workspaces, activeWorkspaceId = "wp", activeIsPrivate = true, secure = true, pins = pins, history = history)
        assertEquals(listOf("tp1"), byTitle.filter { it.kind == TabSearch.Kind.TAB && it.isPrivate }.map { it.id })
        assertEquals("Private", byTitle.first { it.id == "tp1" && it.kind == TabSearch.Kind.TAB }.badge)
        // Pins are omitted in Private Mode.
        assertTrue(byTitle.none { it.kind == TabSearch.Kind.PIN })

        val byWorkspace = TabSearch.search("research", workspaces, activeWorkspaceId = "w1", pins = pins, history = history)
        assertTrue(byWorkspace.any { it.kind == TabSearch.Kind.TAB && it.id == "t3" })
        assertTrue(byWorkspace.any { it.kind == TabSearch.Kind.PIN && it.id == "t3" })

        val byOwner = TabSearch.search("Work", workspaces, activeWorkspaceId = "w1", pins = pins)
        assertTrue(byOwner.any { it.kind == TabSearch.Kind.PIN && it.ownerName == "Work" })

        val byDomain = TabSearch.search("MAIL.EXAMPLE", workspaces, activeWorkspaceId = "w1", pins = pins, history = history)
        assertTrue(byDomain.any { it.kind == TabSearch.Kind.TAB && it.id == "t2" })
        assertTrue(byDomain.any { it.kind == TabSearch.Kind.HISTORY && it.domain == "mail.example.com" })
    }

    @Test fun historyRevalidatesDedupesCapsAtEightAndNeverExposesRawQuery() {
        val many = (0 until 12).map { i ->
            TabSearch.HistoryInput("t1", "site$i", "site$i.example.com", "https://site$i.example.com/page$i?token=secret#$i")
        }
        val historyInputs = listOf(
            TabSearch.HistoryInput("t1", "docs", "docs.example.com", "https://docs.example.com/guide?secret=1#frag"),
            TabSearch.HistoryInput("t1", "docs", "docs.example.com", "https://docs.example.com/guide?other=2"),
            TabSearch.HistoryInput("t1", "bad", "evil.example", "https://user:pass@evil.example/private"),
            TabSearch.HistoryInput("t1", "bad", "ftp.example", "ftp://evil.example/file"),
        ) + many
        val results = TabSearch.search(
            query = "site",
            workspaces = workspaces,
            activeWorkspaceId = "w1",
            pins = emptyList(),
            history = historyInputs,
        )
        val historyResults = results.filter { it.kind == TabSearch.Kind.HISTORY }
        assertEquals(TabSearch.HISTORY_MAX, historyResults.size)
        assertEquals(historyResults.map { it.safeUrl }.distinct().size, historyResults.size)
        assertTrue(historyResults.all { it.badge == "History" })
        assertTrue(historyResults.none { it.safeUrl?.contains("token") == true || it.safeUrl?.contains("secret") == true || it.safeUrl?.contains("#") == true })

        val docs = TabSearch.search(
            query = "docs",
            workspaces = workspaces,
            activeWorkspaceId = "w1",
            history = historyInputs,
        ).filter { it.kind == TabSearch.Kind.HISTORY }
        assertEquals(1, docs.size)
        assertEquals("https://docs.example.com/guide", docs.single().safeUrl)

        val unsafe = TabSearch.search(
            query = "evil",
            workspaces = workspaces,
            activeWorkspaceId = "w1",
            history = historyInputs,
        )
        assertTrue(unsafe.none { it.kind == TabSearch.Kind.HISTORY })
    }

    @Test fun privateIsolationGatesPrivateEntriesOnSecureAndHidesPins() {
        val standard = TabSearch.search(
            query = "secret",
            workspaces = workspaces,
            activeWorkspaceId = "w1",
            activeIsPrivate = false,
            secure = true,
            pins = pins,
            history = history,
        )
        assertTrue(standard.none { it.isPrivate || it.id == "tp1" })

        val privateSecure = TabSearch.search(
            query = "secret",
            workspaces = workspaces,
            activeWorkspaceId = "wp",
            activeIsPrivate = true,
            secure = true,
            pins = pins,
            history = history,
        )
        assertTrue(privateSecure.any { it.kind == TabSearch.Kind.TAB && it.id == "tp1" && it.badge == "Private" })
        assertTrue(privateSecure.any { it.kind == TabSearch.Kind.HISTORY && it.safeUrl == "https://secret.example.net/log" })
        assertTrue(privateSecure.none { it.kind == TabSearch.Kind.PIN })

        val privateInsecure = TabSearch.search(
            query = "secret",
            workspaces = workspaces,
            activeWorkspaceId = "wp",
            activeIsPrivate = true,
            secure = false,
            pins = pins,
            history = history,
        )
        assertTrue(privateInsecure.isEmpty())
    }

    @Test fun blankAndNoMatchStatesAndLocalFilterPinsHelper() {
        val empty = TabSearch.search(
            query = "nothing-matches",
            workspaces = workspaces,
            activeWorkspaceId = "w1",
            pins = pins,
            history = history,
        )
        assertTrue(empty.isEmpty())
        assertEquals("No matching tabs, pins, or history", TabSearch.NO_MATCH_MESSAGE)
        assertEquals(TabSearch.NO_MATCH_MESSAGE, TabSearch.resultMessage(empty, "nothing-matches"))
        assertEquals(TabSearch.BLANK_QUERY_MESSAGE, TabSearch.resultMessage(empty, ""))
        assertEquals(TabSearch.BLANK_QUERY_MESSAGE, TabSearch.resultMessage(empty, "   "))
        assertNull(TabSearch.resultMessage(results = listOf(
            TabSearch.Result(TabSearch.Kind.TAB, "t", title = "T", domain = "d", badge = "Work"),
        ), query = ""))

        assertNull(TabSearch.localFilterEmptyMessage("", 0, 0))
        assertEquals("No matching tabs", TabSearch.localFilterEmptyMessage("zzz", 0, 0))
        assertNull("pin-only local match must not show false empty tabs message",
            TabSearch.localFilterEmptyMessage("pin", 0, 1))
        assertNull(TabSearch.localFilterEmptyMessage("tabs", 2, 0))
        assertFalse(TabSearch.matches("x", "alpha", "beta"))
        assertTrue(TabSearch.matches("", "alpha"))
    }

    @Test fun privateSearchOnlyUsesActivePrivateWorkspaceAndBadgeWordsDoNotMatch() {
        val vaultWorkspaces = listOf(
            TabSearch.WorkspaceInput(
                id = "w1", name = "Work", isPrivate = false,
                tabs = listOf(TabSearch.TabInput("t1", "Design Docs", "docs.example.com")),
            ),
            TabSearch.WorkspaceInput(
                id = "wp1", name = "Vault One", isPrivate = true,
                tabs = listOf(TabSearch.TabInput("tp1", "Secret One", "one.example.net", isPrivate = true)),
            ),
            TabSearch.WorkspaceInput(
                id = "wp2", name = "Vault Two", isPrivate = true,
                tabs = listOf(TabSearch.TabInput("tp2", "Secret Two", "two.example.net", isPrivate = true)),
            ),
        )
        val nullActive = TabSearch.search(
            query = "Secret One",
            workspaces = vaultWorkspaces,
            activeWorkspaceId = null,
            activeIsPrivate = true,
            secure = true,
            history = listOf(
                TabSearch.HistoryInput("tp1", "one.example.net", "one.example.net", "https://one.example.net/a", isPrivate = true),
            ),
        )
        assertTrue("null active workspace must expose no private candidates", nullActive.none { it.isPrivate })
        val activeOne = TabSearch.search(
            query = "Secret",
            workspaces = vaultWorkspaces,
            activeWorkspaceId = "wp1",
            activeIsPrivate = true,
            secure = true,
        )
        assertEquals(listOf("tp1"), activeOne.filter { it.kind == TabSearch.Kind.TAB }.map { it.id })
        assertTrue(activeOne.none { it.id == "tp2" })

        // Badge words are labels only, never match fields.
        for (word in listOf("Pin", "History", "Private")) {
            val result = TabSearch.search(
                query = word,
                workspaces = vaultWorkspaces,
                activeWorkspaceId = "wp1",
                activeIsPrivate = true,
                secure = true,
                pins = listOf(
                    TabSearch.PinInput("t1", "Design Docs", "docs.example.com", "w1", "Work"),
                ),
                history = listOf(
                    TabSearch.HistoryInput("t1", "docs.example.com", "docs.example.com", "https://docs.example.com/a"),
                ),
            )
            assertTrue("badge word '$word' must not match unrelated entries", result.isEmpty())
        }
    }

    @Test fun privateHistoryHasPrivateAwareBadgeLabelAndDescription() {
        val privateResults = TabSearch.search(
            query = "secret.example.net",
            workspaces = workspaces,
            activeWorkspaceId = "wp",
            activeIsPrivate = true,
            secure = true,
            history = history,
        )
        val privateHistory = privateResults.single { it.kind == TabSearch.Kind.HISTORY && it.isPrivate }
        assertEquals(TabSearch.BADGE_PRIVATE_HISTORY, privateHistory.badge)
        assertEquals("Private History", TabSearch.labelFor(privateHistory))
        assertTrue(TabSearch.descriptionFor(privateHistory).contains("private history", ignoreCase = true))

        val standardResults = TabSearch.search(
            query = "docs.example.com",
            workspaces = workspaces,
            activeWorkspaceId = "w1",
            history = history,
        )
        val standardHistory = standardResults.first { it.kind == TabSearch.Kind.HISTORY }
        assertEquals(TabSearch.BADGE_HISTORY, standardHistory.badge)
        assertEquals(TabSearch.BADGE_HISTORY, TabSearch.labelFor(standardHistory))
        assertTrue(TabSearch.descriptionFor(standardHistory).startsWith("Open history item"))
    }
}
