package com.flowlynx.browser.toolbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageLoadMotionTest {

    @Test
    fun pullToRefresh_onlyEligibleAtScrollTopWithoutBlockers() {
        assertTrue(
            PullToRefreshPolicy.isEligible(
                scrollY = 0,
                hasSession = true,
                isFullscreen = false,
                isSplitMode = false,
                isEmptySurface = false,
                modalOpen = false,
            ),
        )
        assertFalse(
            PullToRefreshPolicy.isEligible(
                scrollY = 12,
                hasSession = true,
                isFullscreen = false,
                isSplitMode = false,
                isEmptySurface = false,
                modalOpen = false,
            ),
        )
        assertFalse(
            PullToRefreshPolicy.isEligible(
                scrollY = 0,
                hasSession = false,
                isFullscreen = false,
                isSplitMode = false,
                isEmptySurface = false,
                modalOpen = false,
            ),
        )
        assertFalse(
            PullToRefreshPolicy.isEligible(
                scrollY = 0,
                hasSession = true,
                isFullscreen = true,
                isSplitMode = false,
                isEmptySurface = false,
                modalOpen = false,
            ),
        )
        assertFalse(
            PullToRefreshPolicy.isEligible(
                scrollY = 0,
                hasSession = true,
                isFullscreen = false,
                isSplitMode = true,
                isEmptySurface = false,
                modalOpen = false,
            ),
        )
        assertFalse(
            PullToRefreshPolicy.isEligible(
                scrollY = 0,
                hasSession = true,
                isFullscreen = false,
                isSplitMode = false,
                isEmptySurface = true,
                modalOpen = false,
            ),
        )
        assertFalse(
            PullToRefreshPolicy.isEligible(
                scrollY = 0,
                hasSession = true,
                isFullscreen = false,
                isSplitMode = false,
                isEmptySurface = false,
                modalOpen = true,
            ),
        )
        // Extension/internal pages (non-reloadable) and inner-scrollable containers never hijack scroll-up.
        assertFalse(
            PullToRefreshPolicy.isEligible(
                scrollY = 0,
                hasSession = true,
                isFullscreen = false,
                isSplitMode = false,
                isEmptySurface = false,
                modalOpen = false,
                isReloadableUrl = false,
                canContentScrollUp = false,
            ),
        )
        assertFalse(
            PullToRefreshPolicy.isEligible(
                scrollY = 0,
                hasSession = true,
                isFullscreen = false,
                isSplitMode = false,
                isEmptySurface = false,
                modalOpen = false,
                isReloadableUrl = true,
                canContentScrollUp = true,
            ),
        )
    }

    @Test
    fun pullToRefresh_triggersOnlyPastThreshold() {
        val density = 3f
        assertFalse(PullToRefreshPolicy.shouldTriggerReload(rawDyPx = 0f, density = density))
        assertFalse(PullToRefreshPolicy.shouldTriggerReload(rawDyPx = -100f, density = density))
        // 76dp / 0.45 resistance = ~168.9dp -> 506.7px at 3x density.
        assertFalse(PullToRefreshPolicy.shouldTriggerReload(rawDyPx = 400f, density = density))
        assertTrue(PullToRefreshPolicy.shouldTriggerReload(rawDyPx = 520f, density = density))
        assertEquals(
            PullToRefreshPolicy.MAX_PROGRESS,
            PullToRefreshPolicy.pullProgress(rawDyPx = 2000f, density = density),
            0.001f,
        )
    }

    @Test
    fun loadProgress_normalizesWithImmediateVisualLead() {
        assertFalse(PageLoadProgressPolicy.shouldShowIndicator(isLoading = false, rawProgress = 50))
        assertFalse(PageLoadProgressPolicy.shouldShowIndicator(isLoading = true, rawProgress = 100))
        assertTrue(PageLoadProgressPolicy.shouldShowIndicator(isLoading = true, rawProgress = 0))
        assertTrue(PageLoadProgressPolicy.shouldShowIndicator(isLoading = true, rawProgress = 45))

        assertEquals(0f, PageLoadProgressPolicy.normalizeProgress(isLoading = false, rawProgress = 40), 0.001f)
        assertEquals(
            PageLoadProgressPolicy.MIN_VISIBLE_PROGRESS,
            PageLoadProgressPolicy.normalizeProgress(isLoading = true, rawProgress = 0),
            0.001f,
        )
        assertEquals(0.65f, PageLoadProgressPolicy.normalizeProgress(isLoading = true, rawProgress = 65), 0.001f)
        assertTrue(PageLoadProgressPolicy.isIndeterminateLead(isLoading = true, rawProgress = 10))
        assertFalse(PageLoadProgressPolicy.isIndeterminateLead(isLoading = true, rawProgress = 40))
    }

    @Test
    fun stalledProgressSettle_onlyFiresAfterPaintAndThreshold() {
        assertFalse(
            PageLoadProgressPolicy.shouldSettleStalledProgress(
                isLoading = true,
                rawProgress = 25,
                hasPaintedOrMediaReady = false,
                stalledDurationMs = PageLoadProgressPolicy.STALLED_AFTER_PAINT_SETTLE_MS,
            ),
        )
        assertFalse(
            PageLoadProgressPolicy.shouldSettleStalledProgress(
                isLoading = true,
                rawProgress = 25,
                hasPaintedOrMediaReady = true,
                stalledDurationMs = PageLoadProgressPolicy.STALLED_AFTER_PAINT_SETTLE_MS - 1,
            ),
        )
        assertTrue(
            PageLoadProgressPolicy.shouldSettleStalledProgress(
                isLoading = true,
                rawProgress = 25,
                hasPaintedOrMediaReady = true,
                stalledDurationMs = PageLoadProgressPolicy.STALLED_AFTER_PAINT_SETTLE_MS,
            ),
        )
        assertFalse(
            PageLoadProgressPolicy.shouldSettleStalledProgress(
                isLoading = false,
                rawProgress = 25,
                hasPaintedOrMediaReady = true,
                stalledDurationMs = PageLoadProgressPolicy.STALLED_AFTER_PAINT_SETTLE_MS + 1000L,
            ),
        )
        assertFalse(
            PageLoadProgressPolicy.shouldSettleStalledProgress(
                isLoading = true,
                rawProgress = 100,
                hasPaintedOrMediaReady = true,
                stalledDurationMs = PageLoadProgressPolicy.STALLED_AFTER_PAINT_SETTLE_MS + 1000L,
            ),
        )
    }
}
