package com.flowlynx.browser.tabs

import com.flowlynx.browser.workspaces.Workspace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
