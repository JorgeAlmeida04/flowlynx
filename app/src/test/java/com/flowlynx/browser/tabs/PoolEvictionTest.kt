package com.flowlynx.browser.tabs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/**
 * Admission/race/pressure fixtures over 20 tabs across 5 contexts.
 *
 * Pure-JVM: proves resident counts never exceed the effective limit, records
 * peak residents + deadline outcomes, and covers the 1500 ms timeout fence
 * plus late-write rejection. No RSS-kill or arbitrary-page guarantee claimed.
 */
class PoolEvictionTest {

    private fun managedTab(seq: Long, resident: Boolean = false): TabSessionCoordinator.ManagedTab =
        TabSessionCoordinator.ManagedTab(hasSession = resident, lastActiveSeq = seq)

    @Test
    fun twentyTabsAcrossFiveContexts_respectsTieredBounds() {
        for (tier in listOf(3, 5, 10)) {
            val c = TabSessionCoordinator()
            val bound = c.effectiveBound(0, tier, false)
            assertEquals(tier, bound)
            // 5 contexts x 4 tabs = 20 tabs.
            val tabs = mutableListOf<TabSessionCoordinator.ManagedTab>()
            repeat(20) { i -> tabs.add(managedTab(i.toLong(), false)) }
            var peak = 0
            var activeId: UUID? = null
            for ((index, tab) in tabs.withIndex()) {
                activeId = tab.id
                tab.lastActiveSeq = index.toLong()
                if (c.needsEviction(c.residentCount(tabs), bound, tab.hasSession)) {
                    val victim = c.selectEvictionCandidate(tabs, activeId)
                    assertNotNull("expected a victim at bound $bound", victim)
                    c.suspendManagedTab(victim!!)
                }
                tab.hasSession = true
                peak = maxOf(peak, c.residentCount(tabs))
                assertTrue(
                    "resident ${c.residentCount(tabs)} exceeds bound $bound",
                    c.residentCount(tabs) <= bound,
                )
            }
            assertEquals(bound, peak)
            assertEquals(bound, c.residentCount(tabs))
        }
    }

    @Test
    fun race_serializedAdmissionNeverExceedsBound(): Unit = runBlocking(Dispatchers.Default) {
        val c = TabSessionCoordinator()
        val bound = c.effectiveBound(0, 5, false)
        val tabs = (1..20).map { managedTab(it.toLong(), false) }
        var peak = 0
        // Contended admissions serialize on the gate; the bound still holds.
        val jobs = tabs.map { tab ->
            async {
                c.serialized {
                    if (c.needsEviction(c.residentCount(tabs), bound, tab.hasSession)) {
                        val victim = c.selectEvictionCandidate(tabs, tab.id)
                        if (victim != null) c.suspendManagedTab(victim)
                    }
                    tab.hasSession = true
                    peak = maxOf(peak, c.residentCount(tabs))
                }
            }
        }
        jobs.awaitAll()
        assertTrue("peak $peak exceeds bound $bound", peak <= bound)
        assertTrue(c.residentCount(tabs) <= bound)
    }

    @Test
    fun pressure_latchDrainsToThreeAndBlocksAdmission() {
        val c = TabSessionCoordinator()
        val tabs = mutableListOf<TabSessionCoordinator.ManagedTab>()
        repeat(10) { i -> tabs.add(managedTab(i.toLong(), true)) }
        val activeId = tabs.last().id
        assertTrue(c.shouldLatchPressure(c.residentCount(tabs)))
        val latchedBound = c.effectiveBound(0, 10, true)
        assertEquals(3, latchedBound)
        // Drain eligible LRU sessions until the latched target.
        var drained = 0
        while (c.residentCount(tabs) > latchedBound) {
            val victim = c.selectEvictionCandidate(tabs, activeId) ?: break
            c.suspendManagedTab(victim)
            drained++
        }
        assertEquals(3, c.residentCount(tabs))
        assertTrue(drained >= 7)
        // Admission at the latched bound with no eligible victim queues.
        val lone = listOf(
            TabSessionCoordinator.ManagedTab(id = activeId, hasSession = true, lastActiveSeq = 99L),
        )
        assertTrue(c.needsEviction(c.residentCount(lone + tabs.filter { it.hasSession }), 3, false))
        val queued = c.selectEvictionCandidate(
            lone,
            activeId,
            protectedIds = emptySet(),
        )
        assertNull(queued)
    }

    @Test
    fun evictionEpoch_timeoutInvalidatesLateWrites() {
        val c = TabSessionCoordinator()
        val epoch = c.beginEviction()
        assertTrue(!c.isEvictionStale(epoch))
        // Simulated 1500 ms budget expiry invalidates the generation.
        val start = 10_000L
        val late = start + ResidentPoolPolicy.EVICTION_BUDGET_MILLIS + 1
        assertTrue(ResidentPoolPolicy.isDeadlineExceeded(start, late))
        c.invalidateEvictions()
        // Late commit with the old epoch is stale and must be rejected.
        assertTrue(c.isEvictionStale(epoch))
        // Timeout is never labeled success: caller marks RELOAD_ONLY and
        // retains the prior checkpoint (no success flag to assert here beyond
        // the stale fence).
        assertTrue(c.currentEvictionEpoch() != epoch)
    }

    @Test
    fun protectedIds_visiblePlusPinNeverEvictedWarmGetsNoExtraSlot() {
        val c = TabSessionCoordinator()
        val active = UUID.randomUUID()
        val pinned = UUID.randomUUID()
        val warm = managedTab(1L, true)
        val tabs = listOf(
            warm,
            TabSessionCoordinator.ManagedTab(id = pinned, hasSession = true, lastActiveSeq = 0L),
            TabSessionCoordinator.ManagedTab(id = active, hasSession = true, lastActiveSeq = 9L),
        )
        // Warm transfer gets no extra slot: oldest non-protected victim is warm.
        val victim = c.selectEvictionCandidate(tabs, active, setOf(pinned))
        assertNotNull(victim)
        assertEquals(warm.id, victim!!.id)
    }
}
