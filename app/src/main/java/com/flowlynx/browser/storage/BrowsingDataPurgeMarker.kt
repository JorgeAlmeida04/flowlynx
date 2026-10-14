package com.flowlynx.browser.storage

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Spec 6.4 durable purge marker for one scope.
 *
 * Structural metadata only: scope key (one workspace UUID or `ALL` for
 * global scope), category bitmask (see [BrowsingDataPurge]), order-neutral
 * timestamps, and a retry counter. No URLs, titles, or browsing state.
 *
 * A marker is committed before session retirement or engine/local deletion and replayed before
 * tabs are exposed: an interrupted purge finishes its invalidation (history
 * URLs, checkpoint/temp files, permission overrides) before affected tabs
 * can be shown, and stale state can never restore removed data. Success
 * clears the marker; failures keep it as a hidden retryable tombstone.
 * Workspace rows are never deleted by purge replay.
 */
@Entity(tableName = "browsing_data_purge_markers")
data class BrowsingDataPurgeMarker(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "categories")
    val categories: Int,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "attempts")
    val attempts: Int = 0,
)
