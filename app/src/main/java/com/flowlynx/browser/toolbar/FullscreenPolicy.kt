package com.flowlynx.browser.toolbar

/**
 * Pure-JVM presentation rules for HTML5 fullscreen immersion and Start Page
 * omnibox overlap prevention (PR 1).
 *
 * Kept free of Android/Gecko dependencies so every state transition is
 * deterministically unit-tested.
 */
object FullscreenPolicy {

    /**
     * Authoritative window + chrome presentation state derived from whether the
     * active foreground tab is currently in HTML5 fullscreen.
     */
    data class FullscreenPresentation(
        val active: Boolean,
        val hideSystemBars: Boolean,
        val hideBrowserChrome: Boolean,
        val applySystemInsetsToContent: Boolean,
    )

    /**
     * Resolve immersive presentation for the active foreground tab.
     *
     * When [tabIsFullscreen] is true:
     * - system status and navigation bars stay hidden (transient swipe to peek),
     * - browser chrome (phone pill, wide rail, and floating expand bubble) is
     *   suppressed so rotation or scroll never respawns overlays over video,
     * - content container drops system-bar/cutout padding so media fills edge to edge.
     */
    fun resolvePresentation(tabIsFullscreen: Boolean): FullscreenPresentation =
        if (tabIsFullscreen) {
            FullscreenPresentation(
                active = true,
                hideSystemBars = true,
                hideBrowserChrome = true,
                applySystemInsetsToContent = false,
            )
        } else {
            FullscreenPresentation(
                active = false,
                hideSystemBars = false,
                hideBrowserChrome = false,
                applySystemInsetsToContent = true,
            )
        }

    /**
     * Start Page trigger capsule visibility.
     *
     * On phones and tablets, the Start Page's dummy search bar must disappear
     * the instant the real omnibox expands so the IME never pushes the real
     * bottom pill on top of the dummy capsule.
     */
    fun shouldShowStartPageSearchBar(
        emptyCanvasVisible: Boolean,
        urlEditorExpanded: Boolean,
    ): Boolean = emptyCanvasVisible && !urlEditorExpanded

    /**
     * Horizontal safe insets (in dp) for Start Page content so the centered search
     * capsule, header, and Shared Pins never clip behind or collide with the
     * floating wide-screen vertical side rail.
     */
    data class StartPageHorizontalInsets(
        val startDp: Float,
        val endDp: Float,
    )

    /**
     * Whether the Start Page canvas should be visible.
     *
     * Intentionally independent of Activity window focus: losing focus to Android
     * Recents / App Overview, notification shade, or multi-window must keep the
     * Start Page visible instead of exposing GeckoView's blank white cover.
     */
    fun shouldShowStartPageCanvas(
        emptyCanvasTitle: String?,
        splitModeActive: Boolean,
    ): Boolean = emptyCanvasTitle != null && !splitModeActive

    /**
     * Computes Start Page horizontal padding (in dp) given the viewport width and
     * optional floating vertical side rail edge (`"LEFT"` / `"RIGHT"`, or `null` on
     * phones and when the Zen Sidebar is already docked with a viewport margin).
     */
    fun resolveStartPageHorizontalInsets(
        viewportWidthDp: Float,
        floatingRailSide: String?,
        railWidthDp: Float = BubbleGeometry.WIDE_RAIL_WIDTH_DP,
        railInsetDp: Float = BubbleGeometry.WIDE_RAIL_INSET_DP,
        railGapDp: Float = 16f,
        maxContentWidthDp: Float = 520f,
    ): StartPageHorizontalInsets {
        if (floatingRailSide == null) {
            return StartPageHorizontalInsets(startDp = 20f, endDp = 20f)
        }
        val railReserve = railWidthDp + railInsetDp + railGapDp
        if (viewportWidthDp - 2f * railReserve >= maxContentWidthDp) {
            return StartPageHorizontalInsets(startDp = railReserve, endDp = railReserve)
        }
        val openEdge = 24f
        return if (floatingRailSide.equals("LEFT", ignoreCase = true)) {
            StartPageHorizontalInsets(startDp = railReserve, endDp = openEdge)
        } else {
            StartPageHorizontalInsets(startDp = openEdge, endDp = railReserve)
        }
    }

    /**
     * Whether switching away from an outgoing tab should proactively exit its
     * fullscreen session so background tabs never retain stale fullscreen state.
     */
    fun shouldExitFullscreenOnTabChange(
        outgoingTabFullscreen: Boolean,
        sameSession: Boolean,
    ): Boolean = outgoingTabFullscreen && !sameSession

    /**
     * Whether an orientation transition should trigger a post-layout GeckoView
     * surface/viewport refresh. Guards against undefined initial values and
     * no-op configuration callbacks (e.g., keyboard or UI-mode changes).
     */
    fun shouldRefreshSurfaceOnOrientationChange(
        previousOrientation: Int,
        newOrientation: Int,
    ): Boolean = previousOrientation != 0 && newOrientation != 0 && previousOrientation != newOrientation

    /**
     * Whether leaving content fullscreen should release a content-requested
     * screen orientation lock so phones return to normal auto-rotation.
     */
    fun shouldUnlockOrientationOnFullscreenExit(
        exitingFullscreen: Boolean,
        orientationLockedByContent: Boolean,
    ): Boolean = exitingFullscreen && orientationLockedByContent

    /**
     * Keep the floating toolbar container `INVISIBLE` whenever the in-window
     * Tab Manager overlay is open and settled, so `applyAdaptiveLayout()`
     * triggered by closing a tab or switching workspaces never flips an
     * `alpha = 0f` toolbar back to `View.VISIBLE` on top of `+ New Tab`.
     */
    fun shouldKeepFloatingToolbarInvisibleForOverview(
        overviewVisible: Boolean,
        overviewClosing: Boolean,
        overviewScrubControlled: Boolean,
    ): Boolean = overviewVisible && !overviewClosing && !overviewScrubControlled
}
