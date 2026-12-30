package com.flowlynx.browser.storage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Durable deletion/ownership markers: stable-UUID writes, replay-before-expose,
 * hidden retryable tombstones, and interrupted-close recovery.
 */
class TabMarkerReplayTest {

    private class FakeBrowserDao : BrowserDao {
        val workspaces = LinkedHashMap<String, WorkspaceEntity>()
        val tabs = LinkedHashMap<String, TabEntity>()
        val markers = LinkedHashMap<String, TabDeletionMarker>()
        val pending = LinkedHashMap<String, TabPendingDismiss>()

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
            flowOf(listTabsSync(workspaceId))

        override suspend fun listTabs(workspaceId: String): List<TabEntity> =
            listTabsSync(workspaceId)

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

        override suspend fun updateLastAccessed(tabId: String, accessedAt: Long) {
            tabs[tabId]?.let { tabs[tabId] = it.copy(lastAccessedAt = accessedAt) }
        }

        override suspend fun updateLastAccessedBulk(tabIds: List<String>, accessedAt: Long) {
            tabIds.forEach { id ->
                tabs[id]?.let { tabs[id] = it.copy(lastAccessedAt = accessedAt) }
            }
        }

        override suspend fun upsertDeletionMarker(marker: TabDeletionMarker) {
            markers[marker.id] = marker
        }

        override suspend fun getDeletionMarker(tabId: String): TabDeletionMarker? =
            markers[tabId]

        override suspend fun listDeletionMarkers(workspaceId: String): List<TabDeletionMarker> =
            markers.values.filter { it.workspaceId == workspaceId }

        override suspend fun listAllDeletionMarkers(): List<TabDeletionMarker> =
            markers.values.toList()

        override suspend fun deleteDeletionMarker(tabId: String) {
            markers.remove(tabId)
        }

        override suspend fun deleteMarkersForWorkspace(workspaceId: String) {
            markers.entries.removeIf { it.value.workspaceId == workspaceId }
        }

        override suspend fun bumpMarkerAttempts(tabId: String) {
            markers[tabId]?.let { markers[tabId] = it.copy(attempts = it.attempts + 1) }
        }

        override suspend fun upsertPendingDismiss(marker: TabPendingDismiss) {
            pending[marker.id] = marker
        }

        override suspend fun getPendingDismiss(tabId: String): TabPendingDismiss? = pending[tabId]

        override suspend fun listPendingDismisses(workspaceId: String): List<TabPendingDismiss> =
            pending.values.filter { it.workspaceId == workspaceId }

        override suspend fun listAllPendingDismisses(): List<TabPendingDismiss> =
            pending.values.toList()

        override suspend fun deletePendingDismiss(tabId: String) {
            pending.remove(tabId)
        }

        override suspend fun deletePendingDismissesForWorkspace(workspaceId: String) {
            pending.entries.removeIf { it.value.workspaceId == workspaceId }
        }

        override suspend fun bumpPendingDismissAttempts(tabId: String) {
            pending[tabId]?.let { pending[tabId] = it.copy(attempts = it.attempts + 1) }
        }

        override suspend fun getTab(tabId: String): TabEntity? = tabs[tabId]

        // Workspace tombstones (story 2.1).
        val workspaceMarkers = LinkedHashMap<String, WorkspaceDeletionMarker>()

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

        override suspend fun listGlobalHistory(limit: Int): List<BrowsingHistoryEntity> = emptyList()
        override suspend fun getLatestGlobalHistoryEntry(): BrowsingHistoryEntity? = null
        override suspend fun getLatestGlobalHistoryForUrl(sanitizedUrl: String): BrowsingHistoryEntity? = null
        override suspend fun upsertGlobalHistoryEntry(entry: BrowsingHistoryEntity) = Unit
        override suspend fun deleteGlobalHistoryEntry(id: String) = Unit
        override suspend fun deleteGlobalHistoryForWorkspace(workspaceId: String) = Unit
        override suspend fun deleteAllGlobalHistory() = Unit
        override suspend fun countGlobalHistory(): Int = 0
        override suspend fun pruneOldestGlobalHistory(count: Int) = Unit
        override suspend fun listDownloadEntries(limit: Int): List<DownloadEntryEntity> = emptyList()
        override suspend fun getDownloadEntry(id: String): DownloadEntryEntity? = null
        override suspend fun getDownloadBySystemId(systemDownloadId: Long): DownloadEntryEntity? = null
        override suspend fun upsertDownloadEntry(entry: DownloadEntryEntity) = Unit
        override suspend fun deleteDownloadEntry(id: String) = Unit
        override suspend fun deleteCompletedDownloadEntries() = Unit
        override suspend fun countDownloadEntries(): Int = 0
        override suspend fun pruneOldestDownloadEntries(count: Int) = Unit


        private fun listTabsSync(workspaceId: String): List<TabEntity> =
            tabs.values.filter { it.workspaceId == workspaceId }.sortedBy { it.sortOrder }
    }

    private fun repository(dao: FakeBrowserDao) = MetadataRepository(dao, Dispatchers.Unconfined)

    private fun stableSnapshot(id: String, url: String) =
        TabSnapshot(url, SafeNavigationUrl.domainLabel(url), stableId = id)

    @Test
    fun stableUuidWrites_surviveReorder(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        val first = repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(stableSnapshot("id-a", "https://a.example"), stableSnapshot("id-b", "https://b.example")),
            now = 1000L,
        )
        assertEquals(listOf("id-a", "id-b"), first)
        val second = repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(stableSnapshot("id-b", "https://b.example"), stableSnapshot("id-a", "https://a.example")),
            now = 2000L,
        )
        assertEquals(listOf("id-b", "id-a"), second)
        val rows = dao.listTabs("ws")
        assertEquals("id-b", rows[0].id)
        assertEquals("id-a", rows[1].id)
        // Created-at preserved across reorder (no positional shift).
        assertEquals(1000L, rows.first { it.id == "id-a" }.createdAt)
    }

    @Test
    fun markedTab_neverResurrectedByResave(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(stableSnapshot("id-a", "https://a.example"), stableSnapshot("id-b", "https://b.example")),
        )
        repo.markTabForDeletion("id-a", "ws")
        // Resave that still lists the deleted id must not resurrect it.
        val rows = repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(stableSnapshot("id-a", "https://a.example"), stableSnapshot("id-b", "https://b.example")),
        )
        assertEquals(listOf("id-b"), rows)
        assertTrue(dao.listTabs("ws").none { it.id == "id-a" })
    }

    @Test
    fun replayBeforeExpose_hidesTombstonedRows(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(stableSnapshot("id-a", "https://a.example"), stableSnapshot("id-b", "https://b.example")),
        )
        // Simulate interrupted close: marker written, row still present.
        repo.markTabForDeletion("id-a", "ws")
        val hidden = repo.replayDeletionMarkers("ws")
        assertEquals(setOf("id-a"), hidden)
        assertEquals(listOf("id-b"), repo.listVisibleTabs("ws").map { it.id })
    }

    @Test
    fun failedCleanup_keepsHiddenRetryableTombstone(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(stableSnapshot("id-a", "https://a.example")),
        )
        repo.markTabForDeletion("id-a", "ws")
        repo.bumpMarkerAttempts("id-a")
        // Row cleanup eventually runs via replay; marker stays until success.
        repo.replayDeletionMarkers("ws")
        assertTrue(repo.pendingDeletionIds("ws").contains("id-a"))
        assertTrue(repo.listVisibleTabs("ws").isEmpty())
        // Success clears the tombstone.
        repo.removeDeletedTabRow("id-a")
        repo.clearDeletionMarker("id-a")
        assertTrue(repo.pendingDeletionIds("ws").isEmpty())
    }

    @Test
    fun emptySnapshotAfterLastClose_yieldsZeroRows(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(stableSnapshot("id-a", "https://a.example")),
        )
        repo.markTabForDeletion("id-a", "ws")
        val rows = repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0, emptyList(),
        )
        assertTrue(rows.isEmpty())
        assertTrue(dao.listTabs("ws").isEmpty())
    }
}
