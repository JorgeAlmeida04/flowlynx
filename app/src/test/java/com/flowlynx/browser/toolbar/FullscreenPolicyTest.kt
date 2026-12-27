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
}
