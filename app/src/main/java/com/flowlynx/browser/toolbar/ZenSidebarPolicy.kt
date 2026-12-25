package com.flowlynx.browser.toolbar

import com.flowlynx.browser.storage.AppPreferences

/**
 * Pure-JVM layout, visibility, edge-symmetry, and ghost-guide resize policy
 * for the big-screen docked Zen Sidebar (PR 2).
 *
 * Kept strictly free of Android/Gecko dependencies so every threshold, floor,
 * drag direction, and collapse rule is deterministically unit-tested.
 */
object ZenSidebarPolicy {

    const val MIN_SIDEBAR_WIDTH_DP = 220f
    const val MAX_SIDEBAR_WIDTH_DP = 440f
    const val DEFAULT_SIDEBAR_WIDTH_DP = 280f

    /** Dragging narrower than this floor arms collapse-to-pill on release. */
    const val COLLAPSE_THRESHOLD_DP = 160f

    /** Hard minimum width guaranteed to the web content viewport beside the sidebar. */
    const val MIN_CONTENT_WIDTH_DP = 320f

    /** Inner-edge interactive resize handle width. */
    const val RESIZE_HANDLE_WIDTH_DP = 14f

    /** Translucent ghost-guide divider line thickness during drag. */
    const val GHOST_LINE_WIDTH_DP = 3f

    /** Minimum visual inset for the ghost line while dragging toward the docked edge. */
    const val MIN_GHOST_VISUAL_WIDTH_DP = 24f

    enum class TabsAction {
        OPEN_CARD_VIEW,
        OPEN_ZEN_SIDEBAR,
        COLLAPSE_ZEN_SIDEBAR,
    }

    /** Availability presentation for the Large-screen tab layout setting row. */
    enum class WideTabSettingState {
        /** Tablet or unfolded large screen (>= 600dp): active and immediately applicable. */
        ACTIVE_LARGE_SCREEN,
        /** Closed foldable (< 600dp with hinge sensor): configurable, takes effect when unfolded. */
        CLOSED_FOLDABLE_HINT,
        /** Standard slab phone (< 600dp without hinge sensor): grayed out / disabled. */
        DISABLED_SLAB_PHONE,
    }

    fun resolveSettingState(isWide: Boolean, hasHingeSensor: Boolean): WideTabSettingState = when {
        isWide -> WideTabSettingState.ACTIVE_LARGE_SCREEN
        hasHingeSensor -> WideTabSettingState.CLOSED_FOLDABLE_HINT
        else -> WideTabSettingState.DISABLED_SLAB_PHONE
    }

    data class GhostDragPreview(
        val rawCandidateWidthDp: Float,
        val guideXPx: Float,
        val previewWidthDp: Float,
        val willCollapse: Boolean,
        val dockRight: Boolean,
    )

    sealed class GhostCommitResult {
        data object CollapseToPill : GhostCommitResult()
        data class CommitWidth(val widthDp: Float) : GhostCommitResult()
    }

    /**
     * Whether the current viewport and preference allow the docked Zen Sidebar.
     * Compact phone viewports (< 600 dp) and HTML5 fullscreen playback are never eligible.
     */
    fun isEligible(
        isWide: Boolean,
        wideTabLayoutMode: String,
        isFullscreen: Boolean,
    ): Boolean =
        isWide &&
            AppPreferences.resolveWideTabLayoutMode(wideTabLayoutMode) ==
            AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR &&
            !isFullscreen

    /** Whether the docked Zen Sidebar should currently occupy layout space. */
    fun shouldShowDockedSidebar(
        isWide: Boolean,
        wideTabLayoutMode: String,
        sidebarOpen: Boolean,
        isFullscreen: Boolean,
    ): Boolean = isEligible(isWide, wideTabLayoutMode, isFullscreen) && sidebarOpen

    /**
     * Whether the floating chrome (phone pill / wide vertical rail / bubble)
     * should be rendered. Suppressed during fullscreen OR while the docked
     * Zen Sidebar is unfolded so the two chrome surfaces never duplicate.
     */
    fun shouldShowFloatingChrome(
        isWide: Boolean,
        wideTabLayoutMode: String,
        sidebarOpen: Boolean,
        isFullscreen: Boolean,
    ): Boolean = !isFullscreen && !shouldShowDockedSidebar(isWide, wideTabLayoutMode, sidebarOpen, isFullscreen)

    /**
     * Resolve tapping the Tabs button:
     * - Phones or Card View mode -> existing hero-zoom Card View overview.
     * - Wide Zen Sidebar mode -> unfolds the docked sidebar (or collapses if already open).
     */
    fun onTabsButtonAction(
        isWide: Boolean,
        wideTabLayoutMode: String,
        sidebarOpen: Boolean,
    ): TabsAction {
        if (!isWide ||
            AppPreferences.resolveWideTabLayoutMode(wideTabLayoutMode) !=
            AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR
        ) {
            return TabsAction.OPEN_CARD_VIEW
        }
        return if (sidebarOpen) TabsAction.COLLAPSE_ZEN_SIDEBAR else TabsAction.OPEN_ZEN_SIDEBAR
    }

    /** Edge symmetry: docks on whichever side the floating vertical rail is parked on. */
    fun isDockedRight(storedSideRail: String?, isRtl: Boolean): Boolean =
        NavigationDockConfig.resolveSideRailPosition(storedSideRail, isRtl) ==
            AppPreferences.SIDE_RAIL_RIGHT

    /** Maximum sidebar width allowed without pushing the web viewport below [MIN_CONTENT_WIDTH_DP]. */
    fun maxSidebarWidthDp(viewportWidthDp: Float): Float {
        if (!viewportWidthDp.isFinite() || viewportWidthDp <= 0f) return DEFAULT_SIDEBAR_WIDTH_DP
        val available = (viewportWidthDp - MIN_CONTENT_WIDTH_DP).coerceAtLeast(MIN_SIDEBAR_WIDTH_DP)
        return minOf(MAX_SIDEBAR_WIDTH_DP, available)
    }

    /** Clamp a preferred/persisted sidebar width safely for the active viewport width. */
    fun clampSidebarWidthDp(requestedDp: Float, viewportWidthDp: Float): Float {
        val maxW = maxSidebarWidthDp(viewportWidthDp)
        val safeRequested = if (requestedDp.isFinite()) requestedDp else DEFAULT_SIDEBAR_WIDTH_DP
        return safeRequested.coerceIn(MIN_SIDEBAR_WIDTH_DP, maxW)
    }

    /**
     * Compute the real-time translucent ghost-guide preview during a resize drag.
     *
     * Dragging inward widens the sidebar; dragging toward the docked edge narrows it.
     * Passing below [COLLAPSE_THRESHOLD_DP] arms collapse-to-pill without reflowing GeckoView.
     */
    fun resolveGhostDrag(
        startWidthDp: Float,
        dragDeltaXPx: Float,
        dockRight: Boolean,
        viewportWidthPx: Float,
        density: Float,
    ): GhostDragPreview {
        val safeDensity = density.takeIf { it.isFinite() && it > 0f } ?: 1f
        val safeViewportPx = viewportWidthPx.takeIf { it.isFinite() && it > 0f }
            ?: (DEFAULT_SIDEBAR_WIDTH_DP + MIN_CONTENT_WIDTH_DP) * safeDensity
        val viewportWidthDp = safeViewportPx / safeDensity
        val maxW = maxSidebarWidthDp(viewportWidthDp)
        val safeStart = clampSidebarWidthDp(startWidthDp, viewportWidthDp)
        val deltaDp = if (dragDeltaXPx.isFinite()) dragDeltaXPx / safeDensity else 0f
        val rawCandidate = if (dockRight) safeStart - deltaDp else safeStart + deltaDp
        val willCollapse = rawCandidate < COLLAPSE_THRESHOLD_DP
        val previewWidthDp = rawCandidate.coerceIn(MIN_SIDEBAR_WIDTH_DP, maxW)
        val visualWidthDp = rawCandidate.coerceIn(MIN_GHOST_VISUAL_WIDTH_DP, maxW)
        val guideXPx = if (dockRight) {
            (safeViewportPx - visualWidthDp * safeDensity).coerceIn(0f, safeViewportPx)
        } else {
            (visualWidthDp * safeDensity).coerceIn(0f, safeViewportPx)
        }
        return GhostDragPreview(
            rawCandidateWidthDp = rawCandidate,
            guideXPx = guideXPx,
            previewWidthDp = previewWidthDp,
            willCollapse = willCollapse,
            dockRight = dockRight,
        )
    }

    /** Resolve final action on pointer release/cancel after a ghost-guide drag. */
    fun resolveGhostCommit(
        preview: GhostDragPreview,
        cancelled: Boolean,
        startWidthDp: Float,
        viewportWidthDp: Float,
    ): GhostCommitResult {
        if (cancelled) {
            return GhostCommitResult.CommitWidth(clampSidebarWidthDp(startWidthDp, viewportWidthDp))
        }
        if (preview.willCollapse) {
            return GhostCommitResult.CollapseToPill
        }
        return GhostCommitResult.CommitWidth(clampSidebarWidthDp(preview.previewWidthDp, viewportWidthDp))
    }
}
