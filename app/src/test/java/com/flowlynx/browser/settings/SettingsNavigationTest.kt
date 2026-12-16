package com.flowlynx.browser.settings

import com.flowlynx.browser.storage.BrowsingDataPurge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsNavigationTest {

    @Test
    fun popFromSubPages_returnsToRootSettingsNotNull() {
        val subPages = listOf(
            SettingsRoute.SideRailPosition,
            SettingsRoute.HandlePosition,
            SettingsRoute.SearchProvider,
            SettingsRoute.DesktopSite,
            SettingsRoute.ExternalRouting,
            SettingsRoute.InboxWorkspace,
            SettingsRoute.ResidentPool,
            SettingsRoute.ClearBrowsingData,
        )
        for (page in subPages) {
            assertFalse("Sub-page $page should not be root", SettingsNavigation.isRoot(page))
            assertEquals("Back from $page must return to Root", SettingsRoute.Root, SettingsNavigation.pop(page))
            assertTrue("Root -> $page is forward", SettingsNavigation.isForward(SettingsRoute.Root, page))
            assertFalse("$page -> Root is backward", SettingsNavigation.isForward(page, SettingsRoute.Root))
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
        assertTrue(SettingsNavigation.isRoot(SettingsRoute.Root))
        assertNull(SettingsNavigation.pop(SettingsRoute.Root))
    }
}
