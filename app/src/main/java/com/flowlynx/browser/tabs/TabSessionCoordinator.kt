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
     * under the single [serialized] gate. Later kinds still run after a
     * failure; the first failure is reported to the process startup owner.
     * Cancellation is never absorbed. Callers must not wrap this in [gate].
     */
    suspend fun replayStartupHandlers() {
        val snapshot: List<suspend () -> Unit> = synchronized(startupHandlers) {
            startupHandlers.values.toList()
        }
        var failure: Exception? = null
        for (handler in snapshot) {
            try {
                serialized { handler() }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (failure == null) failure = e
            }
        }
        failure?.let { throw it }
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
        /** Rolling-batch hold: hidden but retained; counts as resident, no extra slot. */
        var pendingDismiss: Boolean = false,
        var lastActiveSeq: Long = 0L,
    )

    fun residentCount(tabs: List<ManagedTab>): Int =
        tabs.count { it.hasSession && !it.pendingDelete }

    /**
     * Pending-inclusive residency: pending-dismiss sessions keep consuming
     * their pool slot (no exemption, no extra slot). Identical to
     * [residentCount] while pending holds are modeled in-list; when holds
     * live in a side list callers sum both lists with this predicate.
     */
    fun countsAgainstBound(hasSession: Boolean, pendingDelete: Boolean): Boolean =
        hasSession && !pendingDelete

    fun pendingDismissCount(tabs: List<ManagedTab>): Int =
        tabs.count { it.pendingDismiss && !it.pendingDelete }

    fun visibleTabs(tabs: List<ManagedTab>): List<ManagedTab> =
        tabs.filterNot { it.pendingDelete || it.pendingDismiss }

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
     * True when a tab becoming foreground (e.g., survivor after closing a tab or
     * restoring via Undo) is currently suspended (`!hasLiveSession`) and must be
     * admitted/recovered immediately instead of leaving GeckoView detached on a
     * stale frame until manual Reload.
     */
    fun shouldAdmitSuspendedForeground(
        hasForegroundTab: Boolean,
        hasLiveSession: Boolean,
        isPendingDelete: Boolean,
        isPendingDismiss: Boolean,
    ): Boolean = hasForegroundTab && !hasLiveSession && !isPendingDelete && !isPendingDismiss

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

    /** Private workspace metadata/pointers are RAM-only: never durably written. */
    fun shouldRejectPrivateWorkspaceWrite(isPrivate: Boolean): Boolean = isPrivate

    /** Selecting a private workspace leaves last-standard DataStore pointers unchanged. */
    fun shouldUpdateStandardPointersOnSelect(isPrivate: Boolean): Boolean = !isPrivate

    // --- Spec 6.4 browsing-data purge fencing (pure-JVM). ---
    //
    // Purge preserves workspace rows (unlike delete, which fences the id
    // permanently): affected tabs bump their generation on Main so stale
    // location/title/checkpoint callbacks whose generation drifted are
    // rejected by [isStaleCallback]/[isRecoveryStale], and in-flight purge
    // work is fenced by a separate purge epoch so late commits after cancel
    // or a newer purge never resurrect pre-purge state. Durability comes
    // from the purge markers replayed before tabs are exposed.

    private var purgeEpoch: Long = 0L

    /** Start (or supersede) one purge run; late commits with older epochs are stale. */
    fun beginBrowsingDataPurge(): Long {
        purgeEpoch += 1
        return purgeEpoch
    }

    /** Invalidate in-flight purge work (cancelled or superseded by a newer run). */
    fun invalidateBrowsingDataPurge(): Long {
        purgeEpoch += 1
        return purgeEpoch
    }

    fun currentPurgeEpoch(): Long = purgeEpoch

    /** Late purge commits whose epoch drifted must not mutate rows or resurrect state. */
    fun isBrowsingDataPurgeStale(opEpoch: Long): Boolean =
        ResidentPoolPolicy.isEpochStale(purgeEpoch, opEpoch)

    /**
     * Purge commit gate: only when the run was not cancelled and the epoch
     * is still current. Cancelled or superseded work claims nothing and
     * changes nothing (cancel-no-op, failure-retry pins).
     */
    fun shouldCommitPurge(wasCancelled: Boolean, epochStale: Boolean): Boolean =
        !wasCancelled && !epochStale

    /** Private workspaces close explicitly with full RAM purge; always allowed. */
    fun canClosePrivateWorkspace(): Boolean = true

    /** In-place standard/private conversion is forbidden in v1. */
    fun shouldBlockPrivacyConversion(fromIsPrivate: Boolean, toIsPrivate: Boolean): Boolean =
        fromIsPrivate != toIsPrivate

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

    // --- Workspace-delete generation fencing (story 2.1). ---
    //
    // A confirmed workspace delete fences its id before hiding rows: stale
    // tab callbacks, checkpoint commits, and snapshot writes whose workspace
    // is fenced are rejected so deleted rows never resurrect. The fence is
    // permanent for the process; durability comes from the workspace
    // tombstone markers replayed before exposure.

    private val fencedWorkspaces: MutableSet<String> = mutableSetOf()

    /** Fence a workspace id; stale writers for it are rejected from here on. */
    fun fenceWorkspaceDelete(workspaceId: String) {
        synchronized(fencedWorkspaces) { fencedWorkspaces.add(workspaceId) }
    }

    /** Remove a fence (tests and aborted deletes only; confirmed deletes stay fenced). */
    fun unfenceWorkspace(workspaceId: String) {
        synchronized(fencedWorkspaces) { fencedWorkspaces.remove(workspaceId) }
    }

    fun isWorkspaceFenced(workspaceId: String): Boolean =
        synchronized(fencedWorkspaces) { workspaceId in fencedWorkspaces }

    fun fencedWorkspaceIds(): Set<String> =
        synchronized(fencedWorkspaces) { fencedWorkspaces.toSet() }

    /** Deleting the last standard workspace is blocked, even concurrently. */
    fun canDeleteWorkspace(workspaceCount: Int): Boolean = workspaceCount > 1

    /** Stable workspace reorder; out-of-range input keeps the original order. */
    fun reorderWorkspaceIds(ids: List<String>, fromIndex: Int, toIndex: Int): List<String> {
        if (fromIndex !in ids.indices || toIndex !in ids.indices) return ids
        if (fromIndex == toIndex) return ids
        val mutable = ids.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        return mutable
    }

    /** First-by-order fallback after delete, or null when nothing remains. */
    fun nextWorkspaceAfterDelete(orderedIds: List<String>, deletedId: String): String? =
        orderedIds.firstOrNull { it != deletedId }

    // --- Rolling pending-dismiss batch (story 1.8, pure-JVM). ---
    //
    // Dismiss hides entries behind one 4000 ms monotonic Undo window; a new
    // dismissal rolls the same banner and resets the window. Undo restores
    // all entries at saved relative order without stealing a newer active
    // selection; expiry/commit fences writers and permanently removes rows.
    // Pending sessions count toward the resident bound (no extra slot) and
    // may suspend within the same 1500 ms budget. Standard pending metadata
    // is durable; private pending stays RAM-only. Audio never auto-resumes.

    @Volatile private var dismissEpoch: Long = 0L

    /** Start (or continue) the rolling batch; late commits with older epochs are stale. */
    fun beginDismissBatch(): Long {
        dismissEpoch += 1
        return dismissEpoch
    }

    /** Invalidate in-flight commit work (undo won the race). */
    fun invalidateDismissBatch(): Long {
        dismissEpoch += 1
        return dismissEpoch
    }

    fun currentDismissEpoch(): Long = dismissEpoch

    /** Late commit work whose epoch drifted must not recreate entries. */
    fun isDismissStale(opEpoch: Long): Boolean =
        ResidentPoolPolicy.isEpochStale(dismissEpoch, opEpoch)

    /**
     * Commit gate: only when the batch was not undone and the epoch is
     * still current. Stale or undone work never deletes or resurrects rows.
     */
    fun shouldCommitPending(wasUndone: Boolean, epochStale: Boolean): Boolean =
        !wasUndone && !epochStale

    /** Single banner text for the rolling batch. */
    fun undoMessageForCount(count: Int): String =
        if (count <= 1) "Tab closed" else "$count tabs closed"

    /** Action label pairs with [undoMessageForCount]: UNDO vs UNDO ALL. */
    fun undoActionLabelForCount(count: Int): String =
        if (count <= 1) "UNDO" else "UNDO ALL"

    /** Full banner text: `Tab closed · UNDO` / `N tabs closed · UNDO ALL`. */
    fun undoBannerForCount(count: Int): String =
        "${undoMessageForCount(count)} · ${undoActionLabelForCount(count)}"

    /** Monotonic expiry for one dismissal; each new dismissal resets the window. */
    fun undoExpiryForDismiss(nowMillis: Long): Long =
        nowMillis + UNDO_WINDOW_MILLIS

    fun isUndoExpired(nowMillis: Long, expiryMillis: Long): Boolean =
        nowMillis >= expiryMillis

    /** Standard pending-dismiss metadata is durable; private stays RAM-only. */
    fun shouldPersistPendingDismiss(isPrivate: Boolean): Boolean = !isPrivate

    /** Keep batch identities, placing newly visible tabs beside their visible neighbors. */
    fun extendDismissOrder(saved: List<UUID>, visible: List<UUID>): List<UUID> {
        val order = saved.toMutableList()
        val known = saved.toHashSet()
        for ((index, id) in visible.withIndex()) {
            if (id in known) continue
            val next = visible.drop(index + 1).firstOrNull { it in known }
            val previous = visible.take(index).lastOrNull { it in known }
            val at = when {
                next != null -> order.indexOf(next)
                previous != null -> order.indexOf(previous) + 1
                else -> order.size
            }
            order.add(at, id)
            known.add(id)
        }
        return order
    }

    /** Insert holds at surviving anchors, keeping both held and visible order monotonic. */
    fun restoreDismissedOrder(saved: List<UUID>, visible: List<UUID>, held: Set<UUID>): List<UUID> {
        val visiblePositions = visible.withIndex().associate { it.value to it.index }
        val nextVisibleSlots = IntArray(saved.size)
        var nextSlot = visible.size
        for (index in saved.indices.reversed()) {
            visiblePositions[saved[index]]?.let { nextSlot = it }
            nextVisibleSlots[index] = nextSlot
        }
        val insertions = Array(visible.size + 1) { mutableListOf<UUID>() }
        val inserted = HashSet<UUID>()
        var lastSlot = 0
        for ((index, id) in saved.withIndex()) {
            if (id !in held || id in visiblePositions || !inserted.add(id)) continue
            // Reordered anchors may point backwards; later holds cannot precede earlier holds.
            lastSlot = maxOf(lastSlot, nextVisibleSlots[index])
            insertions[lastSlot].add(id)
        }
        return buildList(visible.size + inserted.size) {
            for (slot in insertions.indices) {
                addAll(insertions[slot])
                if (slot < visible.size) add(visible[slot])
            }
        }
    }

    /** Follow selection identity; an active dismissal selects next, then previous. */
    fun selectAfterDismiss(before: List<UUID>, selected: UUID?, survivors: List<UUID>): UUID? {
        if (selected in survivors) return selected
        val at = before.indexOf(selected)
        return before.drop(at + 1).firstOrNull { it in survivors }
            ?: before.take(at.coerceAtLeast(0)).lastOrNull { it in survivors }
            ?: survivors.firstOrNull()
    }

    // --- Spec 6.2 per-tab Desktop Site mode (pure-JVM). ---
    //
    // The mode is a Boolean flag only (never a URL/UA string). Standard
    // per-tab overrides persist in Room; private mode stays RAM-only and is
    // rejected before any durable write. New sessions apply the tab mode (or
    // the global default when no override is recorded, e.g. legacy rows)
    // before `open(runtime)`; toggling rebuilds the session and reloads.

    /** Standard per-tab desktop overrides persist; private mode stays RAM-only. */
    fun shouldPersistDesktopSite(isPrivate: Boolean): Boolean = !isPrivate

    /**
     * Effective desktop mode: an explicit per-tab override wins, otherwise
     * the global default applies. Null means no recorded override (legacy or
     * unrestored path) so the default governs; existing non-null overrides
     * are never rewritten here.
     */
    fun resolveDesktopMode(tabDesktopSite: Boolean?, desktopDefault: Boolean): Boolean =
        tabDesktopSite ?: desktopDefault

    /**
     * Sorted restore order: pending entries reappear at saved relative
     * order (ascending original index), regardless of dismissal order.
     */
    fun sortedRestoreOrder(originalIndices: List<Int>): List<Int> =
        originalIndices.sorted()

    /**
     * Insertion index for one pending entry restored in sorted order:
     * the saved slot clamped to the growing list, so earlier restores shift
     * later ones without ever appending past the end.
     */
    fun restoreInsertionIndex(originalIndex: Int, currentSize: Int): Int =
        originalIndex.coerceIn(0, currentSize)

    /**
     * Insertion indices for a whole batch restored in sorted order.
     * [pendingOriginalIndices] are the saved slots (unsorted); the result
     * aligns with [sortedRestoreOrder] order.
     */
    fun computeRestoreIndices(pendingOriginalIndices: List<Int>, currentSize: Int): List<Int> {
        val sorted = pendingOriginalIndices.sorted()
        val out = ArrayList<Int>(sorted.size)
        var size = currentSize
        for (original in sorted) {
            val at = original.coerceIn(0, size)
            out.add(at)
            size += 1
        }
        return out
    }

    /**
     * Active selection on undo: a workspace that still has visible tabs keeps
     * its newer selection (identity preserved by the caller); an emptied
     * workspace selects the previously active restored tab (or the first
     * restored entry when unknown).
     */
    fun selectActiveOnUndo(
        currentActiveId: UUID?,
        hadVisibleBeforeUndo: Boolean,
        emptiedActiveId: UUID?,
        firstRestoredId: UUID?,
    ): UUID? = if (hadVisibleBeforeUndo) {
        currentActiveId
    } else {
        emptiedActiveId ?: firstRestoredId
    }

    companion object {
        const val MAX_RESIDENT_SESSIONS: Int = 3

        /** Single rolling Undo window: 4000 ms monotonic, reset per dismissal. */
        const val UNDO_WINDOW_MILLIS: Long = 4000L
    }

    // --- Cross-workspace move + shared-pin + inline retry (story 2.5, pure-JVM). ---
    //
    // Moves commit destination ownership plus safe metadata before source
    // retirement under the single [serialized] gate with generation fencing.
    // Only safe URL + domain label cross the boundary. Pins are structural
    // metadata on the original tab (no duplicate tab/session, no residency
    // exemption). Retry reloads the existing committed destination only.

    /** Pre-commit failure text; count-only, no browsing data. */
    fun moveFailedMessage(): String = "Tab could not be moved. Try again."

    /**
     * Commit gate: destination commits only with a safe URL, a live
     * (non-deleted) source under the current generation, and no privacy
     * violation. In-place conversion and same-workspace moves never commit.
     */
    fun shouldCommitMove(
        hasSafeUrl: Boolean,
        sameWorkspace: Boolean,
        sourceIsPrivate: Boolean,
        destIsPrivate: Boolean,
        sourceGeneration: Long,
        writeGeneration: Long,
        sourcePendingDelete: Boolean,
        destWorkspaceFenced: Boolean,
        sourceWorkspaceFenced: Boolean = false,
    ): Boolean {
        if (!hasSafeUrl) return false
        if (sameWorkspace) return false
        if (sourceIsPrivate && !destIsPrivate) return false
        if (sourcePendingDelete) return false
        if (sourceGeneration != writeGeneration) return false
        if (destWorkspaceFenced || sourceWorkspaceFenced) return false
        return true
    }

    /** Post-commit: the source is never recreated, even on nav failure. */
    fun shouldRecreateSourceAfterCommit(): Boolean = false

    /**
     * Batch partition: per-tab failures preserve their sources; cancel before
     * any commit changes nothing. Returns (committableCount, blockedCount).
     */
    fun partitionBatchMove(committable: Int, blocked: Int): Pair<Int, Int> =
        committable.coerceAtLeast(0) to blocked.coerceAtLeast(0)

    /** Count-only batch summary; never includes browsing data. */
    fun batchMoveSummary(succeeded: Int, failed: Int): String =
        com.flowlynx.browser.workspaces.WorkspaceManager.batchMoveSummary(succeeded, failed)

    /** Pin gate: standard tabs only, idempotent when already pinned. */
    fun shouldSetSharedPin(isPrivate: Boolean, alreadyPinned: Boolean): Boolean =
        !isPrivate && !alreadyPinned

    /** Unpin never closes or moves the original tab. */
    fun shouldCloseOriginalOnUnpin(): Boolean = false

    /** Shared visibility grants no residency exemption. */
    fun pinCountsTowardBound(): Boolean = false

    /** Duplicate must not inherit the shared-pin flag. */
    fun shouldInheritPinOnDuplicate(): Boolean = false

    /** Standard-to-private move removes shared access with source retirement. */
    fun shouldClearPinOnPrivateMove(isPrivateDestination: Boolean): Boolean =
        isPrivateDestination

    /**
     * Inline destination row state: `Will reload` while awaiting admission,
     * `Reloading` while active, `Couldn't load` on failure, else "".
     */
    fun destinationRowState(
        hasSession: Boolean,
        isReloading: Boolean,
        loadFailed: Boolean,
    ): String = when {
        loadFailed -> "Couldn't load"
        isReloading || hasSession -> "Reloading"
        else -> "Will reload"
    }

    /** Single in-flight retry: further taps while queued/in flight are ignored. */
    fun shouldAllowRetry(retryInFlight: Boolean, pendingDelete: Boolean, removed: Boolean): Boolean =
        !retryInFlight && !pendingDelete && !removed

    /** Stale retry work (generation drift or removed destination) is rejected. */
    fun isRetryStale(tabGeneration: Long, retryGeneration: Long, removed: Boolean): Boolean =
        removed || tabGeneration != retryGeneration
}
