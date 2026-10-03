package com.flowlynx.browser.toolbar

import com.flowlynx.browser.storage.AppPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationDockTest {

    @Test
    fun widthRouting_compactBelow600() {
        assertFalse(NavigationDockConfig.isWide(599))
        assertFalse(NavigationDockConfig.isWide(0))
        assertFalse(NavigationDockConfig.isWide(360))
    }

    @Test
    fun widthRouting_wideAtOrAbove600() {
        assertTrue(NavigationDockConfig.isWide(600))
        assertTrue(NavigationDockConfig.isWide(601))
        assertTrue(NavigationDockConfig.isWide(1024))
    }

    @Test
    fun sideRailKey_isStable() {
        assertEquals("side_rail_position", AppPreferences.SIDE_RAIL_POSITION.name)
        assertEquals("LEFT", AppPreferences.SIDE_RAIL_LEFT)
        assertEquals("RIGHT", AppPreferences.SIDE_RAIL_RIGHT)
    }

    @Test
    fun sideRailDefault_leadingEdge() {
        // Absent value defaults to leading edge: LEFT in LTR, RIGHT in RTL.
        assertEquals("LEFT", NavigationDockConfig.resolveSideRailPosition(null, isRtl = false))
        assertEquals("RIGHT", NavigationDockConfig.resolveSideRailPosition(null, isRtl = true))
    }

    @Test
    fun sideRailStored_overrideWins() {
        assertEquals("RIGHT", NavigationDockConfig.resolveSideRailPosition("RIGHT", isRtl = false))
        assertEquals("LEFT", NavigationDockConfig.resolveSideRailPosition("LEFT", isRtl = true))
    }

    @Test
    fun sideRailInvalid_fallsBackToLeadingEdge() {
        assertNull(NavigationDockConfig.sanitizeSideRailPosition(null))
        assertNull(NavigationDockConfig.sanitizeSideRailPosition(""))
        assertNull(NavigationDockConfig.sanitizeSideRailPosition("BOTTOM"))
        assertNull(NavigationDockConfig.sanitizeSideRailPosition("left"))
        assertEquals("LEFT", NavigationDockConfig.resolveSideRailPosition("BOGUS", isRtl = false))
        assertEquals("RIGHT", NavigationDockConfig.resolveSideRailPosition("BOGUS", isRtl = true))
    }

    @Test
    fun delegateEnabled_missingMeansDisabled() {
        assertFalse(NavigationDockConfig.coerceCanGo(null))
        assertFalse(NavigationDockConfig.coerceCanGo(false))
        assertTrue(NavigationDockConfig.coerceCanGo(true))
    }

    @Test
    fun mergeHistoryAbility_freshBackUpdate() {
        assertEquals(
            true to false,
            NavigationDockConfig.mergeHistoryAbility(null, null, back = true, forward = null),
        )
        assertEquals(
            false to true,
            NavigationDockConfig.mergeHistoryAbility(null, null, back = null, forward = true),
        )
    }

    @Test
    fun mergeHistoryAbility_nullUpdateKeepsPrior() {
        assertEquals(
            true to false,
            NavigationDockConfig.mergeHistoryAbility(true, false, back = null, forward = null),
        )
        assertEquals(
            true to true,
            NavigationDockConfig.mergeHistoryAbility(true, false, back = null, forward = true),
        )
        assertEquals(
            false to true,
            NavigationDockConfig.mergeHistoryAbility(true, true, back = false, forward = null),
        )
    }

    @Test
    fun mergeHistoryAbility_missingEntryMeansDisabled() {
        // Fresh tabs and post-cleanup resolution (entry removed on retire)
        // both resolve through all-null to disabled.
        assertEquals(
            false to false,
            NavigationDockConfig.mergeHistoryAbility(null, null, back = null, forward = null),
        )
    }

    @Test
    fun mergeHistoryAbility_cleanupContract() {
        // Simulate the production map: an entry exists, retire clears it,
        // and the next resolve for the retired id defaults to disabled.
        val abilities = mutableMapOf("tab-1" to (true to true))
        val prev = abilities["tab-1"]
        assertEquals(
            true to true,
            NavigationDockConfig.mergeHistoryAbility(prev?.first, prev?.second, null, null),
        )
        abilities.remove("tab-1")
        val afterCleanup = abilities["tab-1"]
        assertEquals(
            false to false,
            NavigationDockConfig.mergeHistoryAbility(
                afterCleanup?.first, afterCleanup?.second, null, null,
            ),
        )
    }

    @Test
    fun badgeAnnouncement_namesCountAndWorkspace() {
        val text = NavigationDockConfig.badgeAnnouncement(3, "Work")
        assertEquals("Tab switcher, 3 open tabs in Work workspace", text)
    }

    @Test
    fun rotationSelection_stableWhenInRange() {
        assertTrue(
            NavigationDockConfig.isRebindSelectionStable(
                workspaceCount = 2,
                tabCount = 3,
                workspaceIndex = 1,
                tabIndex = 2,
            ),
        )
    }

    @Test
    fun rotationSelection_unstableWhenOutOfRange() {
        assertFalse(
            NavigationDockConfig.isRebindSelectionStable(
                workspaceCount = 0,
                tabCount = 3,
                workspaceIndex = 0,
                tabIndex = 0,
            ),
        )
        assertFalse(
            NavigationDockConfig.isRebindSelectionStable(
                workspaceCount = 2,
                tabCount = 0,
                workspaceIndex = 0,
                tabIndex = 0,
            ),
        )
        assertFalse(
            NavigationDockConfig.isRebindSelectionStable(
                workspaceCount = 2,
                tabCount = 3,
                workspaceIndex = 5,
                tabIndex = 0,
            ),
        )
        assertFalse(
            NavigationDockConfig.isRebindSelectionStable(
                workspaceCount = 2,
                tabCount = 3,
                workspaceIndex = 0,
                tabIndex = 9,
            ),
        )
    }

    @Test
    fun dockConstants_meetContracts() {
        assertEquals(600, NavigationDockConfig.WIDTH_BREAKPOINT_DP)
        assertEquals(64, NavigationDockConfig.DOCK_HEIGHT_DP)
        assertEquals(48, NavigationDockConfig.MIN_TARGET_DP)
    }

    @Test
    fun pillBadgeGestures_tapAndLongPressAreDistinct() {
        var workspaceTap = 0
        var workspaceLong = 0
        var badgeTap = 0
        var badgeLong = 0
        val callbacks = DockCallbacks(
            onWorkspaceClick = { workspaceTap++ },
            onWorkspaceLongPress = { workspaceLong++ },
            onTabsClick = { badgeTap++ },
            onTabsLongPress = { badgeLong++ },
        )
        callbacks.onWorkspaceClick()
        callbacks.onWorkspaceLongPress()
        callbacks.onTabsClick()
        callbacks.onTabsLongPress()
        assertEquals(1, workspaceTap)
        assertEquals(1, workspaceLong)
        assertEquals(1, badgeTap)
        assertEquals(1, badgeLong)
    }

    @Test
    fun pillBadgeGestures_defaultsAreNoOps() {
        val callbacks = DockCallbacks()
        callbacks.onWorkspaceClick()
        callbacks.onWorkspaceLongPress()
        callbacks.onTabsClick()
        callbacks.onTabsLongPress()
    }
}
