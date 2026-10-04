package com.flowlynx.browser.tabs

import com.flowlynx.browser.recovery.RecoveryQuality
import com.flowlynx.browser.workspaces.Workspace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class TabsSwitcherShellTest {

    @Test
    fun neutralLabel_prefersTitleThenDomain() {
        assertEquals("Example", TabsSheet.neutralLabel("Example", "example.com"))
        assertEquals("example.com", TabsSheet.neutralLabel("", "example.com"))
        assertEquals("example.com", TabsSheet.neutralLabel("  ", "example.com"))
        assertEquals("New Tab", TabsSheet.neutralLabel("", ""))
        assertEquals("New Tab", TabsSheet.neutralLabel("  ", "  "))
    }

    @Test
    fun neutralFallback_initialPrefersDomainThenTitle() {
        assertEquals("E", TabsSheet.fallbackInitial("", "example.com"))
        assertEquals("H", TabsSheet.fallbackInitial("Hello", ""))
        assertEquals("E", TabsSheet.fallbackInitial("Hello", "example.com"))
        // Non-alphanumeric leading chars fall through to the next source.
        assertEquals("H", TabsSheet.fallbackInitial("Hello", "-example"))
        assertEquals("N", TabsSheet.fallbackInitial("", ""))
        assertEquals("N", TabsSheet.fallbackInitial("  ", "  "))
        assertEquals("N", TabsSheet.fallbackInitial("--", ".."))
        assertEquals("É", TabsSheet.fallbackInitial("", "école.fr"))
    }

    @Test
    fun wideLayout_breakpointIs600dp() {
        assertEquals(false, TabsSheet.isWideLayout(599))
        assertEquals(true, TabsSheet.isWideLayout(600))
        assertEquals(true, TabsSheet.isWideLayout(800))
    }

    @Test
    fun crossfade_within100msAndZeroForReducedMotion() {
        assertEquals(0L, TabsSheet.crossfadeDurationMs(true))
        val full = TabsSheet.crossfadeDurationMs(false)
        assertEquals(true, full in 1..100)
    }

    @Test
    fun tapSelect_dismissWithin100msAndZeroForReducedMotion() {
        assertEquals(0L, TabsSheet.tapSelectDismissMs(true))
        val full = TabsSheet.tapSelectDismissMs(false)
        assertTrue(full in 1..100)
    }

    @Test
    fun snapBack_reusesDismissBudget() {
        assertEquals(0L, TabsSheet.snapBackDurationMs(true))
        assertEquals(TabsSheet.tapSelectDismissMs(false), TabsSheet.snapBackDurationMs(false))
        assertTrue(TabsSheet.snapBackDurationMs(false) in 1..100)
    }

    @Test
    fun reducedMotion_honorsAnimatorAndTransitionScales() {
        assertTrue(TabsSheet.isReducedMotionScales(0f, 1f))
        assertTrue(TabsSheet.isReducedMotionScales(1f, 0f))
        assertTrue(TabsSheet.isReducedMotionScales(0f, 0f))
        assertFalse(TabsSheet.isReducedMotionScales(1f, 1f))
        assertFalse(TabsSheet.isReducedMotionScales(null, null))
        assertFalse(TabsSheet.isReducedMotionScales(null, 1f))
        assertFalse(TabsSheet.isReducedMotionScales(1f, null))
    }

    @Test
    fun dismissThreshold_is40PercentWidth() {
        assertEquals(400f, TabsSheet.dismissThresholdPx(1000), 0.001f)
        assertEquals(0f, TabsSheet.dismissThresholdPx(0), 0.001f)
        assertEquals(0f, TabsSheet.dismissThresholdPx(-50), 0.001f)
        assertTrue(TabsSheet.shouldDismissBySwipe(400f, 1000))
        assertTrue(TabsSheet.shouldDismissBySwipe(-400f, 1000))
        assertTrue(TabsSheet.shouldDismissBySwipe(-1000f, 1000))
        assertFalse(TabsSheet.shouldDismissBySwipe(399f, 1000))
        assertFalse(TabsSheet.shouldDismissBySwipe(0f, 1000))
        assertFalse(TabsSheet.shouldDismissBySwipe(500f, 0))
        assertFalse(TabsSheet.shouldDismissBySwipe(500f, -10))
        assertFalse(TabsSheet.shouldDismissBySwipe(Float.NaN, 1000))
        assertFalse(TabsSheet.shouldDismissBySwipe(Float.POSITIVE_INFINITY, 1000))
    }

    @Test
    fun swipeStart_requiresSlopAndHorizontalDominance() {
        assertTrue(TabsSheet.shouldStartSwipe(20f, 5f, 8))
        assertTrue(TabsSheet.shouldStartSwipe(-20f, 5f, 8))
        assertFalse(TabsSheet.shouldStartSwipe(5f, 2f, 8))
        assertFalse(TabsSheet.shouldStartSwipe(8f, 0f, 8))
        assertFalse(TabsSheet.shouldStartSwipe(20f, 25f, 8))
        assertFalse(TabsSheet.shouldStartSwipe(20f, 20f, 8))
        assertFalse(TabsSheet.shouldStartSwipe(Float.NaN, 0f, 8))
        assertFalse(TabsSheet.shouldStartSwipe(20f, Float.NaN, 8))
    }

    @Test
    fun swipeBail_triggersOnVerticalDominance() {
        assertTrue(TabsSheet.shouldBailToVertical(5f, 30f, 8))
        assertTrue(TabsSheet.shouldBailToVertical(-5f, -30f, 8))
        assertFalse(TabsSheet.shouldBailToVertical(30f, 5f, 8))
        assertFalse(TabsSheet.shouldBailToVertical(5f, 5f, 8))
        assertFalse(TabsSheet.shouldBailToVertical(0f, 5f, 8))
        assertFalse(TabsSheet.shouldBailToVertical(5f, Float.NaN, 8))
    }

    @Test
    fun swipeTranslation_clampedToRowWidth() {
        assertEquals(100f, TabsSheet.clampSwipeTranslation(100f, 1000), 0.001f)
        assertEquals(1000f, TabsSheet.clampSwipeTranslation(5000f, 1000), 0.001f)
        assertEquals(-1000f, TabsSheet.clampSwipeTranslation(-5000f, 1000), 0.001f)
        assertEquals(50f, TabsSheet.clampSwipeTranslation(50f, 0), 0.001f)
        assertEquals(0f, TabsSheet.clampSwipeTranslation(Float.NaN, 1000), 0.001f)
    }

    @Test
    fun resolveBackingIndex_mapsUuidOrSnapsBack() {
        val ids = listOf("a", "b", "c")
        assertEquals(1, TabsSheet.resolveBackingIndex(ids, emptySet(), "b"))
        assertEquals(0, TabsSheet.resolveBackingIndex(ids, emptySet(), "a"))
        assertEquals(-1, TabsSheet.resolveBackingIndex(ids, emptySet(), "gone"))
        assertEquals(-1, TabsSheet.resolveBackingIndex(ids, setOf("b"), "b"))
        assertEquals(-1, TabsSheet.resolveBackingIndex(emptyList(), emptySet(), "a"))
    }

    @Test
    fun reorder_guardMapsVisibleIndices() {
        assertTrue(TabsSheet.isValidReorder(0, 1, 3))
        assertTrue(TabsSheet.isValidReorder(2, 0, 3))
        assertFalse(TabsSheet.isValidReorder(0, 0, 3))
        assertFalse(TabsSheet.isValidReorder(-1, 1, 3))
        assertFalse(TabsSheet.isValidReorder(0, 3, 3))
        assertFalse(TabsSheet.isValidReorder(0, 1, 1))
        assertFalse(TabsSheet.isValidReorder(0, 1, 0))
    }

    @Test
    fun reorder_preservesActiveIdentity() {
        val ws = Workspace(name = "W", emoji = "🌊")
        repeat(3) { i ->
            ws.tabs.add(Tab(title = "T$i", currentUrl = "https://example.com/$i"))
        }
        ws.activeTabIndex = 1
        val activeId = ws.activeTabOrNull()?.id
        ws.reorderVisible(0, 2)
        assertEquals(activeId, ws.activeTabOrNull()?.id)
        assertEquals(3, ws.visibleCount())
        assertEquals(3, ws.visibleTabs().size)
    }

    @Test
    fun fontScale_reflowsToTwoLinesAbove130Percent() {
        assertEquals(1, TabsSheet.maxLinesForFontScale(1f))
        assertEquals(1, TabsSheet.maxLinesForFontScale(1.3f))
        assertEquals(2, TabsSheet.maxLinesForFontScale(1.31f))
        assertEquals(2, TabsSheet.maxLinesForFontScale(2f))
        assertEquals(1, TabsSheet.maxLinesForFontScale(Float.NaN))
    }

    @Test
    fun compactRowHeight_growsPerWrappedLine() {
        assertEquals(48, TabsSheet.compactRowHeightDp(1))
        assertEquals(68, TabsSheet.compactRowHeightDp(2))
        assertEquals(48, TabsSheet.compactRowHeightDp(0))
        assertEquals(48, TabsSheet.compactRowHeightDp(-2))
    }

    @Test
    fun rowsViewport_showsSevenRowsBeforeScrolling() {
        assertNull(TabsSheet.rowsViewportHeightDp(7))
        assertNull(TabsSheet.rowsViewportHeightDp(0))
        assertEquals(7 * (48 + 8), TabsSheet.rowsViewportHeightDp(8))
        assertEquals(7 * (48 + 8), TabsSheet.rowsViewportHeightDp(20))
        // Two-line rows scale the viewport so 7 still fit above 130% font.
        assertEquals(7 * (68 + 8), TabsSheet.rowsViewportHeightDp(8, 2))
        assertEquals(7 * (48 + 8), TabsSheet.rowsViewportHeightDp(8, 1))
        assertNull(TabsSheet.rowsViewportHeightDp(7, 2))
    }

    @Test
    fun rowActionLabels_carryTabCountSuffix() {
        assertEquals(
            "Close tab Example, tab 2 of 5",
            TabsSheet.closeActionLabel("Example", "tab 2 of 5"),
        )
        assertEquals(
            "Move tab Example up, tab 2 of 5",
            TabsSheet.moveActionLabel("Example", "tab 2 of 5", true),
        )
        assertEquals(
            "Move tab Example down, tab 2 of 5",
            TabsSheet.moveActionLabel("Example", "tab 2 of 5", false),
        )
    }

    // --- Spec 4.3 visual cards: status, threshold, budget, fallback. ---

    @Test
    fun cardStatus_activeSuspendedWillReloadFromResidencyAndQuality() {
        // Resident tabs are Active regardless of recovery quality (no
        // conflation, no preserved-form claim).
        assertEquals("Active", TabsSheet.cardStatusText(true, RecoveryQuality.CHECKPOINT))
        assertEquals("Active", TabsSheet.cardStatusText(true, RecoveryQuality.RELOAD_ONLY))
        assertEquals("Active", TabsSheet.cardStatusText(true, RecoveryQuality.NONE))
        // Suspended tabs report honestly: checkpoint restores, URL-only reloads.
        assertEquals("Suspended", TabsSheet.cardStatusText(false, RecoveryQuality.CHECKPOINT))
        assertEquals("Will reload", TabsSheet.cardStatusText(false, RecoveryQuality.RELOAD_ONLY))
        // Fresh tabs promise nothing beyond being suspended.
        assertEquals("Suspended", TabsSheet.cardStatusText(false, RecoveryQuality.NONE))
    }

    @Test
    fun cardDismiss_reuses40PercentThresholdMath() {
        // Cards share the exact row dismissal math: 40% of card width.
        assertEquals(200f, TabsSheet.dismissThresholdPx(500), 0.001f)
        assertTrue(TabsSheet.shouldDismissBySwipe(200f, 500))
        assertTrue(TabsSheet.shouldDismissBySwipe(-200f, 500))
        assertFalse(TabsSheet.shouldDismissBySwipe(199f, 500))
        assertFalse(TabsSheet.shouldDismissBySwipe(100f, 500))
    }

    @Test
    fun cardContentDescription_carriesStatusAndOrder() {
        assertEquals(
            "Select tab Example, Will reload, tab 2 of 5",
            TabsSheet.cardContentDescription("Example", "Will reload", 2, 5, false),
        )
        assertEquals(
            "Selected tab Example, Active, tab 1 of 5",
            TabsSheet.cardContentDescription("Example", "Active", 1, 5, true),
        )
        assertEquals(
            "Select tab example.com, Suspended, tab 3 of 3",
            TabsSheet.cardContentDescription("example.com", "Suspended", 3, 3, false),
        )
    }

    @Test
    fun cardFallback_showsOnMissEvictionRestartAndUnguardedPrivate() {
        // Miss, eviction, and post-restart all render the fallback at once.
        assertTrue(TabsSheet.shouldShowCardFallback(false, false, true))
        assertTrue(TabsSheet.shouldShowCardFallback(false, true, true))
        // Private bitmaps never render without the FLAG_SECURE enforcement.
        assertTrue(TabsSheet.shouldShowCardFallback(true, true, false))
        // Standard previews render when present; private previews render
        // only after the host enforced FLAG_SECURE.
        assertFalse(TabsSheet.shouldShowCardFallback(true, false, true))
        assertFalse(TabsSheet.shouldShowCardFallback(true, true, true))
        assertFalse(TabsSheet.shouldShowCardFallback(true, false, false))
    }

    @Test
    fun previewCapture_gateNeedsSurfaceSessionAndConfiguredBudget() {
        assertTrue(TabPreviewCache.isEligibleForCapture(1080, 2400, true, true))
        assertFalse(TabPreviewCache.isEligibleForCapture(1080, 2400, false, true))
        assertFalse(TabPreviewCache.isEligibleForCapture(1080, 2400, true, false))
        assertFalse(TabPreviewCache.isEligibleForCapture(0, 2400, true, true))
        assertFalse(TabPreviewCache.isEligibleForCapture(1080, 0, true, true))
        assertFalse(TabPreviewCache.isEligibleForCapture(-10, 2400, true, true))
        assertFalse(TabPreviewCache.isEligibleForCapture(5000, 2400, true, true))
    }

    @Test
    fun previewScaling_boundsLongestEdgeAndKeepsAspect() {
        assertEquals(512 to 256, TabPreviewCache.scaledDimensions(1024, 512))
        assertEquals(256 to 512, TabPreviewCache.scaledDimensions(512, 1024))
        assertEquals(300 to 200, TabPreviewCache.scaledDimensions(300, 200))
        assertEquals(0 to 0, TabPreviewCache.scaledDimensions(0, 200))
        assertEquals(0 to 0, TabPreviewCache.scaledDimensions(200, -5))
        val (w, h) = TabPreviewCache.scaledDimensions(1080, 2400)
        assertTrue(maxOf(w, h) <= TabPreviewCache.PREVIEW_MAX_DIM_PX)
        assertEquals(1080f / 2400f, w.toFloat() / h.toFloat(), 0.02f)
    }

    @Test
    fun previewBudget_evictsEldestFirstOverFixedBudget() {
        val budget = TabPreviewCache.PreviewBudget(maxBytes = 100)
        val first = UUID.randomUUID()
        val second = UUID.randomUUID()
        val third = UUID.randomUUID()
        val putFirst = budget.put(first, 60)
        assertTrue(putFirst.stored)
        assertTrue(putFirst.evicted.isEmpty())
        val putSecond = budget.put(second, 60)
        assertTrue(putSecond.stored)
        assertEquals(listOf(first), putSecond.evicted)
        assertEquals(60, budget.currentBytes)
        assertNull(budget.get(first))
        assertEquals(60, budget.get(second))
        // A single entry larger than the whole budget is rejected outright.
        val tooBig = budget.put(third, 101)
        assertFalse(tooBig.stored)
        assertNull(budget.get(third))
        assertEquals(listOf(second), budget.keysInLruOrder())
        assertTrue(budget.remove(second))
        assertEquals(0, budget.currentBytes)
        assertFalse(budget.remove(second))
    }

    @Test
    fun previewBudget_accessRefreshesLruOrder() {
        val budget = TabPreviewCache.PreviewBudget(maxBytes = 100)
        val first = UUID.randomUUID()
        val second = UUID.randomUUID()
        val third = UUID.randomUUID()
        budget.put(first, 40)
        budget.put(second, 40)
        // Touch the eldest so the *second* entry becomes the victim.
        assertEquals(40, budget.get(first))
        val put = budget.put(third, 40)
        assertTrue(put.stored)
        assertEquals(listOf(second), put.evicted)
        assertEquals(listOf(first, third), budget.keysInLruOrder())
    }

    @Test
    fun blankCapture_uniformNonUniformAndDegenerate() {
        val black = 0xFF000000.toInt()
        // Uniform captures carry no page signal.
        assertTrue(TabPreviewCache.isBlankCapture(512, 256, black, IntArray(64) { black }))
        assertTrue(TabPreviewCache.isBlankCapture(10, 10, black, intArrayOf(black)))
        // No samples means no signal either.
        assertTrue(TabPreviewCache.isBlankCapture(10, 10, black, intArrayOf()))
        // One differing sample is a real frame.
        assertFalse(TabPreviewCache.isBlankCapture(512, 256, black, intArrayOf(black, black, 5, black)))
        assertFalse(TabPreviewCache.isBlankCapture(10, 10, 5, intArrayOf(black)))
        // Degenerate sizes are always blank regardless of samples.
        assertTrue(TabPreviewCache.isBlankCapture(0, 100, black, intArrayOf(black)))
        assertTrue(TabPreviewCache.isBlankCapture(100, 0, black, intArrayOf(black)))
        assertTrue(TabPreviewCache.isBlankCapture(-1, 100, black, intArrayOf(5)))
        assertTrue(TabPreviewCache.isBlankCapture(100, -4, 5, intArrayOf(black)))
    }
}
