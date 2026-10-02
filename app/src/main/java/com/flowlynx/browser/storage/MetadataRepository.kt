package com.flowlynx.browser.storage

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.UUID

/** Safe fallback pair for one standard tab, derived via [SafeNavigationUrl]. */
data class TabSnapshot(
    val safeUrl: String,
    val domainLabel: String,
)

/**
 * Reactive structural-metadata store. All writes run on [ioDispatcher]
 * (off Main) with a 50 ms budget target; access timestamps are batched via
 * [touchTabs] so backgrounding/suspension costs one pass. Workspace deletes
 * use coordinated cleanup ([deleteWorkspace]), never raw cascade deletes.
 */
class MetadataRepository(
    private val dao: BrowserDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    fun observeWorkspaces(): Flow<List<WorkspaceEntity>> = dao.observeWorkspaces()

    fun observeTabs(workspaceId: String): Flow<List<TabEntity>> = dao.observeTabs(workspaceId)

    suspend fun saveWorkspace(workspace: WorkspaceEntity) = withContext(ioDispatcher) {
        dao.upsertWorkspace(workspace)
    }

    suspend fun saveTab(tab: TabEntity) = withContext(ioDispatcher) {
        dao.upsertTab(tab)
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
        val existing = dao.listTabs(workspaceId)
        val rows = tabs.mapIndexed { index, snapshot ->
            val reuse = existing.getOrNull(index)
            TabEntity(
                id = reuse?.id ?: UUID.randomUUID().toString(),
                workspaceId = workspaceId,
                sortOrder = index,
                safeUrl = snapshot.safeUrl,
                domainLabel = snapshot.domainLabel,
                createdAt = reuse?.createdAt ?: now,
                updatedAt = now,
                lastAccessedAt = reuse?.lastAccessedAt ?: now,
            )
        }
        dao.replaceTabs(workspaceId, rows)
        rows.map { it.id }
    }

    suspend fun seedDefaultWorkspace(
        workspaceId: String?,
        name: String,
        emoji: String,
        now: Long = System.currentTimeMillis(),
    ): String = withContext(ioDispatcher) {
        val existing = dao.listWorkspaces()
        if (existing.isNotEmpty()) return@withContext existing.first().id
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

    suspend fun touchTabs(tabIds: List<String>, accessedAt: Long = System.currentTimeMillis()) =
        withContext(ioDispatcher) {
            if (tabIds.isEmpty()) return@withContext
            dao.updateLastAccessedBulk(tabIds, accessedAt)
        }

    suspend fun deleteWorkspace(workspaceId: String) = withContext(ioDispatcher) {
        dao.deleteWorkspaceCoordinated(workspaceId)
    }

    suspend fun deleteTab(tabId: String) = withContext(ioDispatcher) {
        dao.deleteTab(tabId)
    }
}
