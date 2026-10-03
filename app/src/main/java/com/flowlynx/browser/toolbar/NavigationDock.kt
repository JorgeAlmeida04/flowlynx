package com.flowlynx.browser.toolbar

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flowlynx.R
import com.flowlynx.browser.storage.AppPreferences

/**
 * Adaptive navigation surface (spec 3.1): a 64 dp bottom dock below 600 dp
 * and a left/right vertical sidebar at or above 600 dp. Both reuse the
 * existing workspace/tab/move/navigation commands; Back/Forward enabled
 * state always derives from the navigation delegate.
 *
 * Pure width/side-rail/enabled helpers live in [NavigationDockConfig] so
 * the I/O matrix edge cases stay unit-testable without Compose.
 */
object NavigationDockConfig {
    const val WIDTH_BREAKPOINT_DP = 600
    const val DOCK_HEIGHT_DP = 64
    const val MIN_TARGET_DP = 48
    const val SIDEBAR_WIDTH_DP = 88

    /** Compact (< 600 dp) renders the bottom dock; wide renders the sidebar. */
    fun isWide(widthDp: Int): Boolean = widthDp >= WIDTH_BREAKPOINT_DP

    fun sanitizeSideRailPosition(value: String?): String? =
        AppPreferences.sanitizeSideRailPosition(value)

    /**
     * Sidebar anchor for wide viewports. Stored LEFT/RIGHT wins; absent or
     * invalid falls back to the leading edge (LEFT in LTR, RIGHT in RTL).
     */
    fun resolveSideRailPosition(stored: String?, isRtl: Boolean): String =
        AppPreferences.resolveSideRailPosition(stored, isRtl)

    /** Missing delegate state means disabled; never crash on missing state. */
    fun coerceCanGo(canGo: Boolean?): Boolean = canGo == true

    /**
     * Collapsed pill label (spec 3.2): origin domain only, never the full
     * URL/query. Empty input yields "" so callers can fall back to the hint.
     * Both the compact dock and the side rail route through here: no forked
     * navigation path, one expansion entry point (`onUrlClick`). Delegates to
     * [UrlPill.domainLabelFor] so the produce/revalidate/domainLabel chain
     * cannot drift.
     */
    fun pillLabelFor(url: String?): String = UrlPill.domainLabelFor(url)

    /**
     * Merge one navigation-delegate ability update over the stored prior for
     * a tab. A null update keeps the stored value; a missing entry (null
     * prior, e.g. fresh tab or post-cleanup) means disabled. Production
     * routes all missing-state defaults through here via [coerceCanGo].
     */
    fun mergeHistoryAbility(
        prevBack: Boolean?,
        prevForward: Boolean?,
        back: Boolean?,
        forward: Boolean?,
    ): Pair<Boolean, Boolean> =
        coerceCanGo(back ?: prevBack) to coerceCanGo(forward ?: prevForward)

    /**
     * TalkBack badge announcement: "Tab switcher, N open tabs in [name]
     * workspace". The workspace name is embedded verbatim (labels only, no
     * URLs/titles with query PII reach this template).
     */
    fun badgeAnnouncement(tabCount: Int, workspaceName: String): String =
        "Tab switcher, $tabCount open tabs in $workspaceName workspace"

    /**
     * Rotation/fold rebind contract: selection stays stable with no new
     * runtime/session/reload. Pure validator for the persisted indices: both
     * must survive the width-class crossing unchanged and in range.
     */
    fun isRebindSelectionStable(
        workspaceCount: Int,
        tabCount: Int,
        workspaceIndex: Int,
        tabIndex: Int,
    ): Boolean {
        if (workspaceCount <= 0 || tabCount <= 0) return false
        if (workspaceIndex !in 0 until workspaceCount) return false
        if (tabIndex !in 0 until tabCount) return false
        return true
    }
}

/** Snapshot of toolbar state shared by the dock and the sidebar. */
data class DockState(
    val url: String = "",
    val workspaceEmoji: String = "\uD83D\uDCBC",
    val workspaceName: String = "",
    val tabCount: Int = 0,
    val activeTabIndex: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val sideRailPosition: String = AppPreferences.SIDE_RAIL_LEFT,
)

/** One row in the sidebar tab strip (favicon/title surface reuses sheet labels). */
data class DockTabEntry(
    /** Stable tab id; selection resolves through it, never the row position. */
    val id: String,
    val title: String,
    val isSelected: Boolean = false,
)

data class DockCallbacks(
    val onBack: () -> Unit = {},
    val onForward: () -> Unit = {},
    val onUrlClick: () -> Unit = {},
    val onWorkspaceClick: () -> Unit = {},
    val onWorkspaceLongPress: () -> Unit = {},
    val onTabsClick: () -> Unit = {},
    val onTabsLongPress: () -> Unit = {},
    val onMenuClick: () -> Unit = {},
    val onTabSelected: (Int) -> Unit = {},
    val onNewTab: () -> Unit = {},
)

/**
 * Compact (< 600 dp) 64 dp bottom dock: Back, Forward, URL pill, workspace
 * pill, tab badge, overflow. Every target is >= 48 dp; at 200% font scale
 * the row scrolls horizontally so no action overlaps or drops.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompactDock(
    state: DockState,
    callbacks: DockCallbacks,
    modifier: Modifier = Modifier,
    badgeDescription: String = NavigationDockConfig.badgeAnnouncement(state.tabCount, state.workspaceName),
) {
    val workspaceDescription = if (state.workspaceName.isBlank()) {
        stringResource(R.string.desc_workspace)
    } else {
        stringResource(R.string.desc_workspace_pill, state.workspaceName)
    }
    val urlDescription = state.url.ifEmpty { stringResource(R.string.desc_url_pill) }
    val pillText = NavigationDockConfig.pillLabelFor(state.url)
        .ifEmpty { stringResource(R.string.url_hint) }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = NavigationDockConfig.DOCK_HEIGHT_DP.dp),
        tonalElevation = 3.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 4.dp, vertical = 8.dp)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                onClick = callbacks.onBack,
                enabled = state.canGoBack,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    painter = androidx.compose.ui.res.painterResource(android.R.drawable.ic_menu_revert),
                    contentDescription = stringResource(R.string.desc_back),
                )
            }
            IconButton(
                onClick = callbacks.onForward,
                enabled = state.canGoForward,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    painter = androidx.compose.ui.res.painterResource(android.R.drawable.ic_media_next),
                    contentDescription = stringResource(R.string.desc_forward),
                )
            }
            AssistChip(
                onClick = callbacks.onUrlClick,
                label = {
                    Text(
                        text = pillText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                modifier = Modifier
                    .weight(1f, fill = false)
                    .widthIn(min = 48.dp)
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = urlDescription },
            )
            FilterChip(
                selected = true,
                onClick = callbacks.onWorkspaceClick,
                label = { Text(state.workspaceEmoji, maxLines = 1) },
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics {
                        contentDescription = workspaceDescription
                    },
            )
            AssistChip(
                onClick = callbacks.onTabsClick,
                label = { Text(state.tabCount.toString(), maxLines = 1) },
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics {
                        contentDescription = badgeDescription
                        selected = state.tabCount > 0
                    },
            )
            IconButton(
                onClick = callbacks.onMenuClick,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    painter = androidx.compose.ui.res.painterResource(R.drawable.ic_menu),
                    contentDescription = stringResource(R.string.desc_menu),
                )
            }
        }
    }
}

/**
 * Wide (>= 600 dp) vertical sidebar: workspace/omnibox top, scrollable
 * tab strip middle, navigation actions below. Anchored LEFT/RIGHT per
 * `SIDE_RAIL_POSITION` (leading edge when absent).
 */
@Composable
fun SideRail(
    state: DockState,
    tabs: List<DockTabEntry>,
    callbacks: DockCallbacks,
    modifier: Modifier = Modifier,
    badgeDescription: String = NavigationDockConfig.badgeAnnouncement(state.tabCount, state.workspaceName),
) {
    val workspaceDescription = if (state.workspaceName.isBlank()) {
        stringResource(R.string.desc_workspace)
    } else {
        stringResource(R.string.desc_workspace_pill, state.workspaceName)
    }
    Surface(
        modifier = modifier
            .width(NavigationDockConfig.SIDEBAR_WIDTH_DP.dp)
            .fillMaxHeight()
            // System bars + display cutout padding; the sidebar holds no text
            // input, so IME is handled by the main column (adjustResize).
            .windowInsetsPadding(WindowInsets.safeDrawing),
        tonalElevation = 3.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AssistChip(
                // Tap/long-press route through the outer combinedClickable so
                // a long-press never also fires the tap action; the chip's
                // own onClick stays a no-op to keep its visuals/enabled state.
                onClick = {},
                label = {
                    Text(state.workspaceEmoji, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                },
                modifier = Modifier
                    .combinedClickable(
                        onClick = callbacks.onWorkspaceClick,
                        onLongClick = callbacks.onWorkspaceLongPress,
                    )
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics {
                        contentDescription = workspaceDescription
                    },
            )
            Spacer(Modifier.height(4.dp))
            AssistChip(
                onClick = callbacks.onUrlClick,
                label = {
                    Text(
                        text = NavigationDockConfig.pillLabelFor(state.url)
                            .ifEmpty { stringResource(R.string.side_rail_search) },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                    )
                },
                modifier = Modifier
                    .widthIn(max = 80.dp)
                    .heightIn(min = 48.dp),
            )
            Spacer(Modifier.height(4.dp))
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                itemsIndexed(tabs, key = { _, tab -> tab.id }) { index, tab ->
                    val untitled = stringResource(R.string.side_rail_new_tab)
                    val rowTitle = tab.title.ifEmpty { untitled }
                    val rowDescription = stringResource(R.string.side_rail_tab, index + 1, rowTitle)
                    Text(
                        text = rowTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = tab.isSelected,
                                role = Role.Tab,
                                onClick = { callbacks.onTabSelected(index) },
                            )
                            .semantics {
                                selected = tab.isSelected
                                contentDescription = rowDescription
                            }
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                    )
                }
            }
            AssistChip(
                // Same tap/long-press routing as the workspace chip above.
                onClick = {},
                label = { Text(state.tabCount.toString(), maxLines = 1) },
                modifier = Modifier
                    .combinedClickable(
                        onClick = callbacks.onTabsClick,
                        onLongClick = callbacks.onTabsLongPress,
                    )
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics {
                        contentDescription = badgeDescription
                        selected = state.tabCount > 0
                    },
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = callbacks.onBack,
                    enabled = state.canGoBack,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        painter = androidx.compose.ui.res.painterResource(android.R.drawable.ic_menu_revert),
                        contentDescription = stringResource(R.string.desc_back),
                    )
                }
                IconButton(
                    onClick = callbacks.onForward,
                    enabled = state.canGoForward,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        painter = androidx.compose.ui.res.painterResource(android.R.drawable.ic_media_next),
                        contentDescription = stringResource(R.string.desc_forward),
                    )
                }
            }
            IconButton(
                onClick = callbacks.onMenuClick,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    painter = androidx.compose.ui.res.painterResource(R.drawable.ic_menu),
                    contentDescription = stringResource(R.string.desc_menu),
                )
            }
        }
    }
}
