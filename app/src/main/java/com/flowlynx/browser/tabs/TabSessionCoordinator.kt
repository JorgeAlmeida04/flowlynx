package com.flowlynx.browser.tabs

import com.flowlynx.browser.recovery.RecoveryQuality
import com.flowlynx.browser.storage.SafeNavigationUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * Single serialized tab coordinator for the baseline tab set.
 *
 * Pure-JVM decision engine (no Android/Gecko types) so the I/O matrix is
 * unit-testable. Production [com.flowlynx.FlowlynxApp] delegates ordering,
 * admission, generation, and marker-replay decisions here and performs the
 * actual Main-thread session ops plus IO storage/file cleanup itself.
 *
 * Guarantees:
 * - One [gate] serializes select/close/duplicate/reorder/marker-replay.
 * - Conservative fixed admission bound [MAX_RESIDENT_SESSIONS]; the stored
 *   pool override ([com.flowlynx.browser.storage.AppPreferences.MAX_ACTIVE_SESSIONS])
 *   may only lower it, never raise it.
 * - Safe-URL-only duplication via [SafeNavigationUrl]; unsafe duplicates blocked.
 * - Generation-gated close: stale callbacks with an old generation rejected.
 * - Deletion markers replayed before tabs exposed; failures stay hidden.
 */
class TabSessionCoordinator(
    val maxResidentSessions: Int = MAX_RESIDENT_SESSIONS,
) {

    val gate = Mutex()

    suspend fun <T> serialized(block: suspend () -> T): T = gate.withLock { block() }

    // --- Startup dispatcher: operation-specific handler registry. ---
    //
    // The cold-start orchestrator replays committed cleanup through these
    // handlers instead of a hardcoded replay body, so story 1.8 (Undo) and
    // future move commands register their own operation kind without
    // rewriting replay. Handlers run sequentially in registration order,
    // each inside the single [serialized] admission gate that owns startup
    // select/evict/restore ordering.

    private val startupHandlers: LinkedHashMap<String, suspend () -> Unit> = LinkedHashMap()

    /** Register (or replace) the replay handler for one operation kind. */
    fun registerStartupHandler(kind: String, handler: suspend () -> Unit) {
        synchronized(startupHandlers) {
            startupHandlers[kind] = handler
        }
    }

    fun unregisterStartupHandler(kind: String) {
        synchronized(startupHandlers) {
            startupHandlers.remove(kind)
        }
    }

    fun registeredStartupKinds(): Set<String> = synchronized(startupHandlers) {
        startupHandlers.keys.toSet()
    }

    /**
     * Replay every registered operation handler in registration order, each
     * under the single [serialized] gate. A throwing handler does not stop
     * later kinds; cleanup failures stay hidden retryable tombstones owned
     * by the handler itself. Cancellation is never absorbed.
     */
    suspend fun replayStartupHandlers() {
        val snapshot: List<suspend () -> Unit> = synchronized(startupHandlers) {
            startupHandlers.values.toList()
        }
        for (handler in snapshot) {
            try {
                serialized { handler() }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
        }
    }

    private var suspendEpoch: Long = 0L

    /** Start an eviction generation; late commits with an older epoch are stale. */
    fun beginEviction(): Long {
        suspendEpoch += 1
        return suspendEpoch
    }

    /** Invalidate in-flight evictions (timeout/failure/generation drift). */
    fun invalidateEvictions(): Long {
        suspendEpoch += 1
        return suspendEpoch
    }

    fun currentEvictionEpoch(): Long = suspendEpoch

    /** Late eviction work whose epoch drifted is rejected. */
    fun isEvictionStale(opEpoch: Long): Boolean =
        ResidentPoolPolicy.isEpochStale(suspendEpoch, opEpoch)

    /**
     * Pool override (0 = Automatic) may only lower the bound, never raise it.
     * No-tier overload preserves the conservative floor (3) for legacy callers.
     */
    fun effectiveBound(poolOverride: Int?): Int =
        effectiveBound(poolOverride, MAX_RESIDENT_SESSIONS, false)

    /**
     * Tiered bound: Automatic uses deviceTier, manual clamps downward to it,
     * pressure latches toward 3. Delegates to ResidentPoolPolicy.
     */
    fun effectiveBound(
        poolOverride: Int?,
        deviceTier: Int,
        pressureLatched: Boolean,
    ): Int = ResidentPoolPolicy.effectiveLimit(
        poolOverride = poolOverride ?: 0,
        deviceTier = deviceTier,
        pressureLatched = pressureLatched,
    )

    data class ManagedTab(
        val id: UUID = UUID.randomUUID(),
        var generation: Long = 0L,
        var hasSession: Boolean = false,
        var url: String = "",
        var pendingDelete: Boolean = false,
        var lastActiveSeq: Long = 0L,
    )

    fun residentCount(tabs: List<ManagedTab>): Int =
        tabs.count { it.hasSession && !it.pendingDelete }

    fun visibleTabs(tabs: List<ManagedTab>): List<ManagedTab> =
        tabs.filterNot { it.pendingDelete }

    /** New tabs allocate no session: empty entry with URL input. */
    fun newManagedTab(): ManagedTab = ManagedTab(hasSession = false, url = "")

    /**
     * Safe-URL-only duplication. Returns null when blocked (unsafe URL:
     * credential-bearing, unsupported scheme, or no safe fallback).
     * The duplicate gets a fresh UUID + generation, same-context safe URL
     * plus domain label via [SafeNavigationUrl]; no history/form/scroll copied.
     */
    fun duplicateManagedTab(sourceUrl: String?): ManagedTab? {
        val safe = SafeNavigationUrl.produce(sourceUrl) ?: return null
        return ManagedTab(hasSession = false, url = safe)
    }

    /** Stable reorder of visible tabs; active identity follows [activeId]. */
    fun reorderVisible(
        tabs: MutableList<ManagedTab>,
        fromVisible: Int,
        toVisible: Int,
        activeId: UUID?,
    ): UUID? {
        val visible = tabs.filterNot { it.pendingDelete }.toMutableList()
        if (fromVisible !in visible.indices || toVisible !in visible.indices) return activeId
        val moved = visible.removeAt(fromVisible)
        visible.add(toVisible, moved)
        val hidden = tabs.filter { it.pendingDelete }
        tabs.clear()
        tabs.addAll(visible)
        tabs.addAll(hidden)
        return activeId
    }

    /**
     * Next active index after closing [closedIndex]. Null means empty
     * workspace (URL entry, zero sessions). Otherwise adjacent selection:
     * maxOf(0, closedIndex - 1) when the active tab closed.
     */
    fun nextActiveIndexAfterClose(
        sizeBefore: Int,
        closedIndex: Int,
        wasActive: Boolean,
        activeIndex: Int,
    ): Int? {
        if (sizeBefore <= 1) return null
        return if (wasActive) {
            maxOf(0, closedIndex - 1).coerceIn(0, sizeBefore - 2)
        } else {
            var next = activeIndex
            if (closedIndex < activeIndex) next -= 1
            next.coerceIn(0, sizeBefore - 2)
        }
    }

    /**
     * Oldest eligible inactive session to evict at the bound: resident,
     * not pending-delete, not the active tab and not in [protectedIds]
     * (visible + future single audio-pin ID); oldest by [lastActiveSeq].
     * Null means queue admission (only visible/pinned remain).
     */
    fun selectEvictionCandidate(
        tabs: List<ManagedTab>,
        activeId: UUID?,
        protectedIds: Set<UUID> = emptySet(),
    ): ManagedTab? {
        val entries = tabs.map {
            ResidentPoolPolicy.PoolEntry(
                id = it.id,
                lastActiveSeq = it.lastActiveSeq,
                hasSession = it.hasSession,
                pendingDelete = it.pendingDelete,
            )
        }
        val victim = ResidentPoolPolicy.selectVictim(entries, activeId, protectedIds)
            ?: return null
        return tabs.firstOrNull { it.id == victim.id }
    }

    fun needsEviction(residentCount: Int, bound: Int, targetHasSession: Boolean): Boolean =
        ResidentPoolPolicy.needsEviction(residentCount, bound, targetHasSession)

    /** Trim/memory signal latches when more than 3 sessions are resident. */
    fun shouldLatchPressure(residentCount: Int): Boolean =
        ResidentPoolPolicy.shouldLatchOnPressure(residentCount)

    /**
     * Suspend bookkeeping: mark nonresident without bumping the tab
     * generation (unlike permanent close). The tab keeps its stable UUID and
     * generation so a later checkpoint restore lands in the original owner;
     * in-flight eviction work is fenced by the separate suspend epoch
     * ([beginEviction]/[isEvictionStale]), not by generation drift.
     */
    fun suspendManagedTab(tab: ManagedTab) {
        tab.hasSession = false
    }

    /** Stale location/title callbacks (old generation) are rejected. */
    fun isStaleCallback(tabGeneration: Long, callbackGeneration: Long): Boolean =
        tabGeneration != callbackGeneration

    /** Late checkpoint writes whose generation drifted are rejected. */
    fun isRecoveryStale(tabGeneration: Long, checkpointGeneration: Long): Boolean =
        tabGeneration != checkpointGeneration

    /**
     * Single background-audio pin ownership (story 1.6, pure-JVM so the
     * at-most-one rule is unit-testable without a device audio harness).
     *
     * Ownership comes only from verified media-delegate playback state
     * ([isVerifiedPlaying], i.e. `MediaSession.Delegate.onPlay`), never from
     * `setActive` alone. The pin consumes one ordinary pool slot: callers
     * keep it counted in residency and exclude it from victims via the
     * existing [protectedIds] path ([selectEvictionCandidate]).
     */

    /** Generation-gated acquire: verified playing, live owner, fresh generation. */
    fun shouldAcquireAudioPin(
        currentPinId: UUID?,
        candidateId: UUID,
        tabGeneration: Long,
        callbackGeneration: Long,
        isVerifiedPlaying: Boolean,
        pendingDelete: Boolean,
    ): Boolean {
        if (!isVerifiedPlaying) return false
        if (pendingDelete) return false
        if (tabGeneration != callbackGeneration) return false
        // Already the single pin: idempotent, no state change.
        if (currentPinId == candidateId) return false
        return true
    }

    /**
     * Generation-gated clear on pause/end/stop/deactivate/close/error.
     * Stale events whose generation drifted are rejected; events for a
     * non-pinned tab never clear another owner's pin.
     */
    fun shouldClearAudioPin(
        currentPinId: UUID?,
        eventTabId: UUID,
        pinGeneration: Long,
        eventGeneration: Long,
        isEndSignal: Boolean,
    ): Boolean {
        if (!isEndSignal) return false
        val pinned = currentPinId ?: return false
        if (pinned != eventTabId) return false
        if (pinGeneration != eventGeneration) return false
        return true
    }

    /**
     * Preempt predecessor: the prior pin whose playback must pause (via its
     * stored `MediaSession`) and whose pin/wake-lock releases before the new
     * single pin is set. Null means no predecessor (first pin or reaffirm).
     */
    fun priorPinToPreempt(currentPinId: UUID?, newId: UUID): UUID? =
        if (currentPinId != null && currentPinId != newId) currentPinId else null

    /**
     * Undo/batch restore never auto-resumes audio: restored entries return
     * as suspended/reload treatment and wait for explicit user playback.
     */
    fun shouldResumeAudioOnUndoRestore(): Boolean = false

    /** Private pins stay RAM-only: no durable exemption is ever granted. */
    fun shouldPersistAudioPin(isPrivate: Boolean): Boolean = !isPrivate

    /** Private snapshot writes are rejected before serialization. */
    fun shouldRejectPrivateWrite(isPrivate: Boolean): Boolean = isPrivate

    /**
     * Commit gate for sanitized checkpoints: needs sanitized state, a live
     * (non-deleted) owner, matching generations, and a standard privacy
     * class. Residency is intentionally not consulted here.
     */
    fun shouldCommitCheckpoint(
        hasSanitizedState: Boolean,
        isPrivate: Boolean,
        tabGeneration: Long,
        writeGeneration: Long,
        pendingDelete: Boolean,
    ): Boolean =
        hasSanitizedState && !isPrivate && !pendingDelete && tabGeneration == writeGeneration

    /**
     * Recovery-quality classifier, independent of residency flags: a durable
     * checkpoint file means CHECKPOINT, otherwise a safe URL means
     * RELOAD_ONLY, otherwise NONE (empty recovery card).
     */
    fun classifyRecovery(hasCheckpointFile: Boolean, hasSafeUrl: Boolean): RecoveryQuality =
        when {
            hasCheckpointFile -> RecoveryQuality.CHECKPOINT
            hasSafeUrl -> RecoveryQuality.RELOAD_ONLY
            else -> RecoveryQuality.NONE
        }

    /** Marker replay: hide marked ids before tabs are exposed. */
    fun applyMarkerReplay(
        orderedIds: List<UUID>,
        markerIds: Set<UUID>,
    ): List<UUID> = orderedIds.filterNot { it in markerIds }

    companion object {
        const val MAX_RESIDENT_SESSIONS: Int = 3
    }
}
