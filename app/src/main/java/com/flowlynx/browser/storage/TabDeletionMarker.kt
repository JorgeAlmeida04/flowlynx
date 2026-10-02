package com.flowlynx.browser.storage

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Durable standard deletion/ownership marker for one tab.
 *
 * Structural metadata only: tab UUID, owning workspace UUID, order-neutral
 * timestamps, and a retry counter. No URLs, titles, or browsing state.
 *
 * A marker is written before a tab is hidden/removed and replayed before tabs
 * are exposed: any tab whose id is marked stays hidden and is never
 * resurrected. Cleanup failures keep the marker as a hidden retryable
 * tombstone; success removes the row and then the marker.
 */
@Entity(
    tableName = "tab_deletion_markers",
    indices = [
        Index(value = ["workspace_id"]),
    ],
)
data class TabDeletionMarker(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "workspace_id")
    val workspaceId: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "attempts")
    val attempts: Int = 0,
)
