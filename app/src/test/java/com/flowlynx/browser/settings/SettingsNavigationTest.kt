package com.flowlynx.browser.settings

import com.flowlynx.browser.storage.BrowsingDataPurge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsNavigationTest {

    @Test
    fun popFromCategoryHubs_returnsToRootSettings() {
        val hubs = listOf(
            SettingsRoute.Appearance,
            SettingsRoute.NavigationControls,
            SettingsRoute.SearchAndLinks,
            SettingsRoute.TabsAndWorkspaces,
            SettingsRoute.ClearBrowsingData,
        )
        for (hub in hubs) {
            assertEquals(1, SettingsNavigation.depth(hub))
            assertFalse("Category hub $hub should not be root", SettingsNavigation.isRoot(hub))
            assertEquals("Back from $hub must return to Root", SettingsRoute.Root, SettingsNavigation.pop(hub))
            assertTrue("Root -> $hub is forward", SettingsNavigation.isForward(SettingsRoute.Root, hub))
            assertFalse("$hub -> Root is backward", SettingsNavigation.isForward(hub, SettingsRoute.Root))
        }
    }

    @Test
    fun popFromDetailPages_returnsToOwningCategoryHub() {
        val expectedParents = mapOf(
            SettingsRoute.SideRailPosition to SettingsRoute.NavigationControls,
            SettingsRoute.HandlePosition to SettingsRoute.NavigationControls,
            SettingsRoute.SearchProvider to SettingsRoute.SearchAndLinks,
            SettingsRoute.DesktopSite to SettingsRoute.SearchAndLinks,
            SettingsRoute.ExternalRouting to SettingsRoute.SearchAndLinks,
            SettingsRoute.InboxWorkspace to SettingsRoute.SearchAndLinks,
            SettingsRoute.ResidentPool to SettingsRoute.TabsAndWorkspaces,
        )
        for ((detail, parent) in expectedParents) {
            assertEquals(2, SettingsNavigation.depth(detail))
            assertFalse(SettingsNavigation.isRoot(detail))
            assertEquals(parent, SettingsNavigation.pop(detail))
            assertTrue(SettingsNavigation.isForward(parent, detail))
            assertFalse(SettingsNavigation.isForward(detail, parent))
        }
    }

    @Test
    fun popFromClearConfirm_returnsToClearSelectionFirst() {
        val confirm = SettingsRoute.ClearBrowsingDataConfirm(
            categories = setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA),
            scope = BrowsingDataPurge.Scope.ACTIVE_WORKSPACE,
        )
        assertEquals(2, SettingsNavigation.depth(confirm))
        assertEquals(SettingsRoute.ClearBrowsingData, SettingsNavigation.pop(confirm))
        assertTrue(SettingsNavigation.isForward(SettingsRoute.ClearBrowsingData, confirm))
        assertFalse(SettingsNavigation.isForward(confirm, SettingsRoute.ClearBrowsingData))
    }

    @Test
    fun popFromRoot_returnsNullToCloseSettings() {
        assertEquals(0, SettingsNavigation.depth(SettingsRoute.Root))
        assertTrue(SettingsNavigation.isRoot(SettingsRoute.Root))
        assertNull(SettingsNavigation.pop(SettingsRoute.Root))
    }
}
