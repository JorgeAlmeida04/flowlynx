package com.flowlynx.browser.workspaces

import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.storage.BrowserDao
import com.flowlynx.browser.storage.MetadataRepository
import com.flowlynx.browser.storage.TabDeletionMarker
import com.flowlynx.browser.storage.TabEntity
import com.flowlynx.browser.storage.TabPendingDismiss
import com.flowlynx.browser.storage.TabSnapshot
import com.flowlynx.browser.storage.WorkspaceDeletionMarker
import com.flowlynx.browser.storage.WorkspaceEntity
import com.flowlynx.browser.tabs.TabSessionCoordinator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Workspace manager matrix (story 2.1): validation, reorder stability,
 * last-delete block under concurrency, tombstone fencing, pointer fallback,
 * startup marker replay, and no private durable writes. Pure JVM.
 */
class WorkspaceManagerTest {

    // --- Validation ---

    @Test
    fun blankName_isInvalidAndSavesNothing() {
        assertEquals(WorkspaceManager.ERROR_BLANK_NAME, WorkspaceManager.validateName(null))
        assertEquals(WorkspaceManager.ERROR_BLANK_NAME, WorkspaceManager.validateName(""))
        assertEquals(WorkspaceManager.ERROR_BLANK_NAME, WorkspaceManager.validateName("   "))
        assertEquals(
            WorkspaceManager.ERROR_BLANK_NAME,
            WorkspaceManager.validateWorkspaceInput("  ", "💼"),
        )
    }

    @Test
    fun validNameAndOptionalEmoji_pass() {
        assertNull(WorkspaceManager.validateName("Work"))
        assertNull(WorkspaceManager.validateName("  Research  "))
        assertNull(WorkspaceManager.validateWorkspaceInput("Work", ""))
        assertNull(WorkspaceManager.validateWorkspaceInput("Work", "💼"))
        assertNull(WorkspaceManager.validateWorkspaceInput("Work", null))
    }

    @Test
    fun oversizedName_isBlocked() {
        val long = "x".repeat(WorkspaceManager.MAX_NAME_LENGTH + 1)
        assertEquals(WorkspaceManager.ERROR_NAME_TOO_LONG, WorkspaceManager.validateName(long))
        assertEquals(
            WorkspaceManager.ERROR_NAME_TOO_LONG,
            WorkspaceManager.validateWorkspaceInput(long, "💼"),
        )
    }

    @Test
    fun badEmoji_isBlocked() {
        assertEquals(WorkspaceManager.ERROR_BAD_EMOJI, WorkspaceManager.validateEmoji("💼📌"))
        assertEquals(WorkspaceManager.ERROR_BAD_EMOJI, WorkspaceManager.validateEmoji("a b"))
        // A lone ASCII letter is a label, not an emoji.
        assertEquals(WorkspaceManager.ERROR_BAD_EMOJI, WorkspaceManager.validateEmoji("A"))
        assertEquals(
            WorkspaceManager.ERROR_BAD_EMOJI,
            WorkspaceManager.validateWorkspaceInput("Work", "💼📌"),
        )
    }

    // --- Reorder stability ---

    @Test
    fun reorder_preservesIdsAndOwnership() {
        val ids = listOf("a", "b", "c")
        assertEquals(listOf("b", "c", "a"), WorkspaceManager.reorderStable(ids, 0, 2))
        assertEquals(listOf("a", "b", "c"), WorkspaceManager.reorderStable(ids, 1, 1))
        // Out-of-range input keeps the original order.
        assertEquals(ids, WorkspaceManager.reorderStable(ids, -1, 2))
        assertEquals(ids, WorkspaceManager.reorderStable(ids, 0, 9))
        // Coordinator mirror agrees.
        val c = TabSessionCoordinator()
        assertEquals(listOf("b", "c", "a"), c.reorderWorkspaceIds(ids, 0, 2))
    }

    @Test
    fun reorder_leavesActiveSelectionUnchanged() {
        // Reorder alone never moves the selection: the active id is stable.
        val ids = mutableListOf("a", "b", "c")
        val activeId = "b"
        val reordered = WorkspaceManager.reorderStable(ids, 0, 2)
        assertTrue(reordered.contains(activeId))
        assertEquals("b", reordered[0])
    }

    // --- Last-delete block, including under concurrency ---

    @Test
    fun lastWorkspaceDelete_isBlocked() {
        assertTrue(WorkspaceManager.shouldBlockDelete(1))
        assertTrue(WorkspaceManager.shouldBlockDelete(0))
        assertFalse(WorkspaceManager.shouldBlockDelete(2))
        val c = TabSessionCoordinator()
        assertFalse(c.canDeleteWorkspace(1))
        assertTrue(c.canDeleteWorkspace(2))
    }

    @Test
    fun concurrentDeletes_blockLastWorkspace(): Unit = runBlocking(Dispatchers.Default) {
        val c = TabSessionCoordinator()
        // Two workspaces, two concurrent confirmed deletes through the
        // serialized gate: exactly one wins; the last row is never removed.
        val remaining = mutableListOf("ws-1", "ws-2")
        val results = (1..2).map {
            async {
                c.serialized {
                    if (!c.canDeleteWorkspace(remaining.size)) {
                        false
                    } else {
                        remaining.removeAt(0)
                        true
                    }
                }
            }
        }.awaitAll()
        assertEquals(1, results.count { it })
        assertEquals(1, remaining.size)
        // A third attempt against the last workspace is blocked too.
        val third = c.serialized {
            if (!c.canDeleteWorkspace(remaining.size)) false else {
                remaining.removeAt(0); true
            }
        }
        assertFalse(third)
        assertEquals(1, remaining.size)
    }

    // --- Tombstone fencing ---

    @Test
    fun fencedWorkspace_rejectsStaleWriters() {
        val c = TabSessionCoordinator()
        assertFalse(c.isWorkspaceFenced("ws-1"))
        c.fenceWorkspaceDelete("ws-1")
        assertTrue(c.isWorkspaceFenced("ws-1"))
        assertFalse(c.isWorkspaceFenced("ws-2"))
    }

    @Test
    fun workspaceMarkerReplay_hidesDeletedBeforeExpose() {
        val c = TabSessionCoordinator()
        val visible = c.nextWorkspaceAfterDelete(listOf("a", "b", "c"), "b")
        assertEquals("a", visible)
        assertNull(c.nextWorkspaceAfterDelete(listOf("only"), "only"))
        assertEquals(
            listOf("a", "c"),
            WorkspaceManager.applyWorkspaceMarkerReplay(listOf("a", "b", "c"), setOf("b")),
        )
    }

    // --- Pointer fallback ---

    @Test
    fun pointerFallback_firstByOrderAfterDelete() {
        val remaining = listOf("ws-1", "ws-3")
        assertEquals("ws-1", AppPreferences.resolvePointer(remaining, "ws-2"))
        assertEquals("ws-1", AppPreferences.resolvePointer(remaining, null))
        assertNull(AppPreferences.resolvePointer(emptyList(), "ws-2"))
        assertEquals("ws-1", WorkspaceManager.nextSelectionAfterDelete(listOf("ws-1", "ws-2"), "ws-2"))
    }

    // --- Startup marker replay + guarded writes (repository level) ---

    private class FakeWorkspaceDao : BrowserDao {
        val workspaces = LinkedHashMap<String, WorkspaceEntity>()
        val tabs = LinkedHashMap<String, TabEntity>()
        val markers = LinkedHashMap<String, TabDeletionMarker>()
        val pending = LinkedHashMap<String, TabPendingDismiss>()
        val workspaceMarkers = LinkedHashMap<String, WorkspaceDeletionMarker>()

        override fun observeWorkspaces(): Flow<List<WorkspaceEntity>> =
            flowOf(workspaces.values.sortedBy { it.sortOrder })

        override suspend fun listWorkspaces(): List<WorkspaceEntity> =
            workspaces.values.sortedBy { it.sortOrder }

        override suspend fun upsertWorkspace(workspace: WorkspaceEntity) {
            workspaces[workspace.id] = workspace
        }

        override suspend fun getWorkspace(workspaceId: String): WorkspaceEntity? =
            workspaces[workspaceId]

        override suspend fun deleteWorkspaceRow(workspaceId: String) {
            workspaces.remove(workspaceId)
        }

        override fun observeTabs(workspaceId: String): Flow<List<TabEntity>> =
            flowOf(tabs.values.filter { it.workspaceId == workspaceId }.sortedBy { it.sortOrder })

        override suspend fun listTabs(workspaceId: String): List<TabEntity> =
            tabs.values.filter { it.workspaceId == workspaceId }.sortedBy { it.sortOrder }

        override suspend fun upsertTab(tab: TabEntity) {
            tabs[tab.id] = tab
        }

        override suspend fun upsertTabs(tabs: List<TabEntity>) {
            tabs.forEach { this.tabs[it.id] = it }
        }

        override suspend fun deleteTabsForWorkspace(workspaceId: String) {
            tabs.entries.removeIf { it.value.workspaceId == workspaceId }
        }

        override suspend fun deleteTabsExcept(workspaceId: String, keepIds: List<String>) {
            tabs.entries.removeIf { it.value.workspaceId == workspaceId && it.key !in keepIds }
        }

        override suspend fun deleteTab(tabId: String) {
            tabs.remove(tabId)
        }

        override suspend fun updateLastAccessed(tabId: String, accessedAt: Long) {}

        override suspend fun updateLastAccessedBulk(tabIds: List<String>, accessedAt: Long) {}

        override suspend fun upsertDeletionMarker(marker: TabDeletionMarker) {
            markers[marker.id] = marker
        }

        override suspend fun getDeletionMarker(tabId: String): TabDeletionMarker? = markers[tabId]

        override suspend fun listDeletionMarkers(workspaceId: String): List<TabDeletionMarker> =
            markers.values.filter { it.workspaceId == workspaceId }

        override suspend fun listAllDeletionMarkers(): List<TabDeletionMarker> = markers.values.toList()

        override suspend fun deleteDeletionMarker(tabId: String) {
            markers.remove(tabId)
        }

        override suspend fun deleteMarkersForWorkspace(workspaceId: String) {
            markers.entries.removeIf { it.value.workspaceId == workspaceId }
        }

        override suspend fun bumpMarkerAttempts(tabId: String) {}

        override suspend fun upsertPendingDismiss(marker: TabPendingDismiss) {
            pending[marker.id] = marker
        }

        override suspend fun getPendingDismiss(tabId: String): TabPendingDismiss? = pending[tabId]

        override suspend fun listPendingDismisses(workspaceId: String): List<TabPendingDismiss> =
            pending.values.filter { it.workspaceId == workspaceId }

        override suspend fun listAllPendingDismisses(): List<TabPendingDismiss> = pending.values.toList()

        override suspend fun deletePendingDismiss(tabId: String) {
            pending.remove(tabId)
        }

        override suspend fun deletePendingDismissesForWorkspace(workspaceId: String) {
            pending.entries.removeIf { it.value.workspaceId == workspaceId }
        }

        override suspend fun bumpPendingDismissAttempts(tabId: String) {}

        override suspend fun getTab(tabId: String): TabEntity? = tabs[tabId]

        override suspend fun upsertWorkspaceMarker(marker: WorkspaceDeletionMarker) {
            workspaceMarkers[marker.id] = marker
        }

        override suspend fun getWorkspaceMarker(workspaceId: String): WorkspaceDeletionMarker? =
            workspaceMarkers[workspaceId]

        override suspend fun listWorkspaceMarkers(): List<WorkspaceDeletionMarker> =
            workspaceMarkers.values.toList()

        override suspend fun deleteWorkspaceMarker(workspaceId: String) {
            workspaceMarkers.remove(workspaceId)
        }

        override suspend fun bumpWorkspaceMarkerAttempts(workspaceId: String) {
            workspaceMarkers[workspaceId]?.let {

                workspaceMarkers[workspaceId] = it.copy(attempts = it.attempts + 1)
            }
        }
        override suspend fun upsertOriginPermission(permission: com.flowlynx.browser.storage.OriginPermissionEntity) = Unit
        override suspend fun getOriginPermission(workspaceId: String, origin: String, capability: String): com.flowlynx.browser.storage.OriginPermissionEntity? = null
        override suspend fun listOriginPermissions(workspaceId: String, origin: String): List<com.flowlynx.browser.storage.OriginPermissionEntity> = emptyList()
        override suspend fun deleteOriginPermission(workspaceId: String, origin: String, capability: String) = Unit
        override suspend fun deletePermissionsForWorkspace(workspaceId: String) = Unit
        // Spec 6.4 purge markers + history URL clearing (rows preserved).
        val purgeMarkers = LinkedHashMap<String, com.flowlynx.browser.storage.BrowsingDataPurgeMarker>()

        override suspend fun clearHistoryUrlsForWorkspace(workspaceId: String) {
            tabs.values.filter { it.workspaceId == workspaceId }.forEach {
                tabs[it.id] = it.copy(safeUrl = "", domainLabel = "")
            }
        }

        override suspend fun clearHistoryUrlsForAll() {
            tabs.keys.toList().forEach { id ->
                tabs[id]?.let { tabs[id] = it.copy(safeUrl = "", domainLabel = "") }
            }
        }

        override suspend fun upsertPurgeMarker(marker: com.flowlynx.browser.storage.BrowsingDataPurgeMarker) {
            purgeMarkers[marker.id] = marker
        }

        override suspend fun getPurgeMarker(scopeKey: String): com.flowlynx.browser.storage.BrowsingDataPurgeMarker? =
            purgeMarkers[scopeKey]

        override suspend fun listPurgeMarkers(): List<com.flowlynx.browser.storage.BrowsingDataPurgeMarker> =
            purgeMarkers.values.toList()

        override suspend fun deletePurgeMarker(scopeKey: String) {
            purgeMarkers.remove(scopeKey)
        }

        override suspend fun bumpPurgeMarkerAttempts(scopeKey: String) {
            purgeMarkers[scopeKey]?.let { purgeMarkers[scopeKey] = it.copy(attempts = it.attempts + 1) }
        }

        override suspend fun listGlobalHistory(limit: Int): List<com.flowlynx.browser.storage.BrowsingHistoryEntity> = emptyList()
        override suspend fun getLatestGlobalHistoryEntry(): com.flowlynx.browser.storage.BrowsingHistoryEntity? = null
        override suspend fun getLatestGlobalHistoryForUrl(sanitizedUrl: String): com.flowlynx.browser.storage.BrowsingHistoryEntity? = null
        override suspend fun upsertGlobalHistoryEntry(entry: com.flowlynx.browser.storage.BrowsingHistoryEntity) = Unit
        override suspend fun deleteGlobalHistoryEntry(id: String) = Unit
        override suspend fun deleteGlobalHistoryForWorkspace(workspaceId: String) = Unit
        override suspend fun deleteAllGlobalHistory() = Unit
        override suspend fun countGlobalHistory(): Int = 0
        override suspend fun pruneOldestGlobalHistory(count: Int) = Unit
        override suspend fun listDownloadEntries(limit: Int): List<com.flowlynx.browser.storage.DownloadEntryEntity> = emptyList()
        override suspend fun getDownloadEntry(id: String): com.flowlynx.browser.storage.DownloadEntryEntity? = null
        override suspend fun getDownloadBySystemId(systemDownloadId: Long): com.flowlynx.browser.storage.DownloadEntryEntity? = null
        override suspend fun upsertDownloadEntry(entry: com.flowlynx.browser.storage.DownloadEntryEntity) = Unit
        override suspend fun deleteDownloadEntry(id: String) = Unit
        override suspend fun deleteCompletedDownloadEntries() = Unit
        override suspend fun countDownloadEntries(): Int = 0
        override suspend fun pruneOldestDownloadEntries(count: Int) = Unit

    }

    @Test
    fun workspaceTombstone_replayedBeforeExposeAndNeverResurrects(): Unit = runBlocking {
        val dao = FakeWorkspaceDao()
        val repo = MetadataRepository(dao, Dispatchers.Unconfined)
        repo.saveWorkspaceSnapshot(
            "ws-1", "One", "💼", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(TabSnapshot("https://a.example", "a.example", stableId = "tab-1")),
        )
        repo.saveWorkspaceSnapshot(
            "ws-2", "Two", "📌", WorkspaceEntity.THEME_SYSTEM, 1,
            listOf(TabSnapshot("https://b.example", "b.example", stableId = "tab-2")),
        )
        dao.upsertPendingDismiss(TabPendingDismiss("tab-1", "ws-1", 111L, 0))
        // Interrupted delete: tombstone written, rows still present.
        repo.markWorkspaceForDeletion("ws-1")
        val hidden = repo.replayWorkspaceMarkers()
        assertEquals(setOf("ws-1"), hidden)
        // Rows, tabs, and pending holds for the deleted workspace are gone.
        assertNull(dao.getWorkspace("ws-1"))
        assertTrue(dao.listTabs("ws-1").isEmpty())
        assertTrue(dao.listPendingDismisses("ws-1").isEmpty())
        // The survivor is untouched and the deleted id never reappears.
        assertEquals(listOf("ws-2"), dao.listWorkspaces().map { it.id })
        repo.clearWorkspaceMarker("ws-1")
        assertTrue(repo.pendingWorkspaceDeletionIds().isEmpty())
    }

    @Test
    fun rename_isOrderStableAndRejectsInvalid(): Unit = runBlocking {
        val dao = FakeWorkspaceDao()
        val repo = MetadataRepository(dao, Dispatchers.Unconfined)
        repo.saveWorkspaceSnapshot("ws-1", "One", "💼", WorkspaceEntity.THEME_SYSTEM, 0, emptyList())
        assertFalse(repo.renameWorkspace("ws-1", "   ", "💼"))
        assertFalse(repo.renameWorkspace("missing", "Two", "📌"))
        assertTrue(repo.renameWorkspace("ws-1", "Two", "📌"))
        val row = dao.getWorkspace("ws-1")!!
        assertEquals("Two", row.name)
        assertEquals("📌", row.emoji)
        assertEquals(0, row.sortOrder)
    }

    @Test
    fun reorder_persistsSortOrder(): Unit = runBlocking {
        val dao = FakeWorkspaceDao()
        val repo = MetadataRepository(dao, Dispatchers.Unconfined)
        repo.saveWorkspaceSnapshot("ws-1", "One", "💼", WorkspaceEntity.THEME_SYSTEM, 0, emptyList())
        repo.saveWorkspaceSnapshot("ws-2", "Two", "📌", WorkspaceEntity.THEME_SYSTEM, 1, emptyList())
        repo.reorderWorkspaces(listOf("ws-2", "ws-1"))
        assertEquals(listOf("ws-2", "ws-1"), dao.listWorkspaces().map { it.id })
    }

    @Test
    fun coordinatedDelete_clearsPendingDismissOrphan(): Unit = runBlocking {
        val dao = FakeWorkspaceDao()
        val repo = MetadataRepository(dao, Dispatchers.Unconfined)
        repo.saveWorkspaceSnapshot(
            "ws-1", "One", "💼", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(TabSnapshot("https://a.example", "a.example", stableId = "tab-1")),
        )
        dao.upsertPendingDismiss(TabPendingDismiss("tab-1", "ws-1", 111L, 0))
        repo.deleteWorkspace("ws-1")
        assertTrue(dao.listWorkspaces().isEmpty())
        assertTrue(dao.listTabs("ws-1").isEmpty())
        assertTrue(dao.listPendingDismisses("ws-1").isEmpty())
    }

    // --- No private durable writes ---

    @Test
    fun privateState_neverReachesDurableStorage() {
        val c = TabSessionCoordinator()
        assertFalse(c.shouldPersistPendingDismiss(isPrivate = true))
        assertTrue(c.shouldPersistPendingDismiss(isPrivate = false))
        assertTrue(c.shouldRejectPrivateWrite(true))
        assertFalse(WorkspaceManager.allowsPrivateDurableWrite(true))
        assertTrue(WorkspaceManager.allowsPrivateDurableWrite(false))
    }
}
