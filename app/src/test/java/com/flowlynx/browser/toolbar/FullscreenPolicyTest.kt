package com.flowlynx.browser.toolbar

import com.flowlynx.browser.tabs.Tab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FullscreenPolicyTest {

    @Test
    fun resolvePresentation_fullscreenHidesSystemBarsChromeAndInsets() {
        val presentation = FullscreenPolicy.resolvePresentation(tabIsFullscreen = true)
        assertTrue(presentation.active)
        assertTrue(presentation.hideSystemBars)
        assertTrue(presentation.hideBrowserChrome)
        assertFalse(presentation.applySystemInsetsToContent)
    }

    @Test
    fun resolvePresentation_normalShowsSystemBarsChromeAndInsets() {
        val presentation = FullscreenPolicy.resolvePresentation(tabIsFullscreen = false)
        assertFalse(presentation.active)
        assertFalse(presentation.hideSystemBars)
        assertFalse(presentation.hideBrowserChrome)
        assertTrue(presentation.applySystemInsetsToContent)
    }

    @Test
    fun startPageSearchBar_hiddenWheneverRealOmniboxIsExpanded() {
        assertTrue(
            FullscreenPolicy.shouldShowStartPageSearchBar(
                emptyCanvasVisible = true,
                urlEditorExpanded = false,
            ),
        )
        assertFalse(
            FullscreenPolicy.shouldShowStartPageSearchBar(
                emptyCanvasVisible = true,
                urlEditorExpanded = true,
            ),
        )
        assertFalse(
            FullscreenPolicy.shouldShowStartPageSearchBar(
                emptyCanvasVisible = false,
                urlEditorExpanded = false,
            ),
        )
        assertFalse(
            FullscreenPolicy.shouldShowStartPageSearchBar(
                emptyCanvasVisible = false,
                urlEditorExpanded = true,
            ),
        )
        // Phones with an always-visible bottom search bar never duplicate the search bar.
        assertFalse(
            FullscreenPolicy.shouldShowStartPageSearchBar(
                emptyCanvasVisible = true,
                urlEditorExpanded = false,
                hasBottomSearchBar = true,
            ),
        )
        assertTrue(
            FullscreenPolicy.shouldShowStartPageSearchBar(
                emptyCanvasVisible = true,
                urlEditorExpanded = false,
                hasBottomSearchBar = false,
                zenSidebarDocked = false,
            ),
        )
        // Docked Zen Sidebar omits the Start Page dummy capsule and opens centered command search on click.
        assertFalse(
            FullscreenPolicy.shouldShowStartPageSearchBar(
                emptyCanvasVisible = true,
                urlEditorExpanded = false,
                hasBottomSearchBar = false,
                zenSidebarDocked = true,
            ),
        )
    }

    @Test
    fun tabChange_exitsFullscreenOnlyWhenOutgoingDiffersAndWasFullscreen() {
        assertTrue(
            FullscreenPolicy.shouldExitFullscreenOnTabChange(
                outgoingTabFullscreen = true,
                sameSession = false,
            ),
        )
        assertFalse(
            FullscreenPolicy.shouldExitFullscreenOnTabChange(
                outgoingTabFullscreen = true,
                sameSession = true,
            ),
        )
        assertFalse(
            FullscreenPolicy.shouldExitFullscreenOnTabChange(
                outgoingTabFullscreen = false,
                sameSession = false,
            ),
        )
    }

    @Test
    fun tab_defaultsToNotFullscreen() {
        val tab = Tab()
        assertFalse(tab.isFullscreen)
        tab.isFullscreen = true
        assertTrue(tab.isFullscreen)
    }

    @Test
    fun startPageCanvas_staysVisibleWithoutWindowFocusUnlessSplitModeActive() {
        assertTrue(
            FullscreenPolicy.shouldShowStartPageCanvas(
                emptyCanvasTitle = "No tabs in this workspace",
                splitModeActive = false,
            ),
        )
        assertFalse(
            FullscreenPolicy.shouldShowStartPageCanvas(
                emptyCanvasTitle = "No tabs in this workspace",
                splitModeActive = true,
            ),
        )
        assertFalse(
            FullscreenPolicy.shouldShowStartPageCanvas(
                emptyCanvasTitle = null,
                splitModeActive = false,
            ),
        )
    }

    @Test
    fun startPageHorizontalInsets_reservesFloatingRailClearanceOnPortraitTablets() {
        val rightDocked = FullscreenPolicy.resolveStartPageHorizontalInsets(
            viewportWidthDp = 640f,
            floatingRailSide = "RIGHT",
        )
        assertEquals(24f, rightDocked.startDp, 0.01f)
        assertEquals(102f, rightDocked.endDp, 0.01f)

        val leftDocked = FullscreenPolicy.resolveStartPageHorizontalInsets(
            viewportWidthDp = 640f,
            floatingRailSide = "LEFT",
        )
        assertEquals(102f, leftDocked.startDp, 0.01f)
        assertEquals(24f, leftDocked.endDp, 0.01f)
    }

    @Test
    fun startPageHorizontalInsets_centersSymmetricallyOnLandscapeTabletsAndLeavesPhonesUnchanged() {
        val landscape = FullscreenPolicy.resolveStartPageHorizontalInsets(
            viewportWidthDp = 1024f,
            floatingRailSide = "RIGHT",
        )
        assertEquals(102f, landscape.startDp, 0.01f)
        assertEquals(102f, landscape.endDp, 0.01f)

        val phoneOrDockedSidebar = FullscreenPolicy.resolveStartPageHorizontalInsets(
            viewportWidthDp = 412f,
            floatingRailSide = null,
        )
        assertEquals(20f, phoneOrDockedSidebar.startDp, 0.01f)
        assertEquals(20f, phoneOrDockedSidebar.endDp, 0.01f)
    }

    @Test
    fun orientationSurfaceRefresh_firesOnlyOnRealOrientationTransition() {
        assertTrue(FullscreenPolicy.shouldRefreshSurfaceOnOrientationChange(previousOrientation = 1, newOrientation = 2))
        assertTrue(FullscreenPolicy.shouldRefreshSurfaceOnOrientationChange(previousOrientation = 2, newOrientation = 1))
        assertFalse(FullscreenPolicy.shouldRefreshSurfaceOnOrientationChange(previousOrientation = 1, newOrientation = 1))
        assertFalse(FullscreenPolicy.shouldRefreshSurfaceOnOrientationChange(previousOrientation = 0, newOrientation = 1))
        assertFalse(FullscreenPolicy.shouldRefreshSurfaceOnOrientationChange(previousOrientation = 1, newOrientation = 0))
    }

    @Test
    fun fullscreenExit_unlocksOrientationOnlyWhenContentLockedIt() {
        assertTrue(FullscreenPolicy.shouldUnlockOrientationOnFullscreenExit(exitingFullscreen = true, orientationLockedByContent = true))
        assertFalse(FullscreenPolicy.shouldUnlockOrientationOnFullscreenExit(exitingFullscreen = true, orientationLockedByContent = false))
        assertFalse(FullscreenPolicy.shouldUnlockOrientationOnFullscreenExit(exitingFullscreen = false, orientationLockedByContent = true))
    }

    @Test
    fun floatingToolbar_staysInvisibleWhileTabOverviewIsOpen() {
        assertTrue(
            FullscreenPolicy.shouldKeepFloatingToolbarInvisibleForOverview(
                overviewVisible = true,
                overviewClosing = false,
                overviewScrubControlled = false,
            ),
        )
        assertFalse(
            FullscreenPolicy.shouldKeepFloatingToolbarInvisibleForOverview(
                overviewVisible = false,
                overviewClosing = false,
                overviewScrubControlled = false,
            ),
        )
        assertFalse(
            FullscreenPolicy.shouldKeepFloatingToolbarInvisibleForOverview(
                overviewVisible = true,
                overviewClosing = true,
                overviewScrubControlled = false,
            ),
        )
        assertFalse(
            FullscreenPolicy.shouldKeepFloatingToolbarInvisibleForOverview(
                overviewVisible = true,
                overviewClosing = false,
                overviewScrubControlled = true,
            ),
        )
    }

    @Test
    fun fullscreenOrientationMode_sanitizesKnownTokensAndDefaultsToFollowSystem() {
        assertEquals(
            FullscreenPolicy.ORIENTATION_FOLLOW_SYSTEM,
            FullscreenPolicy.sanitizeFullscreenOrientationMode(null),
        )
        assertEquals(
            FullscreenPolicy.ORIENTATION_FOLLOW_SYSTEM,
            FullscreenPolicy.sanitizeFullscreenOrientationMode("unknown"),
        )
        assertEquals(
            FullscreenPolicy.ORIENTATION_ALWAYS_LANDSCAPE,
            FullscreenPolicy.sanitizeFullscreenOrientationMode("always_landscape"),
        )
        assertEquals(
            FullscreenPolicy.ORIENTATION_STAY_PORTRAIT,
            FullscreenPolicy.sanitizeFullscreenOrientationMode(" STAY_PORTRAIT "),
        )
    }

    @Test
    fun contentOrientationLock_respectsBraveStyleAutoRotateAndExplicitModes() {
        // FOLLOW_SYSTEM denies forced landscape when system Auto-Rotate is OFF (vertical fullscreen).
        assertEquals(
            FullscreenPolicy.OrientationLockDecision.DENY_KEEP_CURRENT,
            FullscreenPolicy.resolveContentOrientationLock(
                mode = FullscreenPolicy.ORIENTATION_FOLLOW_SYSTEM,
                systemAutoRotateEnabled = false,
                requestedOrientation = FullscreenPolicy.ACTIVITY_INFO_LANDSCAPE,
            ),
        )
        // FOLLOW_SYSTEM allows landscape when system Auto-Rotate is ON.
        assertEquals(
            FullscreenPolicy.OrientationLockDecision.ALLOW_REQUESTED,
            FullscreenPolicy.resolveContentOrientationLock(
                mode = FullscreenPolicy.ORIENTATION_FOLLOW_SYSTEM,
                systemAutoRotateEnabled = true,
                requestedOrientation = FullscreenPolicy.ACTIVITY_INFO_SENSOR_LANDSCAPE,
            ),
        )
        // STAY_PORTRAIT always denies landscape locks even with Auto-Rotate ON, while allowing portrait.
        assertEquals(
            FullscreenPolicy.OrientationLockDecision.DENY_KEEP_CURRENT,
            FullscreenPolicy.resolveContentOrientationLock(
                mode = FullscreenPolicy.ORIENTATION_STAY_PORTRAIT,
                systemAutoRotateEnabled = true,
                requestedOrientation = FullscreenPolicy.ACTIVITY_INFO_USER_LANDSCAPE,
            ),
        )
        assertEquals(
            FullscreenPolicy.OrientationLockDecision.ALLOW_REQUESTED,
            FullscreenPolicy.resolveContentOrientationLock(
                mode = FullscreenPolicy.ORIENTATION_STAY_PORTRAIT,
                systemAutoRotateEnabled = true,
                requestedOrientation = FullscreenPolicy.ACTIVITY_INFO_PORTRAIT,
            ),
        )
        // ALWAYS_LANDSCAPE allows landscape locks even when system Auto-Rotate is OFF.
        assertEquals(
            FullscreenPolicy.OrientationLockDecision.ALLOW_REQUESTED,
            FullscreenPolicy.resolveContentOrientationLock(
                mode = FullscreenPolicy.ORIENTATION_ALWAYS_LANDSCAPE,
                systemAutoRotateEnabled = false,
                requestedOrientation = FullscreenPolicy.ACTIVITY_INFO_LANDSCAPE,
            ),
        )
    }

    @Test
    fun fullscreenEntryOrientation_mapsEachModeCleanly() {
        assertEquals(null, FullscreenPolicy.resolveFullscreenEntryOrientation(FullscreenPolicy.ORIENTATION_FOLLOW_SYSTEM))
        assertEquals(
            FullscreenPolicy.ACTIVITY_INFO_SENSOR_LANDSCAPE,
            FullscreenPolicy.resolveFullscreenEntryOrientation(FullscreenPolicy.ORIENTATION_ALWAYS_LANDSCAPE),
        )
        assertEquals(
            FullscreenPolicy.ACTIVITY_INFO_SENSOR_PORTRAIT,
            FullscreenPolicy.resolveFullscreenEntryOrientation(FullscreenPolicy.ORIENTATION_STAY_PORTRAIT),
        )
    }

    @Test
    fun fullscreenSwipeExit_eligibilityRequiresFullscreenMediaAndMidScreenBand() {
        val density = 2f
        val heightPx = 800f * density
        // Mid-screen touch on fullscreen YouTube video is eligible.
        assertTrue(
            FullscreenPolicy.isFullscreenSwipeExitEligible(
                isContentFullscreen = true,
                isInPictureInPicture = false,
                hasActiveMediaSession = false,
                currentUrl = "https://m.youtube.com/watch?v=abc123",
                startYPx = 400f * density,
                viewportHeightPx = heightPx,
                density = density,
            ),
        )
        // Active media session on any host is eligible.
        assertTrue(
            FullscreenPolicy.isFullscreenSwipeExitEligible(
                isContentFullscreen = true,
                isInPictureInPicture = false,
                hasActiveMediaSession = true,
                currentUrl = "https://example.org/player",
                startYPx = 300f * density,
                viewportHeightPx = heightPx,
                density = density,
            ),
        )
        // Non-media fullscreen web game is NOT eligible.
        assertFalse(
            FullscreenPolicy.isFullscreenSwipeExitEligible(
                isContentFullscreen = true,
                isInPictureInPicture = false,
                hasActiveMediaSession = false,
                currentUrl = "https://example.org/canvas-game",
                startYPx = 400f * density,
                viewportHeightPx = heightPx,
                density = density,
            ),
        )
        // Top and bottom 48dp system gesture zones are excluded.
        assertFalse(
            FullscreenPolicy.isFullscreenSwipeExitEligible(
                isContentFullscreen = true,
                isInPictureInPicture = false,
                hasActiveMediaSession = true,
                currentUrl = "https://m.youtube.com/watch?v=abc123",
                startYPx = 20f * density,
                viewportHeightPx = heightPx,
                density = density,
            ),
        )
        assertFalse(
            FullscreenPolicy.isFullscreenSwipeExitEligible(
                isContentFullscreen = true,
                isInPictureInPicture = false,
                hasActiveMediaSession = true,
                currentUrl = "https://m.youtube.com/watch?v=abc123",
                startYPx = 770f * density,
                viewportHeightPx = heightPx,
                density = density,
            ),
        )
        // PiP or non-fullscreen is never eligible.
        assertFalse(
            FullscreenPolicy.isFullscreenSwipeExitEligible(
                isContentFullscreen = true,
                isInPictureInPicture = true,
                hasActiveMediaSession = true,
                currentUrl = "https://m.youtube.com/watch?v=abc123",
                startYPx = 400f * density,
                viewportHeightPx = heightPx,
                density = density,
            ),
        )
        assertFalse(
            FullscreenPolicy.isFullscreenSwipeExitEligible(
                isContentFullscreen = false,
                isInPictureInPicture = false,
                hasActiveMediaSession = true,
                currentUrl = "https://m.youtube.com/watch?v=abc123",
                startYPx = 400f * density,
                viewportHeightPx = heightPx,
                density = density,
            ),
        )
    }

    @Test
    fun fullscreenSwipeExit_supportsBothUpAndDownWhileIgnoringHorizontalScrubs() {
        val density = 2f
        // Decisive swipe-up exits fullscreen.
        assertTrue(
            FullscreenPolicy.shouldExitFullscreenForVerticalSwipe(
                dxPx = 10f * density,
                dyPx = -96f * density,
                velocityYPxPerSec = -200f * density,
                density = density,
            ),
        )
        // Decisive swipe-down also exits fullscreen.
        assertTrue(
            FullscreenPolicy.shouldExitFullscreenForVerticalSwipe(
                dxPx = -12f * density,
                dyPx = 96f * density,
                velocityYPxPerSec = 150f * density,
                density = density,
            ),
        )
        // Quick vertical flick (>=48dp and >=520dp/s) exits in either direction.
        assertTrue(
            FullscreenPolicy.shouldExitFullscreenForVerticalSwipe(
                dxPx = 5f * density,
                dyPx = -54f * density,
                velocityYPxPerSec = -650f * density,
                density = density,
            ),
        )
        // Horizontal timeline scrub never triggers exit.
        assertFalse(
            FullscreenPolicy.shouldExitFullscreenForVerticalSwipe(
                dxPx = 120f * density,
                dyPx = -100f * density,
                velocityYPxPerSec = -800f * density,
                density = density,
            ),
        )
        // Small accidental vertical nudge never triggers exit.
        assertFalse(
            FullscreenPolicy.shouldExitFullscreenForVerticalSwipe(
                dxPx = 2f * density,
                dyPx = -30f * density,
                velocityYPxPerSec = -100f * density,
                density = density,
            ),
        )
    }
}
