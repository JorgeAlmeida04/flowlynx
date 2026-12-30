package com.flowlynx.browser.storage

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Durable Download Manager record for standard workspaces (v1.5.1).
 *
 * Stores sanitized filename, MIME type, lowercase origin host (never raw
 * query-bearing download URLs), byte count, status, timestamp, and content
 * URI. Downloads initiated from Private Workspaces stay strictly in volatile
 * RAM and never reach this table.
 */
@Entity(tableName = "download_entries")
data class DownloadEntryEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "system_download_id")
    val systemDownloadId: Long,
    @ColumnInfo(name = "file_name")
    val fileName: String,
    @ColumnInfo(name = "mime_type")
    val mimeType: String?,
    @ColumnInfo(name = "origin_host")
    val originHost: String,
    @ColumnInfo(name = "total_bytes")
    val totalBytes: Long,
    @ColumnInfo(name = "status")
    val status: String,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "local_uri")
    val localUri: String?,
)
