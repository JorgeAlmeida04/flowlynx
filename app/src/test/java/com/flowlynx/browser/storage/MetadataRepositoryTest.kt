package com.flowlynx.browser.storage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Repository behavior against an in-memory [BrowserDao] fake. The fake
 * inherits the real [BrowserDao.replaceTabs] and
 * [BrowserDao.deleteWorkspaceCoordinated] default bodies, so reconciliation
 * and coordinated cleanup run production logic.
 */
class MetadataRepositoryTest {

    @Test fun samePathNavigationRetiresAuthorityWithoutResettingRevisionSequenceOrOtherOwners() = runBlocking {
        val dao = FakeBrowserDao()
        val repository = MetadataRepository(dao, Dispatchers.Unconfined)
        val owner = TabEntity("tab", "ws", 0, "https://www.google.com/search", "www.google.com", 1, 1, 1,
            checkpointRevision = 7, checkpointSequence = 9)
        dao.tabs[owner.id] = owner
        dao.tabs["control"] = owner.copy(id = "control", workspaceId = "other")
        assertTrue(!repository.invalidateCheckpointForNavigation("tab", "foreign"))
        assertTrue(repository.invalidateCheckpointForNavigation("tab", "ws"))
        assertEquals(0L, dao.tabs.getValue("tab").checkpointRevision)
        assertEquals(9L, dao.tabs.getValue("tab").checkpointSequence)
        assertEquals(owner.copy(id = "control", workspaceId = "other"), dao.tabs["control"])
        assertEquals(null, repository.reserveCheckpointRevision("tab", "ws", 7))
        assertEquals(10L, repository.reserveCheckpointRevision("tab", "ws", 0))
        assertTrue(repository.publishCheckpointRevision("tab", "ws", 0, 10))
        assertEquals(10L, dao.tabs.getValue("tab").checkpointRevision)
    }

    @Test fun heldOwnerCanRetireAuthorityWithoutRemovingItsUndoMarker() = runBlocking {
        val dao = FakeBrowserDao()
        val repository = MetadataRepository(dao, Dispatchers.Unconfined)
        dao.tabs["tab"] = TabEntity("tab", "ws", 0, "https://www.google.com/search", "www.google.com", 1, 1, 1,
            checkpointRevision = 7, checkpointSequence = 9)
        val hold = TabPendingDismiss("tab", "ws", 1, 0)
        dao.pending["tab"] = hold
        assertTrue(repository.invalidateCheckpointForNavigation("tab", "ws"))
        assertEquals(0L, dao.tabs.getValue("tab").checkpointRevision)
        assertEquals(9L, dao.tabs.getValue("tab").checkpointSequence)
        assertEquals(hold, dao.pending["tab"])
        assertEquals(null, repository.reserveCheckpointRevision("tab", "ws", 0))
    }

    private class FakeBrowserDao : BrowserDao {
        val workspaces = LinkedHashMap<String, WorkspaceEntity>()
        val tabs = LinkedHashMap<String, TabEntity>()
        val markers = LinkedHashMap<String, TabDeletionMarker>()
        val pending = LinkedHashMap<String, TabPendingDismiss>()
        var workspaceUpserts = 0
        var bulkUpdates = 0
        /** Single-row writes (setTabSharedPinned/setTabDesktopSite path). */
        var tabUpserts = 0
        /** getTab reads; proves private writes are rejected before DAO access. */
        var getTabCalls = 0
        var failPendingDismissReads = false
        var failPurgeReads = false
        var failPurgeWrites = false
        var failPurgeDeleteId: String? = null

        override fun observeWorkspaces(): Flow<List<WorkspaceEntity>> =
            flowOf(workspaces.values.sortedBy { it.sortOrder })

        override suspend fun listWorkspaces(): List<WorkspaceEntity> =
            workspaces.values.sortedBy { it.sortOrder }

        override suspend fun upsertWorkspace(workspace: WorkspaceEntity) {
            workspaces[workspace.id] = workspace
            workspaceUpserts++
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
            tabUpserts++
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
            bulkUpdates++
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

        override suspend fun listAllPendingDismisses(): List<TabPendingDismiss> {
            check(!failPendingDismissReads) { "synthetic pending-dismiss read failure" }
            return pending.values.toList()
        }

        override suspend fun deletePendingDismiss(tabId: String) {
            pending.remove(tabId)
        }

        override suspend fun deletePendingDismissesForWorkspace(workspaceId: String) {
            pending.entries.removeIf { it.value.workspaceId == workspaceId }
        }

        override suspend fun bumpPendingDismissAttempts(tabId: String) {
            pending[tabId]?.let { pending[tabId] = it.copy(attempts = it.attempts + 1) }
        }

        override suspend fun getTab(tabId: String): TabEntity? {
            getTabCalls++
            return tabs[tabId]
        }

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
                tabs[it.id] = it.copy(safeUrl = "", domainLabel = "", checkpointRevision = 0, checkpointSequence = it.checkpointSequence + 1)
            }
        }

        override suspend fun clearHistoryUrlsForAll() {
            tabs.keys.toList().forEach { id ->
                tabs[id]?.let { tabs[id] = it.copy(safeUrl = "", domainLabel = "", checkpointRevision = 0, checkpointSequence = it.checkpointSequence + 1) }
            }
        }

        override suspend fun upsertPurgeMarker(marker: com.flowlynx.browser.storage.BrowsingDataPurgeMarker) {
            check(!failPurgeWrites) { "synthetic purge-write failure" }
            purgeMarkers[marker.id] = marker
        }

        override suspend fun getPurgeMarker(scopeKey: String): com.flowlynx.browser.storage.BrowsingDataPurgeMarker? {
            check(!failPurgeReads) { "synthetic purge-read failure" }
            return purgeMarkers[scopeKey]
        }

        override suspend fun listPurgeMarkers(): List<com.flowlynx.browser.storage.BrowsingDataPurgeMarker> {
            check(!failPurgeReads) { "synthetic purge-read failure" }
            return purgeMarkers.values.toList()
        }

        override suspend fun deletePurgeMarker(scopeKey: String) {
            check(scopeKey != failPurgeDeleteId) { "synthetic purge-delete failure" }
            purgeMarkers.remove(scopeKey)
        }

        override suspend fun bumpPurgeMarkerAttempts(scopeKey: String) {
            purgeMarkers[scopeKey]?.let { purgeMarkers[scopeKey] = it.copy(attempts = it.attempts + 1) }
        }

        private val historyRows = linkedMapOf<String, BrowsingHistoryEntity>()
        private val downloadRows = linkedMapOf<String, DownloadEntryEntity>()
        override suspend fun listGlobalHistory(limit: Int): List<BrowsingHistoryEntity> =
            historyRows.values.sortedByDescending { it.visitedAtEpochMs }.take(limit)
        override suspend fun getLatestGlobalHistoryEntry(): BrowsingHistoryEntity? =
            historyRows.values.maxByOrNull { it.visitedAtEpochMs }
        override suspend fun getLatestGlobalHistoryForUrl(sanitizedUrl: String): BrowsingHistoryEntity? =
            historyRows.values.filter { it.sanitizedUrl == sanitizedUrl }.maxByOrNull { it.visitedAtEpochMs }
        override suspend fun upsertGlobalHistoryEntry(entry: BrowsingHistoryEntity) { historyRows[entry.id] = entry }
        override suspend fun deleteGlobalHistoryEntry(id: String) { historyRows.remove(id) }
        override suspend fun deleteGlobalHistoryForWorkspace(workspaceId: String) {
            historyRows.entries.removeAll { it.value.workspaceId == workspaceId }
        }
        override suspend fun deleteAllGlobalHistory() { historyRows.clear() }
        override suspend fun countGlobalHistory(): Int = historyRows.size
        override suspend fun pruneOldestGlobalHistory(count: Int) {
            historyRows.values.sortedBy { it.visitedAtEpochMs }.take(count).forEach { historyRows.remove(it.id) }
        }
        override suspend fun listDownloadEntries(limit: Int): List<DownloadEntryEntity> =
            downloadRows.values.sortedByDescending { it.createdAtEpochMs }.take(limit)
        override suspend fun getDownloadEntry(id: String): DownloadEntryEntity? = downloadRows[id]
        override suspend fun getDownloadBySystemId(systemDownloadId: Long): DownloadEntryEntity? =
            downloadRows.values.firstOrNull { it.systemDownloadId == systemDownloadId }
        override suspend fun upsertDownloadEntry(entry: DownloadEntryEntity) { downloadRows[entry.id] = entry }
        override suspend fun deleteDownloadEntry(id: String) { downloadRows.remove(id) }
        override suspend fun deleteCompletedDownloadEntries() {
            downloadRows.entries.removeAll { it.value.status in setOf("SUCCESSFUL", "FAILED", "CANCELLED") }
        }
        override suspend fun countDownloadEntries(): Int = downloadRows.size
        override suspend fun pruneOldestDownloadEntries(count: Int) {
            downloadRows.values.sortedBy { it.createdAtEpochMs }.take(count).forEach { downloadRows.remove(it.id) }
        }


        private fun listTabsSync(workspaceId: String): List<TabEntity> =
            tabs.values.filter { it.workspaceId == workspaceId }.sortedBy { it.sortOrder }
    }

    private fun repository(dao: FakeBrowserDao) = MetadataRepository(dao, Dispatchers.Unconfined)

    private fun snapshot(url: String) = TabSnapshot(url, SafeNavigationUrl.domainLabel(url))

    private fun stableSnapshot(url: String, id: String, desktop: Boolean = false) =
        TabSnapshot(url, SafeNavigationUrl.domainLabel(url), stableId = id, desktopSite = desktop)

    @Test
    fun resaveAppendOnly_reusesRowIdsAndPreservesCreatedAt(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        val first = repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(snapshot("https://a.example")), now = 1000L,
        )
        val second = repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(snapshot("https://a.example"), snapshot("https://b.example")), now = 2000L,
        )
        assertEquals(1, first.size)
        assertEquals(2, second.size)
        assertEquals(first[0], second[0])
        val rows = dao.listTabs("ws")
        assertEquals(1000L, rows[0].createdAt)
        assertEquals(2000L, rows[1].createdAt)
    }

    @Test
    fun resaveShrunk_deletesRemovedTabs(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        val first = repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(snapshot("https://a.example"), snapshot("https://b.example")),
        )
        val second = repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(snapshot("https://a.example")),
        )
        assertEquals(listOf(first[0]), second)
        assertEquals(1, dao.listTabs("ws").size)
    }

    @Test
    fun seedWithExisting_returnsFirstIdWithoutInsert(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        dao.upsertWorkspace(WorkspaceEntity("first", "A", "e", "system", 0, 1L, 1L))
        dao.upsertWorkspace(WorkspaceEntity("second", "B", "e", "system", 1, 1L, 1L))
        val upsertsBefore = dao.workspaceUpserts
        assertEquals("first", repo.seedDefaultWorkspace("ignored", "Default", "e"))
        assertEquals(upsertsBefore, dao.workspaceUpserts)
    }

    @Test
    fun seedWhenEmpty_insertsExactlyOneRow(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        assertEquals("seed-id", repo.seedDefaultWorkspace("seed-id", "Default", "e", now = 1000L))
        assertEquals(1, dao.workspaceUpserts)
        assertEquals(1, dao.listWorkspaces().size)
    }

    @Test
    fun deleteWorkspace_removesWorkspaceAndItsTabs(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        val ids = repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(snapshot("https://a.example"), snapshot("https://b.example")),
        )
        repo.markTabForDeletion(ids[0], "ws")
        repo.deleteWorkspace("ws")
        assertTrue(dao.listWorkspaces().isEmpty())
        assertTrue(dao.listTabs("ws").isEmpty())
        assertTrue(repo.pendingDeletionIds("ws").isEmpty())
        assertTrue(dao.listDeletionMarkers("ws").isEmpty())
    }

    @Test
    fun touchTabs_bulkUpdatesInOneCall(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        val ids = repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(snapshot("https://a.example"), snapshot("https://b.example")), now = 1000L,
        )
        repo.touchTabs(ids, accessedAt = 2000L)
        assertEquals(1, dao.bulkUpdates)
        assertTrue(dao.listTabs("ws").all { it.lastAccessedAt == 2000L })
        repo.touchTabs(emptyList(), accessedAt = 3000L)
        assertEquals(1, dao.bulkUpdates)
    }

    @Test
    fun directAndSnapshotWrites_deriveSafePairsAndPreserveStructure(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        repo.seedDefaultWorkspace("ws", "W", "e", now = 1L)
        val path = "/a%3Fb%23c%20d%2Fe/%C3%A9%25"
        val live = "https://EXAMPLE.COM:8443$path?actual=value#route"
        val row = TabEntity("direct", "ws", 4, live, "untrusted?value", 1L, 2L, 3L,
            sharedPinned = true, desktopSite = true)
        repo.saveTab(row)
        val expected = row.copy(safeUrl = "https://example.com:8443$path", domainLabel = "example.com")
        assertEquals(expected, dao.tabs["direct"])
        repo.saveTab(dao.tabs.getValue("direct"))
        assertEquals(expected, dao.tabs["direct"])
        repo.saveWorkspaceSnapshot("ws", "W", "e", "system", 0, listOf(
            TabSnapshot(live, "wrong#label", "direct", sharedPinned = true, desktopSite = true),
            TabSnapshot("https://user:pass@example.com", "credential-label", "unsafe"),
        ), now = 5L)
        val stored = repo.listVisibleTabs("ws")
        assertEquals(expected.safeUrl, stored[0].safeUrl)
        assertEquals("example.com", stored[0].domainLabel)
        assertTrue(stored[0].sharedPinned && stored[0].desktopSite)
        assertEquals(1L, stored[0].createdAt)
        assertEquals("", stored[1].safeUrl)
        assertEquals("", stored[1].domainLabel)
        repo.saveTab(row.copy(id = "rejected", safeUrl = "https://user:pass@example.com"))
        assertEquals("", dao.tabs.getValue("rejected").safeUrl)
        assertEquals("", dao.tabs.getValue("rejected").domainLabel)
        val before = dao.tabs.toMap()
        repo.saveTab(row.copy(id = "private"), isPrivate = true)
        repo.saveWorkspaceSnapshot("private", "W", "e", "system", 0,
            listOf(TabSnapshot(live, "wrong")), isPrivate = true)
        assertEquals(before, dao.tabs)
    }

    private val unsafeExistingUrlCases = listOf(
        "https://EXAMPLE.COM:8443/a%3Fb%23c%20d%2Fe/%C3%A9%25?actual=value#route" to
            "https://example.com:8443/a%3Fb%23c%20d%2Fe/%C3%A9%25",
        "https://fixture:synthetic@example.com/a%3Fb?actual=value#route" to "",
    )

    @Test
    fun sharedPinWriter_sanitizesExistingRowsAndPreservesOtherFields(): Unit = runBlocking {
        unsafeExistingUrlCases.forEach { (raw, expectedSafe) ->
            val dao = FakeBrowserDao()
            val prior = TabEntity("tab", "ws", 7, raw, "untrusted?label#route", 11L, 12L, 13L,
                sharedPinned = false, desktopSite = true)
            dao.upsertTab(prior)
            val writesBefore = dao.tabUpserts
            repository(dao).setTabSharedPinned("tab", true)
            assertEquals(writesBefore + 1, dao.tabUpserts)
            assertEquals(prior.copy(safeUrl = expectedSafe,
                domainLabel = if (expectedSafe.isEmpty()) "" else "example.com",
                sharedPinned = true), dao.tabs["tab"])
        }
    }

    @Test
    fun desktopWriter_sanitizesExistingRowsAndPreservesOtherFields(): Unit = runBlocking {
        unsafeExistingUrlCases.forEach { (raw, expectedSafe) ->
            val dao = FakeBrowserDao()
            val prior = TabEntity("tab", "ws", 9, raw, "untrusted?label#route", 21L, 22L, 23L,
                sharedPinned = true, desktopSite = false)
            dao.upsertTab(prior)
            val writesBefore = dao.tabUpserts
            repository(dao).setTabDesktopSite("tab", true)
            assertEquals(writesBefore + 1, dao.tabUpserts)
            assertEquals(prior.copy(safeUrl = expectedSafe,
                domainLabel = if (expectedSafe.isEmpty()) "" else "example.com",
                desktopSite = true), dao.tabs["tab"])
        }
    }

    @Test
    fun retainedPendingRows_sanitizeWithoutChangingHoldsOrStructuralFields(): Unit = runBlocking {
        unsafeExistingUrlCases.forEach { (raw, expectedSafe) ->
            val dao = FakeBrowserDao()
            val prior = TabEntity("pending", "ws", 8, raw, "untrusted?label#route", 31L, 32L, 33L,
                sharedPinned = true, desktopSite = true)
            val hold = TabPendingDismiss("pending", "ws", 34L, 8)
            dao.upsertTab(prior)
            dao.upsertPendingDismiss(hold)
            val repo = repository(dao)
            repo.saveWorkspaceSnapshot("ws", "W", "e", "system", 0, listOf(
                TabSnapshot("https://visible.invalid", "wrong", "visible"),
                TabSnapshot("https://overwrite.invalid", "wrong", "pending"),
            ), now = 99L)
            assertEquals(prior.copy(safeUrl = expectedSafe,
                domainLabel = if (expectedSafe.isEmpty()) "" else "example.com"), dao.tabs["pending"])
            assertEquals(hold, dao.pending["pending"])
            assertEquals(listOf("visible"), repo.listVisibleTabs("ws").map { it.id })
        }
    }

    @Test fun checkpointAuthoritySurvivesSnapshotsAndAttemptsAreNeverReused(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        repo.saveWorkspaceSnapshot("ws", "W", "e", "system", 0,
            listOf(stableSnapshot("https://a.example", "tab")))
        assertEquals(1L, repo.reserveCheckpointRevision("tab", "ws", 0))
        // Inject publication interruption; retry reserves a distinct durable identity.
        assertEquals(2L, repo.reserveCheckpointRevision("tab", "ws", 0))
        assertTrue(!repo.publishCheckpointRevision("tab", "ws", 0, 1))
        assertTrue(repo.publishCheckpointRevision("tab", "ws", 0, 2))
        repo.saveWorkspaceSnapshot("ws", "W", "e", "system", 0,
            listOf(stableSnapshot("https://b.example", "tab")))
        assertEquals(2L, dao.tabs.getValue("tab").checkpointRevision)
        assertEquals(2L, dao.tabs.getValue("tab").checkpointSequence)
        assertEquals(null, repo.reserveCheckpointRevision("tab", "other", 2))
        assertEquals(null, repo.reserveCheckpointRevision("tab", "ws", 1))
        val next = requireNotNull(repo.reserveCheckpointRevision("tab", "ws", 2))
        dao.upsertPendingDismiss(TabPendingDismiss("tab", "ws", 1, 0))
        assertTrue(!repo.publishCheckpointRevision("tab", "ws", 2, next))
        assertEquals(2L, dao.tabs.getValue("tab").checkpointRevision)
    }

    // --- Spec 6.2 per-tab Desktop Site durable writes. ---

    @Test
    fun setDesktopSite_persistsForStandardTabs(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        val ids = repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(stableSnapshot("https://a.example", "tab-a")),
        )
        assertEquals(listOf("tab-a"), ids)
        assertEquals(false, dao.tabs["tab-a"]?.desktopSite)
        repo.setTabDesktopSite("tab-a", true, isPrivate = false)
        assertEquals(true, dao.tabs["tab-a"]?.desktopSite)
        assertEquals(1, dao.tabUpserts)
    }

    @Test
    fun setDesktopSite_noopsWhenEqual(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(stableSnapshot("https://a.example", "tab-a", desktop = true)),
        )
        val upsertsBefore = dao.tabUpserts
        repo.setTabDesktopSite("tab-a", true, isPrivate = false)
        assertEquals(true, dao.tabs["tab-a"]?.desktopSite)
        assertEquals(upsertsBefore, dao.tabUpserts)
    }

    @Test
    fun setDesktopSite_rejectsPrivateBeforeDaoAccess(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(stableSnapshot("https://a.example", "tab-a", desktop = true)),
        )
        val readsBefore = dao.getTabCalls
        val upsertsBefore = dao.tabUpserts
        repo.setTabDesktopSite("tab-a", false, isPrivate = true)
        assertEquals(readsBefore, dao.getTabCalls)
        assertEquals(upsertsBefore, dao.tabUpserts)
        assertEquals(true, dao.tabs["tab-a"]?.desktopSite)
    }

    @Test
    fun snapshot_stableIdDesktopIsAuthoritative_legacyPreservesPrior(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        // Stable-id snapshots are authoritative in both directions.
        repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(stableSnapshot("https://a.example", "tab-a", desktop = true)),
        )
        assertEquals(true, dao.tabs["tab-a"]?.desktopSite)
        repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(stableSnapshot("https://a.example", "tab-a", desktop = false)),
        )
        assertEquals(false, dao.tabs["tab-a"]?.desktopSite)
        // Legacy positional rows (no stableId) preserve the prior flag so a
        // toggle is never clobbered by an unlabeled rewrite.
        dao.upsertTab(dao.tabs["tab-a"]!!.copy(desktopSite = true))
        repo.saveWorkspaceSnapshot(
            "ws", "W", "e", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(snapshot("https://a.example")),
        )
        assertEquals(true, dao.tabs["tab-a"]?.desktopSite)
    }
    @Test fun moveCommitFencesBothEndpointsAfterCleanupAndPreservesUnrelatedAuthority(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        repo.saveWorkspaceSnapshot("source", "S", "e", "system", 0,
            listOf(stableSnapshot("https://move.example/a%3Fb%23c?secret=value", "old")))
        repo.saveWorkspaceSnapshot("destination", "D", "e", "system", 1,
            listOf(stableSnapshot("https://other.example", "unrelated")))
        dao.tabs["unrelated"] = dao.tabs.getValue("unrelated").copy(checkpointRevision = 4, checkpointSequence = 6)
        repo.markTabPendingDismiss("unrelated", "destination")
        val staleEpoch = repo.snapshotOwnershipEpoch()
        val fresh = dao.tabs.getValue("old").copy(id = "fresh", workspaceId = "destination",
            checkpointRevision = 99, checkpointSequence = 100, sharedPinned = true)
        assertTrue(repo.commitTabMove("old", "source", fresh))
        assertEquals(null, dao.tabs["old"])
        assertTrue("old" in dao.markers)
        assertEquals("https://move.example/a%3Fb%23c", dao.tabs.getValue("fresh").safeUrl)
        assertEquals(0L, dao.tabs.getValue("fresh").checkpointRevision)
        assertEquals(0L, dao.tabs.getValue("fresh").checkpointSequence)
        repo.clearDeletionMarker("old")
        repo.saveTab(fresh.copy(id = "old", workspaceId = "source"))
        repo.saveWorkspaceSnapshot("source", "S", "e", "system", 0,
            listOf(stableSnapshot("https://old.example", "old")), expectedOwnershipEpoch = staleEpoch)
        repo.saveWorkspaceSnapshot("destination", "D", "e", "system", 1,
            emptyList(), expectedOwnershipEpoch = staleEpoch)
        assertEquals(null, dao.tabs["old"])
        assertTrue("fresh" in dao.tabs)
        assertEquals(4L, dao.tabs.getValue("unrelated").checkpointRevision)
        assertEquals(6L, dao.tabs.getValue("unrelated").checkpointSequence)
        assertTrue("unrelated" in dao.pending)
    }

    @Test fun moveWithoutDurableDestinationStoresOnlyStandardSourceIdentity(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        repo.saveWorkspaceSnapshot("standard", "S", "e", "system", 0,
            listOf(stableSnapshot("https://standard.example", "source")))
        assertTrue(repo.commitTabMove("source", "standard", null))
        assertEquals(emptyList<TabEntity>(), dao.tabs.values.toList())
        assertEquals(setOf("source"), dao.markers.keys)
        assertEquals("standard", dao.markers.getValue("source").workspaceId)
    }

    @Test fun pendingDismissReadFailureCannotReplaceHeldRowsOrCheckpointAuthority(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        repo.saveWorkspaceSnapshot("source", "S", "e", "system", 0,
            listOf(stableSnapshot("https://source.example", "source"),
                stableSnapshot("https://held.example", "held")))
        repo.saveWorkspaceSnapshot("other", "O", "e", "system", 1,
            listOf(stableSnapshot("https://other.example", "other")))
        dao.tabs["held"] = dao.tabs.getValue("held").copy(checkpointRevision = 7, checkpointSequence = 9)
        dao.tabs["other"] = dao.tabs.getValue("other").copy(checkpointRevision = 3, checkpointSequence = 5)
        repo.markTabPendingDismiss("held", "source")
        val originalRows = dao.tabs.toMap()
        val originalHolds = dao.pending.toMap()
        val originalOwners = dao.workspaces.toMap()
        dao.failPendingDismissReads = true
        val failure = runCatching {
            repo.saveWorkspaceSnapshot("source", "Changed", "e", "system", 0,
                listOf(stableSnapshot("https://changed.example", "source")))
        }.exceptionOrNull()
        assertEquals("synthetic pending-dismiss read failure", failure?.message)
        assertEquals(originalRows, dao.tabs)
        assertEquals(originalHolds, dao.pending)
        assertEquals(originalOwners, dao.workspaces)
        dao.failPendingDismissReads = false
        repo.saveWorkspaceSnapshot("source", "S", "e", "system", 0,
            listOf(stableSnapshot("https://source.example", "source")))
        assertEquals(originalRows.getValue("held"), dao.tabs["held"])
        assertEquals(originalRows.getValue("other"), dao.tabs["other"])
        assertEquals(originalHolds, dao.pending)
    }

    @Test fun purgeMarkerUnionFencesSnapshotsAndStrictReadsRetainUnknownObligations(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        repo.saveWorkspaceSnapshot("owner", "Owner", "e", "system", 0,
            listOf(stableSnapshot("https://old.example", "tab")))
        val oldEpoch = repo.snapshotOwnershipEpoch()
        repo.markBrowsingDataPurge("owner", BrowsingDataPurge.CACHE_BIT, now = 1)
        repo.markBrowsingDataPurge("owner", BrowsingDataPurge.HISTORY_BIT, now = 2)
        val marker = repo.listBrowsingDataPurgeMarkers().single()
        assertEquals(BrowsingDataPurge.HISTORY_BIT or BrowsingDataPurge.CACHE_BIT, marker.categories)
        assertEquals(1L, marker.createdAt)
        assertEquals(null, repo.reserveCheckpointRevision("tab", "owner", 0))
        repo.clearPurgeHistoryUrls("owner")
        repo.clearBrowsingDataPurgeMarker("owner")
        repo.saveWorkspaceSnapshot("owner", "Owner", "e", "system", 0,
            listOf(stableSnapshot("https://stale.example", "tab")), expectedOwnershipEpoch = oldEpoch)
        assertEquals("", dao.tabs.getValue("tab").safeUrl)
        dao.failPurgeReads = true
        assertTrue(runCatching { repo.listBrowsingDataPurgeMarkers() }.isFailure)
        assertTrue(runCatching { repo.markBrowsingDataPurge("owner", BrowsingDataPurge.HISTORY_BIT) }.isFailure)
    }

    @Test fun strictPurgeInventoryIncludesHiddenAndRetiredOwnersWithoutUnrelatedRows(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        repo.saveWorkspaceSnapshot("owner", "Owner", "e", "system", 0,
            listOf(stableSnapshot("https://visible.example", "visible"), stableSnapshot("https://held.example", "held")))
        repo.saveWorkspaceSnapshot("other", "Other", "e", "system", 1,
            listOf(stableSnapshot("https://other.example", "other")))
        repo.markTabPendingDismiss("held", "owner")
        dao.upsertDeletionMarker(TabDeletionMarker("retired", "owner", 1))
        assertEquals(setOf("visible", "held", "retired"), repo.purgeInventory("owner").map { it.tabId }.toSet())
        dao.failPendingDismissReads = true
        assertTrue(runCatching { repo.purgeInventory("owner") }.isFailure)
    }

    @Test fun globalCompletionReconcilesCoveredBitsAndRetainsCoveringMarkerOnFailure(): Unit = runBlocking {
        val dao = FakeBrowserDao()
        val repo = repository(dao)
        repo.markBrowsingDataPurge("owner", BrowsingDataPurge.HISTORY_BIT or BrowsingDataPurge.COOKIES_BIT)
        repo.markBrowsingDataPurge(BrowsingDataPurge.ALL_SCOPE_KEY, BrowsingDataPurge.HISTORY_BIT)
        repo.completeBrowsingDataPurge(BrowsingDataPurge.ALL_SCOPE_KEY, BrowsingDataPurge.HISTORY_BIT)
        assertEquals(BrowsingDataPurge.COOKIES_BIT, repo.listBrowsingDataPurgeMarkers().single().categories)
        repo.markBrowsingDataPurge(BrowsingDataPurge.ALL_SCOPE_KEY, BrowsingDataPurge.COOKIES_BIT)
        dao.failPurgeDeleteId = "owner"
        assertTrue(runCatching { repo.completeBrowsingDataPurge(BrowsingDataPurge.ALL_SCOPE_KEY, BrowsingDataPurge.COOKIES_BIT) }.isFailure)
        assertEquals(setOf("owner", BrowsingDataPurge.ALL_SCOPE_KEY), repo.listBrowsingDataPurgeMarkers().map { it.id }.toSet())
        dao.failPurgeDeleteId = null
        assertTrue(repo.completeBrowsingDataPurge(BrowsingDataPurge.ALL_SCOPE_KEY, BrowsingDataPurge.COOKIES_BIT).isEmpty())
    }

}
