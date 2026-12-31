package com.flowlynx.browser.split

import java.util.UUID

/**
 * Pure-JVM N-pane split screen policy, width-driven capacity, auto-tuck floor,
 * strict per-workspace isolation, and ghost-guide divider math (PR 4).
 *
 * Kept strictly free of Android/Gecko dependencies so every threshold, floor,
 * rotation step-down/restore, and divider drag is deterministically unit-tested.
 */
object SplitScreenPolicy {

    /** Minimum window width to unlock 2-pane split (foldables & portrait tablets). */
    const val TWO_PANE_MIN_WIDTH_DP = 600f

    /** Minimum window width to unlock 3-pane split (MatePad 11 landscape, tri-folds, laptops). */
    const val THREE_PANE_MIN_WIDTH_DP = 960f

    /** Minimum readable width guaranteed per visible split pane. */
    const val MIN_PANE_WIDTH_DP = 280f

    /** Minimum readable height guaranteed per stacked pane in portrait top/bottom split. */
    const val MIN_PANE_HEIGHT_DP = 220f

    /** Dragging a divider so an adjacent pane drops below this floor arms pane dismiss on release. */
    const val COLLAPSE_PANE_THRESHOLD_DP = 180f

    /** Interactive divider thickness between adjacent split panes (width in side-by-side, height in top/bottom). */
    const val DIVIDER_WIDTH_DP = 10f

    /** Razor-thin focus header bar above each split pane (shown only in split mode). */
    const val PANE_HEADER_HEIGHT_DP = 30f

    /** Ghost-guide divider line thickness during drag. */
    const val GHOST_LINE_WIDTH_DP = 3f

    /** Hard upper cap for simultaneous live split panes (landscape). */
    const val MAX_SUPPORTED_PANES = 3

    /** Hard upper cap for portrait top/bottom stacked split panes. */
    const val MAX_PORTRAIT_PANES = 2

    enum class SplitAxis {
        /** Landscape / wide screens: panes sit side-by-side with vertical dividers (up to 3 panes). */
        SIDE_BY_SIDE,
        /** Portrait tablets: stacked top/bottom with a horizontal divider, limited to 2 panes max. */
        TOP_BOTTOM,
    }

    /** Physical foldable hinge orientation reported by Jetpack WindowManager `FoldingFeature`. */
    enum class HingeOrientation {
        NONE,
        /** Book-style foldables (vertical crease between left & right screen halves). */
        VERTICAL,
        /** Tabletop / flip foldables (horizontal crease between top & bottom screen halves). */
        HORIZONTAL,
    }

    data class SplitGroup(
        val workspaceId: UUID,
        val paneTabIds: List<UUID>,
        val weights: List<Float>,
    )

    data class VisibleSplitLayout(
        val workspaceId: UUID,
        val visibleTabIds: List<UUID>,
        val weights: List<Float>,
        val focusedPaneIndex: Int,
        val axis: SplitAxis = SplitAxis.SIDE_BY_SIDE,
    )

    enum class CollapseSide {
        NONE,
        LEFT_PANE,
        RIGHT_PANE,
    }

    data class SplitDividerGhost(
        val dividerIndex: Int,
        val guideXPx: Float,
        val leftPaneWidthDp: Float,
        val rightPaneWidthDp: Float,
        val collapseSide: CollapseSide,
        val candidateWeights: List<Float>,
        val axis: SplitAxis = SplitAxis.SIDE_BY_SIDE,
        val guideYPx: Float = 0f,
    )

    sealed class SplitDividerCommit {
        data class CommitWeights(val weights: List<Float>) : SplitDividerCommit()
        data class DismissPane(val paneIndex: Int) : SplitDividerCommit()
    }

    /**
     * Orientation & hinge-aware split axis:
     * - Book-style foldables with a vertical hinge (`HingeOrientation.VERTICAL`):
     *   ALWAYS side-by-side (`SIDE_BY_SIDE`) so panes align with the left/right
     *   halves instead of slicing both webpages across the vertical crease even
     *   when the square inner screen is slightly taller than wide (e.g. 2076×2152).
     * - Tabletop/flip foldables (`HingeOrientation.HORIZONTAL`): stacked `TOP_BOTTOM`.
     * - Non-foldable screens (`HingeOrientation.NONE`): portrait (`height > width`)
     *   stacks `TOP_BOTTOM`, landscape/square uses `SIDE_BY_SIDE`.
     */
    fun resolveSplitAxis(
        windowWidthDp: Float,
        windowHeightDp: Float,
        hingeOrientation: HingeOrientation = HingeOrientation.NONE,
    ): SplitAxis {
        if (hingeOrientation == HingeOrientation.VERTICAL) return SplitAxis.SIDE_BY_SIDE
        if (hingeOrientation == HingeOrientation.HORIZONTAL) return SplitAxis.TOP_BOTTOM
        if (!windowWidthDp.isFinite() || !windowHeightDp.isFinite() || windowHeightDp <= 0f) {
            return SplitAxis.SIDE_BY_SIDE
        }
        return if (windowHeightDp > windowWidthDp) SplitAxis.TOP_BOTTOM else SplitAxis.SIDE_BY_SIDE
    }

    /**
     * Width-driven maximum simultaneous panes (landscape / width-only helper):
     * - `< 600dp` (phones & closed foldables): 1
     * - `600..959dp` (unfolded foldables & portrait tablets): 2
     * - `>= 960dp` (11" landscape tablets, tri-folds, Android laptops): 3
     */
    fun maxPanesForWidthDp(widthDp: Float): Int {
        if (!widthDp.isFinite() || widthDp < TWO_PANE_MIN_WIDTH_DP) return 1
        return if (widthDp >= THREE_PANE_MIN_WIDTH_DP) 3 else 2
    }

    /**
     * Orientation + width-driven maximum simultaneous panes:
     * - `< 600dp`: 1 (phones & closed foldables)
     * - Portrait tablets (`height > width`, `width >= 600dp`): capped at **2** (horizontal top/bottom split)
     * - Landscape tablets/foldables (`width >= height` or vertical hinge): 2 (`600..959dp`) or 3 (`>= 960dp`)
     */
    fun maxPanesForWindowDp(
        windowWidthDp: Float,
        windowHeightDp: Float,
        hingeOrientation: HingeOrientation = HingeOrientation.NONE,
    ): Int {
        if (!windowWidthDp.isFinite() || windowWidthDp < TWO_PANE_MIN_WIDTH_DP) return 1
        if (resolveSplitAxis(windowWidthDp, windowHeightDp, hingeOrientation) == SplitAxis.TOP_BOTTOM) {
            return MAX_PORTRAIT_PANES
        }
        return maxPanesForWidthDp(windowWidthDp)
    }

    /**
     * Auto-tuck rule: if keeping the docked Zen Sidebar open would squeeze
     * the visible split panes below [MIN_PANE_WIDTH_DP] each, tuck the
     * sidebar cleanly back into the floating vertical pill.
     *
     * In [SplitAxis.TOP_BOTTOM] (portrait stacked split), each pane uses the full
     * available width, so only 1x [MIN_PANE_WIDTH_DP] is required beside the sidebar.
     */
    fun shouldAutoTuckSidebar(
        visiblePaneCount: Int,
        windowWidthDp: Float,
        sidebarWidthDp: Float,
        splitAxis: SplitAxis = SplitAxis.SIDE_BY_SIDE,
    ): Boolean {
        if (visiblePaneCount < 2) return false
        if (!windowWidthDp.isFinite() || !sidebarWidthDp.isFinite()) return false
        val remaining = windowWidthDp - sidebarWidthDp.coerceAtLeast(0f)
        val required = if (splitAxis == SplitAxis.TOP_BOTTOM) {
            MIN_PANE_WIDTH_DP
        } else {
            visiblePaneCount * MIN_PANE_WIDTH_DP +
                (visiblePaneCount - 1) * DIVIDER_WIDTH_DP
        }
        return remaining < required
    }

    /** Equal normalized weights summing to 1.0f for [count] panes. */
    fun equalWeights(count: Int): List<Float> {
        if (count <= 0) return emptyList()
        val each = 1f / count.toFloat()
        return List(count) { each }
    }

    /** Normalize arbitrary positive weights to sum cleanly to 1.0f. */
    fun normalizeWeights(weights: List<Float>, expectedCount: Int): List<Float> {
        if (expectedCount <= 0) return emptyList()
        if (weights.size != expectedCount) return equalWeights(expectedCount)
        val safe = weights.map { if (it.isFinite() && it > 0.01f) it else 1f / expectedCount }
        val sum = safe.sum()
        if (!sum.isFinite() || sum <= 0f) return equalWeights(expectedCount)
        return safe.map { it / sum }
    }

    /**
     * Reconcile a workspace's stored split group against its currently valid
     * (non-deleted, non-dismissed) tab IDs. Enforces strict per-workspace
     * isolation: foreign or closed tab IDs are purged immediately.
     */
    fun reconcileStoredGroup(
        group: SplitGroup?,
        workspaceId: UUID,
        validWorkspaceTabIds: Set<UUID>,
    ): SplitGroup? {
        if (group == null || group.workspaceId != workspaceId) return null
        val keptIndices = group.paneTabIds.indices.filter { idx ->
            val id = group.paneTabIds[idx]
            id in validWorkspaceTabIds && group.paneTabIds.indexOf(id) == idx
        }.take(MAX_SUPPORTED_PANES)
        if (keptIndices.size < 2) return null
        val keptIds = keptIndices.map { group.paneTabIds[it] }
        val keptWeights = normalizeWeights(
            keptIndices.mapNotNull { group.weights.getOrNull(it) },
            keptIds.size,
        )
        return SplitGroup(workspaceId, keptIds, keptWeights)
    }

    /**
     * Resolve the currently visible panes for [windowWidthDp] (and fullscreen state).
     *
     * When a 3-pane split narrows to 2-pane width (e.g. tablet rotated to portrait),
     * steps down gracefully to 2 panes while preserving the focused tab and leaving
     * the stored 3-pane group intact so rotating back restores pane 3 cleanly.
     */
    fun resolveVisibleLayout(
        storedGroup: SplitGroup?,
        workspaceId: UUID,
        validWorkspaceTabIds: Set<UUID>,
        activeTabId: UUID?,
        windowWidthDp: Float,
        isFullscreen: Boolean,
        windowHeightDp: Float = 0f,
        hingeOrientation: HingeOrientation = HingeOrientation.NONE,
    ): VisibleSplitLayout? {
        if (isFullscreen) return null
        val axis = resolveSplitAxis(windowWidthDp, windowHeightDp, hingeOrientation)
        val maxPanes = if (windowHeightDp > 0f || hingeOrientation != HingeOrientation.NONE) {
            maxPanesForWindowDp(windowWidthDp, windowHeightDp, hingeOrientation)
        } else {
            maxPanesForWidthDp(windowWidthDp)
        }
        if (maxPanes < 2) return null
        val reconciled = reconcileStoredGroup(storedGroup, workspaceId, validWorkspaceTabIds)
            ?: return null

        val visibleIds: List<UUID>
        val visibleWeights: List<Float>
        if (reconciled.paneTabIds.size <= maxPanes) {
            visibleIds = reconciled.paneTabIds
            visibleWeights = normalizeWeights(reconciled.weights, visibleIds.size)
        } else {
            // Step down (3 -> 2): guarantee activeTabId stays visible if it is in the split group.
            val activePos = activeTabId?.let { reconciled.paneTabIds.indexOf(it) } ?: -1
            val chosenIndices = when {
                activePos <= 0 -> listOf(0, 1)
                activePos == 1 -> listOf(0, 1)
                else -> listOf(0, activePos)
            }
            visibleIds = chosenIndices.map { reconciled.paneTabIds[it] }
            visibleWeights = normalizeWeights(
                chosenIndices.mapNotNull { reconciled.weights.getOrNull(it) },
                visibleIds.size,
            )
        }

        val focusedIndex = activeTabId?.let { visibleIds.indexOf(it) }
            ?.takeIf { it >= 0 } ?: 0
        return VisibleSplitLayout(
            workspaceId = workspaceId,
            visibleTabIds = visibleIds,
            weights = visibleWeights,
            focusedPaneIndex = focusedIndex,
            axis = axis,
        )
    }

    /**
     * Add [newTabId] into the workspace's split group alongside [activeTabId].
     * Strictly refuses cross-workspace tabs (caller must pass valid IDs from [workspaceId]).
     */
    fun addPane(
        current: SplitGroup?,
        workspaceId: UUID,
        activeTabId: UUID,
        newTabId: UUID,
        maxPanes: Int,
    ): SplitGroup? {
        val cap = maxPanes.coerceIn(1, MAX_SUPPORTED_PANES)
        if (cap < 2 || activeTabId == newTabId) return current
        val base = current?.takeIf { it.workspaceId == workspaceId }
        if (base == null) {
            return SplitGroup(
                workspaceId = workspaceId,
                paneTabIds = listOf(activeTabId, newTabId),
                weights = equalWeights(2),
            )
        }
        if (newTabId in base.paneTabIds) return base
        if (base.paneTabIds.size < cap) {
            val nextIds = base.paneTabIds + newTabId
            return SplitGroup(
                workspaceId = workspaceId,
                paneTabIds = nextIds,
                weights = equalWeights(nextIds.size),
            )
        }
        // Already at maxPanes: replace the last non-active pane so opening a new split target always succeeds.
        val replaceIdx = base.paneTabIds.indexOfLast { it != activeTabId }
            .takeIf { it >= 0 } ?: (base.paneTabIds.lastIndex)
        val nextIds = base.paneTabIds.toMutableList().apply { set(replaceIdx, newTabId) }
        return base.copy(paneTabIds = nextIds)
    }

    /** Dismiss [tabId] from the split group back to background tabs without closing it. */
    fun removePane(current: SplitGroup?, tabId: UUID): SplitGroup? {
        if (current == null) return null
        val remaining = current.paneTabIds.filterNot { it == tabId }
        if (remaining.size < 2) return null
        return current.copy(
            paneTabIds = remaining,
            weights = equalWeights(remaining.size),
        )
    }

    /** Swap two pane positions in the split group (used by header drag-swap & swap button). */
    fun swapPanes(current: SplitGroup?, fromIndex: Int, toIndex: Int): SplitGroup? {
        if (current == null) return null
        if (fromIndex == toIndex) return current
        if (fromIndex !in current.paneTabIds.indices || toIndex !in current.paneTabIds.indices) {
            return current
        }
        val ids = current.paneTabIds.toMutableList()
        val w = normalizeWeights(current.weights, ids.size).toMutableList()
        val tmpId = ids[fromIndex]
        ids[fromIndex] = ids[toIndex]
        ids[toIndex] = tmpId
        val tmpW = w[fromIndex]
        w[fromIndex] = w[toIndex]
        w[toIndex] = tmpW
        return current.copy(paneTabIds = ids, weights = w)
    }

    /**
     * Compute translucent ghost-guide preview for dragging divider [dividerIndex]
     * (between pane `dividerIndex` and pane `dividerIndex + 1`).
     *
     * Only the two adjacent panes trade width; any third pane stays stationary.
     * Dragging either adjacent pane below [COLLAPSE_PANE_THRESHOLD_DP] arms
     * dismissing that pane back to background tabs on release.
     */
    fun resolveDividerGhostDrag(
        dividerIndex: Int,
        startWeights: List<Float>,
        dragDeltaXPx: Float,
        contentLeftPx: Float,
        contentWidthPx: Float,
        density: Float,
        axis: SplitAxis = SplitAxis.SIDE_BY_SIDE,
    ): SplitDividerGhost {
        val count = startWeights.size.coerceAtLeast(2)
        val idx = dividerIndex.coerceIn(0, count - 2)
        val safeDensity = density.takeIf { it.isFinite() && it > 0f } ?: 1f
        val minPaneDp = if (axis == SplitAxis.TOP_BOTTOM) MIN_PANE_HEIGHT_DP else MIN_PANE_WIDTH_DP
        val safeContentPx = contentWidthPx.takeIf { it.isFinite() && it > 0f }
            ?: (count * minPaneDp * safeDensity)
        val dividerPx = DIVIDER_WIDTH_DP * safeDensity
        val usablePx = (safeContentPx - (count - 1) * dividerPx).coerceAtLeast(1f)
        val norm = normalizeWeights(startWeights, count)

        val pairWeight = norm[idx] + norm[idx + 1]
        val pairSpanPx = pairWeight * usablePx
        val deltaPx = if (dragDeltaXPx.isFinite()) dragDeltaXPx else 0f

        val rawFirstPx = norm[idx] * usablePx + deltaPx
        val rawSecondPx = pairSpanPx - rawFirstPx
        val rawFirstDp = rawFirstPx / safeDensity
        val rawSecondDp = rawSecondPx / safeDensity

        val collapseSide = when {
            rawFirstDp < COLLAPSE_PANE_THRESHOLD_DP -> CollapseSide.LEFT_PANE
            rawSecondDp < COLLAPSE_PANE_THRESHOLD_DP -> CollapseSide.RIGHT_PANE
            else -> CollapseSide.NONE
        }

        val minPanePx = (minPaneDp * safeDensity).coerceAtMost(pairSpanPx / 2f)
        val clampedFirstPx = rawFirstPx.coerceIn(minPanePx, (pairSpanPx - minPanePx).coerceAtLeast(minPanePx))
        val clampedSecondPx = (pairSpanPx - clampedFirstPx).coerceAtLeast(1f)

        val candidateWeights = norm.toMutableList().apply {
            this[idx] = clampedFirstPx / usablePx
            this[idx + 1] = clampedSecondPx / usablePx
        }

        val prefixPx = (0 until idx).sumOf { (norm[it] * usablePx + dividerPx).toDouble() }.toFloat()
        val visualFirstPx = rawFirstPx.coerceIn(16f * safeDensity, (pairSpanPx - 16f * safeDensity).coerceAtLeast(16f * safeDensity))
        val guideCoordPx = (contentLeftPx + prefixPx + visualFirstPx + dividerPx / 2f)
            .coerceIn(contentLeftPx, contentLeftPx + safeContentPx)

        return SplitDividerGhost(
            dividerIndex = idx,
            guideXPx = if (axis == SplitAxis.SIDE_BY_SIDE) guideCoordPx else 0f,
            leftPaneWidthDp = (clampedFirstPx / safeDensity),
            rightPaneWidthDp = (clampedSecondPx / safeDensity),
            collapseSide = collapseSide,
            candidateWeights = normalizeWeights(candidateWeights, count),
            axis = axis,
            guideYPx = if (axis == SplitAxis.TOP_BOTTOM) guideCoordPx else 0f,
        )
    }

    /** Resolve final action when the user lifts finger/mouse after dragging a split divider. */
    fun resolveDividerCommit(
        ghost: SplitDividerGhost,
        cancelled: Boolean,
        startWeights: List<Float>,
    ): SplitDividerCommit {
        if (cancelled) {
            return SplitDividerCommit.CommitWeights(normalizeWeights(startWeights, startWeights.size))
        }
        return when (ghost.collapseSide) {
            CollapseSide.LEFT_PANE -> SplitDividerCommit.DismissPane(ghost.dividerIndex)
            CollapseSide.RIGHT_PANE -> SplitDividerCommit.DismissPane(ghost.dividerIndex + 1)
            CollapseSide.NONE -> SplitDividerCommit.CommitWeights(ghost.candidateWeights)
        }
    }

    /**
     * Compute exact pixel horizontal bounds `(leftPx, widthPx)` for each visible pane
     * inside a content viewport of [contentWidthPx] with [dividerWidthPx] gaps.
     */
    fun computePaneHorizontalBoundsPx(
        weights: List<Float>,
        contentWidthPx: Int,
        dividerWidthPx: Int,
    ): List<Pair<Int, Int>> {
        val count = weights.size
        if (count <= 0 || contentWidthPx <= 0) return emptyList()
        if (count == 1) return listOf(0 to contentWidthPx)
        val norm = normalizeWeights(weights, count)
        val totalDividerPx = dividerWidthPx * (count - 1)
        val usablePx = (contentWidthPx - totalDividerPx).coerceAtLeast(count)
        val bounds = ArrayList<Pair<Int, Int>>(count)
        var cursor = 0
        for (i in 0 until count) {
            val width = if (i == count - 1) {
                (contentWidthPx - cursor).coerceAtLeast(1)
            } else {
                (norm[i] * usablePx).toInt().coerceAtLeast(1)
            }
            bounds.add(cursor to width)
            cursor += width + dividerWidthPx
        }
        return bounds
    }
}
