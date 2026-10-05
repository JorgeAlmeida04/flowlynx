package com.flowlynx.browser.storage

import androidx.room.ColumnInfo
import androidx.room.Entity

/**
 * Spec 6.3 workspace-scoped origin permission override.
 *
 * One row per (workspace, safe origin, capability): the durable decision is
 * ALLOW or BLOCK; absence of a row means Ask. The origin is produced by
 * [SafeNavigationUrl.originOf] (safe scheme/host/port only: no userinfo,
 * query, fragment, paths, full URLs, or titles). Private overrides never
 * reach this table (`PermissionStore` keeps them RAM-only).
 */
@Entity(
    tableName = "origin_permissions",
    primaryKeys = ["workspace_id", "origin", "capability"],
)
data class OriginPermissionEntity(
    @ColumnInfo(name = "workspace_id")
    val workspaceId: String,
    @ColumnInfo(name = "origin")
    val origin: String,
    @ColumnInfo(name = "capability")
    val capability: String,
    @ColumnInfo(name = "decision")
    val decision: String,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)
