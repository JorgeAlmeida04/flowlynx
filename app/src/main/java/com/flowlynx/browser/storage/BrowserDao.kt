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
        deleteTabsForWorkspace(workspaceId)
        deleteWorkspaceRow(workspaceId)
    }
}
