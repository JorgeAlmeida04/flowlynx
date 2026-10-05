package com.flowlynx.browser.storage

import com.flowlynx.browser.permissions.SitePermissions
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Spec 6.3 workspace-scoped origin permission overrides.
 *
 * Standard decisions persist in `origin_permissions` keyed by
 * (workspaceId, safe origin, capability); private overrides stay in the
 * RAM-only [privateOverrides] map and never reach the DAO (rejected before
 * the write gate, mirroring [MetadataRepository.shouldRejectPrivateWrite]).
 * Only safe scheme/host/port origins (via [SafeNavigationUrl.originOf]) plus
 * capability decisions are stored: never userinfo, query/fragment, full
 * URLs, or titles.
 */
class PermissionStore(
    private val dao: BrowserDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    private val writeGate = Mutex()

    /** RAM-only private overrides: (workspaceId, origin, capabilityKey) to decision value. */
    private val privateOverrides = mutableMapOf<Triple<String, String, String>, String>()

    /** Private overrides are RAM-only: true means reject before writeGate/DAO. */
    fun shouldRejectPrivateWrite(isPrivate: Boolean): Boolean =
        !SitePermissions.shouldPersistDecision(isPrivate)

    private fun keyOf(workspaceId: String, origin: String, capability: SitePermissions.Capability) =
        Triple(workspaceId, origin, capability.storageKey)

    private fun sanitizeOrigin(origin: String?): String? =
        origin?.let { SafeNavigationUrl.originOf(it) }

    /**
     * Stored decision for one workspace-scoped override, or null (Ask).
     * Unknown capability keys/decisions in durable rows read as Ask.
     */
    suspend fun decision(
        workspaceId: String,
        origin: String,
        capability: SitePermissions.Capability,
        isPrivate: Boolean = false,
    ): SitePermissions.Decision? = withContext(ioDispatcher) {
        val safeOrigin = sanitizeOrigin(origin) ?: return@withContext null
        writeGate.withLock {
            if (isPrivate) {
                return@withLock SitePermissions.decisionForValue(
                    privateOverrides[keyOf(workspaceId, safeOrigin, capability)],
                )
            }
            val row = try {
                dao.getOriginPermission(workspaceId, safeOrigin, capability.storageKey)
            } catch (_: Exception) {
                null
            }
            SitePermissions.decisionForValue(row?.decision)
        }
    }

    /** Stored decisions for every known capability of one workspace-scoped origin. */
    suspend fun decisionsForOrigin(
        workspaceId: String,
        origin: String,
        isPrivate: Boolean = false,
    ): Map<SitePermissions.Capability, SitePermissions.Decision> = withContext(ioDispatcher) {
        val safeOrigin = sanitizeOrigin(origin) ?: return@withContext emptyMap()
        writeGate.withLock {
            if (isPrivate) {
                return@withLock SitePermissions.Capability.entries.mapNotNull { capability ->
                    val decision = SitePermissions.decisionForValue(
                        privateOverrides[keyOf(workspaceId, safeOrigin, capability)],
                    ) ?: return@mapNotNull null
                    capability to decision
                }.toMap()
            }
            val rows = try {
                dao.listOriginPermissions(workspaceId, safeOrigin)
            } catch (_: Exception) {
                emptyList()
            }
            rows.mapNotNull { row ->
                val capability = SitePermissions.capabilityForKey(row.capability) ?: return@mapNotNull null
                val decision = SitePermissions.decisionForValue(row.decision) ?: return@mapNotNull null
                capability to decision
            }.toMap()
        }
    }

    /** Save one override; private saves stay RAM-only and never touch the DAO. */
    suspend fun save(
        workspaceId: String,
        origin: String,
        capability: SitePermissions.Capability,
        decision: SitePermissions.Decision,
        now: Long = System.currentTimeMillis(),
        isPrivate: Boolean = false,
    ) = withContext(ioDispatcher) {
        val safeOrigin = sanitizeOrigin(origin) ?: return@withContext
        writeGate.withLock {
            if (isPrivate) {
                privateOverrides[keyOf(workspaceId, safeOrigin, capability)] = decision.storageValue
                return@withLock
            }
            dao.upsertOriginPermission(
                OriginPermissionEntity(
                    workspaceId = workspaceId,
                    origin = safeOrigin,
                    capability = capability.storageKey,
                    decision = decision.storageValue,
                    updatedAt = now,
                ),
            )
        }
    }

    /** Reset one override to Ask; private resets drop the RAM entry. */
    suspend fun reset(
        workspaceId: String,
        origin: String,
        capability: SitePermissions.Capability,
        isPrivate: Boolean = false,
    ) = withContext(ioDispatcher) {
        val safeOrigin = sanitizeOrigin(origin) ?: return@withContext
        writeGate.withLock {
            if (isPrivate) {
                privateOverrides.remove(keyOf(workspaceId, safeOrigin, capability))
                return@withLock
            }
            dao.deleteOriginPermission(workspaceId, safeOrigin, capability.storageKey)
        }
    }

    /**
     * Drop every override for a workspace (workspace delete/purge path).
     * Private RAM entries for the workspace are dropped too.
     */
    suspend fun clearWorkspace(workspaceId: String) = withContext(ioDispatcher) {
        writeGate.withLock {
            privateOverrides.keys.removeAll { it.first == workspaceId }
            try {
                dao.deletePermissionsForWorkspace(workspaceId)
            } catch (_: Exception) {
            }
        }
    }

    /** Drop all RAM-only private overrides (private workspace close path). */
    suspend fun clearPrivateOverrides() = withContext(ioDispatcher) {
        writeGate.withLock { privateOverrides.clear() }
    }
}
