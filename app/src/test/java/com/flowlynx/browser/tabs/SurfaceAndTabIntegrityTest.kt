package com.flowlynx.browser.tabs

import com.flowlynx.browser.menu.ScopedMenus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM verification for PR 0b regressions:
 * - In-window non-focus-stealing page menu invariant (preserves YouTube in-page popups).
 * - Deferred session release for pixel capture before `releaseSession()`.
 * - Immediate admission of suspended foreground survivors after closing or undoing tabs.
 */
class SurfaceAndTabIntegrityTest {

    @Test
    fun pageMenu_staysInWindowAndNeverStealsWindowFocus() {
        assertTrue(ScopedMenus.shouldUseInWindowPageMenu())
        assertFalse(ScopedMenus.shouldStealWindowFocusForPageMenu())
    }

    @Test
    fun previewCapture_defersReleaseOnlyForEligibleOutgoingSessionSwitch() {
        assertTrue(TabPreviewCache.shouldDeferReleaseForCapture(isCaptureEligible = true, sameSession = false))
        assertFalse(TabPreviewCache.shouldDeferReleaseForCapture(isCaptureEligible = false, sameSession = false))
        assertFalse(TabPreviewCache.shouldDeferReleaseForCapture(isCaptureEligible = true, sameSession = true))
        assertTrue(TabPreviewCache.CAPTURE_BEFORE_RELEASE_TIMEOUT_MS in 50L..500L)
    }

    @Test
    fun suspendedSurvivor_admitsImmediatelyWhenLandingOnNonResidentTab() {
        val coordinator = TabSessionCoordinator()
        assertTrue(
            coordinator.shouldAdmitSuspendedForeground(
                hasForegroundTab = true,
                hasLiveSession = false,
                isPendingDelete = false,
                isPendingDismiss = false,
            ),
        )
        // Already live, missing, or closing/dismissed tabs do not re-admit.
        assertFalse(coordinator.shouldAdmitSuspendedForeground(true, true, false, false))
        assertFalse(coordinator.shouldAdmitSuspendedForeground(false, false, false, false))
        assertFalse(coordinator.shouldAdmitSuspendedForeground(true, false, true, false))
        assertFalse(coordinator.shouldAdmitSuspendedForeground(true, false, false, true))
    }
}
