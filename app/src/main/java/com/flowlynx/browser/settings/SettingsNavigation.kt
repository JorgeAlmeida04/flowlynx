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

    // Depth-1 category hubs & direct purge / About flows
    data object Appearance : SettingsRoute
    data object NavigationControls : SettingsRoute
    data object SearchAndLinks : SettingsRoute
    data object MediaAndPlayback : SettingsRoute
    data object TabsAndWorkspaces : SettingsRoute
    data object BackupAndRestore : SettingsRoute
    data object ClearBrowsingData : SettingsRoute
    data class About(
        val expandWhatsNew: Boolean = false,
        val openedFromUpgradePill: Boolean = false,
    ) : SettingsRoute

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
        val closeOpenTabs: Boolean = false,
    ) : SettingsRoute
}

object SettingsNavigation {

    /** Depth in the Settings hierarchy; used to pick forward vs. back transition direction. */
    fun depth(route: SettingsRoute): Int = when (route) {
        SettingsRoute.Root -> 0
        SettingsRoute.Appearance,
        SettingsRoute.NavigationControls,
        SettingsRoute.SearchAndLinks,
        SettingsRoute.MediaAndPlayback,
        SettingsRoute.TabsAndWorkspaces,
        SettingsRoute.BackupAndRestore,
        SettingsRoute.ClearBrowsingData,
        is SettingsRoute.About,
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
     * True when pressing Back should close the Settings sheet directly to the
     * active webpage (Root hub OR About deep-linked from the upgrade pill).
     */
    fun isDirectCloseOnBack(route: SettingsRoute): Boolean =
        route is SettingsRoute.Root ||
            (route is SettingsRoute.About && route.openedFromUpgradePill)

    /**
     * True when Compose `BackHandler` should intercept system Back to step up
     * one level — either to a parent Settings route OR back to the parked 3-dot
     * menu when Settings Root was launched from it (never when deep-linked from
     * the upgrade pill).
     */
    fun shouldInterceptSystemBack(
        route: SettingsRoute,
        returnToPageMenu: Boolean,
    ): Boolean = !isDirectCloseOnBack(route) || (returnToPageMenu && route is SettingsRoute.Root)

    /**
     * Resolve the parent route when pressing the in-sheet Back arrow or system Back.
     * Returns null when Settings itself should close cleanly back to the page.
     */
    fun pop(route: SettingsRoute): SettingsRoute? = when (route) {
        SettingsRoute.Root -> null
        is SettingsRoute.About -> if (route.openedFromUpgradePill) null else SettingsRoute.Root
        SettingsRoute.Appearance,
        SettingsRoute.NavigationControls,
        SettingsRoute.SearchAndLinks,
        SettingsRoute.MediaAndPlayback,
        SettingsRoute.TabsAndWorkspaces,
        SettingsRoute.BackupAndRestore,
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
