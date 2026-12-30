package com.flowlynx.browser.storage

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Privacy-safe Global Browsing History row (v1.5.1).
 *
 * Stores strictly sanitized `scheme://host/path` URLs produced by
 * [SafeNavigationUrl.produce] (zero query parameters, fragments, or
 * credentials/userinfo), sanitized page title, lowercase host, visit
 * timestamp, and optional standard workspace ID. Private workspace visits
 * never reach this table.
 */
@Entity(tableName = "browsing_history_entries")
data class BrowsingHistoryEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "sanitized_url")
    val sanitizedUrl: String,
    @ColumnInfo(name = "host")
    val host: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "visited_at_epoch_ms")
    val visitedAtEpochMs: Long,
    @ColumnInfo(name = "workspace_id")
    val workspaceId: String?,
)
