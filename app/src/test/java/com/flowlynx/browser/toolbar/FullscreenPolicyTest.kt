package com.flowlynx.browser.toolbar

import com.flowlynx.browser.tabs.Tab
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
}
