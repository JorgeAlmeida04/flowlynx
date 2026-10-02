package com.flowlynx.browser.storage

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Durable standard pending-dismiss marker for one tab in the rolling Undo batch.
 *
 * Structural metadata only: tab UUID, owning workspace UUID, saved slot for
 * order restore, order-neutral timestamps, and a retry counter. No URLs,
 * titles, browsing state, or private data.
 *
 * Written on dismiss-hold for standard tabs only (private stays RAM-only).
 * Cleared on Undo; converted to committed cleanup on expiry or startup
 * replay after process death. Replay-before-expose hides pending ids and
 * commits their cleanup so a killed batch never resurrects. Failures keep a
 * hidden retryable tombstone via the deletion-marker path.
 */
@Entity(
    tableName = "tab_pending_dismiss",
    indices = [
        Index(value = ["workspace_id"]),
    ],
)
data class TabPendingDismiss(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "workspace_id")
    val workspaceId: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "original_index")
    val originalIndex: Int = -1,
    @ColumnInfo(name = "attempts")
    val attempts: Int = 0,
)
