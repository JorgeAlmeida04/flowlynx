package com.flowlynx.browser.tabs

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.*
import org.junit.Test

class PageCardGeometryTest {
    private val page = Rect(0f, 60f, 1080f, 2400f)
    private val card = Rect(60f, 450f, 960f, 2000f)

    @Test fun geometryHasExactEndpointsAndClampsInterruptedProgress() {
        assertEquals(page, PageCardGeometry.frame(page, card, 0f))
        assertEquals(card, PageCardGeometry.frame(page, card, 1f))
        assertEquals(page, PageCardGeometry.frame(page, card, -1f))
        assertEquals(card, PageCardGeometry.frame(page, card, 2f))
        val middle = PageCardGeometry.frame(page, card, .5f)
        assertEquals(Rect(30f, 255f, 1020f, 2200f), middle)
        assertEquals(middle, PageCardGeometry.frame(card, page, .5f))
    }

    @Test fun nonFiniteFrameProgressClampsToThePageEnd() {
        assertEquals(page, PageCardGeometry.frame(page, card, Float.NaN))
        assertEquals(page, PageCardGeometry.frame(page, card, Float.POSITIVE_INFINITY))
        assertEquals(page, PageCardGeometry.frame(page, card, Float.NEGATIVE_INFINITY))
    }

    @Test fun bothPortraitAndLandscapeUseTheCardImagesTopCenteredCoverCrop() {
        for ((width, height) in listOf(720 to 1600, 1920 to 864)) {
            val destination = PageCardGeometry.imageRect(width, height, card)
            assertEquals(card.top, destination.top, .001f)
            assertEquals(card.center.x, destination.center.x, .001f)
            assertTrue(destination.width >= card.width)
            assertTrue(destination.height >= card.height)
            assertEquals(width.toFloat()/height, destination.width/destination.height, .001f)
        }
        assertEquals(Rect.Zero, PageCardGeometry.imageRect(0, 100, card))
    }

    @Test fun fullPhonePreviewIsSharpWithoutUpscalingOrExceedingTheCacheBudget() {
        val (width, height) = TabPreviewCache.scaledDimensions(1080, 2400)
        assertEquals(720 to 1600, width to height)
        assertTrue(2 * TabPreviewCache.bytesForDimensions(width, height) <= TabPreviewCache.MAX_PREVIEW_BUDGET_BYTES)
        assertEquals(720 to 1584, TabPreviewCache.scaledDimensions(720, 1584))
    }

    @Test fun clipRadiusRunsFromZeroToTwentyDpAndClamps() {
        assertEquals(0f, PageCardGeometry.cornerRadius(0f, 60f), .001f)
        assertEquals(30f, PageCardGeometry.cornerRadius(.5f, 60f), .001f)
        assertEquals(60f, PageCardGeometry.cornerRadius(1f, 60f), .001f)
        assertEquals(60f, PageCardGeometry.cornerRadius(2f, 60f), .001f)
        assertEquals(0f, PageCardGeometry.cornerRadius(-1f, 60f), .001f)
        assertEquals(20f, PageCardGeometry.cornerRadiusDp(1f), .001f)
        assertEquals(10f, PageCardGeometry.cornerRadiusDp(.5f), .001f)
        assertEquals(0f, PageCardGeometry.cornerRadius(Float.NaN, 60f), .001f)
    }

    @Test fun headerFadesInOnlyAfterThirtyFivePercent() {
        assertEquals(0f, PageCardGeometry.headerAlpha(0f), .001f)
        assertEquals(0f, PageCardGeometry.headerAlpha(.35f), .001f)
        assertEquals(.5f, PageCardGeometry.headerAlpha(.35f + .65f * .5f), .001f)
        assertEquals(1f, PageCardGeometry.headerAlpha(1f), .001f)
        assertEquals(1f, PageCardGeometry.headerAlpha(1.5f), .001f)
        assertTrue(PageCardGeometry.headerAlpha(.5f) > PageCardGeometry.headerAlpha(.4f))
    }

    @Test fun neighborsPartOutwardWithScaleRamp() {
        assertEquals(.9f, PageCardGeometry.neighborScale(0f), .001f)
        assertEquals(.95f, PageCardGeometry.neighborScale(.5f), .001f)
        assertEquals(1f, PageCardGeometry.neighborScale(1f), .001f)

        assertEquals(-56f, PageCardGeometry.neighborTranslationX(0f, -1, 56f), .001f)
        assertEquals(56f, PageCardGeometry.neighborTranslationX(0f, 1, 56f), .001f)
        assertEquals(-28f, PageCardGeometry.neighborTranslationX(.5f, -1, 56f), .001f)
        assertEquals(0f, PageCardGeometry.neighborTranslationX(1f, 1, 56f), .001f)
        assertEquals(0f, PageCardGeometry.neighborTranslationX(0f, 0, 56f), .001f)

        assertEquals(12f, PageCardGeometry.neighborTranslationY(0f, 12f), .001f)
        assertEquals(6f, PageCardGeometry.neighborTranslationY(.5f, 12f), .001f)
        assertEquals(0f, PageCardGeometry.neighborTranslationY(1f, 12f), .001f)
        assertEquals(0f, PageCardGeometry.neighborAlpha(0f), .001f)
        assertEquals(1f, PageCardGeometry.neighborAlpha(1f), .001f)
    }
}
