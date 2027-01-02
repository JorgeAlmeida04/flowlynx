package com.flowlynx.browser.toolbar

/**
 * Pure-JVM presentation rules for HTML5 fullscreen immersion and Start Page
 * omnibox overlap prevention (PR 1).
 *
 * Kept free of Android/Gecko dependencies so every state transition is
 * deterministically unit-tested.
 */
object FullscreenPolicy {

    /** Follow Android's Auto-Rotate: portrait-locked phones stay vertical fullscreen (Brave model). */
    const val ORIENTATION_FOLLOW_SYSTEM = "FOLLOW_SYSTEM"

    /** Allow and prefer landscape whenever entering video fullscreen. */
    const val ORIENTATION_ALWAYS_LANDSCAPE = "ALWAYS_LANDSCAPE"

    /** Stay in portrait fullscreen even when Android Auto-Rotate is enabled. */
    const val ORIENTATION_STAY_PORTRAIT = "STAY_PORTRAIT"

    const val DEFAULT_FULLSCREEN_ORIENTATION = ORIENTATION_FOLLOW_SYSTEM

    // Mirrors android.content.pm.ActivityInfo constants for pure-JVM testing.
    const val ACTIVITY_INFO_LANDSCAPE = 0
    const val ACTIVITY_INFO_PORTRAIT = 1
    const val ACTIVITY_INFO_SENSOR_LANDSCAPE = 6
    const val ACTIVITY_INFO_SENSOR_PORTRAIT = 7
    const val ACTIVITY_INFO_REVERSE_LANDSCAPE = 8
    const val ACTIVITY_INFO_USER_LANDSCAPE = 11
    const val ACTIVITY_INFO_USER_PORTRAIT = 12

    enum class OrientationLockDecision {
        ALLOW_REQUESTED,
        DENY_KEEP_CURRENT,
    }

    /** Sanitize persisted fullscreen orientation token; unknown/blank -> `FOLLOW_SYSTEM`. */
    fun sanitizeFullscreenOrientationMode(raw: String?): String = when (raw?.trim()?.uppercase()) {
        ORIENTATION_ALWAYS_LANDSCAPE -> ORIENTATION_ALWAYS_LANDSCAPE
        ORIENTATION_STAY_PORTRAIT -> ORIENTATION_STAY_PORTRAIT
        else -> ORIENTATION_FOLLOW_SYSTEM
    }

    /** True when a site's orientation lock request asks for any landscape orientation. */
    fun isLandscapeOrientationRequest(activityInfoOrientation: Int): Boolean =
        activityInfoOrientation == ACTIVITY_INFO_LANDSCAPE ||
            activityInfoOrientation == ACTIVITY_INFO_SENSOR_LANDSCAPE ||
            activityInfoOrientation == ACTIVITY_INFO_REVERSE_LANDSCAPE ||
            activityInfoOrientation == ACTIVITY_INFO_USER_LANDSCAPE

    /**
     * Decide whether to honor a webpage's `screen.orientation.lock(...)` request.
     *
     * - `FOLLOW_SYSTEM` (default): matches Brave/Chromium — denies forced landscape
     *   when Android Auto-Rotate is OFF so videos stay cleanly in vertical fullscreen.
     * - `ALWAYS_LANDSCAPE`: allows site orientation locks normally.
     * - `STAY_PORTRAIT`: denies landscape lock requests even with Auto-Rotate ON.
     */
    fun resolveContentOrientationLock(
        mode: String,
        systemAutoRotateEnabled: Boolean,
        requestedOrientation: Int,
    ): OrientationLockDecision {
        val landscapeRequested = isLandscapeOrientationRequest(requestedOrientation)
        return when (sanitizeFullscreenOrientationMode(mode)) {
            ORIENTATION_STAY_PORTRAIT ->
                if (landscapeRequested) OrientationLockDecision.DENY_KEEP_CURRENT
                else OrientationLockDecision.ALLOW_REQUESTED
            ORIENTATION_ALWAYS_LANDSCAPE -> OrientationLockDecision.ALLOW_REQUESTED
            else ->
                if (landscapeRequested && !systemAutoRotateEnabled) OrientationLockDecision.DENY_KEEP_CURRENT
                else OrientationLockDecision.ALLOW_REQUESTED
        }
    }

    /**
     * Optional Activity orientation to request when entering HTML5 fullscreen.
     * Returns `null` for `FOLLOW_SYSTEM` so the device's natural orientation applies.
     */
    fun resolveFullscreenEntryOrientation(mode: String): Int? = when (sanitizeFullscreenOrientationMode(mode)) {
        ORIENTATION_ALWAYS_LANDSCAPE -> ACTIVITY_INFO_SENSOR_LANDSCAPE
        ORIENTATION_STAY_PORTRAIT -> ACTIVITY_INFO_SENSOR_PORTRAIT
        else -> null
    }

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
     * On phones where the bottom navigation bar already displays the real
     * `"Search or enter address"` pill (`hasBottomSearchBar = true`), and on
     * big screens where the docked Zen Sidebar exposes its address capsule
     * (`zenSidebarDocked = true`), the centered Start Page dummy capsule is
     * omitted. On Floating Rail big screens, it remains available and hides
     * the instant the real omnibox expands.
     */
    fun shouldShowStartPageSearchBar(
        emptyCanvasVisible: Boolean,
        urlEditorExpanded: Boolean,
        hasBottomSearchBar: Boolean = false,
        zenSidebarDocked: Boolean = false,
    ): Boolean = emptyCanvasVisible && !urlEditorExpanded && !hasBottomSearchBar && !zenSidebarDocked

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

    // --- v1.5.4 Active-media fullscreen vertical swipe-to-exit (up & down) ---

    const val FULLSCREEN_SWIPE_EXIT_EDGE_INSET_DP = 48f
    const val FULLSCREEN_SWIPE_EXIT_INTERCEPT_DP = 44f
    const val FULLSCREEN_SWIPE_EXIT_MIN_DISTANCE_DP = 88f
    const val FULLSCREEN_SWIPE_EXIT_FLICK_MIN_DISTANCE_DP = 48f
    const val FULLSCREEN_SWIPE_EXIT_FLICK_VELOCITY_DP_PER_SEC = 520f
    const val FULLSCREEN_SWIPE_EXIT_AXIS_RATIO = 1.8f

    private val VIDEO_MEDIA_HOSTS = setOf(
        "youtube.com",
        "youtu.be",
        "vimeo.com",
        "twitch.tv",
        "dailymotion.com",
        "odysee.com",
        "rumble.com",
        "bilibili.com",
    )

    /** True when [rawUrl] belongs to a dedicated video host (covers paused/early fullscreen). */
    fun isVideoMediaHost(rawUrl: String?): Boolean {
        val raw = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val host = try {
            java.net.URI(raw).host?.lowercase()?.removePrefix("www.")?.removePrefix("m.")
        } catch (_: Exception) {
            null
        } ?: return false
        return VIDEO_MEDIA_HOSTS.any { candidate ->
            host == candidate || host.endsWith(".$candidate")
        }
    }

    /**
     * Eligibility check for starting a mid-screen vertical swipe-to-exit gesture
     * during HTML5 fullscreen playback.
     *
     * Strictly requires fullscreen + active media (or known video host) so
     * fullscreen web games and document viewers stay untouched, and excludes the
     * top/bottom 48dp system gesture bands so Android's notification shade and
     * Home/Recents gestures are never intercepted.
     */
    fun isFullscreenSwipeExitEligible(
        isContentFullscreen: Boolean,
        isInPictureInPicture: Boolean,
        hasActiveMediaSession: Boolean,
        currentUrl: String?,
        startYPx: Float,
        viewportHeightPx: Float,
        density: Float,
    ): Boolean {
        if (!isContentFullscreen || isInPictureInPicture) return false
        if (!hasActiveMediaSession && !isVideoMediaHost(currentUrl)) return false
        val safeDensity = density.coerceAtLeast(0.1f)
        val edgeInsetPx = FULLSCREEN_SWIPE_EXIT_EDGE_INSET_DP * safeDensity
        if (viewportHeightPx <= edgeInsetPx * 2f) return false
        return startYPx >= edgeInsetPx && startYPx <= (viewportHeightPx - edgeInsetPx)
    }

    /**
     * Decide when a vertical-dominant drag on fullscreen media should claim the
     * touch stream from GeckoView (supporting both swipe-up and swipe-down).
     */
    fun shouldInterceptFullscreenVerticalSwipe(
        dxPx: Float,
        dyPx: Float,
        density: Float,
    ): Boolean {
        if (!dxPx.isFinite() || !dyPx.isFinite()) return false
        val safeDensity = density.coerceAtLeast(0.1f)
        val absDx = kotlin.math.abs(dxPx)
        val absDy = kotlin.math.abs(dyPx)
        return absDy >= FULLSCREEN_SWIPE_EXIT_INTERCEPT_DP * safeDensity &&
            absDy >= absDx * FULLSCREEN_SWIPE_EXIT_AXIS_RATIO
    }

    /**
     * Final release decision for exiting fullscreen media via a decisive
     * vertical swipe (either upward or downward) on the video surface.
     */
    fun shouldExitFullscreenForVerticalSwipe(
        dxPx: Float,
        dyPx: Float,
        velocityYPxPerSec: Float,
        density: Float,
    ): Boolean {
        if (!dxPx.isFinite() || !dyPx.isFinite()) return false
        val safeDensity = density.coerceAtLeast(0.1f)
        val absDx = kotlin.math.abs(dxPx)
        val absDy = kotlin.math.abs(dyPx)
        if (absDy < absDx * FULLSCREEN_SWIPE_EXIT_AXIS_RATIO) return false
        if (absDy >= FULLSCREEN_SWIPE_EXIT_MIN_DISTANCE_DP * safeDensity) return true
        val safeVel = if (velocityYPxPerSec.isFinite()) velocityYPxPerSec else 0f
        val sameDirection = (dyPx > 0f && safeVel > 0f) || (dyPx < 0f && safeVel < 0f)
        return sameDirection &&
            absDy >= FULLSCREEN_SWIPE_EXIT_FLICK_MIN_DISTANCE_DP * safeDensity &&
            kotlin.math.abs(safeVel) >= FULLSCREEN_SWIPE_EXIT_FLICK_VELOCITY_DP_PER_SEC * safeDensity
    }
}
