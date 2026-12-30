package com.flowlynx.browser.menu

import com.flowlynx.browser.tabs.TabsSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopedMenusTest {

    @Test
    fun pageScopedMenu_standardShowsBackedActionsOnlyAndOmitsUnbackedAndOverviewControls() {
        val model = ScopedMenus.pageMenuModel(
            hasActiveTab = true,
            hasSafeUrl = true,
            isPrivate = false,
            isPinned = false,
            isDesktopSite = false,
            historyCount = 7,
            extensionCount = 2,
        )

        assertEquals(
            listOf(
                ScopedMenus.PageQuickActionId.NEW_TAB,
                ScopedMenus.PageQuickActionId.PRIVATE,
                ScopedMenus.PageQuickActionId.BUBBLE,
                ScopedMenus.PageQuickActionId.RELOAD,
                ScopedMenus.PageQuickActionId.PIN,
                ScopedMenus.PageQuickActionId.COPY_URL,
            ),
            model.quickActions.map { it.id },
        )
        assertTrue(model.quickActions.all { it.enabled })
        val pinAction = model.quickActions.first { it.id == ScopedMenus.PageQuickActionId.PIN }
        assertEquals("Pin", pinAction.label)
        assertFalse(pinAction.active)
        assertEquals("New tab", model.quickActions.first { it.id == ScopedMenus.PageQuickActionId.NEW_TAB }.label)
        assertEquals("Bubble", model.quickActions.first { it.id == ScopedMenus.PageQuickActionId.BUBBLE }.label)

        assertEquals(
            listOf(
                ScopedMenus.PagePanelId.HISTORY,
                ScopedMenus.PagePanelId.DOWNLOADS,
                ScopedMenus.PagePanelId.EXTENSIONS,
                ScopedMenus.PagePanelId.MOVE_TAB,
                ScopedMenus.PagePanelId.SITE_SETTINGS,
                ScopedMenus.PagePanelId.SETTINGS,
            ),
            model.panels.map { it.id },
        )
        assertEquals("7", model.panels.first { it.id == ScopedMenus.PagePanelId.HISTORY }.badge)
        assertNull(model.panels.first { it.id == ScopedMenus.PagePanelId.DOWNLOADS }.badge)
        assertEquals("2 ON", model.panels.first { it.id == ScopedMenus.PagePanelId.EXTENSIONS }.badge)
        assertTrue(model.desktopSiteEnabled)
        assertFalse(model.desktopSiteChecked)

        // Strict omission of unbacked features (Reader, Zoom row) and overview controls.
        val allLabels = model.quickActions.map { it.label } + model.panels.map { it.label }
        for (forbidden in listOf("Reader", "Zoom", "Select", "Close All", "Open tabs", "Manage workspaces")) {
            assertTrue(
                "PageScopedMenu must omit '$forbidden'",
                allLabels.none { it.contains(forbidden, ignoreCase = true) },
            )
        }
        val withDownloads = ScopedMenus.pageMenuModel(
            hasActiveTab = true,
            hasSafeUrl = true,
            isPrivate = false,
            isPinned = false,
            isDesktopSite = false,
            historyCount = 0,
            extensionCount = 0,
            activeDownloadsCount = 3,
        )
        assertEquals("3", withDownloads.panels.first { it.id == ScopedMenus.PagePanelId.DOWNLOADS }.badge)
    }

    @Test
    fun pageScopedMenu_privateHidesPinAndMoveAndPinnedReflectsState() {
        val pinnedStandard = ScopedMenus.pageMenuModel(
            hasActiveTab = true,
            hasSafeUrl = true,
            isPrivate = false,
            isPinned = true,
            isDesktopSite = true,
            historyCount = 0,
            extensionCount = 0,
        )
        val pinItem = pinnedStandard.quickActions.first { it.id == ScopedMenus.PageQuickActionId.PIN }
        assertEquals("Pinned", pinItem.label)
        assertTrue(pinItem.active)
        assertTrue(pinnedStandard.desktopSiteChecked)
        assertNull(pinnedStandard.panels.first { it.id == ScopedMenus.PagePanelId.HISTORY }.badge)
        assertNull(pinnedStandard.panels.first { it.id == ScopedMenus.PagePanelId.EXTENSIONS }.badge)

        val privateModel = ScopedMenus.pageMenuModel(
            hasActiveTab = true,
            hasSafeUrl = true,
            isPrivate = true,
            isPinned = false,
            isDesktopSite = false,
            historyCount = 3,
            extensionCount = 1,
        )
        assertTrue(privateModel.quickActions.none { it.id == ScopedMenus.PageQuickActionId.PIN })
        assertTrue(privateModel.panels.none { it.id == ScopedMenus.PagePanelId.MOVE_TAB })
    }

    @Test
    fun pageScopedMenu_missingTabOrUnsafeUrlDisablesDependentItems() {
        val noTab = ScopedMenus.pageMenuModel(
            hasActiveTab = false,
            hasSafeUrl = false,
            isPrivate = false,
            isPinned = false,
            isDesktopSite = true,
            historyCount = 0,
            extensionCount = 1,
        )
        assertTrue(noTab.quickActions.first { it.id == ScopedMenus.PageQuickActionId.NEW_TAB }.enabled)
        assertTrue(noTab.quickActions.first { it.id == ScopedMenus.PageQuickActionId.PRIVATE }.enabled)
        assertFalse(noTab.quickActions.first { it.id == ScopedMenus.PageQuickActionId.BUBBLE }.enabled)
        assertFalse(noTab.quickActions.first { it.id == ScopedMenus.PageQuickActionId.RELOAD }.enabled)
        assertFalse(noTab.quickActions.first { it.id == ScopedMenus.PageQuickActionId.PIN }.enabled)
        assertFalse(noTab.quickActions.first { it.id == ScopedMenus.PageQuickActionId.COPY_URL }.enabled)
        assertTrue(noTab.panels.first { it.id == ScopedMenus.PagePanelId.HISTORY }.enabled)
        assertTrue(noTab.panels.first { it.id == ScopedMenus.PagePanelId.DOWNLOADS }.enabled)
        assertFalse(noTab.panels.first { it.id == ScopedMenus.PagePanelId.MOVE_TAB }.enabled)
        assertFalse(noTab.panels.first { it.id == ScopedMenus.PagePanelId.SITE_SETTINGS }.enabled)
        assertTrue(noTab.panels.first { it.id == ScopedMenus.PagePanelId.EXTENSIONS }.enabled)
        assertTrue(noTab.panels.first { it.id == ScopedMenus.PagePanelId.SETTINGS }.enabled)
        assertFalse(noTab.desktopSiteEnabled)
        assertFalse(noTab.desktopSiteChecked)

        val unsafeUrl = ScopedMenus.pageMenuModel(
            hasActiveTab = true,
            hasSafeUrl = false,
            isPrivate = false,
            isPinned = false,
            isDesktopSite = false,
            historyCount = 1,
            extensionCount = 0,
        )
        assertFalse(unsafeUrl.quickActions.first { it.id == ScopedMenus.PageQuickActionId.RELOAD }.enabled)
        assertFalse(unsafeUrl.quickActions.first { it.id == ScopedMenus.PageQuickActionId.COPY_URL }.enabled)
        assertFalse(unsafeUrl.panels.first { it.id == ScopedMenus.PagePanelId.MOVE_TAB }.enabled)
        assertFalse(unsafeUrl.panels.first { it.id == ScopedMenus.PagePanelId.SITE_SETTINGS }.enabled)
        assertTrue(unsafeUrl.desktopSiteEnabled)

        // Start Screen / empty surface disables Bubble while keeping New tab and Private enabled.
        val startScreen = ScopedMenus.pageMenuModel(
            hasActiveTab = true,
            hasSafeUrl = false,
            isPrivate = false,
            isPinned = false,
            isDesktopSite = false,
            historyCount = 0,
            extensionCount = 0,
            canCollapseToBubble = false,
        )
        assertTrue(startScreen.quickActions.first { it.id == ScopedMenus.PageQuickActionId.NEW_TAB }.enabled)
        assertTrue(startScreen.quickActions.first { it.id == ScopedMenus.PageQuickActionId.PRIVATE }.enabled)
        assertFalse(startScreen.quickActions.first { it.id == ScopedMenus.PageQuickActionId.BUBBLE }.enabled)

        // Crashed/offline/fallback-URL tab: canReload enables Reload while Copy/Move/Site settings stay disabled.
        val fallbackReload = ScopedMenus.pageMenuModel(
            hasActiveTab = true,
            hasSafeUrl = false,
            isPrivate = false,
            isPinned = false,
            isDesktopSite = false,
            historyCount = 0,
            extensionCount = 0,
            canReload = true,
        )
        assertTrue(fallbackReload.quickActions.first { it.id == ScopedMenus.PageQuickActionId.RELOAD }.enabled)
        assertFalse(fallbackReload.quickActions.first { it.id == ScopedMenus.PageQuickActionId.COPY_URL }.enabled)
        assertFalse(fallbackReload.panels.first { it.id == ScopedMenus.PagePanelId.MOVE_TAB }.enabled)
        assertFalse(fallbackReload.panels.first { it.id == ScopedMenus.PagePanelId.SITE_SETTINGS }.enabled)
    }

    @Test
    fun overviewScopedMenu_standardAndPrivateEnforceScopingAndFilterDisclosure() {
        val standard = ScopedMenus.overviewMenuModel(
            workspaceName = "Research",
            isPrivate = false,
            tabCount = 4,
            filterActive = false,
            historyCount = 12,
            extensionCount = 3,
        )
        assertEquals("Research Overview", standard.headerTitle)
        assertEquals("4 tabs", standard.countLabel)
        val selectStandard = standard.actions.first { it.id == ScopedMenus.OverviewActionId.SELECT_BATCH }
        val closeAllStandard = standard.actions.first { it.id == ScopedMenus.OverviewActionId.CLOSE_ALL }
        assertEquals("Select / Batch Move", selectStandard.label)
        assertTrue(selectStandard.enabled)
        assertEquals("Close All in Research", closeAllStandard.label)
        assertTrue(closeAllStandard.destructive)
        assertNull(closeAllStandard.detail)
        assertEquals(TabsSheet.closeAllContentDescription(false), closeAllStandard.contentDescription)
        assertEquals("12", standard.panels.first { it.id == ScopedMenus.OverviewPanelId.HISTORY }.badge)
        assertEquals("3 ON", standard.panels.first { it.id == ScopedMenus.OverviewPanelId.EXTENSIONS }.badge)

        // Private overview omits custom workspace name, uses Batch Close and Close All Private Tabs.
        val privateFiltered = ScopedMenus.overviewMenuModel(
            workspaceName = "Secret Vault",
            isPrivate = true,
            tabCount = 2,
            filterActive = true,
            historyCount = 0,
            extensionCount = 0,
        )
        assertEquals("Private Overview", privateFiltered.headerTitle)
        assertEquals("2 tabs", privateFiltered.countLabel)
        assertEquals(
            "Select / Batch Close",
            privateFiltered.actions.first { it.id == ScopedMenus.OverviewActionId.SELECT_BATCH }.label,
        )
        val closeAllPrivate = privateFiltered.actions.first { it.id == ScopedMenus.OverviewActionId.CLOSE_ALL }
        assertEquals("Close All Private Tabs", closeAllPrivate.label)
        assertTrue(closeAllPrivate.destructive)
        assertTrue(closeAllPrivate.detail!!.contains("hidden by search"))
        assertEquals(TabsSheet.closeAllContentDescription(true), closeAllPrivate.contentDescription)

        // Empty workspace disables Select and Close All.
        val empty = ScopedMenus.overviewMenuModel(
            workspaceName = "Empty",
            isPrivate = false,
            tabCount = 0,
            filterActive = false,
            historyCount = 0,
            extensionCount = 0,
        )
        assertFalse(empty.actions.first { it.id == ScopedMenus.OverviewActionId.SELECT_BATCH }.enabled)
        assertFalse(empty.actions.first { it.id == ScopedMenus.OverviewActionId.CLOSE_ALL }.enabled)
        assertTrue(empty.panels.all { it.enabled })

        // Private workspace with 0 visible tabs but pending RAM holds still enables Close All Private Tabs.
        val emptyPrivateWithHolds = ScopedMenus.overviewMenuModel(
            workspaceName = "Private",
            isPrivate = true,
            tabCount = 0,
            filterActive = false,
            historyCount = 0,
            extensionCount = 0,
            hasPendingPrivateHolds = true,
        )
        assertFalse(emptyPrivateWithHolds.actions.first { it.id == ScopedMenus.OverviewActionId.SELECT_BATCH }.enabled)
        assertTrue(emptyPrivateWithHolds.actions.first { it.id == ScopedMenus.OverviewActionId.CLOSE_ALL }.enabled)

        // Standard empty workspace ignores hasPendingPrivateHolds.
        val emptyStandardWithFlag = ScopedMenus.overviewMenuModel(
            workspaceName = "Standard",
            isPrivate = false,
            tabCount = 0,
            filterActive = false,
            historyCount = 0,
            extensionCount = 0,
            hasPendingPrivateHolds = true,
        )
        assertFalse(emptyStandardWithFlag.actions.first { it.id == ScopedMenus.OverviewActionId.CLOSE_ALL }.enabled)

        // Zero page-only controls or unbacked features in OverviewScopedMenu.
        val overviewLabels = standard.actions.map { it.label } + standard.panels.map { it.label }
        for (forbidden in listOf("Reload", "Pin", "Copy URL", "Move Tab", "Site settings", "Desktop site", "Downloads", "Reader", "Zoom")) {
            assertTrue(
                "OverviewScopedMenu must omit '$forbidden'",
                overviewLabels.none { it.equals(forbidden, ignoreCase = true) || it.contains(forbidden, ignoreCase = true) },
            )
        }
    }

    @Test
    fun shouldDismissSheetDrag_handlesDistanceVelocityAndBounds() {
        // Small slow drag springs back.
        assertFalse(
            ScopedMenus.shouldDismissSheetDrag(
                dragOffsetPx = 60f,
                velocityPxPerSec = 100f,
                sheetHeightPx = 1200f,
                minDismissDistancePx = 240f,
                minDismissVelocityPxPerSec = 1400f,
            ),
        )
        // Drag past distance threshold dismisses even with zero fling velocity.
        assertTrue(
            ScopedMenus.shouldDismissSheetDrag(
                dragOffsetPx = 250f,
                velocityPxPerSec = 0f,
                sheetHeightPx = 1200f,
                minDismissDistancePx = 240f,
                minDismissVelocityPxPerSec = 1400f,
            ),
        )
        // Fast downward fling dismisses even after short drag distance.
        assertTrue(
            ScopedMenus.shouldDismissSheetDrag(
                dragOffsetPx = 30f,
                velocityPxPerSec = 1600f,
                sheetHeightPx = 1200f,
                minDismissDistancePx = 240f,
                minDismissVelocityPxPerSec = 1400f,
            ),
        )
        // Fast fling with zero displacement does not falsely dismiss.
        assertFalse(
            ScopedMenus.shouldDismissSheetDrag(
                dragOffsetPx = 0f,
                velocityPxPerSec = 2000f,
                sheetHeightPx = 1200f,
                minDismissDistancePx = 240f,
                minDismissVelocityPxPerSec = 1400f,
            ),
        )
        // Non-finite inputs never dismiss.
        assertFalse(
            ScopedMenus.shouldDismissSheetDrag(
                dragOffsetPx = Float.NaN,
                velocityPxPerSec = 2000f,
                sheetHeightPx = 1200f,
                minDismissDistancePx = 240f,
                minDismissVelocityPxPerSec = 1400f,
            ),
        )
    }
}
