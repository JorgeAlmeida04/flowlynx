package com.flowlynx.browser.tabs

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/**
 * Rolling pending-dismiss batch (story 1.8, pure JVM): single banner
 * roll-up, monotonic window reset, saved-order restore without stealing a
 * newer selection, emptied-workspace reselect, pool residency with no extra
 * slot, commit-vs-undo fencing, no-audio-resume, and private-RAM-only.
 */
class PendingDismissBatchTest {

    private fun coordinator() = TabSessionCoordinator()

    @Test
    fun banner_singleAndBatch() {
        val c = coordinator()
        assertEquals("Tab closed · UNDO", c.undoBannerForCount(1))
        assertEquals("2 tabs closed · UNDO ALL", c.undoBannerForCount(2))
        assertEquals("UNDO", c.undoActionLabelForCount(1))
        assertEquals("UNDO ALL", c.undoActionLabelForCount(3))
    }

    @Test
    fun window_resetsPerDismissAndExpires() {
        val c = coordinator()
        val first = c.undoExpiryForDismiss(10_000L)
        assertEquals(14_000L, first)
        assertFalse(c.isUndoExpired(13_999L, first))
        assertTrue(c.isUndoExpired(14_000L, first))
        // Rolling: second dismiss while pending resets the window.
        val rolled = c.undoExpiryForDismiss(12_000L)
        assertEquals(16_000L, rolled)
        assertFalse(c.isUndoExpired(14_000L, rolled))
    }

    private val a = UUID.randomUUID()
    private val b = UUID.randomUUID()
    private val c = UUID.randomUUID()
    private val d = UUID.randomUUID()

    @Test fun rollingShortenedListClosesRetainIdentityOrder() {
        val coordinator = coordinator()
        val original = listOf(a, b, c, d)
        for (dismissals in listOf(listOf(b, c), listOf(c, b), listOf(d, a, c, b))) {
            val visible = original.toMutableList()
            var saved = emptyList<UUID>()
            val held = mutableSetOf<UUID>()
            for (id in dismissals) {
                saved = coordinator.extendDismissOrder(saved, visible)
                // Production removes from the already shortened list.
                visible.removeAt(visible.indexOf(id))
                held.add(id)
            }
            assertEquals(original, coordinator.restoreDismissedOrder(saved, visible, held))
        }
    }

    @Test fun insertedTabsAndVisibleReorderKeepTheirCurrentOrder() {
        val coordinator = coordinator()
        val fresh = UUID.randomUUID()
        val saved = coordinator.extendDismissOrder(listOf(a, b, c, d), listOf(a, fresh, d))
        assertEquals(listOf(a, b, c, fresh, d),
            coordinator.restoreDismissedOrder(saved, listOf(a, fresh, d), setOf(b, c)))
        val reordered = coordinator.restoreDismissedOrder(saved, listOf(d, fresh, a), setOf(b, c))
        assertEquals(listOf(d, fresh, a), reordered.filterNot { it == b || it == c })
        assertTrue(reordered.indexOf(b) < reordered.indexOf(c))
        // New batch captures current identities, with no previous batch metadata.
        assertEquals(reordered, coordinator.restoreDismissedOrder(reordered, reordered.filterNot { it == d }, setOf(d)))
    }

    @Test fun reorderedAnchorsCannotReverseHeldOrder() {
        val e = UUID.randomUUID()
        val restored = coordinator().restoreDismissedOrder(listOf(a, b, c, d, e), listOf(e, c, a), setOf(b, d))
        assertEquals(listOf(e, c, a), restored.filterNot { it == b || it == d })
        assertEquals(listOf(b, d), restored.filter { it == b || it == d })
    }

    @Test(timeout = 2000) fun largeFullyDismissedBatchRestoresInLinearOrder() {
        val original = List(20_000) { UUID(0L, it.toLong()) }
        assertEquals(original, coordinator().restoreDismissedOrder(original, emptyList(), original.toSet()))
    }

    @Test fun selectionFollowsIdentityAndAdjacentSurvivor() {
        val coordinator = coordinator()
        val before = listOf(a, b, c)
        assertEquals(b, coordinator.selectAfterDismiss(before, b, listOf(b, c)))
        assertEquals(c, coordinator.selectAfterDismiss(before, b, listOf(a, c)))
        assertEquals(a, coordinator.selectAfterDismiss(before, c, listOf(a)))
        assertNull(coordinator.selectAfterDismiss(before, b, emptyList()))
    }

    @Test
    fun active_preservedUnlessEmptied() {
        val c = coordinator()
        val current = UUID.randomUUID()
        val restored = UUID.randomUUID()
        // Non-empty workspace keeps the newer selection.
        assertEquals(
            current,
            c.selectActiveOnUndo(current, hadVisibleBeforeUndo = true, emptiedActiveId = restored, firstRestoredId = restored),
        )
        // Emptied workspace selects the previously active restored tab.
        val prior = UUID.randomUUID()
        assertEquals(
            prior,
            c.selectActiveOnUndo(null, hadVisibleBeforeUndo = false, emptiedActiveId = prior, firstRestoredId = restored),
        )
        // Unknown prior active falls back to the first restored entry.
        assertEquals(
            restored,
            c.selectActiveOnUndo(null, hadVisibleBeforeUndo = false, emptiedActiveId = null, firstRestoredId = restored),
        )
        assertNull(
            c.selectActiveOnUndo(null, hadVisibleBeforeUndo = false, emptiedActiveId = null, firstRestoredId = null),
        )
    }

    @Test
    fun residency_pendingCountsWithNoExtraSlot() {
        val c = coordinator()
        val tabs = listOf(
            TabSessionCoordinator.ManagedTab(hasSession = true, lastActiveSeq = 1L),
            TabSessionCoordinator.ManagedTab(hasSession = true, pendingDismiss = true, lastActiveSeq = 0L),
            TabSessionCoordinator.ManagedTab(hasSession = false, pendingDismiss = true, lastActiveSeq = 2L),
        )
        // Live pending holds stay resident; suspended holds do not.
        assertEquals(2, c.residentCount(tabs))
        assertEquals(2, c.pendingDismissCount(tabs))
        // Visible lists hide both delete and dismiss holds.
        assertEquals(1, c.visibleTabs(tabs).size)
        // Pool victim may be a pending hold (oldest eligible, no exemption).
        val active = tabs[0].id
        val victim = c.selectEvictionCandidate(tabs, active)
        assertTrue(victim != null && victim!!.pendingDismiss)
    }

    @Test
    fun fencing_undoInvalidatesCommit() {
        val c = coordinator()
        val epoch = c.beginDismissBatch()
        assertFalse(c.isDismissStale(epoch))
        assertTrue(c.shouldCommitPending(wasUndone = false, epochStale = false))
        assertFalse(c.shouldCommitPending(wasUndone = true, epochStale = false))
        assertFalse(c.shouldCommitPending(wasUndone = false, epochStale = true))
        c.invalidateDismissBatch()
        assertTrue(c.isDismissStale(epoch))
    }

    @Test
    fun audio_neverAutoResumesOnUndo() {
        assertFalse(coordinator().shouldResumeAudioOnUndoRestore())
    }

    @Test
    fun privacy_pendingDismissStandardDurablePrivateRamOnly() {
        val c = coordinator()
        assertTrue(c.shouldPersistPendingDismiss(isPrivate = false))
        assertFalse(c.shouldPersistPendingDismiss(isPrivate = true))
        assertTrue(c.shouldRejectPrivateWrite(true))
    }

    private class FakePendingDao : com.flowlynx.browser.storage.BrowserDao {
        val workspaces = LinkedHashMap<String, com.flowlynx.browser.storage.WorkspaceEntity>()
        val tabs = LinkedHashMap<String, com.flowlynx.browser.storage.TabEntity>()
        val markers = LinkedHashMap<String, com.flowlynx.browser.storage.TabDeletionMarker>()
        val pending = LinkedHashMap<String, com.flowlynx.browser.storage.TabPendingDismiss>()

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
            kotlinx.coroutines.flow.flowOf(tabs.values.filter { it.workspaceId == workspaceId }.sortedBy { it.sortOrder })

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

        override suspend fun getTab(tabId: String): com.flowlynx.browser.storage.TabEntity? = tabs[tabId]

        // Workspace tombstones (story 2.1).
        val workspaceMarkers = LinkedHashMap<String, com.flowlynx.browser.storage.WorkspaceDeletionMarker>()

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
    fun markerReplay_pendingHiddenUntilCommitOrUndo(): Unit = runBlocking {
        // Repository-level: pending ids hide from visible but retain rows.
        val dao = FakePendingDao()
        val repo = com.flowlynx.browser.storage.MetadataRepository(dao, kotlinx.coroutines.Dispatchers.Unconfined)
        repo.saveWorkspaceSnapshot(
            "ws", "W", "e", com.flowlynx.browser.storage.WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(
                com.flowlynx.browser.storage.TabSnapshot("https://a.example", "a.example", stableId = "id-a"),
                com.flowlynx.browser.storage.TabSnapshot("https://b.example", "b.example", stableId = "id-b"),
            ),
        )
        repo.markTabPendingDismiss("id-a", "ws", 0)
        // Hidden from visible, row retained for Undo.
        assertEquals(listOf("id-b"), repo.listVisibleTabs("ws").map { it.id })
        assertTrue(dao.tabs.containsKey("id-a"))
        // Undo clears the hold; commit path deletes the row.
        repo.clearPendingDismiss("id-a")
        assertEquals(2, repo.listVisibleTabs("ws").size)
        repo.markTabPendingDismiss("id-a", "ws", 0)
        val pending = repo.replayPendingDismisses("ws")
        assertEquals(listOf("id-a"), pending.map { it.id })
        repo.markTabForDeletion("id-a", "ws")
        repo.removeDeletedTabRow("id-a")
        repo.clearDeletionMarker("id-a")
        repo.clearPendingDismiss("id-a")
        assertTrue(repo.pendingDismissIds("ws").isEmpty())
    }
}
