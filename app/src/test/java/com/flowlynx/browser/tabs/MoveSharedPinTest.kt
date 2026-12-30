package com.flowlynx.browser.tabs

import com.flowlynx.browser.storage.SafeNavigationUrl
import com.flowlynx.browser.workspaces.WorkspaceManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Story 2.5 matrix (pure JVM, no device harness): move eligibility,
 * safe-URL-only crossing, pre/post-commit failure gates, private routing,
 * batch isolation with count-only summaries, marker recovery, retry
 * single-flight/stale handling, and shared-pin projection/idempotency.
 */
class MoveSharedPinTest {

    private fun coordinator() = TabSessionCoordinator()

    // --- Move eligibility ---

    @Test
    fun sameWorkspaceMove_isBlocked() {
        val reason = WorkspaceManager.moveBlockReason(
            sameWorkspace = true,
            sourceIsPrivate = false,
            destIsPrivate = false,
            hasSafeUrl = true,
        )
        assertEquals(WorkspaceManager.MOVE_BLOCK_SAME_WORKSPACE, reason)
    }

    @Test
    fun privateToStandard_isBlocked() {
        val reason = WorkspaceManager.moveBlockReason(
            sameWorkspace = false,
            sourceIsPrivate = true,
            destIsPrivate = false,
            hasSafeUrl = true,
        )
        assertEquals(WorkspaceManager.MOVE_BLOCK_PRIVATE_TO_STANDARD, reason)
    }

    @Test
    fun unsafeUrl_isBlockedWithCopyFreeReason() {
        val reason = WorkspaceManager.moveBlockReason(
            sameWorkspace = false,
            sourceIsPrivate = false,
            destIsPrivate = false,
            hasSafeUrl = false,
        )
        assertEquals(WorkspaceManager.MOVE_BLOCK_UNSAFE_URL, reason)
        // Copy-free: no URL or browsing data leaks into the reason.
        assertFalse(reason!!.contains("http"))
    }

    @Test
    fun eligibleDestinations_excludeSourceAndPrivateToStandard() {
        val candidates = listOf(
            WorkspaceManager.MoveDestinationInput("src", "Source", "💼", false),
            WorkspaceManager.MoveDestinationInput("std", "Standard", "📌", false),
            WorkspaceManager.MoveDestinationInput("priv", "Private", "🔒", true),
        )
        val standardSource = WorkspaceManager.eligibleMoveDestinations(
            sourceWorkspaceId = "src",
            sourceIsPrivate = false,
            hasSafeUrl = true,
            candidates = candidates,
        )
        assertEquals(listOf("std", "priv"), standardSource.map { it.id })
        val privateSource = WorkspaceManager.eligibleMoveDestinations(
            sourceWorkspaceId = "src",
            sourceIsPrivate = true,
            hasSafeUrl = true,
            candidates = candidates,
        )
        assertEquals(listOf("priv"), privateSource.map { it.id })
    }

    @Test
    fun moveNotice_isPresent() {
        assertTrue(WorkspaceManager.MOVE_RESET_NOTICE.contains("account"))
        assertTrue(WorkspaceManager.MOVE_RESET_NOTICE.contains("the current address is kept"))
    }

    // --- Safe-URL-only crossing ---

    @Test
    fun safeUrlOnly_crossingStripsQueryFragmentUserinfo() {
        assertEquals(
            "https://example.com/a",
            SafeNavigationUrl.produce("https://example.com/a?x=1#frag"),
        )
        assertNull(SafeNavigationUrl.produce("https://user:pass@example.com/"))
        assertNull(SafeNavigationUrl.produce("ftp://example.com/f"))
        assertEquals("example.com", SafeNavigationUrl.domainLabel("https://example.com/a"))
    }

    @Test
    fun crossingEncodedPath_repeatedSafeProductionPreservesDestination() {
        val live = "https://example.com/a%3Fb%23c%20d%2Fe/%C3%A9%25?actual=value#route"
        val safe = SafeNavigationUrl.produce(live)
        assertEquals("https://example.com/a%3Fb%23c%20d%2Fe/%C3%A9%25", safe)
        val duplicate = coordinator().duplicateManagedTab(safe)
        assertNotNull(duplicate)
        assertEquals(safe, duplicate!!.url)
        assertEquals(safe, SafeNavigationUrl.revalidate(duplicate.url))
        assertEquals("example.com", SafeNavigationUrl.domainLabel(duplicate.url))
    }

    // --- Commit gates ---

    @Test
    fun commitGate_blocksUnsafeSameWorkspacePrivateViolationAndStale() {
        val c = coordinator()
        assertTrue(
            c.shouldCommitMove(
                hasSafeUrl = true, sameWorkspace = false,
                sourceIsPrivate = false, destIsPrivate = false,
                sourceGeneration = 1L, writeGeneration = 1L,
                sourcePendingDelete = false, destWorkspaceFenced = false,
            ),
        )
        assertFalse(
            c.shouldCommitMove(
                hasSafeUrl = false, sameWorkspace = false,
                sourceIsPrivate = false, destIsPrivate = false,
                sourceGeneration = 1L, writeGeneration = 1L,
                sourcePendingDelete = false, destWorkspaceFenced = false,
            ),
        )
        assertFalse(
            c.shouldCommitMove(
                hasSafeUrl = true, sameWorkspace = true,
                sourceIsPrivate = false, destIsPrivate = false,
                sourceGeneration = 1L, writeGeneration = 1L,
                sourcePendingDelete = false, destWorkspaceFenced = false,
            ),
        )
        assertFalse(
            c.shouldCommitMove(
                hasSafeUrl = true, sameWorkspace = false,
                sourceIsPrivate = true, destIsPrivate = false,
                sourceGeneration = 1L, writeGeneration = 1L,
                sourcePendingDelete = false, destWorkspaceFenced = false,
            ),
        )
        assertFalse(
            c.shouldCommitMove(
                hasSafeUrl = true, sameWorkspace = false,
                sourceIsPrivate = false, destIsPrivate = false,
                sourceGeneration = 2L, writeGeneration = 1L,
                sourcePendingDelete = false, destWorkspaceFenced = false,
            ),
        )
        assertFalse(
            c.shouldCommitMove(
                hasSafeUrl = true, sameWorkspace = false,
                sourceIsPrivate = false, destIsPrivate = false,
                sourceGeneration = 1L, writeGeneration = 1L,
                sourcePendingDelete = true, destWorkspaceFenced = false,
            ),
        )
        assertFalse(
            c.shouldCommitMove(
                hasSafeUrl = true, sameWorkspace = false,
                sourceIsPrivate = false, destIsPrivate = false,
                sourceGeneration = 1L, writeGeneration = 1L,
                sourcePendingDelete = false, destWorkspaceFenced = true,
            ),
        )
    }

    @Test
    fun postCommit_sourceNeverRecreated() {
        assertFalse(coordinator().shouldRecreateSourceAfterCommit())
    }

    @Test
    fun preCommitFailure_messageIsCopyFree() {
        val msg = coordinator().moveFailedMessage()
        assertEquals("Tab could not be moved. Try again.", msg)
        assertFalse(msg.contains("http"))
    }

    // --- Marker recovery ---

    @Test
    fun markerReplay_hidesCommittedSourceBeforeExpose() {
        val c = coordinator()
        val dest = java.util.UUID.randomUUID()
        val source = java.util.UUID.randomUUID()
        val visible = c.applyMarkerReplay(listOf(dest, source), setOf(source))
        assertEquals(listOf(dest), visible)
    }

    // --- Batch ---

    @Test
    fun batchSummary_isCountOnly() {
        assertEquals("Moved 1 tab", WorkspaceManager.batchMoveSummary(1, 0))
        assertEquals("Moved 3 tabs", WorkspaceManager.batchMoveSummary(3, 0))
        assertEquals("1 tab could not be moved", WorkspaceManager.batchMoveSummary(0, 1))
        assertEquals("Moved 2 tabs, 1 could not be moved", WorkspaceManager.batchMoveSummary(2, 1))
        val summary = WorkspaceManager.batchMoveSummary(2, 1)
        assertFalse(summary.contains("http"))
    }

    @Test
    fun batchPartition_preservesPerTabIsolation() {
        val (ok, blocked) = coordinator().partitionBatchMove(2, 1)
        assertEquals(2, ok)
        assertEquals(1, blocked)
    }

    // --- Retry ---

    @Test
    fun destinationRowState_matchesSpecLabels() {
        val c = coordinator()
        assertEquals("Will reload", c.destinationRowState(hasSession = false, isReloading = false, loadFailed = false))
        assertEquals("Reloading", c.destinationRowState(hasSession = true, isReloading = false, loadFailed = false))
        assertEquals("Reloading", c.destinationRowState(hasSession = false, isReloading = true, loadFailed = false))
        assertEquals("Couldn't load", c.destinationRowState(hasSession = false, isReloading = false, loadFailed = true))
    }

    @Test
    fun retry_singleFlightAndStaleRejection() {
        val c = coordinator()
        assertTrue(c.shouldAllowRetry(retryInFlight = false, pendingDelete = false, removed = false))
        assertFalse(c.shouldAllowRetry(retryInFlight = true, pendingDelete = false, removed = false))
        assertFalse(c.shouldAllowRetry(retryInFlight = false, pendingDelete = true, removed = false))
        assertFalse(c.shouldAllowRetry(retryInFlight = false, pendingDelete = false, removed = true))
        assertTrue(c.isRetryStale(tabGeneration = 2L, retryGeneration = 1L, removed = false))
        assertTrue(c.isRetryStale(tabGeneration = 1L, retryGeneration = 1L, removed = true))
        assertFalse(c.isRetryStale(tabGeneration = 1L, retryGeneration = 1L, removed = false))
    }

    // --- Shared pins ---

    @Test
    fun pinGate_standardOnlyAndIdempotent() {
        val c = coordinator()
        assertTrue(c.shouldSetSharedPin(isPrivate = false, alreadyPinned = false))
        assertFalse(c.shouldSetSharedPin(isPrivate = true, alreadyPinned = false))
        assertFalse(c.shouldSetSharedPin(isPrivate = false, alreadyPinned = true))
        assertFalse(c.shouldCloseOriginalOnUnpin())
        assertFalse(c.pinCountsTowardBound())
        assertFalse(c.shouldInheritPinOnDuplicate())
        assertFalse(WorkspaceManager.canSharePin(true))
        assertTrue(WorkspaceManager.canSharePin(false))
    }

    @Test
    fun pinProjection_showsInEveryStandardWorkspaceNotPrivate() {
        val inputs = listOf(
            WorkspaceManager.SharedPinTabInput(
                tabId = "tab-1", domainLabel = "example.com",
                ownerWorkspaceId = "ws-a", ownerName = "Work",
                isPrivate = false, hidden = false, isSharedPinned = true,
            ),
            WorkspaceManager.SharedPinTabInput(
                tabId = "tab-2", domainLabel = "x.example",
                ownerWorkspaceId = "ws-a", ownerName = "Work",
                isPrivate = false, hidden = false, isSharedPinned = false,
            ),
            WorkspaceManager.SharedPinTabInput(
                tabId = "tab-3", domainLabel = "p.example",
                ownerWorkspaceId = "ws-p", ownerName = "Secret",
                isPrivate = true, hidden = false, isSharedPinned = true,
            ),
            WorkspaceManager.SharedPinTabInput(
                tabId = "tab-4", domainLabel = "h.example",
                ownerWorkspaceId = "ws-a", ownerName = "Work",
                isPrivate = false, hidden = true, isSharedPinned = true,
            ),
        )
        val shown = WorkspaceManager.projectSharedPins(inputs, activeWorkspaceIsPrivate = false)
        assertEquals(1, shown.size)
        assertEquals("tab-1", shown[0].tabId)
        assertEquals("example.com · Work", WorkspaceManager.sharedPinLabel(shown[0]))
        assertTrue(
            WorkspaceManager.projectSharedPins(inputs, activeWorkspaceIsPrivate = true).isEmpty(),
        )
    }

    @Test
    fun pinClearedOnPrivateMove_keptOnStandardMove() {
        val c = coordinator()
        assertTrue(c.shouldClearPinOnPrivateMove(true))
        assertFalse(c.shouldClearPinOnPrivateMove(false))
    }

    @Test
    fun commitGate_allowsStandardToPrivateAndPrivateToPrivate() {
        val c = coordinator()
        // Standard-to-private inverts persistence but still commits.
        assertTrue(
            c.shouldCommitMove(
                hasSafeUrl = true, sameWorkspace = false,
                sourceIsPrivate = false, destIsPrivate = true,
                sourceGeneration = 1L, writeGeneration = 1L,
                sourcePendingDelete = false, destWorkspaceFenced = false,
            ),
        )
        // Private-to-private stays in the same privacy class.
        assertTrue(
            c.shouldCommitMove(
                hasSafeUrl = true, sameWorkspace = false,
                sourceIsPrivate = true, destIsPrivate = true,
                sourceGeneration = 1L, writeGeneration = 1L,
                sourcePendingDelete = false, destWorkspaceFenced = false,
            ),
        )
    }

    @Test
    fun pinProjection_fallsBackForEmptyDomainAndOwner() {
        val inputs = listOf(
            WorkspaceManager.SharedPinTabInput(
                tabId = "tab-1", domainLabel = "",
                ownerWorkspaceId = "ws-a", ownerName = "",
                isPrivate = false, hidden = false, isSharedPinned = true,
            ),
        )
        val shown = WorkspaceManager.projectSharedPins(inputs, activeWorkspaceIsPrivate = false)
        assertEquals(1, shown.size)
        assertEquals("New Tab", shown[0].domainLabel)
        assertEquals("Untitled", shown[0].ownerName)
        assertEquals("New Tab · Untitled", WorkspaceManager.sharedPinLabel(shown[0]))
    }

    @Test
    fun duplicateTemplate_neverCarriesPinOrSession() {
        val dup = coordinator().duplicateManagedTab("https://example.com/a?x=1")
        assertNotNull(dup)
        assertFalse(dup!!.hasSession)
    }

    // --- Pin durability (repository level, in-memory fake DAO) ---

    private class FakePinDao : com.flowlynx.browser.storage.BrowserDao {
        val workspaces = LinkedHashMap<String, com.flowlynx.browser.storage.WorkspaceEntity>()
        val tabs = LinkedHashMap<String, com.flowlynx.browser.storage.TabEntity>()
        val markers = LinkedHashMap<String, com.flowlynx.browser.storage.TabDeletionMarker>()
        val pending = LinkedHashMap<String, com.flowlynx.browser.storage.TabPendingDismiss>()
        val workspaceMarkers =
            LinkedHashMap<String, com.flowlynx.browser.storage.WorkspaceDeletionMarker>()

        override fun observeWorkspaces(): kotlinx.coroutines.flow.Flow<List<com.flowlynx.browser.storage.WorkspaceEntity>> =
            kotlinx.coroutines.flow.flowOf(workspaces.values.sortedBy { it.sortOrder })

        override suspend fun listWorkspaces(): List<com.flowlynx.browser.storage.WorkspaceEntity> =
            workspaces.values.sortedBy { it.sortOrder }

        override suspend fun upsertWorkspace(workspace: com.flowlynx.browser.storage.WorkspaceEntity) {
            workspaces[workspace.id] = workspace
        }

        override suspend fun getWorkspace(workspaceId: String): com.flowlynx.browser.storage.WorkspaceEntity? =
            workspaces[workspaceId]

        override suspend fun deleteWorkspaceRow(workspaceId: String) {
            workspaces.remove(workspaceId)
        }

        override fun observeTabs(workspaceId: String): kotlinx.coroutines.flow.Flow<List<com.flowlynx.browser.storage.TabEntity>> =
            kotlinx.coroutines.flow.flowOf(
                tabs.values.filter { it.workspaceId == workspaceId }.sortedBy { it.sortOrder },
            )

        override suspend fun listTabs(workspaceId: String): List<com.flowlynx.browser.storage.TabEntity> =
            tabs.values.filter { it.workspaceId == workspaceId }.sortedBy { it.sortOrder }

        override suspend fun upsertTab(tab: com.flowlynx.browser.storage.TabEntity) {
            tabs[tab.id] = tab
        }

        override suspend fun upsertTabs(tabs: List<com.flowlynx.browser.storage.TabEntity>) {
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

        override suspend fun upsertDeletionMarker(marker: com.flowlynx.browser.storage.TabDeletionMarker) {
            markers[marker.id] = marker
        }

        override suspend fun getDeletionMarker(tabId: String): com.flowlynx.browser.storage.TabDeletionMarker? =
            markers[tabId]

        override suspend fun listDeletionMarkers(workspaceId: String): List<com.flowlynx.browser.storage.TabDeletionMarker> =
            markers.values.filter { it.workspaceId == workspaceId }

        override suspend fun listAllDeletionMarkers(): List<com.flowlynx.browser.storage.TabDeletionMarker> =
            markers.values.toList()

        override suspend fun deleteDeletionMarker(tabId: String) {
            markers.remove(tabId)
        }

        override suspend fun deleteMarkersForWorkspace(workspaceId: String) {
            markers.entries.removeIf { it.value.workspaceId == workspaceId }
        }

        override suspend fun bumpMarkerAttempts(tabId: String) {}

        override suspend fun upsertPendingDismiss(marker: com.flowlynx.browser.storage.TabPendingDismiss) {
            pending[marker.id] = marker
        }

        override suspend fun getPendingDismiss(tabId: String): com.flowlynx.browser.storage.TabPendingDismiss? =
            pending[tabId]

        override suspend fun listPendingDismisses(workspaceId: String): List<com.flowlynx.browser.storage.TabPendingDismiss> =
            pending.values.filter { it.workspaceId == workspaceId }

        override suspend fun listAllPendingDismisses(): List<com.flowlynx.browser.storage.TabPendingDismiss> =
            pending.values.toList()

        override suspend fun deletePendingDismiss(tabId: String) {
            pending.remove(tabId)
        }

        override suspend fun deletePendingDismissesForWorkspace(workspaceId: String) {
            pending.entries.removeIf { it.value.workspaceId == workspaceId }
        }

        override suspend fun bumpPendingDismissAttempts(tabId: String) {}

        override suspend fun getTab(tabId: String): com.flowlynx.browser.storage.TabEntity? =
            tabs[tabId]

        override suspend fun upsertWorkspaceMarker(marker: com.flowlynx.browser.storage.WorkspaceDeletionMarker) {
            workspaceMarkers[marker.id] = marker
        }

        override suspend fun getWorkspaceMarker(workspaceId: String): com.flowlynx.browser.storage.WorkspaceDeletionMarker? =
            workspaceMarkers[workspaceId]

        override suspend fun listWorkspaceMarkers(): List<com.flowlynx.browser.storage.WorkspaceDeletionMarker> =
            workspaceMarkers.values.toList()

        override suspend fun deleteWorkspaceMarker(workspaceId: String) {
            workspaceMarkers.remove(workspaceId)
        }

        override suspend fun bumpWorkspaceMarkerAttempts(workspaceId: String) {}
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
    fun pinFlag_survivesSnapshotResaveAndUnpinClears(): Unit = kotlinx.coroutines.runBlocking {
        val dao = FakePinDao()
        val repo = com.flowlynx.browser.storage.MetadataRepository(dao, kotlinx.coroutines.Dispatchers.Unconfined)
        val ids = repo.saveWorkspaceSnapshot(
            "ws", "W", "e",
            com.flowlynx.browser.storage.WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(
                com.flowlynx.browser.storage.TabSnapshot(
                    "https://a.example", "a.example", stableId = "tab-1", sharedPinned = true,
                ),
            ),
        )
        assertEquals(1, ids.size)
        assertTrue(dao.listTabs("ws").first().sharedPinned)
        // Resave without changes preserves the pin; unpin clears it.
        repo.saveWorkspaceSnapshot(
            "ws", "W", "e",
            com.flowlynx.browser.storage.WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(
                com.flowlynx.browser.storage.TabSnapshot(
                    "https://a.example", "a.example", stableId = "tab-1", sharedPinned = true,
                ),
            ),
        )
        assertTrue(dao.listTabs("ws").first().sharedPinned)
        repo.setTabSharedPinned("tab-1", false)
        assertFalse(dao.listTabs("ws").first().sharedPinned)
        // Private ids are never written.
        repo.setTabSharedPinned("tab-1", true, isPrivate = true)
        assertFalse(dao.listTabs("ws").first().sharedPinned)
    }

    @Test
    fun markedSource_neverResurrectsOnResave(): Unit = kotlinx.coroutines.runBlocking {
        val dao = FakePinDao()
        val repo = com.flowlynx.browser.storage.MetadataRepository(dao, kotlinx.coroutines.Dispatchers.Unconfined)
        val ids = repo.saveWorkspaceSnapshot(
            "ws", "W", "e",
            com.flowlynx.browser.storage.WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(
                com.flowlynx.browser.storage.TabSnapshot(
                    "https://a.example", "a.example", stableId = "tab-1", sharedPinned = true,
                ),
            ),
        )
        repo.markTabForDeletion(ids[0], "ws")
        // Stale snapshot must not resurrect the marked (moved-away) source.
        repo.saveWorkspaceSnapshot(
            "ws", "W", "e",
            com.flowlynx.browser.storage.WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(
                com.flowlynx.browser.storage.TabSnapshot(
                    "https://a.example", "a.example", stableId = "tab-1", sharedPinned = true,
                ),
            ),
        )
        assertTrue(repo.listVisibleTabs("ws").isEmpty())
    }

    @Test
    fun legacyPositionalResave_preservesPriorPin(): Unit = kotlinx.coroutines.runBlocking {
        val dao = FakePinDao()
        val repo = com.flowlynx.browser.storage.MetadataRepository(dao, kotlinx.coroutines.Dispatchers.Unconfined)
        // Pin a row directly, then resave via the legacy positional path
        // (null stableId): the prior flag must survive the rewrite.
        val ids = repo.saveWorkspaceSnapshot(
            "ws", "W", "e",
            com.flowlynx.browser.storage.WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(
                com.flowlynx.browser.storage.TabSnapshot(
                    "https://a.example", "a.example", stableId = "tab-1",
                ),
            ),
        )
        assertEquals(1, ids.size)
        repo.setTabSharedPinned("tab-1", true)
        assertTrue(dao.listTabs("ws").first().sharedPinned)
        repo.saveWorkspaceSnapshot(
            "ws", "W", "e",
            com.flowlynx.browser.storage.WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(
                com.flowlynx.browser.storage.TabSnapshot("https://a.example", "a.example"),
            ),
        )
        val rows = dao.listTabs("ws")
        assertEquals(1, rows.size)
        assertTrue(rows.first().sharedPinned)
    }
    @Test fun fencedSourceCannotCommitMove() {
        val coordinator = TabSessionCoordinator()
        assertFalse(coordinator.shouldCommitMove(true, false, false, false,
            1, 1, false, false, sourceWorkspaceFenced = true))
    }

}
