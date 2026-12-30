package com.flowlynx.browser.storage

import com.flowlynx.browser.permissions.SitePermissions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Spec 6.3 store pins: workspace scope, reset-to-Ask, private RAM-only. */
class PermissionStoreTest {

    private class FakeDao : BrowserDao {
        var deletes = 0
        var failDeletes = false
        val permissions = mutableMapOf<Triple<String, String, String>, OriginPermissionEntity>()

        override fun observeWorkspaces(): Flow<List<WorkspaceEntity>> = flowOf(emptyList())
        override suspend fun listWorkspaces(): List<WorkspaceEntity> = emptyList()
        override suspend fun upsertWorkspace(workspace: WorkspaceEntity) = Unit
        override suspend fun getWorkspace(workspaceId: String): WorkspaceEntity? = null
        override suspend fun deleteWorkspaceRow(workspaceId: String) = Unit
        override fun observeTabs(workspaceId: String): Flow<List<TabEntity>> = flowOf(emptyList())
        override suspend fun listTabs(workspaceId: String): List<TabEntity> = emptyList()
        override suspend fun upsertTab(tab: TabEntity) = Unit
        override suspend fun upsertTabs(tabs: List<TabEntity>) = Unit
        override suspend fun deleteTabsForWorkspace(workspaceId: String) = Unit
        override suspend fun deleteTabsExcept(workspaceId: String, keepIds: List<String>) = Unit
        override suspend fun deleteTab(tabId: String) = Unit
        override suspend fun updateLastAccessed(tabId: String, accessedAt: Long) = Unit
        override suspend fun updateLastAccessedBulk(tabIds: List<String>, accessedAt: Long) = Unit
        override suspend fun replaceTabs(workspaceId: String, tabs: List<TabEntity>) = Unit
        override suspend fun deleteWorkspaceCoordinated(workspaceId: String) {
            deletePermissionsForWorkspace(workspaceId)
        }
        override suspend fun upsertDeletionMarker(marker: TabDeletionMarker) = Unit
        override suspend fun getDeletionMarker(tabId: String): TabDeletionMarker? = null
        override suspend fun listDeletionMarkers(workspaceId: String): List<TabDeletionMarker> = emptyList()
        override suspend fun listAllDeletionMarkers(): List<TabDeletionMarker> = emptyList()
        override suspend fun deleteDeletionMarker(tabId: String) = Unit
        override suspend fun deleteMarkersForWorkspace(workspaceId: String) = Unit
        override suspend fun bumpMarkerAttempts(tabId: String) = Unit
        override suspend fun getTab(tabId: String): TabEntity? = null
        override suspend fun upsertPendingDismiss(marker: TabPendingDismiss) = Unit
        override suspend fun getPendingDismiss(tabId: String): TabPendingDismiss? = null
        override suspend fun listPendingDismisses(workspaceId: String): List<TabPendingDismiss> = emptyList()
        override suspend fun listAllPendingDismisses(): List<TabPendingDismiss> = emptyList()
        override suspend fun deletePendingDismiss(tabId: String) = Unit
        override suspend fun deletePendingDismissesForWorkspace(workspaceId: String) = Unit
        override suspend fun bumpPendingDismissAttempts(tabId: String) = Unit
        override suspend fun upsertWorkspaceMarker(marker: WorkspaceDeletionMarker) = Unit
        override suspend fun getWorkspaceMarker(workspaceId: String): WorkspaceDeletionMarker? = null
        override suspend fun listWorkspaceMarkers(): List<WorkspaceDeletionMarker> = emptyList()
        override suspend fun deleteWorkspaceMarker(workspaceId: String) = Unit
        override suspend fun bumpWorkspaceMarkerAttempts(workspaceId: String) = Unit
        override suspend fun upsertOriginPermission(permission: OriginPermissionEntity) {
            permissions[Triple(permission.workspaceId, permission.origin, permission.capability)] = permission
        }
        override suspend fun getOriginPermission(workspaceId: String, origin: String, capability: String): OriginPermissionEntity? =
            permissions[Triple(workspaceId, origin, capability)]
        override suspend fun listOriginPermissions(workspaceId: String, origin: String): List<OriginPermissionEntity> =
            permissions.filter { it.key.first == workspaceId && it.key.second == origin }.values.toList()
        override suspend fun deleteOriginPermission(workspaceId: String, origin: String, capability: String) {
            permissions.remove(Triple(workspaceId, origin, capability))
        }
        override suspend fun deletePermissionsForWorkspace(workspaceId: String) {
            deletes++
            check(!failDeletes) { "synthetic permission-delete failure" }
            permissions.keys.removeAll { it.first == workspaceId }
        }
        // Spec 6.4 purge markers (no tab rows in this fake: history clearing is a no-op).
        val purgeMarkers = mutableMapOf<String, BrowsingDataPurgeMarker>()
        override suspend fun clearHistoryUrlsForWorkspace(workspaceId: String) = Unit
        override suspend fun clearHistoryUrlsForAll() = Unit
        override suspend fun upsertPurgeMarker(marker: BrowsingDataPurgeMarker) {
            purgeMarkers[marker.id] = marker
        }
        override suspend fun getPurgeMarker(scopeKey: String): BrowsingDataPurgeMarker? =
            purgeMarkers[scopeKey]
        override suspend fun listPurgeMarkers(): List<BrowsingDataPurgeMarker> =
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
    }

    @Test
    fun crossWorkspaceGrantNeverAuthorizesOther() = runBlocking {
        val dao = FakeDao()
        val store = PermissionStore(dao)
        store.save("ws-a", "https://example.com/page?q=1", SitePermissions.Capability.CAMERA, SitePermissions.Decision.ALLOW)
        assertEquals(SitePermissions.Decision.ALLOW, store.decision("ws-a", "https://example.com/other", SitePermissions.Capability.CAMERA))
        assertNull(store.decision("ws-b", "https://example.com/other", SitePermissions.Capability.CAMERA))
    }

    @Test
    fun encodedPathPermission_usesOnlyValidatedOrigin() = runBlocking {
        val dao = FakeDao()
        val store = PermissionStore(dao)
        store.save("ws", "https://[2001:db8::1]:8443/a%3Fb%23c%20d%2Fe/%C3%A9%25?q=1#route",
            SitePermissions.Capability.CAMERA, SitePermissions.Decision.ALLOW)
        assertEquals("https://[2001:db8::1]:8443", dao.permissions.values.single().origin)
        assertEquals(SitePermissions.Decision.ALLOW, store.decision("ws",
            "https://[2001:db8::1]:8443/other", SitePermissions.Capability.CAMERA))
        store.save("ws", "https://user:pass@example.com", SitePermissions.Capability.CAMERA,
            SitePermissions.Decision.ALLOW)
        store.save("ws", "https://example.com/%GG", SitePermissions.Capability.CAMERA,
            SitePermissions.Decision.ALLOW)
        assertEquals(1, dao.permissions.size)
    }

    @Test
    fun resetReturnsToAsk() = runBlocking {
        val dao = FakeDao()
        val store = PermissionStore(dao)
        store.save("ws-a", "https://example.com/", SitePermissions.Capability.MICROPHONE, SitePermissions.Decision.BLOCK)
        store.reset("ws-a", "https://example.com/", SitePermissions.Capability.MICROPHONE)
        assertNull(store.decision("ws-a", "https://example.com/", SitePermissions.Capability.MICROPHONE))
    }

    @Test
    fun privateOverridesStayRamOnly() = runBlocking {
        val dao = FakeDao()
        val store = PermissionStore(dao)
        assertTrue(store.shouldRejectPrivateWrite(true))
        store.save("ws-a", "https://example.com/", SitePermissions.Capability.GEOLOCATION, SitePermissions.Decision.ALLOW, isPrivate = true)
        assertTrue(dao.permissions.isEmpty())
        assertEquals(SitePermissions.Decision.ALLOW, store.decision("ws-a", "https://example.com/", SitePermissions.Capability.GEOLOCATION, isPrivate = true))
        assertNull(store.decision("ws-a", "https://example.com/", SitePermissions.Capability.GEOLOCATION, isPrivate = false))
    }

    @Test
    fun unsafeOriginStoresNothing() = runBlocking {
        val dao = FakeDao()
        val store = PermissionStore(dao)
        store.save("ws-a", "chrome://geckoview/content/config.xhtml", SitePermissions.Capability.CAMERA, SitePermissions.Decision.ALLOW)
        assertTrue(dao.permissions.isEmpty())
        assertNull(store.decision("ws-a", "chrome://geckoview/content/config.xhtml", SitePermissions.Capability.CAMERA))
    }

    @Test
    fun siteSettingsReadsOriginDecisions() = runBlocking {
        val dao = FakeDao()
        val store = PermissionStore(dao)
        store.save("ws-a", "https://example.com/page", SitePermissions.Capability.CAMERA, SitePermissions.Decision.ALLOW)
        store.save("ws-a", "https://example.com/page", SitePermissions.Capability.MICROPHONE, SitePermissions.Decision.BLOCK)
        val states = store.decisionsForOrigin("ws-a", "https://example.com/other")
        assertEquals(SitePermissions.Decision.ALLOW, states[SitePermissions.Capability.CAMERA])
        assertEquals(SitePermissions.Decision.BLOCK, states[SitePermissions.Capability.MICROPHONE])
        assertNull(states[SitePermissions.Capability.GEOLOCATION])
    }

    @Test
    fun clearWorkspaceDropsDurableAndRam() = runBlocking {
        val dao = FakeDao()
        val store = PermissionStore(dao)
        store.save("ws-a", "https://example.com/", SitePermissions.Capability.CAMERA, SitePermissions.Decision.ALLOW)
        store.save("ws-b", "https://example.com/", SitePermissions.Capability.CAMERA, SitePermissions.Decision.BLOCK)
        store.save("ws-a", "https://example.com/", SitePermissions.Capability.MICROPHONE, SitePermissions.Decision.ALLOW, isPrivate = true)
        store.clearWorkspace("ws-a")
        assertNull(store.decision("ws-a", "https://example.com/", SitePermissions.Capability.CAMERA))
        assertNull(store.decision("ws-a", "https://example.com/", SitePermissions.Capability.MICROPHONE, isPrivate = true))
        assertTrue(dao.permissions.keys.none { it.first == "ws-a" })
        assertEquals(SitePermissions.Decision.BLOCK, store.decision("ws-b", "https://example.com/", SitePermissions.Capability.CAMERA))
    }
    @Test fun privateScopedClearNeverReachesDaoAndStandardDeletionFailurePropagates(): Unit = runBlocking {
        val dao = FakeDao()
        val store = PermissionStore(dao)
        val capability = SitePermissions.Capability.CAMERA
        store.save("private", "https://example.com", capability, SitePermissions.Decision.ALLOW, isPrivate = true)
        store.save("other", "https://example.com", capability, SitePermissions.Decision.ALLOW, isPrivate = true)
        store.clearWorkspace("private", isPrivate = true)
        assertEquals(0, dao.deletes)
        assertNull(store.decision("private", "https://example.com", capability, isPrivate = true))
        assertEquals(SitePermissions.Decision.ALLOW, store.decision("other", "https://example.com", capability, isPrivate = true))
        dao.failDeletes = true
        assertTrue(runCatching { store.clearWorkspace("standard") }.isFailure)
        assertEquals(1, dao.deletes)
    }

}
