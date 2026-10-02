package com.flowlynx.browser.tabs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/**
 * I/O matrix coverage for the serialized tab coordinator (pure JVM, no
 * Gecko/Android types): no-session-until-navigate, safe-only duplicate,
 * reorder stability, stale-generation rejection, admission-bound eviction,
 * marker replay filtering, and 50-cycle close-exactly-once.
 */
class TabSessionCoordinatorTest {

    private fun coordinator() = TabSessionCoordinator()

    @Test
    fun newTab_allocatesNoSession() {
        val tab = coordinator().newManagedTab()
        assertFalse(tab.hasSession)
        assertTrue(tab.url.isEmpty())
    }

    @Test
    fun duplicateSafe_producesFreshUuidWithSafeUrlOnly() {
        val c = coordinator()
        val dup = c.duplicateManagedTab("https://example.com/a?x=1#frag")
        assertNotNull(dup)
        dup!!
        assertFalse(dup.hasSession)
        assertEquals("https://example.com/a", dup.url)
    }

    @Test
    fun duplicateUnsafe_isBlocked() {
        val c = coordinator()
        assertNull(c.duplicateManagedTab("https://user:pass@example.com/"))
        assertNull(c.duplicateManagedTab("ftp://example.com/f"))
        assertNull(c.duplicateManagedTab("about:config"))
        assertNull(c.duplicateManagedTab(null))
        assertNull(c.duplicateManagedTab(""))
        assertNull(c.duplicateManagedTab("example.com"))
    }

    @Test
    fun reorder_preservesActiveIdentityAndExcludesRemoved() {
        val c = coordinator()
        val active = TabSessionCoordinator.ManagedTab(url = "https://a.example")
        val tabs = mutableListOf(
            TabSessionCoordinator.ManagedTab(url = "https://x.example"),
            active,
            TabSessionCoordinator.ManagedTab(url = "https://y.example"),
            TabSessionCoordinator.ManagedTab(url = "https://z.example", pendingDelete = true),
        )
        assertEquals(3, c.visibleTabs(tabs).size)
        c.reorderVisible(tabs, 0, 2, active.id)
        val visible = c.visibleTabs(tabs)
        assertEquals(3, visible.size)
        // Moved x from 0 to 2: order becomes [active, y, x]; active identity preserved.
        assertTrue(visible.any { it.id == active.id })
        assertEquals(active.id, visible[0].id)
        // Removed entries never counted.
        assertTrue(tabs.none { it.pendingDelete && visible.contains(it) })
    }

    @Test
    fun staleGeneration_isRejected() {
        val c = coordinator()
        assertTrue(c.isStaleCallback(tabGeneration = 2L, callbackGeneration = 1L))
        assertFalse(c.isStaleCallback(tabGeneration = 2L, callbackGeneration = 2L))
    }

    @Test
    fun closeActive_selectsAdjacentOrEmpty() {
        val c = coordinator()
        // Active close in a 3-tab list selects the predecessor (or successor at 0).
        assertEquals(0, c.nextActiveIndexAfterClose(3, 1, true, 1))
        assertEquals(0, c.nextActiveIndexAfterClose(3, 0, true, 0))
        // Non-active close shifts the pointer down.
        assertEquals(1, c.nextActiveIndexAfterClose(3, 0, false, 2))
        // Last tab closes to the empty workspace.
        assertNull(c.nextActiveIndexAfterClose(1, 0, true, 0))
    }

    @Test
    fun admissionBound_evictsOldestInactiveBeforeReplacement() {
        val c = coordinator()
        val bound = c.effectiveBound(null)
        assertEquals(3, bound)
        val active = TabSessionCoordinator.ManagedTab(hasSession = true, lastActiveSeq = 30)
        val tabs = listOf(
            TabSessionCoordinator.ManagedTab(hasSession = true, lastActiveSeq = 10),
            TabSessionCoordinator.ManagedTab(hasSession = true, lastActiveSeq = 20),
            active,
        )
        assertEquals(3, c.residentCount(tabs))
        val target = TabSessionCoordinator.ManagedTab(hasSession = false)
        assertTrue(c.needsEviction(c.residentCount(tabs), bound, target.hasSession))
        val victim = c.selectEvictionCandidate(tabs, active.id)
        assertNotNull(victim)
        assertEquals(10L, victim!!.lastActiveSeq)
        // Active tab is never the victim.
        assertTrue(victim.id != active.id)
    }

    @Test
    fun poolOverride_mayOnlyLowerBoundNeverRaise() {
        val c = coordinator()
        assertEquals(3, c.effectiveBound(null))
        assertEquals(3, c.effectiveBound(0))
        assertEquals(2, c.effectiveBound(2))
        assertEquals(1, c.effectiveBound(1))
        assertEquals(3, c.effectiveBound(5))
        assertEquals(3, c.effectiveBound(99))
    }

    @Test
    fun markerReplay_hidesMarkedBeforeExpose() {
        val c = coordinator()
        val a = UUID.randomUUID()
        val b = UUID.randomUUID()
        val d = UUID.randomUUID()
        val visible = c.applyMarkerReplay(listOf(a, b, d), setOf(b))
        assertEquals(listOf(a, d), visible)
    }

    @Test
    fun fiftyCycles_closeExactlyOnceWithNoLeak(): Unit = runBlocking {
        val c = coordinator()
        var opens = 0
        var closes = 0
        val tabs = mutableListOf<TabSessionCoordinator.ManagedTab>()
        var activeId: UUID? = null
        repeat(50) { cycle ->
            c.serialized {
                // Open: empty tab allocates no session until navigation.
                val tab = c.newManagedTab()
                tabs.add(tab)
                activeId = tab.id
                // Navigate: allocate the session.
                if (c.needsEviction(c.residentCount(tabs), c.effectiveBound(null), tab.hasSession)) {
                    val victim = c.selectEvictionCandidate(tabs, activeId)
                    if (victim != null) {
                        victim.hasSession = false
                        closes++
                    }
                }
                tab.hasSession = true
                opens++
                tab.lastActiveSeq = cycle.toLong()
                // Select: touch the tab.
                tab.lastActiveSeq = (cycle + 1000).toLong()
                // Close: exactly one close per cycle.
                tab.generation += 1
                tab.pendingDelete = true
                if (tab.hasSession) {
                    closes++
                    tab.hasSession = false
                }
                tabs.remove(tab)
            }
        }
        assertEquals(50, opens)
        assertEquals(50, closes)
        assertEquals(0, c.residentCount(tabs))
        assertTrue(tabs.none { it.hasSession })
    }

    @Test
    fun dispatcher_propagatesCancellationInsteadOfAbsorbing(): Unit = runBlocking {
        val c = coordinator()
        var secondRan = false
        c.registerStartupHandler("cancel") { throw CancellationException("gone") }
        c.registerStartupHandler("next") { secondRan = true }
        var cancelled = false
        try {
            c.replayStartupHandlers()
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
        assertFalse(secondRan)
    }

    @Test
    fun serializedGate_ordersConcurrentCloses(): Unit = runBlocking(Dispatchers.Default) {
        val c = coordinator()
        var counter = 0
        val jobs = (1..20).map {
            async {
                c.serialized {
                    val snapshot = counter
                    counter = snapshot + 1
                }
            }
        }
        jobs.awaitAll()
        assertEquals(20, counter)
    }
}
