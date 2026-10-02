package com.flowlynx.browser.storage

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

    fun observeWorkspaces(): Flow<List<WorkspaceEntity>> = dao.observeWorkspaces()

    /** Ordered standard workspaces for cold-start hydration (marker replay filters tabs). */
    suspend fun listWorkspacesOrdered(): List<WorkspaceEntity> =
        withContext(ioDispatcher) {
            writeGate.withLock { dao.listWorkspaces() }
        }

    fun observeTabs(workspaceId: String): Flow<List<TabEntity>> = dao.observeTabs(workspaceId)

    suspend fun saveWorkspace(workspace: WorkspaceEntity) = withContext(ioDispatcher) {
        writeGate.withLock { dao.upsertWorkspace(workspace) }
    }

    suspend fun saveTab(tab: TabEntity) = withContext(ioDispatcher) {
        writeGate.withLock { dao.upsertTab(tab) }
    }

    suspend fun saveWorkspaceSnapshot(
        workspaceId: String,
        name: String,
        emoji: String,
        theme: String,
        sortOrder: Int,
        tabs: List<TabSnapshot>,
        now: Long = System.currentTimeMillis(),
    ): List<String> = withContext(ioDispatcher) {
        writeGate.withLock {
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
            val markers = dao.listDeletionMarkers(workspaceId).map { it.id }.toSet()
            val rows = tabs.mapIndexedNotNull { index, snapshot ->
                val stableId = snapshot.stableId
                // Durable markers hide the tab: never resurrect a marked id.
                if (stableId != null && stableId in markers) return@mapIndexedNotNull null
                val reuseId = stableId ?: existing.values
                    .sortedBy { it.sortOrder }
                    .getOrNull(index)?.id
                val rowId = reuseId ?: UUID.randomUUID().toString()
                // If a legacy positional row collides with a marker, skip it.
                if (rowId in markers) return@mapIndexedNotNull null
                val prior = existing[rowId]
                TabEntity(
                    id = rowId,
                    workspaceId = workspaceId,
                    sortOrder = index,
                    safeUrl = snapshot.safeUrl,
                    domainLabel = snapshot.domainLabel,
                    createdAt = prior?.createdAt ?: now,
                    updatedAt = now,
                    lastAccessedAt = prior?.lastAccessedAt ?: now,
                )
            }
            dao.replaceTabs(workspaceId, rows)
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
                    theme = WorkspaceEntity.THEME_SYSTEM,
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

    suspend fun deleteTab(tabId: String) = withContext(ioDispatcher) {
        writeGate.withLock { dao.deleteTab(tabId) }
    }

    // --- Durable deletion/ownership markers ---

    /** Write the deletion marker before hiding/removing the tab row. */
    suspend fun markTabForDeletion(
        tabId: String,
        workspaceId: String,
        now: Long = System.currentTimeMillis(),
    ) = withContext(ioDispatcher) {
        writeGate.withLock {
            dao.upsertDeletionMarker(TabDeletionMarker(tabId, workspaceId, now))
        }
    }

    /** Remove the row first, then clear its marker on success only. */
    suspend fun removeDeletedTabRow(tabId: String) = withContext(ioDispatcher) {
        writeGate.withLock { dao.deleteTab(tabId) }
    }

    suspend fun clearDeletionMarker(tabId: String) = withContext(ioDispatcher) {
        writeGate.withLock { dao.deleteDeletionMarker(tabId) }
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
                dao.listTabs(workspaceId).filterNot { it.id in markers }
            }
        }
}
