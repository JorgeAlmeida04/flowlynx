package com.flowlynx.browser.tabs

import androidx.compose.animation.core.Spring
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverviewMotionTest {
    @Test fun spatialSpringMatchesV4DampingAndStiffness() {
        assertEquals(.78f, OverviewMotion.SPRING_DAMPING_RATIO, .0001f)
        assertEquals(Spring.StiffnessMediumLow, OverviewMotion.SPRING_STIFFNESS)
        val spec = OverviewMotion.spatialSpring()
        assertEquals(.78f, spec.dampingRatio, .0001f)
        assertEquals(Spring.StiffnessMediumLow, spec.stiffness, .0001f)
    }

    @Test fun scrubProgressMapsTenToZeroAndTwoTwentyToClampedOne() {
        assertEquals(0f, OverviewMotion.progressForScrub(-50f), .0001f)
        assertEquals(0f, OverviewMotion.progressForScrub(0f), .0001f)
        assertEquals(0f, OverviewMotion.progressForScrub(10f), .0001f)
        assertEquals(.5f, OverviewMotion.progressForScrub(115f), .0001f)
        assertEquals(1f, OverviewMotion.progressForScrub(220f), .0001f)
        assertEquals(1f, OverviewMotion.progressForScrub(500f), .0001f)
        assertEquals(0f, OverviewMotion.progressForScrub(Float.NaN), .0001f)
        assertEquals(0f, OverviewMotion.progressForScrub(Float.POSITIVE_INFINITY), .0001f)
    }

    @Test fun commitRequiresProgressPastTwentySixOrUpwardVelocityPastFortyFive() {
        assertFalse(OverviewMotion.shouldCommitScrub(0f, 0f))
        assertFalse(OverviewMotion.shouldCommitScrub(.26f, .45f))
        assertTrue(OverviewMotion.shouldCommitScrub(.261f, 0f))
        assertTrue(OverviewMotion.shouldCommitScrub(0f, .451f))
        assertFalse(OverviewMotion.shouldCommitScrub(.2f, -1f))
        assertTrue(OverviewMotion.shouldCommitScrub(1f, -1f))
        assertFalse(OverviewMotion.shouldCommitScrub(Float.NaN, Float.NaN))
    }

    @Test fun reducedMotionSwipeOpensAtFortyEightDp() {
        assertFalse(OverviewMotion.shouldOpenReducedMotion(47.9f))
        assertTrue(OverviewMotion.shouldOpenReducedMotion(48f))
        assertTrue(OverviewMotion.shouldOpenReducedMotion(90f))
        assertFalse(OverviewMotion.shouldOpenReducedMotion(Float.NaN))
    }

    @Test fun progressClampHandlesBoundsAndNonFinite() {
        assertEquals(0f, OverviewMotion.clampProgress(-1f), .0001f)
        assertEquals(.4f, OverviewMotion.clampProgress(.4f), .0001f)
        assertEquals(1f, OverviewMotion.clampProgress(2f), .0001f)
        assertEquals(0f, OverviewMotion.clampProgress(Float.NaN), .0001f)
    }
}
