package com.flowlynx.browser.toolbar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowlynx.R
import com.flowlynx.browser.ime.PrivateKeyboardGuard
import com.flowlynx.browser.storage.SafeNavigationUrl
import com.flowlynx.ui.theme.FlowlynxIcons
import com.flowlynx.ui.theme.FlowlynxMonoStyle
import com.flowlynx.ui.theme.LocalFlowlynxRadii
import kotlin.math.roundToInt

/** Stable Compose test tags for the PR 2 docked Zen Sidebar and ghost-guide divider. */
object ZenSidebarTestTags {
    const val ROOT = "zen-sidebar-root"
    const val BTN_COLLAPSE = "zen-btn-collapse"
    const val BTN_BACK = "zen-btn-back"
    const val BTN_FORWARD = "zen-btn-forward"
    const val BTN_RELOAD = "zen-btn-reload"
    const val BTN_MENU = "zen-btn-menu"
    const val URL_CAPSULE = "zen-url-capsule"
    const val CENTERED_SEARCH_OVERLAY = "zen-centered-search-overlay"
    const val URL_INPUT = "zen-url-input"
    const val BTN_URL_CLOSE = "zen-btn-url-close"
    const val BTN_URL_COPY = "zen-btn-url-copy"
    const val PINS_SECTION = "zen-pins-section"
    const val TAB_LIST = "zen-tab-list"
    const val BTN_NEW_TAB = "zen-btn-new-tab"
    const val WORKSPACE_STRIP = "zen-workspace-strip"
    const val BTN_WORKSPACES = "zen-btn-workspaces"
    const val BTN_EXTENSIONS = "zen-btn-extensions"
    const val BTN_SWAP_SIDE = "zen-btn-swap-side"
    const val RESIZE_HANDLE = "zen-resize-handle"
    const val GHOST_GUIDE = "zen-ghost-guide"
    const val GHOST_BADGE = "zen-ghost-badge"
    fun tabRow(tabId: String) = "zen-tab-row-$tabId"
    fun tabClose(tabId: String) = "zen-tab-close-$tabId"
    fun workspaceChip(workspaceId: String) = "zen-workspace-chip-$workspaceId"
}

data class ZenSidebarTabItem(
    val id: String,
    val fullIndex: Int,
    val title: String,
    val domain: String,
    val isSelected: Boolean,
    val isPinned: Boolean,
    val isCrashed: Boolean,
    val isOffline: Boolean,
    val splitPaneNumber: Int? = null,
)

data class ZenSidebarWorkspaceItem(
    val id: String,
    val index: Int,
    val name: String,
    val emoji: String,
    val isPrivate: Boolean,
    val isSelected: Boolean,
    val tabCount: Int,
)

data class ZenSidebarPinItem(
    val tabId: String,
    val label: String,
)

data class ZenSidebarUiState(
    val dockRight: Boolean = false,
    val widthDp: Float = ZenSidebarPolicy.DEFAULT_SIDEBAR_WIDTH_DP,
    val viewportWidthPx: Float = 0f,
    val url: String = "",
    val engineSecure: Boolean? = null,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val canReload: Boolean = false,
    val isPrivate: Boolean = false,
    val activeWorkspaceName: String = "",
    val activeWorkspaceEmoji: String = "",
    val tabs: List<ZenSidebarTabItem> = emptyList(),
    val sharedPins: List<ZenSidebarPinItem> = emptyList(),
    val workspaces: List<ZenSidebarWorkspaceItem> = emptyList(),
    val extensionCount: Int = 0,
    val startupReady: Boolean = true,
    val urlEditorExpanded: Boolean = false,
    val urlFocusNonce: Long = 0L,
    val canAddSplitPane: Boolean = false,
    val activeSplitCount: Int = 0,
)

data class ZenSidebarCallbacks(
    val onCollapseToPill: () -> Unit = {},
    val onBackClick: () -> Unit = {},
    val onBackLongPress: () -> Unit = {},
    val onForwardClick: () -> Unit = {},
    val onForwardLongPress: () -> Unit = {},
    val onReloadClick: () -> Unit = {},
    val onMenuClick: () -> Unit = {},
    val onSecurityClick: () -> Unit = {},
    val onUrlEditorExpandedChanged: (Boolean) -> Unit = {},
    val onUrlSubmit: (String) -> Unit = {},
    val onCopyUrlClick: () -> Unit = {},
    val onSelectTab: (Int) -> Unit = {},
    val onCloseTab: (Int) -> Unit = {},
    val onTabContextMenu: (ZenSidebarTabItem, Float?, Float?) -> Unit = { _, _, _ -> },
    val onNewTab: () -> Unit = {},
    val onOpenSplitView: () -> Unit = {},
    val onOpenSharedPin: (String) -> Unit = {},
    val onSelectWorkspace: (Int) -> Unit = {},
    val onOpenWorkspaceManager: () -> Unit = {},
    val onOpenExtensions: () -> Unit = {},
    val onSwapSide: () -> Unit = {},
    val onGhostDragUpdate: (ZenSidebarPolicy.GhostDragPreview?) -> Unit = {},
    val onGhostDragCommit: (ZenSidebarPolicy.GhostCommitResult) -> Unit = {},
    val onResetWidth: () -> Unit = {},
)

/**
 * Big-screen docked, page-pushing Zen Browser command deck.
 *
 * Reads live state from Flowlynx's single workspace/tab coordinator (zero
 * forked tab manager), docks symmetrically on whichever edge the vertical
 * pill was parked on, and resizes via a translucent ghost-guide drag line
 * that commits once on release without live-reflowing GeckoView.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun ZenSidebar(
    state: ZenSidebarUiState,
    callbacks: ZenSidebarCallbacks,
    modifier: Modifier = Modifier,
) {
    val radii = LocalFlowlynxRadii.current
    val density = LocalDensity.current

    val actionsEnabled = state.startupReady
    val domainText = UrlPill.domainLabelFor(state.url).ifEmpty { stringResource(R.string.url_hint) }
    val lockState = UrlPill.lockStateFor(state.url, state.engineSecure)
    val hasSafeUrl = SafeNavigationUrl.produce(state.url) != null

    val safeEdges = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(
        WindowInsetsSides.Top + WindowInsetsSides.Bottom +
            if (state.dockRight) WindowInsetsSides.Right else WindowInsetsSides.Left,
    )

    val liveState = rememberUpdatedState(state)
    val liveCallbacks = rememberUpdatedState(callbacks)
    var isDraggingHandle by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag(ZenSidebarTestTags.ROOT),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(safeEdges)
                    .padding(
                        start = if (state.dockRight) 14.dp else 10.dp,
                        end = if (state.dockRight) 10.dp else 14.dp,
                        top = 8.dp,
                        bottom = 8.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 1. Top Command Strip: Collapse-to-pill, Back, Forward, Reload, Menu
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val collapseDesc = stringResource(R.string.zen_sidebar_collapse_desc)
                    ZenTopIconButton(
                        tag = ZenSidebarTestTags.BTN_COLLAPSE,
                        contentDescription = collapseDesc,
                        enabled = actionsEnabled,
                        highlighted = true,
                        onClick = callbacks.onCollapseToPill,
                    ) {
                        Icon(
                            imageVector = if (state.dockRight) {
                                FlowlynxIcons.ArrowForward
                            } else {
                                FlowlynxIcons.ArrowBack
                            },
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        ZenHistoryIconButton(
                            tag = ZenSidebarTestTags.BTN_BACK,
                            contentDescription = stringResource(R.string.tooltip_back_history),
                            canGo = state.canGoBack,
                            enabled = actionsEnabled,
                            onClick = callbacks.onBackClick,
                            onLongPress = callbacks.onBackLongPress,
                        ) {
                            Icon(
                                imageVector = FlowlynxIcons.ArrowBack,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        ZenHistoryIconButton(
                            tag = ZenSidebarTestTags.BTN_FORWARD,
                            contentDescription = stringResource(R.string.tooltip_forward_history),
                            canGo = state.canGoForward,
                            enabled = actionsEnabled,
                            onClick = callbacks.onForwardClick,
                            onLongPress = callbacks.onForwardLongPress,
                        ) {
                            Icon(
                                imageVector = FlowlynxIcons.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        ZenTopIconButton(
                            tag = ZenSidebarTestTags.BTN_RELOAD,
                            contentDescription = stringResource(R.string.zen_sidebar_reload_desc),
                            enabled = actionsEnabled && state.canReload,
                            dimmed = !state.canReload,
                            onClick = callbacks.onReloadClick,
                        ) {
                            Icon(
                                imageVector = FlowlynxIcons.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        ZenTopIconButton(
                            tag = ZenSidebarTestTags.BTN_MENU,
                            contentDescription = stringResource(R.string.desc_menu),
                            enabled = actionsEnabled,
                            onClick = callbacks.onMenuClick,
                        ) {
                            Icon(
                                imageVector = FlowlynxIcons.MoreVert,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                // 2. URL Trigger Capsule — tapping opens the centered Zen command search bar
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 42.dp)
                        .testTag(ZenSidebarTestTags.URL_CAPSULE),
                    shape = RoundedCornerShape(14.dp),
                    color = if (state.urlEditorExpanded) {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    border = BorderStroke(
                        width = if (state.urlEditorExpanded) 2.dp else 1.dp,
                        color = if (state.urlEditorExpanded) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                enabled = actionsEnabled,
                                role = Role.Button,
                                onClick = { callbacks.onUrlEditorExpandedChanged(!state.urlEditorExpanded) },
                            )
                            .padding(start = 8.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                            val emptySearchPrompt = stringResource(R.string.url_hint)
                            val isEmptySearchIcon = !state.isPrivate && state.url.isBlank()
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .clickable(
                                        enabled = actionsEnabled,
                                        role = Role.Button,
                                        onClick = {
                                            if (isEmptySearchIcon) {
                                                callbacks.onUrlEditorExpandedChanged(true)
                                            } else {
                                                callbacks.onSecurityClick()
                                            }
                                        },
                                    )
                                    .semantics {
                                        contentDescription = if (isEmptySearchIcon) {
                                            emptySearchPrompt
                                        } else {
                                            when (lockState) {
                                                UrlPill.LockState.SECURE -> "Secure connection"
                                                UrlPill.LockState.NOT_SECURE -> "Not secure connection"
                                                UrlPill.LockState.NONE -> "Site information"
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = when {
                                        state.isPrivate -> FlowlynxIcons.ShieldLock
                                        state.url.isBlank() -> FlowlynxIcons.Search
                                        lockState == UrlPill.LockState.SECURE -> FlowlynxIcons.Lock
                                        else -> FlowlynxIcons.Language
                                    },
                                    contentDescription = null,
                                    tint = when {
                                        state.isPrivate || lockState == UrlPill.LockState.SECURE || state.url.isBlank() ->
                                            MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.error
                                    },
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                            Text(
                                text = domainText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (state.url.isBlank()) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (hasSafeUrl) {
                                Box(
                                    modifier = Modifier
                                        .testTag(ZenSidebarTestTags.BTN_URL_COPY)
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .clickable(
                                            enabled = actionsEnabled,
                                            role = Role.Button,
                                            onClick = callbacks.onCopyUrlClick,
                                        )
                                        .semantics { contentDescription = "Copy URL" },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = FlowlynxIcons.ContentCopy,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }
                }

                // 3. Shared Pins (standard workspaces only)
                if (!state.isPrivate && state.sharedPins.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(ZenSidebarTestTags.PINS_SECTION),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.zen_sidebar_pins_label),
                            style = MaterialTheme.typography.labelSmall.copy(
                                letterSpacing = 0.8.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (pin in state.sharedPins.take(8)) {
                                Surface(
                                    onClick = { callbacks.onOpenSharedPin(pin.tabId) },
                                    enabled = actionsEnabled,
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Icon(
                                            imageVector = FlowlynxIcons.PushPin,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(13.dp),
                                        )
                                        Text(
                                            text = pin.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    thickness = 1.dp,
                )

                // 4. Live Tab List + New Tab button
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (state.isPrivate) {
                                stringResource(R.string.zen_sidebar_private_tabs_label)
                            } else {
                                state.activeWorkspaceName.ifBlank { stringResource(R.string.zen_sidebar_tabs_label) }
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            Text(
                                text = state.tabs.size.toString(),
                                style = FlowlynxMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (state.canAddSplitPane) {
                        Surface(
                            onClick = callbacks.onOpenSplitView,
                            enabled = actionsEnabled,
                            shape = CircleShape,
                            color = if (state.activeSplitCount >= 2) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            contentColor = if (state.activeSplitCount >= 2) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = FlowlynxIcons.DesktopWindows,
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = if (state.activeSplitCount >= 2) {
                                        "${state.activeSplitCount}x"
                                    } else {
                                        stringResource(R.string.split_pane_badge)
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                )
                            }
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag(ZenSidebarTestTags.TAB_LIST),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                ) {
                    items(state.tabs, key = { it.id }) { tab ->
                        ZenSidebarTabRow(
                            tab = tab,
                            enabled = actionsEnabled,
                            cornerRadius = (radii.card / 2f).coerceAtLeast(12.dp),
                            onSelect = { callbacks.onSelectTab(tab.fullIndex) },
                            onClose = { callbacks.onCloseTab(tab.fullIndex) },
                            onContextMenu = { anchorX, anchorY ->
                                callbacks.onTabContextMenu(tab, anchorX, anchorY)
                            },
                        )
                    }
                    item(key = "zen-new-tab-footer") {
                        Surface(
                            onClick = callbacks.onNewTab,
                            enabled = actionsEnabled,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .heightIn(min = 40.dp)
                                .testTag(ZenSidebarTestTags.BTN_NEW_TAB),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f),
                            ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = FlowlynxIcons.Add,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = stringResource(R.string.side_rail_new_tab),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    thickness = 1.dp,
                )

                // 5. Bottom Anchor: Workspace Switcher + Extensions + Swap Edge
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .testTag(ZenSidebarTestTags.WORKSPACE_STRIP),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (ws in state.workspaces) {
                        val selected = ws.isSelected
                        Surface(
                            onClick = { callbacks.onSelectWorkspace(ws.index) },
                            enabled = actionsEnabled,
                            modifier = Modifier
                                .heightIn(min = 34.dp)
                                .testTag(ZenSidebarTestTags.workspaceChip(ws.id))
                                .semantics { this.selected = selected },
                            shape = CircleShape,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            contentColor = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            border = if (selected) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                            } else {
                                null
                            },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                com.flowlynx.ui.theme.WorkspaceGlyph(
                                    token = ws.emoji,
                                    isPrivate = ws.isPrivate,
                                    size = 15.dp,
                                    contentDescription = ws.name,
                                )
                                if (selected) {
                                    Text(
                                        text = ws.name,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Surface(
                        onClick = callbacks.onOpenWorkspaceManager,
                        enabled = actionsEnabled,
                        modifier = Modifier
                            .heightIn(min = 34.dp)
                            .testTag(ZenSidebarTestTags.BTN_WORKSPACES),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = FlowlynxIcons.FolderOpen,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = stringResource(R.string.zen_sidebar_workspaces_button),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Surface(
                            onClick = callbacks.onSwapSide,
                            enabled = actionsEnabled,
                            modifier = Modifier
                                .size(34.dp)
                                .testTag(ZenSidebarTestTags.BTN_SWAP_SIDE)
                                .semantics {
                                    contentDescription = if (state.dockRight) {
                                        "Dock sidebar on left"
                                    } else {
                                        "Dock sidebar on right"
                                    }
                                },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = FlowlynxIcons.SwapHoriz,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }

                        Surface(
                            onClick = callbacks.onOpenExtensions,
                            enabled = actionsEnabled,
                            modifier = Modifier
                                .heightIn(min = 34.dp)
                                .testTag(ZenSidebarTestTags.BTN_EXTENSIONS)
                                .semantics { contentDescription = "Extensions" },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = FlowlynxIcons.Extension,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                if (state.extensionCount > 0) {
                                    Text(
                                        text = state.extensionCount.toString(),
                                        style = FlowlynxMonoStyle.copy(
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Inner-edge hairline divider + Ghost-Guide Resize Handle (drag to resize / collapse, double-tap to reset)
        val handleAlignment = if (state.dockRight) Alignment.CenterStart else Alignment.CenterEnd
        val borderAlignment = if (state.dockRight) Alignment.CenterStart else Alignment.CenterEnd
        Box(
            modifier = Modifier
                .align(borderAlignment)
                .fillMaxHeight()
                .width(1.dp)
                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)),
        )
        Box(
            modifier = Modifier
                .align(handleAlignment)
                .fillMaxHeight()
                .width(ZenSidebarPolicy.RESIZE_HANDLE_WIDTH_DP.dp)
                .testTag(ZenSidebarTestTags.RESIZE_HANDLE)
                .semantics {
                    contentDescription = "Resize sidebar. Drag to adjust width, or double tap to reset."
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            liveCallbacks.value.onResetWidth()
                        },
                    )
                }
                .pointerInput(density.density) {
                    var startWidthDp = ZenSidebarPolicy.DEFAULT_SIDEBAR_WIDTH_DP
                    var accumDxPx = 0f
                    var lastPreview: ZenSidebarPolicy.GhostDragPreview? = null
                    detectHorizontalDragGestures(
                        onDragStart = {
                            isDraggingHandle = true
                            startWidthDp = liveState.value.widthDp
                            accumDxPx = 0f
                            val preview = ZenSidebarPolicy.resolveGhostDrag(
                                startWidthDp = startWidthDp,
                                dragDeltaXPx = 0f,
                                dockRight = liveState.value.dockRight,
                                viewportWidthPx = liveState.value.viewportWidthPx,
                                density = density.density,
                            )
                            lastPreview = preview
                            liveCallbacks.value.onGhostDragUpdate(preview)
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            accumDxPx += dragAmount
                            val preview = ZenSidebarPolicy.resolveGhostDrag(
                                startWidthDp = startWidthDp,
                                dragDeltaXPx = accumDxPx,
                                dockRight = liveState.value.dockRight,
                                viewportWidthPx = liveState.value.viewportWidthPx,
                                density = density.density,
                            )
                            lastPreview = preview
                            liveCallbacks.value.onGhostDragUpdate(preview)
                        },
                        onDragEnd = {
                            isDraggingHandle = false
                            val preview = lastPreview
                            lastPreview = null
                            liveCallbacks.value.onGhostDragUpdate(null)
                            if (preview != null) {
                                val viewportDp = (liveState.value.viewportWidthPx / density.density)
                                    .coerceAtLeast(ZenSidebarPolicy.MIN_SIDEBAR_WIDTH_DP + ZenSidebarPolicy.MIN_CONTENT_WIDTH_DP)
                                liveCallbacks.value.onGhostDragCommit(
                                    ZenSidebarPolicy.resolveGhostCommit(
                                        preview = preview,
                                        cancelled = false,
                                        startWidthDp = startWidthDp,
                                        viewportWidthDp = viewportDp,
                                    ),
                                )
                            }
                        },
                        onDragCancel = {
                            isDraggingHandle = false
                            val preview = lastPreview
                            lastPreview = null
                            liveCallbacks.value.onGhostDragUpdate(null)
                            if (preview != null) {
                                val viewportDp = (liveState.value.viewportWidthPx / density.density)
                                    .coerceAtLeast(ZenSidebarPolicy.MIN_SIDEBAR_WIDTH_DP + ZenSidebarPolicy.MIN_CONTENT_WIDTH_DP)
                                liveCallbacks.value.onGhostDragCommit(
                                    ZenSidebarPolicy.resolveGhostCommit(
                                        preview = preview,
                                        cancelled = true,
                                        startWidthDp = startWidthDp,
                                        viewportWidthDp = viewportDp,
                                    ),
                                )
                            }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .width(if (isDraggingHandle) 4.dp else 3.dp)
                    .height(if (isDraggingHandle) 48.dp else 36.dp)
                    .clip(CircleShape)
                    .background(
                        if (isDraggingHandle) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                        },
                    ),
            )
        }
    }
}

/**
 * Centered floating writable command/search bar used whenever the docked Zen Sidebar
 * opens address/search input (across both Start Page and live webpages). Strictly
 * RAM-only volatile draft with [PrivateKeyboardGuard] and clear-then-close X behavior.
 */
@Composable
fun ZenCenteredSearchOverlay(
    visible: Boolean,
    initialUrl: String,
    isPrivate: Boolean,
    focusNonce: Long,
    startupReady: Boolean,
    sidebarDockRight: Boolean = false,
    sidebarWidthDp: Float = 0f,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!visible) return
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val editorFocus = remember { FocusRequester() }
    val backdropInteraction = remember { MutableInteractionSource() }
    val cardInteraction = remember { MutableInteractionSource() }

    // Strictly RAM-only volatile draft (never rememberSaveable).
    var editorValue by remember(visible, focusNonce) {
        mutableStateOf(TextFieldValue(initialUrl, TextRange(0, initialUrl.length)))
    }
    LaunchedEffect(visible, focusNonce) {
        if (visible) {
            editorValue = TextFieldValue(initialUrl, TextRange(0, initialUrl.length))
            runCatching { editorFocus.requestFocus() }
            keyboardController?.show()
        }
    }

    fun closeOverlay() {
        keyboardController?.hide()
        runCatching { focusManager.clearFocus(force = true) }
        onDismiss()
    }

    fun submitDraft() {
        val raw = editorValue.text
        when (UrlPill.classifySubmit(raw)) {
            is UrlPill.SubmitDecision.NoopCollapse -> closeOverlay()
            is UrlPill.SubmitDecision.Navigate -> {
                onSubmit(raw)
                closeOverlay()
            }
            is UrlPill.SubmitDecision.RouterError -> {
                onSubmit(raw)
            }
        }
    }

    val safeSidebarReserveDp = sidebarWidthDp.coerceAtLeast(0f).dp
    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag(ZenSidebarTestTags.CENTERED_SEARCH_OVERLAY)
            .background(Color.Black.copy(alpha = 0.48f))
            .clickable(
                interactionSource = backdropInteraction,
                indication = null,
                onClick = { closeOverlay() },
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding()
            .padding(
                start = if (!sidebarDockRight) safeSidebarReserveDp + 24.dp else 24.dp,
                end = if (sidebarDockRight) safeSidebarReserveDp + 24.dp else 24.dp,
                top = 24.dp,
                bottom = 24.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .heightIn(min = 58.dp)
                .clickable(
                    interactionSource = cardInteraction,
                    indication = null,
                    onClick = {},
                )
                .onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.type == KeyEventType.KeyUp && keyEvent.key == Key.Escape) {
                        closeOverlay()
                        true
                    } else {
                        false
                    }
                },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
            shadowElevation = 12.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = if (isPrivate) FlowlynxIcons.ShieldLock else FlowlynxIcons.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                PrivateKeyboardGuard(enabled = isPrivate) {
                    BasicTextField(
                        value = editorValue,
                        onValueChange = { editorValue = it },
                        enabled = startupReady,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go,
                            autoCorrectEnabled = false,
                        ),
                        keyboardActions = KeyboardActions(
                            onGo = { submitDraft() },
                            onSearch = { submitDraft() },
                            onDone = { submitDraft() },
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag(ZenSidebarTestTags.URL_INPUT)
                            .focusRequester(editorFocus),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (editorValue.text.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.url_hint),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                inner()
                            }
                        },
                    )
                }
                val isClearAction = UrlPill.resolveEditorCloseAction(editorValue.text) ==
                    UrlPill.EditorCloseAction.CLEAR_TEXT
                val clearOrCloseDesc = stringResource(
                    if (isClearAction) R.string.desc_clear_url_editor else R.string.desc_close_url_editor,
                )
                Box(
                    modifier = Modifier
                        .testTag(ZenSidebarTestTags.BTN_URL_CLOSE)
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable(
                            enabled = startupReady,
                            role = Role.Button,
                            onClick = {
                                when (UrlPill.resolveEditorCloseAction(editorValue.text)) {
                                    UrlPill.EditorCloseAction.CLEAR_TEXT -> {
                                        editorValue = TextFieldValue("")
                                        runCatching { editorFocus.requestFocus() }
                                        keyboardController?.show()
                                    }
                                    UrlPill.EditorCloseAction.DISMISS_EDITOR -> closeOverlay()
                                }
                            },
                        )
                        .semantics { contentDescription = clearOrCloseDesc },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = FlowlynxIcons.Close,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/**
 * Full-window translucent ghost-guide overlay shown ONLY during a sidebar
 * divider drag. Renders a crisp vertical guide line and width/collapse pill
 * without triggering any layout pass or reflow on GeckoView.
 */
@Composable
fun ZenGhostGuideOverlay(
    preview: ZenSidebarPolicy.GhostDragPreview?,
    modifier: Modifier = Modifier,
) {
    if (preview == null) return
    val density = LocalDensity.current
    val lineColor = if (preview.willCollapse) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    val lineWidthPx = with(density) { ZenSidebarPolicy.GHOST_LINE_WIDTH_DP.dp.toPx() }
    val guideLeftPx = (preview.guideXPx - lineWidthPx / 2f).roundToInt()

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag(ZenSidebarTestTags.GHOST_GUIDE),
    ) {
        // Subtle translucent vertical guide line
        Box(
            modifier = Modifier
                .offset { IntOffset(guideLeftPx, 0) }
                .width(ZenSidebarPolicy.GHOST_LINE_WIDTH_DP.dp)
                .fillMaxHeight()
                .background(lineColor.copy(alpha = 0.88f)),
        )

        // Floating width / collapse hint pill beside the guide line
        val badgeText = if (preview.willCollapse) {
            stringResource(R.string.zen_sidebar_release_to_collapse)
        } else {
            "${preview.previewWidthDp.roundToInt()} dp"
        }
        val badgeOffsetPx = with(density) {
            val margin = 14.dp.toPx()
            val approxBadgeW = 132.dp.toPx()
            if (preview.dockRight) {
                (preview.guideXPx - margin - approxBadgeW).coerceAtLeast(12.dp.toPx()).roundToInt()
            } else {
                (preview.guideXPx + margin).roundToInt()
            }
        }
        Surface(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset { IntOffset(badgeOffsetPx, 0) }
                .testTag(ZenSidebarTestTags.GHOST_BADGE),
            shape = CircleShape,
            color = if (preview.willCollapse) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.primaryContainer
            },
            contentColor = if (preview.willCollapse) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onPrimaryContainer
            },
            shadowElevation = 6.dp,
            border = BorderStroke(1.dp, lineColor.copy(alpha = 0.6f)),
        ) {
            Text(
                text = badgeText,
                style = FlowlynxMonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ZenSidebarTabRow(
    tab: ZenSidebarTabItem,
    enabled: Boolean,
    cornerRadius: androidx.compose.ui.unit.Dp,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    onContextMenu: (Float?, Float?) -> Unit,
) {
    val label = tab.title.ifBlank { tab.domain }.ifBlank { stringResource(R.string.side_rail_new_tab) }
    val showSubtitle = tab.domain.isNotBlank() && tab.domain != label
    var rowWindowX by remember { mutableFloatStateOf(0f) }
    var rowWindowY by remember { mutableFloatStateOf(0f) }
    var rowWidthPx by remember { mutableIntStateOf(0) }
    var rowHeightPx by remember { mutableIntStateOf(0) }
    val liveOnContextMenu = rememberUpdatedState(onContextMenu)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 42.dp)
            .onGloballyPositioned { coords ->
                val pos = coords.positionInWindow()
                rowWindowX = pos.x
                rowWindowY = pos.y
                rowWidthPx = coords.size.width
                rowHeightPx = coords.size.height
            }
            .testTag(ZenSidebarTestTags.tabRow(tab.id))
            .semantics { selected = tab.isSelected },
        shape = RoundedCornerShape(cornerRadius),
        color = if (tab.isSelected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        contentColor = if (tab.isSelected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        border = if (tab.isSelected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
        } else {
            null
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(enabled, tab.id) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                            val local = event.changes.firstOrNull()?.position
                            event.changes.forEach { it.consume() }
                            val anchorX = rowWindowX + (local?.x ?: (rowWidthPx * 0.5f))
                            val anchorY = rowWindowY + (local?.y ?: (rowHeightPx * 0.5f))
                            liveOnContextMenu.value(anchorX, anchorY)
                        }
                    }
                }
                .combinedClickable(
                    enabled = enabled,
                    role = Role.Tab,
                    onClick = onSelect,
                    onLongClick = {
                        val anchorX = rowWindowX + rowWidthPx * 0.5f
                        val anchorY = rowWindowY + rowHeightPx.toFloat()
                        liveOnContextMenu.value(anchorX, anchorY)
                    },
                )
                .padding(start = 8.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Leading active accent pill
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(20.dp)
                    .clip(CircleShape)
                    .background(
                        if (tab.isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                    ),
            )

            // Tab glyph / pin / initial badge
            Surface(
                modifier = Modifier.size(22.dp),
                shape = RoundedCornerShape(7.dp),
                color = if (tab.isSelected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    when {
                        tab.isPinned -> Icon(
                            imageVector = FlowlynxIcons.PushPin,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp),
                        )
                        tab.domain.isNotBlank() -> Text(
                            text = com.flowlynx.browser.history.GlobalHistoryPolicy.avatarLetterForHost(tab.domain)
                                ?: tab.domain.first().uppercase(),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (tab.isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        else -> Icon(
                            imageVector = FlowlynxIcons.Language,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = if (tab.isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    tab.splitPaneNumber?.let { paneNum ->
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ) {
                            Text(
                                text = paneNum.toString(),
                                style = FlowlynxMonoStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                if (showSubtitle) {
                    Text(
                        text = tab.domain,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (tab.isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .testTag(ZenSidebarTestTags.tabClose(tab.id))
                    .clickable(
                        enabled = enabled,
                        role = Role.Button,
                        onClick = onClose,
                    )
                    .semantics { contentDescription = "Close $label" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = FlowlynxIcons.Close,
                    contentDescription = null,
                    tint = if (tab.isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                    },
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
private fun ZenTopIconButton(
    tag: String,
    contentDescription: String,
    enabled: Boolean,
    highlighted: Boolean = false,
    dimmed: Boolean = false,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(34.dp)
            .alpha(if (dimmed) NavigationDockConfig.NAV_DISABLED_ALPHA else 1f)
            .testTag(tag)
            .semantics { this.contentDescription = contentDescription },
        shape = CircleShape,
        color = if (highlighted) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        contentColor = if (highlighted) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
    ) {
        Box(contentAlignment = Alignment.Center) {
            icon()
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ZenHistoryIconButton(
    tag: String,
    contentDescription: String,
    canGo: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    icon: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .alpha(if (canGo) 1f else NavigationDockConfig.NAV_DISABLED_ALPHA)
            .testTag(tag)
            .combinedClickable(
                enabled = enabled,
                role = Role.Button,
                onClick = { if (canGo) onClick() },
                onLongClick = onLongPress,
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        icon()
    }
}
