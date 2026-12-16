package com.flowlynx.browser.menu

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.tabs.OverviewMotion
import com.flowlynx.browser.tabs.TabsSheet
import com.flowlynx.browser.toolbar.SafeChromeOverlay
import com.flowlynx.ui.theme.FlowlynxMonoStyle
import com.flowlynx.ui.theme.Flowlynx_Theme
import com.flowlynx.ui.theme.LocalFlowlynxRadii
import com.flowlynx.ui.theme.PrivateModeBadge
import com.flowlynx.ui.theme.resolveDarkTheme
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Pure-JVM CAP-6 menu models guaranteeing strict separation between the
 * browser bar (`PageScopedMenu`) and Tab Manager header (`OverviewScopedMenu`),
 * with zero unbacked features (no Downloads, Reader Mode, or Story 7.3 Zoom).
 */
object ScopedMenus {
    enum class PageQuickActionId {
        RELOAD,
        PIN,
        COPY_URL,
        PRIVATE,
    }

    enum class PagePanelId {
        HISTORY,
        EXTENSIONS,
        MOVE_TAB,
        SITE_SETTINGS,
        SETTINGS,
    }

    enum class OverviewActionId {
        SELECT_BATCH,
        MANAGE_WORKSPACES,
        CLOSE_ALL,
    }

    enum class OverviewPanelId {
        HISTORY,
        EXTENSIONS,
        SETTINGS,
    }

    data class QuickActionItem(
        val id: PageQuickActionId,
        val label: String,
        val iconGlyph: String,
        val contentDescription: String,
        val enabled: Boolean,
        val active: Boolean = false,
    )

    data class PanelRowItem<T>(
        val id: T,
        val label: String,
        val badge: String? = null,
        val detail: String? = null,
        val enabled: Boolean = true,
        val destructive: Boolean = false,
        val contentDescription: String = label,
    )

    data class PageMenuModel(
        val quickActions: List<QuickActionItem>,
        val panels: List<PanelRowItem<PagePanelId>>,
        val desktopSiteEnabled: Boolean,
        val desktopSiteChecked: Boolean,
    )

    data class OverviewMenuModel(
        val headerTitle: String,
        val countLabel: String,
        val actions: List<PanelRowItem<OverviewActionId>>,
        val panels: List<PanelRowItem<OverviewPanelId>>,
    )

    fun pageMenuModel(
        hasActiveTab: Boolean,
        hasSafeUrl: Boolean,
        isPrivate: Boolean,
        isPinned: Boolean,
        isDesktopSite: Boolean,
        historyCount: Int,
        extensionCount: Int,
        canReload: Boolean = hasActiveTab && hasSafeUrl,
    ): PageMenuModel {
        val safeHistory = historyCount.coerceAtLeast(0)
        val safeExtensions = extensionCount.coerceAtLeast(0)
        val quick = buildList {
            add(
                QuickActionItem(
                    id = PageQuickActionId.RELOAD,
                    label = "Reload",
                    iconGlyph = "↻",
                    contentDescription = "Reload page",
                    enabled = hasActiveTab && canReload,
                ),
            )
            if (!isPrivate) {
                add(
                    QuickActionItem(
                        id = PageQuickActionId.PIN,
                        label = if (isPinned) "Pinned" else "Pin",
                        iconGlyph = "📌",
                        contentDescription = if (isPinned) "Unpin current tab" else "Pin current tab",
                        enabled = hasActiveTab,
                        active = hasActiveTab && isPinned,
                    ),
                )
            }
            add(
                QuickActionItem(
                    id = PageQuickActionId.COPY_URL,
                    label = "Copy URL",
                    iconGlyph = "⧉",
                    contentDescription = "Copy page URL",
                    enabled = hasActiveTab && hasSafeUrl,
                ),
            )
            add(
                QuickActionItem(
                    id = PageQuickActionId.PRIVATE,
                    label = "Private",
                    iconGlyph = "🔒",
                    contentDescription = "New Private tab",
                    enabled = true,
                ),
            )
        }
        val panels = buildList {
            add(
                PanelRowItem(
                    id = PagePanelId.HISTORY,
                    label = "History",
                    badge = safeHistory.takeIf { it > 0 }?.toString(),
                    enabled = hasActiveTab,
                    contentDescription = if (safeHistory > 0) "History, $safeHistory entries" else "History",
                ),
            )
            add(
                PanelRowItem(
                    id = PagePanelId.EXTENSIONS,
                    label = "Extensions",
                    badge = if (safeExtensions > 0) "$safeExtensions ON" else null,
                    enabled = true,
                    contentDescription = if (safeExtensions > 0) "Extensions, $safeExtensions active" else "Extensions",
                ),
            )
            if (!isPrivate) {
                add(
                    PanelRowItem(
                        id = PagePanelId.MOVE_TAB,
                        label = "Move Tab",
                        enabled = hasActiveTab && hasSafeUrl,
                        contentDescription = "Move Tab to Workspace",
                    ),
                )
            }
            add(
                PanelRowItem(
                    id = PagePanelId.SITE_SETTINGS,
                    label = "Site settings",
                    enabled = hasActiveTab && hasSafeUrl,
                    contentDescription = "Site settings",
                ),
            )
            add(
                PanelRowItem(
                    id = PagePanelId.SETTINGS,
                    label = "Settings",
                    enabled = true,
                    contentDescription = "Settings",
                ),
            )
        }
        return PageMenuModel(
            quickActions = quick,
            panels = panels,
            desktopSiteEnabled = hasActiveTab,
            desktopSiteChecked = hasActiveTab && isDesktopSite,
        )
    }

    fun overviewMenuModel(
        workspaceName: String,
        isPrivate: Boolean,
        tabCount: Int,
        filterActive: Boolean,
        historyCount: Int,
        extensionCount: Int,
        hasPendingPrivateHolds: Boolean = false,
    ): OverviewMenuModel {
        val safeCount = tabCount.coerceAtLeast(0)
        val safeHistory = historyCount.coerceAtLeast(0)
        val safeExtensions = extensionCount.coerceAtLeast(0)
        val cleanName = workspaceName.trim().ifEmpty { "Workspace" }
        val headerTitle = if (isPrivate) "Private Overview" else "$cleanName Overview"
        val countLabel = if (safeCount == 1) "1 tab" else "$safeCount tabs"
        val closeAllLabel = if (isPrivate) "Close All Private Tabs" else "Close All in $cleanName"
        val filterDisclosure = if (filterActive && safeCount > 0) {
            "All $countLabel in this workspace, including tabs hidden by search"
        } else {
            null
        }
        val actions = listOf(
            PanelRowItem(
                id = OverviewActionId.SELECT_BATCH,
                label = if (isPrivate) "Select / Batch Close" else "Select / Batch Move",
                enabled = safeCount > 0,
            ),
            PanelRowItem(
                id = OverviewActionId.MANAGE_WORKSPACES,
                label = "Manage workspaces",
                enabled = true,
            ),
            PanelRowItem(
                id = OverviewActionId.CLOSE_ALL,
                label = closeAllLabel,
                detail = filterDisclosure,
                enabled = safeCount > 0 || (isPrivate && hasPendingPrivateHolds),
                destructive = true,
                contentDescription = TabsSheet.closeAllContentDescription(filterActive),
            ),
        )
        val panels = listOf(
            PanelRowItem(
                id = OverviewPanelId.HISTORY,
                label = "History",
                badge = safeHistory.takeIf { it > 0 }?.toString(),
                enabled = true,
                contentDescription = if (safeHistory > 0) "History, $safeHistory entries" else "History",
            ),
            PanelRowItem(
                id = OverviewPanelId.EXTENSIONS,
                label = "Extensions",
                badge = if (safeExtensions > 0) "$safeExtensions ON" else null,
                enabled = true,
                contentDescription = if (safeExtensions > 0) "Extensions, $safeExtensions active" else "Extensions",
            ),
            PanelRowItem(
                id = OverviewPanelId.SETTINGS,
                label = "Settings",
                enabled = true,
                contentDescription = "Settings",
            ),
        )
        return OverviewMenuModel(
            headerTitle = headerTitle,
            countLabel = countLabel,
            actions = actions,
            panels = panels,
        )
    }
}

/** Constructor-bound, RAM-only navigation. Activity removes it before state serialization. */
class BrowserSurfaceSheet(
    private val theme: String,
    private val private: Boolean,
    private val onDismissed: () -> Unit,
    private val fullHeight: Boolean = true,
    private val themeMode: String = AppPreferences.DEFAULT_THEME_MODE,
    private val extraExpressiveRadii: Boolean = AppPreferences.DEFAULT_EXTRA_EXPRESSIVE_RADII,
    private val themeModeProvider: (() -> String)? = null,
    private val extraExpressiveRadiiProvider: (() -> Boolean)? = null,
    private val content: @Composable () -> Unit,
) : BottomSheetDialogFragment() {
    private fun syncDialogSystemBars(win: android.view.Window?, resolvedDark: Boolean) {
        val window = win ?: return
        val lightBars = !private && !resolvedDark
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?) = super.onCreateDialog(savedInstanceState).also {
        if (private) it.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        it.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val systemDark = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val activeThemeMode = themeModeProvider?.invoke() ?: themeMode
        syncDialogSystemBars(it.window, resolveDarkTheme(activeThemeMode, systemDark))
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) =
        ComposeView(requireContext()).apply {
            isSaveEnabled = false
            isSaveFromParentEnabled = false
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val activeThemeMode = themeModeProvider?.invoke() ?: themeMode
                val activeExtraRadii = extraExpressiveRadiiProvider?.invoke() ?: extraExpressiveRadii
                val systemDark = isSystemInDarkTheme()
                val resolvedDark = resolveDarkTheme(activeThemeMode, systemDark)
                SideEffect {
                    syncDialogSystemBars(dialog?.window, resolvedDark)
                }
                Flowlynx_Theme(
                    workspaceTheme = theme,
                    isPrivate = private,
                    themeMode = activeThemeMode,
                    extraExpressiveRadii = activeExtraRadii,
                ) {
                    val radii = LocalFlowlynxRadii.current
                    SafeChromeOverlay(preferRight = false, avoidIme = false) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .then(
                                    if (fullHeight) Modifier.fillMaxHeight()
                                    else Modifier.heightIn(max = maxHeight * 0.92f),
                                ),
                            shape = RoundedCornerShape(topStart = radii.sheet, topEnd = radii.sheet),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    Modifier.fillMaxWidth().height(48.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    TextButton(
                                        onClick = { dismiss() },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .semantics { contentDescription = "Dismiss panel" },
                                    ) {
                                        Surface(
                                            Modifier.size(36.dp, 4.dp),
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.outlineVariant,
                                        ) {}
                                    }
                                }
                                content()
                            }
                        }
                    }
                }
            }
        }

    override fun onStart() {
        super.onStart()
        dialog?.findViewById<android.view.View>(com.google.android.material.R.id.design_bottom_sheet)
            ?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        (dialog as? com.google.android.material.bottomsheet.BottomSheetDialog)?.behavior?.apply {
            state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }
        try {
            if (!OverviewMotion.enabled(requireContext())) {
                dialog?.window?.setWindowAnimations(0)
            }
        } catch (_: Exception) {
        }
    }

    override fun onDismiss(dialog: android.content.DialogInterface) {
        super.onDismiss(dialog)
        onDismissed()
    }
}

/** Shared `18dp` tonal action row used by both `PageScopedMenu` and `OverviewScopedMenu`. */
@Composable
fun ScopedMenuPanelRow(
    label: String,
    badge: String? = null,
    detail: String? = null,
    enabled: Boolean = true,
    destructive: Boolean = false,
    contentDescriptionText: String = label,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val radii = LocalFlowlynxRadii.current
    val containerColor = when {
        destructive -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val contentColor = when {
        destructive -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val effectiveContent = if (enabled) contentColor else contentColor.copy(alpha = 0.42f)
    val effectiveSubtle = if (enabled) {
        if (destructive) MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
        else MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.42f)
    }
    val borderColor = when {
        destructive -> MaterialTheme.colorScheme.error.copy(alpha = if (enabled) 0.5f else 0.2f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = contentDescriptionText },
        shape = RoundedCornerShape(radii.actionRow),
        color = containerColor,
        contentColor = effectiveContent,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (destructive) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = effectiveContent,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!detail.isNullOrBlank()) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = effectiveSubtle,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!badge.isNullOrBlank()) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Text(
                        text = badge,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        style = FlowlynxMonoStyle.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * Browser bar `⋮` menu (`CAP-6`): strictly page-scoped backed actions.
 * 4-up quick grid (Reload, Pin/Pinned [Standard], Copy URL, Private),
 * 18dp panel rows (History+count, Extensions+ON count, Move Tab [Standard],
 * Site settings, Settings), and inline Desktop Site ON/OFF toggle.
 * Omits overview actions, Downloads, Reader Mode, and Story 7.3 Zoom.
 */
@Composable
fun PageScopedMenu(
    workspaceEmoji: String,
    workspaceName: String,
    isPrivate: Boolean,
    hasActiveTab: Boolean,
    hasSafeUrl: Boolean,
    isPinned: Boolean,
    isDesktopSite: Boolean,
    historyCount: Int,
    extensionCount: Int,
    onReload: () -> Unit,
    onTogglePin: () -> Unit,
    onCopyUrl: () -> Unit,
    onNewPrivateTab: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenExtensions: () -> Unit,
    onMoveTab: () -> Unit,
    onOpenSiteSettings: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleDesktopSite: (Boolean) -> Unit,
    onCloseMenu: () -> Unit = {},
    canReload: Boolean = hasActiveTab && hasSafeUrl,
) {
    val radii = LocalFlowlynxRadii.current
    val model = remember(
        hasActiveTab, hasSafeUrl, isPrivate, isPinned, isDesktopSite, historyCount, extensionCount, canReload,
    ) {
        ScopedMenus.pageMenuModel(
            hasActiveTab = hasActiveTab,
            hasSafeUrl = hasSafeUrl,
            isPrivate = isPrivate,
            isPinned = isPinned,
            isDesktopSite = isDesktopSite,
            historyCount = historyCount,
            extensionCount = extensionCount,
            canReload = canReload,
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("page-scoped-menu"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "${workspaceEmoji.ifBlank { "◈" }} ${workspaceName.ifBlank { "Workspace" }}",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
            )
            if (isPrivate) PrivateModeBadge()
            IconButton(
                onClick = onCloseMenu,
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .testTag("page-menu-close")
                    .semantics { contentDescription = "Close menu" },
            ) {
                Text("×", style = MaterialTheme.typography.titleMedium)
            }
        }

        Text(
            text = "Quick actions",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (item in model.quickActions) {
                val tileBg = if (item.active) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                }
                val tileFg = if (item.active) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
                val effectiveFg = if (item.enabled) tileFg else tileFg.copy(alpha = 0.42f)
                val border = if (item.active) {
                    BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                } else {
                    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                }
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 64.dp)
                        .testTag("page-quick-${item.id.name.lowercase()}")
                        .clickable(enabled = item.enabled, role = Role.Button) {
                            when (item.id) {
                                ScopedMenus.PageQuickActionId.RELOAD -> onReload()
                                ScopedMenus.PageQuickActionId.PIN -> onTogglePin()
                                ScopedMenus.PageQuickActionId.COPY_URL -> onCopyUrl()
                                ScopedMenus.PageQuickActionId.PRIVATE -> onNewPrivateTab()
                            }
                        }
                        .semantics { contentDescription = item.contentDescription },
                    shape = RoundedCornerShape(radii.actionRow),
                    color = tileBg,
                    contentColor = effectiveFg,
                    border = border,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                    ) {
                        Text(
                            text = item.iconGlyph,
                            modifier = Modifier.clearAndSetSemantics {},
                            style = MaterialTheme.typography.titleMedium,
                            color = effectiveFg,
                        )
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = effectiveFg,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (panel in model.panels) {
                ScopedMenuPanelRow(
                    label = panel.label,
                    badge = panel.badge,
                    detail = panel.detail,
                    enabled = panel.enabled,
                    destructive = panel.destructive,
                    contentDescriptionText = panel.contentDescription,
                    modifier = Modifier.testTag("page-panel-${panel.id.name.lowercase()}"),
                    onClick = {
                        when (panel.id) {
                            ScopedMenus.PagePanelId.HISTORY -> onOpenHistory()
                            ScopedMenus.PagePanelId.EXTENSIONS -> onOpenExtensions()
                            ScopedMenus.PagePanelId.MOVE_TAB -> onMoveTab()
                            ScopedMenus.PagePanelId.SITE_SETTINGS -> onOpenSiteSettings()
                            ScopedMenus.PagePanelId.SETTINGS -> onOpenSettings()
                        }
                    },
                )
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .testTag("page-desktop-site-row")
                .toggleable(
                    value = model.desktopSiteChecked,
                    enabled = model.desktopSiteEnabled,
                    role = Role.Switch,
                    onValueChange = onToggleDesktopSite,
                )
                .semantics {
                    contentDescription = "Desktop site"
                    stateDescription = if (model.desktopSiteChecked) "ON" else "OFF"
                },
            shape = RoundedCornerShape(radii.actionRow),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Desktop site",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (model.desktopSiteEnabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.42f)
                    },
                )
                Surface(
                    shape = CircleShape,
                    color = if (model.desktopSiteChecked) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    contentColor = if (model.desktopSiteChecked) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                ) {
                    Text(
                        text = if (model.desktopSiteChecked) "ON" else "OFF",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = FlowlynxMonoStyle.copy(fontWeight = FontWeight.Bold),
                    )
                }
                Switch(
                    checked = model.desktopSiteChecked,
                    enabled = model.desktopSiteEnabled,
                    onCheckedChange = null,
                    modifier = Modifier.testTag("page-desktop-site-switch"),
                )
            }
        }
    }
}

/**
 * Tab Manager header `⋮` menu (`CAP-6`): rendered as a top-right opaque modal
 * overlay inside `CompactTabOverview` so Batch Mode and Close All stay inside
 * `TabsSheet` (preserving `FLAG_SECURE` and `TabsSheet.undoHost`), while panel
 * actions dismiss via `showSingleSheet`.
 */
@Composable
fun OverviewScopedMenu(
    workspaceName: String,
    isPrivate: Boolean,
    tabCount: Int,
    filterActive: Boolean,
    historyCount: Int,
    extensionCount: Int,
    onSelectBatch: () -> Unit,
    onManageWorkspaces: () -> Unit,
    onCloseAll: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenExtensions: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    hasPendingPrivateHolds: Boolean = false,
) {
    val radii = LocalFlowlynxRadii.current
    val model = remember(
        workspaceName, isPrivate, tabCount, filterActive, historyCount, extensionCount, hasPendingPrivateHolds,
    ) {
        ScopedMenus.overviewMenuModel(
            workspaceName = workspaceName,
            isPrivate = isPrivate,
            tabCount = tabCount,
            filterActive = filterActive,
            historyCount = historyCount,
            extensionCount = extensionCount,
            hasPendingPrivateHolds = hasPendingPrivateHolds,
        )
    }
    Surface(
        modifier = modifier
            .widthIn(min = 248.dp, max = 320.dp)
            .testTag("overview-scoped-menu"),
        shape = RoundedCornerShape(radii.card),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 6.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = model.headerTitle,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = model.countLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (isPrivate) PrivateModeBadge()
            }

            for (action in model.actions) {
                ScopedMenuPanelRow(
                    label = action.label,
                    badge = action.badge,
                    detail = action.detail,
                    enabled = action.enabled,
                    destructive = action.destructive,
                    contentDescriptionText = action.contentDescription,
                    modifier = Modifier.testTag("overview-action-${action.id.name.lowercase()}"),
                    onClick = {
                        when (action.id) {
                            ScopedMenus.OverviewActionId.SELECT_BATCH -> onSelectBatch()
                            ScopedMenus.OverviewActionId.MANAGE_WORKSPACES -> onManageWorkspaces()
                            ScopedMenus.OverviewActionId.CLOSE_ALL -> onCloseAll()
                        }
                    },
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 2.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            for (panel in model.panels) {
                ScopedMenuPanelRow(
                    label = panel.label,
                    badge = panel.badge,
                    detail = panel.detail,
                    enabled = panel.enabled,
                    destructive = panel.destructive,
                    contentDescriptionText = panel.contentDescription,
                    modifier = Modifier.testTag("overview-panel-${panel.id.name.lowercase()}"),
                    onClick = {
                        when (panel.id) {
                            ScopedMenus.OverviewPanelId.HISTORY -> onOpenHistory()
                            ScopedMenus.OverviewPanelId.EXTENSIONS -> onOpenExtensions()
                            ScopedMenus.OverviewPanelId.SETTINGS -> onOpenSettings()
                        }
                    },
                )
            }
        }
    }
}

@Composable
fun MenuCommand(label: String, detail: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val radii = LocalFlowlynxRadii.current
    Surface(
        shape = RoundedCornerShape(radii.actionRow),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Column(Modifier.fillMaxWidth().padding(4.dp)) {
                Text(label, style = MaterialTheme.typography.bodyLarge)
                if (detail != null) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Summary reads are optional UI: a failed preference read must not crash navigation. */
@Composable
fun <T> preferenceSummary(flow: Flow<T>?, describe: (T) -> String): String {
    val describeCurrent by rememberUpdatedState(describe)
    val summaries = remember(flow) {
        flow?.map { describeCurrent(it) }?.catch { emit("Unavailable") } ?: flowOf("Unavailable")
    }
    return summaries.collectAsState(initial = "Loading…").value
}
