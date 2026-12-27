package com.flowlynx.browser.settings

import com.flowlynx.browser.storage.BrowsingDataPurge

/**
 * Pure-JVM navigation model for the Settings surface.
 *
 * Keeps the Candy-inspired Settings category hub and every sub-page inside a
 * single [com.flowlynx.browser.menu.BrowserSurfaceSheet] so navigating deeper
 * and pressing Back smoothly transitions between screens instead of dismissing
 * the entire Settings sheet back to the browser webpage.
 */
sealed interface SettingsRoute {
    data object Root : SettingsRoute

    // Depth-1 category hubs & direct purge flow
    data object Appearance : SettingsRoute
    data object NavigationControls : SettingsRoute
    data object SearchAndLinks : SettingsRoute
    data object TabsAndWorkspaces : SettingsRoute
    data object ClearBrowsingData : SettingsRoute

    // Depth-2 sub-editors & destructive confirmation
    data object SideRailPosition : SettingsRoute
    data object HandlePosition : SettingsRoute
    data object SearchProvider : SettingsRoute
    data object DesktopSite : SettingsRoute
    data object ExternalRouting : SettingsRoute
    data object InboxWorkspace : SettingsRoute
    data object ResidentPool : SettingsRoute
    data class ClearBrowsingDataConfirm(
        val categories: Set<BrowsingDataPurge.Category>,
        val scope: BrowsingDataPurge.Scope,
    ) : SettingsRoute
}

object SettingsNavigation {

    /** Depth in the Settings hierarchy; used to pick forward vs. back transition direction. */
    fun depth(route: SettingsRoute): Int = when (route) {
        SettingsRoute.Root -> 0
        SettingsRoute.Appearance,
        SettingsRoute.NavigationControls,
        SettingsRoute.SearchAndLinks,
        SettingsRoute.TabsAndWorkspaces,
        SettingsRoute.ClearBrowsingData,
        -> 1
        SettingsRoute.SideRailPosition,
        SettingsRoute.HandlePosition,
        SettingsRoute.SearchProvider,
        SettingsRoute.DesktopSite,
        SettingsRoute.ExternalRouting,
        SettingsRoute.InboxWorkspace,
        SettingsRoute.ResidentPool,
        is SettingsRoute.ClearBrowsingDataConfirm,
        -> 2
    }

    /** True when the route is the root Settings hub (Back closes Settings). */
    fun isRoot(route: SettingsRoute): Boolean = route is SettingsRoute.Root

    /**
     * Resolve the parent route when pressing the in-sheet Back arrow or system Back.
     * Returns null when already at [SettingsRoute.Root] (meaning Settings itself should close).
     */
    fun pop(route: SettingsRoute): SettingsRoute? = when (route) {
        SettingsRoute.Root -> null
        SettingsRoute.Appearance,
        SettingsRoute.NavigationControls,
        SettingsRoute.SearchAndLinks,
        SettingsRoute.TabsAndWorkspaces,
        SettingsRoute.ClearBrowsingData,
        -> SettingsRoute.Root
        SettingsRoute.SideRailPosition,
        SettingsRoute.HandlePosition,
        -> SettingsRoute.NavigationControls
        SettingsRoute.SearchProvider,
        SettingsRoute.DesktopSite,
        SettingsRoute.ExternalRouting,
        SettingsRoute.InboxWorkspace,
        -> SettingsRoute.SearchAndLinks
        SettingsRoute.ResidentPool -> SettingsRoute.TabsAndWorkspaces
        is SettingsRoute.ClearBrowsingDataConfirm -> SettingsRoute.ClearBrowsingData
    }

    /** True when transitioning from [from] to [to] moves deeper into Settings. */
    fun isForward(from: SettingsRoute, to: SettingsRoute): Boolean =
        depth(to) >= depth(from)
}
