package com.flowlynx.browser.menu

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import com.flowlynx.browser.input.rememberFlowlynxHaptics
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.tabs.OverviewMotion
import com.flowlynx.browser.tabs.TabsSheet
import com.flowlynx.browser.toolbar.BubbleGeometry
import com.flowlynx.browser.toolbar.SafeChromeOverlay
import com.flowlynx.browser.toolbar.ZenSidebarPolicy
import com.flowlynx.ui.theme.FlowlynxIcons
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
    /**
     * The 3-dot page menu renders inside the Activity window (never a separate
     * `BottomSheetDialogFragment` window) and never steals window/View focus
     * from GeckoView so active webpage popups (e.g., YouTube quality pickers)
     * remain open behind the dimmed scrim.
     */
    fun shouldUseInWindowPageMenu(): Boolean = true
    fun shouldStealWindowFocusForPageMenu(): Boolean = false

    /**
     * Pure-JVM dismiss decision for dragging the in-window `PageMenuOverlay`
     * downward. Dismisses on a downward fling past [minDismissVelocityPxPerSec]
     * or once dragged past the smaller of [minDismissDistancePx] and 28% of the
     * drawer height.
     */
    fun shouldDismissSheetDrag(
        dragOffsetPx: Float,
        velocityPxPerSec: Float,
        sheetHeightPx: Float,
        minDismissDistancePx: Float,
        minDismissVelocityPxPerSec: Float,
    ): Boolean {
        if (!dragOffsetPx.isFinite()) return false
        val offset = dragOffsetPx.coerceAtLeast(0f)
        val velocity = if (velocityPxPerSec.isFinite()) velocityPxPerSec else 0f
        if (velocity >= minDismissVelocityPxPerSec.coerceAtLeast(1f) && offset > 0f) {
            return true
        }
        val proportionalThreshold = if (sheetHeightPx.isFinite() && sheetHeightPx > 0f) {
            sheetHeightPx * 0.28f
        } else {
            minDismissDistancePx
        }
        val distanceThreshold = minOf(
            minDismissDistancePx.coerceAtLeast(1f),
            proportionalThreshold.coerceAtLeast(1f),
        )
        return offset >= distanceThreshold
    }

    const val POPOVER_TARGET_WIDTH_DP = 336f
    const val POPOVER_MIN_WIDTH_DP = 220f
    const val POPOVER_EDGE_MARGIN_DP = 12f
    const val POPOVER_RAIL_GAP_DP = 10f
    const val POPOVER_SIDEBAR_GAP_DP = 10f

    /** Chrome surface currently hosting the browser bar `⋮` trigger. */
    enum class PageMenuChromeContext {
        /** Compact phone (<600dp) bottom navigation pill -> centered bottom sheet. */
        COMPACT_BOTTOM_PILL,
        /** Big-screen (>=600dp) floating vertical Wide Rail -> side-anchored popover. */
        WIDE_RAIL,
        /** Big-screen (>=600dp) docked Zen Sidebar -> canvas-side edge-clamped popover. */
        ZEN_SIDEBAR,
    }

    enum class PopoverVerticalAnchor {
        CENTER,
        TOP,
    }

    data class PopoverPlacement(
        val isPopover: Boolean,
        val widthDp: Float,
        val maxHeightDp: Float,
        val offsetXFromLeftDp: Float,
        val topMarginDp: Float,
        val verticalAnchor: PopoverVerticalAnchor,
        val slideFromRight: Boolean,
    )

    /**
     * Pure-JVM placement resolver for `PageMenuOverlay`.
     *
     * - Phone bottom pill uses the bottom sheet (`isPopover = false`).
     * - Wide Rail pops out horizontally beside the left/right rail, centered vertically
     *   alongside the floating rail so it stays right beside the user's thumb in both
     *   portrait and landscape.
     * - Zen Sidebar anchors near the top `⋮` button on the canvas side beside the
     *   sidebar's inner edge, clamping cleanly inward over the sidebar rim when the
     *   user drags the sidebar wide on a narrower portrait tablet.
     * - Short viewports (e.g., phone rotated into landscape) keep the exact same
     *   single-column popover with `maxHeightDp` clamped to viewport safe bounds so
     *   the card scrolls smoothly inside.
     */
    fun resolvePopoverPlacement(
        chromeContext: PageMenuChromeContext,
        dockRight: Boolean,
        viewportWidthDp: Float,
        viewportHeightDp: Float,
        sidebarWidthDp: Float = ZenSidebarPolicy.DEFAULT_SIDEBAR_WIDTH_DP,
        safeInsetLeftDp: Float = 0f,
        safeInsetRightDp: Float = 0f,
        safeInsetTopDp: Float = 0f,
        safeInsetBottomDp: Float = 0f,
    ): PopoverPlacement {
        val safeW = if (viewportWidthDp.isFinite() && viewportWidthDp > 0f) viewportWidthDp else 800f
        val safeH = if (viewportHeightDp.isFinite() && viewportHeightDp > 0f) viewportHeightDp else 600f
        val insetL = safeInsetLeftDp.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
        val insetR = safeInsetRightDp.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
        val insetT = safeInsetTopDp.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
        val insetB = safeInsetBottomDp.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f

        if (chromeContext == PageMenuChromeContext.COMPACT_BOTTOM_PILL) {
            return PopoverPlacement(
                isPopover = false,
                widthDp = minOf(safeW, 540f),
                maxHeightDp = (safeH - insetT - insetB).coerceAtLeast(180f),
                offsetXFromLeftDp = 0f,
                topMarginDp = insetT,
                verticalAnchor = PopoverVerticalAnchor.CENTER,
                slideFromRight = false,
            )
        }

        val usableWidth = (safeW - insetL - insetR - POPOVER_EDGE_MARGIN_DP * 2f).coerceAtLeast(POPOVER_MIN_WIDTH_DP)
        val width = minOf(POPOVER_TARGET_WIDTH_DP, usableWidth)
        val maxHeight = (safeH - insetT - insetB - POPOVER_EDGE_MARGIN_DP * 2f).coerceAtLeast(180f)

        val minX = insetL + POPOVER_EDGE_MARGIN_DP
        val maxX = (safeW - insetR - POPOVER_EDGE_MARGIN_DP - width).coerceAtLeast(minX)

        val desiredX = when (chromeContext) {
            PageMenuChromeContext.WIDE_RAIL -> {
                val railClearance = BubbleGeometry.WIDE_RAIL_WIDTH_DP +
                    BubbleGeometry.WIDE_RAIL_INSET_DP +
                    POPOVER_RAIL_GAP_DP
                if (dockRight) {
                    safeW - insetR - railClearance - width
                } else {
                    insetL + railClearance
                }
            }
            PageMenuChromeContext.ZEN_SIDEBAR -> {
                val clampedSidebar = ZenSidebarPolicy.clampSidebarWidthDp(
                    requestedDp = sidebarWidthDp,
                    viewportWidthDp = safeW,
                )
                if (dockRight) {
                    safeW - clampedSidebar - POPOVER_SIDEBAR_GAP_DP - width
                } else {
                    clampedSidebar + POPOVER_SIDEBAR_GAP_DP
                }
            }
            PageMenuChromeContext.COMPACT_BOTTOM_PILL -> minX
        }

        return PopoverPlacement(
            isPopover = true,
            widthDp = width,
            maxHeightDp = maxHeight,
            offsetXFromLeftDp = desiredX.coerceIn(minX, maxX),
            topMarginDp = insetT + POPOVER_EDGE_MARGIN_DP,
            verticalAnchor = if (chromeContext == PageMenuChromeContext.ZEN_SIDEBAR) {
                PopoverVerticalAnchor.TOP
            } else {
                PopoverVerticalAnchor.CENTER
            },
            slideFromRight = dockRight,
        )
    }

    enum class PageQuickActionId {
        NEW_TAB,
        PRIVATE,
        BUBBLE,
        RELOAD,
        PIN,
        COPY_URL,
    }

    enum class PagePanelId {
        HISTORY,
        DOWNLOADS,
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
        canCollapseToBubble: Boolean = hasActiveTab,
        activeDownloadsCount: Int = 0,
        chromeContext: PageMenuChromeContext = PageMenuChromeContext.COMPACT_BOTTOM_PILL,
    ): PageMenuModel {
        val safeHistory = historyCount.coerceAtLeast(0)
        val safeExtensions = extensionCount.coerceAtLeast(0)
        val safeActiveDownloads = activeDownloadsCount.coerceAtLeast(0)
        val isZenSidebar = chromeContext == PageMenuChromeContext.ZEN_SIDEBAR
        val isWideRail = chromeContext == PageMenuChromeContext.WIDE_RAIL
        val quick = buildList {
            if (!isZenSidebar) {
                add(
                    QuickActionItem(
                        id = PageQuickActionId.NEW_TAB,
                        label = "New tab",
                        iconGlyph = "+",
                        contentDescription = "New tab",
                        enabled = true,
                    ),
                )
            }
            add(
                QuickActionItem(
                    id = PageQuickActionId.PRIVATE,
                    label = "Private",
                    iconGlyph = "🔒",
                    contentDescription = "New Private tab",
                    enabled = true,
                ),
            )
            if (isZenSidebar) {
                // In Zen Sidebar, New tab / Reload / Copy URL already live directly
                // on the sidebar, leaving Private + Pin [Standard] + 1-tap Bubble.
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
                        id = PageQuickActionId.BUBBLE,
                        label = "Bubble",
                        iconGlyph = "◯",
                        contentDescription = "Minimize sidebar to bubble",
                        enabled = hasActiveTab && canCollapseToBubble,
                    ),
                )
            } else {
                add(
                    QuickActionItem(
                        id = PageQuickActionId.BUBBLE,
                        label = "Bubble",
                        iconGlyph = "◯",
                        contentDescription = "Minimize bar to bubble",
                        enabled = hasActiveTab && canCollapseToBubble,
                    ),
                )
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
            }
        }
        val panels = buildList {
            add(
                PanelRowItem(
                    id = PagePanelId.HISTORY,
                    label = "History",
                    badge = safeHistory.takeIf { it > 0 }?.toString(),
                    enabled = true,
                    contentDescription = when {
                        safeHistory == 1 -> "History, 1 entry"
                        safeHistory > 1 -> "History, $safeHistory entries"
                        else -> "History"
                    },
                ),
            )
            add(
                PanelRowItem(
                    id = PagePanelId.DOWNLOADS,
                    label = "Downloads",
                    badge = safeActiveDownloads.takeIf { it > 0 }?.toString(),
                    enabled = true,
                    contentDescription = if (safeActiveDownloads > 0) "Downloads, $safeActiveDownloads active" else "Downloads",
                ),
            )
            if (!isWideRail && !isZenSidebar) {
                add(
                    PanelRowItem(
                        id = PagePanelId.EXTENSIONS,
                        label = "Extensions",
                        badge = if (safeExtensions > 0) "$safeExtensions ON" else null,
                        enabled = true,
                        contentDescription = if (safeExtensions > 0) "Extensions, $safeExtensions active" else "Extensions",
                    ),
                )
            }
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
                contentDescription = when {
                        safeHistory == 1 -> "History, 1 entry"
                        safeHistory > 1 -> "History, $safeHistory entries"
                        else -> "History"
                    },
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
    private val scrollable: Boolean = true,
    private val themeMode: String = AppPreferences.DEFAULT_THEME_MODE,
    private val extraExpressiveRadii: Boolean = AppPreferences.DEFAULT_EXTRA_EXPRESSIVE_RADII,
    private val themeProvider: (() -> String)? = null,
    private val themeModeProvider: (() -> String)? = null,
    private val extraExpressiveRadiiProvider: (() -> Boolean)? = null,
    private val content: @Composable () -> Unit,
) : BottomSheetDialogFragment() {
    private fun syncDialogSystemBars(
        win: android.view.Window?,
        resolvedDark: Boolean,
        activeTheme: String = themeProvider?.invoke() ?: theme,
    ) {
        val window = win ?: return
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        val lightBars = !private && !resolvedDark
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }
        if (fullHeight) {
            val surfaceArgb = com.flowlynx.ui.theme.surfaceColorForTheme(activeTheme, private, resolvedDark)
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(surfaceArgb))
            window.decorView.setBackgroundColor(surfaceArgb)
        } else {
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            window.decorView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setDimAmount(0.42f)
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): android.app.Dialog {
        val systemDark = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val dialog = object : com.google.android.material.bottomsheet.BottomSheetDialog(requireContext(), getTheme()) {
            override fun onAttachedToWindow() {
                super.onAttachedToWindow()
                val activeThemeMode = themeModeProvider?.invoke() ?: themeMode
                val resolvedDark = resolveDarkTheme(activeThemeMode, systemDark)
                syncDialogSystemBars(window, resolvedDark)
                findViewById<android.view.View>(com.google.android.material.R.id.container)?.apply {
                    fitsSystemWindows = false
                    setPadding(0, 0, 0, 0)
                }
                findViewById<android.view.View>(com.google.android.material.R.id.coordinator)?.apply {
                    fitsSystemWindows = false
                    setPadding(0, 0, 0, 0)
                }
                findViewById<android.view.View>(com.google.android.material.R.id.design_bottom_sheet)?.apply {
                    background = null
                    setPadding(0, 0, 0, 0)
                    androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(this, null)
                }
                window?.decorView?.post {
                    if (isAdded) {
                        val latestMode = themeModeProvider?.invoke() ?: themeMode
                        syncDialogSystemBars(window, resolveDarkTheme(latestMode, systemDark))
                    }
                }
            }
        }
        if (private) dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val activeThemeMode = themeModeProvider?.invoke() ?: themeMode
        syncDialogSystemBars(dialog.window, resolveDarkTheme(activeThemeMode, systemDark))
        return dialog
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) =
        ComposeView(requireContext()).apply {
            isSaveEnabled = false
            isSaveFromParentEnabled = false
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val activeTheme = themeProvider?.invoke() ?: theme
                val activeThemeMode = themeModeProvider?.invoke() ?: themeMode
                val activeExtraRadii = extraExpressiveRadiiProvider?.invoke() ?: extraExpressiveRadii
                val systemDark = isSystemInDarkTheme()
                val resolvedDark = resolveDarkTheme(activeThemeMode, systemDark)
                SideEffect {
                    syncDialogSystemBars(dialog?.window, resolvedDark, activeTheme)
                }
                Flowlynx_Theme(
                    workspaceTheme = activeTheme,
                    isPrivate = private,
                    themeMode = activeThemeMode,
                    extraExpressiveRadii = activeExtraRadii,
                ) {
                    val radii = LocalFlowlynxRadii.current
                    if (fullHeight) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.surface,
                        ) {
                            SafeChromeOverlay(preferRight = false, avoidIme = false) {
                                if (scrollable) {
                                    Column(
                                        Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState())
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        content()
                                    }
                                } else {
                                    Box(Modifier.fillMaxSize()) {
                                        content()
                                    }
                                }
                            }
                        }
                    } else {
                        // Compact modal drawer: wraps content height cleanly so the live webpage
                        // or Start Screen stays visible and dimmed (unfocused) behind it.
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .wrapContentHeight(),
                            shape = RoundedCornerShape(topStart = radii.sheet, topEnd = radii.sheet),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .nestedScroll(rememberNestedScrollInteropConnection())
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable(
                                            role = Role.Button,
                                            onClick = { dismiss() },
                                        )
                                        .semantics { contentDescription = "Dismiss panel" }
                                        .padding(vertical = 4.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Surface(
                                        Modifier.size(38.dp, 4.dp),
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                    ) {}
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
        val systemDark = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val activeThemeMode = themeModeProvider?.invoke() ?: themeMode
        val resolvedDark = resolveDarkTheme(activeThemeMode, systemDark)
        syncDialogSystemBars(dialog?.window, resolvedDark)
        dialog?.window?.decorView?.post {
            if (isAdded) {
                val latestMode = themeModeProvider?.invoke() ?: themeMode
                syncDialogSystemBars(dialog?.window, resolveDarkTheme(latestMode, systemDark))
            }
        }
        dialog?.findViewById<android.view.View>(com.google.android.material.R.id.container)?.fitsSystemWindows = false
        dialog?.findViewById<android.view.View>(com.google.android.material.R.id.coordinator)?.fitsSystemWindows = false
        dialog?.findViewById<android.view.View>(com.google.android.material.R.id.design_bottom_sheet)?.let { sheet ->
            sheet.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            if (fullHeight) {
                sheet.layoutParams = sheet.layoutParams.apply {
                    width = ViewGroup.LayoutParams.MATCH_PARENT
                    height = ViewGroup.LayoutParams.MATCH_PARENT
                }
            }
        }
        if (fullHeight) {
            dialog?.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        (dialog as? com.google.android.material.bottomsheet.BottomSheetDialog)?.behavior?.apply {
            if (fullHeight) maxWidth = ViewGroup.LayoutParams.MATCH_PARENT
            isDraggable = !fullHeight
            state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }
        try {
            if (!OverviewMotion.enabled(requireContext())) {
                dialog?.window?.setWindowAnimations(0)
            } else {
                dialog?.window?.setWindowAnimations(
                    if (fullHeight) com.flowlynx.R.style.Animation_Flowlynx_Panel
                    else com.flowlynx.R.style.Animation_Flowlynx_Drawer,
                )
            }
        } catch (_: Exception) {
        }
    }

    override fun onDismiss(dialog: android.content.DialogInterface) {
        super.onDismiss(dialog)
        onDismissed()
    }
}

/**
 * In-window, non-focus-stealing modal drawer for the browser bar `⋮` page menu.
 *
 * Hosted directly inside `MainActivity`'s root `FrameLayout` (zero separate
 * Android Window, zero `onWindowFocusChanged(false)` blur sent to GeckoView)
 * so webpage popups such as YouTube's quality selector stay open while the
 * menu is displayed.
 */
@Composable
fun PageMenuOverlay(
    visible: Boolean,
    motionEnabled: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    chromeContext: ScopedMenus.PageMenuChromeContext = ScopedMenus.PageMenuChromeContext.COMPACT_BOTTOM_PILL,
    dockRight: Boolean = false,
    sidebarWidthDp: Float = ZenSidebarPolicy.DEFAULT_SIDEBAR_WIDTH_DP,
    content: @Composable () -> Unit,
) {
    val radii = LocalFlowlynxRadii.current
    val density = LocalDensity.current
    val scrimInteraction = remember { MutableInteractionSource() }
    val sheetInteraction = remember { MutableInteractionSource() }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val currentMotion by rememberUpdatedState(motionEnabled)
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    var sheetHeightPx by remember { mutableFloatStateOf(0f) }
    var handleDragging by remember { mutableStateOf(false) }
    var settleJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val dismissDistancePx = with(density) { 96.dp.toPx() }
    val dismissVelocityPx = with(density) { 700.dp.toPx() }
    val isPopoverMode = chromeContext != ScopedMenus.PageMenuChromeContext.COMPACT_BOTTOM_PILL

    LaunchedEffect(visible, chromeContext) {
        if (visible) {
            settleJob?.cancel()
            dragOffsetPx = 0f
            handleDragging = false
            scrollState.scrollTo(0)
        }
    }

    fun settleOrDismiss(velocityY: Float) {
        settleJob?.cancel()
        if (ScopedMenus.shouldDismissSheetDrag(
                dragOffsetPx = dragOffsetPx,
                velocityPxPerSec = velocityY,
                sheetHeightPx = sheetHeightPx,
                minDismissDistancePx = dismissDistancePx,
                minDismissVelocityPxPerSec = dismissVelocityPx,
            )
        ) {
            currentOnDismiss()
        } else if (!currentMotion) {
            dragOffsetPx = 0f
        } else {
            val start = dragOffsetPx
            if (start > 0f) {
                settleJob = scope.launch {
                    animate(
                        initialValue = start,
                        targetValue = 0f,
                        animationSpec = OverviewMotion.snappySpring(),
                    ) { value, _ -> dragOffsetPx = value }
                }
            }
        }
    }

    LaunchedEffect(scrollState.isScrollInProgress, handleDragging, visible, isPopoverMode) {
        if (visible && !isPopoverMode && !scrollState.isScrollInProgress && !handleDragging && dragOffsetPx > 0f) {
            settleOrDismiss(0f)
        }
    }

    val nestedScrollConnection = remember(dismissDistancePx, dismissVelocityPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && dragOffsetPx > 0f && available.y < 0f) {
                    settleJob?.cancel()
                    val next = (dragOffsetPx + available.y).coerceAtLeast(0f)
                    val consumedY = next - dragOffsetPx
                    dragOffsetPx = next
                    return Offset(0f, consumedY)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    settleJob?.cancel()
                    dragOffsetPx = (dragOffsetPx + available.y).coerceAtLeast(0f)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (dragOffsetPx > 0f) {
                    settleOrDismiss(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    val handleDragState = rememberDraggableState { delta ->
        settleJob?.cancel()
        dragOffsetPx = (dragOffsetPx + delta).coerceAtLeast(0f)
    }

    AnimatedVisibility(
        visible = visible,
        modifier = modifier.fillMaxSize(),
        enter = if (motionEnabled) fadeIn(tween(170)) else fadeIn(tween(0)),
        exit = if (motionEnabled) fadeOut(tween(130)) else fadeOut(tween(0)),
    ) {
        if (isPopoverMode) {
            val safeInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
            val insetL = safeInsets.calculateLeftPadding(LayoutDirection.Ltr).value
            val insetR = safeInsets.calculateRightPadding(LayoutDirection.Ltr).value
            val insetT = safeInsets.calculateTopPadding().value
            val insetB = safeInsets.calculateBottomPadding().value

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.28f))
                    .clickable(
                        interactionSource = scrimInteraction,
                        indication = null,
                        onClick = onDismiss,
                    )
                    .testTag("page-menu-overlay")
                    .semantics { contentDescription = "Page menu. Tap outside to dismiss." },
            ) {
                val placement = ScopedMenus.resolvePopoverPlacement(
                    chromeContext = chromeContext,
                    dockRight = dockRight,
                    viewportWidthDp = maxWidth.value,
                    viewportHeightDp = maxHeight.value,
                    sidebarWidthDp = sidebarWidthDp,
                    safeInsetLeftDp = insetL,
                    safeInsetRightDp = insetR,
                    safeInsetTopDp = insetT,
                    safeInsetBottomDp = insetB,
                )
                val align = if (placement.verticalAnchor == ScopedMenus.PopoverVerticalAnchor.TOP) {
                    AbsoluteAlignment.TopLeft
                } else {
                    AbsoluteAlignment.CenterLeft
                }
                val verticalPadding = if (placement.verticalAnchor == ScopedMenus.PopoverVerticalAnchor.TOP) {
                    Modifier.padding(
                        top = placement.topMarginDp.dp,
                        bottom = (insetB + ScopedMenus.POPOVER_EDGE_MARGIN_DP).dp,
                    )
                } else {
                    Modifier.padding(
                        top = (insetT + ScopedMenus.POPOVER_EDGE_MARGIN_DP).dp,
                        bottom = (insetB + ScopedMenus.POPOVER_EDGE_MARGIN_DP).dp,
                    )
                }
                Surface(
                    modifier = Modifier
                        .align(align)
                        .then(verticalPadding)
                        .absoluteOffset(x = placement.offsetXFromLeftDp.dp)
                        .width(placement.widthDp.dp)
                        .heightIn(max = placement.maxHeightDp.dp)
                        .testTag("page-menu-popover")
                        .animateEnterExit(
                            enter = if (motionEnabled) {
                                fadeIn(tween(180, easing = OverviewMotion.EMPHASIZED_DECELERATE)) +
                                    slideInHorizontally(
                                        animationSpec = tween(200, easing = OverviewMotion.EMPHASIZED_DECELERATE),
                                        initialOffsetX = { if (placement.slideFromRight) it / 5 else -it / 5 },
                                    )
                            } else {
                                fadeIn(tween(0))
                            },
                            exit = if (motionEnabled) {
                                fadeOut(tween(130, easing = OverviewMotion.EMPHASIZED_ACCELERATE)) +
                                    slideOutHorizontally(
                                        animationSpec = tween(140, easing = OverviewMotion.EMPHASIZED_ACCELERATE),
                                        targetOffsetX = { if (placement.slideFromRight) it / 6 else -it / 6 },
                                    )
                            } else {
                                fadeOut(tween(0))
                            },
                        )
                        .clickable(
                            interactionSource = sheetInteraction,
                            indication = null,
                            onClick = {},
                        ),
                    shape = RoundedCornerShape(radii.card),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 10.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(scrollState)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        content()
                    }
                }
            }
        } else {
            val dragFraction = if (sheetHeightPx > 0f) (dragOffsetPx / sheetHeightPx).coerceIn(0f, 1f) else 0f
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f * (1f - dragFraction * 0.65f)))
                    .clickable(
                        interactionSource = scrimInteraction,
                        indication = null,
                        onClick = onDismiss,
                    )
                    .testTag("page-menu-overlay")
                    .semantics { contentDescription = "Page menu. Tap outside to dismiss." },
                contentAlignment = Alignment.BottomCenter,
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 540.dp)
                        .wrapContentHeight()
                        .onSizeChanged { sheetHeightPx = it.height.toFloat() }
                        .nestedScroll(nestedScrollConnection)
                        .graphicsLayer { translationY = dragOffsetPx }
                        .animateEnterExit(
                            enter = if (motionEnabled) slideInVertically { it / 3 } else slideInVertically(
                                tween(0),
                            ) { 0 },
                            exit = if (motionEnabled) slideOutVertically { it / 3 } else slideOutVertically(
                                tween(0),
                            ) { 0 },
                        )
                        .clickable(
                            interactionSource = sheetInteraction,
                            indication = null,
                            onClick = {},
                        ),
                    shape = RoundedCornerShape(topStart = radii.sheet, topEnd = radii.sheet),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding(),
                    ) {
                        // Dedicated drag handle strip above the scroll area so dragging downward
                        // from the top handle always pulls the drawer smoothly.
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .draggable(
                                    state = handleDragState,
                                    orientation = Orientation.Vertical,
                                    onDragStarted = {
                                        settleJob?.cancel()
                                        handleDragging = true
                                    },
                                    onDragStopped = { velocity ->
                                        handleDragging = false
                                        settleOrDismiss(velocity)
                                    },
                                )
                                .clickable(
                                    role = Role.Button,
                                    onClick = onDismiss,
                                )
                                .testTag("page-menu-drag-handle")
                                .semantics { contentDescription = "Dismiss panel" }
                                .padding(top = 12.dp, bottom = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                modifier = Modifier.size(38.dp, 4.dp),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                            ) {}
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(scrollState)
                                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            content()
                        }
                    }
                }
            }
        }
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
    highlighted: Boolean = false,
    badgeAccent: Boolean = false,
    leadingIcon: ImageVector? = null,
    showChevron: Boolean = badge.isNullOrBlank(),
    contentDescriptionText: String = label,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val radii = LocalFlowlynxRadii.current
    val haptics = rememberFlowlynxHaptics()
    val containerColor = when {
        destructive -> MaterialTheme.colorScheme.errorContainer
        highlighted -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val contentColor = when {
        destructive -> MaterialTheme.colorScheme.onErrorContainer
        highlighted -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val iconTint = when {
        destructive -> MaterialTheme.colorScheme.onErrorContainer
        highlighted -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.primary
    }
    val effectiveContent = if (enabled) contentColor else contentColor.copy(alpha = 0.4f)
    val effectiveIcon = if (enabled) iconTint else iconTint.copy(alpha = 0.4f)
    val effectiveSubtle = if (enabled) {
        if (destructive) MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
        else MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, role = Role.Button) {
                if (destructive) haptics.reject() else haptics.tap()
                onClick()
            }
            .semantics { contentDescription = contentDescriptionText },
        shape = RoundedCornerShape(radii.actionRow),
        color = containerColor,
        contentColor = effectiveContent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = effectiveIcon,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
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
                    color = if (badgeAccent) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    contentColor = if (badgeAccent) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                ) {
                    Text(
                        text = badge,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                        maxLines = 1,
                    )
                }
            } else if (showChevron) {
                Icon(
                    imageVector = FlowlynxIcons.ChevronRight,
                    contentDescription = null,
                    tint = effectiveContent.copy(alpha = 0.6f),
                    modifier = Modifier.size(18.dp),
                )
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
    onNewTab: () -> Unit = {},
    onCollapseToBubble: () -> Unit = {},
    onReload: () -> Unit,
    onTogglePin: () -> Unit,
    onCopyUrl: () -> Unit,
    onNewPrivateTab: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit = {},
    onOpenExtensions: () -> Unit,
    onMoveTab: () -> Unit,
    onOpenSiteSettings: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleDesktopSite: (Boolean) -> Unit,
    onCloseMenu: () -> Unit = {},
    canReload: Boolean = hasActiveTab && hasSafeUrl,
    canCollapseToBubble: Boolean = hasActiveTab,
    activeDownloadsCount: Int = 0,
    pageZoomFactor: Float = AppPreferences.DEFAULT_PAGE_ZOOM_FACTOR,
    onPageZoomChange: (Float) -> Unit = {},
    chromeContext: ScopedMenus.PageMenuChromeContext = ScopedMenus.PageMenuChromeContext.COMPACT_BOTTOM_PILL,
) {
    val radii = LocalFlowlynxRadii.current
    val haptics = rememberFlowlynxHaptics()
    val isPopoverMode = chromeContext != ScopedMenus.PageMenuChromeContext.COMPACT_BOTTOM_PILL
    val model = remember(
        hasActiveTab, hasSafeUrl, isPrivate, isPinned, isDesktopSite, historyCount, extensionCount, canReload, canCollapseToBubble, activeDownloadsCount, chromeContext,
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
            canCollapseToBubble = canCollapseToBubble,
            activeDownloadsCount = activeDownloadsCount,
            chromeContext = chromeContext,
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("page-scoped-menu"),
        verticalArrangement = Arrangement.spacedBy(if (isPopoverMode) 9.dp else 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                modifier = Modifier.size(34.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    com.flowlynx.ui.theme.WorkspaceGlyph(
                        token = workspaceEmoji,
                        isPrivate = isPrivate,
                        size = 18.dp,
                    )
                }
            }
            Text(
                text = workspaceName.ifBlank { "Workspace" },
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (isPrivate) PrivateModeBadge()
            Surface(
                onClick = {
                    haptics.tap()
                    onCloseMenu()
                },
                modifier = Modifier
                    .size(36.dp)
                    .testTag("page-menu-close")
                    .semantics { contentDescription = "Close menu" },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = FlowlynxIcons.Close,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        val quickChunkSize = if (chromeContext == ScopedMenus.PageMenuChromeContext.ZEN_SIDEBAR && model.quickActions.size <= 2) {
            model.quickActions.size.coerceAtLeast(1)
        } else {
            3
        }
        val horizontalZenPair = chromeContext == ScopedMenus.PageMenuChromeContext.ZEN_SIDEBAR && model.quickActions.size <= 2
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(if (isPopoverMode) 6.dp else 8.dp),
        ) {
            for (rowItems in model.quickActions.chunked(quickChunkSize)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(if (isPopoverMode) 6.dp else 8.dp),
                ) {
                    for (item in rowItems) {
                        val isNewTabTile = item.id == ScopedMenus.PageQuickActionId.NEW_TAB
                        val isPrivateTile = item.id == ScopedMenus.PageQuickActionId.PRIVATE
                        val tileBg = when {
                            isNewTabTile || item.active -> MaterialTheme.colorScheme.primaryContainer
                            isPrivateTile -> MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.surfaceContainerLow
                        }
                        val tileFg = when {
                            isNewTabTile || item.active -> MaterialTheme.colorScheme.onPrimaryContainer
                            isPrivateTile -> MaterialTheme.colorScheme.onSecondaryContainer
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        val effectiveFg = if (item.enabled) tileFg else tileFg.copy(alpha = 0.38f)
                        val tileIcon = when (item.id) {
                            ScopedMenus.PageQuickActionId.NEW_TAB -> FlowlynxIcons.Add
                            ScopedMenus.PageQuickActionId.PRIVATE -> FlowlynxIcons.ShieldLock
                            ScopedMenus.PageQuickActionId.BUBBLE -> FlowlynxIcons.BubbleChart
                            ScopedMenus.PageQuickActionId.RELOAD -> FlowlynxIcons.Refresh
                            ScopedMenus.PageQuickActionId.PIN -> FlowlynxIcons.PushPin
                            ScopedMenus.PageQuickActionId.COPY_URL -> FlowlynxIcons.ContentCopy
                        }
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = if (horizontalZenPair) 48.dp else if (isPopoverMode) 54.dp else 60.dp)
                                .testTag("page-quick-${item.id.name.lowercase()}")
                                .clickable(enabled = item.enabled, role = Role.Button) {
                                    when (item.id) {
                                        ScopedMenus.PageQuickActionId.NEW_TAB -> {
                                            haptics.confirm()
                                            onNewTab()
                                        }
                                        ScopedMenus.PageQuickActionId.PRIVATE -> {
                                            haptics.tap()
                                            onNewPrivateTab()
                                        }
                                        ScopedMenus.PageQuickActionId.BUBBLE -> {
                                            haptics.tap()
                                            onCollapseToBubble()
                                        }
                                        ScopedMenus.PageQuickActionId.RELOAD -> {
                                            haptics.tap()
                                            onReload()
                                        }
                                        ScopedMenus.PageQuickActionId.PIN -> {
                                            haptics.confirm()
                                            onTogglePin()
                                        }
                                        ScopedMenus.PageQuickActionId.COPY_URL -> {
                                            haptics.confirm()
                                            onCopyUrl()
                                        }
                                    }
                                }
                                .semantics { contentDescription = item.contentDescription },
                            shape = RoundedCornerShape(if (isPopoverMode) 16.dp else 20.dp),
                            color = tileBg,
                            contentColor = effectiveFg,
                        ) {
                            if (horizontalZenPair) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = tileIcon,
                                        contentDescription = null,
                                        tint = effectiveFg,
                                        modifier = Modifier.size(19.dp).clearAndSetSemantics {},
                                    )
                                    Text(
                                        text = item.label,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.ExtraBold,
                                            letterSpacing = 0.sp,
                                        ),
                                        color = effectiveFg,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            } else {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 6.dp, vertical = if (isPopoverMode) 7.dp else 9.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                                ) {
                                    Icon(
                                        imageVector = tileIcon,
                                        contentDescription = null,
                                        tint = effectiveFg,
                                        modifier = Modifier.size(20.dp).clearAndSetSemantics {},
                                    )
                                    Text(
                                        text = item.label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.ExtraBold,
                                            letterSpacing = 0.sp,
                                        ),
                                        color = effectiveFg,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(if (isPopoverMode) 6.dp else 7.dp),
        ) {
            for (panel in model.panels) {
                val panelIcon = when (panel.id) {
                    ScopedMenus.PagePanelId.HISTORY -> FlowlynxIcons.History
                    ScopedMenus.PagePanelId.DOWNLOADS -> FlowlynxIcons.Download
                    ScopedMenus.PagePanelId.EXTENSIONS -> FlowlynxIcons.Extension
                    ScopedMenus.PagePanelId.MOVE_TAB -> FlowlynxIcons.DriveFileMove
                    ScopedMenus.PagePanelId.SITE_SETTINGS -> FlowlynxIcons.Tune
                    ScopedMenus.PagePanelId.SETTINGS -> FlowlynxIcons.Settings
                }
                ScopedMenuPanelRow(
                    label = panel.label,
                    badge = panel.badge,
                    detail = panel.detail,
                    enabled = panel.enabled,
                    destructive = panel.destructive,
                    badgeAccent = panel.id == ScopedMenus.PagePanelId.EXTENSIONS ||
                        panel.id == ScopedMenus.PagePanelId.DOWNLOADS,
                    leadingIcon = panelIcon,
                    contentDescriptionText = panel.contentDescription,
                    modifier = Modifier.testTag("page-panel-${panel.id.name.lowercase()}"),
                    onClick = {
                        when (panel.id) {
                            ScopedMenus.PagePanelId.HISTORY -> onOpenHistory()
                            ScopedMenus.PagePanelId.DOWNLOADS -> onOpenDownloads()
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
                .heightIn(min = 50.dp)
                .testTag("page-desktop-site-row")
                .toggleable(
                    value = model.desktopSiteChecked,
                    enabled = model.desktopSiteEnabled,
                    role = Role.Switch,
                    onValueChange = { next ->
                        haptics.toggle(next)
                        onToggleDesktopSite(next)
                    },
                )
                .semantics {
                    contentDescription = "Desktop site"
                    stateDescription = if (model.desktopSiteChecked) "ON" else "OFF"
                },
            shape = RoundedCornerShape(radii.actionRow),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = FlowlynxIcons.DesktopWindows,
                    contentDescription = null,
                    tint = if (model.desktopSiteEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                    },
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Desktop site",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                    color = if (model.desktopSiteEnabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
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
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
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

        // Tactile Global Text Scale (Zoom) row: - / 100% (tap to reset) / +
        val zoomSanitized = AppPreferences.sanitizePageZoomFactor(pageZoomFactor)
        val zoomLabel = AppPreferences.formatPageZoomPercent(zoomSanitized)
        val canZoomOut = zoomSanitized > AppPreferences.MIN_PAGE_ZOOM_FACTOR + 0.001f
        val canZoomIn = zoomSanitized < AppPreferences.MAX_PAGE_ZOOM_FACTOR - 0.001f
        val isDefaultZoom = kotlin.math.abs(zoomSanitized - AppPreferences.DEFAULT_PAGE_ZOOM_FACTOR) < 0.001f
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .testTag("page-zoom-row"),
            shape = RoundedCornerShape(radii.actionRow),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Text zoom",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Surface(
                    onClick = {
                        if (canZoomOut) {
                            haptics.tick()
                            onPageZoomChange(AppPreferences.stepPageZoomFactor(zoomSanitized, -1))
                        }
                    },
                    enabled = canZoomOut,
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("page-zoom-minus")
                        .semantics { contentDescription = "Decrease text zoom" },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (canZoomOut) 1f else 0.38f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("−", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                    }
                }
                Surface(
                    onClick = {
                        haptics.tick()
                        onPageZoomChange(AppPreferences.DEFAULT_PAGE_ZOOM_FACTOR)
                    },
                    enabled = !isDefaultZoom,
                    modifier = Modifier
                        .height(34.dp)
                        .testTag("page-zoom-reset")
                        .semantics { contentDescription = "Reset text zoom to 100%" },
                    shape = CircleShape,
                    color = if (isDefaultZoom) {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    contentColor = if (isDefaultZoom) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = zoomLabel,
                            style = FlowlynxMonoStyle.copy(fontWeight = FontWeight.ExtraBold),
                        )
                    }
                }
                Surface(
                    onClick = {
                        if (canZoomIn) {
                            haptics.tick()
                            onPageZoomChange(AppPreferences.stepPageZoomFactor(zoomSanitized, +1))
                        }
                    },
                    enabled = canZoomIn,
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("page-zoom-plus")
                        .semantics { contentDescription = "Increase text zoom" },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (canZoomIn) 1f else 0.38f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("+", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                    }
                }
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
    val haptics = rememberFlowlynxHaptics()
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
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = model.headerTitle.uppercase(),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Text(
                        text = model.countLabel,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                        maxLines = 1,
                    )
                }
            }

            for (action in model.actions) {
                val actionIcon = when (action.id) {
                    ScopedMenus.OverviewActionId.SELECT_BATCH -> FlowlynxIcons.Checklist
                    ScopedMenus.OverviewActionId.MANAGE_WORKSPACES -> FlowlynxIcons.Palette
                    ScopedMenus.OverviewActionId.CLOSE_ALL -> FlowlynxIcons.DeleteSweep
                }
                ScopedMenuPanelRow(
                    label = action.label,
                    badge = action.badge,
                    detail = action.detail,
                    enabled = action.enabled,
                    destructive = action.destructive,
                    highlighted = action.id == ScopedMenus.OverviewActionId.SELECT_BATCH,
                    leadingIcon = actionIcon,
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

            Spacer(Modifier.height(2.dp))

            for (panel in model.panels) {
                val panelIcon = when (panel.id) {
                    ScopedMenus.OverviewPanelId.HISTORY -> FlowlynxIcons.History
                    ScopedMenus.OverviewPanelId.EXTENSIONS -> FlowlynxIcons.Extension
                    ScopedMenus.OverviewPanelId.SETTINGS -> FlowlynxIcons.Settings
                }
                ScopedMenuPanelRow(
                    label = panel.label,
                    badge = panel.badge,
                    detail = panel.detail,
                    enabled = panel.enabled,
                    destructive = panel.destructive,
                    badgeAccent = panel.id == ScopedMenus.OverviewPanelId.EXTENSIONS,
                    leadingIcon = panelIcon,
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
