package com.flowlynx.browser.tabs

import com.flowlynx.browser.recovery.RecoveryQuality
import com.flowlynx.browser.storage.SafeNavigationUrl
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

    /** Pool override (0 = none) may only lower the bound below 3, never raise. */
    fun effectiveBound(poolOverride: Int?): Int {
        if (poolOverride == null || poolOverride <= 0) return MAX_RESIDENT_SESSIONS
        return minOf(poolOverride, MAX_RESIDENT_SESSIONS).coerceAtLeast(1)
    }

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
     * not pending-delete, not the active tab; oldest by [lastActiveSeq].
     */
    fun selectEvictionCandidate(
        tabs: List<ManagedTab>,
        activeId: UUID?,
    ): ManagedTab? = tabs
        .filter { it.hasSession && !it.pendingDelete && it.id != activeId }
        .minByOrNull { it.lastActiveSeq }

    fun needsEviction(residentCount: Int, bound: Int, targetHasSession: Boolean): Boolean =
        !targetHasSession && residentCount >= bound

    /** Stale location/title callbacks (old generation) are rejected. */
    fun isStaleCallback(tabGeneration: Long, callbackGeneration: Long): Boolean =
        tabGeneration != callbackGeneration

    /** Late checkpoint writes whose generation drifted are rejected. */
    fun isRecoveryStale(tabGeneration: Long, checkpointGeneration: Long): Boolean =
        tabGeneration != checkpointGeneration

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
