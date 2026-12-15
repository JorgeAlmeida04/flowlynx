package com.flowlynx.browser.tabs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceDockMotionTest {

    @Test fun indicatorFrameTranslatesAndScalesFromLeftOrigin() {
        val frame = WorkspaceDockMotion.indicatorFrame(
            pillLeftPx = 144f,
            pillWidthPx = 48f,
            viewportLeftPx = 24f,
            baseWidthPx = 1f,
        )
        assertEquals(120f, frame.translationX, .0001f)
        assertEquals(48f, frame.scaleX, .0001f)
        assertEquals(WorkspaceDockMotion.INDICATOR_BASE_DP, 1f, .0001f)
    }

    @Test fun indicatorClampsNonFiniteAndZeroOrNegativeWidths() {
        val zero = WorkspaceDockMotion.indicatorFrame(10f, 0f, 1f)
        assertEquals(10f, zero.translationX, .0001f)
        assertEquals(0f, zero.scaleX, .0001f)

        val nan = WorkspaceDockMotion.indicatorFrame(Float.NaN, Float.NaN, 0f)
        assertEquals(0f, nan.translationX, .0001f)
        assertEquals(0f, nan.scaleX, .0001f)

        val infinite = WorkspaceDockMotion.indicatorFrame(Float.POSITIVE_INFINITY, 32f, -4f)
        assertEquals(0f, infinite.translationX, .0001f)
        assertEquals(32f, infinite.scaleX, .0001f)

        assertEquals(0f, WorkspaceDockMotion.indicatorTranslationX(Float.NaN, 0f), .0001f)
        assertEquals(0f, WorkspaceDockMotion.indicatorScaleX(0f, 0f), .0001f)
    }

    @Test fun indicatorTranslationClampsOverflowingFiniteSubtraction() {
        assertEquals(0f, WorkspaceDockMotion.indicatorTranslationX(Float.MAX_VALUE, -Float.MAX_VALUE), .0001f)
        assertEquals(0f, WorkspaceDockMotion.indicatorTranslationX(-Float.MAX_VALUE, Float.MAX_VALUE), .0001f)
        assertEquals(1f, WorkspaceDockMotion.indicatorTranslationX(100f, 99f), .0001f)
        assertEquals(0f, WorkspaceDockMotion.indicatorFrame(
            translationXPx = WorkspaceDockMotion.indicatorTranslationX(Float.MAX_VALUE, -Float.MAX_VALUE),
            targetWidthPx = 10f,
            baseWidthPx = 1f,
        ).translationX, .0001f)
    }

    @Test fun washProgressAlphaAndScaleMatchContract() {
        assertEquals(0f, WorkspaceDockMotion.washProgress(-1f), .0001f)
        assertEquals(0f, WorkspaceDockMotion.washProgress(Float.NaN), .0001f)
        assertEquals(.5f, WorkspaceDockMotion.washProgress(.5f), .0001f)
        assertEquals(1f, WorkspaceDockMotion.washProgress(2f), .0001f)

        assertEquals(0f, WorkspaceDockMotion.washScale(0f), .0001f)
        assertEquals(1.4f, WorkspaceDockMotion.washScale(.5f), .0001f)
        assertEquals(2.8f, WorkspaceDockMotion.washScale(1f), .0001f)

        assertEquals(.22f, WorkspaceDockMotion.washAlpha(0f), .0001f)
        assertEquals(.11f, WorkspaceDockMotion.washAlpha(.5f), .0001f)
        assertEquals(0f, WorkspaceDockMotion.washAlpha(1f), .0001f)
        assertEquals(.22f, WorkspaceDockMotion.washAlpha(Float.NaN), .0001f)
    }

    @Test fun reducedMotionSkipsWash() {
        assertTrue(WorkspaceDockMotion.shouldPlayWash(false))
        assertFalse(WorkspaceDockMotion.shouldPlayWash(true))
        val skipped = WorkspaceDockMotion.wash(.3f, reducedMotion = true)
        assertFalse(skipped.active)
        assertEquals(0f, skipped.scale, .0001f)
        assertEquals(0f, skipped.alpha, .0001f)

        val live = WorkspaceDockMotion.wash(.5f, reducedMotion = false)
        assertTrue(live.active)
        assertEquals(1.4f, live.scale, .0001f)
        assertEquals(.11f, live.alpha, .0001f)
        val end = WorkspaceDockMotion.wash(1f)
        assertFalse(end.active)
        assertEquals(2.8f, end.scale, .0001f)
        assertEquals(0f, end.alpha, .0001f)
    }
}
