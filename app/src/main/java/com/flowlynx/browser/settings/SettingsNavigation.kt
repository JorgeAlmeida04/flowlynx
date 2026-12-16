package com.flowlynx.browser.settings

import com.flowlynx.browser.storage.BrowsingDataPurge

/**
 * Pure-JVM navigation model for the Settings surface.
 *
 * Keeps all Settings sub-pages inside a single [com.flowlynx.browser.menu.BrowserSurfaceSheet]
 * so navigating forward and pressing Back smoothly transitions between screens
 * instead of dismissing the entire Settings sheet back to the browser webpage.
 */
sealed interface SettingsRoute {
    data object Root : SettingsRoute
    data object SideRailPosition : SettingsRoute
    data object HandlePosition : SettingsRoute
    data object SearchProvider : SettingsRoute
    data object DesktopSite : SettingsRoute
    data object ExternalRouting : SettingsRoute
    data object InboxWorkspace : SettingsRoute
    data object ResidentPool : SettingsRoute
    data object ClearBrowsingData : SettingsRoute
    data class ClearBrowsingDataConfirm(
        val categories: Set<BrowsingDataPurge.Category>,
        val scope: BrowsingDataPurge.Scope,
    ) : SettingsRoute
}

object SettingsNavigation {

    /** Depth in the Settings hierarchy; used to pick forward vs. back transition direction. */
    fun depth(route: SettingsRoute): Int = when (route) {
        SettingsRoute.Root -> 0
        is SettingsRoute.ClearBrowsingDataConfirm -> 2
        else -> 1
    }

    /** True when the route is the root Settings screen (Back closes Settings). */
    fun isRoot(route: SettingsRoute): Boolean = route is SettingsRoute.Root

    /**
     * Resolve the parent route when pressing the in-sheet Back arrow or system Back.
     * Returns null when already at [SettingsRoute.Root] (meaning Settings itself should close).
     */
    fun pop(route: SettingsRoute): SettingsRoute? = when (route) {
        SettingsRoute.Root -> null
        is SettingsRoute.ClearBrowsingDataConfirm -> SettingsRoute.ClearBrowsingData
        else -> SettingsRoute.Root
    }

    /** True when transitioning from [from] to [to] moves deeper into Settings. */
    fun isForward(from: SettingsRoute, to: SettingsRoute): Boolean =
        depth(to) >= depth(from)
}
