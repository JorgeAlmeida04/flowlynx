package com.flowlynx.browser.storage

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Durable deletion tombstone for one standard workspace.
 *
 * Structural metadata only: workspace UUID plus order-neutral timestamps and
 * a retry counter. No labels, emoji, URLs, titles, or browsing state.
 *
 * Written before a confirmed workspace delete hides its rows and replayed
 * before workspaces are exposed: any workspace whose id is marked stays
 * hidden and is never resurrected. Cleanup failures keep the marker as a
 * hidden retryable tombstone; success removes rows/tabs/pending holds and
 * then the marker.
 */
@Entity(tableName = "workspace_deletion_markers")
data class WorkspaceDeletionMarker(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "attempts")
    val attempts: Int = 0,
)
