package com.flowlynx.browser.toolbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Spec 3.3 region-locked gesture arbitration. All helpers are pure (no
 * Android deps); view code in ToolbarFragment/NavigationDock routes through
 * them without forking the math.
 */
class DockGesturesTest {

    // --- Region classification ---

    @Test
    fun region_pillOwnsPillTouches() {
        assertEquals(
            DockGestures.GestureRegion.PILL,
            DockGestures.classifyRegion(inDock = true, inPill = true, inButton = false),
        )
    }

    @Test
    fun region_outerDockOwnsBackgroundTouches() {
        assertEquals(
            DockGestures.GestureRegion.OUTER_DOCK,
            DockGestures.classifyRegion(inDock = true, inPill = false, inButton = false),
        )
    }

    @Test
    fun region_buttonsWinOverPillAndDock() {
        // Back/Forward own page-history only: button targets never scrub or switch.
        assertEquals(
            DockGestures.GestureRegion.BUTTON,
            DockGestures.classifyRegion(inDock = true, inPill = true, inButton = true),
        )
        assertEquals(
            DockGestures.GestureRegion.BUTTON,
            DockGestures.classifyRegion(inDock = true, inPill = false, inButton = true),
        )
    }

    @Test
    fun region_outsideDockIsIgnored() {
        assertEquals(
            DockGestures.GestureRegion.OUTSIDE,
            DockGestures.classifyRegion(inDock = false, inPill = false, inButton = false),
        )
    }

    // --- Axis lock ---

    @Test
    fun axis_belowSlopStaysUndecided() {
        assertEquals(
            DockGestures.Axis.UNDECIDED,
            DockGestures.lockAxis(dxPx = 4f, dyPx = 3f, slopPx = 8f),
        )
        assertEquals(
            DockGestures.Axis.UNDECIDED,
            DockGestures.lockAxis(dxPx = 0f, dyPx = 0f, slopPx = 8f),
        )
    }

    @Test
    fun axis_dominantAxisWins() {
        assertEquals(
            DockGestures.Axis.HORIZONTAL,
            DockGestures.lockAxis(dxPx = 20f, dyPx = 5f, slopPx = 8f),
        )
        assertEquals(
            DockGestures.Axis.VERTICAL,
            DockGestures.lockAxis(dxPx = 5f, dyPx = -20f, slopPx = 8f),
        )
    }

    @Test
    fun axis_diagonalResolvesToExactlyOneOwner() {
        // Tied displacement prefers horizontal; near-ties pick the max.
        assertEquals(
            DockGestures.Axis.HORIZONTAL,
            DockGestures.lockAxis(dxPx = 12f, dyPx = 12f, slopPx = 8f),
        )
        assertEquals(
            DockGestures.Axis.VERTICAL,
            DockGestures.lockAxis(dxPx = 11f, dyPx = 30f, slopPx = 8f),
        )
        assertEquals(
            DockGestures.Axis.HORIZONTAL,
            DockGestures.lockAxis(dxPx = -30f, dyPx = 11f, slopPx = 8f),
        )
    }

    @Test
    fun axis_upwardIsNegativeVertical() {
        assertTrue(DockGestures.isUpward(-1f))
        assertFalse(DockGestures.isUpward(0f))
        assertFalse(DockGestures.isUpward(1f))
    }

    // --- Editor-first exclusion ---

    @Test
    fun editor_expandedOrEditorStartIgnoresDockGestures() {
        assertTrue(DockGestures.shouldIgnoreDockGesture(isExpanded = true, startedInEditor = false))
        assertTrue(DockGestures.shouldIgnoreDockGesture(isExpanded = true, startedInEditor = true))
        assertTrue(DockGestures.shouldIgnoreDockGesture(isExpanded = false, startedInEditor = true))
        assertFalse(DockGestures.shouldIgnoreDockGesture(isExpanded = false, startedInEditor = false))
    }

    // --- Scrub steps/direction ---

    @Test
    fun steps_symmetricNaturalSwipeDirection() {
        assertEquals(0, DockGestures.stepsFromDisplacement(10f, 32f))
        assertEquals(0, DockGestures.stepsFromDisplacement(-10f, 32f))
        // Swiping left (negative dx) advances to next tab (+1, +2).
        assertEquals(1, DockGestures.stepsFromDisplacement(-32f, 32f))
        assertEquals(2, DockGestures.stepsFromDisplacement(-70f, 32f))
        // Swiping right (positive dx) moves to previous tab (-1, -2).
        assertEquals(-1, DockGestures.stepsFromDisplacement(32f, 32f))
        assertEquals(-2, DockGestures.stepsFromDisplacement(64f, 32f))
    }

    @Test
    fun steps_invalidStepWidthYieldsZero() {
        assertEquals(0, DockGestures.stepsFromDisplacement(100f, 0f))
        assertEquals(0, DockGestures.stepsFromDisplacement(100f, -4f))
    }

    @Test
    fun direction_swipeLeftAdvancesToNext() {
        assertEquals(1, DockGestures.directionFromDx(-5f))
        assertEquals(-1, DockGestures.directionFromDx(5f))
        assertEquals(0, DockGestures.directionFromDx(0f))
    }

    @Test
    fun scrubbable_requiresTwoTabs() {
        assertFalse(DockGestures.isScrubbable(0))
        assertFalse(DockGestures.isScrubbable(1))
        assertTrue(DockGestures.isScrubbable(2))
        assertTrue(DockGestures.isScrubbable(9))
    }

    // --- No-wrap scrub positions ---

    @Test
    fun scrubPosition_movesWithinOrder() {
        assertEquals(2, DockGestures.clampScrubPosition(1, 1, 4))
        assertEquals(0, DockGestures.clampScrubPosition(1, -1, 4))
        assertEquals(3, DockGestures.clampScrubPosition(0, 10, 4))
    }

    @Test
    fun scrubPosition_boundariesDoNotWrap() {
        assertEquals(3, DockGestures.clampScrubPosition(3, 1, 4))
        assertEquals(3, DockGestures.clampScrubPosition(3, 5, 4))
        assertEquals(0, DockGestures.clampScrubPosition(0, -1, 4))
        assertEquals(0, DockGestures.clampScrubPosition(0, -9, 4))
    }

    @Test
    fun scrubPosition_emptyYieldsMinusOne() {
        assertEquals(-1, DockGestures.clampScrubPosition(0, 1, 0))
    }

    // --- Release-once / cancel-restore ---

    @Test
    fun commit_releaseWithMovementActivatesOnce() {
        assertTrue(DockGestures.shouldCommitScrub(steps = 1, cancelled = false, tabCount = 3))
        assertTrue(DockGestures.shouldCommitScrub(steps = -2, cancelled = false, tabCount = 3))
    }

    @Test
    fun commit_cancelOrReturnToStartRestores() {
        assertFalse(DockGestures.shouldCommitScrub(steps = 0, cancelled = false, tabCount = 3))
        assertFalse(DockGestures.shouldCommitScrub(steps = 2, cancelled = true, tabCount = 3))
        assertFalse(DockGestures.shouldCommitScrub(steps = 0, cancelled = true, tabCount = 3))
    }

    @Test
    fun commit_singleTabNeverFires() {
        assertFalse(DockGestures.shouldCommitScrub(steps = 1, cancelled = false, tabCount = 1))
        assertFalse(DockGestures.shouldCommitScrub(steps = 1, cancelled = false, tabCount = 0))
    }

    // --- Full-index mapping (filtered positions -> workspace indices) ---

    @Test
    fun scrubFullIndex_mapsVisibleOffsetToFullIndex() {
        // No retired entries: visible positions match full indices.
        assertEquals(2, DockGestures.scrubFullIndex(listOf(0, 1, 2, 3), 1, 1))
        assertEquals(0, DockGestures.scrubFullIndex(listOf(0, 1, 2, 3), 1, -1))
    }

    @Test
    fun scrubFullIndex_skipsPendingEntries() {
        // Full index 1 is pending-delete: visible order is [0, 2, 3].
        assertEquals(2, DockGestures.scrubFullIndex(listOf(0, 2, 3), 0, 1))
        assertEquals(3, DockGestures.scrubFullIndex(listOf(0, 2, 3), 2, 1))
        assertEquals(0, DockGestures.scrubFullIndex(listOf(0, 2, 3), 2, -1))
    }

    @Test
    fun scrubFullIndex_clampsWithoutWrap() {
        assertEquals(3, DockGestures.scrubFullIndex(listOf(0, 2, 3), 3, 4))
        assertEquals(0, DockGestures.scrubFullIndex(listOf(0, 2, 3), 0, -4))
    }

    @Test
    fun scrubFullIndex_unknownStartOrEmptyIsNull() {
        assertNull(DockGestures.scrubFullIndex(listOf(0, 2, 3), 1, 1))
        assertNull(DockGestures.scrubFullIndex(emptyList(), 0, 1))
    }

    // --- Workspace switching ---

    @Test
    fun workspace_adjacentInOrder() {
        assertEquals(2, DockGestures.adjacentWorkspaceIndex(1, 1, 3))
        assertEquals(0, DockGestures.adjacentWorkspaceIndex(1, -1, 3))
    }

    @Test
    fun workspace_endsAndCancelSwitchNothing() {
        assertNull(DockGestures.adjacentWorkspaceIndex(2, 1, 3))
        assertNull(DockGestures.adjacentWorkspaceIndex(0, -1, 3))
        assertNull(DockGestures.adjacentWorkspaceIndex(1, 0, 3))
    }

    @Test
    fun workspace_invalidStateSwitchesNothing() {
        assertNull(DockGestures.adjacentWorkspaceIndex(5, 1, 3))
        assertNull(DockGestures.adjacentWorkspaceIndex(-1, -1, 3))
        assertNull(DockGestures.adjacentWorkspaceIndex(0, 1, 0))
    }

    // --- Haptic/motion gating ---

    @Test
    fun haptics_respectUserSetting() {
        assertTrue(DockGestures.shouldPlayHaptic(true))
        assertFalse(DockGestures.shouldPlayHaptic(false))
    }

    // --- UrlPill scrub policy ---

    @Test
    fun scrubPreview_isDomainOnlyNeverFullUrl() {
        assertEquals(
            "example.com",
            UrlPill.scrubPreviewLabelFor("https://example.com/a?q=secret#frag"),
        )
        assertEquals("", UrlPill.scrubPreviewLabelFor(""))
        assertEquals("", UrlPill.scrubPreviewLabelFor(null))
    }

    @Test
    fun scrubPreview_scrubbableMatchesArbitration() {
        assertEquals(DockGestures.isScrubbable(1), UrlPill.isScrubbable(1))
        assertEquals(DockGestures.isScrubbable(2), UrlPill.isScrubbable(2))
    }

    @Test
    fun navBarSwipeSteps_commitsFullStepsAndQuickFlicksSymmetrically() {
        // Swipe left = next tab (+), swipe right = previous tab (-).
        assertEquals(2, DockGestures.resolveNavBarSwipeSteps(dxPx = -70f, stepPx = 32f, quickSwipeMinPx = 20f))
        assertEquals(-2, DockGestures.resolveNavBarSwipeSteps(dxPx = 64f, stepPx = 32f, quickSwipeMinPx = 20f))
        // Quick left flick (-20..-31px) resolves to +1 (next tab); quick right flick resolves to -1 (previous tab).
        assertEquals(1, DockGestures.resolveNavBarSwipeSteps(dxPx = -24f, stepPx = 32f, quickSwipeMinPx = 20f))
        assertEquals(-1, DockGestures.resolveNavBarSwipeSteps(dxPx = 24f, stepPx = 32f, quickSwipeMinPx = 20f))
        // Small nudges in either direction cancel cleanly.
        assertEquals(0, DockGestures.resolveNavBarSwipeSteps(dxPx = 10f, stepPx = 32f, quickSwipeMinPx = 20f))
        assertEquals(0, DockGestures.resolveNavBarSwipeSteps(dxPx = -10f, stepPx = 32f, quickSwipeMinPx = 20f))
    }
}
