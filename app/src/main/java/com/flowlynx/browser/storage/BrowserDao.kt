package com.flowlynx.browser.storage

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * Structural metadata access. The [ForeignKey.CASCADE] on tabs is a safety
 * net only: workspace deletes must go through [deleteWorkspaceCoordinated]
 * (via [MetadataRepository.deleteWorkspace]) so tab cleanup stays explicit
 * and observable. Never call [deleteWorkspaceRow] directly.
 */
@Dao
interface BrowserDao {

    @Query("SELECT * FROM workspaces ORDER BY sort_order ASC")
    fun observeWorkspaces(): Flow<List<WorkspaceEntity>>

    @Query("SELECT * FROM workspaces ORDER BY sort_order ASC")
    suspend fun listWorkspaces(): List<WorkspaceEntity>

    @Upsert
    suspend fun upsertWorkspace(workspace: WorkspaceEntity)

    @Query("SELECT * FROM workspaces WHERE id = :workspaceId")
    suspend fun getWorkspace(workspaceId: String): WorkspaceEntity?

    @Query("DELETE FROM workspaces WHERE id = :workspaceId")
    suspend fun deleteWorkspaceRow(workspaceId: String)

    @Query("SELECT * FROM tabs WHERE workspace_id = :workspaceId ORDER BY sort_order ASC")
    fun observeTabs(workspaceId: String): Flow<List<TabEntity>>

    @Query("SELECT * FROM tabs WHERE workspace_id = :workspaceId ORDER BY sort_order ASC")
    suspend fun listTabs(workspaceId: String): List<TabEntity>

    @Upsert
    suspend fun upsertTab(tab: TabEntity)

    @Upsert
    suspend fun upsertTabs(tabs: List<TabEntity>)

    @Query("DELETE FROM tabs WHERE workspace_id = :workspaceId")
    suspend fun deleteTabsForWorkspace(workspaceId: String)

    @Query("DELETE FROM tabs WHERE workspace_id = :workspaceId AND id NOT IN (:keepIds)")
    suspend fun deleteTabsExcept(workspaceId: String, keepIds: List<String>)

    @Query("DELETE FROM tabs WHERE id = :tabId")
    suspend fun deleteTab(tabId: String)

    @Query("UPDATE tabs SET last_accessed_at = :accessedAt WHERE id = :tabId")
    suspend fun updateLastAccessed(tabId: String, accessedAt: Long)

    @Query("UPDATE tabs SET last_accessed_at = :accessedAt WHERE id IN (:tabIds)")
    suspend fun updateLastAccessedBulk(tabIds: List<String>, accessedAt: Long)

    @Transaction
    suspend fun replaceTabs(workspaceId: String, tabs: List<TabEntity>) {
        if (tabs.isEmpty()) {
            deleteTabsForWorkspace(workspaceId)
        } else {
            deleteTabsExcept(workspaceId, tabs.map { it.id })
            upsertTabs(tabs)
        }
    }

    @Transaction
    suspend fun deleteWorkspaceCoordinated(workspaceId: String) {
        // Spec 6.3: origin permission overrides die with the workspace so a
        // recreated workspace never inherits stale grants.
        deletePermissionsForWorkspace(workspaceId)
        deleteTabsForWorkspace(workspaceId)
        deleteMarkersForWorkspace(workspaceId)
        // Orphan from 1.8 B9/E3: pending-dismiss holds for the deleted
        // workspace must go with it so a killed batch never resurrects rows.
        deletePendingDismissesForWorkspace(workspaceId)
        deleteWorkspaceRow(workspaceId)
    }

    // --- Durable deletion/ownership markers (replayed before tabs exposed). ---

    @Upsert
    suspend fun upsertDeletionMarker(marker: TabDeletionMarker)

    @Query("SELECT * FROM tab_deletion_markers WHERE id = :tabId")
    suspend fun getDeletionMarker(tabId: String): TabDeletionMarker?

    @Query("SELECT * FROM tab_deletion_markers WHERE workspace_id = :workspaceId")
    suspend fun listDeletionMarkers(workspaceId: String): List<TabDeletionMarker>

    @Query("SELECT * FROM tab_deletion_markers")
    suspend fun listAllDeletionMarkers(): List<TabDeletionMarker>

    @Query("DELETE FROM tab_deletion_markers WHERE id = :tabId")
    suspend fun deleteDeletionMarker(tabId: String)

    @Query("DELETE FROM tab_deletion_markers WHERE workspace_id = :workspaceId")
    suspend fun deleteMarkersForWorkspace(workspaceId: String)

    @Query("UPDATE tab_deletion_markers SET attempts = attempts + 1 WHERE id = :tabId")
    suspend fun bumpMarkerAttempts(tabId: String)

    @Query("SELECT * FROM tabs WHERE id = :tabId")
    suspend fun getTab(tabId: String): TabEntity?

    // --- Durable pending-dismiss markers (rolling Undo batch, story 1.8). ---
    // Standard tabs only; private pending state stays RAM-only and never
    // touches this table. Replayed before tabs are exposed as commits so a
    // killed batch never resurrects.

    @Upsert
    suspend fun upsertPendingDismiss(marker: TabPendingDismiss)

    @Query("SELECT * FROM tab_pending_dismiss WHERE id = :tabId")
    suspend fun getPendingDismiss(tabId: String): TabPendingDismiss?

    @Query("SELECT * FROM tab_pending_dismiss WHERE workspace_id = :workspaceId")
    suspend fun listPendingDismisses(workspaceId: String): List<TabPendingDismiss>

    @Query("SELECT * FROM tab_pending_dismiss")
    suspend fun listAllPendingDismisses(): List<TabPendingDismiss>

    @Query("DELETE FROM tab_pending_dismiss WHERE id = :tabId")
    suspend fun deletePendingDismiss(tabId: String)

    @Query("DELETE FROM tab_pending_dismiss WHERE workspace_id = :workspaceId")
    suspend fun deletePendingDismissesForWorkspace(workspaceId: String)

    @Query("UPDATE tab_pending_dismiss SET attempts = attempts + 1 WHERE id = :tabId")
    suspend fun bumpPendingDismissAttempts(tabId: String)

    // --- Durable workspace deletion tombstones (replayed before expose). ---
    // Standard metadata only: workspace UUID plus timestamps/retry counter.
    // No labels, emoji, URLs, or browsing state.

    @Upsert
    suspend fun upsertWorkspaceMarker(marker: WorkspaceDeletionMarker)

    @Query("SELECT * FROM workspace_deletion_markers WHERE id = :workspaceId")
    suspend fun getWorkspaceMarker(workspaceId: String): WorkspaceDeletionMarker?

    @Query("SELECT * FROM workspace_deletion_markers")
    suspend fun listWorkspaceMarkers(): List<WorkspaceDeletionMarker>

    @Query("DELETE FROM workspace_deletion_markers WHERE id = :workspaceId")
    suspend fun deleteWorkspaceMarker(workspaceId: String)

    @Query("UPDATE workspace_deletion_markers SET attempts = attempts + 1 WHERE id = :workspaceId")
    suspend fun bumpWorkspaceMarkerAttempts(workspaceId: String)

    // --- Spec 6.3 workspace-scoped origin permission overrides. ---
    // Standard decisions only (safe origin + capability + decision, no
    // URLs/titles/browsing data). Private overrides stay RAM-only in
    // PermissionStore and never reach these queries.

    @Upsert
    suspend fun upsertOriginPermission(permission: OriginPermissionEntity)

    @Query("SELECT * FROM origin_permissions WHERE workspace_id = :workspaceId AND origin = :origin AND capability = :capability")
    suspend fun getOriginPermission(workspaceId: String, origin: String, capability: String): OriginPermissionEntity?

    @Query("SELECT * FROM origin_permissions WHERE workspace_id = :workspaceId AND origin = :origin")
    suspend fun listOriginPermissions(workspaceId: String, origin: String): List<OriginPermissionEntity>

    @Query("DELETE FROM origin_permissions WHERE workspace_id = :workspaceId AND origin = :origin AND capability = :capability")
    suspend fun deleteOriginPermission(workspaceId: String, origin: String, capability: String)

    @Query("DELETE FROM origin_permissions WHERE workspace_id = :workspaceId")
    suspend fun deletePermissionsForWorkspace(workspaceId: String)
}
