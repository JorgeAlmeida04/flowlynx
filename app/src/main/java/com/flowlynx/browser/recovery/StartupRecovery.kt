package com.flowlynx.browser.recovery

import com.flowlynx.browser.storage.SafeNavigationUrl
import java.util.UUID

/**
 * Pure-JVM cold-start recovery decisions for story 1-7.
 *
 * No Android/Gecko types so pointer fallback, single-foreground selection,
 * and sanitized timing outcomes stay unit-testable without a device restart
 * harness. Production `FlowlynxApp` performs the actual Room/DataStore/file
 * IO plus Main-thread session ops and delegates the decisions here.
 *
 * Guarantees mirrored here:
 * - Invalid pointers fall back to first standard workspace by order, then
 *   its first tab; empty input yields null so callers open zero sessions.
 * - At most one foreground tab is ever selected; every other tab stays
 *   SUSPENDED (`session == null`) with no network/DOM wait on the 800 ms path.
 * - Timings are local sanitized outcome codes only: they carry the budget
 *   verdict, never URLs, titles, or browsing data, and never leave the device.
 */
object StartupRecovery {

    /** Reference target for interactive toolbar + one foreground initiation. */
    const val COLD_START_BUDGET_MILLIS: Long = 800L

    /** Reference target for recent suspended-tab restore initiation. */
    const val SUSPENDED_RESTORE_BUDGET_MILLIS: Long = 500L

    const val COLD_START_WITHIN: String = "cold-start:within-800ms"
    const val COLD_START_EXCEEDED: String = "cold-start:exceeded-800ms"
    const val SUSPENDED_WITHIN: String = "suspended-restore:within-500ms"
    const val SUSPENDED_EXCEEDED: String = "suspended-restore:exceeded-500ms"

    /** Reference target for workspace-switch chrome/selection update. */
    const val WORKSPACE_SWITCH_BUDGET_MILLIS: Long = 150L

    const val WORKSPACE_SWITCH_WITHIN: String = "workspace-switch:within-150ms"
    const val WORKSPACE_SWITCH_EXCEEDED: String = "workspace-switch:exceeded-150ms"

    /**
     * Startup destination: at most one workspace plus at most one tab.
     * Null workspace means no standard workspace exists (caller creates the
     * default before navigation); null tab means the workspace is empty
     * (caller opens zero sessions and focuses URL input).
     */
    data class Destination(val workspaceId: String?, val tabId: String?)

    /**
     * Invalid-pointer fallback shared with `AppPreferences.resolvePointer`:
     * a stored id is kept only when present in [orderedIds]; otherwise the
     * first id by order wins; empty input yields null (zero sessions).
     * Private ids are never in the ordered standard list, so they can never
     * be selected here.
     */
    fun resolveFirstByOrder(orderedIds: List<String>, stored: String?): String? {
        if (stored != null && orderedIds.contains(stored)) return stored
        return orderedIds.firstOrNull()
    }

    /**
     * Resolve the startup destination: first standard workspace by order,
     * then its first tab. [storedTabId] is consulted only for the resolved
     * workspace, so a tab pointer from another workspace can never leak in.
     */
    fun resolveDestination(
        orderedWorkspaceIds: List<String>,
        storedWorkspaceId: String?,
        tabsByWorkspace: Map<String, List<String>>,
        storedTabId: (String) -> String?,
    ): Destination {
        val workspaceId = resolveFirstByOrder(orderedWorkspaceIds, storedWorkspaceId)
            ?: return Destination(null, null)
        val orderedTabs = tabsByWorkspace[workspaceId] ?: emptyList()
        val tabId = resolveFirstByOrder(orderedTabs, storedTabId(workspaceId))
        return Destination(workspaceId, tabId)
    }

    /** Sanitized cold-start verdict: budget met or exceeded, no browsing data. */
    fun coldStartOutcome(elapsedMillis: Long): String =
        if (elapsedMillis <= COLD_START_BUDGET_MILLIS) COLD_START_WITHIN else COLD_START_EXCEEDED

    /** Sanitized suspended-restore verdict, recorded separately from cold start. */
    fun suspendedRestoreOutcome(elapsedMillis: Long): String =
        if (elapsedMillis <= SUSPENDED_RESTORE_BUDGET_MILLIS) SUSPENDED_WITHIN else SUSPENDED_EXCEEDED

    /** Sanitized workspace-switch chrome verdict: budget met or exceeded, no browsing data. */
    fun workspaceSwitchOutcome(elapsedMillis: Long): String =
        if (elapsedMillis <= WORKSPACE_SWITCH_BUDGET_MILLIS) WORKSPACE_SWITCH_WITHIN
        else WORKSPACE_SWITCH_EXCEEDED

    /**
     * Honest loading text by recovery quality (pure-JVM so the production
     * mapping is unit-testable): checkpoints restore, URL-only reloads,
     * anything else yields null so callers show the empty card with URL input.
     */
    fun loadingTextFor(quality: RecoveryQuality?): String? = when (quality) {
        RecoveryQuality.CHECKPOINT -> "Restoring page…"
        RecoveryQuality.RELOAD_ONLY -> "Reloading page…"
        else -> null
    }

    // --- Pure cold-start building blocks (delegated by FlowlynxApp). ---
    //
    // Each mirrors one production step with zero behavior change so the
    // branching stays JVM-testable: row hydration, pointer layout,
    // stray-file sweep, and the single-foreground restore decision.

    /**
     * One hydrated standard tab: stable UUID, stripped safe URLs, and
     * residency-independent quality. No session reference by construction:
     * every hydrated tab starts SUSPENDED (`session == null`).
     */
    data class HydratedTab(
        val tabId: UUID,
        val currentUrl: String,
        val fallbackUrl: String,
        val quality: RecoveryQuality,
    )

    /**
     * Map one metadata row to a suspended tab. Null means skip the row
     * (non-UUID id). The safe URL is revalidated (query/fragment/credentials
     * stripped); quality is checkpoint-file presence plus safe-URL validity,
     * mirroring `TabSessionCoordinator.classifyRecovery`.
     */
    fun hydrateTab(rowId: String, rowSafeUrl: String, hasCheckpointFile: Boolean): HydratedTab? {
        val tabId = try {
            UUID.fromString(rowId)
        } catch (_: Exception) {
            return null
        }
        val safe = SafeNavigationUrl.revalidate(rowSafeUrl) ?: ""
        val quality = when {
            hasCheckpointFile -> RecoveryQuality.CHECKPOINT
            safe.isNotEmpty() -> RecoveryQuality.RELOAD_ONLY
            else -> RecoveryQuality.NONE
        }
        return HydratedTab(tabId, safe, safe, quality)
    }

    /** Resolved startup layout: workspace position plus tab position per workspace. */
    data class StartupLayout(
        val workspaceIndex: Int,
        val tabIndexByWorkspaceId: Map<String, Int>,
    )

    /**
     * Resolve the full startup layout: first standard workspace by order,
     * then each workspace's first tab by order with the same fallback.
     * Empty workspaces resolve to index 0 (zero sessions); an empty
     * workspace list yields an empty layout so the caller creates the
     * default before navigation. [storedTabId] is consulted per workspace,
     * so a tab pointer from another workspace can never leak in.
     */
    suspend fun resolveStartupLayout(
        orderedWorkspaceIds: List<String>,
        storedWorkspaceId: String?,
        tabsByWorkspace: Map<String, List<String>>,
        storedTabId: suspend (String) -> String?,
    ): StartupLayout {
        val resolvedWorkspaceId = resolveFirstByOrder(orderedWorkspaceIds, storedWorkspaceId)
            ?: return StartupLayout(0, emptyMap())
        val workspaceIndex = orderedWorkspaceIds.indexOf(resolvedWorkspaceId)
            .coerceIn(orderedWorkspaceIds.indices)
        val tabIndices = LinkedHashMap<String, Int>()
        for (workspaceId in orderedWorkspaceIds) {
            val orderedTabs = tabsByWorkspace[workspaceId] ?: emptyList()
            if (orderedTabs.isEmpty()) {
                tabIndices[workspaceId] = 0
                continue
            }
            val selected = resolveFirstByOrder(orderedTabs, storedTabId(workspaceId))
                ?: orderedTabs.first()
            tabIndices[workspaceId] =
                orderedTabs.indexOf(selected).coerceIn(0, maxOf(0, orderedTabs.size - 1))
        }
        return StartupLayout(workspaceIndex, tabIndices)
    }

    /**
     * Stray-sweep predicate: state/tmp files whose tab id is not a hydrated
     * standard tab (unknown, invalid, or tmp leftover) are deleted; valid
     * known checkpoint files are kept; non-state files are ignored.
     */
    fun shouldDeleteCheckpointFile(fileName: String, knownTabIds: Set<String>): Boolean {
        val isState = fileName.endsWith(RecoveryStorage.STATE_SUFFIX) ||
            fileName.endsWith(RecoveryStorage.TEMP_SUFFIX)
        if (!isState) return false
        val tabId = fileName
            .removeSuffix(RecoveryStorage.TEMP_SUFFIX)
            .removeSuffix(RecoveryStorage.STATE_SUFFIX)
        if (tabId in knownTabIds && RecoveryStorage.isValidTabId(tabId)) return false
        return true
    }

    /** Single-foreground restore branch for one startup or selected tab. */
    sealed interface ForegroundRestoreDecision {
        /** No selected tab: empty workspace opens zero sessions. */
        data object EmptyWorkspace : ForegroundRestoreDecision

        /** Retired, private, or already resident: initiate nothing. */
        data object Skip : ForegroundRestoreDecision

        /** No checkpoint and no safe URL: empty recovery card. */
        data object EmptyCard : ForegroundRestoreDecision

        /** No checkpoint but a safe URL: honest safe-URL reload. */
        data class Reload(val safeUrl: String) : ForegroundRestoreDecision

        /** Compatible checkpoint or live copy: checkpoint restore path. */
        data object CheckpointRestore : ForegroundRestoreDecision
    }

    /**
     * Decide the restore branch. At most the selected tab restores; every
     * background tab stays SUSPENDED by the caller initiating nothing for it.
     */
    fun decideForegroundRestore(
        hasTab: Boolean,
        pendingDelete: Boolean,
        isPrivate: Boolean,
        hasSession: Boolean,
        hasCheckpointFile: Boolean,
        hasLiveStateCopy: Boolean,
        currentUrl: String,
        fallbackUrl: String,
    ): ForegroundRestoreDecision {
        if (!hasTab) return ForegroundRestoreDecision.EmptyWorkspace
        if (pendingDelete || isPrivate || hasSession) return ForegroundRestoreDecision.Skip
        if (hasCheckpointFile || hasLiveStateCopy) return ForegroundRestoreDecision.CheckpointRestore
        val safe = SafeNavigationUrl.revalidate(currentUrl.ifEmpty { null })
            ?: SafeNavigationUrl.revalidate(fallbackUrl.ifEmpty { null })
        return if (safe != null) ForegroundRestoreDecision.Reload(safe)
        else ForegroundRestoreDecision.EmptyCard
    }

    /** Workspace-switch restore branch for one selected target tab. */
    sealed interface WorkspaceSwitchRestore {
        /** Live session: attach without reload, preserve scroll/forms. */
        data object Resident : WorkspaceSwitchRestore

        /** Suspended standard tab with checkpoint: async checkpoint restore. */
        data object CheckpointRestore : WorkspaceSwitchRestore

        /** Validated live RAM URL, or a reduced durable fallback (also the private path). */
        data class Reload(val safeUrl: String) : WorkspaceSwitchRestore

        /** No tab or no safe URL: empty recovery with URL input, zero sessions. */
        data object Empty : WorkspaceSwitchRestore
    }

    /** Excluded query/fragment state remains RAM-only; approved searches can use checkpoints. */
    internal fun requiresLiveAddressReload(currentUrl: String): Boolean =
        com.flowlynx.browser.storage.ExternalIntentRouting.validateExternalUrl(currentUrl)
            ?.let { RecoveryDestinationPolicy.requiresLiveReload(it) } == true

    /**
     * Decide the workspace-switch branch. Resident targets attach without
     * reload; private targets never take the checkpoint path (safe-URL reload
     * or empty); standard suspended targets prefer checkpoint restore, else
     * validated current RAM URL reload, else its reduced durable fallback, else empty.
     * This is the target's own address; no other workspace's engine state is restored.
     */
    fun decideWorkspaceSwitch(
        hasTab: Boolean,
        hasSession: Boolean,
        isPrivate: Boolean,
        hasCheckpointFile: Boolean,
        hasLiveStateCopy: Boolean,
        currentUrl: String,
        fallbackUrl: String,
    ): WorkspaceSwitchRestore {
        if (!hasTab) return WorkspaceSwitchRestore.Empty
        if (hasSession) return WorkspaceSwitchRestore.Resident
        val safe = com.flowlynx.browser.storage.ExternalIntentRouting.validateExternalUrl(currentUrl)
            ?: SafeNavigationUrl.revalidate(fallbackUrl.ifEmpty { null })
        if (safe != null && requiresLiveAddressReload(currentUrl)) return WorkspaceSwitchRestore.Reload(safe)
        if (isPrivate) {
            return if (safe != null) WorkspaceSwitchRestore.Reload(safe)
            else WorkspaceSwitchRestore.Empty
        }
        if (hasCheckpointFile || hasLiveStateCopy) return WorkspaceSwitchRestore.CheckpointRestore
        return if (safe != null) WorkspaceSwitchRestore.Reload(safe)
        else WorkspaceSwitchRestore.Empty
    }
}
