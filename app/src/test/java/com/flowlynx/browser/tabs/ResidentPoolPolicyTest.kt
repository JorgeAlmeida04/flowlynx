package com.flowlynx.browser.tabs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import com.flowlynx.browser.recovery.RecoveryQuality
import org.junit.Test
import java.util.UUID

/**
 * Pure-JVM budget tests: RAM-tier boundaries, downward-only manual clamp,
 * LRU pick with protected IDs, pressure-latch predicate, and the 1500 ms
 * monotonic deadline + epoch fencing predicates.
 */
class ResidentPoolPolicyTest {

    private val gib = 1024L * 1024L * 1024L

    @Test
    fun tier_lowRamUnknownAndSmall_isThree() {
        assertEquals(3, ResidentPoolPolicy.tierFor(null, false))
        assertEquals(3, ResidentPoolPolicy.tierFor(0L, false))
        assertEquals(3, ResidentPoolPolicy.tierFor(-1L, false))
        assertEquals(3, ResidentPoolPolicy.tierFor(8L * gib, true))
        assertEquals(3, ResidentPoolPolicy.tierFor(2L * gib, false))
        assertEquals(3, ResidentPoolPolicy.tierFor(3L * gib, false))
    }

    @Test
    fun tier_midAndHigh() {
        assertEquals(5, ResidentPoolPolicy.tierFor(3L * gib + 1, false))
        assertEquals(5, ResidentPoolPolicy.tierFor(4L * gib, false))
        assertEquals(5, ResidentPoolPolicy.tierFor(8L * gib - 1, false))
        assertEquals(10, ResidentPoolPolicy.tierFor(8L * gib, false))
        assertEquals(10, ResidentPoolPolicy.tierFor(16L * gib, false))
    }

    @Test
    fun effectiveLimit_automaticUsesTier() {
        assertEquals(3, ResidentPoolPolicy.effectiveLimit(0, 3, false))
        assertEquals(5, ResidentPoolPolicy.effectiveLimit(0, 5, false))
        assertEquals(10, ResidentPoolPolicy.effectiveLimit(0, 10, false))
    }

    @Test
    fun effectiveLimit_manualClampsDownwardNeverRaises() {
        // Manual above the tier clamps down to the tier.
        assertEquals(3, ResidentPoolPolicy.effectiveLimit(10, 3, false))
        assertEquals(5, ResidentPoolPolicy.effectiveLimit(10, 5, false))
        assertEquals(7, ResidentPoolPolicy.effectiveLimit(9, 7, false))
        // Manual inside 3..tier is honored.
        assertEquals(4, ResidentPoolPolicy.effectiveLimit(4, 5, false))
        assertEquals(3, ResidentPoolPolicy.effectiveLimit(3, 10, false))
        // Invalid stored overrides never raise: negative/0 fall back to tier.
        assertEquals(5, ResidentPoolPolicy.effectiveLimit(-4, 5, false))
        assertEquals(10, ResidentPoolPolicy.effectiveLimit(0, 10, false))
    }

    @Test
    fun effectiveLimit_pressureLatchesToThreeWithoutRaisingStrictManual() {
        assertEquals(3, ResidentPoolPolicy.effectiveLimit(0, 10, true))
        assertEquals(3, ResidentPoolPolicy.effectiveLimit(0, 5, true))
        assertEquals(3, ResidentPoolPolicy.effectiveLimit(5, 5, true))
        // A stricter manual bound (1-2) is never raised by the latch.
        assertEquals(2, ResidentPoolPolicy.effectiveLimit(2, 10, true))
        assertEquals(1, ResidentPoolPolicy.effectiveLimit(1, 10, true))
    }

    @Test
    fun selectVictim_picksOldestEligibleLru() {
        val active = UUID.randomUUID()
        val old = ResidentPoolPolicy.PoolEntry(UUID.randomUUID(), 10L, true, false)
        val mid = ResidentPoolPolicy.PoolEntry(UUID.randomUUID(), 20L, true, false)
        val live = ResidentPoolPolicy.PoolEntry(active, 30L, true, false)
        val victim = ResidentPoolPolicy.selectVictim(listOf(mid, live, old), active)
        assertNotNull(victim)
        assertEquals(old.id, victim!!.id)
    }

    @Test
    fun selectVictim_queuesWhenOnlyVisibleOrPinnedRemain() {
        val active = UUID.randomUUID()
        val pinned = UUID.randomUUID()
        val tabs = listOf(
            ResidentPoolPolicy.PoolEntry(active, 10L, true, false),
            ResidentPoolPolicy.PoolEntry(pinned, 5L, true, false),
        )
        // Visible tab is never the victim.
        assertNull(ResidentPoolPolicy.selectVictim(tabs, active, setOf(pinned)))
        assertNull(ResidentPoolPolicy.selectVictim(listOf(tabs[0]), active))
        // Pending-delete residents are not eligible either.
        val tombstoned = listOf(
            ResidentPoolPolicy.PoolEntry(UUID.randomUUID(), 1L, true, true),
        )
        assertNull(ResidentPoolPolicy.selectVictim(tombstoned, active))
    }

    @Test
    fun selectVictim_protectedAudioPinNeverEvicted() {
        val active = UUID.randomUUID()
        val pinned = UUID.randomUUID()
        val candidate = ResidentPoolPolicy.PoolEntry(UUID.randomUUID(), 50L, true, false)
        val pinEntry = ResidentPoolPolicy.PoolEntry(pinned, 1L, true, false)
        val victim = ResidentPoolPolicy.selectVictim(
            listOf(pinEntry, candidate),
            active,
            setOf(pinned),
        )
        assertNotNull(victim)
        assertEquals(candidate.id, victim!!.id)
    }

    @Test
    fun pressureLatch_predicate() {
        assertFalse(ResidentPoolPolicy.shouldLatchOnPressure(3))
        assertTrue(ResidentPoolPolicy.shouldLatchOnPressure(4))
        assertTrue(ResidentPoolPolicy.shouldLatchOnPressure(10))
    }

    @Test
    fun deadline_budgetIs1500msMonotonic() {
        assertEquals(1500L, ResidentPoolPolicy.EVICTION_BUDGET_MILLIS)
        assertFalse(ResidentPoolPolicy.isDeadlineExceeded(1000L, 2499L))
        assertFalse(ResidentPoolPolicy.isDeadlineExceeded(1000L, 2500L))
        assertTrue(ResidentPoolPolicy.isDeadlineExceeded(1000L, 2501L))
    }

    @Test
    fun suspendLabelMapping_namesRecoveryHonestly() {
        // Resident tabs get no suspended suffix (live loading text instead).
        assertEquals("", ResidentPoolPolicy.suspendLabelSuffix(true, RecoveryQuality.CHECKPOINT))
        assertEquals("", ResidentPoolPolicy.suspendLabelSuffix(true, RecoveryQuality.RELOAD_ONLY))
        assertEquals("", ResidentPoolPolicy.suspendLabelSuffix(true, RecoveryQuality.NONE))
        // Suspended tabs: checkpoint restores, safe URL reloads, fresh tabs stay bare.
        val checkpoint = ResidentPoolPolicy.suspendLabelSuffix(false, RecoveryQuality.CHECKPOINT)
        assertTrue("expected Will restore, got: $checkpoint", "Will restore" in checkpoint)
        assertTrue("expected Suspended, got: $checkpoint", "Suspended" in checkpoint)
        val reload = ResidentPoolPolicy.suspendLabelSuffix(false, RecoveryQuality.RELOAD_ONLY)
        assertTrue("expected Will reload, got: $reload", "Will reload" in reload)
        assertTrue("expected Suspended, got: $reload", "Suspended" in reload)
        assertEquals("", ResidentPoolPolicy.suspendLabelSuffix(false, RecoveryQuality.NONE))
    }

    @Test
    fun epoch_staleFencing() {
        assertTrue(ResidentPoolPolicy.isEpochStale(2L, 1L))
        assertFalse(ResidentPoolPolicy.isEpochStale(2L, 2L))
    }

    @Test
    fun trimMemory_ignoresNormalAppSwitchAndMildLevels() {
        // Normal app switch (UI_HIDDEN = 20) and mild/background trim must NOT nuke tabs.
        assertFalse(ResidentPoolPolicy.shouldTriggerMemoryPressure(20))
        assertFalse(ResidentPoolPolicy.shouldTriggerMemoryPressure(5))
        assertFalse(ResidentPoolPolicy.shouldTriggerMemoryPressure(10))
        assertFalse(ResidentPoolPolicy.shouldTriggerMemoryPressure(40))
        // Only genuine critical/complete memory pressure triggers latch.
        assertTrue(ResidentPoolPolicy.shouldTriggerMemoryPressure(15))
        assertTrue(ResidentPoolPolicy.shouldTriggerMemoryPressure(60))
        assertTrue(ResidentPoolPolicy.shouldTriggerMemoryPressure(80))
    }

    @Test
    fun mediaAwareSelection_evictsNonMediaBeforePausedMediaTabs() {
        val active = UUID.randomUUID()
        val pausedYoutube = ResidentPoolPolicy.PoolEntry(UUID.randomUUID(), 5L, true, false)
        val regularTab = ResidentPoolPolicy.PoolEntry(UUID.randomUUID(), 20L, true, false)
        val live = ResidentPoolPolicy.PoolEntry(active, 30L, true, false)

        // Even though pausedYoutube is older, regularTab is suspended first.
        val firstPick = ResidentPoolPolicy.selectVictimWithMediaPreference(
            tabs = listOf(pausedYoutube, regularTab, live),
            activeId = active,
            hardProtectedIds = emptySet(),
            softMediaIds = setOf(pausedYoutube.id),
        )
        assertEquals(regularTab.id, firstPick?.id)

        // When only paused media remains, it can still be evicted to prevent OOM.
        val fallbackPick = ResidentPoolPolicy.selectVictimWithMediaPreference(
            tabs = listOf(pausedYoutube, live),
            activeId = active,
            hardProtectedIds = emptySet(),
            softMediaIds = setOf(pausedYoutube.id),
        )
        assertEquals(pausedYoutube.id, fallbackPick?.id)
    }

    @Test
    fun priorityHint_onlyForegroundOrActivelyPlayingAudioGetsHighPriority() {
        assertTrue(
            ResidentPoolPolicy.shouldUseHighPriority(
                isForegroundVisible = true,
                isAudioPinned = false,
                isActivelyPlayingMedia = false,
            ),
        )
        assertTrue(
            ResidentPoolPolicy.shouldUseHighPriority(
                isForegroundVisible = false,
                isAudioPinned = true,
                isActivelyPlayingMedia = true,
            ),
        )
        // Background paused media or idle background tabs drop back to PRIORITY_DEFAULT.
        assertFalse(
            ResidentPoolPolicy.shouldUseHighPriority(
                isForegroundVisible = false,
                isAudioPinned = true,
                isActivelyPlayingMedia = false,
            ),
        )
        assertFalse(
            ResidentPoolPolicy.shouldUseHighPriority(
                isForegroundVisible = false,
                isAudioPinned = false,
                isActivelyPlayingMedia = false,
            ),
        )
    }

    @Test
    fun previewCacheTrimFraction_shedsDisposableBitmapsProgressively() {
        assertNull(ResidentPoolPolicy.previewCacheTrimFraction(5)) // RUNNING_MODERATE
        assertNull(ResidentPoolPolicy.previewCacheTrimFraction(20)) // UI_HIDDEN
        assertEquals(0.5f, ResidentPoolPolicy.previewCacheTrimFraction(10)) // RUNNING_LOW
        assertEquals(0.5f, ResidentPoolPolicy.previewCacheTrimFraction(40)) // BACKGROUND
        assertEquals(0f, ResidentPoolPolicy.previewCacheTrimFraction(15)) // RUNNING_CRITICAL
        assertEquals(0f, ResidentPoolPolicy.previewCacheTrimFraction(60)) // MODERATE
        assertEquals(0f, ResidentPoolPolicy.previewCacheTrimFraction(80)) // COMPLETE
    }

    @Test
    fun workspaceAndMediaSelection_evictsInactiveWorkspaceBeforeActiveWorkspace() {
        val active = UUID.randomUUID()
        val sameWsTab = ResidentPoolPolicy.PoolEntry(UUID.randomUUID(), 5L, true, false)
        val sameWsPausedYt = ResidentPoolPolicy.PoolEntry(UUID.randomUUID(), 3L, true, false)
        val otherWsTab = ResidentPoolPolicy.PoolEntry(UUID.randomUUID(), 25L, true, false)
        val otherWsPausedYt = ResidentPoolPolicy.PoolEntry(UUID.randomUUID(), 2L, true, false)
        val live = ResidentPoolPolicy.PoolEntry(active, 30L, true, false)
        val activeWsIds = setOf(active, sameWsTab.id, sameWsPausedYt.id)
        val softMedia = setOf(sameWsPausedYt.id, otherWsPausedYt.id)

        // 1. Inactive-workspace non-media tab is evicted first even if newer than active-workspace tabs.
        assertEquals(
            otherWsTab.id,
            ResidentPoolPolicy.selectVictimWithWorkspaceAndMediaPreference(
                tabs = listOf(sameWsTab, sameWsPausedYt, otherWsTab, otherWsPausedYt, live),
                activeId = active,
                activeWorkspaceTabIds = activeWsIds,
                softMediaIds = softMedia,
            )?.id,
        )
        // 2. Next: active-workspace non-media tab before any paused media tab.
        assertEquals(
            sameWsTab.id,
            ResidentPoolPolicy.selectVictimWithWorkspaceAndMediaPreference(
                tabs = listOf(sameWsTab, sameWsPausedYt, otherWsPausedYt, live),
                activeId = active,
                activeWorkspaceTabIds = activeWsIds,
                softMediaIds = softMedia,
            )?.id,
        )
        // 3. Next: inactive-workspace paused media before active-workspace paused media.
        assertEquals(
            otherWsPausedYt.id,
            ResidentPoolPolicy.selectVictimWithWorkspaceAndMediaPreference(
                tabs = listOf(sameWsPausedYt, otherWsPausedYt, live),
                activeId = active,
                activeWorkspaceTabIds = activeWsIds,
                softMediaIds = softMedia,
            )?.id,
        )
        // 4. Finally: active-workspace paused media as last resort.
        assertEquals(
            sameWsPausedYt.id,
            ResidentPoolPolicy.selectVictimWithWorkspaceAndMediaPreference(
                tabs = listOf(sameWsPausedYt, live),
                activeId = active,
                activeWorkspaceTabIds = activeWsIds,
                softMediaIds = softMedia,
            )?.id,
        )
    }
}
