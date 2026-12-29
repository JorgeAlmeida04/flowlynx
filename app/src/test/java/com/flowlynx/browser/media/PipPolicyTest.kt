package com.flowlynx.browser.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PipPolicyTest {

    @Test
    fun autoPip_armsOnlyForFullscreenPlayingMediaWithoutOverlays() {
        assertTrue(
            PipPolicy.shouldArmAutoPip(
                autoPipEnabled = true,
                isTabFullscreen = true,
                isMediaPlaying = true,
                isOverviewVisible = false,
                hasBlockingSheet = false,
                isFastSetupVisible = false,
            ),
        )
        // Inline (non-fullscreen) video does NOT trigger Auto-PiP (Firefox Android model).
        assertFalse(
            PipPolicy.shouldArmAutoPip(
                autoPipEnabled = true,
                isTabFullscreen = false,
                isMediaPlaying = true,
                isOverviewVisible = false,
                hasBlockingSheet = false,
                isFastSetupVisible = false,
            ),
        )
        // Disabled preference, paused media, or open overlays suppress Auto-PiP.
        assertFalse(PipPolicy.shouldArmAutoPip(false, true, true, false, false, false))
        assertFalse(PipPolicy.shouldArmAutoPip(true, true, false, false, false, false))
        assertFalse(PipPolicy.shouldArmAutoPip(true, true, true, true, false, false))
        assertFalse(PipPolicy.shouldArmAutoPip(true, true, true, false, true, false))
        assertFalse(PipPolicy.shouldArmAutoPip(true, true, true, false, false, true))
    }

    @Test
    fun userLeaveHintFallback_runsOnlyBelowApi31() {
        assertTrue(PipPolicy.shouldEnterPipOnUserLeaveHint(30, true, true, true, false, false, false))
        assertFalse(PipPolicy.shouldEnterPipOnUserLeaveHint(31, true, true, true, false, false, false))
        assertFalse(PipPolicy.shouldEnterPipOnUserLeaveHint(35, true, true, true, false, false, false))
        assertFalse(PipPolicy.shouldEnterPipOnUserLeaveHint(30, true, false, true, false, false, false))
    }

    @Test
    fun aspectRatio_clampsExtremeDimensionsWithinAndroidLegalBounds() {
        val defaultRatio = PipPolicy.resolveAspectRatio(0, 0)
        assertEquals(16, defaultRatio.numerator)
        assertEquals(9, defaultRatio.denominator)

        val standard = PipPolicy.resolveAspectRatio(1920, 1080)
        val standardFloat = standard.numerator.toFloat() / standard.denominator.toFloat()
        assertEquals(16f / 9f, standardFloat, 0.01f)

        val ultraWide = PipPolicy.resolveAspectRatio(5000, 500)
        val ultraWideFloat = ultraWide.numerator.toFloat() / ultraWide.denominator.toFloat()
        assertTrue(ultraWideFloat <= 2.39f && ultraWideFloat >= 2.37f)

        val superTall = PipPolicy.resolveAspectRatio(200, 4000)
        val superTallFloat = superTall.numerator.toFloat() / superTall.denominator.toFloat()
        assertTrue(superTallFloat >= 0.419f && superTallFloat <= 0.43f)
    }

    @Test
    fun pipExit_pausesOnlyWhenDismissedNotWhenExpanded() {
        // User tapped X / swiped PiP away -> exits PiP while lifecycle is CREATED (not STARTED).
        assertTrue(
            PipPolicy.shouldPauseOnPipExit(
                isNowInPip = false,
                wasInPip = true,
                isLifecycleAtLeastStarted = false,
                isChangingConfigurations = false,
            ),
        )
        // User tapped expand -> exits PiP while lifecycle is STARTED/RESUMED -> keep playing!
        assertFalse(
            PipPolicy.shouldPauseOnPipExit(
                isNowInPip = false,
                wasInPip = true,
                isLifecycleAtLeastStarted = true,
                isChangingConfigurations = false,
            ),
        )
        // Entering PiP or config change never pauses.
        assertFalse(PipPolicy.shouldPauseOnPipExit(true, false, true, false))
        assertFalse(PipPolicy.shouldPauseOnPipExit(false, true, false, true))
    }

    @Test
    fun pipExit_resyncsViewportAndResumesActiveOnlyWhenExpandingBackToForeground() {
        assertTrue(
            PipPolicy.shouldResyncViewportOnPipExit(
                isNowInPip = false,
                wasInPip = true,
                isLifecycleAtLeastStarted = true,
                isChangingConfigurations = false,
            ),
        )
        assertTrue(
            PipPolicy.shouldResumeSessionActiveOnPipExit(
                isNowInPip = false,
                wasInPip = true,
                isLifecycleAtLeastStarted = true,
            ),
        )
        // Dismissed PiP (not STARTED) or entering PiP does not resync foreground viewport.
        assertFalse(PipPolicy.shouldResyncViewportOnPipExit(false, true, false, false))
        assertFalse(PipPolicy.shouldResyncViewportOnPipExit(true, false, true, false))
        assertFalse(PipPolicy.shouldResyncViewportOnPipExit(false, true, true, true))
        assertFalse(PipPolicy.shouldResumeSessionActiveOnPipExit(false, true, false))
        assertFalse(PipPolicy.shouldResumeSessionActiveOnPipExit(true, false, true))
    }

    @Test
    fun pipActions_alwaysProvidePlayPauseAndPreserveSurfaceWhenOrientationUnchanged() {
        assertTrue(PipPolicy.shouldAttachManualPipActions(hasActivePlatformMediaSession = true))
        assertTrue(PipPolicy.shouldAttachManualPipActions(hasActivePlatformMediaSession = false))

        // Portrait -> PiP -> Portrait must NOT recreate the GeckoView surface.
        assertFalse(PipPolicy.shouldRequestNewSurfaceOnPipExit(orientationBeforePip = 1, restoredOrientation = 1))
        assertFalse(PipPolicy.shouldRequestNewSurfaceOnPipExit(orientationBeforePip = 0, restoredOrientation = 1))
        // Landscape -> PiP -> Portrait genuinely changed orientation.
        assertTrue(PipPolicy.shouldRequestNewSurfaceOnPipExit(orientationBeforePip = 2, restoredOrientation = 1))

        val centered = PipPolicy.computeCenteredSourceRect(
            container = PipPolicy.RectBounds(0, 0, 1080, 2400),
            aspect = PipPolicy.AspectRatio(16, 9),
        )
        assertEquals(0, centered.left)
        assertEquals(1080, centered.right)
        assertEquals(608, centered.bottom - centered.top)
        assertEquals(896, centered.top)
    }
}
