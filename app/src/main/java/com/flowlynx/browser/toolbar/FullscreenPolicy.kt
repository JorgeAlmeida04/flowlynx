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
     * Whether switching away from an outgoing tab should proactively exit its
     * fullscreen session so background tabs never retain stale fullscreen state.
     */
    fun shouldExitFullscreenOnTabChange(
        outgoingTabFullscreen: Boolean,
        sameSession: Boolean,
    ): Boolean = outgoingTabFullscreen && !sameSession
}
