package com.flowlynx.browser.storage

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Structural tab metadata only: UUID key, owning workspace UUID, order,
 * safe fallback URL plus domain label, and timestamps.
 *
 * The fallback URL is produced by [SafeNavigationUrl] (no userinfo, query,
 * fragment, or credentials) and must pass [SafeNavigationUrl.revalidate]
 * before any navigation. Full URLs, titles, and private state are never
 * stored here.
 */
@Entity(
    tableName = "tabs",
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspace_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["workspace_id"]),
        Index(value = ["workspace_id", "sort_order"]),
    ],
)
data class TabEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "workspace_id")
    val workspaceId: String,
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int,
    @ColumnInfo(name = "safe_url")
    val safeUrl: String = "",
    @ColumnInfo(name = "domain_label")
    val domainLabel: String = "",
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "last_accessed_at")
    val lastAccessedAt: Long,
    /**
     * Shared-pin flag (story 2.5): structural metadata on the standard tab,
     * distinct from audio residency. No URLs/titles/browsing state.
     */
    @ColumnInfo(name = "shared_pinned")
    val sharedPinned: Boolean = false,
    /**
     * Spec 6.2 per-tab Desktop Site override: standard tabs only, never a
     * URL/UA string (a Boolean mode flag). Private tabs never write here.
     */
    @ColumnInfo(name = "desktop_site")
    val desktopSite: Boolean = false,
    @ColumnInfo(name = "checkpoint_revision", defaultValue = "0")
    val checkpointRevision: Long = 0L,
    @ColumnInfo(name = "checkpoint_sequence", defaultValue = "0")
    val checkpointSequence: Long = 0L,
)
