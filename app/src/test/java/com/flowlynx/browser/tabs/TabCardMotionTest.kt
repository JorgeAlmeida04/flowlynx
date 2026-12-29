package com.flowlynx.browser.tabs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabCardMotionTest {

    @Test
    fun axisLock_requiresVerticalDominanceOverTouchSlopAndSuspendsInSelectingOrHero() {
        assertEquals(
            TabCardMotion.AxisDecision.LOCK_VERTICAL,
            TabCardMotion.evaluateAxisLock(dxPx = 10f, dyPx = -20f, touchSlopPx = 8f, selecting = false, heroActive = false),
        )
        assertEquals(
            TabCardMotion.AxisDecision.LOCK_VERTICAL,
            TabCardMotion.evaluateAxisLock(dxPx = 10f, dyPx = 20f, touchSlopPx = 8f, selecting = false, heroActive = false),
        )
        assertEquals(
            TabCardMotion.AxisDecision.YIELD_HORIZONTAL,
            TabCardMotion.evaluateAxisLock(dxPx = 20f, dyPx = -5f, touchSlopPx = 8f, selecting = false, heroActive = false),
        )
        // Below touch slop stays undecided; horizontal past slop within 1.2x yields to LazyRow.
        assertEquals(
            TabCardMotion.AxisDecision.UNDECIDED,
            TabCardMotion.evaluateAxisLock(dxPx = 2f, dyPx = -6f, touchSlopPx = 8f, selecting = false, heroActive = false),
        )
        assertEquals(
            TabCardMotion.AxisDecision.YIELD_HORIZONTAL,
            TabCardMotion.evaluateAxisLock(dxPx = 10f, dyPx = -12f, touchSlopPx = 8f, selecting = false, heroActive = false),
        )
        assertEquals(
            TabCardMotion.AxisDecision.YIELD_HORIZONTAL,
            TabCardMotion.evaluateAxisLock(dxPx = 10f, dyPx = -11f, touchSlopPx = 8f, selecting = false, heroActive = false),
        )
        // Suspended in Batch Mode or hero flight.
        assertEquals(
            TabCardMotion.AxisDecision.YIELD_HORIZONTAL,
            TabCardMotion.evaluateAxisLock(dxPx = 0f, dyPx = -60f, touchSlopPx = 8f, selecting = true, heroActive = false),
        )
        assertEquals(
            TabCardMotion.AxisDecision.YIELD_HORIZONTAL,
            TabCardMotion.evaluateAxisLock(dxPx = 0f, dyPx = -60f, touchSlopPx = 8f, selecting = false, heroActive = true),
        )
        // Non-finite inputs never lock.
        assertFalse(TabCardMotion.shouldLockVertical(Float.NaN, -50f, 8f, false, false))
        assertFalse(TabCardMotion.shouldLockVertical(0f, Float.POSITIVE_INFINITY, 8f, false, false))
    }

    @Test
    fun swipeUpClose_commitsPastThresholdOrUpwardFlingAndSuspendsInBatchOrHero() {
        // Strictly < -75dp commits close.
        assertTrue(TabCardMotion.shouldCommitSwipeUpClose(offsetYDp = -75.1f, upwardVelocityDpPerMs = 0f))
        assertFalse(TabCardMotion.shouldCommitSwipeUpClose(offsetYDp = -75.0f, upwardVelocityDpPerMs = 0f))
        assertFalse(TabCardMotion.shouldCommitSwipeUpClose(offsetYDp = -40f, upwardVelocityDpPerMs = 0.2f))

        // Upward fling while displaced upward commits close.
        assertTrue(TabCardMotion.shouldCommitSwipeUpClose(offsetYDp = -20f, upwardVelocityDpPerMs = 0.7f))
        // Downward drag with jittery upward velocity does NOT close.
        assertFalse(TabCardMotion.shouldCommitSwipeUpClose(offsetYDp = 30f, upwardVelocityDpPerMs = 1.2f))
        assertFalse(TabCardMotion.shouldCommitSwipeUpClose(offsetYDp = -5f, upwardVelocityDpPerMs = 1.2f))

        // Suspended in selecting or hero flight.
        assertFalse(TabCardMotion.shouldCommitSwipeUpClose(offsetYDp = -120f, upwardVelocityDpPerMs = 1.5f, selecting = true))
        assertFalse(TabCardMotion.shouldCommitSwipeUpClose(offsetYDp = -120f, upwardVelocityDpPerMs = 1.5f, heroActive = true))

        // Non-finite inputs never commit.
        assertFalse(TabCardMotion.shouldCommitSwipeUpClose(Float.NaN, 1.0f))
        assertFalse(TabCardMotion.shouldCommitSwipeUpClose(-20f, Float.NaN))
    }

    @Test
    fun dragCardScaleAndSwipeAlpha_respectReducedMotionAndBounds() {
        assertEquals(1f, TabCardMotion.dragCardScale(-50f), 0.001f)
        assertEquals(1f, TabCardMotion.dragCardScale(0f), 0.001f)
        assertEquals(0.92f, TabCardMotion.dragCardScale(24f), 0.001f)
        assertEquals(0.84f, TabCardMotion.dragCardScale(48f), 0.001f)
        assertEquals(0.84f, TabCardMotion.dragCardScale(160f), 0.001f)

        // Reduced motion snaps cleanly without gradual interpolation.
        assertEquals(1f, TabCardMotion.dragCardScale(10f, reducedMotion = true), 0.001f)
        assertEquals(0.84f, TabCardMotion.dragCardScale(18f, reducedMotion = true), 0.001f)

        assertEquals(1f, TabCardMotion.swipeUpAlpha(0f), 0.001f)
        assertEquals(1f, TabCardMotion.swipeUpAlpha(25f), 0.001f)
        assertTrue(TabCardMotion.swipeUpAlpha(-75f) in 0.35f..0.99f)
        assertEquals(0.35f, TabCardMotion.swipeUpAlpha(-400f), 0.001f)
    }

    @Test
    fun hitTestDropTarget_enforcesVisibilitySlopPrivacyAndSafeUrlRules() {
        val standardA = TabCardMotion.DropTarget("ws-a", isPrivate = false, TabCardMotion.Bounds(0f, 800f, 100f, 860f))
        val standardB = TabCardMotion.DropTarget("ws-b", isPrivate = false, TabCardMotion.Bounds(140f, 800f, 240f, 860f))
        val privateP = TabCardMotion.DropTarget("ws-p", isPrivate = true, TabCardMotion.Bounds(280f, 800f, 380f, 860f))
        val privateP2 = TabCardMotion.DropTarget("ws-p2", isPrivate = true, TabCardMotion.Bounds(420f, 800f, 520f, 860f))
        val allTargets = listOf(standardA, standardB, privateP, privateP2)
        val visible = setOf("ws-a", "ws-b", "ws-p") // ws-p2 is offscreen

        // Direct hit on eligible visible pill.
        assertEquals(
            "ws-b",
            TabCardMotion.hitTestDropTarget(190f, 830f, visible, allTargets, "ws-a", sourceIsPrivate = false, hasSafeUrl = true, slopPx = 16f),
        )
        // Hit inside +-16px slop outside pill edge.
        assertEquals(
            "ws-b",
            TabCardMotion.hitTestDropTarget(125f, 785f, visible, allTargets, "ws-a", sourceIsPrivate = false, hasSafeUrl = true, slopPx = 16f),
        )
        // Miss outside slop.
        assertNull(
            TabCardMotion.hitTestDropTarget(120f, 780f, visible, allTargets, "ws-a", sourceIsPrivate = false, hasSafeUrl = true, slopPx = 16f),
        )
        // Same-workspace pill ignored.
        assertNull(
            TabCardMotion.hitTestDropTarget(50f, 830f, visible, allTargets, "ws-a", sourceIsPrivate = false, hasSafeUrl = true, slopPx = 16f),
        )
        // Standard -> Private allowed when safe URL.
        assertEquals(
            "ws-p",
            TabCardMotion.hitTestDropTarget(330f, 830f, visible, allTargets, "ws-a", sourceIsPrivate = false, hasSafeUrl = true, slopPx = 16f),
        )
        // Private -> Standard strictly blocked.
        assertNull(
            TabCardMotion.hitTestDropTarget(190f, 830f, visible, allTargets, "ws-p", sourceIsPrivate = true, hasSafeUrl = true, slopPx = 16f),
        )
        // Offscreen pill (ws-p2 not in visible) strictly ignored.
        assertNull(
            TabCardMotion.hitTestDropTarget(470f, 830f, visible, allTargets, "ws-p", sourceIsPrivate = true, hasSafeUrl = true, slopPx = 16f),
        )
        // Once visible, Private -> Private (other workspace) allowed.
        assertEquals(
            "ws-p2",
            TabCardMotion.hitTestDropTarget(470f, 830f, visible + "ws-p2", allTargets, "ws-p", sourceIsPrivate = true, hasSafeUrl = true, slopPx = 16f),
        )
        // Unsafe URL blocks all drops.
        assertNull(
            TabCardMotion.hitTestDropTarget(190f, 830f, visible, allTargets, "ws-a", sourceIsPrivate = false, hasSafeUrl = false, slopPx = 16f),
        )
    }

    @Test
    fun countdownFraction_tracksRemainingMonotonicWindowAcrossRehostAndExpiry() {
        val window = TabSessionCoordinator.UNDO_WINDOW_MILLIS
        assertEquals(1f, TabCardMotion.countdownFraction(1000L, 1000L + window), 0.0001f)
        assertEquals(0.5f, TabCardMotion.countdownFraction(3000L, 1000L + window), 0.0001f)
        assertEquals(0.25f, TabCardMotion.countdownFraction(4000L, 1000L + window), 0.0001f)
        assertEquals(0f, TabCardMotion.countdownFraction(5000L, 1000L + window), 0.0001f)
        assertEquals(0f, TabCardMotion.countdownFraction(6000L, 1000L + window), 0.0001f)
        assertEquals(0f, TabCardMotion.countdownFraction(1000L, 0L), 0.0001f)
        assertEquals(2000L, TabCardMotion.countdownRemainingMs(3000L, 5000L))
        assertEquals(0L, TabCardMotion.countdownRemainingMs(5500L, 5000L))
    }

    @Test
    fun dragProxyTopLeft_centersOnPointerRegardlessOfTouchLocationAndClampsToContainer() {
        // Grab near top of card -> pill spawns centered right on pointer.
        val (topX, topY) = TabCardMotion.dragProxyTopLeft(
            pointerXPx = 540f,
            pointerYPx = 500f,
            proxyWidthPx = 400f,
            proxyHeightPx = 120f,
            containerWidthPx = 1080f,
            containerHeightPx = 2400f,
            edgeMarginPx = 24f,
        )
        assertEquals(340f, topX, 0.01f)
        assertEquals(440f, topY, 0.01f)

        // Grab near bottom of card -> pill spawns centered right on pointer.
        val (botX, botY) = TabCardMotion.dragProxyTopLeft(
            pointerXPx = 620f,
            pointerYPx = 1750f,
            proxyWidthPx = 400f,
            proxyHeightPx = 120f,
            containerWidthPx = 1080f,
            containerHeightPx = 2400f,
            edgeMarginPx = 24f,
        )
        assertEquals(420f, botX, 0.01f)
        assertEquals(1690f, botY, 0.01f)

        // Near left/top edge -> clamped cleanly inside container with horizontal margin.
        val (edgeX, edgeY) = TabCardMotion.dragProxyTopLeft(
            pointerXPx = 40f,
            pointerYPx = 20f,
            proxyWidthPx = 400f,
            proxyHeightPx = 120f,
            containerWidthPx = 1080f,
            containerHeightPx = 2400f,
            edgeMarginPx = 24f,
        )
        assertEquals(24f, edgeX, 0.01f)
        assertEquals(0f, edgeY, 0.01f)

        // Near right/bottom edge -> clamped cleanly inside container.
        val (rightX, rightY) = TabCardMotion.dragProxyTopLeft(
            pointerXPx = 1060f,
            pointerYPx = 2390f,
            proxyWidthPx = 400f,
            proxyHeightPx = 120f,
            containerWidthPx = 1080f,
            containerHeightPx = 2400f,
            edgeMarginPx = 24f,
        )
        assertEquals(656f, rightX, 0.01f)
        assertEquals(2280f, rightY, 0.01f)
    }
}
