package com.flowlynx.browser.workspaces

import com.flowlynx.browser.recovery.RecoveryQuality
import com.flowlynx.browser.recovery.RecoveryStorage
import com.flowlynx.browser.recovery.SessionCheckpointSanitizer
import com.flowlynx.browser.recovery.StartupRecovery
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

/**
 * Private RAM-only workspace matrix (spec 2-2): validation reuse, secure
 * preconditions, durable-rejection, close purge fencing, restart absence,
 * and context isolation. Pure JVM (no Android/Gecko).
 */
class PrivateWorkspaceTest {

    private class FakeAesGcm : RecoveryStorage.CryptoProvider {
        private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        override fun encrypt(plaintext: ByteArray, aad: ByteArray): RecoveryStorage.CryptoProvider.Payload {
            val nonce = ByteArray(12).also { java.security.SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
            cipher.updateAAD(aad)
            return RecoveryStorage.CryptoProvider.Payload(nonce, cipher.doFinal(plaintext))
        }
        override fun decrypt(nonce: ByteArray, ciphertext: ByteArray, aad: ByteArray): ByteArray? {
            return try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, nonce))
                cipher.updateAAD(aad)
                cipher.doFinal(ciphertext)
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun sanitizedState(): String = com.flowlynx.browser.recovery.RecoveryJson.stringify(
        linkedMapOf(
            "currentIndex" to 0,
            "history" to listOf(
                linkedMapOf(
                    "domain" to "example.com",
                    "scrollX" to 0L,
                    "scrollY" to 0L,
                    "url" to "https://example.com/a",
                    "zoom" to 1.0,
                ),
            ),
            "version" to 1,
        ),
    )

    // --- Validation reuse (same as standard) ---

    @Test
    fun privateValidation_matchesStandard() {
        assertEquals(WorkspaceManager.ERROR_BLANK_NAME, WorkspaceManager.validateWorkspaceInput("  ", "🔒"))
        assertEquals(WorkspaceManager.ERROR_BAD_EMOJI, WorkspaceManager.validateWorkspaceInput("Private", "ab"))
        assertNull(WorkspaceManager.validateWorkspaceInput("Private", "🔒"))
        assertNull(WorkspaceManager.validateWorkspaceInput("Private", ""))
    }

    @Test
    fun privateIdentity_constantsPresent() {
        assertEquals("private", WorkspaceManager.PRIVATE_BADGE)
        assertEquals("standard", WorkspaceManager.STANDARD_BADGE)
        assertTrue(WorkspaceManager.PRIVATE_LIFETIME_NOTICE.isNotBlank())
    }

    // --- Secure flag precondition (pure decision side) ---

    @Test
    fun privacyConversion_isForbidden() {
        assertTrue(WorkspaceManager.shouldBlockPrivacyConversion(false, true))
        assertTrue(WorkspaceManager.shouldBlockPrivacyConversion(true, false))
        assertFalse(WorkspaceManager.shouldBlockPrivacyConversion(false, false))
        assertFalse(WorkspaceManager.shouldBlockPrivacyConversion(true, true))
        val c = TabSessionCoordinator()
        assertTrue(c.shouldBlockPrivacyConversion(false, true))
        assertFalse(c.shouldBlockPrivacyConversion(true, true))
    }

    // --- Durable-rejection matrix ---

    @Test
    fun privateDurableWrites_rejectedBeforeSerialization() {
        assertFalse(WorkspaceManager.allowsPrivateDurableWrite(true))
        assertTrue(WorkspaceManager.allowsPrivateDurableWrite(false))
        val c = TabSessionCoordinator()
        assertTrue(c.shouldRejectPrivateWrite(true))
        assertFalse(c.shouldRejectPrivateWrite(false))
        assertTrue(c.shouldRejectPrivateWorkspaceWrite(true))
        assertFalse(c.shouldRejectPrivateWorkspaceWrite(false))
        assertFalse(c.shouldPersistPendingDismiss(true))
        assertTrue(c.shouldPersistPendingDismiss(false))
        assertFalse(c.shouldPersistAudioPin(true))
        assertFalse(
            c.shouldCommitCheckpoint(
                hasSanitizedState = true,
                isPrivate = true,
                tabGeneration = 1L,
                writeGeneration = 1L,
                pendingDelete = false,
            ),
        )
        assertTrue(
            c.shouldCommitCheckpoint(
                hasSanitizedState = true,
                isPrivate = false,
                tabGeneration = 1L,
                writeGeneration = 1L,
                pendingDelete = false,
            ),
        )
        // Selecting private leaves standard pointers unchanged.
        assertFalse(c.shouldUpdateStandardPointersOnSelect(true))
        assertTrue(c.shouldUpdateStandardPointersOnSelect(false))
        assertTrue(AppPreferences.shouldRejectPrivatePointer(true))
        assertFalse(AppPreferences.shouldRejectPrivatePointer(false))
        assertFalse(AppPreferences.shouldUpdatePointersOnSelect(true))
    }

    @Test
    fun recoveryLayers_rejectPrivate() {
        val dir = Files.createTempDirectory("sessions-private").toFile()
        val store = RecoveryStorage(dir, FakeAesGcm())
        val commit = store.commit(
            "550e8400-e29b-41d4-a716-446655440001", "ws-1", 1L, true, sanitizedState(),
        ) { true }
        assertTrue(commit is RecoveryStorage.CommitResult.Rejected)
        assertTrue(!File(dir, "550e8400-e29b-41d4-a716-446655440001.state").exists())
        val sanitized = SessionCheckpointSanitizer.sanitize(
            rawState = sanitizedState(),
            tabId = "550e8400-e29b-41d4-a716-446655440001",
            workspaceId = "ws-1",
            generation = 1L,
            engineBuild = SessionCheckpointSanitizer.SUPPORTED_ENGINE_BUILD,
            isPrivate = true,
        )
        assertTrue(sanitized is SessionCheckpointSanitizer.Result.ReloadOnly)
    }

    @Test
    fun pointerFallback_firstStandardByOrder() {
        assertEquals("ws-1", AppPreferences.resolvePointer(listOf("ws-1", "ws-2"), "missing"))
        assertEquals("ws-1", AppPreferences.resolvePointer(listOf("ws-1", "ws-2"), null))
        assertNull(AppPreferences.resolvePointer(emptyList(), null))
        assertEquals("ws-1", StartupRecovery.resolveFirstByOrder(listOf("ws-1"), "private-id"))
    }

    // --- Close purge fencing ---

    @Test
    fun privateClose_fencesWriters() {
        val c = TabSessionCoordinator()
        assertTrue(c.canClosePrivateWorkspace())
        assertTrue(WorkspaceManager.canClosePrivateWorkspace())
        c.fenceWorkspaceDelete("private-ws")
        assertTrue(c.isWorkspaceFenced("private-ws"))
        assertFalse(c.isWorkspaceFenced("standard-ws"))
    }

    @Test
    fun lastStandardGuard_isStandardScoped() {
        // One standard left is blocked even with private rows present.
        assertTrue(WorkspaceManager.shouldBlockStandardDelete(1))
        assertTrue(WorkspaceManager.shouldBlockStandardDelete(0))
        assertFalse(WorkspaceManager.shouldBlockStandardDelete(2))
    }

    // --- Restart absence ---

    @Test
    fun restartAbsence_privateNeverSelected() {
        // Only standard ids hydrate; a stored private pointer falls back.
        val orderedStandard = listOf("ws-1", "ws-2")
        assertEquals("ws-1", StartupRecovery.resolveFirstByOrder(orderedStandard, "private-ws"))
        assertNull(StartupRecovery.resolveFirstByOrder(emptyList(), "private-ws"))
    }

    @Test
    fun foregroundRestore_skipsPrivate() {
        val decision = StartupRecovery.decideForegroundRestore(
            hasTab = true,
            pendingDelete = false,
            isPrivate = true,
            hasSession = false,
            hasCheckpointFile = true,
            hasLiveStateCopy = true,
            currentUrl = "https://example.com/a",
            fallbackUrl = "https://example.com/a",
        )
        assertTrue(decision is StartupRecovery.ForegroundRestoreDecision.Skip)
    }

    // --- Isolation ---

    @Test
    fun isolation_classifyRecoveryIndependentOfResidency() {
        val c = TabSessionCoordinator()
        assertEquals(RecoveryQuality.CHECKPOINT, c.classifyRecovery(true, true))
        assertEquals(RecoveryQuality.RELOAD_ONLY, c.classifyRecovery(false, true))
        assertEquals(RecoveryQuality.NONE, c.classifyRecovery(false, false))
    }

    @Test
    fun repositoryGate_rejectsPrivateBeforeDao() {
        // Gate is pure: private writes rejected without touching DAO.
        // MetadataRepository delegates to WorkspaceManager.allowlist.
        assertFalse(WorkspaceManager.allowsPrivateDurableWrite(true))
        assertTrue(WorkspaceManager.allowsPrivateDurableWrite(false))
    }

    // --- Snapshot projection: mixed fixture (production wiring) ---

    @Test
    fun metadataSnapshotProjection_excludesPrivateWorkspacesTabsAndPointers() {
        val standard = WorkspaceManager.SnapshotWorkspaceInput(
            id = "ws-1",
            name = "Work",
            emoji = "💼",
            sortOrder = 0,
            isPrivate = false,
            tabs = listOf(
                WorkspaceManager.SnapshotTabInput("t1", "https://a.example", "a.example", isPrivate = false, hidden = false),
                WorkspaceManager.SnapshotTabInput("t2", "https://b.example", "b.example", isPrivate = true, hidden = false),
                WorkspaceManager.SnapshotTabInput("t3", "https://c.example", "c.example", isPrivate = false, hidden = true),
            ),
            activeTabStableId = "t1",
            activeTabIsPrivate = false,
        )
        val privateWs = WorkspaceManager.SnapshotWorkspaceInput(
            id = "ws-priv",
            name = "Private",
            emoji = "🔒",
            sortOrder = 1,
            isPrivate = true,
            tabs = listOf(
                WorkspaceManager.SnapshotTabInput("p1", "https://p.example", "p.example", isPrivate = true, hidden = false),
            ),
            activeTabStableId = "p1",
            activeTabIsPrivate = true,
        )
        // Active workspace is private: no workspace/tab/pointer persists for
        // it, and the active pointer stays null (last-standard unchanged).
        val (projected, activeId) = WorkspaceManager.projectStandardSnapshot(
            listOf(standard, privateWs), "ws-priv", true,
        )
        assertEquals(1, projected.size)
        assertEquals("ws-1", projected[0].id)
        assertEquals(0, projected[0].sortOrder)
        assertEquals(listOf("t1"), projected[0].tabs.map { it.stableId })
        assertEquals("t1", projected[0].activeTabStableId)
        assertNull(activeId)
        // Active workspace is standard: the pointer follows it.
        val (_, activeStd) = WorkspaceManager.projectStandardSnapshot(
            listOf(standard, privateWs), "ws-1", false,
        )
        assertEquals("ws-1", activeStd)
        // A private active tab inside a standard workspace never persists as pointer.
        val privateActive = standard.copy(activeTabStableId = "t2", activeTabIsPrivate = true)
        val (privateActiveProjected, _) = WorkspaceManager.projectStandardSnapshot(
            listOf(privateActive), "ws-1", false,
        )
        assertNull(privateActiveProjected[0].activeTabStableId)
        assertEquals(listOf("t1"), privateActiveProjected[0].tabs.map { it.stableId })
    }

    // --- Repository guarded writes: fake DAO, isPrivate=true changes nothing ---

    private class FakePrivateDao : BrowserDao {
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
    fun repositoryGuardedWrites_withPrivateTrue_changeNothing(): Unit = runBlocking {
        val dao = FakePrivateDao()
        val repo = MetadataRepository(dao, Dispatchers.Unconfined)
        repo.saveWorkspace(
            WorkspaceEntity("ws-priv", "P", "🔒", WorkspaceEntity.THEME_SYSTEM, 0, 0L, 0L),
            isPrivate = true,
        )
        repo.saveTab(
            TabEntity("tab-priv", "ws-priv", 0, "https://a.example", "a.example", 0L, 0L, 0L),
            isPrivate = true,
        )
        val rows = repo.saveWorkspaceSnapshot(
            "ws-priv", "P", "🔒", WorkspaceEntity.THEME_SYSTEM, 0,
            listOf(TabSnapshot("https://a.example", "a.example", stableId = "tab-priv")),
            isPrivate = true,
        )
        assertTrue(rows.isEmpty())
        repo.markTabForDeletion("tab-priv", "ws-priv", isPrivate = true)
        repo.markTabPendingDismiss("tab-priv", "ws-priv", isPrivate = true)
        repo.markWorkspaceForDeletion("ws-priv", isPrivate = true)
        assertTrue(dao.workspaces.isEmpty())
        assertTrue(dao.tabs.isEmpty())
        assertTrue(dao.markers.isEmpty())
        assertTrue(dao.pending.isEmpty())
        assertTrue(dao.workspaceMarkers.isEmpty())
        // Control: standard writes land.
        repo.saveWorkspace(
            WorkspaceEntity("ws-1", "S", "💼", WorkspaceEntity.THEME_SYSTEM, 0, 0L, 0L),
            isPrivate = false,
        )
        assertEquals(1, dao.workspaces.size)
        repo.markTabPendingDismiss("tab-1", "ws-1", isPrivate = false)
        assertEquals(1, dao.pending.size)
    }

    // --- Preferences guarded writes: pure next-value (DataStore delegates) ---

    @Test
    fun privatePointerWrites_leaveStandardUnchanged() {
        assertEquals("ws-1", AppPreferences.nextActiveWorkspacePointer("ws-1", "ws-priv", true))
        assertNull(AppPreferences.nextActiveWorkspacePointer(null, "ws-priv", true))
        assertEquals("ws-priv", AppPreferences.nextActiveWorkspacePointer("ws-1", "ws-priv", false))
        assertNull(AppPreferences.nextActiveWorkspacePointer("ws-1", null, false))
        assertEquals("t1", AppPreferences.nextActiveTabPointer("t1", "t-priv", true))
        assertNull(AppPreferences.nextActiveTabPointer(null, "t-priv", true))
        assertEquals("t-priv", AppPreferences.nextActiveTabPointer("t1", "t-priv", false))
        assertTrue(AppPreferences.shouldRejectPrivatePointer(true))
        assertFalse(AppPreferences.shouldRejectPrivatePointer(false))
    }
}
