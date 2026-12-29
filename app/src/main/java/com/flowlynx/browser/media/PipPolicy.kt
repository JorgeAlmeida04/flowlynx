package com.flowlynx.browser.media

import kotlin.math.roundToInt

/**
 * Pure-JVM policy for v1.3.0 Fullscreen-Only Auto-PiP (Firefox Android model).
 *
 * Kept strictly free of Android and GeckoView imports so every Auto-PiP
 * eligibility check, legal aspect-ratio clamp, PiP-dismiss pause rule, and
 * chrome-suppression transition stays deterministically unit-tested.
 */
object PipPolicy {

    /** Conservative safe bounds inside Android's [0.418410, 2.39] PiP requirement. */
    const val MIN_ASPECT_RATIO = 0.42f
    const val MAX_ASPECT_RATIO = 2.38f

    const val DEFAULT_ASPECT_WIDTH = 16
    const val DEFAULT_ASPECT_HEIGHT = 9

    private const val ASPECT_SCALE = 1000

    data class AspectRatio(
        val numerator: Int,
        val denominator: Int,
    )

    /**
     * Fullscreen-only Auto-PiP eligibility:
     * triggers ONLY when a video is playing in HTML5 fullscreen with Auto-PiP
     * enabled and no blocking overlay/sheet is open. Inline (non-fullscreen)
     * videos hand off to Background Play audio instead of shrinking a full webpage.
     */
    fun shouldArmAutoPip(
        autoPipEnabled: Boolean,
        isTabFullscreen: Boolean,
        isMediaPlaying: Boolean,
        isOverviewVisible: Boolean,
        hasBlockingSheet: Boolean,
        isFastSetupVisible: Boolean,
    ): Boolean = autoPipEnabled &&
        isTabFullscreen &&
        isMediaPlaying &&
        !isOverviewVisible &&
        !hasBlockingSheet &&
        !isFastSetupVisible

    /**
     * On API 30 (`minSdk = 30`), Android lacks `setAutoEnterEnabled(true)`, so
     * `onUserLeaveHint()` explicitly calls `enterPictureInPictureMode(params)`.
     * On API 31+, `setAutoEnterEnabled(true)` handles the home swipe natively.
     */
    fun shouldEnterPipOnUserLeaveHint(
        apiLevel: Int,
        autoPipEnabled: Boolean,
        isTabFullscreen: Boolean,
        isMediaPlaying: Boolean,
        isOverviewVisible: Boolean,
        hasBlockingSheet: Boolean,
        isFastSetupVisible: Boolean,
    ): Boolean = apiLevel < 31 && shouldArmAutoPip(
        autoPipEnabled = autoPipEnabled,
        isTabFullscreen = isTabFullscreen,
        isMediaPlaying = isMediaPlaying,
        isOverviewVisible = isOverviewVisible,
        hasBlockingSheet = hasBlockingSheet,
        isFastSetupVisible = isFastSetupVisible,
    )

    /**
     * Clamp reported video dimensions to Android's legal PiP aspect ratio range
     * (`[0.42, 2.38]`) so extreme ultrawide or tall clips never throw
     * `IllegalArgumentException` in `PictureInPictureParams.Builder.setAspectRatio`.
     */
    fun resolveAspectRatio(videoWidth: Int, videoHeight: Int): AspectRatio {
        if (videoWidth <= 0 || videoHeight <= 0) {
            return AspectRatio(DEFAULT_ASPECT_WIDTH, DEFAULT_ASPECT_HEIGHT)
        }
        val raw = videoWidth.toFloat() / videoHeight.toFloat()
        if (!raw.isFinite() || raw <= 0f) {
            return AspectRatio(DEFAULT_ASPECT_WIDTH, DEFAULT_ASPECT_HEIGHT)
        }
        val clamped = raw.coerceIn(MIN_ASPECT_RATIO, MAX_ASPECT_RATIO)
        val num = (clamped * ASPECT_SCALE).roundToInt().coerceAtLeast(1)
        return AspectRatio(num, ASPECT_SCALE)
    }

    /**
     * When the user explicitly dismisses the floating PiP window (`X` or drag-close),
     * Android delivers `onPictureInPictureModeChanged(false)` while the Activity is
     * no longer STARTED (`CREATED`). Pause playback cleanly rather than continuing
     * unexpected audio after the user explicitly closed the video.
     */
    fun shouldPauseOnPipExit(
        isNowInPip: Boolean,
        wasInPip: Boolean,
        isLifecycleAtLeastStarted: Boolean,
        isChangingConfigurations: Boolean,
    ): Boolean = !isNowInPip &&
        wasInPip &&
        !isLifecycleAtLeastStarted &&
        !isChangingConfigurations

    /**
     * When the user expands out of PiP back into the Activity (lifecycle is at
     * least STARTED and not a config change), GeckoView must be notified of the
     * restored full window configuration and viewport bounds because config
     * notifications were suppressed while inside tiny PiP bounds.
     */
    fun shouldResyncViewportOnPipExit(
        isNowInPip: Boolean,
        wasInPip: Boolean,
        isLifecycleAtLeastStarted: Boolean,
        isChangingConfigurations: Boolean,
    ): Boolean = !isNowInPip &&
        wasInPip &&
        isLifecycleAtLeastStarted &&
        !isChangingConfigurations

    /** Re-assert foreground session active state when expanding back from PiP. */
    fun shouldResumeSessionActiveOnPipExit(
        isNowInPip: Boolean,
        wasInPip: Boolean,
        isLifecycleAtLeastStarted: Boolean,
    ): Boolean = !isNowInPip && wasInPip && isLifecycleAtLeastStarted

    /** Browser chrome (toolbar, side rail, Zen sidebar, media chip) hides in fullscreen or PiP. */
    fun shouldHideBrowserChrome(
        isInPictureInPicture: Boolean,
        isContentFullscreen: Boolean,
    ): Boolean = isInPictureInPicture || isContentFullscreen

    /** Skip `onUiBackgrounded` checkpoint flushes when pausing only to enter PiP or rotate. */
    fun shouldSkipBackgroundWorkOnPause(
        isInPictureInPicture: Boolean,
        isChangingConfigurations: Boolean,
    ): Boolean = isInPictureInPicture || isChangingConfigurations
}
