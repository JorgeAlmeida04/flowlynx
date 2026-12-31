package com.flowlynx.browser.split

import com.flowlynx.browser.tabs.ResidentPoolPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class SplitScreenPolicyTest {

    @Test
    fun `width-driven breakpoints unlock 1 pane on phones, 2 on foldables, and 3 on 11in tablets and tri-folds`() {
        assertEquals(1, SplitScreenPolicy.maxPanesForWidthDp(412f))
        assertEquals(1, SplitScreenPolicy.maxPanesForWidthDp(599f))
        assertEquals(2, SplitScreenPolicy.maxPanesForWidthDp(600f))
        assertEquals(2, SplitScreenPolicy.maxPanesForWidthDp(851f)) // Pixel 10 Pro Fold inner screen
        assertEquals(2, SplitScreenPolicy.maxPanesForWidthDp(959f))
        assertEquals(3, SplitScreenPolicy.maxPanesForWidthDp(960f))
        assertEquals(3, SplitScreenPolicy.maxPanesForWidthDp(1066f)) // MatePad 11 landscape
        assertEquals(3, SplitScreenPolicy.maxPanesForWidthDp(1280f)) // Tablet / GoogleBook
        assertEquals(1, SplitScreenPolicy.maxPanesForWidthDp(Float.NaN))
    }

    @Test
    fun `auto-tuck floor tucks sidebar when remaining width drops below 280dp per pane`() {
        // MatePad 11 landscape (~1066dp) + 280dp sidebar + 3 panes -> 786dp < 860dp -> auto-tuck!
        assertTrue(
            SplitScreenPolicy.shouldAutoTuckSidebar(
                visiblePaneCount = 3,
                windowWidthDp = 1066f,
                sidebarWidthDp = 280f,
            ),
        )
        // Large laptop / 1280dp tablet + 280dp sidebar + 3 panes -> 1000dp >= 860dp -> can coexist!
        assertFalse(
            SplitScreenPolicy.shouldAutoTuckSidebar(
                visiblePaneCount = 3,
                windowWidthDp = 1280f,
                sidebarWidthDp = 280f,
            ),
        )
        // Widened 440dp sidebar on 1280dp tablet + 3 panes -> 840dp < 860dp -> auto-tuck!
        assertTrue(
            SplitScreenPolicy.shouldAutoTuckSidebar(
                visiblePaneCount = 3,
                windowWidthDp = 1280f,
                sidebarWidthDp = 440f,
            ),
        )
        // Single pane never auto-tucks
        assertFalse(
            SplitScreenPolicy.shouldAutoTuckSidebar(
                visiblePaneCount = 1,
                windowWidthDp = 600f,
                sidebarWidthDp = 280f,
            ),
        )
    }

    @Test
    fun `3-pane split gracefully steps down to 2 panes on rotation without losing pane 3`() {
        val ws = UUID.randomUUID()
        val a = UUID.randomUUID()
        val b = UUID.randomUUID()
        val c = UUID.randomUUID()
        val valid = setOf(a, b, c)

        var group = SplitScreenPolicy.addPane(null, ws, activeTabId = a, newTabId = b, maxPanes = 3)
        group = SplitScreenPolicy.addPane(group, ws, activeTabId = a, newTabId = c, maxPanes = 3)
        assertNotNull(group)
        assertEquals(listOf(a, b, c), group!!.paneTabIds)

        // Landscape (1280dp): all 3 panes visible
        val landscape = SplitScreenPolicy.resolveVisibleLayout(
            storedGroup = group,
            workspaceId = ws,
            validWorkspaceTabIds = valid,
            activeTabId = c,
            windowWidthDp = 1280f,
            isFullscreen = false,
        )!!
        assertEquals(listOf(a, b, c), landscape.visibleTabIds)
        assertEquals(2, landscape.focusedPaneIndex)

        // Portrait rotation (720dp): steps down to 2 panes while preserving focused tab C
        val portrait = SplitScreenPolicy.resolveVisibleLayout(
            storedGroup = group,
            workspaceId = ws,
            validWorkspaceTabIds = valid,
            activeTabId = c,
            windowWidthDp = 720f,
            isFullscreen = false,
        )!!
        assertEquals(2, portrait.visibleTabIds.size)
        assertTrue(c in portrait.visibleTabIds)

        // Folded phone (412dp) or fullscreen: single pane (null split layout)
        assertNull(
            SplitScreenPolicy.resolveVisibleLayout(
                storedGroup = group,
                workspaceId = ws,
                validWorkspaceTabIds = valid,
                activeTabId = c,
                windowWidthDp = 412f,
                isFullscreen = false,
            ),
        )
        assertNull(
            SplitScreenPolicy.resolveVisibleLayout(
                storedGroup = group,
                workspaceId = ws,
                validWorkspaceTabIds = valid,
                activeTabId = c,
                windowWidthDp = 1280f,
                isFullscreen = true,
            ),
        )
    }

    @Test
    fun `book foldable with vertical hinge splits side-by-side even when inner display is taller than wide`() {
        val ws = UUID.randomUUID()
        val a = UUID.randomUUID()
        val b = UUID.randomUUID()
        val valid = setOf(a, b)
        val group = SplitScreenPolicy.addPane(null, ws, activeTabId = a, newTabId = b, maxPanes = 2)

        // Pixel 10 Pro Fold inner display: 2076x2152 @ 390dpi (~851dp x 882dp -> height > width)
        assertEquals(
            SplitScreenPolicy.SplitAxis.SIDE_BY_SIDE,
            SplitScreenPolicy.resolveSplitAxis(
                windowWidthDp = 851f,
                windowHeightDp = 882f,
                hingeOrientation = SplitScreenPolicy.HingeOrientation.VERTICAL,
            ),
        )
        val bookLayout = SplitScreenPolicy.resolveVisibleLayout(
            storedGroup = group,
            workspaceId = ws,
            validWorkspaceTabIds = valid,
            activeTabId = a,
            windowWidthDp = 851f,
            windowHeightDp = 882f,
            isFullscreen = false,
            hingeOrientation = SplitScreenPolicy.HingeOrientation.VERTICAL,
        )!!
        assertEquals(SplitScreenPolicy.SplitAxis.SIDE_BY_SIDE, bookLayout.axis)

        // Tabletop / flip foldable with horizontal hinge stacks top/bottom
        assertEquals(
            SplitScreenPolicy.SplitAxis.TOP_BOTTOM,
            SplitScreenPolicy.resolveSplitAxis(
                windowWidthDp = 851f,
                windowHeightDp = 700f,
                hingeOrientation = SplitScreenPolicy.HingeOrientation.HORIZONTAL,
            ),
        )

        // Non-foldable portrait tablet still stacks top/bottom
        assertEquals(
            SplitScreenPolicy.SplitAxis.TOP_BOTTOM,
            SplitScreenPolicy.resolveSplitAxis(
                windowWidthDp = 720f,
                windowHeightDp = 1100f,
                hingeOrientation = SplitScreenPolicy.HingeOrientation.NONE,
            ),
        )
    }

    @Test
    fun `strict workspace isolation purges foreign or closed tabs and never mixes workspaces`() {
        val standardWs = UUID.randomUUID()
        val privateWs = UUID.randomUUID()
        val stdTab1 = UUID.randomUUID()
        val stdTab2 = UUID.randomUUID()
        val privTab = UUID.randomUUID()

        val stdGroup = SplitScreenPolicy.addPane(null, standardWs, stdTab1, stdTab2, maxPanes = 3)!!
        // Trying to reconcile standardWs's split group inside privateWs returns null
        assertNull(
            SplitScreenPolicy.reconcileStoredGroup(stdGroup, privateWs, setOf(privTab)),
        )
        // Closing one of the two tabs exits split mode cleanly
        assertNull(
            SplitScreenPolicy.reconcileStoredGroup(stdGroup, standardWs, setOf(stdTab1)),
        )
    }

    @Test
    fun `swapPanes reorders tabs and weights symmetrically`() {
        val ws = UUID.randomUUID()
        val a = UUID.randomUUID()
        val b = UUID.randomUUID()
        val c = UUID.randomUUID()
        val group = SplitScreenPolicy.SplitGroup(ws, listOf(a, b, c), listOf(0.5f, 0.25f, 0.25f))

        val swapped = SplitScreenPolicy.swapPanes(group, 0, 2)!!
        assertEquals(listOf(c, b, a), swapped.paneTabIds)
        assertEquals(0.25f, swapped.weights[0], 0.01f)
        assertEquals(0.5f, swapped.weights[2], 0.01f)
    }

    @Test
    fun `ghost divider drag resizes adjacent pair, keeps pane 3 fixed, and dismisses past floor`() {
        val density = 2f
        val contentWidthPx = 1200f * density
        val startWeights = listOf(1f / 3f, 1f / 3f, 1f / 3f)

        // Drag divider 0 right by +60dp: pane 0 widens, pane 1 narrows, pane 2 stays ~1/3
        val widened = SplitScreenPolicy.resolveDividerGhostDrag(
            dividerIndex = 0,
            startWeights = startWeights,
            dragDeltaXPx = 60f * density,
            contentLeftPx = 0f,
            contentWidthPx = contentWidthPx,
            density = density,
        )
        assertEquals(SplitScreenPolicy.CollapseSide.NONE, widened.collapseSide)
        assertTrue(widened.candidateWeights[0] > widened.candidateWeights[1])
        assertEquals(1f / 3f, widened.candidateWeights[2], 0.02f)
        val commit = SplitScreenPolicy.resolveDividerCommit(widened, cancelled = false, startWeights = startWeights)
        assertTrue(commit is SplitScreenPolicy.SplitDividerCommit.CommitWeights)

        // Drag divider 0 far left (-260dp) so pane 0 drops below 180dp floor -> dismiss pane 0!
        val collapsed = SplitScreenPolicy.resolveDividerGhostDrag(
            dividerIndex = 0,
            startWeights = startWeights,
            dragDeltaXPx = -260f * density,
            contentLeftPx = 0f,
            contentWidthPx = contentWidthPx,
            density = density,
        )
        assertEquals(SplitScreenPolicy.CollapseSide.LEFT_PANE, collapsed.collapseSide)
        assertEquals(
            SplitScreenPolicy.SplitDividerCommit.DismissPane(0),
            SplitScreenPolicy.resolveDividerCommit(collapsed, cancelled = false, startWeights = startWeights),
        )

        // Cancelled collapse drag preserves original weights
        val cancelled = SplitScreenPolicy.resolveDividerCommit(collapsed, cancelled = true, startWeights = startWeights)
        assertTrue(cancelled is SplitScreenPolicy.SplitDividerCommit.CommitWeights)
    }

    @Test
    fun `resident pool eviction respects pinned visible split pane IDs`() {
        val pane1 = UUID.randomUUID()
        val pane2 = UUID.randomUUID()
        val pane3 = UUID.randomUUID()
        val bgTab = UUID.randomUUID()
        val entries = listOf(
            ResidentPoolPolicy.PoolEntry(pane1, lastActiveSeq = 1L, hasSession = true, pendingDelete = false),
            ResidentPoolPolicy.PoolEntry(pane2, lastActiveSeq = 2L, hasSession = true, pendingDelete = false),
            ResidentPoolPolicy.PoolEntry(bgTab, lastActiveSeq = 3L, hasSession = true, pendingDelete = false),
            ResidentPoolPolicy.PoolEntry(pane3, lastActiveSeq = 4L, hasSession = true, pendingDelete = false),
        )
        val victim = ResidentPoolPolicy.selectVictim(
            tabs = entries,
            activeId = pane3,
            protectedIds = setOf(pane1, pane2, pane3),
        )
        // Must evict bgTab, NEVER pane1 or pane2 even though they have older lastActiveSeq!
        assertEquals(bgTab, victim?.id)
    }

    @Test
    fun `computePaneHorizontalBoundsPx fills exact viewport width with divider gaps`() {
        val bounds = SplitScreenPolicy.computePaneHorizontalBoundsPx(
            weights = SplitScreenPolicy.equalWeights(3),
            contentWidthPx = 1220,
            dividerWidthPx = 20,
        )
        assertEquals(3, bounds.size)
        assertEquals(0, bounds[0].first)
        assertEquals(bounds[0].second + 20, bounds[1].first)
        assertEquals(bounds[1].first + bounds[1].second + 20, bounds[2].first)
        assertEquals(1220, bounds[2].first + bounds[2].second)
    }

    @Test
    fun `portrait tablets use horizontal top-bottom split capped at 2 panes and step down cleanly from 3`() {
        // Portrait MatePad 11 (640 x 1024 dp): TOP_BOTTOM, max 2 panes
        assertEquals(SplitScreenPolicy.SplitAxis.TOP_BOTTOM, SplitScreenPolicy.resolveSplitAxis(640f, 1024f))
        assertEquals(2, SplitScreenPolicy.maxPanesForWindowDp(640f, 1024f))

        // Even an extra-large portrait tablet (1000 x 1400 dp) stays TOP_BOTTOM & capped at 2 panes
        assertEquals(SplitScreenPolicy.SplitAxis.TOP_BOTTOM, SplitScreenPolicy.resolveSplitAxis(1000f, 1400f))
        assertEquals(2, SplitScreenPolicy.maxPanesForWindowDp(1000f, 1400f))

        // Landscape MatePad 11 (1066 x 640 dp): SIDE_BY_SIDE, up to 3 panes
        assertEquals(SplitScreenPolicy.SplitAxis.SIDE_BY_SIDE, SplitScreenPolicy.resolveSplitAxis(1066f, 640f))
        assertEquals(3, SplitScreenPolicy.maxPanesForWindowDp(1066f, 640f))

        // Phone portrait (412 x 915 dp): still 1 pane
        assertEquals(1, SplitScreenPolicy.maxPanesForWindowDp(412f, 915f))

        // Rotating 3-pane landscape split into portrait steps down to 2 TOP_BOTTOM panes preserving active tab
        val ws = UUID.randomUUID()
        val a = UUID.randomUUID()
        val b = UUID.randomUUID()
        val c = UUID.randomUUID()
        val group = SplitScreenPolicy.SplitGroup(ws, listOf(a, b, c), SplitScreenPolicy.equalWeights(3))

        val portraitLayout = SplitScreenPolicy.resolveVisibleLayout(
            storedGroup = group,
            workspaceId = ws,
            validWorkspaceTabIds = setOf(a, b, c),
            activeTabId = c,
            windowWidthDp = 640f,
            windowHeightDp = 1024f,
            isFullscreen = false,
        )!!
        assertEquals(SplitScreenPolicy.SplitAxis.TOP_BOTTOM, portraitLayout.axis)
        assertEquals(2, portraitLayout.visibleTabIds.size)
        assertTrue(c in portraitLayout.visibleTabIds)

        // Vertical ghost-guide drag in TOP_BOTTOM moves guideYPx and dismisses top pane past floor
        val density = 2f
        val ghost = SplitScreenPolicy.resolveDividerGhostDrag(
            dividerIndex = 0,
            startWeights = listOf(0.5f, 0.5f),
            dragDeltaXPx = -360f * density,
            contentLeftPx = 40f,
            contentWidthPx = 1000f * density,
            density = density,
            axis = SplitScreenPolicy.SplitAxis.TOP_BOTTOM,
        )
        assertEquals(SplitScreenPolicy.SplitAxis.TOP_BOTTOM, ghost.axis)
        assertTrue(ghost.guideYPx > 0f)
        assertEquals(SplitScreenPolicy.CollapseSide.LEFT_PANE, ghost.collapseSide)
        assertEquals(
            SplitScreenPolicy.SplitDividerCommit.DismissPane(0),
            SplitScreenPolicy.resolveDividerCommit(ghost, cancelled = false, startWeights = listOf(0.5f, 0.5f)),
        )
    }
}
