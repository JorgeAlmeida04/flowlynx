package com.flowlynx.browser.tabs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/**
 * Single background-audio pin rules (story 1.6, pure JVM, no device audio
 * harness): verified-playback acquire, preempt pauses prior, pause/end/close
 * clears, close-then-Undo stays paused, pin counts as an ordinary pool slot
 * while protected from eviction, private pins stay RAM-only.
 */
class AudioPinTest {

    private fun coordinator() = TabSessionCoordinator()

    @Test
    fun acquire_requiresVerifiedPlayingLiveOwnerFreshGeneration() {
        val c = coordinator()
        val candidate = UUID.randomUUID()
        // Verified playing on a live owner acquires (first pin).
        assertTrue(
            c.shouldAcquireAudioPin(
                currentPinId = null,
                candidateId = candidate,
                tabGeneration = 0L,
                callbackGeneration = 0L,
                isVerifiedPlaying = true,
                pendingDelete = false,
            ),
        )
        // Unverified / setActive-only signals never pin.
        assertFalse(
            c.shouldAcquireAudioPin(null, candidate, 0L, 0L, false, false),
        )
        // Pending-delete owners never pin.
        assertFalse(
            c.shouldAcquireAudioPin(null, candidate, 0L, 0L, true, true),
        )
        // Stale callbacks with drifted generation are rejected.
        assertFalse(
            c.shouldAcquireAudioPin(null, candidate, 1L, 0L, true, false),
        )
        // Reaffirming the current pin is idempotent (no state change).
        assertFalse(
            c.shouldAcquireAudioPin(candidate, candidate, 0L, 0L, true, false),
        )
    }

    @Test
    fun preempt_priorPausesAndNewPinWinsAtMostOne() {
        val c = coordinator()
        val first = UUID.randomUUID()
        val second = UUID.randomUUID()
        // First pin has no predecessor.
        assertNull(c.priorPinToPreempt(null, first))
        // Second verified stream preempts the first: prior pauses/releases.
        assertEquals(first, c.priorPinToPreempt(first, second))
        // Reaffirm needs no preempt.
        assertNull(c.priorPinToPreempt(first, first))
        // The new verified stream becomes the single pin.
        assertTrue(c.shouldAcquireAudioPin(first, second, 0L, 0L, true, false))
    }

    @Test
    fun clear_onPauseEndCloseErrorReleasesPin() {
        val c = coordinator()
        val pinned = UUID.randomUUID()
        val other = UUID.randomUUID()
        // Pause/end/stop/deactivate/close/error on the pinned owner clears.
        assertTrue(c.shouldClearAudioPin(pinned, pinned, 0L, 0L, true))
        // Events for a non-pinned tab never clear another owner's pin.
        assertFalse(c.shouldClearAudioPin(pinned, other, 0L, 0L, true))
        // Stale events with drifted generation are ignored.
        assertFalse(c.shouldClearAudioPin(pinned, pinned, 0L, 1L, true))
        // Non-end signals never clear.
        assertFalse(c.shouldClearAudioPin(pinned, pinned, 0L, 0L, false))
        // Nothing pinned: nothing to clear.
        assertFalse(c.shouldClearAudioPin(null, pinned, 0L, 0L, true))
    }

    @Test
    fun closeThenUndo_restoresWithoutResumingAudio() {
        val c = coordinator()
        val audioTab = UUID.randomUUID()
        // Closing the pinned tab clears ownership...
        assertTrue(c.shouldClearAudioPin(audioTab, audioTab, 0L, 0L, true))
        // ...and Undo restores entries without resuming audio: no auto-resume path.
        assertFalse(c.shouldResumeAudioOnUndoRestore())
        // Restored entry returns as suspended/reload treatment (no session),
        // so residency shows it nonresident until explicit user playback.
        val restored = TabSessionCoordinator.ManagedTab(id = audioTab, hasSession = false)
        assertEquals(0, c.residentCount(listOf(restored)))
    }

    @Test
    fun pin_countsAsOrdinarySlotButProtectedFromEviction() {
        val c = coordinator()
        val active = UUID.randomUUID()
        val pinned = UUID.randomUUID()
        val victim = TabSessionCoordinator.ManagedTab(hasSession = true, lastActiveSeq = 5L)
        val tabs = listOf(
            victim,
            TabSessionCoordinator.ManagedTab(id = pinned, hasSession = true, lastActiveSeq = 1L),
            TabSessionCoordinator.ManagedTab(id = active, hasSession = true, lastActiveSeq = 9L),
        )
        // Pin counts toward the tiered bound as an ordinary slot (no extra slot).
        assertEquals(3, c.residentCount(tabs))
        assertTrue(c.needsEviction(c.residentCount(tabs), 3, false))
        // ...while excluded from victims via protectedIds (visible + pin both
        // protected and no victim -> queue admission).
        val pick = c.selectEvictionCandidate(tabs, active, setOf(pinned))
        assertNotNull(pick)
        assertEquals(victim.id, pick!!.id)
        val queued = c.selectEvictionCandidate(
            listOf(
                TabSessionCoordinator.ManagedTab(id = active, hasSession = true, lastActiveSeq = 9L),
                TabSessionCoordinator.ManagedTab(id = pinned, hasSession = true, lastActiveSeq = 1L),
            ),
            active,
            setOf(pinned),
        )
        assertNull(queued)
    }

    @Test
    fun privatePin_countsRamOnlyWithNoDurableExemption() {
        val c = coordinator()
        // Same single-pin rules apply to private playback...
        val privateId = UUID.randomUUID()
        assertTrue(c.shouldAcquireAudioPin(null, privateId, 0L, 0L, true, false))
        // ...it counts in the pool...
        val tabs = listOf(
            TabSessionCoordinator.ManagedTab(id = privateId, hasSession = true, lastActiveSeq = 1L),
        )
        assertEquals(1, c.residentCount(tabs))
        // ...but stays RAM-only with no checkpoint durability.
        assertTrue(c.shouldRejectPrivateWrite(true))
        assertFalse(c.shouldPersistAudioPin(true))
        assertTrue(c.shouldPersistAudioPin(false))
    }
}
