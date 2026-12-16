package com.flowlynx.browser.panels

import org.junit.Assert.assertEquals
import org.junit.Test

class ExpressivePanelMotionTest {

    @Test
    fun reducedMotion_alwaysSnapsToIdentityWithZeroStuckTransforms() {
        for (raw in listOf(0f, 0.25f, 0.5f, 0.99f, 1f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            val resolved = resolvePanelEntryTransform(
                motionEnabled = false,
                rawProgress = raw,
                enterOffsetPx = 54f,
            )
            assertEquals(1f, resolved.alpha, 0.0001f)
            assertEquals(0f, resolved.translationY, 0.0001f)
        }
    }

    @Test
    fun motionEnabled_interpolatesAlphaAndTranslationYAndClampsBounds() {
        val start = resolvePanelEntryTransform(motionEnabled = true, rawProgress = 0f, enterOffsetPx = 54f)
        assertEquals(0f, start.alpha, 0.0001f)
        assertEquals(54f, start.translationY, 0.0001f)

        val mid = resolvePanelEntryTransform(motionEnabled = true, rawProgress = 0.5f, enterOffsetPx = 54f)
        assertEquals(0.5f, mid.alpha, 0.0001f)
        assertEquals(27f, mid.translationY, 0.0001f)

        val end = resolvePanelEntryTransform(motionEnabled = true, rawProgress = 1f, enterOffsetPx = 54f)
        assertEquals(1f, end.alpha, 0.0001f)
        assertEquals(0f, end.translationY, 0.0001f)

        val overshoot = resolvePanelEntryTransform(motionEnabled = true, rawProgress = 1.2f, enterOffsetPx = 54f)
        assertEquals(1f, overshoot.alpha, 0.0001f)
        assertEquals(0f, overshoot.translationY, 0.0001f)

        val nonFinite = resolvePanelEntryTransform(motionEnabled = true, rawProgress = Float.NaN, enterOffsetPx = Float.NaN)
        assertEquals(1f, nonFinite.alpha, 0.0001f)
        assertEquals(0f, nonFinite.translationY, 0.0001f)
    }
}
