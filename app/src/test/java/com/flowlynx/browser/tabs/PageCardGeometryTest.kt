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
}
