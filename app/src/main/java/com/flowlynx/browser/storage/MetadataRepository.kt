package com.flowlynx.browser.storage

import com.flowlynx.browser.workspaces.WorkspaceManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

/** Safe fallback pair for one standard tab, derived via [SafeNavigationUrl]. */
data class TabSnapshot(
    val safeUrl: String,
    val domainLabel: String,
    /** Stable tab UUID; null means legacy positional input (tests/compat). */
    val stableId: String? = null,
    /** Shared-pin structural flag (story 2.5); never a URL or browsing state. */
    val sharedPinned: Boolean = false,
    /** Spec 6.2 per-tab Desktop Site mode (standard tabs only, never a URL/UA string). */
    val desktopSite: Boolean = false,
)

/**
 * Reactive structural-metadata store. All writes run on [ioDispatcher]
 * (off Main) serialized behind [writeGate] with a 50 ms budget target;
 * access timestamps are batched via [touchTabs] so backgrounding/suspension
 * costs one pass. Workspace deletes use coordinated cleanup
 * ([deleteWorkspace]), never raw cascade deletes.
 *
 * Snapshot writes prefer stable UUIDs ([TabSnapshot.stableId]); when absent
 * they fall back to positional reuse for legacy callers. Durable
 * deletion/ownership markers ([TabDeletionMarker]) are replayed before tabs
 * are exposed so interrupted closes never resurrect.
 */
class MetadataRepository(
    private val dao: BrowserDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    private val writeGate = Mutex()
    // Cleared durable markers must never authorize a delayed writer in this process.
    private val retiredTabIds = mutableSetOf<String>()
    @Volatile private var ownershipEpoch = 0L

    fun snapshotOwnershipEpoch(): Long = ownershipEpoch

    /** Private destinations are represented by null: no private identity reaches Room. */
    suspend fun commitTabMove(sourceId: String, sourceWorkspaceId: String,
                              destination: TabEntity?, now: Long = System.currentTimeMillis()): Boolean =
        withContext(ioDispatcher) {
            writeGate.withLock {
                if (sourceId in retiredTabIds || hasPurgeObligation(sourceWorkspaceId) ||
                    (destination != null && hasPurgeObligation(destination.workspaceId))) return@withLock false
                val row = destination?.let {
                    require(SafeNavigationUrl.produce(it.safeUrl) != null)
                    sanitized(it.copy(checkpointRevision = 0, checkpointSequence = 0))
                }
                val committed = dao.commitTabMove(sourceId, sourceWorkspaceId, row, now)
                if (committed) {
                    retiredTabIds.add(sourceId)
                    ownershipEpoch += 1
                }
                committed
            }
        }

    suspend fun listAllDeletionMarkers(): List<TabDeletionMarker> = withContext(ioDispatcher) {
        writeGate.withLock { dao.listAllDeletionMarkers() }
    }

    /** Durable writers never trust a caller-supplied URL/domain pair. */
    private fun sanitized(tab: TabEntity): TabEntity {
        val safe = SafeNavigationUrl.produce(tab.safeUrl).orEmpty()
        return tab.copy(safeUrl = safe, domainLabel = SafeNavigationUrl.domainLabel(safe))
    }

    /** Spec 6.3: shared DAO for the workspace-scoped [PermissionStore] (same database). */
    fun browserDao(): BrowserDao = dao

    fun observeWorkspaces(): Flow<List<WorkspaceEntity>> = dao.observeWorkspaces()

    /** Private IDs/labels/tabs never reach Room: true means reject before writeGate/DAO. */
    fun shouldRejectPrivateWrite(isPrivate: Boolean): Boolean =
        !WorkspaceManager.allowsPrivateDurableWrite(isPrivate)

    /** Ordered standard workspaces for cold-start hydration (marker replay filters tabs). */
    suspend fun listWorkspacesOrdered(): List<WorkspaceEntity> =
        withContext(ioDispatcher) {
            writeGate.withLock { dao.listWorkspaces() }
        }

    fun observeTabs(workspaceId: String): Flow<List<TabEntity>> = dao.observeTabs(workspaceId)

    suspend fun saveWorkspace(workspace: WorkspaceEntity, isPrivate: Boolean = false) = withContext(ioDispatcher) {
        if (shouldRejectPrivateWrite(isPrivate)) return@withContext
        writeGate.withLock { dao.upsertWorkspace(workspace) }
    }

    suspend fun saveTab(tab: TabEntity, isPrivate: Boolean = false) = withContext(ioDispatcher) {
        if (shouldRejectPrivateWrite(isPrivate)) return@withContext
        writeGate.withLock {
            if (tab.id in retiredTabIds || dao.getDeletionMarker(tab.id) != null || hasPurgeObligation(tab.workspaceId)) return@withLock
            val prior = dao.getTab(tab.id)?.takeIf { it.workspaceId == tab.workspaceId }
            val row = if (prior != null) tab.copy(checkpointRevision = prior.checkpointRevision,
                checkpointSequence = prior.checkpointSequence) else tab.copy(checkpointRevision = 0, checkpointSequence = 0)
            dao.upsertTab(sanitized(row))
        }
    }

    /** A committed same-path document change retires the old encrypted destination.
     * No query or query hash crosses this boundary; sequence remains monotonic.
     */
    suspend fun invalidateCheckpointForNavigation(tabId: String, workspaceId: String): Boolean =
        withContext(ioDispatcher) {
            writeGate.withLock {
                val row = dao.getTab(tabId) ?: return@withLock false
                if (row.workspaceId != workspaceId || tabId in retiredTabIds ||
                    dao.getDeletionMarker(tabId) != null ||
                    dao.getWorkspaceMarker(workspaceId) != null || hasPurgeObligation(workspaceId)) return@withLock false
                dao.upsertTab(row.copy(checkpointRevision = 0))
                true
            }
        }

    /** Reserve each attempt durably so a failed ciphertext can never be replayed as a later commit. */
    suspend fun reserveCheckpointRevision(tabId: String, workspaceId: String, expected: Long): Long? =
        withContext(ioDispatcher) {
            writeGate.withLock {
                val row = dao.getTab(tabId) ?: return@withLock null
                if (row.workspaceId != workspaceId || row.checkpointRevision != expected ||
                    dao.getDeletionMarker(tabId) != null || dao.getPendingDismiss(tabId) != null ||
                    dao.getWorkspaceMarker(workspaceId) != null || hasPurgeObligation(workspaceId)) return@withLock null
                if (maxOf(row.checkpointSequence, row.checkpointRevision) == Long.MAX_VALUE) return@withLock null
                val next = maxOf(row.checkpointSequence, row.checkpointRevision) + 1
                dao.upsertTab(row.copy(checkpointSequence = next))
                next
            }
        }

    /** Authority moves only after flushed ciphertext exists, and only for the surviving owner. */
    suspend fun publishCheckpointRevision(tabId: String, workspaceId: String, expected: Long,
                                         revision: Long): Boolean = withContext(ioDispatcher) {
        writeGate.withLock {
            val row = dao.getTab(tabId) ?: return@withLock false
            if (row.workspaceId != workspaceId || row.checkpointRevision != expected ||
                row.checkpointSequence != revision || revision <= expected ||
                dao.getDeletionMarker(tabId) != null || dao.getPendingDismiss(tabId) != null ||
                dao.getWorkspaceMarker(workspaceId) != null || hasPurgeObligation(workspaceId)) return@withLock false
            dao.upsertTab(row.copy(checkpointRevision = revision))
            true
        }
    }

    /**
     * Shared-pin flag write (story 2.5): read-modify-write of the structural
     * flag only; private ids are rejected before the gate and never written.
     */
    suspend fun setTabSharedPinned(
        tabId: String,
        pinned: Boolean,
        isPrivate: Boolean = false,
    ) = withContext(ioDispatcher) {
        if (shouldRejectPrivateWrite(isPrivate)) return@withContext
        writeGate.withLock {
            val prior = try {
                dao.getTab(tabId)
            } catch (_: Exception) {
                null
            } ?: return@withLock
            if (prior.sharedPinned == pinned) return@withLock
            dao.upsertTab(sanitized(prior.copy(sharedPinned = pinned)))
        }
    }

    /**
     * Spec 6.2 per-tab Desktop Site write: read-modify-write of the mode
     * flag only; private ids are rejected before the gate and never written.
     */
    suspend fun setTabDesktopSite(
        tabId: String,
        enabled: Boolean,
        isPrivate: Boolean = false,
    ) = withContext(ioDispatcher) {
        if (shouldRejectPrivateWrite(isPrivate)) return@withContext
        writeGate.withLock {
            val prior = try {
                dao.getTab(tabId)
            } catch (_: Exception) {
                null
            } ?: return@withLock
            if (prior.desktopSite == enabled) return@withLock
            dao.upsertTab(sanitized(prior.copy(desktopSite = enabled)))
        }
    }

    suspend fun saveWorkspaceSnapshot(
        workspaceId: String,
        name: String,
        emoji: String,
        theme: String,
        sortOrder: Int,
        tabs: List<TabSnapshot>,
        now: Long = System.currentTimeMillis(),
        isPrivate: Boolean = false,
        expectedOwnershipEpoch: Long = snapshotOwnershipEpoch(),
    ): List<String> = withContext(ioDispatcher) {
        // RAM-only gate: private workspaces never reach Room before writeGate/DAO.
        if (shouldRejectPrivateWrite(isPrivate)) return@withContext emptyList()
        writeGate.withLock {
            // Reject the whole stale snapshot, including omissions of new destinations.
            if (expectedOwnershipEpoch != ownershipEpoch || hasPurgeObligation(workspaceId)) return@withLock emptyList()
            // Holds are authoritative. A failed read must abort before any replacement
            // can erase hidden Undo rows or their committed checkpoint authority.
            val pending = dao.listAllPendingDismisses().filter { it.workspaceId == workspaceId }
                .map { it.id }.toSet()
            dao.upsertWorkspace(
                WorkspaceEntity(
                    id = workspaceId,
                    name = name,
                    emoji = emoji,
                    theme = theme,
                    sortOrder = sortOrder,
                    createdAt = dao.getWorkspace(workspaceId)?.createdAt ?: now,
                    updatedAt = now,
                ),
            )
            val existing = dao.listTabs(workspaceId).associateBy { it.id }
            val markers = dao.listDeletionMarkers(workspaceId).map { it.id }.toSet() + retiredTabIds
            val rows = tabs.mapIndexedNotNull { index, snapshot ->
                val stableId = snapshot.stableId
                // Durable markers hide the tab: never resurrect a marked id.
                if (stableId != null && stableId in markers) return@mapIndexedNotNull null
                // Pending-dismiss holds are hidden but retained: a stale
                // snapshot must not resurrect them; their rows stay via
                // [pendingExisting] below until undo clears or commit deletes.
                if (stableId != null && stableId in pending) return@mapIndexedNotNull null
                val reuseId = stableId ?: existing.values
                    .sortedBy { it.sortOrder }
                    .getOrNull(index)?.id
                val rowId = reuseId ?: UUID.randomUUID().toString()
                // If a legacy positional row collides with a marker, skip it.
                if (rowId in markers) return@mapIndexedNotNull null
                if (rowId in pending) return@mapIndexedNotNull null
                val prior = existing[rowId]
                // Shared-pin flag (story 2.5): stable-id snapshots are
                // authoritative (caller passes current in-memory flag);
                // legacy positional rows preserve the prior flag so a
                // pin is never clobbered by an unlabeled rewrite.
                val nextPinned = if (snapshot.stableId != null) {
                    snapshot.sharedPinned
                } else {
                    prior?.sharedPinned ?: false
                }
                // Spec 6.2 per-tab Desktop Site mode: same authority rule as
                // the pin (stable-id snapshots authoritative, legacy rows
                // preserve the prior flag so a toggle is never clobbered).
                val nextDesktop = if (snapshot.stableId != null) {
                    snapshot.desktopSite
                } else {
                    prior?.desktopSite ?: false
                }
                val safe = SafeNavigationUrl.produce(snapshot.safeUrl).orEmpty()
                TabEntity(
                    id = rowId,
                    workspaceId = workspaceId,
                    sortOrder = index,
                    safeUrl = safe,
                    domainLabel = SafeNavigationUrl.domainLabel(safe),
                    createdAt = prior?.createdAt ?: now,
                    updatedAt = now,
                    lastAccessedAt = prior?.lastAccessedAt ?: now,
                    sharedPinned = nextPinned,
                    desktopSite = nextDesktop,
                    checkpointRevision = prior?.checkpointRevision ?: 0L,
                    checkpointSequence = prior?.checkpointSequence ?: 0L,
                )
            }
            // Retain pending-dismiss rows (hidden, still undoable) alongside
            // visible rows; they are removed only on commit/startup replay.
            val pendingExisting = existing.filterKeys { it in pending }.values.map(::sanitized)
            val allRows = rows + pendingExisting
            if (allRows.isEmpty()) {
                // No visible rows and no pending holds: safe to clear.
                dao.replaceTabs(workspaceId, emptyList())
            } else if (pendingExisting.isEmpty()) {
                dao.replaceTabs(workspaceId, rows)
            } else {
                val keepIds = allRows.map { it.id }
                dao.deleteTabsExcept(workspaceId, keepIds)
                dao.upsertTabs(allRows)
            }
            // Ensure tombstoned rows not in the new snapshot stay deleted.
            val rowIds = rows.map { it.id }
            if (markers.isNotEmpty()) {
                val stale = dao.listTabs(workspaceId).filter { it.id in markers }
                stale.forEach { dao.deleteTab(it.id) }
            }
            rowIds
        }
    }

    suspend fun seedDefaultWorkspace(
        workspaceId: String?,
        name: String,
        emoji: String,
        theme: String = WorkspaceEntity.THEME_SYSTEM,
        now: Long = System.currentTimeMillis(),
    ): String = withContext(ioDispatcher) {
        writeGate.withLock {
            val existing = dao.listWorkspaces()
            if (existing.isNotEmpty()) return@withLock existing.first().id
            val id = workspaceId ?: UUID.randomUUID().toString()
            dao.upsertWorkspace(
                WorkspaceEntity(
                    id = id,
                    name = name,
                    emoji = emoji,
                    theme = WorkspaceManager.sanitizeTheme(theme),
                    sortOrder = 0,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
            id
        }
    }

    suspend fun touchTabs(tabIds: List<String>, accessedAt: Long = System.currentTimeMillis()) =
        withContext(ioDispatcher) {
            if (tabIds.isEmpty()) return@withContext
            writeGate.withLock { dao.updateLastAccessedBulk(tabIds, accessedAt) }
        }

    suspend fun deleteWorkspace(workspaceId: String) = withContext(ioDispatcher) {
        writeGate.withLock { dao.deleteWorkspaceCoordinated(workspaceId) }
    }

    /**
     * Guarded rename: order-stable metadata update preserving sort order
     * and creation time. Callers validate via `WorkspaceManager`
     * before invoking; blank/oversized input is rejected here too.
     * A null theme preserves the saved palette; a non-null theme must be
     * `system` or `#RRGGBB` and pass validation or the write is rejected.
     */
    suspend fun renameWorkspace(
        workspaceId: String,
        name: String,
        emoji: String,
        theme: String? = null,
        now: Long = System.currentTimeMillis(),
    ): Boolean = withContext(ioDispatcher) {
        val trimmedName = name.trim()
        val trimmedEmoji = emoji.trim()
        if (trimmedName.isEmpty() || trimmedName.length > 50) return@withContext false
        if (WorkspaceManager.validateEmoji(trimmedEmoji) != null) return@withContext false
        val nextTheme: String? = theme?.let {
            if (WorkspaceManager.validateTheme(it) != null) return@withContext false
            val sanitized = WorkspaceManager.sanitizeTheme(it)
            if (!com.flowlynx.browser.workspaces.WorkspaceTheme.isSystemTheme(sanitized)) {
                val lightOk = com.flowlynx.browser.workspaces.WorkspaceTheme.passesGate(sanitized, false)
                val darkOk = com.flowlynx.browser.workspaces.WorkspaceTheme.passesGate(sanitized, true)
                if (!lightOk || !darkOk) return@withContext false
            }
            sanitized
        }
        writeGate.withLock {
            val prior = dao.getWorkspace(workspaceId) ?: return@withLock false
            dao.upsertWorkspace(
                prior.copy(
                    name = trimmedName,
                    emoji = trimmedEmoji,
                    theme = nextTheme ?: prior.theme,
                    updatedAt = now,
                ),
            )
            true
        }
    }

    /**
     * Stable reorder: rewrites `sortOrder` for the given ids in order.
     * Unknown ids are ignored; workspaces not listed keep their relative
     * order after the listed ones.
     */
    suspend fun reorderWorkspaces(orderedIds: List<String>) = withContext(ioDispatcher) {
        writeGate.withLock {
            val existing = dao.listWorkspaces().associateBy { it.id }
            val now = System.currentTimeMillis()
            val listed = orderedIds.distinct().filter { it in existing }
            val unlisted = existing.values
                .filterNot { it.id in listed.toSet() }
                .sortedBy { it.sortOrder }
            val finalOrder = listed + unlisted.map { it.id }
            finalOrder.forEachIndexed { index, id ->
                val prior = existing[id] ?: return@forEachIndexed
                if (prior.sortOrder != index) {
                    dao.upsertWorkspace(prior.copy(sortOrder = index, updatedAt = now))
                }
            }
        }
    }

    /** Explicit pending-dismiss cleanup for a deleted workspace (1.8 B9/E3 orphan). */
    suspend fun deletePendingDismissesForWorkspace(workspaceId: String) =
        withContext(ioDispatcher) {
            writeGate.withLock { dao.deletePendingDismissesForWorkspace(workspaceId) }
        }

    suspend fun deleteTab(tabId: String) = withContext(ioDispatcher) {
        writeGate.withLock { dao.deleteTab(tabId) }
    }

    // --- Durable workspace deletion tombstones ---

    /** Write the workspace tombstone before hiding/removing its rows. */
    suspend fun markWorkspaceForDeletion(
        workspaceId: String,
        now: Long = System.currentTimeMillis(),
        isPrivate: Boolean = false,
    ) = withContext(ioDispatcher) {
        // No durable tombstone/marker file for private IDs.
        if (shouldRejectPrivateWrite(isPrivate)) return@withContext
        writeGate.withLock {
            // Preserve retry attempts across re-marks so repeated deletes
            // do not reset the hidden retry counter.
            val priorAttempts = try {
                dao.getWorkspaceMarker(workspaceId)?.attempts
            } catch (_: Exception) {
                null
            }
            dao.upsertWorkspaceMarker(
                WorkspaceDeletionMarker(workspaceId, now, attempts = priorAttempts ?: 0),
            )
        }
    }

    suspend fun clearWorkspaceMarker(workspaceId: String) = withContext(ioDispatcher) {
        writeGate.withLock { dao.deleteWorkspaceMarker(workspaceId) }
    }

    suspend fun bumpWorkspaceMarkerAttempts(workspaceId: String) = withContext(ioDispatcher) {
        writeGate.withLock { dao.bumpWorkspaceMarkerAttempts(workspaceId) }
    }

    suspend fun pendingWorkspaceDeletionIds(): Set<String> =
        withContext(ioDispatcher) {
            dao.listWorkspaceMarkers().map { it.id }.toSet()
        }

    /**
     * Replay-before-expose for workspace tombstones: any workspace whose id
     * is marked has its tabs, pending holds, and tab markers removed with
     * its row, then stays hidden via the returned id set until
     * [clearWorkspaceMarker] succeeds. Never resurrects deleted rows.
     */
    suspend fun replayWorkspaceMarkers(): Set<String> =
        withContext(ioDispatcher) {
            writeGate.withLock {
                val markers = dao.listWorkspaceMarkers().map { it.id }.toSet()
                if (markers.isEmpty()) return@withLock emptySet()
                // Only confirmed deletions (row verifiably gone) are
                // reported hidden; failed row deletes stay out so the next
                // replay retries them instead of hiding live rows.
                val confirmed = LinkedHashSet<String>()
                for (workspaceId in markers) {
                    try {
                        dao.deleteTabsForWorkspace(workspaceId)
                    } catch (_: Exception) {
                    }
                    try {
                        dao.deletePendingDismissesForWorkspace(workspaceId)
                    } catch (_: Exception) {
                    }
                    try {
                        dao.deleteMarkersForWorkspace(workspaceId)
                    } catch (_: Exception) {
                    }
                    try {
                        dao.deleteWorkspaceRow(workspaceId)
                    } catch (_: Exception) {
                    }
                    val gone = try {
                        dao.getWorkspace(workspaceId) == null
                    } catch (_: Exception) {
                        false
                    }
                    if (gone) confirmed.add(workspaceId)
                }
                confirmed
            }
        }

    // --- Durable deletion/ownership markers ---

    /** Write the deletion marker before hiding/removing the tab row. */
    suspend fun markTabForDeletion(
        tabId: String,
        workspaceId: String,
        now: Long = System.currentTimeMillis(),
        isPrivate: Boolean = false,
    ) = withContext(ioDispatcher) {
        if (shouldRejectPrivateWrite(isPrivate)) return@withContext
        writeGate.withLock {
            dao.upsertDeletionMarker(TabDeletionMarker(tabId, workspaceId, now))
        }
    }

    /** Remove the row first, then clear its marker on success only. */
    suspend fun removeDeletedTabRow(tabId: String) = withContext(ioDispatcher) {
        writeGate.withLock { dao.deleteTab(tabId) }
    }

    suspend fun clearDeletionMarker(tabId: String) = withContext(ioDispatcher) {
        writeGate.withLock {
            retiredTabIds.add(tabId)
            dao.deleteDeletionMarker(tabId)
        }
    }

    suspend fun bumpMarkerAttempts(tabId: String) = withContext(ioDispatcher) {
        writeGate.withLock { dao.bumpMarkerAttempts(tabId) }
    }

    suspend fun pendingDeletionIds(workspaceId: String): Set<String> =
        withContext(ioDispatcher) {
            dao.listDeletionMarkers(workspaceId).map { it.id }.toSet()
        }

    /**
     * Replay-before-expose: marker ids hidden before tabs are shown; any
     * tombstoned row still present is deleted (hidden retryable tombstone
     * stays until cleanup succeeds, then [clearDeletionMarker]).
     */
    suspend fun replayDeletionMarkers(workspaceId: String): Set<String> =
        withContext(ioDispatcher) {
            writeGate.withLock {
                val markers = dao.listDeletionMarkers(workspaceId).map { it.id }.toSet()
                if (markers.isEmpty()) return@withLock emptySet()
                val rows = dao.listTabs(workspaceId)
                rows.filter { it.id in markers }.forEach { dao.deleteTab(it.id) }
                markers
            }
        }

    /** Visible rows only: tombstoned ids excluded, ordered stably. */
    suspend fun listVisibleTabs(workspaceId: String): List<TabEntity> =
        withContext(ioDispatcher) {
            writeGate.withLock {
                val markers = dao.listDeletionMarkers(workspaceId).map { it.id }.toSet()
                val pending = try {
                    dao.listPendingDismisses(workspaceId).map { it.id }.toSet()
                } catch (_: Exception) {
                    emptySet()
                }
                dao.listTabs(workspaceId).filterNot { it.id in markers || it.id in pending }
            }
        }

    // --- Durable pending-dismiss markers (rolling Undo batch) ---
    // Standard tabs only; private pending state stays RAM-only and never
    // reaches this table. No URLs/titles/browsing data, only stable IDs.

    /** Write the pending-dismiss hold before hiding the tab. */
    suspend fun markTabPendingDismiss(
        tabId: String,
        workspaceId: String,
        originalIndex: Int = -1,
        now: Long = System.currentTimeMillis(),
        isPrivate: Boolean = false,
    ) = withContext(ioDispatcher) {
        if (shouldRejectPrivateWrite(isPrivate)) return@withContext
        writeGate.withLock {
            dao.upsertPendingDismiss(TabPendingDismiss(tabId, workspaceId, now, originalIndex))
        }
    }

    suspend fun clearPendingDismiss(tabId: String) = withContext(ioDispatcher) {
        writeGate.withLock { dao.deletePendingDismiss(tabId) }
    }

    suspend fun clearPendingDismisses(tabIds: Collection<String>) = withContext(ioDispatcher) {
        writeGate.withLock { tabIds.forEach { dao.deletePendingDismiss(it) } }
    }

    suspend fun bumpPendingDismissAttempts(tabId: String) = withContext(ioDispatcher) {
        writeGate.withLock { dao.bumpPendingDismissAttempts(tabId) }
    }

    suspend fun pendingDismissIds(workspaceId: String): Set<String> =
        withContext(ioDispatcher) {
            try {
                dao.listPendingDismisses(workspaceId).map { it.id }.toSet()
            } catch (_: Exception) {
                emptySet()
            }
        }

    suspend fun listAllPendingDismisses(): List<TabPendingDismiss> =
        withContext(ioDispatcher) {
            try {
                writeGate.withLock { dao.listAllPendingDismisses() }
            } catch (_: Exception) {
                emptyList()
            }
        }

    /**
     * Replay-before-expose for pending holds: returns pending ids so the
     * caller commits their cleanup (files, rows) before tabs are shown.
     * Rows stay hidden via [listVisibleTabs] until the commit deletes them.
     */
    suspend fun replayPendingDismisses(workspaceId: String): List<TabPendingDismiss> =
        withContext(ioDispatcher) {
            writeGate.withLock {
                try {
                    dao.listPendingDismisses(workspaceId).sortedBy { it.originalIndex }
                } catch (_: Exception) {
                    emptyList()
                }
            }
        }

    // --- Spec 6.4 durable purge markers + history URL clearing ---
    //
    // Purge preserves `workspaces` rows and settings keys: history cleanup
    // blanks safe-URL fallbacks (never deletes rows), site-data cleanup
    // drops permission overrides, and markers replay before tabs are
    // exposed so an interrupted purge cannot resurrect removed state.
    // Private scopes never reach these writers (RAM-only).

    /** Write the purge marker before durable cleanup runs. */
    suspend fun markBrowsingDataPurge(
        scopeKey: String,
        categoriesBits: Int,
        now: Long = System.currentTimeMillis(),
        isPrivate: Boolean = false,
    ) = withContext(ioDispatcher) {
        if (shouldRejectPrivateWrite(isPrivate)) return@withContext
        writeGate.withLock {
            val prior = dao.getPurgeMarker(scopeKey)
            val marker = BrowsingDataPurgeMarker(scopeKey, categoriesBits or (prior?.categories ?: 0),
                prior?.createdAt ?: now, attempts = prior?.attempts ?: 0)
            dao.upsertPurgeMarker(marker)
            ownershipEpoch += 1

        }
    }

    /** Completed global categories also settle only the covered bits of older scoped obligations. */
    internal suspend fun completeBrowsingDataPurge(scopeKey: String, completedBits: Int): List<BrowsingDataPurgeMarker> =
        withContext(ioDispatcher) {
            writeGate.withLock {
                for (marker in dao.listPurgeMarkers().sortedBy { if (it.id == BrowsingDataPurge.ALL_SCOPE_KEY) 1 else 0 }) {
                    if (scopeKey != BrowsingDataPurge.ALL_SCOPE_KEY && marker.id != scopeKey) continue
                    val remaining = marker.categories and completedBits.inv()
                    if (remaining == 0) dao.deletePurgeMarker(marker.id)
                    else if (remaining != marker.categories) dao.upsertPurgeMarker(marker.copy(categories = remaining))
                }
                dao.listPurgeMarkers()
            }
        }

    suspend fun clearBrowsingDataPurgeMarker(scopeKey: String) = withContext(ioDispatcher) {
        writeGate.withLock { dao.deletePurgeMarker(scopeKey) }
    }

    suspend fun bumpBrowsingDataPurgeMarkerAttempts(scopeKey: String) = withContext(ioDispatcher) {
        writeGate.withLock { dao.bumpPurgeMarkerAttempts(scopeKey) }
    }

    suspend fun listBrowsingDataPurgeMarkers(): List<BrowsingDataPurgeMarker> =
        withContext(ioDispatcher) {
            writeGate.withLock { dao.listPurgeMarkers() }
        }

    private suspend fun hasPurgeObligation(workspaceId: String): Boolean =
        dao.getPurgeMarker(workspaceId) != null || dao.getPurgeMarker(BrowsingDataPurge.ALL_SCOPE_KEY) != null

    /** Strict structural union includes rows hidden by Undo and retired move/close owners. */
    suspend fun purgeInventory(scopeKey: String): Set<BrowsingDataPurge.PurgeRow> = withContext(ioDispatcher) {
        writeGate.withLock {
            val ids = if (scopeKey == BrowsingDataPurge.ALL_SCOPE_KEY) dao.listWorkspaces().map { it.id }
                else listOf(scopeKey)
            buildSet {
                ids.forEach { workspace -> dao.listTabs(workspace).forEach { add(BrowsingDataPurge.PurgeRow(workspace, it.id)) } }
                dao.listAllPendingDismisses().filter { scopeKey == BrowsingDataPurge.ALL_SCOPE_KEY || it.workspaceId == scopeKey }
                    .forEach { add(BrowsingDataPurge.PurgeRow(it.workspaceId, it.id)) }
                dao.listAllDeletionMarkers().filter { scopeKey == BrowsingDataPurge.ALL_SCOPE_KEY || it.workspaceId == scopeKey }
                    .forEach { add(BrowsingDataPurge.PurgeRow(it.workspaceId, it.id)) }
            }
        }
    }

    /**
     * Blank safe-URL fallbacks for one purge scope. Rows are preserved;
     * only history URLs go. Private scopes never reach here.
     */
    suspend fun clearPurgeHistoryUrls(scopeKey: String, isPrivate: Boolean = false) =
        withContext(ioDispatcher) {
            if (shouldRejectPrivateWrite(isPrivate)) return@withContext
            writeGate.withLock {
                if (scopeKey == BrowsingDataPurge.ALL_SCOPE_KEY) {
                    dao.clearHistoryUrlsForAll()
                    dao.deleteAllGlobalHistory()
                } else {
                    dao.clearHistoryUrlsForWorkspace(scopeKey)
                    dao.deleteGlobalHistoryForWorkspace(scopeKey)
                }
            }
        }

    // --- v1.5.1 Privacy-Safe Global Browsing History (standard workspaces only). ---

    suspend fun recordGlobalHistoryVisit(
        rawUrl: String?,
        rawTitle: String?,
        isPrivateWorkspace: Boolean,
        isPrivateTab: Boolean,
        workspaceId: String?,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Boolean = withContext(ioDispatcher) {
        if (shouldRejectPrivateWrite(isPrivateWorkspace || isPrivateTab)) return@withContext false
        val visit = com.flowlynx.browser.history.GlobalHistoryPolicy.prepareVisit(
            rawUrl = rawUrl,
            rawTitle = rawTitle,
            isPrivateWorkspace = isPrivateWorkspace,
            isPrivateTab = isPrivateTab,
            workspaceId = workspaceId,
            nowEpochMs = nowEpochMs,
        ) ?: return@withContext false
        writeGate.withLock {
            if (visit.workspaceId != null && hasPurgeObligation(visit.workspaceId)) {
                return@withLock false
            }
            val latest = dao.getLatestGlobalHistoryEntry()?.let {
                com.flowlynx.browser.history.GlobalHistoryPolicy.GlobalHistoryItem(
                    id = it.id,
                    sanitizedUrl = it.sanitizedUrl,
                    host = it.host,
                    title = it.title,
                    visitedAtEpochMs = it.visitedAtEpochMs,
                    workspaceId = it.workspaceId,
                )
            }
            val shouldDedupe = com.flowlynx.browser.history.GlobalHistoryPolicy.shouldDeduplicate(
                latestExisting = latest,
                incomingSanitizedUrl = visit.sanitizedUrl,
                incomingEpochMs = visit.visitedAtEpochMs,
            )
            if (shouldDedupe && latest != null) {
                val mergedTitle = if (visit.title == visit.host && latest.title.isNotBlank()) {
                    latest.title
                } else {
                    visit.title
                }
                dao.upsertGlobalHistoryEntry(
                    BrowsingHistoryEntity(
                        id = latest.id,
                        sanitizedUrl = visit.sanitizedUrl,
                        host = visit.host,
                        title = mergedTitle,
                        visitedAtEpochMs = visit.visitedAtEpochMs,
                        workspaceId = visit.workspaceId ?: latest.workspaceId,
                    ),
                )
            } else {
                dao.upsertGlobalHistoryEntry(
                    BrowsingHistoryEntity(
                        id = UUID.randomUUID().toString(),
                        sanitizedUrl = visit.sanitizedUrl,
                        host = visit.host,
                        title = visit.title,
                        visitedAtEpochMs = visit.visitedAtEpochMs,
                        workspaceId = visit.workspaceId,
                    ),
                )
                val overflow = com.flowlynx.browser.history.GlobalHistoryPolicy.overflowCount(
                    currentCount = dao.countGlobalHistory(),
                )
                if (overflow > 0) {
                    dao.pruneOldestGlobalHistory(overflow)
                }
            }
            true
        }
    }

    suspend fun updateGlobalHistoryTitle(
        rawUrl: String?,
        rawTitle: String?,
        isPrivateWorkspace: Boolean,
        isPrivateTab: Boolean,
    ): Boolean = withContext(ioDispatcher) {
        if (shouldRejectPrivateWrite(isPrivateWorkspace || isPrivateTab)) return@withContext false
        if (com.flowlynx.browser.history.GlobalHistoryPolicy.isSearchEngineResultsUrl(rawUrl)) return@withContext false
        val sanitizedUrl = SafeNavigationUrl.produce(rawUrl) ?: return@withContext false
        val host = SafeNavigationUrl.domainLabel(sanitizedUrl)
        if (host.isBlank()) return@withContext false
        if (com.flowlynx.browser.history.GlobalHistoryPolicy.isSearchEngineResultsTitle(rawTitle, host)) {
            return@withContext false
        }
        val cleanTitle = com.flowlynx.browser.history.GlobalHistoryPolicy.sanitizeTitle(rawTitle, host)
        if (cleanTitle == host) return@withContext false
        writeGate.withLock {
            val latest = dao.getLatestGlobalHistoryForUrl(sanitizedUrl) ?: return@withLock false
            if (latest.title == cleanTitle) return@withLock false
            dao.upsertGlobalHistoryEntry(latest.copy(title = cleanTitle))
            true
        }
    }

    suspend fun listGlobalHistory(
        limit: Int = com.flowlynx.browser.history.GlobalHistoryPolicy.MAX_ENTRIES,
    ): List<com.flowlynx.browser.history.GlobalHistoryPolicy.GlobalHistoryItem> =
        withContext(ioDispatcher) {
            writeGate.withLock {
                dao.listGlobalHistory(limit).map {
                    com.flowlynx.browser.history.GlobalHistoryPolicy.GlobalHistoryItem(
                        id = it.id,
                        sanitizedUrl = it.sanitizedUrl,
                        host = it.host,
                        title = it.title,
                        visitedAtEpochMs = it.visitedAtEpochMs,
                        workspaceId = it.workspaceId,
                    )
                }
            }
        }

    suspend fun deleteGlobalHistoryEntry(id: String) = withContext(ioDispatcher) {
        writeGate.withLock { dao.deleteGlobalHistoryEntry(id) }
    }

    suspend fun clearGlobalHistory(scopeKey: String, isPrivate: Boolean = false) =
        withContext(ioDispatcher) {
            if (shouldRejectPrivateWrite(isPrivate)) return@withContext
            writeGate.withLock {
                if (scopeKey == BrowsingDataPurge.ALL_SCOPE_KEY) {
                    dao.deleteAllGlobalHistory()
                } else {
                    dao.deleteGlobalHistoryForWorkspace(scopeKey)
                }
            }
        }

    // --- v1.5.1 Download Manager (standard workspaces only; private stays RAM-only). ---

    suspend fun saveDownloadEntry(
        entry: DownloadEntryEntity,
        isPrivate: Boolean = false,
    ): Boolean = withContext(ioDispatcher) {
        if (shouldRejectPrivateWrite(isPrivate)) return@withContext false
        if (!com.flowlynx.browser.downloads.DownloadManagerPolicy.allowsDurablePersistence(isPrivate)) {
            return@withContext false
        }
        writeGate.withLock {
            dao.upsertDownloadEntry(entry)
            val overflow = (dao.countDownloadEntries() - com.flowlynx.browser.downloads.DownloadManagerPolicy.MAX_STORED_DOWNLOADS)
                .coerceAtLeast(0)
            if (overflow > 0) {
                dao.pruneOldestDownloadEntries(overflow)
            }
            true
        }
    }

    suspend fun listDownloadEntries(
        limit: Int = com.flowlynx.browser.downloads.DownloadManagerPolicy.MAX_STORED_DOWNLOADS,
    ): List<DownloadEntryEntity> = withContext(ioDispatcher) {
        writeGate.withLock { dao.listDownloadEntries(limit) }
    }

    suspend fun deleteDownloadEntry(id: String) = withContext(ioDispatcher) {
        writeGate.withLock { dao.deleteDownloadEntry(id) }
    }

    suspend fun clearCompletedDownloadEntries() = withContext(ioDispatcher) {
        writeGate.withLock { dao.deleteCompletedDownloadEntries() }
    }
}
