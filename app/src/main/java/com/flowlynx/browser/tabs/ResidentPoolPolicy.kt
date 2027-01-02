package com.flowlynx.browser.tabs

import com.flowlynx.browser.recovery.RecoveryQuality
import java.util.UUID

/**
 * Pure-JVM resident-pool budget: RAM-tiered limits with downward-only manual
 * override and memory-pressure latching.
 *
 * No Android/Gecko types so the I/O matrix stays unit-testable. Production
 * [TabSessionCoordinator] and `FlowlynxApp` delegate bound/victim/pressure
 * decisions here.
 *
 * Tiers (via ActivityManager totalMem + low-RAM flag):
 * - low-RAM, unknown (null/<=0), or <=3 GiB -> 3
 * - >3 GiB and <8 GiB -> 5
 * - >=8 GiB -> 10
 *
 * Manual override (0 = Automatic) may only lower the bound, never raise it.
 * Pressure latches the process target to 3 without rewriting prefs.
 */
object ResidentPoolPolicy {

    const val TIER_SMALL: Int = 3
    const val TIER_MEDIUM: Int = 5
    const val TIER_LARGE: Int = 10

    /** Floor bound; also the latched pressure target. */
    const val MIN_BOUND: Int = TabSessionCoordinator.MAX_RESIDENT_SESSIONS

    /** Latched pressure target for the process. */
    const val PRESSURE_TARGET: Int = 3

    /** Bounded eviction budget covering sanitize+encrypt+guarded commit. */
    const val EVICTION_BUDGET_MILLIS: Long = 1500L

    const val MAX_MANUAL_OVERRIDE: Int = 10

    private const val THREE_GIB: Long = 3L * 1024L * 1024L * 1024L
    private const val EIGHT_GIB: Long = 8L * 1024L * 1024L * 1024L

    /** RAM tier from totalMem + low-RAM flag. Unknown/small -> 3. */
    fun tierFor(totalMemBytes: Long?, isLowRam: Boolean): Int {
        if (isLowRam) return TIER_SMALL
        if (totalMemBytes == null || totalMemBytes <= 0L) return TIER_SMALL
        return when {
            totalMemBytes <= THREE_GIB -> TIER_SMALL
            totalMemBytes < EIGHT_GIB -> TIER_MEDIUM
            else -> TIER_LARGE
        }
    }

    fun normalizeTier(deviceTier: Int): Int =
        deviceTier.coerceIn(TIER_SMALL, TIER_LARGE)

    /**
     * Effective resident limit. `poolOverride` 0 (or <=0) means Automatic.
     * Manual values clamp downward to `deviceTier` and never raise it.
     * Pressure latches to `min(normal, PRESSURE_TARGET)` so a stricter manual
     * bound (1-2) is never raised by the latch.
     */
    fun effectiveLimit(
        poolOverride: Int,
        deviceTier: Int,
        pressureLatched: Boolean,
    ): Int {
        val tier = normalizeTier(deviceTier)
        val normal = if (poolOverride <= 0) {
            tier
        } else {
            minOf(poolOverride, tier).coerceAtLeast(1)
        }
        return if (pressureLatched) minOf(normal, PRESSURE_TARGET) else normal
    }

    /** Trim/memory signal latches when more than 3 sessions are resident. */
    fun shouldLatchOnPressure(residentCount: Int): Boolean =
        residentCount > PRESSURE_TARGET

    /**
     * Only genuine critical memory pressure should latch down the active-tab
     * ceiling. Normal app backgrounding (`TRIM_MEMORY_UI_HIDDEN = 20`), mild
     * trim signals (`TRIM_MEMORY_RUNNING_MODERATE = 5`, `TRIM_MEMORY_RUNNING_LOW = 10`,
     * `TRIM_MEMORY_BACKGROUND = 40`) must NOT aggressively suspend YouTube or
     * everyday tabs when the user simply switches apps.
     */
    fun shouldTriggerMemoryPressure(trimLevel: Int): Boolean =
        trimLevel == 15 /* TRIM_MEMORY_RUNNING_CRITICAL */ ||
            trimLevel >= 60 /* TRIM_MEMORY_MODERATE / TRIM_MEMORY_COMPLETE */

    /**
     * Progressive disposable preview-cache trim fraction for `onTrimMemory`.
     * Sheds thumbnail bitmap RAM early on `RUNNING_LOW` (10) / `BACKGROUND` (40)
     * so Android's LMKD on 4GB devices does not escalate to killing live tabs.
     * Returns `null` when no trim is needed.
     */
    fun previewCacheTrimFraction(trimLevel: Int): Float? = when {
        trimLevel == 15 || trimLevel >= 60 -> 0f
        trimLevel == 10 || trimLevel == 40 -> 0.5f
        else -> null
    }

    /**
     * Process priority hint policy for GeckoSessions.
     *
     * Only the visible foreground tab(s) and an actively playing background
     * audio-pinned tab should hold `PRIORITY_HIGH`. Demoting all other
     * background tabs to `PRIORITY_DEFAULT` prevents 4GB devices from pinning
     * multiple content processes at high importance until `lmkd` kills them.
     */
    fun shouldUseHighPriority(
        isForegroundVisible: Boolean,
        isAudioPinned: Boolean,
        isActivelyPlayingMedia: Boolean,
    ): Boolean = isForegroundVisible || (isAudioPinned && isActivelyPlayingMedia)

    data class PoolEntry(
        val id: UUID,
        val lastActiveSeq: Long,
        val hasSession: Boolean,
        val pendingDelete: Boolean,
    )

    /**
     * Oldest eligible resident to evict: resident, not pending-delete, not the
     * visible tab, not in [protectedIds] (future single audio-pin ID). Null
     * means queue admission (only visible/pinned remain).
     */
    fun selectVictim(
        tabs: List<PoolEntry>,
        activeId: UUID?,
        protectedIds: Set<UUID> = emptySet(),
    ): PoolEntry? = tabs
        .filter { it.hasSession && !it.pendingDelete && it.id != activeId && it.id !in protectedIds }
        .minByOrNull { it.lastActiveSeq }

    /**
     * Media-aware LRU victim selection: suspends ordinary non-media background
     * tabs first, and only falls back to paused media tabs (`softMediaIds`) if
     * no non-media background tab can be evicted. Hard-protected tabs (visible
     * tab, active playing audio pin, split panes, moving tabs) are never picked.
     */
    fun selectVictimWithMediaPreference(
        tabs: List<PoolEntry>,
        activeId: UUID?,
        hardProtectedIds: Set<UUID> = emptySet(),
        softMediaIds: Set<UUID> = emptySet(),
    ): PoolEntry? {
        if (softMediaIds.isEmpty()) {
            return selectVictim(tabs, activeId, hardProtectedIds)
        }
        return selectVictim(tabs, activeId, hardProtectedIds + softMediaIds)
            ?: selectVictim(tabs, activeId, hardProtectedIds)
    }

    /**
     * Workspace- and media-aware LRU victim selection for multi-workspace RAM
     * efficiency (especially on 4GB devices):
     * 1. Non-media tabs in inactive workspaces (LRU)
     * 2. Non-media tabs in the active workspace (LRU)
     * 3. Paused media tabs in inactive workspaces (LRU)
     * 4. Paused media tabs in the active workspace (LRU)
     *
     * Hard-protected tabs (visible foreground tab, visible split panes,
     * actively playing audio pin, moving tabs) are never evicted.
     */
    fun selectVictimWithWorkspaceAndMediaPreference(
        tabs: List<PoolEntry>,
        activeId: UUID?,
        activeWorkspaceTabIds: Set<UUID>,
        hardProtectedIds: Set<UUID> = emptySet(),
        softMediaIds: Set<UUID> = emptySet(),
    ): PoolEntry? {
        val otherWorkspaceTabs = tabs.filter { it.id !in activeWorkspaceTabIds }
        selectVictim(otherWorkspaceTabs, activeId, hardProtectedIds + softMediaIds)?.let { return it }
        selectVictim(tabs, activeId, hardProtectedIds + softMediaIds)?.let { return it }
        selectVictim(otherWorkspaceTabs, activeId, hardProtectedIds)?.let { return it }
        return selectVictim(tabs, activeId, hardProtectedIds)
    }

    fun needsEviction(residentCount: Int, bound: Int, targetHasSession: Boolean): Boolean =
        !targetHasSession && residentCount >= bound

    /**
     * Suspended-tab suffix from residency + recovery quality (pure-JVM so the
     * honesty mapping is unit-testable). Resident tabs get no suspended
     * suffix (callers show live Restoring/Reloading text instead); suspended
     * tabs with a checkpoint will restore, with only a safe URL will reload,
     * and fresh tabs with no recovery info get no suffix at all.
     */
    fun suspendLabelSuffix(hasSession: Boolean, quality: RecoveryQuality): String =
        when {
            hasSession -> ""
            quality == RecoveryQuality.CHECKPOINT -> " \u2022 Suspended \u2014 Will restore"
            quality == RecoveryQuality.RELOAD_ONLY -> " \u2022 Suspended \u2014 Will reload"
            else -> ""
        }

    /** Monotonic deadline check for the 1500 ms eviction budget. */
    fun isDeadlineExceeded(
        startMillis: Long,
        nowMillis: Long,
        budgetMillis: Long = EVICTION_BUDGET_MILLIS,
    ): Boolean = (nowMillis - startMillis) > budgetMillis

    /** Generation fencing: late work with a drifted epoch is rejected. */
    fun isEpochStale(currentEpoch: Long, opEpoch: Long): Boolean =
        currentEpoch != opEpoch
}
