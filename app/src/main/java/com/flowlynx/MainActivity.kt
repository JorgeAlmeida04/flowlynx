package com.flowlynx

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.flowlynx.browser.extensions.ExtensionsPanel
import com.flowlynx.browser.extensions.ExtensionsPanelState
import com.flowlynx.browser.menu.BrowserSurfaceSheet
import com.flowlynx.browser.menu.preferenceSummary
import com.flowlynx.browser.panels.ExpressiveChoiceList
import com.flowlynx.browser.panels.ExpressiveDestructivePill
import com.flowlynx.browser.panels.ExpressivePanelEntry
import com.flowlynx.browser.panels.ExpressivePanelHeader
import com.flowlynx.browser.panels.ExpressiveTonalCard
import com.flowlynx.browser.settings.HandlePositionSettingsContent
import com.flowlynx.browser.settings.SettingsNavigation
import com.flowlynx.browser.settings.SettingsPanel
import com.flowlynx.browser.settings.SettingsRoute
import com.flowlynx.browser.tabs.rememberOverviewMotionEnabled
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.FragmentActivity
import androidx.core.view.doOnLayout
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import com.flowlynx.browser.recovery.ProcessStartup
import com.flowlynx.browser.recovery.StartupStatus
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.lifecycleScope
import com.flowlynx.browser.extensions.ExtensionConsent
import com.flowlynx.browser.extensions.ExtensionInstaller
import com.flowlynx.browser.extensions.ExtensionPopupGuard
import com.flowlynx.browser.extensions.ExtensionPopupSheet
import com.flowlynx.browser.settings.PoolSettingsRow
import com.flowlynx.browser.settings.DesktopSettingsRow
import com.flowlynx.browser.settings.SearchSettingsRow
import com.flowlynx.browser.settings.ClearBrowsingDataRow
import com.flowlynx.browser.storage.BrowsingDataPurge
import com.flowlynx.browser.permissions.SitePermissions
import com.flowlynx.browser.permissions.SiteSettingsRow
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.storage.SafeNavigationUrl
import com.flowlynx.browser.toolbar.DockCallbacks
import com.flowlynx.browser.toolbar.DockGestures
import com.flowlynx.browser.toolbar.DockState
import com.flowlynx.browser.toolbar.DockTabEntry
import com.flowlynx.browser.toolbar.NavigationDockConfig
import com.flowlynx.browser.toolbar.SideRail
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import kotlin.coroutines.resume
import com.flowlynx.browser.tabs.OverviewMotion
import com.flowlynx.browser.tabs.TabSessionCoordinator
import com.flowlynx.browser.tabs.TabPreviewCache
import com.flowlynx.browser.tabs.TabsSheet
import com.flowlynx.browser.history.HistoryInspector
import com.flowlynx.browser.history.HistorySheet
import com.flowlynx.browser.toolbar.ToolbarFragment
import com.flowlynx.browser.toolbar.ToolbarListener
import com.flowlynx.browser.workspaces.WorkspaceSheet
import com.google.android.material.color.DynamicColors
import com.google.android.material.snackbar.Snackbar
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import androidx.core.view.doOnPreDraw

class MainActivity : FragmentActivity(), ToolbarListener, FlowlynxApp.UiCallbacks {

    private lateinit var coordinator: FlowlynxApp
    private lateinit var geckoView: GeckoView
    private var pullToRefreshHost: com.flowlynx.browser.toolbar.PullToRefreshHost? = null
    private var activePageScrollY: Int = 0
    private var geckoTouchCanScrollUp: Boolean = false
    private var geckoTouchGeneration: Long = 0L
    private var startupStatusDelayRunnable: Runnable? = null

    private fun ensureGeckoView(): GeckoView {
        if (::geckoView.isInitialized) return geckoView
        val mainCol = findViewById<android.widget.LinearLayout>(R.id.main_column)
        val view = object : GeckoView(this) {
            override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
                val action = event.actionMasked
                if (session == null) return false
                if (action == android.view.MotionEvent.ACTION_DOWN) {
                    val gen = ++geckoTouchGeneration
                    // Fail-safe until Gecko confirms the hit-tested scroll container is at top.
                    geckoTouchCanScrollUp = true
                    onTouchEventForDetailResult(event).accept(
                        { detail ->
                            if (gen == geckoTouchGeneration) {
                                val canScrollTop = detail == null ||
                                    (detail.scrollableDirections() and org.mozilla.geckoview.PanZoomController.SCROLLABLE_FLAG_TOP) != 0 ||
                                    detail.handledResult() == org.mozilla.geckoview.PanZoomController.INPUT_RESULT_HANDLED_CONTENT
                                geckoTouchCanScrollUp = canScrollTop
                                if (canScrollTop) {
                                    pullToRefreshHost?.cancelActiveDrag()
                                }
                            }
                        },
                        { _ ->
                            if (gen == geckoTouchGeneration) {
                                geckoTouchCanScrollUp = true
                            }
                        },
                    )
                    return true
                }
                if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
                    geckoTouchGeneration++
                    geckoTouchCanScrollUp = false
                }
                return super.onTouchEvent(event)
            }
        }.apply {
            id = R.id.my_geckoview
            val darkUi = isResolvedDarkUi(composeThemeMode)
            val surfaceArgb = com.flowlynx.ui.theme.surfaceColorForTheme(
                composeWorkspaceTheme,
                composeWorkspacePrivate,
                darkUi,
            )
            coverUntilFirstPaint(surfaceArgb)
            setBackgroundColor(surfaceArgb)
        }
        val ptrHost = com.flowlynx.browser.toolbar.PullToRefreshHost(
            context = this,
            canPull = {
                val activeUrl = runCatching { coordinator.activeTabOrNull()?.currentUrl }.getOrNull()
                com.flowlynx.browser.toolbar.PullToRefreshPolicy.isEligible(
                    scrollY = activePageScrollY,
                    hasSession = ::geckoView.isInitialized && geckoView.session != null,
                    isFullscreen = contentFullscreen,
                    isSplitMode = isSplitModeActive(),
                    isEmptySurface = emptyCanvasTitle != null,
                    modalOpen = activeContextMenu != null ||
                        pageMenuVisible ||
                        visibleSheet() != null ||
                        tabOverviewOverlay?.isVisible == true ||
                        compactModalDepth > 0 ||
                        (::toolbarFragment.isInitialized && toolbarFragment.isExpanded()),
                    isReloadableUrl = SafeNavigationUrl.produce(activeUrl) != null,
                    canContentScrollUp = geckoTouchCanScrollUp,
                )
            },
            onTriggerReload = {
                if (browserActionsReady() && coordinator.reloadActiveTab()) {
                    attachActiveSession()
                    refreshToolbar()
                } else {
                    pullToRefreshHost?.setRefreshing(false)
                }
            },
            canFullscreenSwipeExit = { startYPx, viewportHeightPx ->
                val tab = runCatching { coordinator.activeTabOrNull() }.getOrNull()
                val hasMedia = tab != null && runCatching { coordinator.hasActiveMediaSessionForTab(tab.id) }.getOrDefault(false)
                com.flowlynx.browser.toolbar.FullscreenPolicy.isFullscreenSwipeExitEligible(
                    isContentFullscreen = contentFullscreen && tab?.isFullscreen == true,
                    isInPictureInPicture = isInPictureInPictureMode,
                    hasActiveMediaSession = hasMedia,
                    currentUrl = tab?.currentUrl,
                    startYPx = startYPx,
                    viewportHeightPx = viewportHeightPx,
                    density = resources.displayMetrics.density,
                )
            },
            onFullscreenSwipeExit = {
                if (browserActionsReady() && coordinator.isActiveTabFullscreen()) {
                    try {
                        coordinator.exitActiveFullscreen()
                    } catch (_: Exception) {
                        syncFullscreenPresentation(forceFullscreen = false)
                    }
                }
            },
        )
        val darkUi = isResolvedDarkUi(composeThemeMode)
        val tokens = com.flowlynx.browser.workspaces.WorkspaceTheme.deriveTonalTokens(
            theme = composeWorkspaceTheme,
            isPrivate = composeWorkspacePrivate,
            isDark = darkUi,
        )
        ptrHost.updatePalette(
            containerArgb = tokens.primaryContainer,
            accentArgb = tokens.primary,
            borderArgb = tokens.outlineVariant,
        )
        ptrHost.addView(
            view,
            android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        val lp = android.widget.LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f,
        )
        mainCol.addView(ptrHost, lp)
        pullToRefreshHost = ptrHost
        geckoView = view
        return view
    }

    private fun ensureRecoveryCard(): View? {
        emptyRecoveryCard?.let { return it }
        val mainCol = findViewById<android.widget.LinearLayout>(R.id.main_column) ?: return null
        val card = layoutInflater.inflate(R.layout.view_empty_recovery_card, mainCol, false)
        emptyRecoveryCard = card
        recoveryText = card.findViewById(R.id.empty_recovery_text)
        recoveryRetry = card.findViewById(R.id.btn_recovery_retry)
        recoveryCached = card.findViewById(R.id.btn_recovery_cached)
        card.findViewById<android.view.View>(R.id.btn_recovery_close)?.setOnClickListener {
            if (browserActionsReady()) {
                val ws = coordinator.activeWorkspace()
                if (ws.activeTabOrNull() != null) {
                    coordinator.closeTab(ws.activeTabIndex)
                    attachActiveSession()
                    refreshToolbar()
                    showUndoSnackbar()
                }
            }
        }
        card.findViewById<android.view.View>(R.id.btn_recovery_retry)?.setOnClickListener {
            onRecoveryRetryClicked()
        }
        card.findViewById<android.view.View>(R.id.btn_recovery_cached)?.setOnClickListener {
            onRecoveryCachedClicked()
        }
        if (::toolbarFragment.isInitialized) {
            toolbarFragment.hostRecoveryCard(card)
        }
        return card
    }
    private lateinit var toolbarFragment: ToolbarFragment
    private var frame0PillShell: View? = null
    private var pendingFrame0Expand: Boolean = false

    /**
     * Ultra-lightweight native Android Frame-0 chrome capsule (zero Compose, zero FragmentManager,
     * zero GeckoView) so initial display paints in single-digit milliseconds before ToolbarFragment
     * mounts on the very next frame.
     */
    private fun installFrame0PillShell() {
        val container = findViewById<android.widget.FrameLayout>(R.id.toolbar_fragment) ?: return
        if (frame0PillShell != null) return
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val darkUi = isResolvedDarkUi(composeThemeMode)
        val isWide = isWideLayout()
        val bgColor = if (darkUi) 0xFF1F222A.toInt() else 0xFFF1F3F9.toInt()
        val strokeColor = if (darkUi) 0x33FFFFFF else 0x1F1A1C24
        val pill = View(this).apply {
            isSaveEnabled = false
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = 28f * density
                setColor(bgColor)
                setStroke((1f * density).roundToInt().coerceAtLeast(1), strokeColor)
            }
            elevation = 6f * density
            setOnClickListener {
                pendingFrame0Expand = true
            }
        }
        val lp = if (isWide) {
            val w = (54f * density).roundToInt()
            val h = (260f * density).roundToInt()
            val edgeMargin = (14f * density).roundToInt()
            val gravity = (if (isZenSidebarDockedRight()) android.view.Gravity.RIGHT else android.view.Gravity.LEFT) or android.view.Gravity.CENTER_VERTICAL
            android.widget.FrameLayout.LayoutParams(w, h, gravity).apply {
                leftMargin = edgeMargin
                rightMargin = edgeMargin
            }
        } else {
            val h = (56f * density).roundToInt()
            val horiz = (16f * density).roundToInt()
            val bottom = (22f * density).roundToInt()
            android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h, android.view.Gravity.BOTTOM).apply {
                leftMargin = horiz
                rightMargin = horiz
                bottomMargin = bottom
            }
        }
        container.addView(pill, lp)
        frame0PillShell = pill
    }

    private fun ensureToolbarFragmentMounted(): ToolbarFragment {
        if (::toolbarFragment.isInitialized) return toolbarFragment
        val existing = supportFragmentManager.findFragmentById(R.id.toolbar_fragment) as? ToolbarFragment
        val frag = existing ?: ToolbarFragment().also { created ->
            supportFragmentManager.beginTransaction()
                .add(R.id.toolbar_fragment, created)
                .commitNowAllowingStateLoss()
        }
        toolbarFragment = frag
        frag.listener = this
        frag.onExpandedChanged = { isExpanded ->
            urlEditorExpanded = isExpanded
            if (isExpanded && browserActionsReady()) {
                coordinator.warmSearchEngineForFocus(isPrivate = coordinator.activeWorkspace().isPrivate)
            }
        }
        urlEditorExpanded = frag.isUrlExpanded()
        frag.updateAppearance(composeThemeMode, composeExtraExpressiveRadii)
        activeRecoveryCardState?.let(frag::updateRecoveryCard)
        frag.modalActive = {
            activeContextMenu != null || pageMenuVisible || visibleSheet() != null || tabOverviewOverlay?.isVisible == true || compactModalDepth > 0 || !hasWindowFocus() || supportFragmentManager.isStateSaved
        }
        frag.editorBlocked = {
            activeContextMenu != null || pageMenuVisible || visibleSheet() != null || tabOverviewOverlay?.isVisible == true || compactModalDepth > 0 || supportFragmentManager.isStateSaved
        }
        frag.onHandlePosition = { side, height ->
            lifecycleScope.launch {
                try {
                    coordinator.appPreferences?.setHandlePosition(side, height)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
        frag.onBubbleExpanded = {
            if (zenSidebarCollapsedToBubble &&
                isWideLayout() &&
                wideTabLayoutMode == AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR
            ) {
                zenSidebarCollapsedToBubble = false
                val visibleSplit = resolveCurrentSplitLayout()
                val viewportWidthDp = currentViewportWidthDp()
                val clampedSidebarDp = com.flowlynx.browser.toolbar.ZenSidebarPolicy.clampSidebarWidthDp(
                    requestedDp = zenSidebarWidthDp,
                    viewportWidthDp = viewportWidthDp,
                )
                val autoTucked = visibleSplit != null &&
                    com.flowlynx.browser.split.SplitScreenPolicy.shouldAutoTuckSidebar(
                        visiblePaneCount = visibleSplit.visibleTabIds.size,
                        windowWidthDp = viewportWidthDp,
                        sidebarWidthDp = clampedSidebarDp,
                        splitAxis = visibleSplit.axis,
                    )
                if (!autoTucked) {
                    zenSidebarOpen = true
                    applyAdaptiveLayout()
                    true
                } else {
                    false
                }
            } else {
                zenSidebarCollapsedToBubble = false
                false
            }
        }
        frag.setStartupReady(coordinator.isStartupReady)
        frag.updateUrlText(coordinator.activeTabOrNull()?.currentUrl ?: "")
        frag.updateToolbarButtons(
            coordinator.activeWorkspace().emoji,
            coordinator.visibleTabCount(),
            coordinator.activeWorkspace().theme,
            coordinator.activeWorkspace().isPrivate,
            coordinator.activeWorkspace().name,
        )
        frame0PillShell?.let { shell ->
            val targetView = frag.view
            if (targetView != null) {
                targetView.post {
                    (shell.parent as? ViewGroup)?.removeView(shell)
                    if (frame0PillShell === shell) frame0PillShell = null
                }
            } else {
                (shell.parent as? ViewGroup)?.removeView(shell)
                frame0PillShell = null
            }
        }
        if (pendingFrame0Expand) {
            pendingFrame0Expand = false
            frag.view?.post { if (::toolbarFragment.isInitialized) toolbarFragment.focusUrlInput() }
        }
        return frag
    }
    private var overviewPreviewRefresh: Job? = null
    private var startupCompose: ComposeView? = null
    private var fastSetupCompose: ComposeView? = null
    private var fastSetupSettingUp by mutableStateOf(false)
    private var fastSetupCompleting: Boolean = false
    private var externalDispatchJob: Job? = null
    private var pendingExternalPrompt: com.google.android.material.bottomsheet.BottomSheetDialogFragment? = null
    private fun browserActionsReady(): Boolean =
        ::coordinator.isInitialized && coordinator.isStartupReady && coordinator.ownsUi(this)

    override fun onUiReplaced() {
        detachRuntimeOrientationDelegate()
        overviewPreviewRefresh?.cancel()
        overviewPreviewRefresh = null
        interruptSitePermission()
        dismissContextMenu()
        removeTransientNavigation()
        dismissUndoSnackbar()
        refreshDrawerNavigation = null
        if (::geckoView.isInitialized) {
            runCatching { geckoView.session?.setActive(false) }
            runCatching { geckoView.releaseSession() }
        }
        releaseSecondarySplitViews(deactivateSessions = true)
    }

    private var composeWorkspaceTheme by mutableStateOf(com.flowlynx.browser.workspaces.WorkspaceTheme.THEME_SYSTEM)
    private var composeWorkspacePrivate by mutableStateOf(false)
    private var composeThemeMode by mutableStateOf(AppPreferences.DEFAULT_THEME_MODE)
    private var composeExtraExpressiveRadii by mutableStateOf(AppPreferences.DEFAULT_EXTRA_EXPRESSIVE_RADII)

    private fun isSystemDarkUi(): Boolean =
        resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    private fun isResolvedDarkUi(themeMode: String = composeThemeMode): Boolean =
        com.flowlynx.ui.theme.resolveDarkTheme(themeMode, isSystemDarkUi())

    /** Read fast cached non-sensitive appearance before first composition (zero Main-thread DataStore blocking). */
    private fun hydrateInitialAppearance() {
        val (mode, radii) = coordinator.readCachedAppearance()
        composeThemeMode = AppPreferences.resolveThemeMode(mode)
        composeExtraExpressiveRadii = radii
        val (iconVariant, iconDark) = coordinator.readCachedAppIcon()
        composeAppIconVariant = com.flowlynx.browser.settings.AppIconPolicy.sanitizeVariant(iconVariant)
        composeAppIconDark = iconDark
    }

    private fun createSurfaceSheet(
        theme: String,
        isPrivate: Boolean,
        onDismissed: () -> Unit,
        fullHeight: Boolean = true,
        scrollable: Boolean = true,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ): BrowserSurfaceSheet = BrowserSurfaceSheet(
        theme = theme,
        private = isPrivate,
        onDismissed = {
            onDismissed()
            window.decorView.post {
                if (!isFinishing && !isDestroyed) {
                    updatePictureInPictureParams()
                    refreshActiveMediaChip()
                    refreshUpgradeBubblePill()
                }
            }
        },
        fullHeight = fullHeight,
        scrollable = scrollable,
        themeMode = composeThemeMode,
        extraExpressiveRadii = composeExtraExpressiveRadii,
        themeProvider = { composeWorkspaceTheme },
        themeModeProvider = { composeThemeMode },
        extraExpressiveRadiiProvider = { composeExtraExpressiveRadii },
        content = content,
    )

    private var contentFullscreen: Boolean = false
    private var lastAppliedOrientation: Int = android.content.res.Configuration.ORIENTATION_UNDEFINED
    private var orientationBeforePip: Int = android.content.res.Configuration.ORIENTATION_UNDEFINED
    private var lastDisplayRotation: Int = -1
    private var orientationLockedByContent: Boolean = false
    private var orientationSyncRunnable: Runnable? = null
    private var displayManagerListener: android.hardware.display.DisplayManager.DisplayListener? = null
    private var runtimeOrientationDelegate: org.mozilla.geckoview.OrientationController.OrientationDelegate? = null
    private var dismissedUndoDeadline: Long = -1L
    private var urlEditorExpanded by mutableStateOf(false)
    private var wideTabLayoutMode by mutableStateOf(AppPreferences.DEFAULT_WIDE_TAB_LAYOUT_MODE)
    private var zenSidebarWidthDp by mutableFloatStateOf(AppPreferences.DEFAULT_ZEN_SIDEBAR_WIDTH_DP)
    private var zenSidebarOpen by mutableStateOf(false)
    private var zenSidebarCollapsedToBubble: Boolean = false
    private var activeHingeOrientation = com.flowlynx.browser.split.SplitScreenPolicy.HingeOrientation.NONE
    private var zenSidebarUrlExpandedState by mutableStateOf(false)
    private var zenSidebarUrlExpanded: Boolean
        get() = zenSidebarUrlExpandedState
        set(value) {
            val effective = value && isZenSidebarDocked()
            zenSidebarUrlExpandedState = effective
            if (effective) {
                ensureZenCommandSearchOverlay()?.visibility = View.VISIBLE
            } else {
                zenCommandSearchOverlay?.visibility = View.GONE
            }
        }
    private var zenSidebarUrlFocusNonce by mutableLongStateOf(0L)
    private var zenSidebarRevision by mutableIntStateOf(0)
    private var zenGhostDragPreview by mutableStateOf<com.flowlynx.browser.toolbar.ZenSidebarPolicy.GhostDragPreview?>(null)
    private var zenSidebarHost: ComposeView? = null
    private var zenGhostOverlay: ComposeView? = null
    private var zenCommandSearchOverlay: ComposeView? = null
    private var activeContextMenu by mutableStateOf<com.flowlynx.browser.menu.ActiveContextMenu?>(null)
    private var contextMenuOverlayView: ComposeView? = null
    /** PR 4: per-workspace RAM-only split groups (strict workspace isolation; never persisted). */
    private val workspaceSplitGroups: MutableMap<java.util.UUID, com.flowlynx.browser.split.SplitScreenPolicy.SplitGroup> = mutableMapOf()
    private var splitGhostPreview by mutableStateOf<com.flowlynx.browser.split.SplitScreenPolicy.SplitDividerGhost?>(null)
    private var splitChromeState by mutableStateOf(com.flowlynx.browser.split.SplitChromeUiState())
    private var splitGeckoView1: GeckoView? = null
    private var splitGeckoView2: GeckoView? = null
    private var splitChromeOverlayView: ComposeView? = null
    private var lastSafeInsets: androidx.core.graphics.Insets = androidx.core.graphics.Insets.NONE

    private fun currentMaxSplitPanes(): Int =
        com.flowlynx.browser.split.SplitScreenPolicy.maxPanesForWindowDp(
            windowWidthDp = currentViewportWidthDp(),
            windowHeightDp = currentViewportHeightDp(),
            hingeOrientation = activeHingeOrientation,
        )

    private fun resolveCurrentSplitLayout(): com.flowlynx.browser.split.SplitScreenPolicy.VisibleSplitLayout? {
        if (!::coordinator.isInitialized) return null
        val ws = runCatching { coordinator.activeWorkspace() }.getOrNull() ?: return null
        val validIds = ws.tabs.filterNot { it.pendingDelete || it.pendingDismiss }.map { it.id }.toSet()
        val reconciled = com.flowlynx.browser.split.SplitScreenPolicy.reconcileStoredGroup(
            group = workspaceSplitGroups[ws.id],
            workspaceId = ws.id,
            validWorkspaceTabIds = validIds,
        )
        if (reconciled == null) {
            workspaceSplitGroups.remove(ws.id)
            return null
        }
        workspaceSplitGroups[ws.id] = reconciled
        return com.flowlynx.browser.split.SplitScreenPolicy.resolveVisibleLayout(
            storedGroup = reconciled,
            workspaceId = ws.id,
            validWorkspaceTabIds = validIds,
            activeTabId = ws.activeTabOrNull()?.id,
            windowWidthDp = currentViewportWidthDp(),
            isFullscreen = contentFullscreen,
            windowHeightDp = currentViewportHeightDp(),
            hingeOrientation = activeHingeOrientation,
        )
    }

    private fun isSplitModeActive(): Boolean = resolveCurrentSplitLayout() != null

    private fun releaseSecondarySplitViews(deactivateSessions: Boolean) {
        val primarySession = if (::geckoView.isInitialized) runCatching { geckoView.session }.getOrNull() else null
        listOfNotNull(splitGeckoView1, splitGeckoView2).forEach { view ->
            val sess = runCatching { view.session }.getOrNull()
            if (deactivateSessions && sess != null && sess !== primarySession &&
                !(::coordinator.isInitialized && coordinator.shouldKeepSessionActiveInBackground(sess))
            ) {
                runCatching { sess.setActive(false) }
            }
            if (sess != null) {
                runCatching { view.releaseSession() }
            }
            view.visibility = View.GONE
        }
        splitChromeOverlayView?.visibility = View.GONE
        if (splitGhostPreview != null) {
            splitGhostPreview = null
            if (zenGhostDragPreview == null) zenGhostOverlay?.visibility = View.GONE
        }
        if (::coordinator.isInitialized) {
            coordinator.updateVisibleSplitPaneTabIds(emptySet())
        }
    }

    private fun focusSplitPaneByIndex(paneIndex: Int) {
        if (!browserActionsReady()) return
        val layout = resolveCurrentSplitLayout() ?: return
        val targetId = layout.visibleTabIds.getOrNull(paneIndex) ?: return
        val ws = coordinator.activeWorkspace()
        val fullIdx = ws.tabs.indexOfFirst { it.id == targetId && !it.pendingDelete && !it.pendingDismiss }
        if (fullIdx < 0) return
        if (fullIdx != ws.activeTabIndex) {
            zenSidebarUrlExpanded = false
            coordinator.switchToTab(fullIdx)
            attachActiveSession()
            refreshToolbar()
        }
    }

    private fun openTabInSplitView(targetTabId: java.util.UUID) {
        if (!browserActionsReady()) return
        val maxPanes = currentMaxSplitPanes()
        if (maxPanes < 2) return
        val ws = coordinator.activeWorkspace()
        val activeTab = ws.activeTabOrNull() ?: return
        if (ws.tabs.none { it.id == targetTabId && !it.pendingDelete && !it.pendingDismiss }) return
        val updated = com.flowlynx.browser.split.SplitScreenPolicy.addPane(
            current = workspaceSplitGroups[ws.id],
            workspaceId = ws.id,
            activeTabId = activeTab.id,
            newTabId = targetTabId,
            maxPanes = maxPanes,
        )
        if (updated != null) {
            workspaceSplitGroups[ws.id] = updated
            attachActiveSession()
            refreshToolbar()
        }
    }

    private fun dismissTabFromSplitView(tabId: java.util.UUID) {
        if (!browserActionsReady()) return
        val ws = coordinator.activeWorkspace()
        val updated = com.flowlynx.browser.split.SplitScreenPolicy.removePane(workspaceSplitGroups[ws.id], tabId)
        if (updated == null) {
            workspaceSplitGroups.remove(ws.id)
        } else {
            workspaceSplitGroups[ws.id] = updated
        }
        // If the dismissed tab was focused, focus the first remaining split pane.
        if (ws.activeTabOrNull()?.id == tabId && updated != null) {
            val nextId = updated.paneTabIds.firstOrNull()
            val nextIdx = nextId?.let { id -> ws.tabs.indexOfFirst { it.id == id && !it.pendingDelete && !it.pendingDismiss } } ?: -1
            if (nextIdx >= 0) coordinator.switchToTab(nextIdx)
        }
        attachActiveSession()
        refreshToolbar()
    }

    private fun openOrExpandSplitView() {
        if (!browserActionsReady()) return
        val maxPanes = currentMaxSplitPanes()
        if (maxPanes < 2) return
        val ws = coordinator.activeWorkspace()
        val activeTab = ws.activeTabOrNull() ?: return
        val existingIds = workspaceSplitGroups[ws.id]?.paneTabIds.orEmpty().toSet()
        val candidate = ws.tabs.firstOrNull { tab ->
            !tab.pendingDelete && !tab.pendingDismiss &&
                tab.id != activeTab.id && tab.id !in existingIds
        }
        if (candidate != null) {
            openTabInSplitView(candidate.id)
        } else {
            toastShort(getString(R.string.split_need_second_tab))
        }
    }

    private fun ensureSplitScreenViews() {
        if (splitViewsInitialized) return
        val contentViewport = findViewById<android.widget.FrameLayout>(R.id.content_viewport) ?: return
        splitViewsInitialized = true
        val surfaceArgb = com.flowlynx.ui.theme.surfaceColorForTheme(
            composeWorkspaceTheme,
            composeWorkspacePrivate,
            isResolvedDarkUi(composeThemeMode),
        )
        splitGeckoView1 = GeckoView(this).apply {
            visibility = View.GONE
            coverUntilFirstPaint(surfaceArgb)
            setBackgroundColor(surfaceArgb)
            setOnTouchListener { _, event ->
                if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                    focusSplitPaneByIndex(1)
                }
                false
            }
        }.also {
            contentViewport.addView(it, android.widget.FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        splitGeckoView2 = GeckoView(this).apply {
            visibility = View.GONE
            coverUntilFirstPaint(surfaceArgb)
            setBackgroundColor(surfaceArgb)
            setOnTouchListener { _, event ->
                if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                    focusSplitPaneByIndex(2)
                }
                false
            }
        }.also {
            contentViewport.addView(it, android.widget.FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        ensureGeckoView().setOnTouchListener { _, event ->
            if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN && isSplitModeActive()) {
                focusSplitPaneByIndex(0)
            }
            false
        }
        splitChromeOverlayView = ComposeView(this).apply {
            visibility = View.GONE
            isSaveEnabled = false
            setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setBrowserContent {
                com.flowlynx.browser.split.SplitScreenChromeOverlay(
                    state = splitChromeState,
                    callbacks = com.flowlynx.browser.split.SplitChromeCallbacks(
                        onFocusPane = ::focusSplitPaneByIndex,
                        onDismissPane = { paneIndex ->
                            val layout = resolveCurrentSplitLayout() ?: return@SplitChromeCallbacks
                            layout.visibleTabIds.getOrNull(paneIndex)?.let(::dismissTabFromSplitView)
                        },
                        onSwapPanes = { fromIdx, toIdx ->
                            if (!browserActionsReady()) return@SplitChromeCallbacks
                            val ws = coordinator.activeWorkspace()
                            val current = workspaceSplitGroups[ws.id] ?: return@SplitChromeCallbacks
                            val swapped = com.flowlynx.browser.split.SplitScreenPolicy.swapPanes(current, fromIdx, toIdx)
                            if (swapped != null) {
                                workspaceSplitGroups[ws.id] = swapped
                                attachActiveSession()
                                refreshToolbar()
                            }
                        },
                        onDividerGhostUpdate = { ghost ->
                            splitGhostPreview = ghost
                            if (ghost != null) {
                                ensureGhostOverlay()?.visibility = View.VISIBLE
                            } else if (zenGhostDragPreview == null) {
                                zenGhostOverlay?.visibility = View.GONE
                            }
                        },
                        onDividerGhostCommit = { commit ->
                            splitGhostPreview = null
                            if (zenGhostDragPreview == null) zenGhostOverlay?.visibility = View.GONE
                            if (!browserActionsReady()) return@SplitChromeCallbacks
                            val ws = coordinator.activeWorkspace()
                            val current = workspaceSplitGroups[ws.id] ?: return@SplitChromeCallbacks
                            when (commit) {
                                is com.flowlynx.browser.split.SplitScreenPolicy.SplitDividerCommit.CommitWeights -> {
                                    if (commit.weights.size == current.paneTabIds.size) {
                                        workspaceSplitGroups[ws.id] = current.copy(weights = commit.weights)
                                    } else {
                                        val visible = resolveCurrentSplitLayout()
                                        if (visible != null && commit.weights.size == visible.visibleTabIds.size) {
                                            val updatedWeights = current.weights.toMutableList()
                                            visible.visibleTabIds.forEachIndexed { visIdx, id ->
                                                val storedIdx = current.paneTabIds.indexOf(id)
                                                if (storedIdx in updatedWeights.indices) {
                                                    updatedWeights[storedIdx] = commit.weights[visIdx]
                                                }
                                            }
                                            workspaceSplitGroups[ws.id] = current.copy(
                                                weights = com.flowlynx.browser.split.SplitScreenPolicy.normalizeWeights(
                                                    updatedWeights,
                                                    current.paneTabIds.size,
                                                ),
                                            )
                                        }
                                    }
                                    applyAdaptiveLayout()
                                }
                                is com.flowlynx.browser.split.SplitScreenPolicy.SplitDividerCommit.DismissPane -> {
                                    val visible = resolveCurrentSplitLayout()
                                    visible?.visibleTabIds?.getOrNull(commit.paneIndex)?.let(::dismissTabFromSplitView)
                                }
                            }
                        },
                        onResetEqualWeights = {
                            if (!browserActionsReady()) return@SplitChromeCallbacks
                            val ws = coordinator.activeWorkspace()
                            val current = workspaceSplitGroups[ws.id] ?: return@SplitChromeCallbacks
                            workspaceSplitGroups[ws.id] = current.copy(
                                weights = com.flowlynx.browser.split.SplitScreenPolicy.equalWeights(current.paneTabIds.size),
                            )
                            applyAdaptiveLayout()
                        },
                    ),
                )
            }
        }
        contentViewport.addView(splitChromeOverlayView, android.widget.FrameLayout.LayoutParams(-1, -1))
    }

    private fun syncSplitScreenViews(
        visibleLayout: com.flowlynx.browser.split.SplitScreenPolicy.VisibleSplitLayout?,
        sidebarLeftMarginPx: Int,
        sidebarRightMarginPx: Int,
    ) {
        val mainCol = findViewById<View>(R.id.main_column) ?: return
        val mainLp = mainCol.layoutParams as? android.widget.FrameLayout.LayoutParams ?: return
        if (visibleLayout == null || visibleLayout.visibleTabIds.size < 2 || !browserActionsReady()) {
            if (splitViewsInitialized) releaseSecondarySplitViews(deactivateSessions = true)
            if (mainLp.width != ViewGroup.LayoutParams.MATCH_PARENT ||
                mainLp.height != ViewGroup.LayoutParams.MATCH_PARENT ||
                mainLp.leftMargin != 0 || mainLp.topMargin != 0 || mainLp.bottomMargin != 0
            ) {
                mainLp.width = ViewGroup.LayoutParams.MATCH_PARENT
                mainLp.height = ViewGroup.LayoutParams.MATCH_PARENT
                mainLp.leftMargin = 0
                mainLp.topMargin = 0
                mainLp.bottomMargin = 0
                mainCol.layoutParams = mainLp
            }
            if (browserActionsReady() && splitViewsInitialized) {
                attachSession(coordinator.activeTabOrNull()?.session)
            }
            return
        }
        ensureSplitScreenViews()

        val ws = coordinator.activeWorkspace()
        coordinator.updateVisibleSplitPaneTabIds(visibleLayout.visibleTabIds.toSet())

        val density = resources.displayMetrics.density.coerceAtLeast(0.1f)
        val windowWidthPx = currentViewportWidthPx().roundToInt().coerceAtLeast(1)
        val windowHeightPx = currentViewportHeightPx().roundToInt().coerceAtLeast(1)
        val insetLeft = if (sidebarLeftMarginPx > 0) 0 else lastSafeInsets.left
        val insetRight = if (sidebarRightMarginPx > 0) 0 else lastSafeInsets.right
        val insetTop = lastSafeInsets.top
        val insetBottom = lastSafeInsets.bottom
        val contentWidthPx = (windowWidthPx - sidebarLeftMarginPx - sidebarRightMarginPx - insetLeft - insetRight)
            .coerceAtLeast(1)
        val contentHeightPx = (windowHeightPx - insetTop - insetBottom).coerceAtLeast(1)
        val headerPx = (com.flowlynx.browser.split.SplitScreenPolicy.PANE_HEADER_HEIGHT_DP * density).roundToInt()
        val dividerPx = (com.flowlynx.browser.split.SplitScreenPolicy.DIVIDER_WIDTH_DP * density).roundToInt()
        val isTopBottom = visibleLayout.axis == com.flowlynx.browser.split.SplitScreenPolicy.SplitAxis.TOP_BOTTOM
        val bounds = com.flowlynx.browser.split.SplitScreenPolicy.computePaneHorizontalBoundsPx(
            weights = visibleLayout.weights,
            contentWidthPx = if (isTopBottom) contentHeightPx else contentWidthPx,
            dividerWidthPx = dividerPx,
        )

        // Resolve target live sessions for every visible split pane first.
        val paneViews = listOfNotNull(geckoView, splitGeckoView1, splitGeckoView2)
        val targetSessions = visibleLayout.visibleTabIds.map { tabId ->
            coordinator.ensureSessionForSplitPane(ws.id, tabId)
        }
        val targetSessionSet = targetSessions.filterNotNull().toSet()

        // Release-before-attach across all 3 GeckoViews so swapping panes never throws Already Attached.
        paneViews.forEachIndexed { idx, gv ->
            val current = runCatching { gv.session }.getOrNull()
            val desired = targetSessions.getOrNull(idx)
            if (current != null && current !== desired) {
                if (current !in targetSessionSet && !coordinator.shouldKeepSessionActiveInBackground(current)) {
                    runCatching { current.setActive(false) }
                }
                runCatching { gv.releaseSession() }
            }
        }
        updateSecureFlag()
        paneViews.forEachIndexed { idx, gv ->
            val desired = targetSessions.getOrNull(idx)
            if (desired != null) {
                val current = runCatching { gv.session }.getOrNull()
                if (current !== desired) {
                    runCatching { gv.setSession(desired) }.onFailure {
                        runCatching { gv.releaseSession() }
                        runCatching { gv.setSession(desired) }
                    }
                }
                runCatching { desired.setActive(true) }
            }
        }

        // Position Pane 0 (main_column)
        mainCol.setPadding(0, 0, 0, 0)
        if (isTopBottom) {
            val (pane0Top, pane0TotalH) = bounds[0]
            val pane0BodyH = (pane0TotalH - headerPx).coerceAtLeast(1)
            if (mainLp.width != contentWidthPx ||
                mainLp.height != pane0BodyH ||
                mainLp.leftMargin != insetLeft ||
                mainLp.topMargin != insetTop + pane0Top + headerPx ||
                mainLp.bottomMargin != 0
            ) {
                mainLp.width = contentWidthPx
                mainLp.height = pane0BodyH
                mainLp.leftMargin = insetLeft
                mainLp.topMargin = insetTop + pane0Top + headerPx
                mainLp.bottomMargin = 0
                mainCol.layoutParams = mainLp
            }
        } else {
            val (pane0Left, pane0Width) = bounds[0]
            if (mainLp.width != pane0Width ||
                mainLp.height != ViewGroup.LayoutParams.MATCH_PARENT ||
                mainLp.leftMargin != insetLeft + pane0Left ||
                mainLp.topMargin != insetTop + headerPx ||
                mainLp.bottomMargin != insetBottom
            ) {
                mainLp.width = pane0Width
                mainLp.height = ViewGroup.LayoutParams.MATCH_PARENT
                mainLp.leftMargin = insetLeft + pane0Left
                mainLp.topMargin = insetTop + headerPx
                mainLp.bottomMargin = insetBottom
                mainCol.layoutParams = mainLp
            }
        }

        // Position secondary panes (split_geckoview_1, split_geckoview_2)
        val secondaryViews = listOf(splitGeckoView1, splitGeckoView2)
        for (secIdx in secondaryViews.indices) {
            val paneIdx = secIdx + 1
            val gv = secondaryViews[secIdx] ?: continue
            if (paneIdx < bounds.size) {
                val lp = (gv.layoutParams as? android.widget.FrameLayout.LayoutParams)
                    ?: android.widget.FrameLayout.LayoutParams(contentWidthPx, ViewGroup.LayoutParams.MATCH_PARENT)
                if (isTopBottom) {
                    val (pTop, pTotalH) = bounds[paneIdx]
                    val pBodyH = (pTotalH - headerPx).coerceAtLeast(1)
                    if (lp.width != contentWidthPx ||
                        lp.height != pBodyH ||
                        lp.leftMargin != insetLeft ||
                        lp.topMargin != insetTop + pTop + headerPx ||
                        lp.bottomMargin != 0
                    ) {
                        lp.width = contentWidthPx
                        lp.height = pBodyH
                        lp.leftMargin = insetLeft
                        lp.topMargin = insetTop + pTop + headerPx
                        lp.bottomMargin = 0
                        gv.layoutParams = lp
                    }
                } else {
                    val (pLeft, pWidth) = bounds[paneIdx]
                    if (lp.width != pWidth ||
                        lp.height != ViewGroup.LayoutParams.MATCH_PARENT ||
                        lp.leftMargin != insetLeft + pLeft ||
                        lp.topMargin != insetTop + headerPx ||
                        lp.bottomMargin != insetBottom
                    ) {
                        lp.width = pWidth
                        lp.height = ViewGroup.LayoutParams.MATCH_PARENT
                        lp.leftMargin = insetLeft + pLeft
                        lp.topMargin = insetTop + headerPx
                        lp.bottomMargin = insetBottom
                        gv.layoutParams = lp
                    }
                }
                if (gv.visibility != View.VISIBLE) gv.visibility = View.VISIBLE
            } else {
                gv.visibility = View.GONE
            }
        }

        // Hide Start Page overlay during multi-pane split
        emptyCanvasView?.visibility = View.GONE

        // Update razor-thin focus bar + divider overlay state
        val headerItems = visibleLayout.visibleTabIds.mapIndexed { idx, tabId ->
            val tab = ws.tabs.firstOrNull { it.id == tabId }
            val (pStart, pSpan) = bounds[idx]
            com.flowlynx.browser.split.SplitPaneHeaderItem(
                paneIndex = idx,
                tabId = tabId.toString(),
                title = tab?.title.orEmpty(),
                domain = com.flowlynx.browser.toolbar.UrlPill.domainLabelFor(tab?.currentUrl.orEmpty()),
                isFocused = idx == visibleLayout.focusedPaneIndex,
                leftPx = if (isTopBottom) insetLeft else insetLeft + pStart,
                widthPx = if (isTopBottom) contentWidthPx else pSpan,
                topPx = if (isTopBottom) insetTop + pStart else insetTop,
                paneHeightPx = if (isTopBottom) pSpan else contentHeightPx,
            )
        }
        splitChromeState = com.flowlynx.browser.split.SplitChromeUiState(
            panes = headerItems,
            weights = visibleLayout.weights,
            topInsetPx = insetTop,
            bottomInsetPx = insetBottom,
            contentLeftInWindowPx = (sidebarLeftMarginPx + insetLeft).toFloat(),
            contentWidthPx = contentWidthPx,
            axis = visibleLayout.axis,
            contentTopInWindowPx = insetTop.toFloat(),
            contentHeightPx = contentHeightPx,
            floatingRailSide = if (sidebarLeftMarginPx == 0 && sidebarRightMarginPx == 0 &&
                !(::toolbarFragment.isInitialized && toolbarFragment.controlsHidden())
            ) {
                if (isZenSidebarDockedRight()) AppPreferences.SIDE_RAIL_RIGHT else AppPreferences.SIDE_RAIL_LEFT
            } else {
                null
            },
        )
        splitChromeOverlayView?.visibility = View.VISIBLE
        splitChromeOverlayView?.bringToFront()
    }

    private var activityUndoWrapper: android.widget.FrameLayout? = null
    private var splitViewsInitialized: Boolean = false
    private var extensionsQueriedOnStartup: Boolean = false

    private fun ensureActivityUndoHost() {
        if (activityUndoWrapper != null) return
        val root = findViewById<android.widget.FrameLayout>(R.id.root_horizontal) ?: return
        val wrapper = object : android.widget.FrameLayout(this) {
            private var acceptsUndoTouch = false
            override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
                if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                    val loc = IntArray(2)
                    val x = event.rawX.toInt()
                    val y = event.rawY.toInt()
                    val host = activityUndoHost
                    val banner = (0 until (host?.childCount ?: 0))
                        .mapNotNull { host?.getChildAt(it) }
                        .lastOrNull { it.isShown && it.width > 0 && it.height > 0 }
                    acceptsUndoTouch = if (banner != null) {
                        banner.getLocationOnScreen(loc)
                        x >= loc[0] && x <= loc[0] + banner.width &&
                            y >= loc[1] && y <= loc[1] + banner.height
                    } else {
                        false
                    }
                }
                val handled = acceptsUndoTouch && super.dispatchTouchEvent(event)
                if (event.actionMasked == android.view.MotionEvent.ACTION_UP || event.actionMasked == android.view.MotionEvent.ACTION_CANCEL) acceptsUndoTouch = false
                return handled
            }
        }.apply {
            isSaveEnabled = false
            addView(ComposeView(context).apply {
                isSaveEnabled = false
                setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setBrowserContent {
                    com.flowlynx.browser.toolbar.SafeChromeOverlay(preferRight = false) {
                        com.flowlynx.browser.toolbar.SafeUndoHost { activityUndoHost = it }
                    }
                }
            }, android.widget.FrameLayout.LayoutParams(-1, -1))
        }
        root.addView(wrapper, android.widget.FrameLayout.LayoutParams(-1, -1))
        activityUndoWrapper = wrapper
    }

    private fun showContextMenu(menu: com.flowlynx.browser.menu.ActiveContextMenu) {
        if (!browserActionsReady() || isFinishing || isDestroyed) return
        ensureContextMenuOverlay()
        activeContextMenu = menu
        contextMenuOverlayView?.visibility = View.VISIBLE
        contextMenuOverlayView?.bringToFront()
        syncModalAccessibilityIsolation()
    }

    private fun dismissContextMenu() {
        if (activeContextMenu == null && contextMenuOverlayView?.visibility != View.VISIBLE) return
        activeContextMenu = null
        contextMenuOverlayView?.visibility = View.GONE
        syncModalAccessibilityIsolation()
    }

    private var pageMenuOverlayView: ComposeView? = null
    private var pageMenuVisible by mutableStateOf(false)
    private var pageMenuChromeContext by mutableStateOf(
        com.flowlynx.browser.menu.ScopedMenus.PageMenuChromeContext.COMPACT_BOTTOM_PILL,
    )
    private var pageMenuDockRight by mutableStateOf(false)
    private var pageMenuSidebarWidthDp by mutableFloatStateOf(AppPreferences.DEFAULT_ZEN_SIDEBAR_WIDTH_DP)
    private var pageMenuContentState by mutableStateOf<(@androidx.compose.runtime.Composable () -> Unit)?>(null)
    private var pageMenuOnDismissed: (() -> Unit)? = null
    private var pageMenuParkedForSubpanel: Boolean = false
    private var pageMenuRestoreAction: (() -> Unit)? = null

    private fun parkPageMenuForSubpanel(restoreAction: () -> Unit) {
        pageMenuParkedForSubpanel = true
        pageMenuRestoreAction = restoreAction
    }

    private fun resolveParkedPageMenuOnSubpanelExit(returnToMenu: Boolean) {
        val wasParked = pageMenuParkedForSubpanel
        val restore = pageMenuRestoreAction
        pageMenuParkedForSubpanel = false
        pageMenuRestoreAction = null
        if (!wasParked) return
        if (returnToMenu && browserActionsReady() && !isFinishing && !isDestroyed) {
            if (pageMenuVisible && pageMenuOverlayView?.visibility == View.VISIBLE) {
                restore?.invoke()
                pageMenuOverlayView?.bringToFront()
                syncModalAccessibilityIsolation()
            } else {
                showOverflowMenu()
            }
        } else {
            dismissPageMenuOverlayImmediate()
        }
    }

    private fun resolvePageMenuChromeContext(): com.flowlynx.browser.menu.ScopedMenus.PageMenuChromeContext = when {
        !isWideLayout() -> com.flowlynx.browser.menu.ScopedMenus.PageMenuChromeContext.COMPACT_BOTTOM_PILL
        isZenSidebarDocked() -> com.flowlynx.browser.menu.ScopedMenus.PageMenuChromeContext.ZEN_SIDEBAR
        else -> com.flowlynx.browser.menu.ScopedMenus.PageMenuChromeContext.WIDE_RAIL
    }

    private fun syncPageMenuAnchorState() {
        pageMenuChromeContext = resolvePageMenuChromeContext()
        pageMenuDockRight = isZenSidebarDockedRight()
        pageMenuSidebarWidthDp = com.flowlynx.browser.toolbar.ZenSidebarPolicy.clampSidebarWidthDp(
            requestedDp = zenSidebarWidthDp,
            viewportWidthDp = currentViewportWidthDp(),
        )
    }

    private fun ensurePageMenuOverlay() {
        if (pageMenuOverlayView != null) return
        val root = findViewById<android.widget.FrameLayout>(R.id.root_horizontal) ?: return
        pageMenuOverlayView = ComposeView(this).apply {
            visibility = View.GONE
            isSaveEnabled = false
            isSaveFromParentEnabled = false
            // Never steal Android Window or View focus from GeckoView so active
            // webpage popups (e.g., YouTube quality menus) stay open behind the drawer.
            isFocusable = com.flowlynx.browser.menu.ScopedMenus.shouldStealWindowFocusForPageMenu()
            isFocusableInTouchMode = com.flowlynx.browser.menu.ScopedMenus.shouldStealWindowFocusForPageMenu()
            setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setBrowserContent {
                val motionEnabled = com.flowlynx.browser.tabs.rememberOverviewMotionEnabled()
                com.flowlynx.browser.menu.PageMenuOverlay(
                    visible = pageMenuVisible,
                    motionEnabled = motionEnabled,
                    onDismiss = { dismissPageMenuOverlay() },
                    chromeContext = pageMenuChromeContext,
                    dockRight = pageMenuDockRight,
                    sidebarWidthDp = pageMenuSidebarWidthDp,
                ) {
                    pageMenuContentState?.invoke()
                }
            }
        }.also {
            root.addView(it, android.widget.FrameLayout.LayoutParams(-1, -1))
        }
    }

    private fun showInWindowPageMenu(
        onDismissed: () -> Unit,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ) {
        if (!browserActionsReady() || isFinishing || isDestroyed) return
        dismissContextMenu()
        visibleSheet()?.let { runCatching { it.dismissNow() } }
        ensurePageMenuOverlay()
        pageMenuOnDismissed = onDismissed
        pageMenuContentState = content
        pageMenuVisible = true
        pageMenuOverlayView?.visibility = View.VISIBLE
        pageMenuOverlayView?.bringToFront()
        syncModalAccessibilityIsolation()
        updatePictureInPictureParams()
        refreshActiveMediaChip()
        refreshUpgradeBubblePill()
    }

    private fun dismissPageMenuOverlay(invokeDismissed: Boolean = true) {
        if (!pageMenuVisible && pageMenuOverlayView?.visibility != View.VISIBLE) return
        val callback = pageMenuOnDismissed
        pageMenuOnDismissed = null
        pageMenuVisible = false
        syncModalAccessibilityIsolation()
        pageMenuOverlayView?.postDelayed({
            if (!pageMenuVisible) {
                pageMenuContentState = null
                pageMenuOverlayView?.visibility = View.GONE
                syncModalAccessibilityIsolation()
            }
        }, 180L)
        if (invokeDismissed) callback?.invoke()
        updatePictureInPictureParams()
        refreshActiveMediaChip()
        refreshUpgradeBubblePill()
    }

    private fun dismissPageMenuOverlayImmediate(invokeDismissed: Boolean = true) {
        pageMenuParkedForSubpanel = false
        pageMenuRestoreAction = null
        val wasVisible = pageMenuVisible || pageMenuOverlayView?.visibility == View.VISIBLE
        val callback = pageMenuOnDismissed
        pageMenuOnDismissed = null
        pageMenuVisible = false
        pageMenuContentState = null
        pageMenuOverlayView?.visibility = View.GONE
        syncModalAccessibilityIsolation()
        if (wasVisible && invokeDismissed) callback?.invoke()
        if (wasVisible) {
            updatePictureInPictureParams()
            refreshActiveMediaChip()
            refreshUpgradeBubblePill()
        }
    }

    private fun ensureContextMenuOverlay() {
        if (contextMenuOverlayView != null) return
        val root = findViewById<android.widget.FrameLayout>(R.id.root_horizontal) ?: return
        contextMenuOverlayView = ComposeView(this).apply {
            visibility = View.GONE
            isSaveEnabled = false
            setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setBrowserContent {
                com.flowlynx.browser.menu.ContextMenuOverlay(
                    menu = activeContextMenu,
                    isWide = isWideLayout(),
                    onDismiss = ::dismissContextMenu,
                    onWebAction = ::handleWebContextAction,
                    onTabAction = ::handleTabContextAction,
                )
            }
        }.also {
            root.addView(it, android.widget.FrameLayout.LayoutParams(-1, -1))
        }
    }

    private fun ensureGhostOverlay(): ComposeView? {
        zenGhostOverlay?.let { return it }
        val root = findViewById<android.widget.FrameLayout>(R.id.root_horizontal) ?: return null
        val insertIdx = root.indexOfChild(findViewById(R.id.toolbar_fragment)).takeIf { it >= 0 } ?: root.childCount
        return ComposeView(this).apply {
            visibility = View.GONE
            isSaveEnabled = false
            setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setBrowserContent {
                com.flowlynx.browser.toolbar.ZenGhostGuideOverlay(preview = zenGhostDragPreview)
                com.flowlynx.browser.split.SplitDividerGhostOverlay(ghost = splitGhostPreview)
            }
        }.also {
            root.addView(it, insertIdx, android.widget.FrameLayout.LayoutParams(-1, -1))
            zenGhostOverlay = it
        }
    }

    private fun ensureZenCommandSearchOverlay(): ComposeView? {
        zenCommandSearchOverlay?.let { return it }
        val root = findViewById<android.widget.FrameLayout>(R.id.root_horizontal) ?: return null
        return ComposeView(this).apply {
            visibility = if (zenSidebarUrlExpandedState && isZenSidebarDocked()) View.VISIBLE else View.GONE
            isSaveEnabled = false
            setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setBrowserContent {
                @Suppress("UNUSED_EXPRESSION")
                zenSidebarRevision
                val ws = runCatching { coordinator.activeWorkspace() }.getOrNull()
                val activeTab = runCatching { coordinator.activeTabOrNull() }.getOrNull()
                val effectiveSidebarWidthDp = com.flowlynx.browser.toolbar.ZenSidebarPolicy.clampSidebarWidthDp(
                    requestedDp = zenSidebarWidthDp,
                    viewportWidthDp = currentViewportWidthDp(),
                )
                com.flowlynx.browser.toolbar.ZenCenteredSearchOverlay(
                    visible = zenSidebarUrlExpandedState && isZenSidebarDocked(),
                    initialUrl = activeTab?.currentUrl.orEmpty(),
                    isPrivate = ws?.isPrivate == true,
                    focusNonce = zenSidebarUrlFocusNonce,
                    startupReady = runCatching { coordinator.isStartupReady }.getOrDefault(false),
                    sidebarDockRight = isZenSidebarDockedRight(),
                    sidebarWidthDp = effectiveSidebarWidthDp,
                    onSubmit = { raw -> onGoCLicked(raw) },
                    onDismiss = { zenSidebarUrlExpanded = false },
                )
            }
        }.also {
            root.addView(it, android.widget.FrameLayout.LayoutParams(-1, -1))
            zenCommandSearchOverlay = it
        }
    }

    private fun handleWebContextAction(
        model: com.flowlynx.browser.menu.ContextMenuPolicy.WebContextMenuModel,
        actionId: com.flowlynx.browser.menu.ContextMenuPolicy.WebContextActionId,
    ) {
        if (!browserActionsReady()) return
        val isPrivate = coordinator.activeWorkspace().isPrivate
        when (actionId) {
            com.flowlynx.browser.menu.ContextMenuPolicy.WebContextActionId.OPEN_LINK_NEW_TAB -> {
                model.validatedLinkUrl?.let { url ->
                    if (coordinator.openUrlInNewTab(url, inBackground = false, openInPrivate = false) != null) {
                        attachActiveSession()
                        refreshToolbar()
                    }
                }
            }
            com.flowlynx.browser.menu.ContextMenuPolicy.WebContextActionId.OPEN_LINK_BACKGROUND_TAB -> {
                model.validatedLinkUrl?.let { url ->
                    if (coordinator.openUrlInNewTab(url, inBackground = true, openInPrivate = false) != null) {
                        refreshToolbar()
                        toastShort(getString(R.string.context_menu_opened_background))
                    }
                }
            }
            com.flowlynx.browser.menu.ContextMenuPolicy.WebContextActionId.OPEN_LINK_SPLIT_VIEW -> {
                model.validatedLinkUrl?.let { url ->
                    val ws = coordinator.activeWorkspace()
                    val currentActiveId = ws.activeTabOrNull()?.id
                    val opened = coordinator.openUrlInNewTab(url, inBackground = false, openInPrivate = false)
                    if (opened != null) {
                        val maxPanes = currentMaxSplitPanes()
                        if (currentActiveId != null && maxPanes >= 2) {
                            com.flowlynx.browser.split.SplitScreenPolicy.addPane(
                                current = workspaceSplitGroups[ws.id],
                                workspaceId = ws.id,
                                activeTabId = currentActiveId,
                                newTabId = opened.id,
                                maxPanes = maxPanes,
                            )?.let { workspaceSplitGroups[ws.id] = it }
                        }
                        attachActiveSession()
                        refreshToolbar()
                    }
                }
            }
            com.flowlynx.browser.menu.ContextMenuPolicy.WebContextActionId.OPEN_LINK_PRIVATE_TAB -> {
                model.validatedLinkUrl?.let { url ->
                    if (coordinator.openUrlInNewTab(url, inBackground = false, openInPrivate = true) != null) {
                        attachActiveSession()
                        refreshToolbar()
                    }
                }
            }
            com.flowlynx.browser.menu.ContextMenuPolicy.WebContextActionId.COPY_LINK -> {
                model.validatedLinkUrl?.let { url ->
                    copySafeUrlToClipboard(url, isPrivate)
                    toastShort(getString(R.string.context_menu_copied))
                }
            }
            com.flowlynx.browser.menu.ContextMenuPolicy.WebContextActionId.SHARE_LINK -> {
                if (!isPrivate) {
                    model.validatedLinkUrl?.let { url -> shareSafeUrl(url) }
                }
            }
            com.flowlynx.browser.menu.ContextMenuPolicy.WebContextActionId.OPEN_MEDIA_NEW_TAB -> {
                model.validatedMediaUrl?.let { url ->
                    if (coordinator.openUrlInNewTab(url, inBackground = false, openInPrivate = false) != null) {
                        attachActiveSession()
                        refreshToolbar()
                    }
                }
            }
            com.flowlynx.browser.menu.ContextMenuPolicy.WebContextActionId.COPY_MEDIA_LINK -> {
                model.validatedMediaUrl?.let { url ->
                    copySafeUrlToClipboard(url, isPrivate)
                    toastShort(getString(R.string.context_menu_copied))
                }
            }
            com.flowlynx.browser.menu.ContextMenuPolicy.WebContextActionId.SAVE_MEDIA -> {
                if (!isPrivate) {
                    model.validatedMediaUrl?.let { url -> enqueueMediaDownload(url) }
                }
            }
        }
    }

    private fun handleTabContextAction(
        model: com.flowlynx.browser.menu.ContextMenuPolicy.TabContextMenuModel,
        actionId: com.flowlynx.browser.menu.ContextMenuPolicy.TabContextActionId,
    ) {
        if (!browserActionsReady()) return
        val workspace = coordinator.activeWorkspace()
        val tabIndex = workspace.tabs.indexOfFirst { it.id.toString() == model.tabId }
            .takeIf { it >= 0 } ?: model.fullIndex
        val tab = workspace.tabs.getOrNull(tabIndex) ?: return
        when (actionId) {
            com.flowlynx.browser.menu.ContextMenuPolicy.TabContextActionId.SWITCH_TO_TAB -> {
                zenSidebarUrlExpanded = false
                coordinator.switchToTab(tabIndex)
                attachActiveSession()
                refreshToolbar()
            }
            com.flowlynx.browser.menu.ContextMenuPolicy.TabContextActionId.TOGGLE_SPLIT_VIEW -> {
                val inSplit = workspaceSplitGroups[workspace.id]?.paneTabIds?.contains(tab.id) == true
                if (inSplit) {
                    dismissTabFromSplitView(tab.id)
                } else {
                    openTabInSplitView(tab.id)
                }
            }
            com.flowlynx.browser.menu.ContextMenuPolicy.TabContextActionId.RELOAD_TAB -> {
                if (coordinator.reloadTab(tabIndex)) {
                    attachActiveSession()
                    refreshToolbar()
                }
            }
            com.flowlynx.browser.menu.ContextMenuPolicy.TabContextActionId.TOGGLE_PIN -> {
                if (!workspace.isPrivate) {
                    val toggled = if (tab.isSharedPinned) {
                        coordinator.unpinTab(tab.id)
                    } else {
                        coordinator.pinTab(tab.id)
                    }
                    if (toggled) refreshToolbar()
                }
            }
            com.flowlynx.browser.menu.ContextMenuPolicy.TabContextActionId.DUPLICATE_TAB -> {
                val visibleIdx = visibleFullIndices().indexOf(tabIndex)
                if (visibleIdx >= 0 && coordinator.duplicateTab(visibleIdx) != null) {
                    attachActiveSession()
                    refreshToolbar()
                }
            }
            com.flowlynx.browser.menu.ContextMenuPolicy.TabContextActionId.COPY_TAB_URL -> {
                val raw = tab.currentUrl
                val safe = SafeNavigationUrl.produce(raw)
                if (safe != null) {
                    val toCopy = com.flowlynx.browser.storage.ExternalIntentRouting
                        .validateExternalUrl(raw) ?: safe
                    copySafeUrlToClipboard(toCopy, workspace.isPrivate)
                    toastShort(getString(R.string.context_menu_copied))
                }
            }
            com.flowlynx.browser.menu.ContextMenuPolicy.TabContextActionId.MOVE_TO_WORKSPACE -> {
                if (!workspace.isPrivate) {
                    showMovePicker(listOf(tab.id), model.headerTitle)
                }
            }
            com.flowlynx.browser.menu.ContextMenuPolicy.TabContextActionId.CLOSE_TAB -> {
                coordinator.closeTab(tabIndex)
                attachActiveSession()
                refreshToolbar()
                showUndoSnackbar()
            }
        }
    }

    private fun shareSafeUrl(url: String) {
        val validated = com.flowlynx.browser.storage.ExternalIntentRouting
            .validateExternalUrl(url) ?: return
        runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, validated)
            }
            startActivity(Intent.createChooser(intent, getString(R.string.context_menu_share_chooser)))
        }
    }

    private var activeWebPromptDialog: androidx.appcompat.app.AlertDialog? = null
    private var activeWebPromptDismissAction: (() -> Unit)? = null

    private fun dismissActiveWebPromptDialog() {
        val dismissAction = activeWebPromptDismissAction
        activeWebPromptDismissAction = null
        val dialog = activeWebPromptDialog
        activeWebPromptDialog = null
        runCatching { dialog?.dismiss() }
        runCatching { dismissAction?.invoke() }
    }

    private fun createWebPromptHost(): FlowlynxApp.WebPromptHost = object : FlowlynxApp.WebPromptHost {
        override fun onSharePrompt(
            prompt: GeckoSession.PromptDelegate.SharePrompt,
        ): org.mozilla.geckoview.GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val result = org.mozilla.geckoview.GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            val resolved = java.util.concurrent.atomic.AtomicBoolean(false)
            fun finish(code: Int) {
                if (resolved.compareAndSet(false, true)) {
                    result.complete(prompt.confirm(code))
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || !::coordinator.isInitialized || !coordinator.ownsUi(this@MainActivity)) {
                    finish(GeckoSession.PromptDelegate.SharePrompt.Result.ABORT)
                    return@runOnUiThread
                }
                val payload = com.flowlynx.browser.prompts.WebPromptPolicy.buildSharePayload(
                    rawTitle = prompt.title,
                    rawText = prompt.text,
                    rawUri = prompt.uri,
                )
                if (payload == null) {
                    finish(GeckoSession.PromptDelegate.SharePrompt.Result.FAILURE)
                    return@runOnUiThread
                }
                val launched = runCatching {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, payload.textBody)
                        if (payload.subject != null) {
                            putExtra(Intent.EXTRA_SUBJECT, payload.subject)
                        }
                    }
                    startActivity(Intent.createChooser(intent, getString(R.string.context_menu_share_chooser)))
                    true
                }.getOrDefault(false)
                finish(
                    if (launched) GeckoSession.PromptDelegate.SharePrompt.Result.SUCCESS
                    else GeckoSession.PromptDelegate.SharePrompt.Result.FAILURE,
                )
            }
            return result
        }

        private fun showManagedPromptDialog(
            prompt: GeckoSession.PromptDelegate.BasePrompt,
            result: org.mozilla.geckoview.GeckoResult<GeckoSession.PromptDelegate.PromptResponse>,
            resolved: java.util.concurrent.atomic.AtomicBoolean,
            buildDialog: (completeOnce: (GeckoSession.PromptDelegate.PromptResponse) -> Unit) -> androidx.appcompat.app.AlertDialog,
        ) {
            fun completeOnce(response: GeckoSession.PromptDelegate.PromptResponse) {
                if (resolved.compareAndSet(false, true)) {
                    activeWebPromptDismissAction = null
                    result.complete(response)
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || !::coordinator.isInitialized || !coordinator.ownsUi(this@MainActivity)) {
                    completeOnce(prompt.dismiss())
                    return@runOnUiThread
                }
                dismissActiveWebPromptDialog()
                val dialog = buildDialog(::completeOnce)
                dialog.setOnDismissListener {
                    if (activeWebPromptDialog === dialog) {
                        activeWebPromptDialog = null
                    }
                    completeOnce(prompt.dismiss())
                }
                activeWebPromptDialog = dialog
                activeWebPromptDismissAction = { completeOnce(prompt.dismiss()) }
                prompt.setDelegate(object : GeckoSession.PromptDelegate.PromptInstanceDelegate {
                    override fun onPromptDismiss(p: GeckoSession.PromptDelegate.BasePrompt) {
                        runOnUiThread {
                            if (activeWebPromptDialog === dialog) {
                                activeWebPromptDialog = null
                            }
                            runCatching { dialog.dismiss() }
                            completeOnce(prompt.dismiss())
                        }
                    }
                })
                runCatching { dialog.show() }.onFailure {
                    if (activeWebPromptDialog === dialog) activeWebPromptDialog = null
                    completeOnce(prompt.dismiss())
                }
            }
        }

        override fun onAlertPrompt(
            prompt: GeckoSession.PromptDelegate.AlertPrompt,
        ): org.mozilla.geckoview.GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val result = org.mozilla.geckoview.GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            val resolved = java.util.concurrent.atomic.AtomicBoolean(false)
            showManagedPromptDialog(prompt, result, resolved) { completeOnce ->
                val title = com.flowlynx.browser.prompts.WebPromptPolicy.sanitizeSingleLine(prompt.title)
                    ?: getString(R.string.web_prompt_site_says)
                val message = com.flowlynx.browser.prompts.WebPromptPolicy.sanitizeMultiline(prompt.message).orEmpty()
                com.google.android.material.dialog.MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle(title)
                    .setMessage(message)
                    .setPositiveButton(R.string.web_prompt_ok) { _, _ ->
                        completeOnce(prompt.dismiss())
                    }
                    .create()
            }
            return result
        }

        override fun onButtonPrompt(
            prompt: GeckoSession.PromptDelegate.ButtonPrompt,
        ): org.mozilla.geckoview.GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val result = org.mozilla.geckoview.GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            val resolved = java.util.concurrent.atomic.AtomicBoolean(false)
            showManagedPromptDialog(prompt, result, resolved) { completeOnce ->
                val title = com.flowlynx.browser.prompts.WebPromptPolicy.sanitizeSingleLine(prompt.title)
                    ?: getString(R.string.web_prompt_site_says)
                val message = com.flowlynx.browser.prompts.WebPromptPolicy.sanitizeMultiline(prompt.message).orEmpty()
                com.google.android.material.dialog.MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle(title)
                    .setMessage(message)
                    .setPositiveButton(R.string.web_prompt_ok) { _, _ ->
                        completeOnce(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.POSITIVE))
                    }
                    .setNegativeButton(R.string.web_prompt_cancel) { _, _ ->
                        completeOnce(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.NEGATIVE))
                    }
                    .create()
            }
            return result
        }

        override fun onTextPrompt(
            prompt: GeckoSession.PromptDelegate.TextPrompt,
        ): org.mozilla.geckoview.GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val result = org.mozilla.geckoview.GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            val resolved = java.util.concurrent.atomic.AtomicBoolean(false)
            showManagedPromptDialog(prompt, result, resolved) { completeOnce ->
                val title = com.flowlynx.browser.prompts.WebPromptPolicy.sanitizeSingleLine(prompt.title)
                    ?: getString(R.string.web_prompt_site_says)
                val message = com.flowlynx.browser.prompts.WebPromptPolicy.sanitizeMultiline(prompt.message)
                val density = resources.displayMetrics.density
                val container = android.widget.FrameLayout(this@MainActivity).apply {
                    val padH = (24f * density).toInt()
                    val padV = (8f * density).toInt()
                    setPadding(padH, padV, padH, padV)
                }
                val input = android.widget.EditText(this@MainActivity).apply {
                    setText(prompt.defaultValue.orEmpty())
                    setSelection(text.length)
                    isSingleLine = true
                }
                container.addView(
                    input,
                    android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
                com.google.android.material.dialog.MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle(title)
                    .apply { if (!message.isNullOrEmpty()) setMessage(message) }
                    .setView(container)
                    .setPositiveButton(R.string.web_prompt_ok) { _, _ ->
                        completeOnce(prompt.confirm(input.text?.toString().orEmpty()))
                    }
                    .setNegativeButton(R.string.web_prompt_cancel) { _, _ ->
                        completeOnce(prompt.dismiss())
                    }
                    .create()
            }
            return result
        }

        override fun onChoicePrompt(
            prompt: GeckoSession.PromptDelegate.ChoicePrompt,
        ): org.mozilla.geckoview.GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val result = org.mozilla.geckoview.GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            val resolved = java.util.concurrent.atomic.AtomicBoolean(false)
            fun toEntry(choice: GeckoSession.PromptDelegate.ChoicePrompt.Choice): com.flowlynx.browser.prompts.WebPromptPolicy.ChoiceEntry =
                com.flowlynx.browser.prompts.WebPromptPolicy.ChoiceEntry(
                    id = choice.id.orEmpty(),
                    label = choice.label.orEmpty(),
                    selected = choice.selected,
                    disabled = choice.disabled,
                    separator = choice.separator,
                    isGroupHeader = !choice.items.isNullOrEmpty(),
                    children = choice.items?.map(::toEntry).orEmpty(),
                )
            val flat = com.flowlynx.browser.prompts.WebPromptPolicy.flattenChoices(
                prompt.choices?.map(::toEntry).orEmpty(),
            )
            if (flat.isEmpty()) {
                result.complete(prompt.dismiss())
                return result
            }
            showManagedPromptDialog(prompt, result, resolved) { completeOnce ->
                val title = com.flowlynx.browser.prompts.WebPromptPolicy.sanitizeSingleLine(prompt.title)
                    ?: com.flowlynx.browser.prompts.WebPromptPolicy.sanitizeSingleLine(prompt.message)
                val labels = flat.map { it.label }.toTypedArray()
                val builder = com.google.android.material.dialog.MaterialAlertDialogBuilder(this@MainActivity)
                if (!title.isNullOrEmpty()) builder.setTitle(title)
                if (prompt.type == GeckoSession.PromptDelegate.ChoicePrompt.Type.MULTIPLE) {
                    val checked = BooleanArray(flat.size) { flat[it].selected }
                    builder
                        .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                            if (which in flat.indices && !flat[which].disabled) {
                                checked[which] = isChecked
                            }
                        }
                        .setPositiveButton(R.string.web_prompt_ok) { _, _ ->
                            val selectedIds = flat.indices
                                .filter { checked[it] && !flat[it].disabled }
                                .map { flat[it].id }
                                .toTypedArray()
                            completeOnce(prompt.confirm(selectedIds))
                        }
                        .setNegativeButton(R.string.web_prompt_cancel) { _, _ ->
                            completeOnce(prompt.dismiss())
                        }
                } else {
                    val initialChecked = flat.indexOfFirst { it.selected }
                    builder
                        .setSingleChoiceItems(labels, initialChecked) { dialog, which ->
                            val picked = flat.getOrNull(which)
                            if (picked != null && !picked.disabled) {
                                completeOnce(prompt.confirm(picked.id))
                                dialog.dismiss()
                            }
                        }
                        .setNegativeButton(R.string.web_prompt_cancel) { _, _ ->
                            completeOnce(prompt.dismiss())
                        }
                }
                builder.create()
            }
            return result
        }

        override fun onBeforeUnloadPrompt(
            prompt: GeckoSession.PromptDelegate.BeforeUnloadPrompt,
        ): org.mozilla.geckoview.GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val result = org.mozilla.geckoview.GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            val resolved = java.util.concurrent.atomic.AtomicBoolean(false)
            showManagedPromptDialog(prompt, result, resolved) { completeOnce ->
                com.google.android.material.dialog.MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle(R.string.web_prompt_leave_title)
                    .setMessage(R.string.web_prompt_leave_body)
                    .setPositiveButton(R.string.web_prompt_leave_action) { _, _ ->
                        completeOnce(prompt.confirm(org.mozilla.geckoview.AllowOrDeny.ALLOW))
                    }
                    .setNegativeButton(R.string.web_prompt_stay_action) { _, _ ->
                        completeOnce(prompt.confirm(org.mozilla.geckoview.AllowOrDeny.DENY))
                    }
                    .create()
            }
            return result
        }

        override fun onRepostConfirmPrompt(
            prompt: GeckoSession.PromptDelegate.RepostConfirmPrompt,
        ): org.mozilla.geckoview.GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val result = org.mozilla.geckoview.GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            val resolved = java.util.concurrent.atomic.AtomicBoolean(false)
            showManagedPromptDialog(prompt, result, resolved) { completeOnce ->
                com.google.android.material.dialog.MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle(R.string.web_prompt_repost_title)
                    .setMessage(R.string.web_prompt_repost_body)
                    .setPositiveButton(R.string.web_prompt_repost_action) { _, _ ->
                        completeOnce(prompt.confirm(org.mozilla.geckoview.AllowOrDeny.ALLOW))
                    }
                    .setNegativeButton(R.string.web_prompt_cancel) { _, _ ->
                        completeOnce(prompt.confirm(org.mozilla.geckoview.AllowOrDeny.DENY))
                    }
                    .create()
            }
            return result
        }
    }

    private fun enqueueMediaDownload(url: String) {
        val request = com.flowlynx.browser.downloads.DownloadPolicy.resolve(
            url = url,
            contentDisposition = null,
            contentType = null,
            isPrivate = coordinator.activeWorkspace().isPrivate,
        ) ?: return
        enqueueDownloadRequest(request)
    }

    private fun enqueueDownloadRequest(request: com.flowlynx.browser.downloads.WebDownloadRequest) {
        try {
            val uri = Uri.parse(request.url)
            val dm = getSystemService(android.app.DownloadManager::class.java) ?: run {
                toastShort(getString(R.string.context_menu_download_failed))
                return
            }
            val dmRequest = android.app.DownloadManager.Request(uri)
                .setTitle(request.fileName)
                .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, request.fileName)
            request.mimeType?.let { dmRequest.setMimeType(it) }
            val downloadId = dm.enqueue(dmRequest)
            if (::coordinator.isInitialized) {
                coordinator.registerEnqueuedDownload(request, downloadId)
            }
            toastShort(getString(R.string.context_menu_download_started))
        } catch (_: Exception) {
            toastShort(getString(R.string.context_menu_download_failed))
        }
    }

    override fun onDownloadsChanged() {
        runOnUiThread {
            if (isFinishing || isDestroyed || !::coordinator.isInitialized) return@runOnUiThread
            refreshDownloadsSheetState()
        }
    }

    override fun onPrivateWorkspacesClosedFromNotification(returnedToStandard: Boolean) {
        runOnUiThread {
            if (isFinishing || isDestroyed || !::coordinator.isInitialized) return@runOnUiThread
            if (tabOverviewOverlay?.isVisible == true) {
                tabOverviewOverlay?.dismissImmediate()
            }
            attachActiveSession()
            refreshToolbar()
            updateSecureFlag()
            showPrivateWorkspacesClosedNotice()
        }
    }

    private fun showPrivateWorkspacesClosedNotice() {
        val message = getString(R.string.private_workspaces_closed_notice)
        val root = run {
            ensureActivityUndoHost()
            activityUndoHost
        }
        if (root == null) {
            toastShort(message)
            return
        }
        val bar = Snackbar.make(root, message, Snackbar.LENGTH_SHORT)
        bar.view.contentDescription = message
        styleInvertedSnackbar(bar, includeCountdown = false, remainingFraction = 0f, remainingMs = 0L)
        bar.show()
    }

    override fun onDownloadRequested(request: com.flowlynx.browser.downloads.WebDownloadRequest) {
        runOnUiThread {
            if (!browserActionsReady() || isFinishing || isDestroyed) return@runOnUiThread
            if (!request.isPrivate) {
                enqueueDownloadRequest(request)
                return@runOnUiThread
            }
            // Private workspaces warn before handing a download to Android DownloadManager,
            // since OS downloads save files and download history outside private RAM state.
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.download_private_confirm_title)
                .setMessage(getString(R.string.download_private_confirm_body, request.fileName))
                .setPositiveButton(R.string.download_private_confirm_action) { _, _ ->
                    enqueueDownloadRequest(request)
                }
                .setNegativeButton(R.string.download_private_cancel_action, null)
                .show()
        }
    }

    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.action == android.view.KeyEvent.ACTION_DOWN &&
            event.repeatCount == 0 &&
            browserActionsReady()
        ) {
            val shortcut = com.flowlynx.browser.input.KeyboardShortcuts.resolve(
                keyCode = event.keyCode,
                ctrl = event.isCtrlPressed,
                alt = event.isAltPressed,
                shift = event.isShiftPressed,
                meta = event.isMetaPressed,
            )
            if (shortcut != null && handleBrowserShortcut(shortcut)) {
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun handleBrowserShortcut(
        shortcut: com.flowlynx.browser.input.KeyboardShortcuts.BrowserShortcut,
    ): Boolean {
        if (!browserActionsReady()) return false
        return when (shortcut) {
            com.flowlynx.browser.input.KeyboardShortcuts.BrowserShortcut.Escape -> {
                when {
                    activeContextMenu != null -> {
                        dismissContextMenu()
                        true
                    }
                    pageMenuVisible -> {
                        dismissPageMenuOverlay()
                        true
                    }
                    zenSidebarUrlExpanded -> {
                        zenSidebarUrlExpanded = false
                        true
                    }
                    ::toolbarFragment.isInitialized && toolbarFragment.isExpanded() -> {
                        toolbarFragment.cancelExpandedInput()
                        true
                    }
                    tabOverviewOverlay?.isVisible == true -> {
                        if (!tabOverviewOverlay!!.collapseTransient()) {
                            tabOverviewOverlay?.dismissAnimated()
                        }
                        true
                    }
                    visibleSheet() != null -> {
                        dismissVisibleSheet()
                        true
                    }
                    coordinator.isActiveTabFullscreen() -> {
                        coordinator.exitActiveFullscreen()
                        true
                    }
                    else -> false
                }
            }
            com.flowlynx.browser.input.KeyboardShortcuts.BrowserShortcut.NewTab -> {
                dismissContextMenu()
                dismissVisibleSheet()
                tabOverviewOverlay?.dismissImmediate()
                coordinator.createTab()
                attachActiveSession()
                refreshToolbar()
                true
            }
            com.flowlynx.browser.input.KeyboardShortcuts.BrowserShortcut.NewPrivateTab -> {
                dismissContextMenu()
                dismissVisibleSheet()
                tabOverviewOverlay?.dismissImmediate()
                openNewPrivateTabFromMenu()
                true
            }
            com.flowlynx.browser.input.KeyboardShortcuts.BrowserShortcut.CloseTab -> {
                dismissContextMenu()
                val ws = coordinator.activeWorkspace()
                if (ws.activeTabOrNull() != null) {
                    coordinator.closeTab(ws.activeTabIndex)
                    attachActiveSession()
                    refreshToolbar()
                    showUndoSnackbar()
                }
                true
            }
            com.flowlynx.browser.input.KeyboardShortcuts.BrowserShortcut.FocusUrlBar -> {
                dismissContextMenu()
                dismissVisibleSheet()
                tabOverviewOverlay?.dismissImmediate()
                onFocusUrlInput()
                true
            }
            com.flowlynx.browser.input.KeyboardShortcuts.BrowserShortcut.Reload -> {
                dismissContextMenu()
                if (coordinator.reloadActiveTab()) {
                    attachActiveSession()
                    refreshToolbar()
                }
                true
            }
            com.flowlynx.browser.input.KeyboardShortcuts.BrowserShortcut.GoBack -> {
                dismissContextMenu()
                onBackClicked()
                true
            }
            com.flowlynx.browser.input.KeyboardShortcuts.BrowserShortcut.GoForward -> {
                dismissContextMenu()
                onForwardClicked()
                true
            }
            com.flowlynx.browser.input.KeyboardShortcuts.BrowserShortcut.NextTab -> {
                dismissContextMenu()
                onNextTab()
                true
            }
            com.flowlynx.browser.input.KeyboardShortcuts.BrowserShortcut.PreviousTab -> {
                dismissContextMenu()
                onPreviousTab()
                true
            }
            is com.flowlynx.browser.input.KeyboardShortcuts.BrowserShortcut.SelectTabByNumber -> {
                dismissContextMenu()
                val visibleFull = visibleFullIndices()
                val pos = com.flowlynx.browser.input.KeyboardShortcuts.resolveTabIndexForNumber(
                    shortcut.number,
                    visibleFull.size,
                )
                if (pos != null) {
                    val targetFull = visibleFull[pos]
                    if (targetFull != coordinator.activeWorkspace().activeTabIndex) {
                        coordinator.switchToTab(targetFull)
                        attachActiveSession()
                        refreshToolbar()
                    }
                }
                true
            }
            com.flowlynx.browser.input.KeyboardShortcuts.BrowserShortcut.ToggleZenSidebar -> {
                dismissContextMenu()
                if (isWideLayout()) {
                    if (wideTabLayoutMode == AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR) {
                        zenSidebarOpen = !zenSidebarOpen
                        if (!zenSidebarOpen) zenSidebarUrlExpanded = false
                        applyAdaptiveLayout()
                        if (!zenSidebarOpen) toolbarFragment.revealControls()
                    } else {
                        onTabsClick()
                    }
                    true
                } else {
                    false
                }
            }
            com.flowlynx.browser.input.KeyboardShortcuts.BrowserShortcut.OpenSplitView -> {
                dismissContextMenu()
                if (currentMaxSplitPanes() >= 2) {
                    openOrExpandSplitView()
                    true
                } else {
                    false
                }
            }
            com.flowlynx.browser.input.KeyboardShortcuts.BrowserShortcut.OpenHistory -> {
                dismissContextMenu()
                showHistorySheet(com.flowlynx.browser.toolbar.ChromeFocusTarget.MENU)
                true
            }
        }
    }

    private fun isZenSidebarDocked(): Boolean =
        com.flowlynx.browser.toolbar.ZenSidebarPolicy.shouldShowDockedSidebar(
            isWide = isWideLayout(),
            wideTabLayoutMode = wideTabLayoutMode,
            sidebarOpen = zenSidebarOpen,
            isFullscreen = contentFullscreen,
        )

    private fun isZenSidebarDockedRight(): Boolean =
        com.flowlynx.browser.toolbar.ZenSidebarPolicy.isDockedRight(storedSideRail, isRtlLayout())

    private fun currentViewportWidthPx(): Float {
        val rowWidth = findViewById<View>(R.id.browser_workspace_row)?.width ?: 0
        if (rowWidth > 0) return rowWidth.toFloat()
        return resources.displayMetrics.widthPixels.toFloat().coerceAtLeast(1f)
    }

    private fun currentViewportWidthDp(): Float {
        val density = resources.displayMetrics.density.coerceAtLeast(0.1f)
        val rowWidth = findViewById<View>(R.id.browser_workspace_row)?.width ?: 0
        if (rowWidth > 0) return rowWidth / density
        val cfgDp = runCatching { resources.configuration.screenWidthDp }.getOrDefault(0)
        return if (cfgDp > 0) cfgDp.toFloat() else (resources.displayMetrics.widthPixels / density)
    }

    private fun currentViewportHeightPx(): Float {
        val rowHeight = findViewById<View>(R.id.browser_workspace_row)?.height ?: 0
        if (rowHeight > 0) return rowHeight.toFloat()
        return resources.displayMetrics.heightPixels.toFloat().coerceAtLeast(1f)
    }

    private fun currentViewportHeightDp(): Float {
        val density = resources.displayMetrics.density.coerceAtLeast(0.1f)
        val rowHeight = findViewById<View>(R.id.browser_workspace_row)?.height ?: 0
        if (rowHeight > 0) return rowHeight / density
        val cfgDp = runCatching { resources.configuration.screenHeightDp }.getOrDefault(0)
        return if (cfgDp > 0) cfgDp.toFloat() else (resources.displayMetrics.heightPixels / density)
    }

    private fun buildZenSidebarUiState(): com.flowlynx.browser.toolbar.ZenSidebarUiState {
        val ws = runCatching { coordinator.activeWorkspace() }.getOrNull()
        val activeTab = runCatching { coordinator.activeTabOrNull() }.getOrNull()
        val visibleSplitIds = resolveCurrentSplitLayout()?.visibleTabIds.orEmpty()
        val visibleTabs = ws?.tabs?.mapIndexedNotNull { fullIdx, tab ->
            if (tab.pendingDelete || tab.pendingDismiss) return@mapIndexedNotNull null
            val paneNum = visibleSplitIds.indexOf(tab.id).takeIf { it >= 0 }?.plus(1)
            com.flowlynx.browser.toolbar.ZenSidebarTabItem(
                id = tab.id.toString(),
                fullIndex = fullIdx,
                title = tab.title,
                domain = com.flowlynx.browser.toolbar.UrlPill.domainLabelFor(tab.currentUrl),
                isSelected = fullIdx == ws.activeTabIndex,
                isPinned = tab.isSharedPinned,
                isCrashed = tab.isCrashed,
                isOffline = tab.isOffline,
                splitPaneNumber = paneNum,
            )
        } ?: emptyList()
        val pins = if (ws?.isPrivate == true) {
            emptyList()
        } else {
            runCatching { coordinator.sharedPinEntries() }.getOrElse { emptyList() }.map { pin ->
                com.flowlynx.browser.toolbar.ZenSidebarPinItem(
                    tabId = pin.tabId,
                    label = com.flowlynx.browser.workspaces.WorkspaceManager.sharedPinLabel(pin),
                )
            }
        }
        val workspaceItems = runCatching {
            coordinator.workspaces.mapIndexed { idx, w ->
                com.flowlynx.browser.toolbar.ZenSidebarWorkspaceItem(
                    id = w.id.toString(),
                    index = idx,
                    name = w.name,
                    emoji = w.emoji,
                    isPrivate = w.isPrivate,
                    isSelected = idx == coordinator.workspaceIndex,
                    tabCount = w.tabs.count { !it.pendingDelete && !it.pendingDismiss },
                )
            }
        }.getOrElse { emptyList() }
        val effectiveWidthDp = com.flowlynx.browser.toolbar.ZenSidebarPolicy.clampSidebarWidthDp(
            requestedDp = zenSidebarWidthDp,
            viewportWidthDp = currentViewportWidthDp(),
        )
        return com.flowlynx.browser.toolbar.ZenSidebarUiState(
            dockRight = isZenSidebarDockedRight(),
            widthDp = effectiveWidthDp,
            viewportWidthPx = currentViewportWidthPx(),
            url = activeTab?.currentUrl.orEmpty(),
            engineSecure = activeTab?.isSecure,
            canGoBack = runCatching { coordinator.canGoBack }.getOrDefault(false),
            canGoForward = runCatching { coordinator.canGoForward }.getOrDefault(false),
            canReload = canReloadTab(activeTab),
            isPrivate = ws?.isPrivate == true,
            activeWorkspaceName = ws?.name.orEmpty(),
            activeWorkspaceEmoji = ws?.emoji.orEmpty(),
            tabs = visibleTabs,
            sharedPins = pins,
            workspaces = workspaceItems,
            extensionCount = cachedExtensionCount,
            startupReady = runCatching { coordinator.isStartupReady }.getOrDefault(false),
            urlEditorExpanded = zenSidebarUrlExpanded,
            urlFocusNonce = zenSidebarUrlFocusNonce,
            canAddSplitPane = currentMaxSplitPanes() >= 2 && visibleTabs.size >= 2,
            activeSplitCount = visibleSplitIds.size,
        )
    }

    private fun ensureZenSidebarHost(): ComposeView? {
        zenSidebarHost?.let { return it }
        val row = findViewById<android.widget.FrameLayout>(R.id.browser_workspace_row) ?: return null
        val host = ComposeView(this).apply {
            visibility = View.GONE
            isSaveEnabled = false
            setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setBrowserContent {
                @Suppress("UNUSED_EXPRESSION")
                zenSidebarRevision
                val uiState = buildZenSidebarUiState()
                com.flowlynx.browser.toolbar.ZenSidebar(
                    state = uiState,
                    callbacks = com.flowlynx.browser.toolbar.ZenSidebarCallbacks(
                        onCollapseToPill = {
                            if (browserActionsReady()) {
                                zenSidebarUrlExpanded = false
                                zenSidebarOpen = false
                                zenGhostDragPreview = null
                                zenGhostOverlay?.visibility = View.GONE
                                applyAdaptiveLayout()
                                toolbarFragment.revealControls()
                            }
                        },
                        onBackClick = { onBackClicked() },
                        onBackLongPress = { onBackLongPress() },
                        onForwardClick = { onForwardClicked() },
                        onForwardLongPress = { onForwardLongPress() },
                        onReloadClick = {
                            if (browserActionsReady() && coordinator.reloadActiveTab()) {
                                attachActiveSession()
                                refreshToolbar()
                            }
                        },
                        onMenuClick = { onMenuClick() },
                        onSecurityClick = { onSecurityInfoClicked() },
                        onUrlEditorExpandedChanged = { expanded ->
                            zenSidebarUrlExpanded = expanded
                            if (expanded) {
                                zenSidebarUrlFocusNonce++
                                if (browserActionsReady()) {
                                    coordinator.warmSearchEngineForFocus(isPrivate = coordinator.activeWorkspace().isPrivate)
                                }
                            }
                        },
                        onUrlSubmit = { raw -> onGoCLicked(raw) },
                        onCopyUrlClick = {
                            if (browserActionsReady()) {
                                val raw = coordinator.activeTabOrNull()?.currentUrl.orEmpty()
                                val safe = SafeNavigationUrl.produce(raw)
                                if (safe != null) {
                                    val toCopy = com.flowlynx.browser.storage.ExternalIntentRouting
                                        .validateExternalUrl(raw) ?: safe
                                    copySafeUrlToClipboard(toCopy, coordinator.activeWorkspace().isPrivate)
                                }
                            }
                        },
                        onSelectTab = { fullIndex ->
                            if (browserActionsReady()) {
                                zenSidebarUrlExpanded = false
                                coordinator.switchToTab(fullIndex)
                                attachActiveSession()
                                refreshToolbar()
                            }
                        },
                        onCloseTab = { fullIndex ->
                            if (browserActionsReady()) {
                                coordinator.closeTab(fullIndex)
                                attachActiveSession()
                                refreshToolbar()
                                showUndoSnackbar()
                            }
                        },
                        onTabContextMenu = { tabItem, anchorX, anchorY ->
                            if (browserActionsReady()) {
                                val ws = coordinator.activeWorkspace()
                                val liveTab = ws.tabs.getOrNull(tabItem.fullIndex)
                                val hasSafeUrl = liveTab != null && SafeNavigationUrl.produce(liveTab.currentUrl) != null
                                val inSplit = liveTab != null &&
                                    workspaceSplitGroups[ws.id]?.paneTabIds?.contains(liveTab.id) == true
                                val model = com.flowlynx.browser.menu.ContextMenuPolicy.buildTabMenu(
                                    com.flowlynx.browser.menu.ContextMenuPolicy.TabContextTarget(
                                        tabId = tabItem.id,
                                        fullIndex = tabItem.fullIndex,
                                        title = tabItem.title,
                                        domain = tabItem.domain,
                                        isSelected = tabItem.isSelected,
                                        isPinned = tabItem.isPinned,
                                        isPrivateWorkspace = ws.isPrivate,
                                        hasSafeUrl = hasSafeUrl,
                                        canReload = canReloadTab(liveTab),
                                        canOpenInSplit = currentMaxSplitPanes() >= 2 && visibleWorkspaceTabs().size >= 2,
                                        isInSplitView = inSplit,
                                    ),
                                )
                                showContextMenu(
                                    com.flowlynx.browser.menu.ActiveContextMenu.Tab(
                                        model = model,
                                        anchorXPx = anchorX,
                                        anchorYPx = anchorY,
                                    ),
                                )
                            }
                        },
                        onNewTab = {
                            if (browserActionsReady()) {
                                zenSidebarUrlExpanded = false
                                coordinator.createTab()
                                attachActiveSession()
                                refreshToolbar()
                            }
                        },
                        onOpenSplitView = { openOrExpandSplitView() },
                        onOpenSharedPin = { tabIdStr ->
                            if (browserActionsReady()) {
                                zenSidebarUrlExpanded = false
                                runCatching { java.util.UUID.fromString(tabIdStr) }.getOrNull()?.let { uuid ->
                                    coordinator.openSharedPin(uuid)
                                    attachActiveSession()
                                    refreshToolbar()
                                }
                            }
                        },
                        onSelectWorkspace = { index ->
                            if (browserActionsReady() && index != coordinator.workspaceIndex) {
                                zenSidebarUrlExpanded = false
                                coordinator.switchToWorkspace(index)
                                attachActiveSession()
                                refreshToolbar()
                            }
                        },
                        onOpenWorkspaceManager = {
                            if (browserActionsReady()) {
                                openWorkspaceManager(create = false, returnToOverview = false, returnToSettings = false)
                            }
                        },
                        onOpenExtensions = { onExtensionsClick() },
                        onSwapSide = {
                            val nextSide = if (isZenSidebarDockedRight()) {
                                AppPreferences.SIDE_RAIL_LEFT
                            } else {
                                AppPreferences.SIDE_RAIL_RIGHT
                            }
                            onRailSideChanged(nextSide)
                        },
                        onGhostDragUpdate = { preview ->
                            zenGhostDragPreview = preview
                            if (preview != null) {
                                ensureGhostOverlay()?.visibility = View.VISIBLE
                            } else if (splitGhostPreview == null) {
                                zenGhostOverlay?.visibility = View.GONE
                            }
                        },
                        onGhostDragCommit = { result ->
                            zenGhostDragPreview = null
                            zenGhostOverlay?.visibility = View.GONE
                            when (result) {
                                is com.flowlynx.browser.toolbar.ZenSidebarPolicy.GhostCommitResult.CollapseToPill -> {
                                    zenSidebarUrlExpanded = false
                                    zenSidebarOpen = false
                                    applyAdaptiveLayout()
                                    toolbarFragment.revealControls()
                                }
                                is com.flowlynx.browser.toolbar.ZenSidebarPolicy.GhostCommitResult.CommitWidth -> {
                                    zenSidebarWidthDp = result.widthDp
                                    applyAdaptiveLayout()
                                    lifecycleScope.launch {
                                        try {
                                            coordinator.appPreferences?.setZenSidebarWidthDp(result.widthDp)
                                        } catch (e: kotlinx.coroutines.CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                        }
                                    }
                                }
                            }
                        },
                        onResetWidth = {
                            zenSidebarWidthDp = com.flowlynx.browser.toolbar.ZenSidebarPolicy.DEFAULT_SIDEBAR_WIDTH_DP
                            applyAdaptiveLayout()
                            lifecycleScope.launch {
                                try {
                                    coordinator.appPreferences?.setZenSidebarWidthDp(zenSidebarWidthDp)
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                }
                            }
                        },
                    ),
                )
            }
        }
        val lp = android.widget.FrameLayout.LayoutParams(
            (com.flowlynx.browser.toolbar.ZenSidebarPolicy.DEFAULT_SIDEBAR_WIDTH_DP * resources.displayMetrics.density).roundToInt(),
            ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.Gravity.LEFT,
        )
        row.addView(host, lp)
        zenSidebarHost = host
        return host
    }

    private fun syncSystemBarAppearance(
        theme: String = composeWorkspaceTheme,
        isPrivate: Boolean = composeWorkspacePrivate,
    ) {
        val darkUi = isResolvedDarkUi(composeThemeMode)
        val lightBars = !isPrivate && !darkUi
        val surfaceArgb = com.flowlynx.ui.theme.surfaceColorForTheme(theme, isPrivate, darkUi)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        if (android.os.Build.VERSION.SDK_INT < 35) {
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
        }
        @Suppress("DEPRECATION")
        window.isStatusBarContrastEnforced = false
        window.isNavigationBarContrastEnforced = false
        window.decorView.setBackgroundColor(surfaceArgb)
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
            if (contentFullscreen) {
                systemBarsBehavior =
                    androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
        findViewById<View>(R.id.root_horizontal)?.setBackgroundColor(surfaceArgb)
        // Update only the View background behind each GeckoView — NEVER call
        // coverUntilFirstPaint() here because GeckoView re-applies an opaque foreground
        // cover until the next onFirstComposite, blanking already-rendered split panes
        // and live pages whenever focus/theme sync runs.
        if (::geckoView.isInitialized) {
            geckoView.setBackgroundColor(surfaceArgb)
        }
        pullToRefreshHost?.let { ptr ->
            val tokens = com.flowlynx.browser.workspaces.WorkspaceTheme.deriveTonalTokens(
                theme = theme,
                isPrivate = isPrivate,
                isDark = darkUi,
            )
            ptr.updatePalette(
                containerArgb = tokens.primaryContainer,
                accentArgb = tokens.primary,
                borderArgb = tokens.outlineVariant,
            )
        }
        splitGeckoView1?.setBackgroundColor(surfaceArgb)
        splitGeckoView2?.setBackgroundColor(surfaceArgb)
    }

    /**
     * Authoritative HTML5 fullscreen immersion sync: hides/restores system bars,
     * display-cutout edge mode, content inset padding, and floating browser chrome.
     * Re-applied on fullscreen callbacks, rotation/config changes, focus regain,
     * tab attach, and Activity recreation so the nav pill never respawns over video.
     */
    private fun syncFullscreenPresentation(forceFullscreen: Boolean? = null) {
        val activeFullscreen = forceFullscreen
            ?: (::coordinator.isInitialized && coordinator.isActiveTabFullscreen())
        val effectiveFullscreen = com.flowlynx.browser.media.PipPolicy.shouldHideBrowserChrome(
            isInPictureInPicture = isInPictureInPictureMode,
            isContentFullscreen = activeFullscreen,
        )
        val presentation = com.flowlynx.browser.toolbar.FullscreenPolicy.resolvePresentation(effectiveFullscreen)
        contentFullscreen = presentation.active
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        if (presentation.hideSystemBars) {
            controller.systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
        val targetCutoutMode = if (presentation.hideSystemBars) {
            android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
        }
        val attrs = window.attributes
        if (attrs.layoutInDisplayCutoutMode != targetCutoutMode) {
            attrs.layoutInDisplayCutoutMode = targetCutoutMode
            window.attributes = attrs
        }
        findViewById<View>(R.id.main_column)?.let { mainColumn ->
            if (!presentation.applySystemInsetsToContent) {
                mainColumn.setPadding(0, 0, 0, 0)
            }
            androidx.core.view.ViewCompat.requestApplyInsets(mainColumn)
        }
        if (::toolbarFragment.isInitialized) {
            toolbarFragment.setFullscreenSuppressed(presentation.hideBrowserChrome)
        }
        applyAdaptiveLayout()
    }

    private fun updateWorkspaceChromeTheme(theme: String, isPrivate: Boolean) {
        composeWorkspaceTheme = theme
        composeWorkspacePrivate = isPrivate
        if (::toolbarFragment.isInitialized) {
            toolbarFragment.updateTheme(theme, isPrivate)
        }
        syncSystemBarAppearance(theme, isPrivate)
    }

    /** Every independent Compose host inherits the same app surface and foreground. */
    private fun ComposeView.setBrowserContent(content: @androidx.compose.runtime.Composable () -> Unit) {
        isSaveEnabled = false
        setContent {
            com.flowlynx.ui.theme.Flowlynx_Theme(
                workspaceTheme = composeWorkspaceTheme,
                isPrivate = composeWorkspacePrivate,
                themeMode = composeThemeMode,
                extraExpressiveRadii = composeExtraExpressiveRadii,
            ) {
                content()
            }
        }
    }

    private var emptyCanvasView: ComposeView? = null
    private var overviewBackdrop: ComposeView? = null
    private var tabOverviewOverlay: com.flowlynx.browser.tabs.TabOverviewOverlay? = null
    private var overviewPrewarmJob: kotlinx.coroutines.Job? = null
    private var overviewWarmRefreshJob: kotlinx.coroutines.Job? = null
    private var overviewPrewarmed = false
    private var overviewReturnToken: Any? = null
    /** Pending/live Phone swipe-up hero scrub identity; cleared on cancel/dismiss/navigation. */
    private var activeScrubToken: Any? = null
    private var activeScrubSheet: TabsSheet? = null
    private var activeScrubWorkspaceId: java.util.UUID? = null
    private var activeScrubProgress: Float = 0f

    internal fun activeScrubProgressForTest(): Float = activeScrubProgress
    internal fun hasActiveScrubForTest(): Boolean = activeScrubToken != null

    private fun clearActiveScrubState() {
        val hadScrub = activeScrubToken != null || activeScrubSheet != null ||
            activeScrubWorkspaceId != null
        activeScrubToken = null
        activeScrubSheet = null
        activeScrubWorkspaceId = null
        activeScrubProgress = 0f
        // Any posted show/rebind retry from the scrub must retire with it.
        if (hadScrub) sheetRequestEpoch++
    }

    private fun abandonActiveOverviewScrub() {
        val sheet = activeScrubSheet
        if (activeScrubToken == null && sheet == null) return
        clearActiveScrubState()
        if (sheet != null && visibleSheet() === sheet && sheet.isAdded && !sheet.isRemoving &&
            sheet.dialog?.isShowing == true) {
            if (!sheet.isClosing) {
                try { sheet.dismiss() } catch (_: Exception) { updateSecureFlag() }
            }
        } else {
            // No visible scrub sheet owns the forced secure state anymore.
            updateSecureFlag()
        }
    }

    /** Native dialog replacement can span frames; never expose the live page in that gap. */
    private fun showOverviewBackdrop(show: Boolean) {
        overviewReturnToken = null
        if (!show) {
            overviewBackdrop?.foreground = null
            overviewBackdrop?.visibility = View.GONE
            return
        }
        val backdrop = overviewBackdrop ?: ComposeView(this).apply {
            tag = "overview-backdrop"
            isSaveEnabled = false
            isSaveFromParentEnabled = false
            isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            setBrowserContent {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) { }
            }
            this@MainActivity.findViewById<android.widget.FrameLayout>(R.id.root_horizontal).addView(this,
                android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            overviewBackdrop = this
        }
        backdrop.foreground = null
        val tab = coordinator.activeTabOrNull()
        if (::geckoView.isInitialized && tab?.session === geckoView.session && tab?.previewDocumentReady == true &&
            !tab.certBlocked && !tab.isCrashed && !tab.restoreFailed && !tab.loadFailed) {
            TabPreviewCache.get(tab.id)?.let { bitmap ->
                backdrop.foreground = com.flowlynx.browser.tabs.PageSnapshotDrawable(bitmap, {
                    val page = IntArray(2).also(geckoView::getLocationOnScreen)
                    val host = IntArray(2).also(backdrop::getLocationOnScreen)
                    androidx.compose.ui.geometry.Rect((page[0]-host[0]).toFloat(), (page[1]-host[1]).toFloat(),
                        (page[0]-host[0]+geckoView.width).toFloat(), (page[1]-host[1]+geckoView.height).toFloat())
                }, com.flowlynx.ui.theme.surfaceColorForTheme(composeWorkspaceTheme, composeWorkspacePrivate, isResolvedDarkUi()))
            }
        }
        backdrop.bringToFront()
        backdrop.visibility = View.VISIBLE
    }
    private fun prepareOverviewReturn(finalFrame: Boolean = true) {
        if (!finalFrame || overviewReturnToken == null) showOverviewBackdrop(true)
        val cover = overviewBackdrop?.foreground as? com.flowlynx.browser.tabs.PageSnapshotDrawable
        if (cover != null) {
            if (overviewReturnToken == null) overviewReturnToken = Any()
            if (!finalFrame) return
            // The removed dialog may present one last decor frame after Compose detaches.
            // Keep that frame a page too, rather than its empty window background.
            val dialogWindow = (visibleSheet() as? TabsSheet)?.dialog?.window
            val decor = dialogWindow?.decorView
            if (decor != null) {
                val viewport = {
                    val page = IntArray(2).also(geckoView::getLocationOnScreen)
                    val host = IntArray(2).also(decor::getLocationOnScreen)
                    androidx.compose.ui.geometry.Rect((page[0]-host[0]).toFloat(), (page[1]-host[1]).toFloat(),
                        (page[0]-host[0]+geckoView.width).toFloat(), (page[1]-host[1]+geckoView.height).toFloat())
                }
                dialogWindow.setBackgroundDrawable(cover.retarget(viewport))
                decor.foreground = cover.retarget(viewport)
            }
        }
    }

    /** Keep the final page snapshot until the resumed engine surface can present. */
    private fun finishOverviewReturn() {
        val token = overviewReturnToken ?: run { showOverviewBackdrop(false); return }
        val request = sheetRequestEpoch
        fun next(frame: Int) {
            window.decorView.postOnAnimation {
                if (overviewReturnToken !== token) return@postOnAnimation
                if (isFinishing || isDestroyed || !coordinator.ownsUi(this) ||
                    !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) ||
                    request != sheetRequestEpoch || visibleSheet()?.dialog?.isShowing == true) {
                    showOverviewBackdrop(false)
                } else if (frame < 4 || !hasWindowFocus()) next(frame + 1)
                else showOverviewBackdrop(false)
            }
        }
        next(0)
    }

    private var startPageFloatingRailSide by mutableStateOf<String?>(null)
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && contentFullscreen) syncFullscreenPresentation()
        if (hasFocus && ::toolbarFragment.isInitialized) toolbarFragment.resumeEditorFocus()
        if (hasFocus) {
            if (overviewPrewarmed) maybeRefreshHiddenOverviewWarm(450L)
            else maybeScheduleOverviewPrewarm(450L)
        }
    }

    private var emptyCanvasTitle by mutableStateOf<String?>(null)
    private var recoveryStatus: android.widget.TextView? = null
    private var activeRecoveryCardState: com.flowlynx.browser.recovery.RecoveryCardUiState? = null
    private var emptyRecoveryCard: android.view.View? = null
    private var recoveryText: android.widget.TextView? = null
    private var recoveryRetry: android.view.View? = null
    private var recoveryCached: android.view.View? = null
    /** Cert dialog identity: shown once per blocked tab/generation. */
    private var certDialogKey: String? = null
    private var certDialog: androidx.appcompat.app.AlertDialog? = null
    private var poolDialogShown: Boolean = false
    private var searchDialogShown: Boolean = false
    /** Spec 6.2 Desktop Site dialog: one at a time, never stacked. */
    private var desktopDialogShown: Boolean = false
    /** Spec 6.4 Clear Browsing Data selection dialog: one at a time, never stacked. */
    private var clearBrowsingDataDialogShown: Boolean = false
    /** Latest stored LEFT/RIGHT override; null means leading-edge default. */
    private var activeNavigationToken: Any? = null
    private var savingTransientState = false
    private var compactModalDepth = 0
    private var sheetRequestEpoch = 0L
    private var replacingNavigationSurface = false
    internal var beforeSheetCommit: (() -> Unit)? = null
    internal var sheetRetryPoster: (Runnable) -> Unit = {
        window.decorView.post(it)
    }

    private fun invalidatePendingSheetRequests(preserveScrub: Boolean = false): Long {
        if (!preserveScrub) abandonActiveOverviewScrub()
        if (overviewReturnToken != null) {
            if (visibleSheet() is TabsSheet) {
                overviewReturnToken = null
                overviewBackdrop?.foreground = null
            } else showOverviewBackdrop(false)
        }
        return ++sheetRequestEpoch
    }

    private fun supersedeSheetRequests(): Long {
        activeNavigationToken = null
        return invalidatePendingSheetRequests()
    }
    private fun overlayDialogBuilder(context: android.content.Context): MaterialAlertDialogBuilder {
        // A dialog may cover a live overview (for example engine permission UI).
        // Reject posted shows without revoking commands owned by that visible sheet.
        invalidatePendingSheetRequests()
        return object : MaterialAlertDialogBuilder(context) {
            override fun create(): androidx.appcompat.app.AlertDialog = super.create().also { dialog ->
                if (::coordinator.isInitialized && coordinator.activeWorkspace().isPrivate) {
                    dialog.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
        }
    }
    private var storedSideRail: String? = null
    /** Single rolling Undo banner: at most one, reset per dismissal. */
    private var activityUndoHost: android.widget.FrameLayout? = null
    private var undoBannerView: View? = null
    private var undoExpiryJob: Job? = null
    private var undoCountdownAnimator: android.animation.ObjectAnimator? = null
    private var cachedExtensionCount: Int = 0
    private var refreshDrawerNavigation: (() -> Unit)? = null
    /**
     * Per-workspace selected-tab RAM map (private selections never reach
     * DataStore/Bundle; standard pointers stay owned by AppPreferences).
     */
    private val workspaceTabSelectionRam: MutableMap<String, Int> = mutableMapOf()
    /** Sanitized log tag for the extension install path (outcome codes only). */
    private val extTag = "FlowlynxExtensions"
    /** Spec 5.1 install guards: one entry dialog, one consent, one install. */
    private var extensionDialogShown: Boolean = false
    /** Live refresh hook for the open Extensions panel when engine action delegates update. */
    private var refreshExtensionPanel: (() -> Unit)? = null
    private var extensionConsentShown: Boolean = false
    private var extensionInstallActive: Boolean = false
    private var extensionCancelToasted: Boolean = false
    /** Single-use guard for user-approved bundled uBlock setup install. */
    private var pendingBundledAutoApprove: Boolean = false
    private var pendingInstallAllowPrivate: Boolean = false
    private var pendingInstallCompletion: kotlinx.coroutines.CompletableDeferred<Boolean>? = null
    /** Set by an explicit consent-button choice before dismiss fires. */
    private var extensionConsentChoiceMade: Boolean = false
    private var extensionConsentDialog: androidx.appcompat.app.AlertDialog? = null
    private var pendingStaging: java.io.File? = null
    private var pendingPromptResult: GeckoResult<WebExtension.PermissionPromptResponse>? = null
    private val extensionPromptGuard = ExtensionInstaller.SinglePromptGuard()
    /**
     * Spec 5.3 single bounded popup: exactly one auxiliary popup session
     * independent of the browser-tab resident pool. The slot binds one
     * extension id; [popupOpen] gates the exactly-once Main-thread
     * deactivate/detach/close so double-teardown is a no-op; [popupGeneration]
     * fences stale engine callbacks after teardown.
     */
    private val extensionPopupSlot = ExtensionPopupGuard.PopupSlot()
    private var popupSession: GeckoSession? = null
    private var popupExtensionId: String? = null
    private var popupOpen: Boolean = false
    private var popupGeneration: Long = 0L
    private var popupSheet: ExtensionPopupSheet? = null
    private var popupGeckoView: GeckoView? = null
    /** No-popup fallback after `Action.click()`; cancelled when the engine calls back. */
    private var popupFallbackJob: Job? = null
    /** Engine-owned actions per extension id; never duplicated or persisted. */
    private val extensionActions: MutableMap<String, WebExtension.Action> = mutableMapOf()
    private val extensionById: MutableMap<String, WebExtension> = mutableMapOf()
    private val extensionPopupActionDelegate = object : WebExtension.ActionDelegate {
        override fun onBrowserAction(
            extension: WebExtension,
            session: GeckoSession?,
            action: WebExtension.Action,
        ) {
            onExtensionAction(extension, action)
        }

        override fun onPageAction(
            extension: WebExtension,
            session: GeckoSession?,
            action: WebExtension.Action,
        ) {
            onExtensionAction(extension, action)
        }

        override fun onTogglePopup(
            extension: WebExtension,
            action: WebExtension.Action,
        ): GeckoResult<GeckoSession>? = onPopupRequested(extension, action)

        override fun onOpenPopup(
            extension: WebExtension,
            action: WebExtension.Action,
        ): GeckoResult<GeckoSession>? = onPopupRequested(extension, action)
    }

    private val extensionTabDelegate = object : WebExtension.TabDelegate {
        override fun onNewTab(
            source: WebExtension,
            createDetails: WebExtension.CreateTabDetails,
        ): GeckoResult<GeckoSession>? {
            if (!browserActionsReady() || isFinishing || isDestroyed) return null
            val workspace = runCatching { coordinator.activeWorkspace() }.getOrNull() ?: return null
            if (workspace.isPrivate) {
                val allowedInPrivate = runCatching { source.metaData.allowedInPrivateBrowsing }.getOrDefault(false)
                if (!allowedInPrivate) {
                    Log.w(extTag, "extension_tab:" + ExtensionPopupGuard.OUTCOME_POPUP_DENIED_PRIVATE)
                    return null
                }
            }
            val inBackground = createDetails.active == false
            if (!inBackground) {
                closeExtensionPopup(ExtensionPopupGuard.OUTCOME_POPUP_CLOSED)
            }
            val session = coordinator.openExtensionTab(
                rawUrl = createDetails.url,
                inBackground = inBackground,
            ) ?: return null
            if (!inBackground) {
                attachActiveSession()
                refreshToolbar()
            }
            return GeckoResult.fromValue(session)
        }
    }

    private var notificationsGrantedState by mutableStateOf(false)
    private var downloadsPanelState by mutableStateOf(
        com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadsPanelState(emptyList(), emptyList()),
    )
    private var downloadCompleteReceiverRegistered = false
    private val downloadCompleteReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            if (intent?.action != android.app.DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
            if (::coordinator.isInitialized) {
                runOnUiThread {
                    runCatching { coordinator.refreshDownloadsFromSystem() }
                }
            }
        }
    }

    private val appNotificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            notificationsGrantedState = com.flowlynx.browser.privacy.PrivateWorkspaceNotificationManager
                .hasNotificationPermission(this)
            if (::coordinator.isInitialized) {
                if (granted || notificationsGrantedState) {
                    coordinator.dismissNotificationOptInPill()
                }
                coordinator.syncPrivateWorkspaceNotification()
            }
            refreshUpgradeBubblePill()
        }

    private fun refreshNotificationsGrantedState() {
        notificationsGrantedState = com.flowlynx.browser.privacy.PrivateWorkspaceNotificationManager
            .hasNotificationPermission(this)
    }

    private fun requestAppNotificationsFromUser() {
        refreshNotificationsGrantedState()
        val hasRequestedBefore = ::coordinator.isInitialized && coordinator.notificationPermissionRequested
        val shouldShowRationale = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(
                this,
                android.Manifest.permission.POST_NOTIFICATIONS,
            )
        } else {
            false
        }
        val action = com.flowlynx.browser.privacy.PrivateWorkspaceNotificationPolicy.resolvePermissionButtonAction(
            sdkInt = android.os.Build.VERSION.SDK_INT,
            isGranted = notificationsGrantedState,
            hasRequestedBefore = hasRequestedBefore,
            shouldShowRationale = shouldShowRationale,
        )
        when (action) {
            com.flowlynx.browser.privacy.PrivateWorkspaceNotificationPolicy.PermissionButtonAction.SHOW_ALREADY_GRANTED_TOAST -> {
                if (::coordinator.isInitialized) {
                    coordinator.dismissNotificationOptInPill()
                    coordinator.syncPrivateWorkspaceNotification()
                }
                refreshUpgradeBubblePill()
                toastShort(getString(R.string.notifications_already_enabled_toast))
            }
            com.flowlynx.browser.privacy.PrivateWorkspaceNotificationPolicy.PermissionButtonAction.REQUEST_RUNTIME_PERMISSION -> {
                if (::coordinator.isInitialized) {
                    coordinator.markNotificationPermissionRequested()
                    coordinator.dismissNotificationOptInPill()
                }
                refreshUpgradeBubblePill()
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    appNotificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            com.flowlynx.browser.privacy.PrivateWorkspaceNotificationPolicy.PermissionButtonAction.OPEN_APP_NOTIFICATION_SETTINGS -> {
                if (::coordinator.isInitialized) {
                    coordinator.dismissNotificationOptInPill()
                }
                refreshUpgradeBubblePill()
                runCatching {
                    val intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
                    }
                    startActivity(intent)
                }.onFailure {
                    runCatching {
                        val fallback = Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", packageName, null),
                        )
                        startActivity(fallback)
                    }
                }
            }
        }
    }

    private fun refreshDownloadsSheetState() {
        if (!::coordinator.isInitialized) return
        val isPrivate = runCatching { coordinator.activeWorkspace().isPrivate }.getOrDefault(false)
        downloadsPanelState = coordinator.getDownloadsPanelState(isPrivate)
    }

    private fun showDownloadsSheet(returnToPageMenu: Boolean = false) {
        if (!browserActionsReady()) return
        val workspace = runCatching { coordinator.activeWorkspace() }.getOrNull() ?: return
        val isPrivate = workspace.isPrivate
        refreshDownloadsSheetState()
        lifecycleScope.launch {
            runCatching { coordinator.ensureDownloadsHydrated() }
            if (!isFinishing && !isDestroyed) {
                refreshDownloadsSheetState()
            }
        }
        coordinator.setDownloadsPanelVisible(true)
        var returningToMenu = false
        val sheet = com.flowlynx.browser.menu.BrowserSurfaceSheet(
            theme = workspace.theme,
            private = isPrivate,
            onDismissed = {
                if (::coordinator.isInitialized) coordinator.setDownloadsPanelVisible(false)
                if (returnToPageMenu) {
                    resolveParkedPageMenuOnSubpanelExit(returningToMenu)
                }
                if (!returningToMenu) focusHistoryInvoker()
            },
            fullHeight = true,
            scrollable = false,
            themeMode = composeThemeMode,
            extraExpressiveRadii = composeExtraExpressiveRadii,
        ) {
            androidx.activity.compose.BackHandler(enabled = returnToPageMenu) {
                returningToMenu = true
                visibleSheet()?.dismissAllowingStateLoss()
            }
            com.flowlynx.browser.downloads.DownloadsPanelContent(
                state = downloadsPanelState,
                isPrivate = isPrivate,
                onBack = {
                    if (returnToPageMenu) returningToMenu = true
                    visibleSheet()?.dismissAllowingStateLoss()
                },
                onOpen = { item -> openDownloadedItem(item) },
                onShare = { item -> shareDownloadedItem(item) },
                onCancel = { item ->
                    if (coordinator.cancelDownload(item.id)) {
                        toastShort(getString(R.string.downloads_cancelled_toast))
                        refreshDownloadsSheetState()
                    }
                },
                onRetry = { item ->
                    val retryReq = coordinator.retryRequestForDownload(item.id)
                    if (retryReq != null) {
                        enqueueDownloadRequest(retryReq)
                        refreshDownloadsSheetState()
                    }
                },
                onRemove = { item ->
                    coordinator.removeDownloadEntry(item.id, item.isPrivate)
                    refreshDownloadsSheetState()
                },
                onClearCompleted = {
                    coordinator.clearCompletedDownloads(isPrivate)
                    refreshDownloadsSheetState()
                },
            )
        }
        showSingleSheet(sheet, "BrowserSurfaceSheet")
    }

    private fun openDownloadedItem(item: com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadItem) {
        val rawUri = item.localUri
        if (item.fileMissing || rawUri.isNullOrBlank()) {
            toastShort(getString(R.string.downloads_file_missing_toast))
            return
        }
        val uri = runCatching { Uri.parse(rawUri) }.getOrNull() ?: run {
            toastShort(getString(R.string.downloads_file_missing_toast))
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, item.mimeType ?: "*/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(intent) }.onFailure {
            toastShort(getString(R.string.downloads_open_failed_toast))
        }
    }

    private fun shareDownloadedItem(item: com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadItem) {
        val rawUri = item.localUri
        if (item.fileMissing || rawUri.isNullOrBlank()) {
            toastShort(getString(R.string.downloads_file_missing_toast))
            return
        }
        val uri = runCatching { Uri.parse(rawUri) }.getOrNull() ?: return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = item.mimeType ?: "*/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            startActivity(Intent.createChooser(intent, getString(R.string.context_menu_share_chooser)))
        }
    }

    /**
     * System picker for a local `.xpi`. Picker cancel delivers null and
     * leaves nothing installed; no traversal (staged names are sanitized).
     */
    private val xpiPickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            onXpiPicked(uri)
        }

    private var backupExportOptionsState by mutableStateOf(
        com.flowlynx.browser.storage.BackupCodec.ExportOptions(),
    )
    private var backupPendingImportState by mutableStateOf<com.flowlynx.browser.storage.BackupCodec.ParseResult.Success?>(null)
    private var backupStatusMessageState by mutableStateOf<String?>(null)
    private var backupErrorMessageState by mutableStateOf<String?>(null)

    private val backupExportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
            if (uri == null || !::coordinator.isInitialized) return@registerForActivityResult
            val options = backupExportOptionsState
            lifecycleScope.launch {
                val result = runCatching {
                    val prefs = coordinator.appPreferences
                    val settings = if (options.includeSettings && prefs != null) {
                        val raw = prefs.readRawPreferencesSnapshot()
                        com.flowlynx.browser.storage.BackupCodec.BackupSettings(
                            themeMode = AppPreferences.resolveThemeMode(raw[AppPreferences.THEME_MODE]),
                            extraExpressiveRadii = AppPreferences.resolveExtraExpressiveRadii(raw[AppPreferences.EXTRA_EXPRESSIVE_RADII]),
                            searchEngineUrl = AppPreferences.resolveSearchTemplate(raw[AppPreferences.DEFAULT_SEARCH_ENGINE_URL]),
                            desktopSiteDefault = AppPreferences.resolveDesktopSiteDefault(raw[AppPreferences.DESKTOP_SITE_DEFAULT]),
                            wideTabLayoutMode = AppPreferences.resolveWideTabLayoutMode(raw[AppPreferences.WIDE_TAB_LAYOUT_MODE]),
                            sideRailPosition = AppPreferences.sanitizeSideRailPosition(raw[AppPreferences.SIDE_RAIL_POSITION]),
                            backgroundPlayEnabled = AppPreferences.resolveBackgroundPlayEnabled(raw[AppPreferences.BACKGROUND_PLAY_ENABLED]),
                            autoPipEnabled = AppPreferences.resolveAutoPipEnabled(raw[AppPreferences.AUTO_PIP_ENABLED]),
                            fullscreenOrientationMode = AppPreferences.resolveFullscreenOrientationMode(raw[AppPreferences.FULLSCREEN_ORIENTATION_MODE]),
                            maxActiveSessions = raw[AppPreferences.MAX_ACTIVE_SESSIONS] ?: AppPreferences.DEFAULT_MAX_ACTIVE_SESSIONS,
                            autoMorphBubble = AppPreferences.resolveAutoMorphBubble(raw[AppPreferences.AUTO_MORPH_BUBBLE]),
                            bubbleAnchored = AppPreferences.resolveBubbleAnchored(raw[AppPreferences.BUBBLE_ANCHORED]),
                            bubbleMagneticSnap = AppPreferences.resolveBubbleMagneticSnap(raw[AppPreferences.BUBBLE_MAGNETIC_SNAP]),
                            showActiveMediaChip = AppPreferences.resolveShowActiveMediaChip(raw[AppPreferences.SHOW_ACTIVE_MEDIA_CHIP]),
                            pageZoomFactor = AppPreferences.resolvePageZoomFactor(raw[AppPreferences.PAGE_ZOOM_FACTOR]),
                            hapticFeedbackEnabled = AppPreferences.resolveHapticFeedbackEnabled(raw[AppPreferences.HAPTIC_FEEDBACK_ENABLED]),
                        )
                    } else {
                        null
                    }
                    val doc = coordinator.buildBackupDocument(
                        appVersion = currentAppVersionName(),
                        options = options,
                        settings = settings,
                    )
                    val encoded = com.flowlynx.browser.storage.BackupCodec.encode(doc)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(encoded.toByteArray(Charsets.UTF_8))
                            out.flush()
                        } ?: error("Could not open export destination.")
                    }
                    com.flowlynx.browser.storage.BackupCodec.preview(doc)
                }
                result.onSuccess { preview ->
                    backupErrorMessageState = null
                    backupStatusMessageState = "Exported backup (${preview.summaryLine()})."
                }.onFailure {
                    backupStatusMessageState = null
                    backupErrorMessageState = "Could not save backup file. Try another folder."
                }
            }
        }

    private val backupImportLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri == null) return@registerForActivityResult
            lifecycleScope.launch {
                val parsed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    try {
                        val bytes = contentResolver.openInputStream(uri)?.use { input ->
                            val buffer = java.io.ByteArrayOutputStream()
                            val chunk = ByteArray(8192)
                            var total = 0
                            while (true) {
                                val read = input.read(chunk)
                                if (read <= 0) break
                                total += read
                                if (total > com.flowlynx.browser.storage.BackupCodec.MAX_BACKUP_BYTES + 1) {
                                    return@use null
                                }
                                buffer.write(chunk, 0, read)
                            }
                            buffer.toByteArray()
                        } ?: return@withContext com.flowlynx.browser.storage.BackupCodec.ParseResult.Error(
                            "Could not read backup file (or file exceeds 2 MB).",
                        )
                        com.flowlynx.browser.storage.BackupCodec.decode(bytes.toString(Charsets.UTF_8))
                    } catch (_: Exception) {
                        com.flowlynx.browser.storage.BackupCodec.ParseResult.Error("Could not read selected file.")
                    }
                }
                when (parsed) {
                    is com.flowlynx.browser.storage.BackupCodec.ParseResult.Success -> {
                        backupPendingImportState = parsed
                        backupErrorMessageState = null
                        backupStatusMessageState = null
                    }
                    is com.flowlynx.browser.storage.BackupCodec.ParseResult.Error -> {
                        backupPendingImportState = null
                        backupStatusMessageState = null
                        backupErrorMessageState = parsed.message
                    }
                }
            }
        }

    private var isDefaultBrowserState by mutableStateOf(false)
    /** RAM-only active Settings route so returning from external Activities preserves exact sub-page. */
    private var activeSettingsRouteState: SettingsRoute? = null
    private var restoreSettingsRouteOnResume: SettingsRoute? = null
    private var suppressSettingsRestoreOnNextStop: Boolean = false
    private val isPlayStoreBuild: Boolean by lazy {
        com.flowlynx.browser.release.GitHubReleaseChecker.isPlayStoreInstall(applicationContext)
    }
    private var settingsUpdateStatusState by mutableStateOf<com.flowlynx.browser.settings.SettingsUpdateStatus>(
        com.flowlynx.browser.settings.SettingsUpdateStatus.Idle,
    )
    private var updateCheckJob: kotlinx.coroutines.Job? = null
    private var autoUpdateCheckAttemptedThisSession: Boolean = false
    private var dismissedUpdateTagThisSession: String? = null
    private var upgradeBubblePillView: ComposeView? = null
    private var upgradeBubblePillModelState by mutableStateOf<com.flowlynx.browser.release.UpgradeBannerPolicy.BubblePillModel?>(null)

    private fun maybeScheduleAutoUpdateCheck() {
        if (isPlayStoreBuild || autoUpdateCheckAttemptedThisSession || !::coordinator.isInitialized) return
        val prefs = coordinator.appPreferences ?: return
        autoUpdateCheckAttemptedThisSession = true
        lifecycleScope.launch {
            val snapshot = runCatching { prefs.readRawPreferencesSnapshot() }.getOrNull() ?: return@launch
            val autoEnabled = AppPreferences.resolveAutoUpdateCheckEnabled(
                snapshot[AppPreferences.AUTO_UPDATE_CHECK_ENABLED],
            )
            val lastCheckMs = AppPreferences.sanitizeEpochMs(
                snapshot[AppPreferences.LAST_UPDATE_CHECK_EPOCH_MS],
            )
            val installer = com.flowlynx.browser.release.GitHubReleaseChecker.detectInstallerPackageName(applicationContext)
            if (com.flowlynx.browser.release.UpdateCheckPolicy.shouldRunAutoUpdateCheck(
                    installerPackageName = installer,
                    autoCheckEnabled = autoEnabled,
                    lastCheckEpochMs = lastCheckMs,
                    nowEpochMs = System.currentTimeMillis(),
                )
            ) {
                triggerUpdateCheck(manual = false)
            }
        }
    }

    private fun refreshUpgradeBubblePill() {
        if (isFinishing || isDestroyed || !::coordinator.isInitialized || !coordinator.isStartupReady) {
            upgradeBubblePillModelState = null
            upgradeBubblePillView?.visibility = View.GONE
            return
        }
        val avail = settingsUpdateStatusState as? com.flowlynx.browser.settings.SettingsUpdateStatus.UpdateAvailable
        val suppressed = isInPictureInPictureMode ||
            contentFullscreen ||
            tabOverviewOverlay?.isVisible == true ||
            visibleSheet() != null ||
            fastSetupCompose != null ||
            urlEditorExpanded ||
            activeMediaChipModelState != null
        val nextModel = com.flowlynx.browser.release.UpgradeBannerPolicy.resolveVisiblePill(
            showUpgradePill = coordinator.showWhatsNewUpgradePill,
            currentVersionName = currentAppVersionName(),
            isPlayStoreInstall = isPlayStoreBuild,
            isOnStartPage = emptyCanvasTitle != null,
            availableUpdateTag = avail?.latestTag,
            availableUpdateUrl = avail?.releaseUrl,
            dismissedUpdateTag = dismissedUpdateTagThisSession,
            isSuppressed = suppressed,
            showNotificationOptInPill = coordinator.showNotificationOptInPill && !notificationsGrantedState,
        )
        upgradeBubblePillModelState = nextModel
        if (nextModel != null) {
            ensureUpgradeBubblePillView().visibility = View.VISIBLE
        } else {
            upgradeBubblePillView?.visibility = View.GONE
        }
    }

    private fun ensureUpgradeBubblePillView(): ComposeView {
        upgradeBubblePillView?.let { return it }
        val root = findViewById<android.widget.FrameLayout>(R.id.root_horizontal)
        val view = ComposeView(this).apply {
            layoutParams = android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            )
            setBrowserContent {
                com.flowlynx.browser.release.UpgradeBubblePillOverlay(
                    model = upgradeBubblePillModelState,
                    onTap = { pill ->
                        when (pill) {
                            is com.flowlynx.browser.release.UpgradeBannerPolicy.BubblePillModel.UpgradeWhatsNew -> {
                                coordinator.dismissWhatsNewUpgradePill(swipedAway = false)
                                refreshUpgradeBubblePill()
                                showBrowserSettings(
                                    initialRoute = SettingsRoute.About(
                                        expandWhatsNew = true,
                                        openedFromUpgradePill = true,
                                    ),
                                )
                            }
                            is com.flowlynx.browser.release.UpgradeBannerPolicy.BubblePillModel.EnableNotifications -> {
                                requestAppNotificationsFromUser()
                            }
                            is com.flowlynx.browser.release.UpgradeBannerPolicy.BubblePillModel.UpdateAvailable -> {
                                dismissedUpdateTagThisSession = pill.latestTag
                                refreshUpgradeBubblePill()
                                if (com.flowlynx.browser.release.DirectUpdateBridge.isEnabledForContext(this@MainActivity)) {
                                    showBrowserSettings(
                                        initialRoute = SettingsRoute.About(
                                            expandWhatsNew = false,
                                            openedFromUpgradePill = true,
                                        ),
                                    )
                                } else if (browserActionsReady() &&
                                    coordinator.openUrlInNewTab(pill.releaseUrl, inBackground = false, openInPrivate = false) != null
                                ) {
                                    attachActiveSession()
                                    refreshToolbar()
                                }
                            }
                        }
                    },
                    onDismiss = { pill ->
                        when (pill) {
                            is com.flowlynx.browser.release.UpgradeBannerPolicy.BubblePillModel.UpgradeWhatsNew -> {
                                coordinator.dismissWhatsNewUpgradePill(swipedAway = true)
                            }
                            is com.flowlynx.browser.release.UpgradeBannerPolicy.BubblePillModel.EnableNotifications -> {
                                coordinator.dismissNotificationOptInPill()
                            }
                            is com.flowlynx.browser.release.UpgradeBannerPolicy.BubblePillModel.UpdateAvailable -> {
                                dismissedUpdateTagThisSession = pill.latestTag
                            }
                        }
                        refreshUpgradeBubblePill()
                    },
                )
            }
        }
        root.addView(view)
        upgradeBubblePillView = view
        return view
    }

    private fun currentAppVersionName(): String = try {
        packageManager.getPackageInfo(packageName, 0)?.versionName?.takeIf { it.isNotBlank() } ?: "1.0"
    } catch (_: Exception) {
        "1.0"
    }

    private var directUpdateDownloadJob: kotlinx.coroutines.Job? = null

    private fun triggerUpdateCheck(manual: Boolean) {
        if (isPlayStoreBuild) return
        if (updateCheckJob?.isActive == true) return
        if (directUpdateDownloadJob?.isActive == true) return
        if (manual) {
            settingsUpdateStatusState = com.flowlynx.browser.settings.SettingsUpdateStatus.Checking
        }
        val currentVersion = currentAppVersionName()
        updateCheckJob = lifecycleScope.launch {
            val result = com.flowlynx.browser.release.GitHubReleaseChecker.fetchLatestRelease(currentVersion)
            val nowMs = System.currentTimeMillis()
            if (::coordinator.isInitialized) {
                runCatching { coordinator.appPreferences?.setLastUpdateCheckEpochMs(nowMs) }
            }
            settingsUpdateStatusState = when (result) {
                is com.flowlynx.browser.release.UpdateCheckPolicy.UpdateCheckResult.UpToDate ->
                    com.flowlynx.browser.settings.SettingsUpdateStatus.UpToDate(result.latestTag)
                is com.flowlynx.browser.release.UpdateCheckPolicy.UpdateCheckResult.UpdateAvailable -> {
                    val directPkg = if (com.flowlynx.browser.release.DirectUpdateBridge.isEnabledForContext(this@MainActivity)) {
                        com.flowlynx.browser.release.UpdateCheckPolicy.selectDirectUpdatePackage(
                            assets = result.assets,
                            supportedAbis = android.os.Build.SUPPORTED_ABIS.toList(),
                        )
                    } else {
                        null
                    }
                    com.flowlynx.browser.settings.SettingsUpdateStatus.UpdateAvailable(
                        latestTag = result.latestTag,
                        releaseUrl = result.releaseUrl,
                        directPackage = directPkg,
                    )
                }
                com.flowlynx.browser.release.UpdateCheckPolicy.UpdateCheckResult.Failed ->
                    if (manual) {
                        com.flowlynx.browser.settings.SettingsUpdateStatus.Failed
                    } else {
                        settingsUpdateStatusState
                    }
            }
            refreshUpgradeBubblePill()
        }
    }

    private fun startDirectUpdateDownload(
        latestTag: String,
        pkg: com.flowlynx.browser.release.UpdateCheckPolicy.DirectUpdatePackage,
    ) {
        if (!com.flowlynx.browser.release.DirectUpdateBridge.isEnabledForContext(this)) return
        if (directUpdateDownloadJob?.isActive == true) return
        val fallbackReleaseUrl = (settingsUpdateStatusState as? com.flowlynx.browser.settings.SettingsUpdateStatus.UpdateAvailable)?.releaseUrl
            ?: com.flowlynx.browser.release.UpdateCheckPolicy.GITHUB_RELEASES_PAGE_URL
        fun formatMb(bytes: Long): String =
            if (bytes > 0L) String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0)) else "…"
        settingsUpdateStatusState = com.flowlynx.browser.settings.SettingsUpdateStatus.Downloading(
            latestTag = latestTag,
            progressPercent = 0,
            downloadedMb = "0.0 MB",
            totalMb = formatMb(pkg.apkAsset.sizeBytes),
        )
        directUpdateDownloadJob = lifecycleScope.launch {
            val outcome = try {
                com.flowlynx.browser.release.DirectUpdateDownloader.downloadAndVerify(
                    context = applicationContext,
                    pkg = pkg,
                    onProgress = { downloaded, total ->
                        val pct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
                        runOnUiThread {
                            if (!isFinishing && !isDestroyed) {
                                settingsUpdateStatusState = com.flowlynx.browser.settings.SettingsUpdateStatus.Downloading(
                                    latestTag = latestTag,
                                    progressPercent = pct,
                                    downloadedMb = formatMb(downloaded),
                                    totalMb = formatMb(total),
                                )
                            }
                        }
                    },
                    onVerifying = {
                        runOnUiThread {
                            if (!isFinishing && !isDestroyed) {
                                settingsUpdateStatusState = com.flowlynx.browser.settings.SettingsUpdateStatus.Verifying(latestTag)
                            }
                        }
                    },
                )
            } catch (ce: kotlinx.coroutines.CancellationException) {
                settingsUpdateStatusState = com.flowlynx.browser.settings.SettingsUpdateStatus.UpdateAvailable(
                    latestTag = latestTag,
                    releaseUrl = fallbackReleaseUrl,
                    directPackage = pkg,
                )
                throw ce
            }
            if (isFinishing || isDestroyed) return@launch
            when (outcome) {
                is com.flowlynx.browser.release.DirectUpdateDownloader.DownloadOutcome.Verified -> {
                    val canInstall = com.flowlynx.browser.release.DirectUpdateBridge.canRequestPackageInstalls(this@MainActivity)
                    settingsUpdateStatusState = com.flowlynx.browser.settings.SettingsUpdateStatus.ReadyToInstall(
                        latestTag = latestTag,
                        apkPath = outcome.apkFile.absolutePath,
                        needsInstallPermission = !canInstall,
                    )
                    if (canInstall) {
                        launchReadyUpdateInstall(outcome.apkFile.absolutePath)
                    }
                }
                is com.flowlynx.browser.release.DirectUpdateDownloader.DownloadOutcome.Failed -> {
                    settingsUpdateStatusState = com.flowlynx.browser.settings.SettingsUpdateStatus.InstallError(
                        latestTag = latestTag,
                        message = outcome.message,
                        releaseUrl = fallbackReleaseUrl,
                    )
                }
            }
        }
    }

    private fun cancelDirectUpdateDownload() {
        directUpdateDownloadJob?.cancel()
        directUpdateDownloadJob = null
    }

    private fun launchReadyUpdateInstall(apkPath: String) {
        if (!com.flowlynx.browser.release.DirectUpdateBridge.isEnabledForContext(this)) return
        val file = java.io.File(apkPath)
        if (!file.isFile) {
            toastShort("Update file missing. Please download again.")
            triggerUpdateCheck(manual = true)
            return
        }
        if (!com.flowlynx.browser.release.DirectUpdateBridge.canRequestPackageInstalls(this)) {
            val permIntent = com.flowlynx.browser.release.DirectUpdateBridge.createInstallPermissionSettingsIntent(this)
            if (permIntent != null) {
                runCatching { startActivity(permIntent) }
            }
            return
        }
        val installIntent = com.flowlynx.browser.release.DirectUpdateBridge.createInstallApkIntent(this, file)
        if (installIntent != null) {
            runCatching { startActivity(installIntent) }
        }
    }
    private var wasInPictureInPictureMode: Boolean = false
    private var pipActionReceiverRegistered: Boolean = false
    private var activeMediaChipView: ComposeView? = null
    private var activeMediaChipModelState by mutableStateOf<com.flowlynx.browser.media.ActiveMediaChipPolicy.ChipModel?>(null)
    private var dismissedMediaChipTabId: java.util.UUID? = null
    private var pageZoomFactorState by mutableFloatStateOf(AppPreferences.DEFAULT_PAGE_ZOOM_FACTOR)

    private val pipActionReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            if (intent?.action != ACTION_PIP_TOGGLE_PLAY_PAUSE || !::coordinator.isInitialized) return
            val isPlaying = coordinator.activeMediaSnapshot?.state ==
                com.flowlynx.browser.media.MediaPlaybackPolicy.PlaybackState.PLAYING
            coordinator.handleMediaControlCommand(
                if (isPlaying) FlowlynxApp.MediaControlCommand.Pause else FlowlynxApp.MediaControlCommand.Play,
            )
        }
    }

    private fun registerPipActionReceiver() {
        if (pipActionReceiverRegistered) return
        try {
            androidx.core.content.ContextCompat.registerReceiver(
                this,
                pipActionReceiver,
                android.content.IntentFilter(ACTION_PIP_TOGGLE_PLAY_PAUSE),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            pipActionReceiverRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterPipActionReceiver() {
        if (!pipActionReceiverRegistered) return
        try {
            unregisterReceiver(pipActionReceiver)
        } catch (_: Exception) {
        } finally {
            pipActionReceiverRegistered = false
        }
    }

    private fun isForegroundTabActivelyPlayingMedia(): Boolean {
        if (!::coordinator.isInitialized) return false
        val snap = coordinator.activeMediaSnapshot ?: return false
        val activeTabId = coordinator.activeTabOrNull()?.id ?: return false
        return snap.tabId == activeTabId &&
            snap.state == com.flowlynx.browser.media.MediaPlaybackPolicy.PlaybackState.PLAYING
    }

    private fun buildPictureInPictureParams(autoEnter: Boolean): android.app.PictureInPictureParams {
        val snap = if (::coordinator.isInitialized) coordinator.activeMediaSnapshot else null
        val isPlaying = snap?.state == com.flowlynx.browser.media.MediaPlaybackPolicy.PlaybackState.PLAYING
        val hasPlatformMediaSession = ::coordinator.isInitialized &&
            com.flowlynx.browser.media.MediaPlaybackPolicy.shouldKeepMediaServiceAlive(
                snap,
                coordinator.backgroundPlayEnabled,
            )
        val aspect = com.flowlynx.browser.media.PipPolicy.resolveAspectRatio(
            videoWidth = snap?.videoWidth ?: 0,
            videoHeight = snap?.videoHeight ?: 0,
        )
        val actions = if (com.flowlynx.browser.media.PipPolicy.shouldAttachManualPipActions(hasPlatformMediaSession)) {
            val toggleIntent = android.app.PendingIntent.getBroadcast(
                this,
                1320,
                Intent(ACTION_PIP_TOGGLE_PLAY_PAUSE).setPackage(packageName),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
            )
            val actionTitle = getString(if (isPlaying) R.string.media_action_pause else R.string.media_action_play)
            val actionIcon = android.graphics.drawable.Icon.createWithResource(
                this,
                if (isPlaying) R.drawable.ic_media_pause else R.drawable.ic_media_play,
            )
            listOf(android.app.RemoteAction(actionIcon, actionTitle, actionTitle, toggleIntent))
        } else {
            emptyList()
        }
        val builder = android.app.PictureInPictureParams.Builder()
            .setAspectRatio(android.util.Rational(aspect.numerator, aspect.denominator))
            .setActions(actions)
        if (::geckoView.isInitialized) {
            val rect = android.graphics.Rect()
            if (geckoView.getGlobalVisibleRect(rect) && !rect.isEmpty) {
                val centered = com.flowlynx.browser.media.PipPolicy.computeCenteredSourceRect(
                    container = com.flowlynx.browser.media.PipPolicy.RectBounds(
                        rect.left,
                        rect.top,
                        rect.right,
                        rect.bottom,
                    ),
                    aspect = aspect,
                )
                builder.setSourceRectHint(
                    android.graphics.Rect(centered.left, centered.top, centered.right, centered.bottom),
                )
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun updatePictureInPictureParams() {
        if (isFinishing || isDestroyed || !::coordinator.isInitialized) return
        val arm = com.flowlynx.browser.media.PipPolicy.shouldArmAutoPip(
            autoPipEnabled = coordinator.autoPipEnabled,
            isTabFullscreen = coordinator.isActiveTabFullscreen(),
            isMediaPlaying = isForegroundTabActivelyPlayingMedia(),
            isOverviewVisible = tabOverviewOverlay?.isVisible == true,
            hasBlockingSheet = visibleSheet() != null || pageMenuVisible,
            isFastSetupVisible = fastSetupCompose != null,
        )
        runCatching {
            setPictureInPictureParams(buildPictureInPictureParams(autoEnter = arm))
        }
    }

    private fun refreshActiveMediaChip() {
        if (isFinishing || isDestroyed || !::coordinator.isInitialized || !coordinator.isStartupReady) {
            activeMediaChipModelState = null
            activeMediaChipView?.visibility = View.GONE
            return
        }
        val snap = coordinator.activeMediaSnapshot
        if (snap == null || (dismissedMediaChipTabId != null && snap.tabId != dismissedMediaChipTabId)) {
            dismissedMediaChipTabId = null
        }
        val visibleIds = buildSet {
            coordinator.activeTabOrNull()?.id?.let(::add)
            resolveCurrentSplitLayout()?.visibleTabIds?.forEach(::add)
        }
        val activeWorkspace = runCatching { coordinator.activeWorkspace() }.getOrNull()
        val mediaWorkspaceName = snap?.let { s ->
            coordinator.workspaces.firstOrNull { it.id == s.workspaceId }?.name
        }
        val suppressed = isInPictureInPictureMode ||
            contentFullscreen ||
            tabOverviewOverlay?.isVisible == true ||
            visibleSheet() != null ||
            fastSetupCompose != null ||
            urlEditorExpanded
        val nextModel = com.flowlynx.browser.media.ActiveMediaChipPolicy.resolveChip(
            snapshot = snap,
            visibleTabIds = visibleIds,
            activeWorkspaceId = activeWorkspace?.id,
            mediaWorkspaceName = mediaWorkspaceName,
            isSuppressed = suppressed,
            enabled = coordinator.showActiveMediaChip,
            dismissedForTabId = dismissedMediaChipTabId,
        )
        activeMediaChipModelState = nextModel
        if (nextModel != null) {
            ensureActiveMediaChipView().visibility = View.VISIBLE
        } else {
            activeMediaChipView?.visibility = View.GONE
        }
    }

    private fun ensureActiveMediaChipView(): ComposeView {
        activeMediaChipView?.let { return it }
        val root = findViewById<android.widget.FrameLayout>(R.id.root_horizontal)
        val view = ComposeView(this).apply {
            layoutParams = android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            )
            setBrowserContent {
                com.flowlynx.browser.media.ActiveMediaChipOverlay(
                    model = activeMediaChipModelState,
                    onJumpToTab = {
                        if (browserActionsReady() && coordinator.focusActiveMediaTab()) {
                            attachActiveSession()
                            refreshToolbar()
                        }
                    },
                    onPauseMedia = {
                        if (::coordinator.isInitialized) {
                            coordinator.handleMediaControlCommand(FlowlynxApp.MediaControlCommand.Pause)
                        }
                    },
                    onDismiss = {
                        dismissedMediaChipTabId = activeMediaChipModelState?.tabId
                        refreshActiveMediaChip()
                    },
                )
            }
        }
        root.addView(view)
        activeMediaChipView = view
        return view
    }

    private val defaultBrowserRoleLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            refreshDefaultBrowserState()
        }

    private fun refreshDefaultBrowserState() {
        isDefaultBrowserState = runCatching {
            val roleManager = getSystemService(android.app.role.RoleManager::class.java)
            roleManager?.isRoleHeld(android.app.role.RoleManager.ROLE_BROWSER) == true
        }.getOrDefault(false)
    }

    private fun requestDefaultBrowserRole() {
        runCatching {
            val roleManager = getSystemService(android.app.role.RoleManager::class.java)
            if (roleManager != null &&
                roleManager.isRoleAvailable(android.app.role.RoleManager.ROLE_BROWSER) &&
                !roleManager.isRoleHeld(android.app.role.RoleManager.ROLE_BROWSER)
            ) {
                defaultBrowserRoleLauncher.launch(
                    roleManager.createRequestRoleIntent(android.app.role.RoleManager.ROLE_BROWSER),
                )
                return
            }
            startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        }.onFailure {
            runCatching {
                startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            }
        }
    }

    private var permissionDialog: androidx.appcompat.app.AlertDialog? = null
    private var permissionDialogRequest: FlowlynxApp.PermissionPromptRequest? = null
    private var siteSettingsDialogShown: Boolean = false

    companion object {
        // A new process never reuses an old process's launcher identity (avoids SecureRandom in <clinit>).
        private val PERMISSION_RESULT_KEY =
            "site-permission-os:${android.os.Process.myPid()}:${android.os.SystemClock.elapsedRealtimeNanos()}"
        // Only launcher routing primitives, in process RAM. No request, origin, URI or decision
        // enters saved instance state, even when private UI recreation clears the Bundle.
        private var permissionResultRouting: Bundle? = null
        private var permissionResultRoutingOwner: FlowlynxApp.OsPermissionHandoff? = null
        private const val ACTION_PIP_TOGGLE_PLAY_PAUSE = "com.flowlynx.media.PIP_TOGGLE_PLAY_PAUSE"
    }

    private var ownedOsPermissionHandoff: FlowlynxApp.OsPermissionHandoff? = null
    private var osPermissionLauncher = registerOsPermissionLauncher()

    private fun registerOsPermissionLauncher(): androidx.activity.result.ActivityResultLauncher<Array<String>> =
        activityResultRegistry.register(PERMISSION_RESULT_KEY, ActivityResultContracts.RequestMultiplePermissions()) {
            val app = application as FlowlynxApp
            val expected = ownedOsPermissionHandoff
            // AndroidX retires its launched key after this callback returns. Keep the slot
            // reserved until then, and bind the posted completion to the exact old slot.
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (expected == null || app.osPermissionHandoff !== expected) return@post
                val pending = app.drainOsPermissionHandoff() ?: return@post
                ownedOsPermissionHandoff = null
                (app.uiCallbacks as? MainActivity)?.takeIf { it.ownedOsPermissionHandoff === pending }
                    ?.ownedOsPermissionHandoff = null
                if (permissionResultRoutingOwner === pending) {
                    permissionResultRouting = null
                    permissionResultRoutingOwner = null
                }
                rotateOsPermissionLauncher()
                (app.uiCallbacks as? MainActivity)?.takeIf { it !== this }?.rotateOsPermissionLauncher()
                if (!pending.request.state.isTerminal) {
                    val allowed = SitePermissions.osPermissionsFor(pending.request.capabilities).all(::isPermissionGranted)
                    // Android reports Back/cancellation as denied permissions on some releases.
                    // Only explicit native Deny changes site consent; failed OS approval preserves it.
                    pending.respond(if (allowed) FlowlynxApp.PromptChoice.ALLOW else FlowlynxApp.PromptChoice.CANCEL)
                    if (!allowed) Toast.makeText(this, getString(R.string.permission_os_denied), Toast.LENGTH_SHORT).show()
                }
            }
        }

    private fun rotateOsPermissionLauncher() {
        osPermissionLauncher.unregister()
        osPermissionLauncher = registerOsPermissionLauncher()
    }

    private fun retainPermissionResultRouting() {
        if (!::coordinator.isInitialized) return
        val owned = ownedOsPermissionHandoff ?: return
        if (coordinator.osPermissionHandoff !== owned) return
        val registry = Bundle()
        activityResultRegistry.onSaveInstanceState(registry)
        val keys = registry.getStringArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS") ?: return
        val codes = registry.getIntegerArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_RCS") ?: return
        val index = keys.indexOf(PERMISSION_RESULT_KEY)
        if (index < 0 || index >= codes.size) return
        permissionResultRoutingOwner = owned
        permissionResultRouting = Bundle().apply {
            putStringArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS", arrayListOf(PERMISSION_RESULT_KEY))
            putIntegerArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_RCS", arrayListOf(codes[index]))
            putStringArrayList("KEY_COMPONENT_ACTIVITY_LAUNCHED_KEYS", arrayListOf(PERMISSION_RESULT_KEY))
            putBundle("KEY_COMPONENT_ACTIVITY_PENDING_RESULT", Bundle())
        }
    }

    /** Merge the retained permission primitives without replacing other launcher state. */
    private fun restorePermissionResultRouting(retained: Bundle) {
        val retainedKeys = retained.getStringArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS") ?: return
        val retainedCodes = retained.getIntegerArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_RCS") ?: return
        if (retainedKeys != arrayListOf(PERMISSION_RESULT_KEY) || retainedCodes.size != 1) return
        val current = Bundle()
        activityResultRegistry.onSaveInstanceState(current)
        val keys = current.getStringArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS") ?: arrayListOf()
        val codes = current.getIntegerArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_RCS") ?: arrayListOf()
        val index = keys.indexOf(PERMISSION_RESULT_KEY)
        if (index >= 0) codes[index] = retainedCodes.single()
        else { keys.add(PERMISSION_RESULT_KEY); codes.add(retainedCodes.single()) }
        val launched = current.getStringArrayList("KEY_COMPONENT_ACTIVITY_LAUNCHED_KEYS") ?: arrayListOf()
        if (PERMISSION_RESULT_KEY !in launched) launched.add(PERMISSION_RESULT_KEY)
        current.putStringArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS", keys)
        current.putIntegerArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_RCS", codes)
        current.putStringArrayList("KEY_COMPONENT_ACTIVITY_LAUNCHED_KEYS", launched)
        // current's pending results and every unrelated registered/launched key stay intact.
        activityResultRegistry.onRestoreInstanceState(current)
    }

    private fun retireFinishingPermissionHandoff() {
        val owned = ownedOsPermissionHandoff ?: return
        if (!isFinishing || coordinator.osPermissionHandoff !== owned) return
        coordinator.drainOsPermissionHandoff()
        ownedOsPermissionHandoff = null
        if (permissionResultRoutingOwner === owned) {
            permissionResultRouting = null
            permissionResultRoutingOwner = null
        }
    }

    override fun onPermissionRequestCancelled(request: FlowlynxApp.PermissionPromptRequest) {
        if (permissionDialogRequest?.state !== request.state) return
        permissionDialogRequest = null
        permissionDialog?.dismiss()
        permissionDialog = null
    }

    private fun interruptSitePermission() {
        if (::coordinator.isInitialized && coordinator.ownsUi(this)) coordinator.cancelPendingSitePermission()
    }

    private fun buildFastRootView(): android.widget.FrameLayout {
        val match = android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        val root = android.widget.FrameLayout(this).apply {
            id = R.id.root_horizontal
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        val workspaceRow = android.widget.FrameLayout(this).apply {
            id = R.id.browser_workspace_row
            addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                val widthChanged = (right - left) != (oldRight - oldLeft)
                val heightChanged = (bottom - top) != (oldBottom - oldTop)
                if ((widthChanged || heightChanged) && ::toolbarFragment.isInitialized) {
                    post { if (!isFinishing && !isDestroyed) applyAdaptiveLayout() }
                }
            }
        }
        val contentViewport = android.widget.FrameLayout(this).apply {
            id = R.id.content_viewport
        }
        val mainColumn = android.widget.LinearLayout(this).apply {
            id = R.id.main_column
            orientation = android.widget.LinearLayout.VERTICAL
        }
        contentViewport.addView(
            mainColumn,
            android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        workspaceRow.addView(contentViewport, android.widget.FrameLayout.LayoutParams(match))
        root.addView(workspaceRow, android.widget.FrameLayout.LayoutParams(match))
        val toolbarContainer = android.widget.FrameLayout(this).apply {
            id = R.id.toolbar_fragment
            isSaveEnabled = false
        }
        root.addView(toolbarContainer, android.widget.FrameLayout.LayoutParams(match))
        return root
    }

    private var restoringOverlayView: ComposeView? = null
    private var restoringOverlayVisible by mutableStateOf(false)
    private var restoringOverlayText by mutableStateOf("")
    private var restoringOverlayPreview by mutableStateOf<android.graphics.Bitmap?>(null)
    private var composeAppIconVariant by mutableStateOf(com.flowlynx.browser.settings.AppIconPolicy.DEFAULT_ICON_VARIANT)
    private var composeAppIconDark by mutableStateOf(com.flowlynx.browser.settings.AppIconPolicy.DEFAULT_ICON_DARK)

    private fun ensureRestoringOverlayView(): ComposeView? {
        restoringOverlayView?.let { return it }
        val viewport = findViewById<android.widget.FrameLayout>(R.id.content_viewport) ?: return null
        val overlay = ComposeView(this).apply {
            id = R.id.recovery_status
            visibility = View.GONE
            isSaveEnabled = false
            isSaveFromParentEnabled = false
            setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setBrowserContent {
                com.flowlynx.browser.recovery.RestoringPageOverlay(
                    visible = restoringOverlayVisible,
                    statusText = restoringOverlayText,
                    previewBitmap = restoringOverlayPreview,
                    appIconVariant = composeAppIconVariant,
                    appIconDark = composeAppIconDark,
                )
            }
        }
        viewport.addView(
            overlay,
            android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        restoringOverlayView = overlay
        return overlay
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        coordinator = application as FlowlynxApp
        hydrateInitialAppearance()
        coordinator.ensureDefaultWorkspace()
        setContentView(buildFastRootView())
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main_column)) { page, insets ->
            val safe = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.displayCutout())
            val insetsChanged = safe != lastSafeInsets
            lastSafeInsets = safe
            if (contentFullscreen || isSplitModeActive()) {
                page.setPadding(0, 0, 0, 0)
            } else if (isZenSidebarDocked()) {
                val dockRight = isZenSidebarDockedRight()
                page.setPadding(
                    if (dockRight) safe.left else 0,
                    safe.top,
                    if (dockRight) 0 else safe.right,
                    safe.bottom,
                )
            } else {
                page.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            }
            if (insetsChanged && isSplitModeActive()) {
                page.post { if (!isFinishing && !isDestroyed) applyAdaptiveLayout() }
            }
            insets
        }
        androidx.core.view.ViewCompat.requestApplyInsets(findViewById(R.id.main_column))

        if (coordinator.osPermissionHandoff != null &&
            permissionResultRoutingOwner === coordinator.osPermissionHandoff) {
            ownedOsPermissionHandoff = coordinator.osPermissionHandoff
            permissionResultRouting?.let(::restorePermissionResultRouting)
        }
        // Single system-bar + surface pass (replaces earlier duplicate syncSystemBarAppearance calls).
        updateWorkspaceChromeTheme(coordinator.activeWorkspace().theme, coordinator.activeWorkspace().isPrivate)
        coordinator.uiCallbacks?.takeIf { it !== this }?.onUiReplaced()
        coordinator.uiCallbacks = this
        coordinator.permissionPrompter = { request, respond ->
            showSitePermissionPrompt(request, respond)
        }
        coordinator.webPromptHost = createWebPromptHost()
        // Spec 4.3: install the bounded RAM-only preview budget before any
        // capture can run; capture stays disabled until this is configured.
        try {
            TabPreviewCache.configure()
        } catch (_: Exception) {
        }

        try {
            onBackPressedDispatcher.addCallback(this, orderedBackCallback)
        } catch (_: Exception) {
        }

        // Fast Frame-0 path: if recreating with an existing Fragment or already-ready coordinator,
        // mount ToolbarFragment right away; on cold start, render the zero-Compose native Frame-0
        // chrome shell first and mount Compose + GeckoView + recovery immediately after Frame 0 draws.
        val existingToolbar = supportFragmentManager.findFragmentById(R.id.toolbar_fragment) as? ToolbarFragment
        if (existingToolbar != null || coordinator.isStartupReady) {
            ensureToolbarFragmentMounted()
            if (coordinator.isStartupReady) {
                attachActiveSession()
            }
            if (coordinator.pendingDismissCount() > 0) {
                showUndoSnackbar()
            }
            applyAdaptiveLayout()
        } else {
            installFrame0PillShell()
        }
        syncFullscreenPresentation()
        lastAppliedOrientation = resources.configuration.orientation
        lastDisplayRotation = currentDisplayRotation()
        registerDisplayRotationListener()
        registerPipActionReceiver()
        // Claimed deliveries outlive any individual Activity waiter.
        if (savedInstanceState == null) {
            claimAndClearExternalDelivery(intent)?.let(coordinator::retainExternalDelivery)
        }
        val decor = window.decorView
        // Trigger Compose ToolbarFragment + GeckoView + recovery strictly AFTER Frame 0 is
        // presented to SurfaceFlinger (via OnFrameMetricsAvailableListener, with a safety net)
        // so nothing stalls the OS first-frame Displayed commit.
        var postPresentRan = false
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        lateinit var frameMetricsListener: android.view.Window.OnFrameMetricsAvailableListener
        val runPostFrame0Hydration = Runnable {
            if (postPresentRan) return@Runnable
            postPresentRan = true
            runCatching { window.removeOnFrameMetricsAvailableListener(frameMetricsListener) }
            if (isFinishing || isDestroyed) return@Runnable
            // Run pre-warmed cold-start recovery (~40-60ms) BEFORE mounting Compose ToolbarFragment
            // so (1) recovery never queues 650ms behind Compose's first composition, (2) active
            // GeckoSession restore starts ~650ms earlier, and (3) ToolbarFragment composes ONCE
            // with final workspace/tab/startupReady state instead of recomposing twice.
            val mountChromeOnce = object {
                var mounted = false
                fun mount() {
                    if (mounted || isFinishing || isDestroyed) return
                    mounted = true
                    ensureToolbarFragmentMounted()
                    ensureGeckoView()
                    attachRuntimeOrientationDelegate()
                    applyAdaptiveLayout()
                    syncFullscreenPresentation()
                    observeChromePreferences()
                    if (!coordinator.isStartupReady) {
                        val delayed = Runnable {
                            if (!isFinishing && !isDestroyed && !coordinator.isStartupReady) {
                                installStartupStatus()
                            }
                        }
                        startupStatusDelayRunnable = delayed
                        decor.postDelayed(delayed, 180L)
                    }
                }
            }
            // Guarantee chrome mounts promptly even if recovery is artificially stalled in tests.
            decor.postDelayed({ mountChromeOnce.mount() }, 120L)
            lifecycleScope.launch {
                coordinator.performColdStartRecovery()
                mountChromeOnce.mount()
            }
            lifecycleScope.launch {
                coordinator.startupState.collect { state ->
                    if (!coordinator.ownsUi(this@MainActivity)) return@collect
                    val ready = state == ProcessStartup.State.Completed
                    if (state is ProcessStartup.State.Failed) {
                        mountChromeOnce.mount()
                        installStartupStatus()
                    }
                    if (ready) {
                        startupStatusDelayRunnable?.let(decor::removeCallbacks)
                        startupStatusDelayRunnable = null
                        mountChromeOnce.mount()
                    }
                    if (::toolbarFragment.isInitialized) {
                        toolbarFragment.setStartupReady(ready)
                    }
                    startupCompose?.visibility = if (ready) View.GONE else View.VISIBLE
                    syncModalAccessibilityIsolation()
                    applyAdaptiveLayout()
                    if (ready) {
                        attachActiveSession()
                        refreshToolbar()
                        if (coordinator.pendingDismissCount() > 0) {
                            showUndoSnackbar()
                        }
                        dispatchPendingExternalDeliveries()
                        if (!extensionsQueriedOnStartup) {
                            extensionsQueriedOnStartup = true
                            lifecycleScope.launch {
                                try {
                                    updateCachedExtensionCount(queryInstalledExtensions())
                                } catch (_: Exception) {
                                }
                            }
                        }
                        if (coordinator.needsFastSetup && fastSetupCompose == null) {
                            showFastSetupOverlay()
                        }
                    }
                }
            }
        }
        frameMetricsListener = android.view.Window.OnFrameMetricsAvailableListener { _, _, _ ->
            mainHandler.post(runPostFrame0Hydration)
        }
        runCatching { window.addOnFrameMetricsAvailableListener(frameMetricsListener, mainHandler) }
        // Safety fallback for headless / virtual displays that don't emit FrameMetrics.
        // Kept > 350ms so it never fires prematurely before Frame 0 commits to SurfaceFlinger.
        decor.postDelayed(runPostFrame0Hydration, 400L)
    }

    private fun observeChromePreferences() {
        observeWindowFoldFeatures()
        val prefs = coordinator.appPreferences ?: return
        lifecycleScope.launch {
            try {
                var lastAppliedHandlePref: Pair<String, Float>? = null
                prefs.chromeUiPrefs.collect { snap ->
                    val layoutChanged =
                        wideTabLayoutMode != snap.wideTabLayoutMode ||
                            zenSidebarWidthDp != snap.zenSidebarWidthDp ||
                            storedSideRail != snap.sideRailPosition
                    wideTabLayoutMode = snap.wideTabLayoutMode
                    if (snap.wideTabLayoutMode != AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR && zenSidebarOpen) {
                        zenSidebarOpen = false
                        zenSidebarCollapsedToBubble = false
                        zenSidebarUrlExpanded = false
                    }
                    zenSidebarWidthDp = snap.zenSidebarWidthDp
                    storedSideRail = snap.sideRailPosition
                    if (layoutChanged && !isFinishing && !isDestroyed) {
                        applyAdaptiveLayout()
                    }
                    val handlePref = snap.handleSide to snap.handleHeight
                    if (handlePref != lastAppliedHandlePref) {
                        lastAppliedHandlePref = handlePref
                        toolbarFragment.configureHandle(snap.handleSide, snap.handleHeight)
                    }
                    toolbarFragment.configureAutoMorphBubble(snap.autoMorphBubble)
                    toolbarFragment.configureBubbleAnchored(snap.bubbleAnchored)
                    toolbarFragment.configureBubbleMagneticSnap(snap.bubbleMagneticSnap)
                    toolbarFragment.configureBubbleScrollUpReveal(snap.bubbleScrollUpReveal)
                    toolbarFragment.configureBubbleAlpha(snap.bubbleAlpha)
                    val appearanceChanged =
                        composeThemeMode != snap.themeMode ||
                            composeExtraExpressiveRadii != snap.extraExpressiveRadii
                    composeThemeMode = snap.themeMode
                    composeExtraExpressiveRadii = snap.extraExpressiveRadii
                    if (appearanceChanged) {
                        coordinator.cacheAppearance(snap.themeMode, snap.extraExpressiveRadii)
                        toolbarFragment.updateAppearance(composeThemeMode, composeExtraExpressiveRadii)
                        syncSystemBarAppearance()
                    }
                    if (composeAppIconVariant != snap.appIconVariant || composeAppIconDark != snap.appIconDark) {
                        composeAppIconVariant = snap.appIconVariant
                        composeAppIconDark = snap.appIconDark
                        coordinator.cacheAppIcon(snap.appIconVariant, snap.appIconDark)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private fun observeWindowFoldFeatures() {
        lifecycleScope.launch {
            try {
                androidx.window.layout.WindowInfoTracker.getOrCreate(this@MainActivity)
                    .windowLayoutInfo(this@MainActivity)
                    .collect { info ->
                        val feature = info.displayFeatures
                            .filterIsInstance<androidx.window.layout.FoldingFeature>()
                            .firstOrNull()
                        val next = when (feature?.orientation) {
                            androidx.window.layout.FoldingFeature.Orientation.VERTICAL ->
                                com.flowlynx.browser.split.SplitScreenPolicy.HingeOrientation.VERTICAL
                            androidx.window.layout.FoldingFeature.Orientation.HORIZONTAL ->
                                com.flowlynx.browser.split.SplitScreenPolicy.HingeOrientation.HORIZONTAL
                            else ->
                                com.flowlynx.browser.split.SplitScreenPolicy.HingeOrientation.NONE
                        }
                        if (next != activeHingeOrientation) {
                            activeHingeOrientation = next
                            if (!isFinishing && !isDestroyed && ::toolbarFragment.isInitialized) {
                                applyAdaptiveLayout()
                            }
                        }
                    }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private fun ensureEmptyCanvasView(): ComposeView? {
        emptyCanvasView?.let { return it }
        val contentViewport = findViewById<android.widget.FrameLayout>(R.id.content_viewport) ?: return null
        return ComposeView(this).apply {
            emptyCanvasView = this
            visibility = View.GONE
            isSaveEnabled = false
            setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setBrowserContent {
                emptyCanvasTitle?.let { title ->
                    val activeWs = runCatching { coordinator.activeWorkspace() }.getOrNull()
                    val wsPrivate = activeWs?.isPrivate == true
                    val wsName = activeWs?.name ?: "Personal"
                    val wsEmoji = activeWs?.emoji ?: "favorite"
                    val pins: List<com.flowlynx.browser.workspaces.WorkspaceManager.SharedPinEntry> =
                        remember(wsPrivate, activeWs?.id, emptyCanvasTitle) {
                            if (wsPrivate) emptyList() else runCatching { coordinator.sharedPinEntries() }.getOrElse { emptyList() }
                        }
                    // Paint surface edge-to-edge behind transparent status/nav bars so Android 12
                    // never shows an unpainted strip above the Start Page, while SafeChromeOverlay
                    // keeps interactive content clear of system bars, cutouts, and folds.
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                        com.flowlynx.browser.toolbar.SafeChromeOverlay(preferRight = false, avoidIme = false) {
                            val horizontalInsets = com.flowlynx.browser.toolbar.FullscreenPolicy.resolveStartPageHorizontalInsets(
                                viewportWidthDp = maxWidth.value,
                                floatingRailSide = startPageFloatingRailSide,
                            )
                            val floatingPopoutActive = urlEditorExpanded && startPageFloatingRailSide != null
                            val bottomPad = if (startPageFloatingRailSide != null || isWideLayout()) 48.dp else 112.dp
                            val startPageContentAlpha by androidx.compose.animation.core.animateFloatAsState(
                                targetValue = if (zenSidebarUrlExpandedState && isZenSidebarDocked()) 0.14f else 1f,
                                label = "start-page-zen-search-dim",
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = startPageContentAlpha }
                                    .imePadding()
                                    .verticalScroll(androidx.compose.foundation.rememberScrollState())
                                    .padding(
                                        start = horizontalInsets.startDp.dp,
                                        end = horizontalInsets.endDp.dp,
                                        top = if (floatingPopoutActive) 20.dp else 48.dp,
                                        bottom = bottomPad,
                                    ),
                                verticalArrangement = if (floatingPopoutActive) Arrangement.Top else Arrangement.Center,
                                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                            ) {
                                if (wsPrivate) {
                                    Surface(
                                        shape = androidx.compose.foundation.shape.CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            com.flowlynx.ui.theme.WorkspaceGlyph(
                                                token = wsEmoji,
                                                isPrivate = true,
                                                size = 14.dp,
                                            )
                                            Text(
                                                text = wsName,
                                                style = MaterialTheme.typography.labelMedium,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(18.dp))
                                    Surface(
                                        modifier = Modifier.size(64.dp),
                                        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        border = androidx.compose.foundation.BorderStroke(
                                            1.dp,
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                        ),
                                    ) {
                                        Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
                                            androidx.compose.material3.Icon(
                                                imageVector = com.flowlynx.ui.theme.FlowlynxIcons.ShieldLock,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(34.dp),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(14.dp))
                                    Text(
                                        text = "Private Space",
                                        style = MaterialTheme.typography.displaySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = if (title == "No tabs in this workspace") title else "History isn\u2019t saved and cookies stay isolated",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    )
                                    Spacer(Modifier.height(22.dp))
                                } else {
                                    Surface(
                                        shape = androidx.compose.foundation.shape.CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            com.flowlynx.ui.theme.WorkspaceGlyph(
                                                token = wsEmoji,
                                                isPrivate = false,
                                                size = 14.dp,
                                            )
                                            Text(
                                                text = wsName,
                                                style = MaterialTheme.typography.labelMedium,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(18.dp))
                                    com.flowlynx.browser.onboarding.FlowlynxAppIconBadge(
                                        size = 64.dp,
                                        iconVariant = composeAppIconVariant,
                                        iconDark = composeAppIconDark,
                                        cornerRadius = 20.dp,
                                    )
                                    Spacer(Modifier.height(14.dp))
                                    Text(
                                        text = "Flowlynx",
                                        style = MaterialTheme.typography.displaySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = if (title == "No tabs in this workspace") title else "Search the web or enter an address",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    )
                                    Spacer(Modifier.height(22.dp))
                                }

                                val hasBottomSearchBar = startPageFloatingRailSide == null && !isWideLayout() && !isZenSidebarDocked()
                                if (com.flowlynx.browser.toolbar.FullscreenPolicy.shouldShowStartPageSearchBar(
                                        emptyCanvasVisible = true,
                                        urlEditorExpanded = urlEditorExpanded || zenSidebarUrlExpanded,
                                        hasBottomSearchBar = hasBottomSearchBar,
                                        zenSidebarDocked = isZenSidebarDocked(),
                                    )
                                ) {
                                    Surface(
                                        onClick = {
                                            if (browserActionsReady()) {
                                                coordinator.warmSearchEngineForFocus(isPrivate = wsPrivate)
                                            }
                                            if (isZenSidebarDocked()) {
                                                zenSidebarUrlExpanded = true
                                                zenSidebarUrlFocusNonce++
                                            } else {
                                                toolbarFragment.focusUrlInput()
                                            }
                                        },
                                        modifier = Modifier
                                            .widthIn(max = 520.dp)
                                            .fillMaxWidth()
                                            .heightIn(min = 52.dp),
                                        shape = androidx.compose.foundation.shape.CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 18.dp, vertical = 14.dp),
                                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            androidx.compose.material3.Icon(
                                                imageVector = com.flowlynx.ui.theme.FlowlynxIcons.Search,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Text(
                                                text = "Search or enter address",
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }

                                if (pins.isNotEmpty()) {
                                    Spacer(Modifier.height(24.dp))
                                    Text(
                                        text = "SHARED PINS",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        modifier = Modifier.padding(bottom = 10.dp),
                                    )
                                    androidx.compose.foundation.layout.FlowRow(
                                        modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp, androidx.compose.ui.Alignment.CenterHorizontally),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        for (pin in pins.take(6)) {
                                            val pinLabel = com.flowlynx.browser.workspaces.WorkspaceManager.sharedPinLabel(pin)
                                            Surface(
                                                onClick = {
                                                    if (toolbarFragment.isUrlExpanded()) toolbarFragment.cancelExpandedInput()
                                                    zenSidebarUrlExpanded = false
                                                    runCatching { java.util.UUID.fromString(pin.tabId) }.getOrNull()?.let { uuid ->
                                                        coordinator.openSharedPin(uuid)
                                                        attachActiveSession()
                                                        refreshToolbar()
                                                    }
                                                },
                                                shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainer,
                                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    androidx.compose.material3.Icon(
                                                        imageVector = com.flowlynx.ui.theme.FlowlynxIcons.PushPin,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(15.dp),
                                                    )
                                                    Text(
                                                        text = pinLabel,
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }.also {
            contentViewport.addView(it, android.widget.FrameLayout.LayoutParams(-1, -1))
        }
    }

    private fun installStartupStatus() {
        if (startupCompose != null) {
            startupCompose?.visibility = if (coordinator.isStartupReady) View.GONE else View.VISIBLE
            return
        }
        val content = findViewById<android.widget.FrameLayout>(android.R.id.content)
        startupCompose = ComposeView(this).also { status ->
            status.isSaveEnabled = false
            status.isClickable = true
            status.isFocusable = true
            content.addView(status, android.widget.FrameLayout.LayoutParams(-1, -1))
            status.setBrowserContent {
                val state by coordinator.startupState.collectAsState()
                StartupStatus(state) { lifecycleScope.launch { coordinator.processStartup.retry() } }
            }
            status.visibility = if (coordinator.isStartupReady) View.GONE else View.VISIBLE
        }
        syncModalAccessibilityIsolation()
    }

    private fun showFastSetupOverlay() {
        if (fastSetupCompose != null || isFinishing || isDestroyed) return
        val content = findViewById<android.widget.FrameLayout>(android.R.id.content) ?: return
        val initialTheme = runCatching { coordinator.activeWorkspace().theme }
            .getOrDefault(com.flowlynx.browser.workspaces.WorkspaceTheme.INDIGO_BLOOM.key)
        val wideState = com.flowlynx.browser.toolbar.ZenSidebarPolicy.resolveSettingState(
            isWide = isWideLayout(),
            hasHingeSensor = hasHingeSensor(),
        )
        fastSetupSettingUp = false
        fastSetupCompleting = false
        fastSetupCompose = ComposeView(this).also { overlay ->
            overlay.isSaveEnabled = false
            overlay.isClickable = true
            overlay.isFocusable = true
            content.addView(overlay, android.widget.FrameLayout.LayoutParams(-1, -1))
            overlay.setContent {
                com.flowlynx.browser.onboarding.FastSetupOverlay(
                    themeMode = composeThemeMode,
                    extraExpressiveRadii = composeExtraExpressiveRadii,
                    initialWorkspaceTheme = initialTheme,
                    wideTabSettingState = wideState,
                    showNonPlayUpdates = !isPlayStoreBuild,
                    isSettingUp = fastSetupSettingUp,
                    appIconVariant = composeAppIconVariant,
                    appIconDark = composeAppIconDark,
                    notificationsGranted = notificationsGrantedState,
                    onRequestNotifications = { requestAppNotificationsFromUser() },
                    onSkip = {
                        completeFastSetup(com.flowlynx.browser.onboarding.FastSetupPolicy.defaultSelections())
                    },
                    onFinish = { selections ->
                        completeFastSetup(selections)
                    },
                )
            }
        }
        syncModalAccessibilityIsolation()
    }

    private fun completeFastSetup(
        selections: com.flowlynx.browser.onboarding.FastSetupPolicy.SetupSelections,
    ) {
        if (fastSetupCompleting || isFinishing || isDestroyed) return
        fastSetupCompleting = true
        val prefs = coordinator.appPreferences
        // Apply workspace color immediately on the starter workspace
        val starter = runCatching { coordinator.activeWorkspace() }.getOrNull()
        if (starter != null && !starter.isPrivate) {
            val safeTheme = com.flowlynx.browser.workspaces.WorkspaceTheme.sanitizeTheme(selections.workspaceTheme)
            if (starter.theme != safeTheme) {
                coordinator.renameWorkspace(starter.id, starter.name, starter.emoji, safeTheme)
            }
            updateWorkspaceChromeTheme(starter.theme, starter.isPrivate)
        }
        // Apply Tab Manager mode on eligible large-screen / foldable devices
        val safeWideMode = AppPreferences.sanitizeWideTabLayoutMode(selections.wideTabLayoutMode)
        val shouldAutoOpenZen = safeWideMode == AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR && isWideLayout()
        if (wideTabLayoutMode != safeWideMode || (shouldAutoOpenZen && !zenSidebarOpen)) {
            wideTabLayoutMode = safeWideMode
            if (safeWideMode != AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR) {
                zenSidebarOpen = false
                zenSidebarCollapsedToBubble = false
                zenSidebarUrlExpanded = false
            } else if (shouldAutoOpenZen) {
                zenSidebarOpen = true
                zenSidebarCollapsedToBubble = false
            }
            applyAdaptiveLayout()
        }

        val showTransition = com.flowlynx.browser.onboarding.FastSetupPolicy.shouldShowSettingUpTransition(selections)
        if (showTransition) {
            fastSetupSettingUp = true
        }
        lifecycleScope.launch {
            try {
                // Persist wide tab layout mode FIRST so observeChromePreferences never emits
                // an intermediate stale CARD_VIEW snapshot that closes zenSidebarOpen.
                try {
                    prefs?.setWideTabLayoutMode(safeWideMode)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
                try {
                    prefs?.setDefaultSearchEngineUrl(selections.searchEngineUrl)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
                try {
                    prefs?.setBackgroundPlayEnabled(selections.backgroundPlayEnabled)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
                try {
                    prefs?.setAutoPipEnabled(selections.autoPipEnabled)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
                if (!isPlayStoreBuild) {
                    try {
                        prefs?.setAutoUpdateCheckEnabled(selections.autoUpdateCheckEnabled)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
                if (selections.enableUblock) {
                    try {
                        installBundledUblockForSetup()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
            } finally {
                if (!isFinishing && !isDestroyed) {
                    if (shouldAutoOpenZen) {
                        wideTabLayoutMode = safeWideMode
                        zenSidebarOpen = true
                        zenSidebarCollapsedToBubble = false
                        applyAdaptiveLayout()
                    }
                    coordinator.markFastSetupCompleted()
                    dismissFastSetupOverlay()
                    refreshToolbar()
                }
                fastSetupSettingUp = false
                fastSetupCompleting = false
            }
        }
    }

    private fun dismissFastSetupOverlay() {
        val overlay = fastSetupCompose ?: return
        fastSetupCompose = null
        try {
            overlay.disposeComposition()
        } catch (_: Exception) {
        }
        try {
            (overlay.parent as? android.view.ViewGroup)?.removeView(overlay)
        } catch (_: Exception) {
        }
        syncModalAccessibilityIsolation()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(com.flowlynx.browser.media.FlowlynxMediaService.EXTRA_FOCUS_ACTIVE_MEDIA, false)) {
            intent.removeExtra(com.flowlynx.browser.media.FlowlynxMediaService.EXTRA_FOCUS_ACTIVE_MEDIA)
            if (browserActionsReady() && coordinator.focusActiveMediaTab()) {
                attachActiveSession()
                refreshToolbar()
            }
        }
        claimAndClearExternalDelivery(intent)?.let(coordinator::retainExternalDelivery)
        dispatchPendingExternalDeliveries()
    }

    private fun dispatchPendingExternalDeliveries() {
        if (!browserActionsReady() || externalDispatchJob?.isActive == true) return
        if (supportFragmentManager.isStateSaved ||
            !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return
        externalDispatchJob = lifecycleScope.launch {
            while (browserActionsReady()) {
                val delivery = coordinator.pendingExternalDelivery() ?: break
                handleExternalIntent(delivery)
                if (!browserActionsReady()) break
                coordinator.consumeExternalDelivery(delivery)
            }
        }
    }

    /**
     * Delivery-scoped claim for one incoming intent: returns the VIEW
     * delivery to route and synchronously clears the activity intent so the
     * same delivery is never routed twice. Non-VIEW intents return null and
     * leave the activity intent untouched. The raw URI is never persisted,
     * logged, or written to saved state.
     */
    private fun claimAndClearExternalDelivery(incoming: Intent?): Intent? {
        if (incoming?.action != Intent.ACTION_VIEW) return null
        val claimed = try {
            Intent(incoming)
        } catch (_: Exception) {
            incoming
        }
        try {
            setIntent(Intent(incoming).setAction(Intent.ACTION_MAIN).setData(null))
        } catch (_: Exception) {
        }
        return claimed
    }

    /**
     * Spec 3.5 single-dispatch router for a claimed cold or warm `ACTION_VIEW`
     * delivery. Malformed input is a local error with no tab and no launch.
     */
    private suspend fun handleExternalIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val dataString = try {
            intent.dataString ?: intent.data?.toString()
        } catch (_: Exception) {
            null
        } ?: return
        val validated = com.flowlynx.browser.storage.ExternalIntentRouting
            .validateExternalUrl(dataString)
        if (validated == null) {
            try {
                Toast.makeText(this, getString(R.string.external_link_invalid), Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
            }
            return
        }
        kotlinx.coroutines.coroutineScope {
            val prefs = coordinator.appPreferences
            val modeRaw = try {
                prefs?.externalIntentRouting?.first()
            } catch (_: Exception) {
                null
            } ?: AppPreferences.DEFAULT_EXTERNAL_INTENT_ROUTING
            val inboxId = try {
                prefs?.defaultInboxWorkspaceId?.first()
            } catch (_: Exception) {
                null
            }
            val dest = try {
                coordinator.resolveExternalDestination(modeRaw, inboxId)
            } catch (_: Exception) {
                com.flowlynx.browser.storage.ExternalIntentRouting.ExternalDestination.Prompt
            }
            if (!browserActionsReady() || isFinishing || isDestroyed) return@coroutineScope
            when (dest) {
                is com.flowlynx.browser.storage.ExternalIntentRouting.ExternalDestination.ToWorkspace -> {
                    val uuid = try {
                        java.util.UUID.fromString(dest.workspaceId)
                    } catch (_: Exception) {
                        null
                    }
                    if (uuid == null) {
                        showExternalPrompt(validated, intent)
                        return@coroutineScope
                    }
                    val opened = try {
                        coordinator.openExternalTab(validated, uuid)
                    } catch (_: Exception) {
                        null
                    }
                    if (opened == null) {
                        // Deleted/ineligible destination: fall back to choice
                        // without losing the link.
                        showExternalPrompt(validated, intent)
                        return@coroutineScope
                    }
                    coordinator.consumeExternalDelivery(intent)
                    attachActiveSession()
                    refreshToolbar()
                }
                is com.flowlynx.browser.storage.ExternalIntentRouting.ExternalDestination.Prompt -> {
                    showExternalPrompt(validated, intent)
                }
                is com.flowlynx.browser.storage.ExternalIntentRouting.ExternalDestination.None -> {
                    try {
                        Toast.makeText(
                            this@MainActivity,
                            getString(R.string.external_no_destination),
                            Toast.LENGTH_SHORT,
                        ).show()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    /**
     * Spec 3.5 one-shot destination sheet: exactly one surface via
     * [showSingleSheet] with Cancel/Open in the same sheet. Cancel creates
     * no tab. Standard workspaces only; no eligible destination is a local
     * error with no tab. Source label is domain-only, never the full URI.
     */
    private suspend fun showExternalPrompt(fullValidatedUrl: String, delivery: Intent) {
        val rows = com.flowlynx.browser.workspaces.MoveDestinationSheet
            .externalRowsFor(coordinator.workspaces)
        if (rows.isEmpty()) {
            try {
                Toast.makeText(this, getString(R.string.external_no_destination), Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
            }
            return
        }
        val safe = com.flowlynx.browser.storage.SafeNavigationUrl.produce(fullValidatedUrl)
        val domain = com.flowlynx.browser.storage.SafeNavigationUrl.domainLabel(safe)
        val sourceLabel = domain.ifEmpty { getString(R.string.side_rail_new_tab) }
        suspendCancellableCoroutine<Unit> { continuation ->
            var choiceMade = false
            lateinit var sheet: com.flowlynx.browser.workspaces.MoveDestinationSheet
            fun currentPrompt(): Boolean = continuation.isActive && browserActionsReady() && !choiceMade &&
                !savingTransientState && !supportFragmentManager.isStateSaved && !isFinishing && !isDestroyed &&
                lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) && visibleSheet() === sheet
            sheet = com.flowlynx.browser.workspaces.MoveDestinationSheet(
                isCurrentOwner = ::currentPrompt,
                sourceLabel = sourceLabel,
                destinations = rows,
                onConfirm = { destId ->
                    if (!currentPrompt()) return@MoveDestinationSheet
                    val uuid = try {
                        java.util.UUID.fromString(destId)
                    } catch (_: Exception) {
                        null
                    } ?: return@MoveDestinationSheet
                    val opened = try {
                        coordinator.openExternalTab(fullValidatedUrl, uuid)
                    } catch (_: Exception) {
                        null
                    }
                    if (opened == null) {
                        try {
                            Toast.makeText(
                                this,
                                getString(R.string.external_no_destination),
                                Toast.LENGTH_SHORT,
                            ).show()
                        } catch (_: Exception) {
                        }
                        return@MoveDestinationSheet
                    }
                    choiceMade = true
                    coordinator.consumeExternalDelivery(delivery)
                    attachActiveSession()
                    refreshToolbar()
                },
                onCancel = {
                    if (!currentPrompt()) return@MoveDestinationSheet
                    choiceMade = true
                    coordinator.consumeExternalDelivery(delivery)
                    // Cancel creates nothing; focus returns to the invoking
                    // surface (toolbar/url entry stays as it was).
                    try {
                        refreshToolbar()
                    } catch (_: Exception) {
                    }
                },
                titlePrefix = try {
                    getString(R.string.external_prompt_title)
                } catch (_: Exception) {
                    "Open link in"
                },
                confirmLabel = try {
                    getString(R.string.external_prompt_open)
                } catch (_: Exception) {
                    "Open"
                },
                cancelLabel = try {
                    getString(R.string.external_prompt_cancel)
                } catch (_: Exception) {
                    "Cancel"
                },
            )
            pendingExternalPrompt = sheet
            val callbacks = object : androidx.fragment.app.FragmentManager.FragmentLifecycleCallbacks() {
                override fun onFragmentDetached(
                    manager: androidx.fragment.app.FragmentManager,
                    fragment: androidx.fragment.app.Fragment,
                ) {
                    if (fragment !== sheet) return
                    manager.unregisterFragmentLifecycleCallbacks(this)
                    if (pendingExternalPrompt === sheet) pendingExternalPrompt = null
                    // Destruction/configuration cancellation retains the head
                    // delivery; the replacement activity owns its next prompt.
                    if (continuation.isActive) {
                        if (!savingTransientState && browserActionsReady() &&
                            !isChangingConfigurations && !isFinishing && !isDestroyed &&
                            choiceMade) {
                            continuation.resume(Unit)
                        } else {
                            // An unchosen detached prompt is interruption, not Cancel.
                            // Cancel dispatch before its loop can consume the delivery.
                            continuation.cancel()
                        }
                    }
                }
            }
            supportFragmentManager.registerFragmentLifecycleCallbacks(callbacks, false)
            continuation.invokeOnCancellation {
                runOnUiThread {
                    supportFragmentManager.unregisterFragmentLifecycleCallbacks(callbacks)
                    if (pendingExternalPrompt === sheet) pendingExternalPrompt = null
                    runCatching { sheet.dismissAllowingStateLoss() }
                }
            }
            try {
                showSingleSheet(sheet, "MoveDestinationSheet", onAbandoned = { continuation.cancel() })
            } catch (error: Exception) {
                supportFragmentManager.unregisterFragmentLifecycleCallbacks(callbacks)
                pendingExternalPrompt = null
                // Keep the head delivery for the next resumed attachment.
                continuation.cancel()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshNotificationsGrantedState()
        if (!downloadCompleteReceiverRegistered) {
            runCatching {
                androidx.core.content.ContextCompat.registerReceiver(
                    this,
                    downloadCompleteReceiver,
                    android.content.IntentFilter(android.app.DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                    androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
                )
                downloadCompleteReceiverRegistered = true
            }
        }
        if (::coordinator.isInitialized) {
            coordinator.isActivityForeground = true
            coordinator.setPermissionUiActive(this, true)
            coordinator.syncPrivateWorkspaceNotification()
            runCatching { coordinator.refreshDownloadsFromSystem() }
        }
        try {
            val current =
                supportFragmentManager.findFragmentById(R.id.toolbar_fragment) as? ToolbarFragment
            if (current != null) {
                toolbarFragment = current
            }
        } catch (_: Exception) {
        }
        if (::toolbarFragment.isInitialized) {
            toolbarFragment.listener = this
            toolbarFragment.onExpandedChanged = {
                urlEditorExpanded = it
                refreshActiveMediaChip()
                refreshUpgradeBubblePill()
            }
            urlEditorExpanded = toolbarFragment.isUrlExpanded()
        }
        if (browserActionsReady()) {
            try {
                val activeSession = coordinator.activeTabOrNull()?.session
                val sessionDetached = resolveCurrentSplitLayout() == null && geckoView.session !== activeSession
                if (coordinator.ensureLiveForegroundSession() || sessionDetached) {
                    attachActiveSession()
                }
                coordinator.activateForeground()
                refreshToolbar()
                updateSecureFlag()
            } catch (_: Exception) {
            }
        }
        applyAdaptiveLayout()
        syncFullscreenPresentation()
        refreshDefaultBrowserState()
        updatePictureInPictureParams()
        refreshActiveMediaChip()
        refreshUpgradeBubblePill()
        maybeScheduleAutoUpdateCheck()
        // Refresh ReadyToInstall permission state when returning from OS Install Unknown Apps settings.
        val ready = settingsUpdateStatusState as? com.flowlynx.browser.settings.SettingsUpdateStatus.ReadyToInstall
        if (ready != null) {
            val canInstall = com.flowlynx.browser.release.DirectUpdateBridge.canRequestPackageInstalls(this)
            if (ready.needsInstallPermission && canInstall) {
                settingsUpdateStatusState = ready.copy(needsInstallPermission = false)
            }
        } else if (directUpdateDownloadJob?.isActive != true) {
            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                com.flowlynx.browser.release.DirectUpdateBridge.sweepStaleUpdates(applicationContext)
            }
        }
        suppressSettingsRestoreOnNextStop = false
        val pendingSettingsRoute = restoreSettingsRouteOnResume
        if (pendingSettingsRoute != null && browserActionsReady() && visibleSheet() == null) {
            restoreSettingsRouteOnResume = null
            showBrowserSettings(initialRoute = pendingSettingsRoute)
        }
        if (::coordinator.isInitialized) coordinator.maybeRecoverFromMemoryPressure()
        if (browserActionsReady() && coordinator.pendingDismissCount() > 0) showUndoSnackbar()
        dispatchPendingExternalDeliveries()
        maybeScheduleOverviewPrewarm(600L)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!::coordinator.isInitialized || isInPictureInPictureMode || isFinishing || isDestroyed) return
        if (com.flowlynx.browser.media.PipPolicy.shouldEnterPipOnUserLeaveHint(
                apiLevel = android.os.Build.VERSION.SDK_INT,
                autoPipEnabled = coordinator.autoPipEnabled,
                isTabFullscreen = coordinator.isActiveTabFullscreen(),
                isMediaPlaying = isForegroundTabActivelyPlayingMedia(),
                isOverviewVisible = tabOverviewOverlay?.isVisible == true,
                hasBlockingSheet = visibleSheet() != null,
                isFastSetupVisible = fastSetupCompose != null,
            )
        ) {
            runCatching {
                enterPictureInPictureMode(buildPictureInPictureParams(autoEnter = false))
            }
        }
    }

    @androidx.annotation.OptIn(org.mozilla.geckoview.ExperimentalGeckoViewApi::class)
    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: android.content.res.Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (::coordinator.isInitialized) {
            coordinator.updateActivityPictureInPictureState(isInPictureInPictureMode)
        }
        if (isInPictureInPictureMode) {
            wasInPictureInPictureMode = true
            orientationBeforePip = lastAppliedOrientation
            // Cancel any queued orientation resync so requestNewSurface() never runs inside PiP.
            findViewById<View>(R.id.main_column)?.let { col ->
                orientationSyncRunnable?.let(col::removeCallbacks)
            }
            orientationSyncRunnable = null
            if (::geckoView.isInitialized) {
                runCatching { geckoView.session?.sessionPictureInPicture?.setKeepActive(true) }
            }
            dismissContextMenu()
            dismissPageMenuOverlayImmediate()
            dismissVisibleSheet()
            tabOverviewOverlay?.dismissImmediate()
            syncFullscreenPresentation()
            refreshActiveMediaChip()
            refreshUpgradeBubblePill()
        } else {
            if (::geckoView.isInitialized) {
                runCatching { geckoView.session?.sessionPictureInPicture?.setKeepActive(false) }
            }
            val atLeastStarted = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
            val shouldPause = com.flowlynx.browser.media.PipPolicy.shouldPauseOnPipExit(
                isNowInPip = false,
                wasInPip = wasInPictureInPictureMode,
                isLifecycleAtLeastStarted = atLeastStarted,
                isChangingConfigurations = isChangingConfigurations,
            )
            val shouldResyncViewport = com.flowlynx.browser.media.PipPolicy.shouldResyncViewportOnPipExit(
                isNowInPip = false,
                wasInPip = wasInPictureInPictureMode,
                isLifecycleAtLeastStarted = atLeastStarted,
                isChangingConfigurations = isChangingConfigurations,
            )
            val shouldResumeActive = com.flowlynx.browser.media.PipPolicy.shouldResumeSessionActiveOnPipExit(
                isNowInPip = false,
                wasInPip = wasInPictureInPictureMode,
                isLifecycleAtLeastStarted = atLeastStarted,
            )
            val prevOrientation = orientationBeforePip
            orientationBeforePip = android.content.res.Configuration.ORIENTATION_UNDEFINED
            wasInPictureInPictureMode = false
            if (shouldPause && ::coordinator.isInitialized) {
                coordinator.handleMediaControlCommand(FlowlynxApp.MediaControlCommand.Pause)
            }
            lastAppliedOrientation = newConfig.orientation
            lastDisplayRotation = currentDisplayRotation()
            if (shouldResumeActive && ::geckoView.isInitialized) {
                runCatching {
                    geckoView.session?.setPriorityHint(GeckoSession.PRIORITY_HIGH)
                    geckoView.session?.setActive(true)
                }
            }
            if (shouldResyncViewport) {
                if (::coordinator.isInitialized) {
                    coordinator.notifyRuntimeConfigurationChanged(newConfig)
                }
                applyAdaptiveLayout()
                if (com.flowlynx.browser.media.PipPolicy.shouldRequestNewSurfaceOnPipExit(
                        orientationBeforePip = prevOrientation,
                        restoredOrientation = newConfig.orientation,
                    )
                ) {
                    if (::coordinator.isInitialized) {
                        coordinator.notifyRuntimeOrientationChanged(newConfig.orientation)
                    }
                    scheduleGeckoViewportResync(newConfig.orientation)
                } else {
                    findViewById<View>(R.id.main_column)?.let { mainCol ->
                        androidx.core.view.ViewCompat.requestApplyInsets(mainCol)
                    }
                    if (::geckoView.isInitialized && geckoView.isAttachedToWindow) {
                        geckoView.requestLayout()
                    }
                }
            }
            syncFullscreenPresentation()
            updatePictureInPictureParams()
            refreshActiveMediaChip()
            refreshUpgradeBubblePill()
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isInPictureInPictureMode) {
            // Do not notify Gecko of portrait/tiny-window config changes while in PiP;
            // otherwise mobile YouTube exits fullscreen and pauses playback.
            syncFullscreenPresentation()
            refreshActiveMediaChip()
            refreshUpgradeBubblePill()
            return
        }
        val previousOrientation = lastAppliedOrientation
        val orientationChanged = com.flowlynx.browser.toolbar.FullscreenPolicy.shouldRefreshSurfaceOnOrientationChange(
            previousOrientation = previousOrientation,
            newOrientation = newConfig.orientation,
        )
        lastAppliedOrientation = newConfig.orientation
        lastDisplayRotation = currentDisplayRotation()
        if (::coordinator.isInitialized) {
            coordinator.notifyRuntimeConfigurationChanged(newConfig)
            coordinator.notifyRuntimeOrientationChanged(newConfig.orientation)
        }
        applyAdaptiveLayout()
        syncSystemBarAppearance()
        syncFullscreenPresentation()
        if (orientationChanged) {
            scheduleGeckoViewportResync(newConfig.orientation)
        }
    }

    private fun currentDisplayRotation(): Int =
        runCatching { display?.rotation ?: -1 }.getOrDefault(-1)

    private fun registerDisplayRotationListener() {
        if (displayManagerListener != null) return
        val dm = getSystemService(android.hardware.display.DisplayManager::class.java) ?: return
        val listener = object : android.hardware.display.DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (isFinishing || isDestroyed || isInPictureInPictureMode) return
                val currentDisplayId = runCatching { display?.displayId }.getOrNull()
                if (currentDisplayId != null && currentDisplayId != displayId) return
                val rotation = currentDisplayRotation()
                if (rotation != -1 && rotation != lastDisplayRotation) {
                    lastDisplayRotation = rotation
                    if (::coordinator.isInitialized) {
                        coordinator.notifyRuntimeOrientationChanged()
                    }
                    scheduleGeckoViewportResync(resources.configuration.orientation)
                }
            }
        }
        displayManagerListener = listener
        runCatching {
            dm.registerDisplayListener(listener, android.os.Handler(android.os.Looper.getMainLooper()))
        }
    }

    private fun unregisterDisplayRotationListener() {
        val listener = displayManagerListener ?: return
        displayManagerListener = null
        val dm = getSystemService(android.hardware.display.DisplayManager::class.java) ?: return
        runCatching { dm.unregisterDisplayListener(listener) }
    }

    private fun isSystemAutoRotateEnabled(): Boolean = try {
        android.provider.Settings.System.getInt(
            contentResolver,
            android.provider.Settings.System.ACCELEROMETER_ROTATION,
            0,
        ) == 1
    } catch (_: Exception) {
        false
    }

    private fun attachRuntimeOrientationDelegate() {
        if (!::coordinator.isInitialized || !coordinator.isRuntimeInitialized()) return
        if (runtimeOrientationDelegate != null) return
        val delegate = object : org.mozilla.geckoview.OrientationController.OrientationDelegate {
            override fun onOrientationLock(aOrientation: Int): org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.AllowOrDeny> {
                val decision = com.flowlynx.browser.toolbar.FullscreenPolicy.resolveContentOrientationLock(
                    mode = coordinator.fullscreenOrientationMode,
                    systemAutoRotateEnabled = isSystemAutoRotateEnabled(),
                    requestedOrientation = aOrientation,
                )
                if (decision == com.flowlynx.browser.toolbar.FullscreenPolicy.OrientationLockDecision.DENY_KEEP_CURRENT) {
                    return org.mozilla.geckoview.GeckoResult.fromValue(org.mozilla.geckoview.AllowOrDeny.DENY)
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed || !coordinator.ownsUi(this@MainActivity)) return@runOnUiThread
                    orientationLockedByContent = true
                    requestedOrientation = aOrientation
                }
                return org.mozilla.geckoview.GeckoResult.fromValue(org.mozilla.geckoview.AllowOrDeny.ALLOW)
            }

            override fun onOrientationUnlock() {
                runOnUiThread {
                    if (isFinishing || isDestroyed || !coordinator.ownsUi(this@MainActivity)) return@runOnUiThread
                    orientationLockedByContent = false
                    requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
        }
        runtimeOrientationDelegate = delegate
        runCatching { coordinator.runtime.orientationController.delegate = delegate }
    }

    private fun detachRuntimeOrientationDelegate() {
        val delegate = runtimeOrientationDelegate ?: return
        runtimeOrientationDelegate = null
        if (::coordinator.isInitialized && coordinator.isRuntimeInitialized()) {
            runCatching {
                if (coordinator.runtime.orientationController.delegate === delegate) {
                    coordinator.runtime.orientationController.delegate = null
                }
            }
        }
    }

    private fun scheduleGeckoViewportResync(targetOrientation: Int) {
        val mainCol = findViewById<View>(R.id.main_column) ?: return
        orientationSyncRunnable?.let(mainCol::removeCallbacks)
        val task = Runnable {
            orientationSyncRunnable = null
            if (isFinishing || isDestroyed || isInPictureInPictureMode) return@Runnable
            if (::coordinator.isInitialized) {
                coordinator.notifyRuntimeOrientationChanged(targetOrientation)
            }
            applyAdaptiveLayout()
            androidx.core.view.ViewCompat.requestApplyInsets(mainCol)
            if (::geckoView.isInitialized && geckoView.isAttachedToWindow) {
                geckoView.requestLayout()
                if (geckoView.session != null) {
                    runCatching { geckoView.requestNewSurface() }
                }
            }
            listOfNotNull(splitGeckoView1, splitGeckoView2).forEach { splitView ->
                if (splitView.visibility == View.VISIBLE && splitView.isAttachedToWindow) {
                    splitView.requestLayout()
                    if (splitView.session != null) {
                        runCatching { splitView.requestNewSurface() }
                    }
                }
            }
        }
        orientationSyncRunnable = task
        mainCol.post(task)
    }

    override fun onPause() {
        // Android permission UI intentionally pauses us. Other UI loss cancels native consent.
        if (::coordinator.isInitialized && coordinator.osPermissionHandoff == null) {
            coordinator.setPermissionUiActive(this, false)
            if (!com.flowlynx.browser.media.PipPolicy.shouldSkipBackgroundWorkOnPause(
                    isInPictureInPicture = isInPictureInPictureMode,
                    isChangingConfigurations = isChangingConfigurations,
                )
            ) {
                coordinator.onUiBackgrounded(this)
            }
        }
        super.onPause()
    }

    override fun onStop() {
        // A translucent permission dialog only pauses the Activity; backgrounding interrupts it.
        if (::coordinator.isInitialized) {
            coordinator.isActivityForeground = false
            coordinator.setPermissionUiActive(this, false)
            coordinator.onAppMovedToBackground(
                isInPictureInPicture = isInPictureInPictureMode,
                isChangingConfigurations = isChangingConfigurations,
            )
        }
        if (::coordinator.isInitialized && !isChangingConfigurations) coordinator.onUiBackgrounded(this)
        if (!isChangingConfigurations) {
            com.flowlynx.browser.settings.AppIconManager.applyPending(applicationContext)
        }
        if (activeSettingsRouteState != null && !suppressSettingsRestoreOnNextStop && restoreSettingsRouteOnResume == null) {
            restoreSettingsRouteOnResume = activeSettingsRouteState
        }
        removeTransientNavigation()
        dismissUndoSnackbar()
        super.onStop()
    }

    override fun onDestroy() {
        if (downloadCompleteReceiverRegistered) {
            runCatching { unregisterReceiver(downloadCompleteReceiver) }
            downloadCompleteReceiverRegistered = false
        }
        unregisterDisplayRotationListener()
        unregisterPipActionReceiver()
        detachRuntimeOrientationDelegate()
        findViewById<View>(R.id.main_column)?.let { col ->
            orientationSyncRunnable?.let(col::removeCallbacks)
        }
        orientationSyncRunnable = null
        clearActiveScrubState()
        retireFinishingPermissionHandoff()
        retainPermissionResultRouting()
        osPermissionLauncher.unregister()
        val ownedUi = ::coordinator.isInitialized && coordinator.releaseUi(this)
        siteSettingsDialogShown = false
        runCatching { permissionDialog?.dismiss() }
        permissionDialog = null
        permissionDialogRequest = null
        dismissActiveWebPromptDialog()
        try {
            certDialog?.dismiss()
        } catch (_: Exception) {
        }
        certDialog = null
        certDialogKey = null
        // Spec 5.1: Activity loss releases the pending install prompt without
        // stalling it and dismisses extension dialogs. In-flight staging is
        // left for the engine result callbacks, which own its cleanup;
        // orphans from killed processes are swept when the Extensions
        // surface opens or a new stage begins. The shared runtime itself
        // survives in the Application.
        if (extensionPromptGuard.tryResolve()) {
            try {
                pendingPromptResult?.complete(ExtensionConsent.responseFor(false))
            } catch (_: Exception) {
            }
            pendingPromptResult = null
        }
        extensionConsentShown = false
        extensionDialogShown = false
        try {
            extensionConsentDialog?.dismiss()
        } catch (_: Exception) {
        }
        extensionConsentDialog = null
        extensionInstallActive = false
        pendingStaging = null
        pendingBundledAutoApprove = false
        pendingInstallAllowPrivate = false
        pendingInstallCompletion?.complete(false)
        pendingInstallCompletion = null
        // Spec 5.3: Activity loss ends popup ownership. The auxiliary session
        // deactivates/detaches/closes exactly once on Main; the shared runtime
        // itself survives in the Application.
        closeExtensionPopup(ExtensionPopupGuard.OUTCOME_POPUP_CLOSED)
        if (::toolbarFragment.isInitialized && toolbarFragment.listener === this) {
            toolbarFragment.listener = null
            toolbarFragment.onExpandedChanged = {}
        }
        if (::geckoView.isInitialized) {
            try {
                val activeSess = geckoView.session
                if (ownedUi && !(::coordinator.isInitialized && coordinator.shouldKeepSessionActiveInBackground(activeSess))) {
                    activeSess?.setActive(false)
                }
            } catch (_: Exception) {
            }
            try {
                geckoView.releaseSession()
            } catch (_: Exception) {
            }
        }
        releaseSecondarySplitViews(deactivateSessions = ownedUi)
        splitChromeOverlayView?.disposeComposition()
        splitChromeOverlayView = null
        splitGeckoView1 = null
        splitGeckoView2 = null
        overviewPrewarmJob?.cancel()
        overviewPrewarmJob = null
        overviewWarmRefreshJob?.cancel()
        overviewWarmRefreshJob = null
        startupCompose?.disposeComposition()
        dismissFastSetupOverlay()
        overviewBackdrop?.disposeComposition()
        zenSidebarHost?.disposeComposition()
        zenSidebarHost = null
        zenGhostOverlay?.disposeComposition()
        zenGhostOverlay = null
        zenCommandSearchOverlay?.disposeComposition()
        zenCommandSearchOverlay = null
        contextMenuOverlayView?.disposeComposition()
        contextMenuOverlayView = null
        activeContextMenu = null
        pageMenuOverlayView?.disposeComposition()
        pageMenuOverlayView = null
        pageMenuVisible = false
        pageMenuContentState = null
        pageMenuOnDismissed = null
        activeMediaChipView?.disposeComposition()
        activeMediaChipView = null
        activeMediaChipModelState = null
        upgradeBubblePillView?.disposeComposition()
        upgradeBubblePillView = null
        upgradeBubblePillModelState = null
        tabOverviewOverlay?.dismissImmediate()
        tabOverviewOverlay?.disposeComposition()
        tabOverviewOverlay = null
        super.onDestroy()
    }

    private var attachSessionGeneration: Long = 0L

    private fun currentSurfaceArgb(): Int = com.flowlynx.ui.theme.surfaceColorForTheme(
        composeWorkspaceTheme,
        composeWorkspacePrivate,
        isResolvedDarkUi(composeThemeMode),
    )

    private fun attachSession(session: GeckoSession?) {
        val targetGen = ++attachSessionGeneration
        // FLAG_SECURE precedes the first private frame: enable before attach
        // when the active workspace is private, retain while any private
        // content/preview is visible.
        updateSecureFlag()
        if (session == null) {
            if (!::geckoView.isInitialized) return
            val outgoing = try {
                geckoView.session
            } catch (_: Exception) {
                null
            }
            if (outgoing != null) {
                val outgoingTab = findTabBySession(outgoing)
                if (com.flowlynx.browser.toolbar.FullscreenPolicy.shouldExitFullscreenOnTabChange(
                        outgoingTabFullscreen = outgoingTab?.isFullscreen == true,
                        sameSession = false,
                    )
                ) {
                    outgoingTab?.isFullscreen = false
                    try {
                        outgoing.exitFullScreen()
                    } catch (_: Exception) {
                    }
                }
            }
            try {
                geckoView.session?.setPriorityHint(GeckoSession.PRIORITY_DEFAULT)
                if (!coordinator.shouldKeepSessionActiveInBackground(outgoing)) {
                    geckoView.session?.setActive(false)
                }
            } catch (_: Exception) {
            }
            try {
                geckoView.coverUntilFirstPaint(currentSurfaceArgb())
            } catch (_: Exception) {
            }
            try {
                geckoView.releaseSession()
            } catch (_: Exception) {
            }
            return
        }
        val gv = ensureGeckoView()
        attachRuntimeOrientationDelegate()
        val current = try {
            gv.session
        } catch (_: Exception) {
            null
        }
        // Release-before-attach ordering: deactivate the old foreground and
        // release the old view before attaching/activating the target, so a
        // switch never shows two sessions at once.
        if (current !== session && ::toolbarFragment.isInitialized) {
            activePageScrollY = 0
            pullToRefreshHost?.cancelActiveDrag()
            toolbarFragment.resetPageScroll()
        }
        fun completeAttach(outgoing: GeckoSession?) {
            if (attachSessionGeneration != targetGen || isFinishing || isDestroyed) return
            if (outgoing != null && outgoing !== session) {
                try {
                    outgoing.setPriorityHint(GeckoSession.PRIORITY_DEFAULT)
                    if (!coordinator.shouldKeepSessionActiveInBackground(outgoing)) {
                        outgoing.setActive(false)
                    }
                } catch (_: Exception) {
                }
                try {
                    geckoView.coverUntilFirstPaint(currentSurfaceArgb())
                } catch (_: Exception) {
                }
                try {
                    geckoView.releaseSession()
                } catch (_: Exception) {
                }
            }
            try {
                if (geckoView.session !== session) {
                    geckoView.coverUntilFirstPaint(currentSurfaceArgb())
                    geckoView.setSession(session)
                }
            } catch (_: Exception) {
                try {
                    geckoView.releaseSession()
                } catch (_: Exception) {
                }
                try {
                    geckoView.setSession(session)
                } catch (_: Exception) {
                    return
                }
            }
            try {
                session.setPriorityHint(GeckoSession.PRIORITY_HIGH)
                session.setActive(true)
                coordinator.syncWebExtensionActiveTab(session)
            } catch (_: Exception) {
            }
        }
        if (current != null && current !== session) {
            val outgoingTab = findTabBySession(current)
            if (com.flowlynx.browser.toolbar.FullscreenPolicy.shouldExitFullscreenOnTabChange(
                    outgoingTabFullscreen = outgoingTab?.isFullscreen == true,
                    sameSession = false,
                )
            ) {
                outgoingTab?.isFullscreen = false
                try {
                    current.exitFullScreen()
                } catch (_: Exception) {
                }
            }
            val eligible = outgoingTab != null &&
                !outgoingTab.pendingDelete &&
                !outgoingTab.pendingDismiss &&
                outgoingTab.previewDocumentReady &&
                TabPreviewCache.isEligibleForCapture(
                    geckoView.width,
                    geckoView.height,
                    true,
                    TabPreviewCache.isCaptureEnabled,
                )
            if (previewCaptureResult == null &&
                TabPreviewCache.shouldDeferReleaseForCapture(isCaptureEligible = eligible, sameSession = false)
            ) {
                val finished = java.util.concurrent.atomic.AtomicBoolean(false)
                val timeout = Runnable {
                    if (finished.compareAndSet(false, true)) {
                        completeAttach(current)
                    }
                }
                geckoView.postDelayed(timeout, TabPreviewCache.CAPTURE_BEFORE_RELEASE_TIMEOUT_MS)
                capturePreviewForSession(current) {
                    geckoView.removeCallbacks(timeout)
                    if (finished.compareAndSet(false, true)) {
                        runOnUiThread { completeAttach(current) }
                    }
                }
                return
            }
            // Spec 4.3: synchronous/test path captures best-effort and releases immediately.
            capturePreviewForSession(current)
            completeAttach(current)
            return
        }
        completeAttach(null)
    }

    /**
     * Spec 4.3 preview capture on foreground-tab deactivation: best-effort
     * RAM-only snapshot of the outgoing view into the preconfigured
     * byte-budget LRU. Ineligible surfaces (unmeasured, degenerate, no live
     * tab) or non-truthful pixels (a uniform blank frame) leave the card
     * without a preview; browsing never blocks.
     */
    /** Internal delivery boundary: tests can hold a successful compositor result until a transition. */
    internal var previewCaptureResult: ((((android.graphics.Bitmap?) -> Unit), (Throwable) -> Unit) -> Unit)? = null

    private fun capturePreviewForSession(outgoing: GeckoSession) = capturePreviewForSession(outgoing) {}

    private fun capturePreviewForSession(outgoing: GeckoSession, completed: () -> Unit) {
        if (!coordinator.ownsUi(this) || isFinishing || isDestroyed || !::geckoView.isInitialized || geckoView.session !== outgoing) { completed(); return }
        val tab = findTabBySession(outgoing) ?: run { completed(); return }
        val workspace = coordinator.workspaces.firstOrNull { ws -> ws.tabs.any { it === tab } } ?: run { completed(); return }
        if (tab.pendingDelete || tab.pendingDismiss || !tab.previewDocumentReady || !TabPreviewCache.isEligibleForCapture(
                geckoView.width, geckoView.height, true, TabPreviewCache.isCaptureEnabled)) { completed(); return }
        val generation = tab.generation
        val document = tab.previewDocumentRevision
        val ownerId = workspace.id
        val request = TabPreviewCache.captureRequests.begin(tab.id) ?: run { completed(); return }
        val success: (android.graphics.Bitmap?) -> Unit = result@{ pixels ->
            try {
                val owner = coordinator.workspaces.firstOrNull { it.id == ownerId }
                val live = owner?.tabs?.firstOrNull { it.id == tab.id }
                // Keep the native-flight slot charged through callback processing.
                val validRequest = TabPreviewCache.captureRequests.isCurrent(tab.id, request)
                if (pixels == null) return@result
                if (!validRequest || !coordinator.ownsUi(this) || isFinishing || isDestroyed ||
                    live !== tab || live.session !== outgoing || live.generation != generation ||
                    live.previewDocumentRevision != document || !live.previewDocumentReady ||
                    live.pendingDelete || live.pendingDismiss || isUniformBitmap(pixels)) {
                    pixels.recycle()
                    return@result
                }
                val (w, h) = TabPreviewCache.scaledDimensions(pixels.width, pixels.height)
                val scaled = try { android.graphics.Bitmap.createScaledBitmap(pixels, w, h, true) }
                    catch (_: Throwable) { pixels.recycle(); return@result }
                if (scaled !== pixels) pixels.recycle()
                if (!TabPreviewCache.putOnDeactivate(tab.id, scaled, workspace.isPrivate || tab.isPrivate)) {
                    scaled.recycle()
                } else {
                    tabOverviewOverlay?.updateHeroBitmap(tab.id, scaled)
                }
            } finally {
                TabPreviewCache.captureRequests.complete(tab.id, request)
                completed()
            }
        }
        val failure: (Throwable) -> Unit = { TabPreviewCache.captureRequests.complete(tab.id, request); completed() }
        try {
            val boundary = previewCaptureResult
            if (boundary != null) boundary(success, failure)
            else geckoView.capturePixels().accept({ success(it) }, { failure(it ?: IllegalStateException("Capture failed")) })
        } catch (error: Throwable) { failure(error) }
    }

    private fun findTabBySession(session: GeckoSession): com.flowlynx.browser.tabs.Tab? {
        return try {
            for (workspace in coordinator.workspaces) {
                for (tab in workspace.tabs) {
                    if (tab.session === session) return tab
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Blank-frame guard: a uniform capture carries no page signal (e.g. an
     * uncomposited surface placeholder), so it is dropped instead of cached
     * as a misleading preview. Sampling is bounded; the uniformity decision
     * itself is the pure [TabPreviewCache.isBlankCapture] helper.
     */
    private fun isUniformBitmap(bitmap: android.graphics.Bitmap): Boolean {
        return try {
            val width = bitmap.width
            val height = bitmap.height
            if (width <= 0 || height <= 0) return true
            val first = bitmap.getPixel(0, 0)
            val stepX = maxOf(1, width / 32)
            val stepY = maxOf(1, height / 32)
            val sampled = ArrayList<Int>(1024)
            var y = 0
            while (y < height) {
                var x = 0
                while (x < width) {
                    sampled.add(bitmap.getPixel(x, y))
                    x += stepX
                }
                y += stepY
            }
            TabPreviewCache.isBlankCapture(width, height, first, sampled.toIntArray())
        } catch (_: Throwable) {
            true
        }
    }

    private fun attachActiveSession() {
        if (!browserActionsReady()) return
        abandonActiveOverviewScrub()
        // Spec 5.3: tab/workspace/selection changes end popup ownership.
        closeExtensionPopup(ExtensionPopupGuard.OUTCOME_POPUP_CLOSED)
        coordinator.ensureLiveForegroundSession()
        rememberWorkspaceSelectionRam()
        if (resolveCurrentSplitLayout() == null) {
            attachSession(coordinator.activeTabOrNull()?.session)
        }
        refreshRecoveryUi()
        syncFullscreenPresentation()
    }

    /**
     * FLAG_SECURE wiring: enabled before the first private frame and retained
     * while any private content/preview is visible (active private workspace
     * or active private tab). Fail closed: lookup failure defaults to secure.
     * Ordinary backgrounding retains RAM state (no purge here).
     */
    private fun updateSecureFlag(forceSecure: Boolean = false): Boolean {
        val activePrivate = try {
            val ws = coordinator.workspaces.getOrNull(coordinator.workspaceIndex)
                ?: return try {
                    setSecure(true)
                    true
                } catch (_: Exception) {
                    false
                }
            ws.isPrivate || ws.activeTabOrNull()?.isPrivate == true
        } catch (_: Exception) {
            true
        }
        val secure = forceSecure || activePrivate
        setSecure(secure)
        return window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0
    }

    private fun setSecure(secure: Boolean) {
        try {
            if (secure) {
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            }
        } catch (_: Exception) {
        }
    }

    /** Record the per-workspace selected-tab index in RAM only. */
    private fun rememberWorkspaceSelectionRam() {
        try {
            val ws = coordinator.workspaces.getOrNull(coordinator.workspaceIndex) ?: return
            workspaceTabSelectionRam[ws.id.toString()] = ws.activeTabIndex
        } catch (_: Exception) {
        }
    }

    /** Drop a closed workspace id from the RAM selection map. */
    fun evictWorkspaceSelectionRam(workspaceId: String) {
        try {
            workspaceTabSelectionRam.remove(workspaceId)
        } catch (_: Exception) {
        }
    }

    /** Invoking Back/Forward/Menu control for focus-return on history dismiss. */
    private var historyInvoker: com.flowlynx.browser.toolbar.ChromeFocusTarget =
        com.flowlynx.browser.toolbar.ChromeFocusTarget.BACK

    /** Invoking tab-badge control for focus-return on switcher dismiss. */
    private var tabsInvoker: com.flowlynx.browser.toolbar.ChromeFocusTarget =
        com.flowlynx.browser.toolbar.ChromeFocusTarget.TABS

    /**
     * Spec 3.4 single ordered Activity Back handler: cancel the expanded
     * editor first, else dismiss the open sheet, else go back in page
     * history, else leave Back to the system (leave/background). No
     * screen-edge or Predictive Back interception; cancelled gestures arrive
     * as no call and change nothing.
     */
    private val orderedBackCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (!browserActionsReady()) {
                isEnabled = false
                try {
                    onBackPressedDispatcher.onBackPressed()
                } finally {
                    isEnabled = true
                }
                return
            }
            // Back also retires an overview request still waiting for its first snapshot.
            invalidatePendingSheetRequests()
            if (activeContextMenu != null) {
                dismissContextMenu()
                return
            }
            if (pageMenuVisible) {
                dismissPageMenuOverlay()
                return
            }
            val editorExpanded = try {
                toolbarFragment.isExpanded() || zenSidebarUrlExpanded
            } catch (_: Exception) {
                zenSidebarUrlExpanded
            }
            val overlay = tabOverviewOverlay
            if (overlay != null && overlay.isVisible) {
                if (overlay.collapseTransient()) return
                overlay.dismissAnimated()
                return
            }
            val visible = visibleSheet()
            if (visible is TabsSheet && visible.collapseWorkspaceList()) return
            val sheetVisible = visible != null
            val canGoBack = try {
                coordinator.canGoBack
            } catch (_: Exception) {
                false
            }
            val isFullscreen = try {
                coordinator.isActiveTabFullscreen()
            } catch (_: Exception) {
                false
            }
            when (HistoryInspector.resolveBack(editorExpanded, sheetVisible, canGoBack, isFullscreen)) {
                HistoryInspector.BackResolution.EXIT_FULLSCREEN -> {
                    try {
                        coordinator.exitActiveFullscreen()
                    } catch (_: Exception) {
                        syncFullscreenPresentation(forceFullscreen = false)
                    }
                }
                HistoryInspector.BackResolution.CANCEL_EDITOR -> {
                    try {
                        if (zenSidebarUrlExpanded) zenSidebarUrlExpanded = false
                        if (toolbarFragment.isExpanded()) toolbarFragment.cancelExpandedInput()
                    } catch (_: Exception) {
                    }
                }
                HistoryInspector.BackResolution.DISMISS_SHEET -> dismissVisibleSheet()
                HistoryInspector.BackResolution.GO_BACK -> {
                    try {
                        coordinator.goBack()
                    } catch (_: Exception) {
                    }
                }
                HistoryInspector.BackResolution.SYSTEM -> {
                    // System owns Back: temporarily yield so the press falls
                    // through to leave/background, then re-arm for the next press.
                    isEnabled = false
                    try {
                        onBackPressedDispatcher.onBackPressed()
                    } catch (_: Exception) {
                    }
                    try {
                        isEnabled = true
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    /**
     * The single visible transient sheet, if any. History, tabs, workspace,
     * and move pickers share this lookup so [showSingleSheet] never stacks.
     */
    private fun visibleSheet(): com.google.android.material.bottomsheet.BottomSheetDialogFragment? {
        val tags = listOf("HistorySheet", "TabsSheet", "WorkspacesSheet", "MoveDestinationSheet", "ExtensionPopupSheet", "BrowserSurfaceSheet")
        for (tag in tags) {
            try {
                val found = supportFragmentManager.findFragmentByTag(tag)
                    as? com.google.android.material.bottomsheet.BottomSheetDialogFragment
                if (found != null && found.isAdded && !found.isRemoving) return found
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun dismissVisibleSheet() {
        supersedeSheetRequests()
        showOverviewBackdrop(false)
        val sheet = visibleSheet() ?: return
        try {
            sheet.dismissAllowingStateLoss()
        } catch (_: Exception) {
        }
        focusHistoryInvoker()
    }

    /**
     * Single-sheet invariant: dismiss any open sheet before showing the next
     * one, so transient sheets never stack. Shows nothing when the second
     * show cannot commit.
     */
    private fun showSingleSheet(
        sheet: com.google.android.material.bottomsheet.BottomSheetDialogFragment,
        tag: String,
        onAbandoned: () -> Unit = {},
        navigationToken: Any? = null,
        preserveScrub: Boolean = false,
        onCommitted: () -> Unit = {},
    ) {
        if (!preserveScrub) abandonActiveOverviewScrub()
        if (overviewReturnToken != null) invalidatePendingSheetRequests(preserveScrub = preserveScrub)
        val request = ++sheetRequestEpoch
        val ownerId = coordinator.activeWorkspace().id
        if (supportFragmentManager.isStateSaved || isFinishing || isDestroyed) {
            onAbandoned()
            return
        }
        fun current(): Boolean = request == sheetRequestEpoch && coordinator.ownsUi(this) &&
            coordinator.activeWorkspace().id == ownerId && !supportFragmentManager.isStateSaved &&
            !isFinishing && !isDestroyed && !sheet.isAdded
        fun abandoned() {
            onAbandoned()
            if (request == sheetRequestEpoch && visibleSheet() !is TabsSheet) showOverviewBackdrop(false)
        }
        fun show() {
            if (!current()) { abandoned(); return }
            beforeSheetCommit?.invoke()
            replacingNavigationSurface = true
            try {
                if (toolbarFragment.isExpanded()) toolbarFragment.cancelExpandedInput()
                // Never stack a modal sheet on top of the in-window Tab Overview.
                if (sheet !is TabsSheet && tabOverviewOverlay?.isVisible == true) {
                    tabOverviewOverlay?.dismissImmediate()
                }
                // Only show the transition backdrop when replacing an existing sheet;
                // opening Tab Manager directly over the live browser must never paint
                // an opaque backdrop over GeckoView before the hero minimize animates.
                if (sheet is TabsSheet && visibleSheet() != null) showOverviewBackdrop(true)
                visibleSheet()?.dismissNow()
                sheet.showNow(supportFragmentManager, tag)
                activeNavigationToken = navigationToken
                onCommitted()
                if (sheet !is TabsSheet && overviewBackdrop?.visibility == View.VISIBLE) {
                    val content = sheet.requireView()
                    content.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(view: View) = Unit
                        override fun onViewDetachedFromWindow(view: View) {
                            view.removeOnAttachStateChangeListener(this)
                            if (!replacingNavigationSurface && visibleSheet() !is TabsSheet) showOverviewBackdrop(false)
                        }
                    })
                    content.doOnPreDraw {
                        window.decorView.postOnAnimation {
                            if (request == sheetRequestEpoch && visibleSheet() === sheet) showOverviewBackdrop(false)
                        }
                    }
                }
            } finally { replacingNavigationSurface = false }
            if (sheet is TabsSheet && coordinator.pendingDismissCount() > 0) showUndoSnackbar()
        }
        try {
            show()
        } catch (_: IllegalStateException) {
            sheetRetryPoster(Runnable {
                // Check before touching the newer surface, even for the same workspace.
                if (!current()) { abandoned(); return@Runnable }
                runCatching { show() }.onFailure { abandoned() }
            })
        }
    }

    /** Focus returns to the invoking Back/Forward/Menu Compose control on dismissal. */
    private fun focusHistoryInvoker() {
        runOnUiThread {
            try {
                if (::toolbarFragment.isInitialized) {
                    toolbarFragment.requestControlFocus(historyInvoker)
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun removeTransientNavigation() {
        supersedeSheetRequests()
        showOverviewBackdrop(false)
        dismissPageMenuOverlayImmediate()
        tabOverviewOverlay?.dismissImmediate()
        val wasSaving = savingTransientState
        savingTransientState = true
        val transient = supportFragmentManager.fragments.filter {
            it is TabsSheet || it is WorkspaceSheet || it is BrowserSurfaceSheet ||
                it is com.flowlynx.browser.workspaces.MoveDestinationSheet ||
                it is HistorySheet ||
                it is ExtensionPopupSheet
        }
        if (popupSheet != null) {
            closeExtensionPopup(ExtensionPopupGuard.OUTCOME_POPUP_CLOSED)
        }
        if (transient.isNotEmpty()) {
            supportFragmentManager.beginTransaction().apply { transient.forEach { remove(it) } }
                .commitNowAllowingStateLoss()
        }
        savingTransientState = wasSaving
    }

    /** No private ID/label/tab/pointer in saved-instance-state. */
    override fun onSaveInstanceState(outState: Bundle) {
        savingTransientState = true
        if (activeSettingsRouteState != null && !suppressSettingsRestoreOnNextStop && restoreSettingsRouteOnResume == null) {
            restoreSettingsRouteOnResume = activeSettingsRouteState
        }
        removeTransientNavigation()
        super.onSaveInstanceState(outState)
        savingTransientState = false
        retainPermissionResultRouting()
        // Privacy: query/full input text never enters saved state. The Compose
        // editor stays volatile in RAM (ToolbarFragment / AdaptiveChromeBar)
        // with ComposeView saveEnabled=false; defensive removals cover custom keys.
        try {
            outState.remove("url_bar")
            outState.remove("query")
            outState.remove("url_input")
        } catch (_: Exception) {
        }
        try {
            val activePrivate = coordinator.workspaces
                .getOrNull(coordinator.workspaceIndex)?.isPrivate == true
            if (activePrivate || pendingExternalPrompt != null) {
                // Private content and pending external prompts live only in
                // application RAM; omit their view/fragment saved state.
                outState.clear()
            }
        } catch (_: Exception) {
        }
    }

    private fun refreshOverview() {
        if (tabOverviewOverlay?.isVisible != true) {
            if (overviewPrewarmed) maybeRefreshHiddenOverviewWarm() else maybeScheduleOverviewPrewarm()
        }
        val overlay = tabOverviewOverlay
        if (overlay != null && overlay.isVisible && !overlay.isClosing) {
            if (overlay.workspaceId == coordinator.activeWorkspace().id) {
                overlay.refreshOwnedState()
            } else {
                val request = sheetRequestEpoch
                window.decorView.post {
                    if (sheetRequestEpoch != request) return@post
                    if (overlay.isVisible && !overlay.isClosing && overlay.workspaceId != coordinator.activeWorkspace().id) {
                        showInWindowOverview(
                            workspace = coordinator.activeWorkspace(),
                            commandToken = Any(),
                        )
                    }
                }
            }
            return
        }
        val sheet = visibleSheet() as? TabsSheet ?: return
        if (sheet.isClosing) return
        if (sheet.workspaceId == coordinator.activeWorkspace().id) sheet.refreshOwnedState()
        else {
            val request = sheetRequestEpoch
            window.decorView.post {
            if (sheetRequestEpoch != request) return@post
            val current = visibleSheet() as? TabsSheet
            if (current === sheet && !current.isClosing && current.dialog?.isShowing == true && current.workspaceId != coordinator.activeWorkspace().id) onTabsClick()
            }
        }
    }

    private fun refreshToolbar() {
        refreshOverview()
        val workspace = coordinator.activeWorkspace()
        updateWorkspaceChromeTheme(workspace.theme, workspace.isPrivate)
        if (!::toolbarFragment.isInitialized) return
        toolbarFragment.updateUrlText(coordinator.activeTabOrNull()?.currentUrl ?: "")
        // Spec 6.3: tab switches carry no new engine signal, so push the
        // newly active tab's last signal (or null fallback) instead of
        // showing the previous tab's lock state.
        try {
            toolbarFragment.updateSecurityState(coordinator.activeTabOrNull()?.isSecure)
        } catch (_: Exception) {
        }
        val activeTab = coordinator.activeTabOrNull()
        val tabLoading = activeTab?.isLoading == true
        val tabProgress = activeTab?.loadProgress ?: 0
        toolbarFragment.updateLoadingState(tabLoading, tabProgress)
        pullToRefreshHost?.setRefreshing(tabLoading)
        toolbarFragment.updateToolbarButtons(
            workspace.emoji,
            coordinator.visibleTabCount(),
            workspace.theme,
            workspace.isPrivate,
            workspace.name,
        )
        toolbarFragment.updateNavigationEnabled(coordinator.canGoBack, coordinator.canGoForward)
        updatePictureInPictureParams()
        refreshActiveMediaChip()
        refreshUpgradeBubblePill()
        refreshRecoveryUi()
        applyAdaptiveLayout()
    }

    /** Wide (>= 600 dp) renders the sidebar; compact renders the bottom dock. */
    private fun isWideLayout(): Boolean {
        val widthDp = try {
            resources.configuration.screenWidthDp
        } catch (_: Exception) {
            0
        }
        return NavigationDockConfig.isWide(widthDp)
    }

    private fun hasHingeSensor(): Boolean =
        runCatching {
            packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_SENSOR_HINGE_ANGLE)
        }.getOrDefault(false)

    private fun isRtlLayout(): Boolean {
        return try {
            resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Single reachable surface per width class: compact shows the bottom
     * dock fragment; wide hides it and shows the LEFT/RIGHT sidebar with
     * full-height web viewport. Anchors per stored SIDE_RAIL_POSITION with
     * leading-edge default when absent/invalid.
     */
    private fun applyAdaptiveLayout() {
        if (!::toolbarFragment.isInitialized) return
        val wide = isWideLayout()
        val dockRight = isZenSidebarDockedRight()
        toolbarFragment.configureLayout(wide, dockRight)

        val visibleSplit = resolveCurrentSplitLayout()
        val viewportWidthDp = currentViewportWidthDp()
        val clampedSidebarDp = com.flowlynx.browser.toolbar.ZenSidebarPolicy.clampSidebarWidthDp(
            requestedDp = zenSidebarWidthDp,
            viewportWidthDp = viewportWidthDp,
        )
        // Auto-tuck floor (Sally & Winston): opening 2 or 3 panes when remaining width
        // drops below MIN_PANE_WIDTH_DP per pane tucks the Zen Sidebar back into the pill.
        if (visibleSplit != null && zenSidebarOpen &&
            com.flowlynx.browser.split.SplitScreenPolicy.shouldAutoTuckSidebar(
                visiblePaneCount = visibleSplit.visibleTabIds.size,
                windowWidthDp = viewportWidthDp,
                sidebarWidthDp = clampedSidebarDp,
                splitAxis = visibleSplit.axis,
            )
        ) {
            zenSidebarOpen = false
            zenSidebarUrlExpanded = false
            toolbarFragment.revealControls()
        }

        val sidebarDocked = isZenSidebarDocked()
        val showFloating = com.flowlynx.browser.toolbar.ZenSidebarPolicy.shouldShowFloatingChrome(
            isWide = wide,
            wideTabLayoutMode = wideTabLayoutMode,
            sidebarOpen = zenSidebarOpen,
            isFullscreen = contentFullscreen,
        )

        var appliedSidebarLeftMargin = 0
        var appliedSidebarRightMargin = 0
        val contentViewport = findViewById<android.widget.FrameLayout>(R.id.content_viewport)
        val sidebarView = if (sidebarDocked) ensureZenSidebarHost() else zenSidebarHost
        if (contentViewport != null) {
            val contentLp = contentViewport.layoutParams as? android.widget.FrameLayout.LayoutParams
            val sidebarLp = sidebarView?.layoutParams as? android.widget.FrameLayout.LayoutParams
            if (sidebarDocked && sidebarView != null) {
                val targetWidthPx = (clampedSidebarDp * resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
                val targetGravity = if (dockRight) android.view.Gravity.RIGHT else android.view.Gravity.LEFT
                if (sidebarLp != null && (sidebarLp.width != targetWidthPx || sidebarLp.gravity != targetGravity)) {
                    sidebarLp.width = targetWidthPx
                    sidebarLp.gravity = targetGravity
                    sidebarView.layoutParams = sidebarLp
                }
                val targetLeftMargin = if (dockRight) 0 else targetWidthPx
                val targetRightMargin = if (dockRight) targetWidthPx else 0
                appliedSidebarLeftMargin = targetLeftMargin
                appliedSidebarRightMargin = targetRightMargin
                if (contentLp != null && (contentLp.leftMargin != targetLeftMargin || contentLp.rightMargin != targetRightMargin)) {
                    contentLp.leftMargin = targetLeftMargin
                    contentLp.rightMargin = targetRightMargin
                    contentViewport.layoutParams = contentLp
                }
                if (sidebarView.visibility != View.VISIBLE) {
                    sidebarView.visibility = View.VISIBLE
                }
            } else {
                if (sidebarView != null && sidebarView.visibility != View.GONE) {
                    sidebarView.visibility = View.GONE
                }
                if (contentLp != null && (contentLp.leftMargin != 0 || contentLp.rightMargin != 0)) {
                    contentLp.leftMargin = 0
                    contentLp.rightMargin = 0
                    contentViewport.layoutParams = contentLp
                }
                if (zenGhostDragPreview != null) {
                    zenGhostDragPreview = null
                    if (splitGhostPreview == null) zenGhostOverlay?.visibility = View.GONE
                }
                if (zenSidebarUrlExpanded) {
                    zenSidebarUrlExpanded = false
                }
            }
        }

        syncSplitScreenViews(
            visibleLayout = visibleSplit,
            sidebarLeftMarginPx = appliedSidebarLeftMargin,
            sidebarRightMarginPx = appliedSidebarRightMargin,
        )

        toolbarFragment.setSidebarDockedSuppressed(sidebarDocked)
        startPageFloatingRailSide = if (showFloating && wide) {
            if (dockRight) AppPreferences.SIDE_RAIL_RIGHT else AppPreferences.SIDE_RAIL_LEFT
        } else {
            null
        }
        val overlay = tabOverviewOverlay
        val keepToolbarInvisible = com.flowlynx.browser.toolbar.FullscreenPolicy
            .shouldKeepFloatingToolbarInvisibleForOverview(
                overviewVisible = overlay?.isVisible == true,
                overviewClosing = overlay?.isClosing == true,
                overviewScrubControlled = overlay?.isScrubControlled == true,
            )
        findViewById<View>(R.id.toolbar_fragment)?.visibility = when {
            !showFloating -> View.GONE
            keepToolbarInvisible -> View.INVISIBLE
            else -> View.VISIBLE
        }
        findViewById<View>(R.id.main_column)?.let { androidx.core.view.ViewCompat.requestApplyInsets(it) }
        zenSidebarRevision++
        syncPageMenuAnchorState()
    }

    private fun renderSideRail() = applyAdaptiveLayout()

    /**
     * Spec 3.6 recovery surfaces: empty emoji/title card, failed-restore
     * card, offline Retry (+ conditional cached), crash RELOAD TAB, and the
     * blocking cert warning. Dock/URL/workspace/close stay live on every
     * surface; one-sheet invariant and ordered Back are untouched.
     */
    private fun refreshRecoveryUi() {
        if (!coordinator.ownsUi(this)) return
        val tab = coordinator.activeTabOrNull()
        val hasSession = tab?.session != null
        showRecoveryLoading()
        val hasSafe = try {
            com.flowlynx.browser.storage.SafeNavigationUrl.revalidate(
                tab?.currentUrl?.ifEmpty { null },
            ) ?: com.flowlynx.browser.storage.SafeNavigationUrl.revalidate(
                tab?.recoveryFallbackUrl?.ifEmpty { null },
            )
        } catch (_: Exception) {
            null
        } != null
        val surface = com.flowlynx.browser.recovery.ErrorRecovery.selectSurface(
            hasTab = tab != null,
            hasSession = hasSession,
            isOffline = tab?.isOffline == true,
            isCrashed = tab?.isCrashed == true,
            certBlocked = tab?.certBlocked == true,
            restoreFailed = tab?.restoreFailed == true,
            hasSafeUrl = hasSafe,
        )
        emptyCanvasTitle = if (surface == com.flowlynx.browser.recovery.ErrorRecovery.Surface.EMPTY ||
            (surface == com.flowlynx.browser.recovery.ErrorRecovery.Surface.LIVE &&
                tab != null && tab.currentUrl.isBlank() && tab.recoveryFallbackUrl.isBlank() && !tab.isReloading)) {
            if (tab == null) "No tabs in this workspace" else "New tab"
        } else null
        // Remove the inactive canvas View too: a transparent Compose host can occlude
        // Gecko's SurfaceView on device compositors even after its content is removed.
        val showEmptyCanvas = com.flowlynx.browser.toolbar.FullscreenPolicy.shouldShowStartPageCanvas(
            emptyCanvasTitle = emptyCanvasTitle,
            splitModeActive = isSplitModeActive(),
        )
        if (showEmptyCanvas) {
            ensureEmptyCanvasView()?.visibility = View.VISIBLE
        } else {
            emptyCanvasView?.visibility = View.GONE
        }
        if (::toolbarFragment.isInitialized) {
            toolbarFragment.setEmptySurfaceVisible(emptyCanvasTitle != null)
        }
        when (surface) {
            com.flowlynx.browser.recovery.ErrorRecovery.Surface.EMPTY -> {
                setRecoveryCard(show = false)
            }
            com.flowlynx.browser.recovery.ErrorRecovery.Surface.FAILED_RESTORE -> {
                // Never claims preserved state; URL input + Close stay usable.
                setRecoveryCard(
                    show = true,
                    text = getString(R.string.recovery_failed_title) + "\n" +
                        getString(R.string.recovery_failed_body),
                    description = getString(R.string.recovery_failed_title),
                    retryLabel = null,
                    showCached = false,
                )
            }
            com.flowlynx.browser.recovery.ErrorRecovery.Surface.OFFLINE -> {
                // Bundled local page is loaded in-engine; Retry reloads the
                // safe destination (only when one resolves), cached only
                // when actually held for this host.
                val offerCached = com.flowlynx.browser.recovery.ErrorRecovery
                    .shouldOfferCachedCopy(tab?.hasCachedCopy == true)
                val retrySafe = com.flowlynx.browser.recovery.ErrorRecovery.resolveRetryUrl(
                    tab?.currentUrl, tab?.recoveryFallbackUrl,
                )
                val (errTitleRes, errBodyRes) = when (tab?.networkErrorKind) {
                    com.flowlynx.browser.recovery.ErrorRecovery.NetworkErrorKind.DNS_NOT_FOUND ->
                        R.string.recovery_dns_title to R.string.recovery_dns_body
                    com.flowlynx.browser.recovery.ErrorRecovery.NetworkErrorKind.CONNECTION_FAILED ->
                        R.string.recovery_connection_title to R.string.recovery_connection_body
                    else -> R.string.recovery_offline_title to R.string.recovery_offline_body
                }
                setRecoveryCard(
                    show = true,
                    text = getString(errTitleRes) + "\n" + getString(errBodyRes),
                    description = getString(errTitleRes),
                    retryLabel = retrySafe?.let { getString(R.string.recovery_retry) },
                    showCached = offerCached,
                )
            }
            com.flowlynx.browser.recovery.ErrorRecovery.Surface.CRASHED -> {
                // Identity-preserving RELOAD TAB (no second runtime/session),
                // offered only when a safe destination resolves.
                val retrySafe = com.flowlynx.browser.recovery.ErrorRecovery.resolveRetryUrl(
                    tab?.currentUrl, tab?.recoveryFallbackUrl,
                )
                setRecoveryCard(
                    show = true,
                    text = getString(R.string.recovery_crash_title) + "\n" +
                        getString(R.string.recovery_crash_body),
                    description = getString(R.string.recovery_crash_title),
                    retryLabel = retrySafe?.let { getString(R.string.recovery_reload_tab) },
                    showCached = false,
                )
            }
            com.flowlynx.browser.recovery.ErrorRecovery.Surface.CERT_BLOCKED -> {
                // Tonal blocking warning: safe Go Back + explicit unsafe
                // Proceed live in the card; the dialog mirrors them once.
                setRecoveryCard(
                    show = true,
                    text = getString(R.string.recovery_cert_title) + "\n" +
                        getString(R.string.recovery_cert_body),
                    description = getString(R.string.recovery_cert_title),
                    retryLabel = getString(R.string.recovery_cert_go_back),
                    showCached = true,
                    cachedLabel = getString(R.string.recovery_cert_proceed),
                )
                maybeShowCertDialog(tab)
            }
            com.flowlynx.browser.recovery.ErrorRecovery.Surface.LIVE -> {
                setRecoveryCard(show = false)
            }
        }
        // Single dismiss path: leaving the blocked state retires the dialog
        // key, and a showing dialog is dismissed before the key clears so it
        // never leaks over live content.
        if (surface != com.flowlynx.browser.recovery.ErrorRecovery.Surface.CERT_BLOCKED) {
            if (certDialogKey != null) {
                try {
                    certDialog?.dismiss()
                } catch (_: Exception) {
                }
                certDialog = null
                certDialogKey = null
            }
        }
    }

    /** Single writer for the M3 Expressive Compose recovery card: title, body, buttons. */
    private fun setRecoveryCard(
        show: Boolean,
        text: String = "",
        description: String = "",
        retryLabel: String? = null,
        showCached: Boolean = false,
        cachedLabel: String? = null,
    ) {
        runOnUiThread {
            if (!show) {
                activeRecoveryCardState = null
                emptyRecoveryCard?.visibility = android.view.View.GONE
                if (::toolbarFragment.isInitialized) toolbarFragment.updateRecoveryCard(null)
                return@runOnUiThread
            }
            val lines = text.split('\n', limit = 2)
            val cardTitle = lines.getOrNull(0)?.trim()?.ifEmpty { description } ?: description
            val cardBody = lines.getOrNull(1)?.trim().orEmpty()
            val resolvedSecondary = if (showCached) {
                cachedLabel ?: runCatching { getString(R.string.recovery_cached) }.getOrDefault("View cached version")
            } else {
                null
            }
            val nextState = com.flowlynx.browser.recovery.RecoveryCardUiState(
                title = cardTitle,
                body = cardBody,
                primaryLabel = retryLabel,
                secondaryLabel = resolvedSecondary,
                onPrimaryClick = { onRecoveryRetryClicked() },
                onSecondaryClick = { onRecoveryCachedClicked() },
                onCloseClick = {
                    if (browserActionsReady()) {
                        val ws = coordinator.activeWorkspace()
                        if (ws.activeTabOrNull() != null) {
                            coordinator.closeTab(ws.activeTabIndex)
                            attachActiveSession()
                            refreshToolbar()
                            showUndoSnackbar()
                        }
                    }
                },
            )
            activeRecoveryCardState = nextState
            if (::toolbarFragment.isInitialized) {
                toolbarFragment.updateRecoveryCard(nextState)
            }
        }
    }

    /** Recovery Retry button: offline Retry, crash RELOAD, or cert Go Back. */
    private fun onRecoveryRetryClicked() {
        val tab = try {
            coordinator.activeTabOrNull()
        } catch (_: Exception) {
            null
        } ?: return
        try {
            when {
                tab.certBlocked -> {
                    coordinator.certGoBack(tab.id)
                    attachActiveSession()
                    refreshToolbar()
                }
                tab.isCrashed -> {
                    coordinator.reloadCrashedTab(tab.id)
                    attachActiveSession()
                    refreshToolbar()
                }
                tab.isOffline -> {
                    coordinator.retryOffline(tab.id)
                    attachActiveSession()
                    refreshToolbar()
                }
                tab.loadFailed -> {
                    coordinator.retryDestination(tab.id)
                    attachActiveSession()
                    refreshToolbar()
                }
                else -> {
                    try {
                        toolbarFragment.focusUrlInput()
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    /** Cached button: offline cached copy, or explicit unsafe Proceed on cert. */
    private fun onRecoveryCachedClicked() {
        val tab = try {
            coordinator.activeTabOrNull()
        } catch (_: Exception) {
            null
        } ?: return
        try {
            if (tab.certBlocked) {
                // Engine-unsupported bypass stays blocked with explanation.
                val proceeded = coordinator.certProceed(tab.id)
                if (!proceeded) {
                    try {
                        android.widget.Toast.makeText(
                            this,
                            getString(R.string.recovery_cert_unsupported),
                            android.widget.Toast.LENGTH_LONG,
                        ).show()
                    } catch (_: Exception) {
                    }
                }
                refreshToolbar()
                return
            }
            if (tab.isOffline) {
                coordinator.openCachedCopy(tab.id)
                attachActiveSession()
                refreshToolbar()
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Blocking cert warning dialog: Go Back (Recommended) is safe and
     * default; Proceed (Unsafe) is explicit and stays blocked with an
     * explanation when the engine cannot bypass. Cancel/dismiss never
     * bypasses TLS. Shown once per blocked tab/generation.
     */
    private fun maybeShowCertDialog(tab: com.flowlynx.browser.tabs.Tab?) {
        if (tab == null) return
        val key = tab.id.toString() + ":" + tab.generation
        if (certDialogKey == key) return
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            // One-sheet invariant: dismiss any open sheet first.
            try {
                visibleSheet()?.dismissAllowingStateLoss()
            } catch (_: Exception) {
            }
            certDialogKey = key
            val domain = try {
                val safe = com.flowlynx.browser.storage.SafeNavigationUrl.produce(tab.currentUrl)
                    ?: com.flowlynx.browser.storage.SafeNavigationUrl.revalidate(tab.recoveryFallbackUrl)
                com.flowlynx.browser.storage.SafeNavigationUrl.domainLabel(safe)
            } catch (_: Exception) {
                ""
            }
            val message = try {
                getString(R.string.recovery_cert_body) +
                    if (domain.isNotEmpty()) "\n$domain" else ""
            } catch (_: Exception) {
                "The site’s certificate could not be verified."
            }
            try {
                certDialog?.dismiss()
            } catch (_: Exception) {
            }
            val dialog = overlayDialogBuilder(this)
                .setTitle(
                    try {
                        getString(R.string.recovery_cert_title)
                    } catch (_: Exception) {
                        "This connection is not trusted"
                    },
                )
                .setMessage(message)
                .setPositiveButton(
                    try {
                        getString(R.string.recovery_cert_go_back)
                    } catch (_: Exception) {
                        "Go Back (Recommended)"
                    },
                ) { d, _ ->
                    try {
                        coordinator.certGoBack(tab.id)
                    } catch (_: Exception) {
                    }
                    try {
                        d.dismiss()
                    } catch (_: Exception) {
                    }
                    certDialogKey = null
                    certDialog = null
                    attachActiveSession()
                    refreshToolbar()
                }
                .setNegativeButton(
                    try {
                        getString(R.string.recovery_cert_proceed)
                    } catch (_: Exception) {
                        "Proceed (Unsafe)"
                    },
                ) { d, _ ->
                    val proceeded = try {
                        coordinator.certProceed(tab.id)
                    } catch (_: Exception) {
                        false
                    }
                    if (!proceeded) {
                        try {
                            android.widget.Toast.makeText(
                                this,
                                getString(R.string.recovery_cert_unsupported),
                                android.widget.Toast.LENGTH_LONG,
                            ).show()
                        } catch (_: Exception) {
                        }
                    }
                    // Stays blocked: retain the key exactly like the cancel
                    // path so the dialog does not loop; the card buttons
                    // remain the re-entry point.
                    certDialogKey = key
                    certDialog = null
                    try {
                        d.dismiss()
                    } catch (_: Exception) {
                    }
                    refreshToolbar()
                }
                .setOnCancelListener {
                    try {
                        coordinator.dismissCertWarning(tab.id)
                    } catch (_: Exception) {
                    }
                    // Cancel never bypasses: the block stays and the dialog key
                    // is retained so nothing re-loops; the card remains the
                    // re-entry point.
                    certDialogKey = key
                    certDialog = null
                    refreshToolbar()
                }
                .create()
            certDialog = dialog
            try {
                dialog.show()
            } catch (_: Exception) {
                certDialogKey = null
                certDialog = null
            }
        }
    }

    private fun showRecoveryLoading() {
        runOnUiThread {
            if (!::coordinator.isInitialized || !coordinator.ownsUi(this)) return@runOnUiThread
            val text = coordinator.currentRecoveryLoadingText()
            if (text.isNullOrEmpty()) {
                restoringOverlayVisible = false
                restoringOverlayPreview = null
                restoringOverlayView?.postDelayed({
                    if (!restoringOverlayVisible) {
                        restoringOverlayView?.visibility = View.GONE
                    }
                }, 200L)
            } else {
                val overlay = ensureRestoringOverlayView() ?: return@runOnUiThread
                val activeTab = runCatching { coordinator.activeTabOrNull() }.getOrNull()
                val wsPrivate = runCatching { coordinator.activeWorkspace().isPrivate }.getOrDefault(false)
                val preview = if (activeTab != null && !activeTab.isPrivate && !wsPrivate) {
                    TabPreviewCache.get(activeTab.id)?.takeUnless { it.isRecycled }
                } else {
                    null
                }
                restoringOverlayText = text
                restoringOverlayPreview = preview
                restoringOverlayVisible = true
                overlay.contentDescription = text
                overlay.visibility = View.VISIBLE
                overlay.bringToFront()
            }
        }
    }

    override fun onGoCLicked(url: String) {
        if (!browserActionsReady()) return
        // Empty/whitespace is a silent no-op: no navigation, no session.
        if (url.isBlank()) return
        val resolved = try {
            // Spec 6.1: route through the stored search template. The raw
            // input stays volatile; only the template is durable.
            coordinator.resolveNavigationUrlForInput(url)
        } catch (_: Exception) {
            null
        }
        if (resolved == null) {
            // Router-null: brief local error, stays expanded, no navigation.
            showSubmitError()
            return
        }
        abandonActiveOverviewScrub()
        val activeBefore = coordinator.activeTabOrNull()
        val wasEmptyOrHome = emptyCanvasTitle != null ||
            activeBefore == null ||
            activeBefore.session == null ||
            activeBefore.currentUrl.isBlank()
        coordinator.navigateResolved(resolved)
        attachActiveSession()
        refreshToolbar()
        if (wasEmptyOrHome && ::toolbarFragment.isInitialized) {
            toolbarFragment.collapseForNavigation()
        }
    }

    /** Router-null error surface: brief message, editor stays expanded. */
    private fun showSubmitError() {
        // Single surface for the event: the fragment owns the Snackbar so the
        // host never stacks a second banner for the same submit.
        try {
            toolbarFragment.showSubmitError()
        } catch (_: Exception) {
        }
    }

    /**
     * Basic origin dialog from the lock/info target: domain + secure state +
     * Close. No permission toggles (Story 6.3 owns those). Domain only, never
     * the full URL/query.
     */
    override fun onSecurityInfoClicked() {
        if (!browserActionsReady()) return
        showSiteSettings()
    }

    override fun onTabMetadataChanged(workspaceId: java.util.UUID, tabId: java.util.UUID) {
        runOnUiThread {
            if (!coordinator.ownsUi(this) || coordinator.activeWorkspace().id != workspaceId) return@runOnUiThread
            zenSidebarRevision++
            tabOverviewOverlay?.takeIf { it.isVisible && !it.isClosing }?.refreshOwnedState()
            val overview = supportFragmentManager.findFragmentByTag("TabsSheet") as? TabsSheet
            overview?.refreshOwnedState()
            val tab = coordinator.activeTabOrNull()
            if (tab?.id == tabId && tab.previewDocumentReady) {
                if (overview != null && visibleSheet() === overview && overview.dialog?.isShowing == true && overview.workspaceId == workspaceId)
                    refreshOverviewPreview(overview, tab)
                else if (visibleSheet() == null && tabOverviewOverlay?.isVisible != true) refreshOverviewPreview(null, tab)
            }
        }
    }

    /** Page-stop can precede paint. Prime one RAM preview while reading, or refresh a live overview. */
    private fun refreshOverviewPreview(overview: TabsSheet?, tab: com.flowlynx.browser.tabs.Tab) {
        val session = tab.session ?: return
        if (!tab.previewDocumentReady) return
        val workspaceId = coordinator.activeWorkspace().id
        val generation = tab.generation
        val document = tab.previewDocumentRevision
        overviewPreviewRefresh?.cancel()
        overviewPreviewRefresh = lifecycleScope.launch {
            if (overview == null) kotlinx.coroutines.delay(650L)
            repeat(6) { attempt ->
                if (attempt > 0) kotlinx.coroutines.delay(minOf(80L shl (attempt - 1), 640L))
                if (!browserActionsReady() || isFinishing || isDestroyed || supportFragmentManager.isStateSaved ||
                    !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) ||
                    (if (overview == null) visibleSheet() != null else visibleSheet() !== overview ||
                        overview.dialog?.isShowing != true || overview.workspaceId != workspaceId) ||
                    coordinator.activeWorkspace().id != workspaceId ||
                    coordinator.activeTabOrNull() !== tab || tab.session !== session ||
                    tab.generation != generation || tab.previewDocumentRevision != document ||
                    !tab.previewDocumentReady || tab.pendingDelete || tab.pendingDismiss) return@launch
                if (TabPreviewCache.get(tab.id) != null) return@launch
                capturePreviewForSession(session)
            }
        }
    }

    override fun onSecurityStateChanged(isSecure: Boolean?) {
        runOnUiThread {
            try {
                toolbarFragment.updateSecurityState(isSecure)
                zenSidebarRevision++
            } catch (_: Exception) {
            }
        }
    }

    override fun onFullScreenChanged(fullScreen: Boolean) {
        runOnUiThread {
            if (!coordinator.ownsUi(this) || isFinishing || isDestroyed) return@runOnUiThread
            if (fullScreen) {
                dismissContextMenu()
                dismissVisibleSheet()
                tabOverviewOverlay?.dismissImmediate()
                val preferredOrientation = com.flowlynx.browser.toolbar.FullscreenPolicy
                    .resolveFullscreenEntryOrientation(coordinator.fullscreenOrientationMode)
                if (preferredOrientation != null) {
                    orientationLockedByContent = true
                    requestedOrientation = preferredOrientation
                }
            } else if (!isInPictureInPictureMode &&
                com.flowlynx.browser.toolbar.FullscreenPolicy.shouldUnlockOrientationOnFullscreenExit(
                    exitingFullscreen = true,
                    orientationLockedByContent = orientationLockedByContent,
                )
            ) {
                orientationLockedByContent = false
                requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                scheduleGeckoViewportResync(resources.configuration.orientation)
            }
            syncFullscreenPresentation(forceFullscreen = fullScreen)
            updatePictureInPictureParams()
            refreshActiveMediaChip()
        }
    }

    override fun onActiveMediaStateChanged(snapshot: com.flowlynx.browser.media.MediaPlaybackPolicy.MediaSnapshot?) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            updatePictureInPictureParams()
            refreshActiveMediaChip()
        }
    }

    override fun onPageLoadProgress(isLoading: Boolean, progress: Int) {
        runOnUiThread {
            if (!coordinator.ownsUi(this) || isFinishing || isDestroyed) return@runOnUiThread
            if (isLoading && progress <= 10) {
                activePageScrollY = 0
            }
            if (::toolbarFragment.isInitialized) {
                toolbarFragment.updateLoadingState(isLoading, progress)
            }
            pullToRefreshHost?.setRefreshing(isLoading)
        }
    }

    override fun onContextMenuRequested(request: FlowlynxApp.WebContextMenuRequest) {
        runOnUiThread {
            if (!browserActionsReady() || isFinishing || isDestroyed || contentFullscreen) return@runOnUiThread
            val workspace = coordinator.activeWorkspace()
            val model = com.flowlynx.browser.menu.ContextMenuPolicy.buildWebMenu(
                com.flowlynx.browser.menu.ContextMenuPolicy.WebContextTarget(
                    linkUrl = request.linkUrl,
                    mediaUrl = request.mediaUrl,
                    mediaKind = request.mediaKind,
                    title = request.title,
                    isPrivateWorkspace = workspace.isPrivate,
                    canOpenInSplit = currentMaxSplitPanes() >= 2,
                ),
            ) ?: return@runOnUiThread
            val anchorX: Float?
            val anchorY: Float?
            if (request.screenX > 0 || request.screenY > 0) {
                val visibleSplit = resolveCurrentSplitLayout()
                val paneIdx = visibleSplit?.visibleTabIds?.indexOf(request.tabId) ?: 0
                val hostGecko = when (paneIdx) {
                    1 -> splitGeckoView1 ?: geckoView
                    2 -> splitGeckoView2 ?: geckoView
                    else -> geckoView
                }
                val loc = IntArray(2)
                hostGecko.getLocationInWindow(loc)
                anchorX = (loc[0] + request.screenX).toFloat()
                anchorY = (loc[1] + request.screenY).toFloat()
            } else {
                anchorX = null
                anchorY = null
            }
            showContextMenu(
                com.flowlynx.browser.menu.ActiveContextMenu.Web(
                    model = model,
                    anchorXPx = anchorX,
                    anchorYPx = anchorY,
                ),
            )
        }
    }

    private fun isPermissionGranted(permission: String): Boolean {
        if (permission == "android.permission.POST_NOTIFICATIONS" &&
            android.os.Build.VERSION.SDK_INT < 33
        ) {
            return true
        }
        return try {
            checkSelfPermission(permission) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Spec 6.3 native prompt: one surface names origin + capability with Deny
     * and Allow-while-using-app. Stored ALLOW skips the dialog (OS check
     * only); otherwise the dialog gates the OS flow. Cancel preserves prior
     * state (no write). Exactly one response per request.
     */
    private fun showSitePermissionPrompt(
        request: FlowlynxApp.PermissionPromptRequest,
        respond: (FlowlynxApp.PromptChoice) -> Unit,
    ) {
        runOnUiThread {
            if (isFinishing || isDestroyed || !coordinator.ownsUi(this) ||
                !coordinator.isPermissionRequestCurrent(request) || permissionDialogRequest != null ||
                coordinator.osPermissionHandoff != null) {
                respond(FlowlynxApp.PromptChoice.CANCEL)
                return@runOnUiThread
            }
            val needed = SitePermissions.osPermissionsFor(request.capabilities)
            fun allowAfterOsCheck() {
                if (!coordinator.isPermissionRequestCurrent(request)) {
                    respond(FlowlynxApp.PromptChoice.CANCEL)
                    return
                }
                val missing = needed.filterNot(::isPermissionGranted).toMutableList()
                if (missing.isEmpty()) {
                    respond(FlowlynxApp.PromptChoice.ALLOW)
                    return
                }
                // Android 12+ requires coarse and fine to be requested together.
                if ("android.permission.ACCESS_FINE_LOCATION" in missing) {
                    missing.add("android.permission.ACCESS_COARSE_LOCATION")
                }
                if (!coordinator.reserveOsPermissionHandoff(request, respond)) {
                    respond(FlowlynxApp.PromptChoice.CANCEL)
                    return
                }
                ownedOsPermissionHandoff = coordinator.osPermissionHandoff
                try {
                    osPermissionLauncher.launch(missing.toTypedArray())
                } catch (_: Exception) {
                    coordinator.drainOsPermissionHandoff()
                    ownedOsPermissionHandoff = null
                    rotateOsPermissionLauncher()
                    respond(FlowlynxApp.PromptChoice.CANCEL)
                }
            }
            if (request.storedAllow) {
                allowAfterOsCheck()
                return@runOnUiThread
            }
            val label = SitePermissions.capabilityLabel(request.capabilities)
            permissionDialogRequest = request
            try {
                val dialog = overlayDialogBuilder(this)
                    .setTitle(getString(R.string.permission_prompt_title, request.origin, label))
                    .setMessage(getString(R.string.permission_prompt_body, request.origin, label))
                    .setNegativeButton(getString(R.string.permission_deny)) { _, _ ->
                        respond(FlowlynxApp.PromptChoice.DENY)
                    }
                    .setPositiveButton(getString(R.string.permission_allow_while_using)) { _, _ ->
                        allowAfterOsCheck()
                    }
                    .setOnCancelListener {
                        if (request.state.shouldCancelOnNativeDismiss()) respond(FlowlynxApp.PromptChoice.CANCEL)
                    }
                    .setOnDismissListener {
                        if (permissionDialogRequest?.state === request.state) {
                            permissionDialogRequest = null
                            permissionDialog = null
                        }
                        // Positive-button dismissal during handoff belongs to Android now.
                        if (request.state.shouldCancelOnNativeDismiss()) respond(FlowlynxApp.PromptChoice.CANCEL)
                    }
                    .create()
                permissionDialog = dialog
                dialog.show()
            } catch (_: Exception) {
                permissionDialogRequest = null
                permissionDialog = null
                respond(FlowlynxApp.PromptChoice.CANCEL)
            }
        }
    }

    /**
     * Spec 6.3 Site Settings from the lock icon: truthful security state plus
     * Allow/Block/Reset per capability for the current origin. Reset returns
     * to Ask; Block/Reset revocation stops active access via
     * [FlowlynxApp.setSitePermission]. Cancel changes nothing.
     */
    private fun showSiteSettings(returnToPageMenu: Boolean = false) {
        if (siteSettingsDialogShown) return
        var requestEpoch = supersedeSheetRequests()
        val tab = try {
            coordinator.activeTabOrNull()
        } catch (_: Exception) {
            null
        }
        val current = try {
            tab?.currentUrl ?: ""
        } catch (_: Exception) {
            ""
        }
        val origin = SafeNavigationUrl.originOf(current)
        val workspace = try {
            coordinator.activeWorkspace()
        } catch (_: Exception) {
            null
        } ?: return
        fun ownsSite(): Boolean = browserActionsReady() && !isFinishing && !isDestroyed && !savingTransientState &&
            !supportFragmentManager.isStateSaved && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) &&
            coordinator.activeWorkspace().id == workspace.id &&
            coordinator.activeTabOrNull()?.id == tab?.id && SafeNavigationUrl.originOf(coordinator.activeTabOrNull()?.currentUrl.orEmpty()) == origin
        siteSettingsDialogShown = true
        lifecycleScope.launch {
            val workspaceId = workspace.id.toString()
            val isPrivate = workspace.isPrivate || tab?.isPrivate == true
            val initial: Map<SitePermissions.Capability, SitePermissions.Decision> = try {
                coordinator.siteDecisionsFor(workspaceId, origin, isPrivate)
            } catch (_: Exception) {
                emptyMap()
            }
            if (requestEpoch != sheetRequestEpoch || !ownsSite()) {
                siteSettingsDialogShown = false
                return@launch
            }
            val secure = try {
                tab?.isSecure
            } catch (_: Exception) {
                null
            }
            val engineSecure = secure
                ?: com.flowlynx.browser.toolbar.UrlPill.lockStateFor(current, tab?.isSecure).let {
                    when (it) {
                        com.flowlynx.browser.toolbar.UrlPill.LockState.SECURE -> true
                        com.flowlynx.browser.toolbar.UrlPill.LockState.NOT_SECURE -> false
                        else -> null
                    }
                }
            val securityLabel = when {
                origin == null -> getString(R.string.origin_dialog_no_site)
                engineSecure == true -> getString(R.string.origin_dialog_secure)
                engineSecure == false -> getString(R.string.origin_dialog_not_secure)
                else -> getString(R.string.origin_dialog_no_site)
            }
            val titleOrigin = origin ?: getString(R.string.origin_dialog_no_site)
            val siteSecuritySummary = if (origin == null) {
                getString(R.string.origin_dialog_no_site)
            } else {
                "$titleOrigin — $securityLabel"
            }
            val pending = initial.toMutableMap()
            lateinit var sheet: BrowserSurfaceSheet
            var returningToMenu = false
            fun sheetActive(): Boolean = ownsSite() && visibleSheet() === sheet && sheet.dialog?.isShowing == true
            sheet = createSurfaceSheet(
                theme = workspace.theme,
                isPrivate = isPrivate,
                onDismissed = {
                    siteSettingsDialogShown = false
                    if (returnToPageMenu) {
                        resolveParkedPageMenuOnSubpanelExit(returningToMenu)
                    }
                    if (!returningToMenu) focusHistoryInvoker()
                },
                fullHeight = false,
            ) {
                androidx.activity.compose.BackHandler(enabled = returnToPageMenu) {
                    returningToMenu = true
                    sheet.dismiss()
                }
                var states by androidx.compose.runtime.remember {
                    androidx.compose.runtime.mutableStateOf<Map<SitePermissions.Capability, SitePermissions.Decision?>>(pending.toMap())
                }
                ExpressivePanelEntry(Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ExpressivePanelHeader(
                            title = getString(R.string.site_settings_title),
                            isPrivate = isPrivate,
                            onBack = {
                                if (returnToPageMenu) returningToMenu = true
                                sheet.dismiss()
                            },
                            backContentDescription = "Back",
                        )
                        SiteSettingsRow(
                            securityLabel = siteSecuritySummary,
                            states = states,
                            onDecision = { capability, decision ->
                                if (origin == null || !sheetActive()) return@SiteSettingsRow
                                coordinator.setSitePermission(workspaceId, origin, capability, decision, tab?.id, isPrivate)
                                if (decision == null) pending.remove(capability) else pending[capability] = decision
                                states = pending.toMap()
                            },
                            actionsEnabled = origin != null,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            FilledTonalButton(
                                onClick = { sheet.dismiss() },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(getString(R.string.site_settings_done))
                            }
                        }
                    }
                }
            }
            if (requestEpoch == sheetRequestEpoch && ownsSite()) {
                showSingleSheet(
                    sheet,
                    "BrowserSurfaceSheet",
                    onAbandoned = {
                        siteSettingsDialogShown = false
                        if (returnToPageMenu) resolveParkedPageMenuOnSubpanelExit(returnToMenu = false)
                    },
                )
            } else {
                siteSettingsDialogShown = false
                if (returnToPageMenu) resolveParkedPageMenuOnSubpanelExit(returnToMenu = false)
            }
        }
    }

    override fun onBackClicked() {
        if (!browserActionsReady()) return
        abandonActiveOverviewScrub()
        // Tap navigates once only when delegate-derived state allows; the
        // buttons stay disabled otherwise via updateNavigationEnabled.
        try {
            if (coordinator.canGoBack) coordinator.goBack()
        } catch (_: Exception) {
        }
    }

    override fun onForwardClicked() {
        if (!browserActionsReady()) return
        abandonActiveOverviewScrub()
        try {
            if (coordinator.canGoForward) coordinator.goForward()
        } catch (_: Exception) {
        }
    }

    override fun onRailSideChanged(position: String) {
        if (!browserActionsReady()) return
        val sanitized = AppPreferences.sanitizeSideRailPosition(position) ?: return
        storedSideRail = sanitized
        applyAdaptiveLayout()
        lifecycleScope.launch {
            try {
                coordinator.appPreferences?.setSideRailPosition(sanitized)
            } catch (_: Exception) {
            }
        }
    }

    override fun onExtensionsClick() {
        if (!browserActionsReady()) return
        showExtensionsDialog()
    }

    /**
     * Spec 3.4 long-press: one chronological history sheet for the active
     * tab; entries navigate the same session via delta-stepped
     * goBack/goForward and focus returns to the invoker on dismissal.
     */
    override fun onBackLongPress() {
        if (!browserActionsReady()) return
        showHistorySheet(com.flowlynx.browser.toolbar.ChromeFocusTarget.BACK)
    }

    override fun onForwardLongPress() {
        if (!browserActionsReady()) return
        showHistorySheet(com.flowlynx.browser.toolbar.ChromeFocusTarget.FORWARD)
    }

    private fun showHistorySheet(
        invoker: com.flowlynx.browser.toolbar.ChromeFocusTarget,
        returnToPageMenu: Boolean = false,
    ) {
        // Record the invoker before anything fallible: every exit path below
        // must return focus to the control that opened the sheet.
        historyInvoker = invoker
        val tab = try {
            coordinator.activeTabOrNull()
        } catch (_: Exception) {
            null
        }
        val tabId = tab?.id
        val snapshot = if (tabId != null) {
            try {
                coordinator.historyEntriesFor(tabId)
            } catch (_: Exception) {
                com.flowlynx.browser.history.HistoryInspector.HistorySnapshot(emptyList(), 0)
            }
        } else {
            com.flowlynx.browser.history.HistoryInspector.HistorySnapshot(emptyList(), 0)
        }
        val workspace = try {
            coordinator.activeWorkspace()
        } catch (_: Exception) {
            null
        }
        val isPrivate = workspace?.isPrivate == true || tab?.isPrivate == true
        val initialTab = when {
            isPrivate -> HistorySheet.InitialTab.THIS_TAB
            invoker == com.flowlynx.browser.toolbar.ChromeFocusTarget.BACK ||
                invoker == com.flowlynx.browser.toolbar.ChromeFocusTarget.FORWARD -> HistorySheet.InitialTab.THIS_TAB
            else -> HistorySheet.InitialTab.ALL_HISTORY
        }
        var returningToMenu = false
        val sheet = HistorySheet.newInstance(
            snapshot = snapshot,
            workspaceTheme = workspace?.theme ?: com.flowlynx.browser.workspaces.WorkspaceTheme.THEME_SYSTEM,
            isPrivateWorkspace = isPrivate,
            themeMode = composeThemeMode,
            extraExpressiveRadii = composeExtraExpressiveRadii,
            initialTab = initialTab,
        ).apply {
            onBackClicked = {
                if (returnToPageMenu) returningToMenu = true
            }
            onClearHistory = {
                returningToMenu = false
                if (returnToPageMenu) resolveParkedPageMenuOnSubpanelExit(returnToMenu = false)
                if (browserActionsReady()) showClearBrowsingDataSettings()
            }
            onEntrySelected = entry@{ index ->
                if (tabId == null) {
                    focusHistoryInvoker()
                    return@entry
                }
                // Navigate from the shown snapshot's position (never
                // re-parsed), so selection cannot drift from the sheet.
                val target = snapshot.entries.getOrNull(index) ?: run {
                    focusHistoryInvoker()
                    return@entry
                }
                try {
                    coordinator.goToHistoryIndex(tabId, snapshot, index)
                } catch (_: Exception) {
                }
                focusHistoryInvoker()
                // Recovery-state announcement: identity of the landed entry.
                try {
                    val label = target.domain.ifEmpty { getString(R.string.side_rail_new_tab) }
                    announceForToolbar(
                        getString(R.string.history_sheet_entry_desc, label),
                    )
                } catch (_: Exception) {
                }
            }
            onOpenGlobalUrl = { url, inNewTab ->
                val safe = SafeNavigationUrl.revalidate(url)
                if (safe != null && browserActionsReady()) {
                    if (inNewTab || coordinator.activeTabOrNull() == null) {
                        if (coordinator.openUrlInNewTab(safe, inBackground = false, openInPrivate = false) != null) {
                            attachActiveSession()
                            refreshToolbar()
                        }
                    } else {
                        coordinator.navigate(safe)
                        attachActiveSession()
                        refreshToolbar()
                    }
                }
                focusHistoryInvoker()
            }
            onDeleteGlobalEntry = { id ->
                coordinator.deleteGlobalHistoryEntry(id)
            }
            onDismissed = {
                if (returnToPageMenu) {
                    resolveParkedPageMenuOnSubpanelExit(returningToMenu)
                }
                if (!returningToMenu) focusHistoryInvoker()
            }
        }
        if (!isPrivate) {
            lifecycleScope.launch {
                val items = runCatching { coordinator.listGlobalHistory() }.getOrDefault(emptyList())
                if (!isFinishing && !isDestroyed) {
                    sheet.updateGlobalEntries(items)
                }
            }
        }
        showSingleSheet(sheet, "HistorySheet")
    }

    override fun onMenuClick() {
        if (!browserActionsReady()) return
        historyInvoker = com.flowlynx.browser.toolbar.ChromeFocusTarget.MENU
        showOverflowMenu()
    }

    /**
     * Workspace pill long-press: fast switcher built on the existing
     * workspace command layer (same labels as the manager sheet, no fork).
     * Tap (onWorkspaceClick) still opens the full manager.
     */
    override fun onWorkspaceLongPress() {
        if (!browserActionsReady()) return
        val names = coordinator.workspaces.map { "${it.emoji} ${it.name}" }.toTypedArray()
        if (names.isEmpty()) {
            onWorkspaceClick()
            return
        }
        overlayDialogBuilder(this)
            .setTitle(getString(R.string.workspace_fast_switcher_title))
            .setSingleChoiceItems(names, coordinator.workspaceIndex) { dialog, which ->
                dialog.dismiss()
                if (which != coordinator.workspaceIndex) {
                    coordinator.switchToWorkspace(which)
                    attachActiveSession()
                    refreshToolbar()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * Spec 3.3 region-locked gesture routing. Scrub/switch release reuse the
     * existing switch commands with full-index resolution, deactivate-before-
     * activate attach, and toolbar refresh; TalkBack single actions invoke the
     * same commands with identity/state announcements.
     */

    /** Visible (non-retired) tabs of the active workspace, in order. */
    private fun visibleWorkspaceTabs(): List<com.flowlynx.browser.tabs.Tab> {
        return try {
            coordinator.activeWorkspace().tabs.filterNot { it.pendingDelete || it.pendingDismiss }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Full workspace indices of the visible tabs, in order. */
    private fun visibleFullIndices(): List<Int> {
        return try {
            val tabs = coordinator.activeWorkspace().tabs
            tabs.indices.filter { i -> !tabs[i].pendingDelete && !tabs[i].pendingDismiss }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Volatile scrub preview: tab title when present, else domain-only via
     * the pill domain policy (never the full URL/query). RAM-only, never
     * persisted.
     */
    override fun scrubPreviewLabel(stepsFromStart: Int): String? {
        return try {
            val workspace = coordinator.activeWorkspace()
            val targetFull = DockGestures.scrubFullIndex(
                visibleFullIndices(),
                workspace.activeTabIndex,
                stepsFromStart,
            ) ?: return null
            val tab = workspace.tabs.getOrNull(targetFull) ?: return null
            tab.title.ifBlank {
                com.flowlynx.browser.toolbar.UrlPill.scrubPreviewLabelFor(tab.currentUrl)
            }.ifBlank { getString(R.string.side_rail_new_tab) }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Scrub release: activate the previewed tab exactly once. Cancel and
     * return-to-start restore with no activation (the pill text is never
     * mutated during scrub; the preview is a separate volatile view).
     */
    override fun onPillScrubCommit(stepsFromStart: Int) {
        if (!browserActionsReady()) return
        try {
            val workspace = coordinator.activeWorkspace()
            if (!DockGestures.shouldCommitScrub(
                    stepsFromStart,
                    cancelled = false,
                    visibleWorkspaceTabs().size,
                )
            ) {
                return
            }
            val targetFull = DockGestures.scrubFullIndex(
                visibleFullIndices(),
                workspace.activeTabIndex,
                stepsFromStart,
            ) ?: return
            if (targetFull == workspace.activeTabIndex) return
            coordinator.switchToTab(targetFull)
            attachActiveSession()
            refreshToolbar()
            announceTabSwitch(targetFull)
        } catch (_: Exception) {
        }
    }

    override fun onPillScrubCancel() {
        if (!browserActionsReady()) return
        // No-op by contract: nothing activated, nothing to restore.
    }

    /**
     * Outer-dock release: one adjacent workspace in order. Boundary/cancel
     * performs no switch (and no haptic); a real switch posts selection and
     * chrome on the synchronous path with a CONFIRM haptic. Suspended
     * targets show the same async recovery treatment as the manager switch.
     */
    override fun onWorkspaceSwipe(direction: Int) {
        if (!browserActionsReady()) return
        try {
            val target = DockGestures.adjacentWorkspaceIndex(
                coordinator.workspaceIndex,
                direction,
                coordinator.workspaces.size,
            ) ?: return
            coordinator.switchToWorkspace(target)
            attachActiveSession()
            refreshToolbar()
            try {
                toolbarFragment.playConfirmHaptic()
            } catch (_: Exception) {
            }
            announceWorkspaceSwitch(target)
        } catch (_: Exception) {
        }
    }

    /**
     * Phone upward dock drag lock: fence the gesture once, capture the live
     * page snapshot under the same bounded capture as tap entry, and let
     * progress callbacks show/animate the overview 1:1 mid-drag.
     */
    override fun onDockScrubStart(): Boolean {
        if (!browserActionsReady() || isWideLayout()) return false
        if (!OverviewMotion.enabled(this)) return false
        if (isFinishing || isDestroyed || supportFragmentManager.isStateSaved) return false
        if (visibleSheet() != null || tabOverviewOverlay?.isVisible == true) return false
        val workspace = try { coordinator.activeWorkspace() } catch (_: Exception) { return false }
        val secureEnforced = try {
            updateSecureFlag(forceSecure = workspace.isPrivate)
        } catch (_: Exception) {
            false
        }
        if (workspace.isPrivate && !secureEnforced) return false
        tabsInvoker = com.flowlynx.browser.toolbar.ChromeFocusTarget.TABS
        val token = Any()
        invalidatePendingSheetRequests()
        activeScrubToken = token
        activeScrubSheet = null
        activeScrubWorkspaceId = workspace.id
        activeScrubProgress = 0f
        return true
    }

    override fun onDockScrubProgress(progress: Float) {
        val token = activeScrubToken ?: return
        if (activeScrubToken !== token) return
        if (!browserActionsReady() || isFinishing || isDestroyed) {
            abandonActiveOverviewScrub()
            return
        }
        val p = OverviewMotion.clampProgress(progress)
        activeScrubProgress = p
        val overlay = tabOverviewOverlay
        if (overlay != null && overlay.isVisible && !overlay.isClosing) {
            overlay.setScrubProgress(p)
            return
        }
        if (p <= 0f) return
        val workspaceId = activeScrubWorkspaceId ?: return
        if (coordinator.activeWorkspace().id != workspaceId) return
        showInWindowOverview(
            workspace = coordinator.activeWorkspace(),
            commandToken = Any(),
            initialScrubProgress = p,
            preserveScrub = true,
        )
    }

    override fun onDockScrubEnd(progress: Float, upwardVelocityDpPerMs: Float, cancelled: Boolean) {
        if (activeScrubToken == null) return
        val workspaceId = activeScrubWorkspaceId
        val p = OverviewMotion.clampProgress(progress)
        val commit = !cancelled && OverviewMotion.shouldCommitScrub(p, upwardVelocityDpPerMs)
        clearActiveScrubState()
        val overlay = tabOverviewOverlay
        if (overlay != null && overlay.isVisible && !overlay.isClosing) {
            overlay.setScrubProgress(p)
            if (commit) {
                overlay.commitScrub()
            } else {
                overlay.dismissAnimated()
            }
            return
        }
        if (!commit) {
            updateSecureFlag()
            return
        }
        if (!browserActionsReady() || isFinishing || isDestroyed || workspaceId == null) {
            updateSecureFlag()
            return
        }
        if (coordinator.activeWorkspace().id != workspaceId) {
            updateSecureFlag()
            return
        }
        openTabsOverview(openSearch = false)
    }

    /**
     * Upward dock/badge swipe: route to the existing tab-selection surface.
     * The axis lock guarantees no horizontal action commits with it.
     */
    override fun onDockSwipeUp() {
        if (!browserActionsReady()) return
        onTabsClick()
    }

    /** TalkBack/keyboard single actions: same commands, same announcements. */
    override fun onPreviousTab() {
        if (!browserActionsReady()) return
        onPillScrubCommit(-1)
    }

    override fun onNextTab() {
        if (!browserActionsReady()) return
        onPillScrubCommit(1)
    }

    override fun onPreviousWorkspace() {
        if (!browserActionsReady()) return
        onWorkspaceSwipe(-1)
    }

    override fun onNextWorkspace() {
        if (!browserActionsReady()) return
        onWorkspaceSwipe(1)
    }

    private fun announceForToolbar(text: String) {
        try {
            findViewById<View>(android.R.id.content)?.announceForAccessibility(text)
        } catch (_: Exception) {
        }
    }

    /** Identity/state announcement: "Tab N of M, title/domain". */
    private fun announceTabSwitch(fullIndex: Int) {
        try {
            val visibleFull = visibleFullIndices()
            val position = visibleFull.indexOf(fullIndex)
            if (position < 0) return
            val tab = coordinator.activeWorkspace().tabs.getOrNull(fullIndex) ?: return
            val label = tab.title.ifBlank {
                com.flowlynx.browser.toolbar.UrlPill.scrubPreviewLabelFor(tab.currentUrl)
            }.ifBlank { getString(R.string.side_rail_new_tab) }
            announceForToolbar(getString(R.string.announce_tab, position + 1, visibleFull.size, label))
        } catch (_: Exception) {
        }
    }

    /** Identity/state announcement: workspace name with order position. */
    private fun announceWorkspaceSwitch(index: Int) {
        try {
            val workspaces = coordinator.workspaces
            val target = workspaces.getOrNull(index) ?: return
            val name = target.name.ifBlank { getString(R.string.desc_workspace) }
            announceForToolbar(getString(R.string.announce_workspace, name, index + 1, workspaces.size))
        } catch (_: Exception) {
        }
    }

    /**
     * Tab badge long-press: New Tab / New Private Workspace / Close All Tabs.
     * Tap (onTabsClick) still opens the existing tab selection controls.
     */
    override fun onTabsLongPress() {
        if (!browserActionsReady()) return
        supersedeSheetRequests()
        val items = arrayOf(
            getString(R.string.badge_menu_new_tab),
            getString(R.string.badge_menu_new_private),
            getString(R.string.badge_menu_close_all),
        )
        overlayDialogBuilder(this)
            .setTitle(getString(R.string.badge_menu_title))
            .setItems(items) { dialog, which ->
                dialog.dismiss()
                when (which) {
                    0 -> {
                        coordinator.createTab()
                        attachActiveSession()
                        refreshToolbar()
                    }
                    1 -> {
                        try {
                            coordinator.createPrivateWorkspace()
                        } catch (e: Exception) {
                            val msg = e.message?.takeIf { it.isNotBlank() }
                                ?: "Could not create workspace."
                            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                        }
                        attachActiveSession()
                        refreshToolbar()
                    }
                    else -> {
                        performCloseAllTabs()
                    }
                }
            }
            .show()
    }

    private fun updateCachedExtensionCount(extensions: List<WebExtension>) {
        updateCachedExtensionCount(
            extensions.count { runCatching { it.metaData.enabled }.getOrDefault(true) },
        )
    }

    private fun updateCachedExtensionCount(count: Int) {
        cachedExtensionCount = count.coerceAtLeast(0)
        zenSidebarRevision++
        try {
            toolbarFragment.updateExtensionCount(cachedExtensionCount)
        } catch (_: Exception) {
        }
        try {
            refreshDrawerNavigation?.invoke()
            tabOverviewOverlay?.takeIf { it.isVisible && !it.isClosing }?.refreshOwnedState()
            (visibleSheet() as? TabsSheet)?.refreshOwnedState()
        } catch (_: Exception) {
        }
    }

    private fun canReloadTab(tab: com.flowlynx.browser.tabs.Tab?): Boolean {
        if (tab == null || tab.pendingDelete || tab.pendingDismiss) return false
        if (tab.isCrashed) {
            return com.flowlynx.browser.recovery.ErrorRecovery.resolveRetryUrl(
                tab.currentUrl, tab.recoveryFallbackUrl,
            ) != null
        }
        if (tab.isOffline) {
            return !tab.retryInFlight && com.flowlynx.browser.recovery.ErrorRecovery.resolveRetryUrl(
                tab.currentUrl, tab.recoveryFallbackUrl,
            ) != null
        }
        if (tab.loadFailed) return !tab.retryInFlight
        return SafeNavigationUrl.produce(tab.currentUrl) != null ||
            SafeNavigationUrl.revalidate(tab.recoveryFallbackUrl.ifEmpty { null }) != null
    }

    private fun activeTabHistoryCount(): Int {
        val tabId = runCatching { coordinator.activeTabOrNull()?.id }.getOrNull() ?: return 0
        return runCatching { coordinator.historyEntriesFor(tabId).entries.size }.getOrDefault(0)
    }

    private fun copySafeUrlToClipboard(safeUrl: String, isPrivate: Boolean) {
        try {
            val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                ?: return
            val clip = android.content.ClipData.newPlainText("URL", safeUrl)
            if (isPrivate && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                clip.description.extras = android.os.PersistableBundle().apply {
                    putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
            clipboard.setPrimaryClip(clip)
            Toast.makeText(this, "URL copied", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
        }
    }

    private fun openNewTabFromMenu() {
        if (!browserActionsReady()) return
        coordinator.createTab()
        attachActiveSession()
        refreshToolbar()
        updateSecureFlag()
    }

    private fun openNewPrivateTabFromMenu() {
        if (!browserActionsReady()) return
        if (!updateSecureFlag(forceSecure = true)) return
        val existingPrivateIndex = if (coordinator.activeWorkspace().isPrivate) {
            coordinator.workspaceIndex
        } else {
            coordinator.workspaces.indexOfFirst { it.isPrivate }
        }
        if (existingPrivateIndex >= 0) {
            if (existingPrivateIndex != coordinator.workspaceIndex) {
                coordinator.switchToWorkspace(existingPrivateIndex)
            }
            coordinator.createTab()
        } else {
            try {
                coordinator.createPrivateWorkspace()
                if (coordinator.activeWorkspace().visibleCount() == 0) {
                    coordinator.createTab()
                }
            } catch (e: Exception) {
                updateSecureFlag()
                val msg = e.message?.takeIf { it.isNotBlank() } ?: "Could not create workspace."
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                return
            }
        }
        attachActiveSession()
        refreshToolbar()
        updateSecureFlag()
    }

    /**
     * CAP-6 Browser bar `⋮` menu (`PageScopedMenu`): strictly page-scoped backed
     * actions hosted inside an in-window non-focus-stealing Compose overlay so
     * opening the menu never fires `window.blur` into GeckoView or dismisses
     * active in-page popups (e.g., YouTube quality picker).
     */
    private fun showOverflowMenu() {
        if (!browserActionsReady()) return
        if (toolbarFragment.isExpanded()) toolbarFragment.cancelExpandedInput()
        val workspace = coordinator.activeWorkspace()
        val ownerTabId = coordinator.activeTabOrNull()?.id
        val token = Any()
        var address by mutableStateOf(coordinator.activeTabOrNull()?.currentUrl.orEmpty())
        var canReload by mutableStateOf(canReloadTab(coordinator.activeTabOrNull()))
        var canCollapseToBubble by mutableStateOf(
            ownerTabId != null && emptyCanvasTitle == null && activeRecoveryCardState == null,
        )
        var isPinned by mutableStateOf(coordinator.activeTabOrNull()?.isSharedPinned == true)
        var isDesktopSite by mutableStateOf(coordinator.activeTabOrNull()?.desktopSite == true)
        var historyCount by mutableIntStateOf(activeTabHistoryCount())
        var extensionCount by mutableIntStateOf(cachedExtensionCount)
        var suppressRevealOnDismiss = false
        fun current() = browserActionsReady() && !isFinishing && !isDestroyed && !savingTransientState &&
            !supportFragmentManager.isStateSaved && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) &&
            activeNavigationToken === token &&
            pageMenuVisible &&
            coordinator.activeWorkspace().id == workspace.id && coordinator.activeTabOrNull()?.id == ownerTabId
        fun command(action: () -> Unit) {
            if (!current()) return
            dismissPageMenuOverlayImmediate()
            action()
        }
        lateinit var update: () -> Unit
        fun openSubpanel(action: () -> Unit) {
            if (!current()) return
            parkPageMenuForSubpanel {
                activeNavigationToken = token
                refreshDrawerNavigation = update
                update()
            }
            action()
        }
        activeNavigationToken = token
        syncPageMenuAnchorState()
        showInWindowPageMenu(
            onDismissed = {
                if (refreshDrawerNavigation === update) refreshDrawerNavigation = null
                if (activeNavigationToken === token) activeNavigationToken = null
                if (!suppressRevealOnDismiss) focusHistoryInvoker()
            },
        ) {
            val hasActiveTab = ownerTabId != null
            val hasSafeUrl = hasActiveTab && SafeNavigationUrl.produce(address) != null
            com.flowlynx.browser.menu.PageScopedMenu(
                workspaceEmoji = workspace.emoji,
                workspaceName = workspace.name,
                isPrivate = workspace.isPrivate,
                hasActiveTab = hasActiveTab,
                hasSafeUrl = hasSafeUrl,
                canReload = canReload,
                canCollapseToBubble = canCollapseToBubble,
                isPinned = isPinned,
                isDesktopSite = isDesktopSite,
                historyCount = historyCount,
                extensionCount = extensionCount,
                activeDownloadsCount = coordinator.activeDownloadsCount(workspace.isPrivate),
                chromeContext = pageMenuChromeContext,
                onNewTab = { command { openNewTabFromMenu() } },
                onCollapseToBubble = {
                    if (current() && canCollapseToBubble) {
                        suppressRevealOnDismiss = true
                        dismissPageMenuOverlayImmediate()
                        if (activeNavigationToken === token) activeNavigationToken = null
                        if (zenSidebarOpen) {
                            // Collapse the floating chrome to Bubble *before* revealing it so
                            // closing Zen Sidebar transitions straight into the floating Bubble
                            // on the same docked edge in one tap with zero Wide Rail flash.
                            zenSidebarCollapsedToBubble = true
                            toolbarFragment.configureLayout(isWideLayout(), isZenSidebarDockedRight())
                            toolbarFragment.collapseToBubble()
                            zenSidebarUrlExpanded = false
                            zenSidebarOpen = false
                            zenGhostDragPreview = null
                            zenGhostOverlay?.visibility = View.GONE
                            applyAdaptiveLayout()
                        } else {
                            zenSidebarCollapsedToBubble = false
                            toolbarFragment.collapseToBubble()
                        }
                    }
                },
                onReload = {
                    command {
                        if (coordinator.reloadActiveTab()) {
                            attachActiveSession()
                            refreshToolbar()
                        }
                    }
                },
                onTogglePin = {
                    if (current() && ownerTabId != null && !workspace.isPrivate) {
                        val toggled = if (isPinned) coordinator.unpinTab(ownerTabId) else coordinator.pinTab(ownerTabId)
                        if (toggled) {
                            isPinned = coordinator.activeTabOrNull()?.isSharedPinned == true
                            refreshToolbar()
                        }
                        dismissPageMenuOverlay()
                    }
                },
                onCopyUrl = {
                    command {
                        val raw = coordinator.activeTabOrNull()?.currentUrl.orEmpty()
                        val safe = SafeNavigationUrl.produce(raw)
                        if (safe != null) {
                            val toCopy = com.flowlynx.browser.storage.ExternalIntentRouting
                                .validateExternalUrl(raw) ?: safe
                            copySafeUrlToClipboard(toCopy, workspace.isPrivate)
                        }
                    }
                },
                onNewPrivateTab = { command { openNewPrivateTabFromMenu() } },
                onOpenHistory = { openSubpanel { showHistorySheet(com.flowlynx.browser.toolbar.ChromeFocusTarget.MENU, returnToPageMenu = true) } },
                onOpenDownloads = { openSubpanel { showDownloadsSheet(returnToPageMenu = true) } },
                onOpenExtensions = { openSubpanel { showExtensionsDialog(returnToPageMenu = true) } },
                onMoveTab = { command { showMoveForActiveTab() } },
                onOpenSiteSettings = { openSubpanel { showSiteSettings(returnToPageMenu = true) } },
                onOpenSettings = { openSubpanel { showBrowserSettings(returnToPageMenu = true) } },
                onToggleDesktopSite = { next ->
                    if (current() && ownerTabId != null) {
                        if (coordinator.setTabDesktopSiteById(ownerTabId, next)) {
                            isDesktopSite = next
                            attachActiveSession()
                            refreshToolbar()
                        }
                    }
                },
                onCloseMenu = { dismissPageMenuOverlay() },
                pageZoomFactor = pageZoomFactorState,
                onPageZoomChange = { nextZoom ->
                    val sanitized = AppPreferences.sanitizePageZoomFactor(nextZoom)
                    pageZoomFactorState = sanitized
                    coordinator.applyPageZoomFactor(sanitized)
                    lifecycleScope.launch {
                        try {
                            coordinator.appPreferences?.setPageZoomFactor(sanitized)
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) {
                        }
                    }
                },
            )
        }
        update = {
            if (current()) {
                val active = coordinator.activeTabOrNull()
                address = active?.currentUrl.orEmpty()
                canReload = canReloadTab(active)
                canCollapseToBubble = active != null && emptyCanvasTitle == null && activeRecoveryCardState == null
                isPinned = active?.isSharedPinned == true
                isDesktopSite = active?.desktopSite == true
                historyCount = activeTabHistoryCount()
                extensionCount = cachedExtensionCount
                pageZoomFactorState = coordinator.pageZoomFactor
            }
        }
        refreshDrawerNavigation = update
    }

    private fun showBrowserSettings(
        initialRoute: SettingsRoute = SettingsRoute.Root,
        returnToPageMenu: Boolean = false,
    ) {
        if (!browserActionsReady()) return
        if (toolbarFragment.isExpanded()) toolbarFragment.cancelExpandedInput()
        val workspace = coordinator.activeWorkspace()
        val tabId = coordinator.activeTabOrNull()?.id
        val token = Any()
        val appVersion = currentAppVersionName()
        suppressSettingsRestoreOnNextStop = false
        restoreSettingsRouteOnResume = null
        activeSettingsRouteState = initialRoute
        lateinit var sheet: BrowserSurfaceSheet
        fun isSettingsActive(): Boolean =
            browserActionsReady() && !isFinishing && !isDestroyed && !savingTransientState &&
                !supportFragmentManager.isStateSaved &&
                lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) &&
                activeNavigationToken === token && visibleSheet() === sheet && !sheet.isRemoving &&
                sheet.dialog?.isShowing == true &&
                coordinator.activeWorkspace().id == workspace.id && coordinator.activeTabOrNull()?.id == tabId

        fun command(action: () -> Unit) {
            if (!isSettingsActive()) return
            suppressSettingsRestoreOnNextStop = true
            activeSettingsRouteState = null
            restoreSettingsRouteOnResume = null
            sheet.dismissNow()
            action()
        }

        fun replaceSheet(action: () -> Unit) {
            if (!isSettingsActive()) return
            suppressSettingsRestoreOnNextStop = true
            activeSettingsRouteState = null
            restoreSettingsRouteOnResume = null
            action()
        }

        var returningToMenu = false
        sheet = createSurfaceSheet(workspace.theme, workspace.isPrivate, onDismissed = {
            if (activeNavigationToken === token) activeNavigationToken = null
            if (!savingTransientState && restoreSettingsRouteOnResume == null) {
                activeSettingsRouteState = null
            }
            if (returnToPageMenu) {
                resolveParkedPageMenuOnSubpanelExit(returningToMenu)
            }
            if (!returningToMenu) focusHistoryInvoker()
        }) {
            val prefs = coordinator.appPreferences
            val motionEnabled = rememberOverviewMotionEnabled()
            var route by remember { mutableStateOf(initialRoute) }
            SideEffect {
                activeSettingsRouteState = route
            }
            val autoMorph by (prefs?.autoMorphBubble ?: kotlinx.coroutines.flow.flowOf(AppPreferences.DEFAULT_AUTO_MORPH_BUBBLE))
                .collectAsState(initial = AppPreferences.DEFAULT_AUTO_MORPH_BUBBLE)
            val bubbleAnchored by (prefs?.bubbleAnchored ?: kotlinx.coroutines.flow.flowOf(AppPreferences.DEFAULT_BUBBLE_ANCHORED))
                .collectAsState(initial = AppPreferences.DEFAULT_BUBBLE_ANCHORED)
            val magneticSnap by (prefs?.bubbleMagneticSnap ?: kotlinx.coroutines.flow.flowOf(AppPreferences.DEFAULT_BUBBLE_MAGNETIC_SNAP))
                .collectAsState(initial = AppPreferences.DEFAULT_BUBBLE_MAGNETIC_SNAP)
            val scrollUpReveal by (prefs?.bubbleScrollUpReveal ?: kotlinx.coroutines.flow.flowOf(AppPreferences.DEFAULT_BUBBLE_SCROLL_UP_REVEAL))
                .collectAsState(initial = AppPreferences.DEFAULT_BUBBLE_SCROLL_UP_REVEAL)
            val bubbleAlpha by (prefs?.bubbleAlpha ?: kotlinx.coroutines.flow.flowOf(AppPreferences.DEFAULT_BUBBLE_ALPHA))
                .collectAsState(initial = AppPreferences.DEFAULT_BUBBLE_ALPHA)
            val storedSearchTemplate by (prefs?.defaultSearchEngineUrl ?: kotlinx.coroutines.flow.flowOf(AppPreferences.DEFAULT_SEARCH_ENGINE_URL_VALUE))
                .collectAsState(initial = AppPreferences.DEFAULT_SEARCH_ENGINE_URL_VALUE)
            val storedDesktopDefault by (prefs?.desktopSiteDefault ?: kotlinx.coroutines.flow.flowOf(AppPreferences.DEFAULT_DESKTOP_SITE))
                .collectAsState(initial = AppPreferences.DEFAULT_DESKTOP_SITE)
            val storedRouting by (prefs?.externalIntentRouting ?: kotlinx.coroutines.flow.flowOf(AppPreferences.DEFAULT_EXTERNAL_INTENT_ROUTING))
                .collectAsState(initial = AppPreferences.DEFAULT_EXTERNAL_INTENT_ROUTING)
            val storedInboxId by (prefs?.defaultInboxWorkspaceId ?: kotlinx.coroutines.flow.flowOf(null))
                .collectAsState(initial = null)
            val storedPool by (prefs?.maxActiveSessions ?: kotlinx.coroutines.flow.flowOf(AppPreferences.DEFAULT_MAX_ACTIVE_SESSIONS))
                .collectAsState(initial = AppPreferences.DEFAULT_MAX_ACTIVE_SESSIONS)
            val storedHandle by (prefs?.handlePosition ?: kotlinx.coroutines.flow.flowOf(AppPreferences.SIDE_RAIL_RIGHT to 0.6f))
                .collectAsState(initial = AppPreferences.SIDE_RAIL_RIGHT to 0.6f)
            val storedBackgroundPlay by (prefs?.backgroundPlayEnabled ?: kotlinx.coroutines.flow.flowOf(AppPreferences.DEFAULT_BACKGROUND_PLAY_ENABLED))
                .collectAsState(initial = AppPreferences.DEFAULT_BACKGROUND_PLAY_ENABLED)
            val storedAutoPip by (prefs?.autoPipEnabled ?: kotlinx.coroutines.flow.flowOf(AppPreferences.DEFAULT_AUTO_PIP_ENABLED))
                .collectAsState(initial = AppPreferences.DEFAULT_AUTO_PIP_ENABLED)
            val storedFullscreenOrientation by (
                prefs?.fullscreenOrientationMode
                    ?: kotlinx.coroutines.flow.flowOf(AppPreferences.DEFAULT_FULLSCREEN_ORIENTATION_MODE)
                ).collectAsState(initial = AppPreferences.DEFAULT_FULLSCREEN_ORIENTATION_MODE)
            val storedAutoUpdateCheck by (prefs?.autoUpdateCheckEnabled ?: kotlinx.coroutines.flow.flowOf(AppPreferences.DEFAULT_AUTO_UPDATE_CHECK_ENABLED))
                .collectAsState(initial = AppPreferences.DEFAULT_AUTO_UPDATE_CHECK_ENABLED)
            val storedShowActiveMediaChip by (prefs?.showActiveMediaChip ?: kotlinx.coroutines.flow.flowOf(AppPreferences.DEFAULT_SHOW_ACTIVE_MEDIA_CHIP))
                .collectAsState(initial = AppPreferences.DEFAULT_SHOW_ACTIVE_MEDIA_CHIP)
            val storedPageZoom by (prefs?.pageZoomFactor ?: kotlinx.coroutines.flow.flowOf(AppPreferences.DEFAULT_PAGE_ZOOM_FACTOR))
                .collectAsState(initial = AppPreferences.DEFAULT_PAGE_ZOOM_FACTOR)
            val storedHapticFeedback by (prefs?.hapticFeedbackEnabled ?: kotlinx.coroutines.flow.flowOf(AppPreferences.DEFAULT_HAPTIC_FEEDBACK_ENABLED))
                .collectAsState(initial = AppPreferences.DEFAULT_HAPTIC_FEEDBACK_ENABLED)
            var activeTabDesktop by remember(tabId) {
                mutableStateOf(coordinator.activeTabOrNull()?.desktopSite == true)
            }

            fun navigateBack() {
                val parent = SettingsNavigation.pop(route)
                if (parent != null) {
                    route = parent
                } else {
                    if (returnToPageMenu) returningToMenu = true
                    activeSettingsRouteState = null
                    restoreSettingsRouteOnResume = null
                    sheet.dismiss()
                }
            }

            // System back inside Settings pops to the previous Settings screen or returns to the
            // parked 3-dot menu when Settings Root was launched from it (except deep-linked About).
            BackHandler(enabled = SettingsNavigation.shouldInterceptSystemBack(route, returnToPageMenu)) {
                navigateBack()
            }

            val providerSummary = com.flowlynx.browser.tabs.TabsSheet
                .domainLabelForUrl(storedSearchTemplate.replace("%s", ""))
                .ifBlank { "Custom provider" }
            val routingSummary = getString(
                when (AppPreferences.sanitizeExternalRouting(storedRouting)) {
                    AppPreferences.ROUTING_DEFAULT_INBOX -> R.string.external_routing_inbox
                    AppPreferences.ROUTING_PROMPT -> R.string.external_routing_prompt
                    else -> R.string.external_routing_active
                },
            )
            val inboxSummary = coordinator.workspaces.firstOrNull { it.id.toString() == storedInboxId }?.name
                ?: getString(R.string.external_inbox_none)
            val poolSummary = if (storedPool == AppPreferences.DEFAULT_MAX_ACTIVE_SESSIONS) "Automatic" else "$storedPool sessions"
            val handleSummary = run {
                val sideLabel = getString(
                    if (storedHandle.first == AppPreferences.SIDE_RAIL_LEFT) R.string.handle_position_left_edge
                    else R.string.handle_position_right_edge,
                )
                getString(R.string.handle_position_summary, sideLabel, Math.round(storedHandle.second * 100f))
            }
            val sideRailSummary = when (storedSideRail) {
                AppPreferences.SIDE_RAIL_LEFT -> getString(R.string.side_rail_position_left)
                AppPreferences.SIDE_RAIL_RIGHT -> getString(R.string.side_rail_position_right)
                else -> getString(R.string.side_rail_position_default)
            }
            val desktopSummary = if (activeTabDesktop) "On" else "Off"

            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = androidx.compose.ui.Alignment.TopCenter,
            ) {
            com.flowlynx.browser.panels.ExpressivePanelEntry(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth(),
            ) {
                AnimatedContent(
                    targetState = route,
                    transitionSpec = {
                        com.flowlynx.browser.panels.expressiveSharedAxisXTransition(
                            forward = SettingsNavigation.isForward(initialState, targetState),
                            motionEnabled = motionEnabled,
                        )
                    },
                    label = "settings-navigation",
                ) { currentRoute ->
                when (currentRoute) {
                    SettingsRoute.Root -> {
                        val updateTag = (settingsUpdateStatusState as? com.flowlynx.browser.settings.SettingsUpdateStatus.UpdateAvailable)
                            ?.latestTag
                        SettingsPanel(
                            isPrivate = workspace.isPrivate,
                            appVersion = appVersion,
                            onBack = { navigateBack() },
                            onOpenAppearance = { route = SettingsRoute.Appearance },
                            onOpenNavigationControls = { route = SettingsRoute.NavigationControls },
                            onOpenSearchAndLinks = { route = SettingsRoute.SearchAndLinks },
                            onOpenMediaAndPlayback = { route = SettingsRoute.MediaAndPlayback },
                            onOpenTabsAndWorkspaces = { route = SettingsRoute.TabsAndWorkspaces },
                            onOpenBackupAndRestore = {
                                backupErrorMessageState = null
                                backupStatusMessageState = null
                                route = SettingsRoute.BackupAndRestore
                            },
                            onOpenClearBrowsingData = {
                                coordinator.notifyToolbarState()
                                route = SettingsRoute.ClearBrowsingData
                            },
                            onOpenAbout = {
                                route = SettingsRoute.About(
                                    expandWhatsNew = false,
                                    openedFromUpgradePill = false,
                                )
                            },
                            updateAvailableTag = if (isPlayStoreBuild) null else updateTag,
                            appIconVariant = composeAppIconVariant,
                            appIconDark = composeAppIconDark,
                            backContentDescription = if (returnToPageMenu) "Back to menu" else "Close settings",
                        )
                    }

                    SettingsRoute.BackupAndRestore -> {
                        com.flowlynx.browser.settings.BackupRestoreSettingsPage(
                            isPrivate = workspace.isPrivate,
                            exportOptions = backupExportOptionsState,
                            pendingImport = backupPendingImportState,
                            statusMessage = backupStatusMessageState,
                            errorMessage = backupErrorMessageState,
                            onBack = { navigateBack() },
                            onExportOptionsChange = { backupExportOptionsState = it },
                            onExportClick = {
                                backupErrorMessageState = null
                                backupStatusMessageState = null
                                runCatching {
                                    backupExportLauncher.launch("flowlynx-backup-v${currentAppVersionName()}.json")
                                }
                            },
                            onChooseImportFileClick = {
                                backupErrorMessageState = null
                                backupStatusMessageState = null
                                runCatching {
                                    backupImportLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                }
                            },
                            onCancelImport = {
                                backupPendingImportState = null
                                backupErrorMessageState = null
                            },
                            onConfirmImport = { importMode ->
                                val pending = backupPendingImportState ?: return@BackupRestoreSettingsPage
                                val doc = pending.document
                                val outcome = coordinator.applyBackupDocument(doc, importMode)
                                doc.settings?.let { importedSettings ->
                                    composeThemeMode = importedSettings.themeMode
                                    composeExtraExpressiveRadii = importedSettings.extraExpressiveRadii
                                    coordinator.cacheAppearance(importedSettings.themeMode, importedSettings.extraExpressiveRadii)
                                    toolbarFragment.updateAppearance(importedSettings.themeMode, importedSettings.extraExpressiveRadii)
                                    syncSystemBarAppearance()
                                    lifecycleScope.launch {
                                        prefs?.let { p ->
                                            runCatching { p.setThemeMode(importedSettings.themeMode) }
                                            runCatching { p.setExtraExpressiveRadii(importedSettings.extraExpressiveRadii) }
                                            runCatching { p.setDefaultSearchEngineUrl(importedSettings.searchEngineUrl) }
                                            runCatching { p.setDesktopSiteDefault(importedSettings.desktopSiteDefault) }
                                            runCatching { p.setWideTabLayoutMode(importedSettings.wideTabLayoutMode) }
                                            importedSettings.sideRailPosition?.let { pos ->
                                                runCatching { p.setSideRailPosition(pos) }
                                            }
                                            runCatching { p.setBackgroundPlayEnabled(importedSettings.backgroundPlayEnabled) }
                                            runCatching { p.setAutoPipEnabled(importedSettings.autoPipEnabled) }
                                            runCatching { p.setFullscreenOrientationMode(importedSettings.fullscreenOrientationMode) }
                                            runCatching { p.setMaxActiveSessions(importedSettings.maxActiveSessions) }
                                            runCatching { p.setAutoMorphBubble(importedSettings.autoMorphBubble) }
                                            runCatching { p.setBubbleAnchored(importedSettings.bubbleAnchored) }
                                            runCatching { p.setBubbleMagneticSnap(importedSettings.bubbleMagneticSnap) }
                                            runCatching { p.setShowActiveMediaChip(importedSettings.showActiveMediaChip) }
                                            runCatching { p.setPageZoomFactor(importedSettings.pageZoomFactor) }
                                            runCatching { p.setHapticFeedbackEnabled(importedSettings.hapticFeedbackEnabled) }
                                            com.flowlynx.browser.input.FlowlynxHaptics.enabled = importedSettings.hapticFeedbackEnabled
                                            pageZoomFactorState = importedSettings.pageZoomFactor
                                            coordinator.applyPageZoomFactor(importedSettings.pageZoomFactor)
                                        }
                                    }
                                }
                                attachActiveSession()
                                refreshToolbar()
                                backupPendingImportState = null
                                backupErrorMessageState = null
                                val parts = buildList {
                                    if (outcome.workspacesImported > 0) add("${outcome.workspacesImported} workspaces")
                                    if (outcome.tabsImported > 0) add("${outcome.tabsImported} tabs")
                                    if (outcome.settingsApplied) add("settings")
                                }.joinToString(", ")
                                backupStatusMessageState = "Restored ${parts.ifEmpty { "backup" }}."
                            },
                        )
                    }

                    SettingsRoute.MediaAndPlayback -> {
                        com.flowlynx.browser.settings.MediaPlaybackSettingsPage(
                            isPrivate = workspace.isPrivate,
                            prefsAvailable = prefs != null,
                            backgroundPlayEnabled = storedBackgroundPlay,
                            autoPipEnabled = storedAutoPip,
                            fullscreenOrientationMode = storedFullscreenOrientation,
                            showActiveMediaChip = storedShowActiveMediaChip,
                            onBack = { navigateBack() },
                            onBackgroundPlayChange = { checked ->
                                lifecycleScope.launch {
                                    try {
                                        prefs?.setBackgroundPlayEnabled(checked)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                    }
                                }
                            },
                            onAutoPipChange = { checked ->
                                lifecycleScope.launch {
                                    try {
                                        prefs?.setAutoPipEnabled(checked)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                    }
                                }
                            },
                            onFullscreenOrientationChange = { mode ->
                                lifecycleScope.launch {
                                    try {
                                        prefs?.setFullscreenOrientationMode(mode)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                    }
                                }
                            },
                            onShowActiveMediaChipChange = { checked ->
                                lifecycleScope.launch {
                                    try {
                                        prefs?.setShowActiveMediaChip(checked)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                    }
                                    refreshActiveMediaChip()
                                }
                            },
                        )
                    }

                    is SettingsRoute.About -> {
                        com.flowlynx.browser.settings.AboutFlowlynxSettingsPage(
                            isPrivate = workspace.isPrivate,
                            appVersion = appVersion,
                            initialWhatsNewExpanded = currentRoute.expandWhatsNew,
                            openedFromUpgradePill = currentRoute.openedFromUpgradePill,
                            showNonPlayUpdates = !isPlayStoreBuild,
                            prefsAvailable = prefs != null,
                            autoUpdateCheckEnabled = storedAutoUpdateCheck,
                            updateStatus = settingsUpdateStatusState,
                            appIconVariant = composeAppIconVariant,
                            appIconDark = composeAppIconDark,
                            onBack = { navigateBack() },
                            onOpenMediaAndPlayback = { route = SettingsRoute.MediaAndPlayback },
                            onCheckForUpdates = { triggerUpdateCheck(manual = true) },
                            onAutoUpdateCheckChange = { checked ->
                                lifecycleScope.launch {
                                    try {
                                        prefs?.setAutoUpdateCheckEnabled(checked)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                    }
                                }
                            },
                            onDownloadDirectUpdate = { tag, pkg ->
                                startDirectUpdateDownload(tag, pkg)
                            },
                            onCancelDirectUpdate = { cancelDirectUpdateDownload() },
                            onInstallReadyUpdate = { apkPath -> launchReadyUpdateInstall(apkPath) },
                            directUpdaterEnabled = com.flowlynx.browser.release.DirectUpdateBridge.isEnabledForContext(this@MainActivity),
                            notificationsEnabled = notificationsGrantedState,
                            onEnableNotifications = { requestAppNotificationsFromUser() },
                            onOpenUrl = { url ->
                                command {
                                    if (coordinator.openUrlInNewTab(url, inBackground = false, openInPrivate = false) != null) {
                                        attachActiveSession()
                                        refreshToolbar()
                                    }
                                }
                            },
                        )
                    }

                    SettingsRoute.Appearance -> {
                        var liveWorkspaceTheme by remember(workspace.id) { mutableStateOf(workspace.theme) }
                        com.flowlynx.browser.settings.AppearanceSettingsPage(
                            isPrivate = workspace.isPrivate,
                            prefsAvailable = prefs != null,
                            themeMode = composeThemeMode,
                            extraExpressiveRadii = composeExtraExpressiveRadii,
                            appIconVariant = composeAppIconVariant,
                            appIconDark = composeAppIconDark,
                            activeWorkspaceName = workspace.name,
                            activeWorkspaceIcon = workspace.emoji,
                            activeWorkspaceTheme = liveWorkspaceTheme,
                            pageZoomFactor = storedPageZoom,
                            onPageZoomChange = { nextZoom ->
                                val sanitized = AppPreferences.sanitizePageZoomFactor(nextZoom)
                                pageZoomFactorState = sanitized
                                coordinator.applyPageZoomFactor(sanitized)
                                lifecycleScope.launch {
                                    try {
                                        prefs?.setPageZoomFactor(sanitized)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                    }
                                }
                            },
                            onWorkspaceThemeChange = { nextTheme ->
                                val safe = com.flowlynx.browser.workspaces.WorkspaceTheme.sanitizeTheme(nextTheme)
                                if (!workspace.isPrivate && coordinator.workspaces.any { it.id == workspace.id }) {
                                    coordinator.renameWorkspace(workspace.id, workspace.name, workspace.emoji, safe)
                                    liveWorkspaceTheme = safe
                                    updateWorkspaceChromeTheme(safe, isPrivate = false)
                                    refreshToolbar()
                                }
                            },
                            onBack = { navigateBack() },
                            onThemeModeChange = mode@{ nextMode ->
                                val activePrefs = prefs ?: return@mode
                                val safeMode = AppPreferences.sanitizeThemeMode(nextMode)
                                val previousMode = composeThemeMode
                                composeThemeMode = safeMode
                                coordinator.cacheAppearance(safeMode, composeExtraExpressiveRadii)
                                toolbarFragment.updateAppearance(safeMode, composeExtraExpressiveRadii)
                                syncSystemBarAppearance()
                                lifecycleScope.launch {
                                    try {
                                        activePrefs.setThemeMode(safeMode)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        if (composeThemeMode == safeMode) {
                                            composeThemeMode = previousMode
                                            coordinator.cacheAppearance(previousMode, composeExtraExpressiveRadii)
                                            toolbarFragment.updateAppearance(previousMode, composeExtraExpressiveRadii)
                                            syncSystemBarAppearance()
                                        }
                                    }
                                }
                            },
                            onExtraExpressiveRadiiChange = radii@{ checked ->
                                val activePrefs = prefs ?: return@radii
                                val previousRadii = composeExtraExpressiveRadii
                                composeExtraExpressiveRadii = checked
                                coordinator.cacheAppearance(composeThemeMode, checked)
                                toolbarFragment.updateAppearance(composeThemeMode, checked)
                                lifecycleScope.launch {
                                    try {
                                        activePrefs.setExtraExpressiveRadii(checked)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        if (composeExtraExpressiveRadii == checked) {
                                            composeExtraExpressiveRadii = previousRadii
                                            coordinator.cacheAppearance(composeThemeMode, previousRadii)
                                            toolbarFragment.updateAppearance(composeThemeMode, previousRadii)
                                        }
                                    }
                                }
                            },
                            onAppIconChange = icon@{ nextVariant, nextDark ->
                                val safeVariant = com.flowlynx.browser.settings.AppIconPolicy.sanitizeVariant(nextVariant)
                                val previousVariant = composeAppIconVariant
                                val previousDark = composeAppIconDark
                                composeAppIconVariant = safeVariant
                                composeAppIconDark = nextDark
                                coordinator.cacheAppIcon(safeVariant, nextDark)
                                com.flowlynx.browser.settings.AppIconManager.stage(safeVariant, nextDark)
                                lifecycleScope.launch {
                                    try {
                                        prefs?.setAppIcon(safeVariant, nextDark)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        if (composeAppIconVariant == safeVariant && composeAppIconDark == nextDark) {
                                            composeAppIconVariant = previousVariant
                                            composeAppIconDark = previousDark
                                            coordinator.cacheAppIcon(previousVariant, previousDark)
                                        }
                                    }
                                }
                            },
                        )
                    }

                    SettingsRoute.NavigationControls -> {
                        val navWideState = com.flowlynx.browser.toolbar.ZenSidebarPolicy.resolveSettingState(
                            isWide = isWideLayout(),
                            hasHingeSensor = hasHingeSensor(),
                        )
                        com.flowlynx.browser.settings.NavigationControlsSettingsPage(
                            isPrivate = workspace.isPrivate,
                            prefsAvailable = prefs != null,
                            autoMorphBubble = autoMorph,
                            bubbleAnchored = bubbleAnchored,
                            bubbleMagneticSnap = magneticSnap,
                            bubbleScrollUpReveal = scrollUpReveal,
                            bubbleAlpha = bubbleAlpha,
                            hapticFeedbackEnabled = storedHapticFeedback,
                            sideRailSummary = sideRailSummary,
                            handleSummary = handleSummary,
                            showSidebarPosition = navWideState != com.flowlynx.browser.toolbar.ZenSidebarPolicy.WideTabSettingState.DISABLED_SLAB_PHONE,
                            onBack = { navigateBack() },
                            onAutoMorphBubbleChange = { checked ->
                                lifecycleScope.launch {
                                    try {
                                        prefs?.setAutoMorphBubble(checked)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                    }
                                }
                            },
                            onBubbleAnchoredChange = { checked ->
                                toolbarFragment.configureBubbleAnchored(checked)
                                lifecycleScope.launch {
                                    try {
                                        prefs?.setBubbleAnchored(checked)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                    }
                                }
                            },
                            onBubbleMagneticSnapChange = { checked ->
                                lifecycleScope.launch {
                                    try {
                                        prefs?.setBubbleMagneticSnap(checked)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                    }
                                }
                            },
                            onBubbleScrollUpRevealChange = { checked ->
                                toolbarFragment.configureBubbleScrollUpReveal(checked)
                                lifecycleScope.launch {
                                    try {
                                        prefs?.setBubbleScrollUpReveal(checked)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                    }
                                }
                            },
                            onBubbleAlphaChange = { alpha ->
                                val safe = AppPreferences.sanitizeBubbleAlpha(alpha)
                                toolbarFragment.configureBubbleAlpha(safe)
                                lifecycleScope.launch {
                                    try {
                                        prefs?.setBubbleAlpha(safe)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                    }
                                }
                            },
                            onHapticFeedbackChange = { checked ->
                                com.flowlynx.browser.input.FlowlynxHaptics.enabled = checked
                                lifecycleScope.launch {
                                    try {
                                        prefs?.setHapticFeedbackEnabled(checked)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                    }
                                }
                            },
                            onOpenSideRailPosition = { if (prefs != null) route = SettingsRoute.SideRailPosition },
                            onOpenHandlePosition = { if (prefs != null) route = SettingsRoute.HandlePosition },
                        )
                    }

                    SettingsRoute.SearchAndLinks -> {
                        com.flowlynx.browser.settings.SearchLinksSettingsPage(
                            isPrivate = workspace.isPrivate,
                            prefsAvailable = prefs != null,
                            searchProviderSummary = providerSummary,
                            desktopSiteSummary = desktopSummary,
                            externalRoutingSummary = routingSummary,
                            inboxWorkspaceSummary = inboxSummary,
                            isDefaultBrowser = isDefaultBrowserState,
                            onSetDefaultBrowser = { requestDefaultBrowserRole() },
                            onBack = { navigateBack() },
                            onOpenSearchSettings = { if (prefs != null) route = SettingsRoute.SearchProvider },
                            onOpenDesktopSettings = { if (prefs != null) route = SettingsRoute.DesktopSite },
                            onOpenRoutingMode = { if (prefs != null) route = SettingsRoute.ExternalRouting },
                            onOpenInboxPicker = { if (prefs != null) route = SettingsRoute.InboxWorkspace },
                        )
                    }

                    SettingsRoute.TabsAndWorkspaces -> {
                        com.flowlynx.browser.settings.TabsWorkspacesSettingsPage(
                            isPrivate = workspace.isPrivate,
                            prefsAvailable = prefs != null,
                            workspaceName = workspace.name,
                            wideTabLayoutMode = wideTabLayoutMode,
                            wideTabSettingState = com.flowlynx.browser.toolbar.ZenSidebarPolicy.resolveSettingState(
                                isWide = isWideLayout(),
                                hasHingeSensor = hasHingeSensor(),
                            ),
                            residentPoolSummary = poolSummary,
                            onBack = { navigateBack() },
                            onOpenWorkspaces = {
                                replaceSheet {
                                    openWorkspaceManager(
                                        create = false,
                                        returnToOverview = false,
                                        returnToSettings = true,
                                        returnSettingsRoute = SettingsRoute.TabsAndWorkspaces,
                                    )
                                }
                            },
                            onWideTabLayoutModeChange = { nextMode ->
                                val sanitized = AppPreferences.sanitizeWideTabLayoutMode(nextMode)
                                wideTabLayoutMode = sanitized
                                if (sanitized != AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR) {
                                    zenSidebarOpen = false
                                    zenSidebarUrlExpanded = false
                                }
                                applyAdaptiveLayout()
                                lifecycleScope.launch {
                                    try {
                                        prefs?.setWideTabLayoutMode(sanitized)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                    }
                                }
                            },
                            onOpenPoolSettings = { if (prefs != null) route = SettingsRoute.ResidentPool },
                        )
                    }

                    SettingsRoute.SideRailPosition -> {
                        val options = listOf(
                            AppPreferences.SIDE_RAIL_LEFT to getString(R.string.side_rail_position_left),
                            AppPreferences.SIDE_RAIL_RIGHT to getString(R.string.side_rail_position_right),
                        )
                        val current = NavigationDockConfig.resolveSideRailPosition(storedSideRail, isRtlLayout())
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            ExpressivePanelHeader(
                                title = getString(R.string.overflow_sidebar_position),
                                subtitle = "Wide-screen navigation rail edge",
                                isPrivate = workspace.isPrivate,
                                onBack = { navigateBack() },
                                backContentDescription = "Back to Settings",
                            )
                            ExpressiveChoiceList(
                                options = options,
                                selected = current,
                                onSelect = { next ->
                                    storedSideRail = next
                                    navigateBack()
                                    lifecycleScope.launch {
                                        try {
                                            prefs?.setSideRailPosition(next)
                                        } catch (e: kotlinx.coroutines.CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                        }
                                    }
                                },
                            )
                        }
                    }

                    SettingsRoute.HandlePosition -> {
                        var draftSide by remember(storedHandle) { mutableStateOf(storedHandle.first) }
                        var draftHeight by remember(storedHandle) { mutableFloatStateOf(storedHandle.second) }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            ExpressivePanelHeader(
                                title = getString(R.string.handle_position_title),
                                subtitle = "Adjust where the collapsed expand bubble rests",
                                isPrivate = workspace.isPrivate,
                                onBack = { navigateBack() },
                                backContentDescription = "Back to Settings",
                            )
                            HandlePositionSettingsContent(
                                side = draftSide,
                                heightFraction = draftHeight,
                                onSideChange = { draftSide = it },
                                onHeightChange = { draftHeight = it },
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End),
                            ) {
                                TextButton(
                                    onClick = { navigateBack() },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text(getString(android.R.string.cancel))
                                }
                                Button(
                                    onClick = {
                                        toolbarFragment.applyHandlePosition(draftSide, draftHeight)
                                        navigateBack()
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Save")
                                }
                            }
                        }
                    }

                    SettingsRoute.SearchProvider -> {
                        var pending by remember(storedSearchTemplate) {
                            mutableStateOf(AppPreferences.resolveSearchTemplate(storedSearchTemplate))
                        }
                        var searchValid by remember(storedSearchTemplate) { mutableStateOf(true) }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            ExpressivePanelHeader(
                                title = "Search provider",
                                subtitle = "Default engine for address-bar searches",
                                isPrivate = workspace.isPrivate,
                                onBack = { navigateBack() },
                                backContentDescription = "Back to Settings",
                            )
                            SearchSettingsRow(
                                initialTemplate = storedSearchTemplate,
                                onPendingChange = { pending = it },
                                isPrivate = workspace.isPrivate,
                                onValidityChange = { searchValid = it },
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End),
                            ) {
                                TextButton(
                                    onClick = { navigateBack() },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text(getString(android.R.string.cancel))
                                }
                                Button(
                                    onClick = {
                                        val toSave = pending
                                        navigateBack()
                                        lifecycleScope.launch {
                                            try {
                                                prefs?.setDefaultSearchEngineUrl(toSave)
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Exception) {
                                            }
                                        }
                                    },
                                    enabled = searchValid,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Save")
                                }
                            }
                        }
                    }

                    SettingsRoute.DesktopSite -> {
                        val openedTab = coordinator.activeTabOrNull()
                        val openedTabId = openedTab?.id
                        var tabMode by remember(openedTabId, activeTabDesktop) { mutableStateOf(activeTabDesktop) }
                        var defaultMode by remember(storedDesktopDefault) { mutableStateOf(storedDesktopDefault) }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            ExpressivePanelHeader(
                                title = "Desktop site",
                                subtitle = "Control desktop user-agent per tab and globally",
                                isPrivate = workspace.isPrivate,
                                onBack = { navigateBack() },
                                backContentDescription = "Back to Settings",
                            )
                            DesktopSettingsRow(
                                tabDesktopSite = tabMode,
                                onTabDesktopSiteChange = { tabMode = it },
                                desktopDefault = defaultMode,
                                onDesktopDefaultChange = { defaultMode = it },
                                tabAvailable = openedTab != null,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End),
                            ) {
                                TextButton(
                                    onClick = { navigateBack() },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text(getString(android.R.string.cancel))
                                }
                                Button(
                                    onClick = {
                                        val toSaveDefault = defaultMode
                                        val toApplyTab = tabMode
                                        lifecycleScope.launch {
                                            try {
                                                prefs?.setDesktopSiteDefault(toSaveDefault)
                                                coordinator.updateDesktopSiteDefaultCache(toSaveDefault)
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Exception) {
                                            }
                                        }
                                        if (openedTabId != null) {
                                            val applied = runCatching {
                                                coordinator.setTabDesktopSiteById(openedTabId, toApplyTab)
                                            }.getOrDefault(false)
                                            if (applied) {
                                                activeTabDesktop = toApplyTab
                                                val foreground = runCatching { coordinator.activeTabOrNull() }.getOrNull()
                                                if (foreground?.id == openedTabId) attachActiveSession()
                                                refreshToolbar()
                                            }
                                        }
                                        navigateBack()
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Save")
                                }
                            }
                        }
                    }

                    SettingsRoute.ExternalRouting -> {
                        val sanitized = AppPreferences.sanitizeExternalRouting(storedRouting)
                        val options = listOf(
                            AppPreferences.ROUTING_ACTIVE_WORKSPACE to getString(R.string.external_routing_active),
                            AppPreferences.ROUTING_DEFAULT_INBOX to getString(R.string.external_routing_inbox),
                            AppPreferences.ROUTING_PROMPT to getString(R.string.external_routing_prompt),
                        )
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            ExpressivePanelHeader(
                                title = getString(R.string.external_routing_title),
                                subtitle = "Where links opened from other apps land",
                                isPrivate = workspace.isPrivate,
                                onBack = { navigateBack() },
                                backContentDescription = "Back to Settings",
                            )
                            ExpressiveChoiceList(
                                options = options,
                                selected = sanitized,
                                onSelect = { next ->
                                    navigateBack()
                                    lifecycleScope.launch {
                                        try {
                                            prefs?.setExternalIntentRouting(next)
                                        } catch (e: kotlinx.coroutines.CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                        }
                                    }
                                },
                            )
                        }
                    }

                    SettingsRoute.InboxWorkspace -> {
                        val standards = coordinator.workspaces.filterNot { it.isPrivate }
                        val noneLabel = getString(R.string.external_inbox_none)
                        val options = buildList<Pair<String?, String>> {
                            add(null to noneLabel)
                            for (ws in standards) {
                                val name = ws.name.ifEmpty { getString(R.string.desc_workspace) }
                                add(ws.id.toString() to name)
                            }
                        }
                        val selectedId = if (options.any { it.first == storedInboxId }) storedInboxId else null
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            ExpressivePanelHeader(
                                title = getString(R.string.external_inbox_title),
                                subtitle = "Standard workspace for incoming external links",
                                isPrivate = workspace.isPrivate,
                                onBack = { navigateBack() },
                                backContentDescription = "Back to Settings",
                            )
                            ExpressiveChoiceList(
                                options = options,
                                selected = selectedId,
                                onSelect = { next ->
                                    navigateBack()
                                    lifecycleScope.launch {
                                        try {
                                            prefs?.setDefaultInboxWorkspaceId(next, isPrivate = false)
                                        } catch (e: kotlinx.coroutines.CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                        }
                                    }
                                },
                            )
                        }
                    }

                    SettingsRoute.ResidentPool -> {
                        var current by remember(storedPool) { mutableIntStateOf(storedPool) }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            ExpressivePanelHeader(
                                title = "Active tabs in memory",
                                subtitle = "Unlimited tabs can stay open; this sets how many remain awake in RAM",
                                isPrivate = workspace.isPrivate,
                                onBack = { navigateBack() },
                                backContentDescription = "Back to Settings",
                            )
                            PoolSettingsRow(
                                storedOverride = current,
                                deviceTier = coordinator.deviceTier,
                                pressureLatched = coordinator.pressureLatched,
                                onOverrideChange = { next ->
                                    current = next
                                    lifecycleScope.launch {
                                        try {
                                            prefs?.setMaxActiveSessions(next)
                                        } catch (e: kotlinx.coroutines.CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                        }
                                    }
                                },
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                FilledTonalButton(
                                    onClick = { navigateBack() },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Done")
                                }
                            }
                        }
                    }

                    SettingsRoute.ClearBrowsingData -> {
                        var selected by remember { mutableStateOf<Set<BrowsingDataPurge.Category>>(emptySet()) }
                        var scope by remember { mutableStateOf(BrowsingDataPurge.Scope.ACTIVE_WORKSPACE) }
                        var closeOpenTabs by remember { mutableStateOf(false) }
                        val capability by coordinator.purgeCapability.collectAsState()
                        val supported = BrowsingDataPurge.isSelectionCommittable(
                            BrowsingDataPurge.Selection(selected, scope, closeOpenTabs),
                            capability.privateWorkspaceOpen,
                            capability.privateGlobalVerified,
                        )
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            ExpressivePanelHeader(
                                title = getString(R.string.clear_browsing_data_title),
                                isPrivate = workspace.isPrivate,
                                onBack = { navigateBack() },
                                backContentDescription = "Back to Settings",
                            )
                            ClearBrowsingDataRow(
                                selected = selected,
                                scope = scope,
                                activeWorkspaceName = workspace.name,
                                onSelectionChange = { categories, nextScope ->
                                    selected = categories
                                    scope = nextScope
                                },
                                capability = capability,
                                closeOpenTabs = closeOpenTabs,
                                onCloseOpenTabsChange = { closeOpenTabs = it },
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End),
                            ) {
                                TextButton(
                                    onClick = { navigateBack() },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text(getString(android.R.string.cancel))
                                }
                                Button(
                                    onClick = {
                                        route = SettingsRoute.ClearBrowsingDataConfirm(selected, scope, closeOpenTabs)
                                    },
                                    enabled = supported,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text(getString(R.string.clear_browsing_data_continue))
                                }
                            }
                        }
                    }

                    is SettingsRoute.ClearBrowsingDataConfirm -> {
                        val effects = BrowsingDataPurge.confirmationEffects(
                            BrowsingDataPurge.Selection(currentRoute.categories, currentRoute.scope, currentRoute.closeOpenTabs),
                            workspace.name,
                        )
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            ExpressivePanelHeader(
                                title = getString(R.string.clear_browsing_data_confirm_title),
                                isPrivate = workspace.isPrivate,
                                onBack = { navigateBack() },
                                backContentDescription = "Back to Clear Browsing Data",
                            )
                            ExpressiveTonalCard(cornerRadius = 22.dp) {
                                Text(
                                    text = effects.joinToString(separator = "\n• ", prefix = "• "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End),
                            ) {
                                TextButton(
                                    onClick = { navigateBack() },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text(getString(android.R.string.cancel))
                                }
                                ExpressiveDestructivePill(
                                    label = getString(R.string.clear_browsing_data_clear),
                                    onClick = {
                                        val operation = runCatching {
                                            coordinator.confirmBrowsingDataPurge(
                                                currentRoute.categories,
                                                currentRoute.scope,
                                                currentRoute.closeOpenTabs,
                                            )
                                        }.getOrNull() ?: return@ExpressiveDestructivePill
                                        sheet.dismissNow()
                                        runBrowsingDataPurge(operation)
                                    },
                                )
                            }
                        }
                    }
                }
                }
            }
            }
        }
        showSingleSheet(sheet, "BrowserSurfaceSheet", navigationToken = token)
    }

    /** Spec 3.5 routing-mode picker: Active / Inbox / Prompt, sanitized on write. */
    private fun showRoutingModePicker() {
        supersedeSheetRequests()
        val prefs = coordinator.appPreferences
        if (prefs == null) {
            Toast.makeText(this, "Settings unavailable right now.", Toast.LENGTH_SHORT).show()
            return
        }
        val workspace = coordinator.activeWorkspace()
        lifecycleScope.launch {
            val stored = try {
                prefs.externalIntentRouting.first()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                AppPreferences.DEFAULT_EXTERNAL_INTENT_ROUTING
            }
            if (isFinishing || isDestroyed) return@launch
            val sanitized = AppPreferences.sanitizeExternalRouting(stored)
            val options = listOf(
                AppPreferences.ROUTING_ACTIVE_WORKSPACE to getString(R.string.external_routing_active),
                AppPreferences.ROUTING_DEFAULT_INBOX to getString(R.string.external_routing_inbox),
                AppPreferences.ROUTING_PROMPT to getString(R.string.external_routing_prompt),
            )
            lateinit var sheet: BrowserSurfaceSheet
            sheet = createSurfaceSheet(
                theme = workspace.theme,
                isPrivate = workspace.isPrivate,
                onDismissed = { focusHistoryInvoker() },
                fullHeight = false,
            ) {
                ExpressivePanelEntry(Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ExpressivePanelHeader(
                            title = getString(R.string.external_routing_title),
                            isPrivate = workspace.isPrivate,
                            onBack = { sheet.dismiss() },
                        )
                        ExpressiveChoiceList(
                            options = options,
                            selected = sanitized,
                            onSelect = { next ->
                                sheet.dismiss()
                                lifecycleScope.launch {
                                    try {
                                        prefs.setExternalIntentRouting(next)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                    }
                                }
                            },
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(
                                onClick = { sheet.dismiss() },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(getString(android.R.string.cancel))
                            }
                        }
                    }
                }
            }
            showSingleSheet(sheet, "BrowserSurfaceSheet")
        }
    }

    /**
     * Spec 3.5 Inbox designation picker: standard workspaces only plus a
     * clear entry. Private IDs never persist (standard-only list with the
     * guarded writer).
     */
    private fun showInboxPicker() {
        supersedeSheetRequests()
        val prefs = coordinator.appPreferences
        if (prefs == null) {
            Toast.makeText(this, "Settings unavailable right now.", Toast.LENGTH_SHORT).show()
            return
        }
        val workspace = coordinator.activeWorkspace()
        lifecycleScope.launch {
            val standards = try {
                coordinator.workspaces.filterNot { it.isPrivate }
            } catch (_: Exception) {
                emptyList()
            }
            val current = try {
                prefs.defaultInboxWorkspaceId.first()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (isFinishing || isDestroyed) return@launch
            val noneLabel = try {
                getString(R.string.external_inbox_none)
            } catch (_: Exception) {
                "No Inbox"
            }
            val options = buildList<Pair<String?, String>> {
                add(null to noneLabel)
                for (ws in standards) {
                    val emoji = ws.emoji.ifEmpty { "•" }
                    val name = ws.name.ifEmpty { getString(R.string.desc_workspace) }
                    add(ws.id.toString() to "$emoji $name")
                }
            }
            val selectedId = if (options.any { it.first == current }) current else null
            lateinit var sheet: BrowserSurfaceSheet
            sheet = createSurfaceSheet(
                theme = workspace.theme,
                isPrivate = workspace.isPrivate,
                onDismissed = { focusHistoryInvoker() },
                fullHeight = false,
            ) {
                ExpressivePanelEntry(Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ExpressivePanelHeader(
                            title = getString(R.string.external_inbox_title),
                            isPrivate = workspace.isPrivate,
                            onBack = { sheet.dismiss() },
                        )
                        ExpressiveChoiceList(
                            options = options,
                            selected = selectedId,
                            onSelect = { next ->
                                sheet.dismiss()
                                lifecycleScope.launch {
                                    // Standard-only by construction; guarded writer keeps
                                    // private IDs out even if the list ever drifts.
                                    try {
                                        prefs.setDefaultInboxWorkspaceId(next, isPrivate = false)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                    }
                                }
                            },
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(
                                onClick = { sheet.dismiss() },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(getString(android.R.string.cancel))
                            }
                        }
                    }
                }
            }
            showSingleSheet(sheet, "BrowserSurfaceSheet")
        }
    }

    /**
     * Global LEFT/RIGHT sidebar anchor (wide viewports) in a tonal Compose sheet.
     * Persists via [AppPreferences.setSideRailPosition]; absent value keeps the
     * leading-edge default.
     */
    private fun showSideRailPositionPicker() {
        supersedeSheetRequests()
        val prefs = coordinator.appPreferences
        if (prefs == null) {
            Toast.makeText(this, "Settings unavailable right now.", Toast.LENGTH_SHORT).show()
            return
        }
        val workspace = coordinator.activeWorkspace()
        val options = listOf(
            AppPreferences.SIDE_RAIL_LEFT to getString(R.string.side_rail_position_left),
            AppPreferences.SIDE_RAIL_RIGHT to getString(R.string.side_rail_position_right),
        )
        val current = NavigationDockConfig.resolveSideRailPosition(storedSideRail, isRtlLayout())
        lateinit var sheet: BrowserSurfaceSheet
        sheet = createSurfaceSheet(
            theme = workspace.theme,
            isPrivate = workspace.isPrivate,
            onDismissed = { focusHistoryInvoker() },
            fullHeight = false,
        ) {
            ExpressivePanelEntry(Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ExpressivePanelHeader(
                        title = getString(R.string.overflow_sidebar_position),
                        isPrivate = workspace.isPrivate,
                        onBack = { sheet.dismiss() },
                    )
                    ExpressiveChoiceList(
                        options = options,
                        selected = current,
                        onSelect = { next ->
                            sheet.dismiss()
                            lifecycleScope.launch {
                                try {
                                    prefs.setSideRailPosition(next)
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                }
                            }
                        },
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(
                            onClick = { sheet.dismiss() },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(getString(android.R.string.cancel))
                        }
                    }
                }
            }
        }
        showSingleSheet(sheet, "BrowserSurfaceSheet")
    }

    /** Move picker for the active tab (single-surface, source unchanged until confirm). */
    private fun showMoveForActiveTab() {
        val workspace = try {
            coordinator.activeWorkspace()
        } catch (_: Exception) {
            return
        }
        val tab = try {
            workspace.activeTabOrNull()
        } catch (_: Exception) {
            null
        } ?: return
        showMovePicker(listOf(tab.id), moveLabelFor(tab))
    }

    /** Domain-only source label; titles can carry queries/PII, so never use them. */
    private fun moveLabelFor(tab: com.flowlynx.browser.tabs.Tab): String {
        val safe = com.flowlynx.browser.storage.SafeNavigationUrl.produce(tab.currentUrl)
            ?: com.flowlynx.browser.storage.SafeNavigationUrl.revalidate(
                tab.recoveryFallbackUrl.ifEmpty { null },
            )
        val domain = com.flowlynx.browser.storage.SafeNavigationUrl.domainLabel(safe)
        return domain.ifEmpty { "New Tab" }
    }

    /**
     * Single-surface Move destination picker with the account/reset notice
     * and Cancel/Move in the same sheet. Batch ids serialize per tab with a
     * count-only summary (no browsing data).
     */
    private fun showMovePicker(sourceTabIds: List<java.util.UUID>, sourceLabel: String) {
        val firstId = sourceTabIds.firstOrNull() ?: return
        // Resolve the true owner workspace of the first tab, not the active
        // workspace: cross-workspace entries must keep their own privacy class.
        val ownerWorkspace = coordinator.workspaces
            .firstOrNull { ws -> ws.tabs.any { it.id == firstId } }
            ?: try {
                coordinator.activeWorkspace()
            } catch (_: Exception) {
                return
            }
        val sourceTab = ownerWorkspace.tabs.firstOrNull { it.id == firstId } ?: return
        val sourceIsPrivate = sourceTab.isPrivate || ownerWorkspace.isPrivate
        val rows = com.flowlynx.browser.workspaces.MoveDestinationSheet.rowsFor(
            workspaces = coordinator.workspaces,
            sourceWorkspaceId = ownerWorkspace.id.toString(),
            sourceIsPrivate = sourceIsPrivate,
            sourceUrl = sourceTab.currentUrl,
        )
        lateinit var sheet: com.flowlynx.browser.workspaces.MoveDestinationSheet
        fun currentPicker(): Boolean = browserActionsReady() && !savingTransientState &&
            !supportFragmentManager.isStateSaved && !isFinishing && !isDestroyed &&
            lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) &&
            visibleSheet() === sheet && sheet.isAdded && !sheet.isRemoving && sheet.dialog?.isShowing == true
        sheet = com.flowlynx.browser.workspaces.MoveDestinationSheet(
            sourceLabel = sourceLabel,
            destinations = rows,
            isCurrentOwner = ::currentPicker,
            onConfirm = { destId ->
                if (!currentPicker()) return@MoveDestinationSheet
                val destUuid = try {
                    java.util.UUID.fromString(destId)
                } catch (_: Exception) {
                    null
                } ?: return@MoveDestinationSheet
                // Confirm-time revalidation: source may have navigated or been
                // retired while the picker was open; never commit stale state.
                val liveOwner = coordinator.workspaces
                    .firstOrNull { ws -> ws.tabs.any { it.id == firstId } }
                    ?: return@MoveDestinationSheet
                val liveTab = liveOwner.tabs.firstOrNull { it.id == firstId }
                    ?: return@MoveDestinationSheet
                val dest = coordinator.workspaces.firstOrNull { it.id == destUuid }
                    ?: return@MoveDestinationSheet
                val safe = com.flowlynx.browser.storage.SafeNavigationUrl
                    .produce(liveTab.currentUrl)
                val blockReason = com.flowlynx.browser.workspaces.WorkspaceManager.moveBlockReason(
                    sameWorkspace = liveOwner.id == dest.id,
                    sourceIsPrivate = liveTab.isPrivate || liveOwner.isPrivate,
                    destIsPrivate = dest.isPrivate,
                    hasSafeUrl = safe != null,
                )
                if (blockReason != null) {
                    try {
                        Toast.makeText(this, blockReason, Toast.LENGTH_SHORT).show()
                    } catch (_: Exception) {
                    }
                    return@MoveDestinationSheet
                }
                lifecycleScope.launch {
                    if (!currentPicker()) return@launch
                    val outcome = try {
                        coordinator.moveTabsToWorkspace(sourceTabIds, destUuid)
                    } catch (_: Exception) {
                        FlowlynxApp.MoveOutcome(0, sourceTabIds.size)
                    }
                    if (!coordinator.ownsUi(this@MainActivity) || isFinishing || isDestroyed ||
                        !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return@launch
                    attachActiveSession()
                    refreshToolbar()
                    val summary = com.flowlynx.browser.workspaces.WorkspaceManager
                        .batchMoveSummary(outcome.succeeded, outcome.failed)
                    try {
                        Toast.makeText(this@MainActivity, summary, Toast.LENGTH_SHORT).show()
                    } catch (_: Exception) {
                    }
                }
            },
        )
        showSingleSheet(sheet, "MoveDestinationSheet")
    }

    /** Overflow menu entry: downward-only resident-pool override (UX-DR25). */
    private fun showPoolSettings() {
        supersedeSheetRequests()
        if (poolDialogShown) return
        val app = coordinator
        val prefs = app.appPreferences
        if (prefs == null) {
            Toast.makeText(this, "Settings unavailable right now.", Toast.LENGTH_SHORT).show()
            return
        }
        val workspace = coordinator.activeWorkspace()
        poolDialogShown = true
        lifecycleScope.launch {
            val stored = try {
                prefs.maxActiveSessions.first()
            } catch (e: kotlinx.coroutines.CancellationException) {
                poolDialogShown = false
                throw e
            } catch (_: Exception) {
                AppPreferences.DEFAULT_MAX_ACTIVE_SESSIONS
            }
            if (isFinishing || isDestroyed) {
                poolDialogShown = false
                return@launch
            }
            val tier = app.deviceTier
            val latched = app.pressureLatched
            lateinit var sheet: BrowserSurfaceSheet
            sheet = createSurfaceSheet(
                theme = workspace.theme,
                isPrivate = workspace.isPrivate,
                onDismissed = {
                    poolDialogShown = false
                    focusHistoryInvoker()
                },
                fullHeight = false,
            ) {
                var current by remember(stored) { mutableIntStateOf(stored) }
                ExpressivePanelEntry(Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ExpressivePanelHeader(
                            title = "Active tabs in memory",
                            isPrivate = workspace.isPrivate,
                            onBack = { sheet.dismiss() },
                        )
                        PoolSettingsRow(
                            storedOverride = current,
                            deviceTier = tier,
                            pressureLatched = latched,
                            onOverrideChange = { next ->
                                current = next
                                lifecycleScope.launch {
                                    try {
                                        prefs.setMaxActiveSessions(next)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                    }
                                }
                            },
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            FilledTonalButton(
                                onClick = { sheet.dismiss() },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Done")
                            }
                        }
                    }
                }
            }
            showSingleSheet(
                sheet,
                "BrowserSurfaceSheet",
                onAbandoned = { poolDialogShown = false },
            )
        }
    }

    /**
     * Spec 6.1 search-provider sheet: DuckDuckGo (default), Startpage,
     * Google, SearXNG endpoint, or one custom template. Writes happen only on
     * Save through the guarded [AppPreferences.setDefaultSearchEngineUrl];
     * invalid input shows an inline error and never persists, and Cancel
     * preserves the prior valid choice. Raw queries never pass through here.
     */
    private fun showSearchSettings() {
        supersedeSheetRequests()
        if (searchDialogShown) return
        val prefs = coordinator.appPreferences
        if (prefs == null) {
            Toast.makeText(this, "Settings unavailable right now.", Toast.LENGTH_SHORT).show()
            return
        }
        val workspace = coordinator.activeWorkspace()
        searchDialogShown = true
        lifecycleScope.launch {
            val stored = try {
                prefs.defaultSearchEngineUrl.first()
            } catch (e: kotlinx.coroutines.CancellationException) {
                searchDialogShown = false
                throw e
            } catch (_: Exception) {
                AppPreferences.DEFAULT_SEARCH_ENGINE_URL_VALUE
            }
            if (isFinishing || isDestroyed) {
                searchDialogShown = false
                return@launch
            }
            lateinit var sheet: BrowserSurfaceSheet
            sheet = createSurfaceSheet(
                theme = workspace.theme,
                isPrivate = workspace.isPrivate,
                onDismissed = {
                    searchDialogShown = false
                    focusHistoryInvoker()
                },
                fullHeight = false,
            ) {
                var pending by remember(stored) { mutableStateOf(AppPreferences.resolveSearchTemplate(stored)) }
                var searchValid by remember(stored) { mutableStateOf(true) }
                ExpressivePanelEntry(Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ExpressivePanelHeader(
                            title = "Search provider",
                            isPrivate = workspace.isPrivate,
                            onBack = { sheet.dismiss() },
                        )
                        SearchSettingsRow(
                            initialTemplate = stored,
                            onPendingChange = { pending = it },
                            isPrivate = workspace.isPrivate,
                            onValidityChange = { searchValid = it },
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End),
                        ) {
                            TextButton(
                                onClick = { sheet.dismiss() },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(getString(android.R.string.cancel))
                            }
                            Button(
                                onClick = {
                                    val toSave = pending
                                    sheet.dismiss()
                                    lifecycleScope.launch {
                                        try {
                                            prefs.setDefaultSearchEngineUrl(toSave)
                                        } catch (e: kotlinx.coroutines.CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                        }
                                    }
                                },
                                enabled = searchValid,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Save")
                            }
                        }
                    }
                }
            }
            showSingleSheet(
                sheet,
                "BrowserSurfaceSheet",
                onAbandoned = { searchDialogShown = false },
            )
        }
    }

    /**
     * Spec 6.2 Desktop Site sheet: per-tab toggle (checked reflects the
     * active tab's actual mode) plus the global default for new tabs.
     * Both values stay pending until Save; Cancel preserves prior state.
     * Save writes the default via [AppPreferences.setDesktopSiteDefault] and
     * applies a changed per-tab mode (session rebuild + reload), then
     * rebinds the view to the rebuilt session.
     */
    private fun showDesktopSettings() {
        supersedeSheetRequests()
        if (desktopDialogShown) return
        val prefs = coordinator.appPreferences
        if (prefs == null) {
            Toast.makeText(this, "Settings unavailable right now.", Toast.LENGTH_SHORT).show()
            return
        }
        val workspace = coordinator.activeWorkspace()
        desktopDialogShown = true
        lifecycleScope.launch {
            val stored = try {
                prefs.desktopSiteDefault.first()
            } catch (e: kotlinx.coroutines.CancellationException) {
                desktopDialogShown = false
                throw e
            } catch (_: Exception) {
                AppPreferences.DEFAULT_DESKTOP_SITE
            }
            val openedTab = try {
                coordinator.activeTabOrNull()
            } catch (_: Exception) {
                null
            }
            if (isFinishing || isDestroyed) {
                desktopDialogShown = false
                return@launch
            }
            val openedTabId = openedTab?.id
            val initialTabMode = openedTab?.desktopSite == true
            lateinit var sheet: BrowserSurfaceSheet
            sheet = createSurfaceSheet(
                theme = workspace.theme,
                isPrivate = workspace.isPrivate,
                onDismissed = {
                    desktopDialogShown = false
                    focusHistoryInvoker()
                },
                fullHeight = false,
            ) {
                var tabMode by remember(openedTabId, initialTabMode) { mutableStateOf(initialTabMode) }
                var defaultMode by remember(stored) { mutableStateOf(stored) }
                ExpressivePanelEntry(Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ExpressivePanelHeader(
                            title = "Desktop site",
                            isPrivate = workspace.isPrivate,
                            onBack = { sheet.dismiss() },
                        )
                        DesktopSettingsRow(
                            tabDesktopSite = tabMode,
                            onTabDesktopSiteChange = { tabMode = it },
                            desktopDefault = defaultMode,
                            onDesktopDefaultChange = { defaultMode = it },
                            tabAvailable = openedTab != null,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End),
                        ) {
                            TextButton(
                                onClick = { sheet.dismiss() },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(getString(android.R.string.cancel))
                            }
                            Button(
                                onClick = {
                                    val toSaveDefault = defaultMode
                                    val toApplyTab = tabMode
                                    sheet.dismiss()
                                    lifecycleScope.launch {
                                        // Spec 6.2: refresh the volatile default cache on a
                                        // confirmed write so sessions built right after Save
                                        // see it without waiting for the collector round-trip.
                                        try {
                                            prefs.setDesktopSiteDefault(toSaveDefault)
                                            coordinator.updateDesktopSiteDefaultCache(toSaveDefault)
                                        } catch (e: kotlinx.coroutines.CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                        }
                                    }
                                    val targetId = openedTabId
                                    if (targetId != null) {
                                        val applied = runCatching {
                                            coordinator.setTabDesktopSiteById(targetId, toApplyTab)
                                        }.getOrDefault(false)
                                        if (applied) {
                                            val foreground = try {
                                                coordinator.activeTabOrNull()
                                            } catch (_: Exception) {
                                                null
                                            }
                                            if (foreground?.id == targetId) attachActiveSession()
                                            refreshToolbar()
                                        }
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Save")
                            }
                        }
                    }
                }
            }
            showSingleSheet(
                sheet,
                "BrowserSurfaceSheet",
                onAbandoned = { desktopDialogShown = false },
            )
        }
    }

    /**
     * Spec 6.4 Clear Browsing Data selection sheet: category checkboxes
     * plus Active/All scope with a live effects preview. The selection stays
     * pending until Continue; Cancel writes nothing and preserves prior
     * state. Continue opens the effects confirmation (never stacked: this
     * sheet dismisses first via [showSingleSheet]).
     */
    private fun showClearBrowsingDataSettings() {
        supersedeSheetRequests()
        if (clearBrowsingDataDialogShown) return
        clearBrowsingDataDialogShown = true
        coordinator.notifyToolbarState()
        val workspace = try {
            coordinator.activeWorkspace()
        } catch (_: Exception) {
            null
        }
        val activeName = workspace?.name
        lateinit var sheet: BrowserSurfaceSheet
        sheet = createSurfaceSheet(
            theme = workspace?.theme ?: com.flowlynx.browser.workspaces.WorkspaceTheme.THEME_SYSTEM,
            isPrivate = workspace?.isPrivate == true,
            onDismissed = {
                clearBrowsingDataDialogShown = false
                focusHistoryInvoker()
            },
            fullHeight = false,
        ) {
            var selected by remember { mutableStateOf<Set<BrowsingDataPurge.Category>>(emptySet()) }
            var scope by remember { mutableStateOf(BrowsingDataPurge.Scope.ACTIVE_WORKSPACE) }
            val capability by coordinator.purgeCapability.collectAsState()
            val supported = BrowsingDataPurge.isSelectionCommittable(
                BrowsingDataPurge.Selection(selected, scope),
                capability.privateWorkspaceOpen,
                capability.privateGlobalVerified,
            )
            ExpressivePanelEntry(Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ExpressivePanelHeader(
                        title = getString(R.string.clear_browsing_data_title),
                        isPrivate = workspace?.isPrivate == true,
                        onBack = { sheet.dismiss() },
                    )
                    ClearBrowsingDataRow(
                        selected = selected,
                        scope = scope,
                        activeWorkspaceName = activeName,
                        onSelectionChange = { categories, nextScope ->
                            selected = categories
                            scope = nextScope
                        },
                        capability = capability,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End),
                    ) {
                        TextButton(
                            onClick = { sheet.dismiss() },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(getString(android.R.string.cancel))
                        }
                        Button(
                            onClick = {
                                val nextCategories = selected
                                val nextScope = scope
                                sheet.dismissNow()
                                showClearBrowsingDataConfirm(nextCategories, nextScope)
                            },
                            enabled = supported,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(getString(R.string.clear_browsing_data_continue))
                        }
                    }
                }
            }
        }
        showSingleSheet(
            sheet,
            "BrowserSurfaceSheet",
            onAbandoned = { clearBrowsingDataDialogShown = false },
        )
    }

    /**
     * Spec 6.4 purge confirmation: lists the chosen effects for the pending
     * selection. Confirm runs the fenced coordinator purge; Cancel changes
     * nothing. Failures offer retry and never claim completion.
     */
    private fun showClearBrowsingDataConfirm(
        categories: Set<BrowsingDataPurge.Category>,
        scope: BrowsingDataPurge.Scope,
    ) {
        if (categories.isEmpty()) return
        if (isFinishing || isDestroyed) return
        val operation = try { coordinator.confirmBrowsingDataPurge(categories, scope) } catch (_: Exception) { return }
        val activeName = (operation.target as? BrowsingDataPurge.Target.Workspace)?.let { target ->
            coordinator.workspaces.firstOrNull { it.id == target.id }?.name
        }
        val workspace = try {
            coordinator.activeWorkspace()
        } catch (_: Exception) {
            null
        }
        val effects = BrowsingDataPurge.confirmationEffects(
            BrowsingDataPurge.Selection(categories, scope),
            activeName,
        )
        lateinit var sheet: BrowserSurfaceSheet
        sheet = createSurfaceSheet(
            theme = workspace?.theme ?: com.flowlynx.browser.workspaces.WorkspaceTheme.THEME_SYSTEM,
            isPrivate = workspace?.isPrivate == true,
            onDismissed = { focusHistoryInvoker() },
            fullHeight = false,
        ) {
            ExpressivePanelEntry(Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ExpressivePanelHeader(
                        title = getString(R.string.clear_browsing_data_confirm_title),
                        isPrivate = workspace?.isPrivate == true,
                        onBack = { sheet.dismiss() },
                    )
                    ExpressiveTonalCard(cornerRadius = 22.dp) {
                        Text(
                            text = effects.joinToString(separator = "\n• ", prefix = "• "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End),
                    ) {
                        TextButton(
                            onClick = { sheet.dismiss() },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(getString(android.R.string.cancel))
                        }
                        ExpressiveDestructivePill(
                            label = getString(R.string.clear_browsing_data_clear),
                            onClick = {
                                sheet.dismissNow()
                                runBrowsingDataPurge(operation)
                            },
                        )
                    }
                }
            }
        }
        showSingleSheet(sheet, "BrowserSurfaceSheet")
    }

    /** Callbacks capture immutable operation identity and their own outcome. */
    private fun runBrowsingDataPurge(operation: BrowsingDataPurge.ConfirmedPurge, retry: Boolean = false) {
        try {
            val done: (FlowlynxApp.PurgeOutcome) -> Unit = { outcome ->
                onBrowsingDataPurgeDone(outcome, operation)
            }
            if (retry) coordinator.retryBrowsingDataPurge(operation, done)
            else coordinator.clearConfirmedBrowsingData(operation, done)
        } catch (_: Exception) {
            showBrowsingDataPurgeFailed(operation, "purge-incomplete")
        }
    }

    private fun onBrowsingDataPurgeDone(outcome: FlowlynxApp.PurgeOutcome, operation: BrowsingDataPurge.ConfirmedPurge) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            if (outcome.success) {
                attachActiveSession()
                refreshToolbar()
                Toast.makeText(this, getString(R.string.clear_browsing_data_cleared), Toast.LENGTH_SHORT).show()
            } else showBrowsingDataPurgeFailed(operation, outcome.errorCode)
        }
    }

    private fun showBrowsingDataPurgeFailed(operation: BrowsingDataPurge.ConfirmedPurge, errorCode: String?) {
        if (isFinishing || isDestroyed) return
        val workspaceName = (operation.target as? BrowsingDataPurge.Target.Workspace)?.let { target ->
            coordinator.workspaces.firstOrNull { it.id == target.id }?.name
        }
        val effects = BrowsingDataPurge.confirmationEffects(operation.selection, workspaceName)
        val message = getString(com.flowlynx.browser.settings.blockedReasonResource(errorCode ?: "purge-incomplete")) +
            "\n\n" + effects.joinToString(separator = "\n• ", prefix = "• ")
        val builder = overlayDialogBuilder(this@MainActivity)
            .setTitle(getString(R.string.clear_browsing_data_failed_title))
            .setMessage(message)
            .setNegativeButton(android.R.string.cancel, null)
        if (errorCode != BrowsingDataPurge.TARGET_MISSING) {
            builder.setPositiveButton(getString(R.string.clear_browsing_data_retry)) { _, _ ->
                runBrowsingDataPurge(operation, retry = true)
            }
        }
        builder.show()
    }

    /**
     * Spec 5.1 / CAP-7 Compose Extensions panel: engine-owned installed cards
     * (`22dp`) with real `enable`/`disable(EnableSource.USER)` and `uninstall`
     * confirmation, per-row `Open` popup, direct HTTPS `.xpi` URL field, local
     * `.xpi` file picker, and bundled uBlock Origin offline install.
     * Hosted in `BrowserSurfaceSheet` via `showSingleSheet` (never stacked;
     * `FLAG_SECURE` + Obsidian-Violet in Private Mode).
     */
    private fun showExtensionsDialog(returnToPageMenu: Boolean = false) {
        supersedeSheetRequests()
        if (extensionDialogShown) return
        val workspace = try {
            coordinator.activeWorkspace()
        } catch (_: Exception) {
            return
        }
        extensionDialogShown = true
        refreshExtensionPanel = null
        lifecycleScope.launch {
            val inFlight = pendingStaging
            withContext(Dispatchers.IO) {
                ExtensionInstaller.sweepStaleStaging(cacheDir, inFlight)
            }
            val installedExts = queryInstalledExtensionsOrNull() ?: extensionById.values.toList()
            syncInstalledExtensionMaps(installedExts)
            updateCachedExtensionCount(installedExts)
            refreshExtensionActionDelegates(installedExts)
            if (isFinishing || isDestroyed) {
                extensionDialogShown = false
                return@launch
            }
            val token = Any()
            var panelState by mutableStateOf(
                ExtensionsPanelState.Snapshot(
                    items = buildInstalledExtensionItems(installedExts),
                ),
            )
            var installedIcons by mutableStateOf<Map<String, android.graphics.Bitmap>>(emptyMap())
            fun loadInstalledIcons(exts: List<WebExtension>) {
                for (ext in exts) {
                    val id = runCatching { ext.id }.getOrNull() ?: continue
                    if (installedIcons.containsKey(id)) continue
                    lifecycleScope.launch {
                        val bmp = com.flowlynx.browser.extensions.AmoExtensionFetcher.loadInstalledIcon(ext)
                        if (bmp != null && !bmp.isRecycled && !isFinishing && !isDestroyed) {
                            installedIcons = installedIcons + (id to bmp)
                        }
                    }
                }
            }
            loadInstalledIcons(installedExts)
            lateinit var sheet: BrowserSurfaceSheet
            var returningToMenu = false
            fun isCurrentSheet(): Boolean =
                browserActionsReady() && !isFinishing && !isDestroyed && !savingTransientState &&
                    !supportFragmentManager.isStateSaved && activeNavigationToken === token &&
                    visibleSheet() === sheet && !sheet.isRemoving && sheet.dialog?.isShowing == true

            fun handleToggle(extId: String, targetEnabled: Boolean) {
                val previousEnabled = panelState.items.firstOrNull { it.id == extId }?.enabled ?: return
                val nextState = ExtensionsPanelState.beginToggle(panelState, extId, targetEnabled) ?: return
                val ext = extensionById[extId]
                if (ext == null) {
                    toastShort(getString(R.string.extensions_toggle_failed))
                    return
                }
                panelState = nextState
                if (!targetEnabled && ExtensionsPanelState.shouldClosePopupForChange(popupExtensionId, extId)) {
                    closeExtensionPopup(ExtensionPopupGuard.OUTCOME_POPUP_CLOSED)
                }
                lifecycleScope.launch {
                    val updated = try {
                        suspendToggleExtension(ext, targetEnabled)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (isFinishing || isDestroyed) return@launch
                    if (updated != null) {
                        val fresh = queryInstalledExtensionsOrNull()
                        if (fresh != null) {
                            syncInstalledExtensionMaps(fresh)
                            updateCachedExtensionCount(fresh)
                            refreshExtensionActionDelegates(fresh)
                            panelState = ExtensionsPanelState.replaceFromEngine(
                                panelState,
                                buildInstalledExtensionItems(fresh),
                                completedId = extId,
                            )
                        } else {
                            panelState = ExtensionsPanelState.finishToggleSuccess(panelState, extId, targetEnabled)
                            updateCachedExtensionCount(panelState.enabledCount)
                        }
                        Log.w(
                            extTag,
                            "extension_manage:" + if (targetEnabled) {
                                ExtensionsPanelState.OUTCOME_ENABLED
                            } else {
                                ExtensionsPanelState.OUTCOME_DISABLED
                            },
                        )
                    } else {
                        panelState = ExtensionsPanelState.finishToggleFailure(panelState, extId, previousEnabled)
                        Log.w(extTag, "extension_manage:" + ExtensionsPanelState.OUTCOME_TOGGLE_FAILED)
                        toastShort(getString(R.string.extensions_toggle_failed))
                    }
                }
            }

            fun handleTogglePrivate(extId: String, targetAllowed: Boolean) {
                val previousAllowed = panelState.items.firstOrNull { it.id == extId }?.allowedInPrivateBrowsing ?: return
                val nextState = ExtensionsPanelState.beginPrivateToggle(panelState, extId, targetAllowed) ?: return
                val ext = extensionById[extId]
                if (ext == null) {
                    toastShort(getString(R.string.extensions_private_toggle_failed))
                    return
                }
                panelState = nextState
                val isPrivateContext = try {
                    val activeWs = coordinator.activeWorkspace()
                    val tabPrivate = try {
                        activeWs.activeTabOrNull()?.isPrivate == true
                    } catch (_: Exception) {
                        false
                    }
                    ExtensionPopupGuard.isPrivateContext(activeWs.isPrivate, tabPrivate)
                } catch (_: Exception) {
                    false
                }
                if (!targetAllowed && ExtensionsPanelState.shouldClosePopupForPrivateRevoke(
                        popupExtensionId,
                        extId,
                        isPrivateContext,
                    )
                ) {
                    closeExtensionPopup(ExtensionPopupGuard.OUTCOME_POPUP_CLOSED)
                }
                lifecycleScope.launch {
                    val updated = try {
                        suspendSetExtensionAllowedInPrivate(ext, targetAllowed)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (isFinishing || isDestroyed) return@launch
                    if (updated != null) {
                        val fresh = queryInstalledExtensionsOrNull()
                        if (fresh != null) {
                            syncInstalledExtensionMaps(fresh)
                            updateCachedExtensionCount(fresh)
                            refreshExtensionActionDelegates(fresh)
                            panelState = ExtensionsPanelState.replaceFromEngine(
                                panelState,
                                buildInstalledExtensionItems(fresh),
                                completedId = extId,
                            )
                        } else {
                            panelState = ExtensionsPanelState.finishPrivateToggleSuccess(
                                panelState,
                                extId,
                                targetAllowed,
                            )
                        }
                        Log.w(
                            extTag,
                            "extension_manage:" + if (targetAllowed) {
                                ExtensionsPanelState.OUTCOME_PRIVATE_ENABLED
                            } else {
                                ExtensionsPanelState.OUTCOME_PRIVATE_DISABLED
                            },
                        )
                    } else {
                        panelState = ExtensionsPanelState.finishPrivateToggleFailure(
                            panelState,
                            extId,
                            previousAllowed,
                        )
                        Log.w(extTag, "extension_manage:" + ExtensionsPanelState.OUTCOME_PRIVATE_TOGGLE_FAILED)
                        toastShort(getString(R.string.extensions_private_toggle_failed))
                    }
                }
            }

            fun handleUninstall(extId: String) {
                val nextState = ExtensionsPanelState.beginUninstall(panelState, extId) ?: return
                val ext = extensionById[extId]
                if (ext == null) {
                    toastShort(getString(R.string.extensions_uninstall_failed))
                    return
                }
                panelState = nextState
                if (ExtensionsPanelState.shouldClosePopupForChange(popupExtensionId, extId)) {
                    closeExtensionPopup(ExtensionPopupGuard.OUTCOME_POPUP_CLOSED)
                }
                lifecycleScope.launch {
                    val ok = try {
                        suspendUninstallExtension(ext)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                    if (isFinishing || isDestroyed) return@launch
                    if (ok) {
                        extensionById.remove(extId)
                        extensionActions.remove(extId)
                        val fresh = queryInstalledExtensionsOrNull()
                        if (fresh != null) {
                            syncInstalledExtensionMaps(fresh)
                            updateCachedExtensionCount(fresh)
                            refreshExtensionActionDelegates(fresh)
                            panelState = ExtensionsPanelState.replaceFromEngine(
                                ExtensionsPanelState.finishUninstallSuccess(panelState, extId),
                                buildInstalledExtensionItems(fresh),
                                completedId = extId,
                            )
                        } else {
                            panelState = ExtensionsPanelState.finishUninstallSuccess(panelState, extId)
                            updateCachedExtensionCount(panelState.enabledCount)
                        }
                        Log.w(extTag, "extension_manage:" + ExtensionsPanelState.OUTCOME_UNINSTALLED)
                        toastShort(getString(R.string.extensions_uninstalled_ok))
                    } else {
                        panelState = ExtensionsPanelState.finishUninstallFailure(panelState, extId)
                        Log.w(extTag, "extension_manage:" + ExtensionsPanelState.OUTCOME_UNINSTALL_FAILED)
                        toastShort(getString(R.string.extensions_uninstall_failed))
                    }
                }
            }

            sheet = createSurfaceSheet(
                theme = workspace.theme,
                isPrivate = workspace.isPrivate,
                scrollable = false,
                onDismissed = {
                    extensionDialogShown = false
                    refreshExtensionPanel = null
                    if (activeNavigationToken === token) activeNavigationToken = null
                    if (returnToPageMenu) {
                        resolveParkedPageMenuOnSubpanelExit(returningToMenu)
                    }
                    if (!returningToMenu) focusHistoryInvoker()
                },
            ) {
                androidx.activity.compose.BackHandler(enabled = returnToPageMenu) {
                    returningToMenu = true
                    sheet.dismiss()
                }
                ExtensionsPanel(
                    state = panelState,
                    isPrivate = workspace.isPrivate,
                    installActive = extensionInstallActive,
                    installedIcons = installedIcons,
                    onBack = {
                        if (returnToPageMenu) returningToMenu = true
                        sheet.dismiss()
                    },
                    onToggleEnabled = { extId, targetEnabled ->
                        if (isCurrentSheet()) handleToggle(extId, targetEnabled)
                    },
                    onTogglePrivateBrowsing = { extId, allowInPrivate ->
                        if (isCurrentSheet()) handleTogglePrivate(extId, allowInPrivate)
                    },
                    onOpenPopup = { extId ->
                        if (!isCurrentSheet()) return@ExtensionsPanel
                        val item = panelState.items.firstOrNull { it.id == extId }
                        if (item != null && !item.isOpenable) return@ExtensionsPanel
                        sheet.dismissNow()
                        openExtensionPopup(extId)
                    },
                    onRequestUninstall = { extId ->
                        if (isCurrentSheet()) {
                            panelState = ExtensionsPanelState.requestUninstall(panelState, extId)
                        }
                    },
                    onCancelUninstall = {
                        if (isCurrentSheet()) {
                            panelState = ExtensionsPanelState.cancelUninstall(panelState)
                        }
                    },
                    onConfirmUninstall = { extId ->
                        if (isCurrentSheet()) handleUninstall(extId)
                    },
                    onInstallFromUrl = { verifiedUrl ->
                        if (!isCurrentSheet()) return@ExtensionsPanel
                        if (extensionInstallActive) {
                            toastShort(getString(R.string.extensions_busy))
                            return@ExtensionsPanel
                        }
                        toastShort("Downloading extension…")
                        sheet.dismissNow()
                        beginExtensionInstall(verifiedUrl, staging = null)
                    },
                    onInvalidUrl = {
                        Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_INVALID_URL)
                        toastShort(getString(R.string.extensions_invalid_url))
                    },
                    onPickFile = {
                        if (!isCurrentSheet()) return@ExtensionsPanel
                        sheet.dismissNow()
                        launchXpiPicker()
                    },
                    onInstallBundledUblock = {
                        if (!isCurrentSheet()) return@ExtensionsPanel
                        if (extensionInstallActive) {
                            toastShort(getString(R.string.extensions_busy))
                            return@ExtensionsPanel
                        }
                        sheet.dismissNow()
                        onBundledUblockClicked()
                    },
                )
            }
            refreshExtensionPanel = {
                if (isCurrentSheet()) {
                    val liveExts = extensionById.values.toList()
                    panelState = ExtensionsPanelState.replaceFromEngine(
                        panelState,
                        buildInstalledExtensionItems(liveExts),
                    )
                    loadInstalledIcons(liveExts)
                }
            }
            showSingleSheet(
                sheet,
                "BrowserSurfaceSheet",
                navigationToken = token,
                onAbandoned = {
                    extensionDialogShown = false
                    refreshExtensionPanel = null
                    if (returnToPageMenu) resolveParkedPageMenuOnSubpanelExit(returnToMenu = false)
                },
            )
        }
    }

    private fun syncInstalledExtensionMaps(extensions: List<WebExtension>) {
        val liveIds = HashSet<String>(extensions.size)
        for (ext in extensions) {
            try {
                val id = ext.id
                liveIds.add(id)
                extensionById[id] = ext
            } catch (_: Exception) {
            }
        }
        extensionById.keys.retainAll(liveIds)
        extensionActions.keys.retainAll(liveIds)
    }

    private fun buildInstalledExtensionItems(
        extensions: List<WebExtension>,
    ): List<ExtensionsPanelState.InstalledExtensionItem> =
        extensions.mapNotNull { ext ->
            try {
                val meta = ext.metaData
                val id = ext.id
                ExtensionsPanelState.fromRaw(
                    id = id,
                    name = meta.name,
                    version = meta.version,
                    description = meta.description,
                    enabled = meta.enabled,
                    hasPopupAction = id.isNotEmpty() && extensionActions.containsKey(id),
                    allowedInPrivateBrowsing = meta.allowedInPrivateBrowsing,
                    optionsPageUrl = meta.optionsPageUrl,
                )
            } catch (_: Exception) {
                null
            }
        }

    private suspend fun suspendToggleExtension(
        extension: WebExtension,
        enable: Boolean,
    ): WebExtension? = suspendCancellableCoroutine { cont ->
        try {
            val controller = coordinator.runtime.webExtensionController
            val result = if (enable) {
                controller.enable(extension, WebExtensionController.EnableSource.USER)
            } else {
                controller.disable(extension, WebExtensionController.EnableSource.USER)
            }
            result.accept(
                { value -> if (!cont.isCompleted) cont.resume(value ?: extension) },
                { _ -> if (!cont.isCompleted) cont.resume(null) },
            )
        } catch (_: Exception) {
            if (!cont.isCompleted) cont.resume(null)
        }
    }

    private suspend fun suspendSetExtensionAllowedInPrivate(
        extension: WebExtension,
        allow: Boolean,
    ): WebExtension? = suspendCancellableCoroutine { cont ->
        try {
            coordinator.runtime.webExtensionController
                .setAllowedInPrivateBrowsing(extension, allow)
                .accept(
                    { value -> if (!cont.isCompleted) cont.resume(value ?: extension) },
                    { _ -> if (!cont.isCompleted) cont.resume(null) },
                )
        } catch (_: Exception) {
            if (!cont.isCompleted) cont.resume(null)
        }
    }

    private suspend fun suspendUninstallExtension(extension: WebExtension): Boolean =
        suspendCancellableCoroutine { cont ->
            try {
                coordinator.runtime.webExtensionController.uninstall(extension).accept(
                    { _ -> if (!cont.isCompleted) cont.resume(true) },
                    { _ -> if (!cont.isCompleted) cont.resume(false) },
                )
            } catch (_: Exception) {
                if (!cont.isCompleted) cont.resume(false)
            }
        }

    private suspend fun suspendInstalledExtensions(): List<WebExtension>? =
        suspendCancellableCoroutine { cont ->
            try {
                coordinator.runtime.webExtensionController.list().accept(
                    { value ->
                        if (!cont.isCompleted) {
                            val userVisible = (value ?: emptyList()).filterNot { ext ->
                                com.flowlynx.browser.media.MediaPlaybackPolicy.isInternalExtensionId(
                                    runCatching { ext.id }.getOrNull(),
                                )
                            }
                            cont.resume(userVisible)
                        }
                    },
                    { _ ->
                        if (!cont.isCompleted) cont.resume(null)
                    },
                )
            } catch (_: Exception) {
                if (!cont.isCompleted) cont.resume(null)
            }
        }

    /** Engine-owned installed extensions; never duplicated or persisted. */
    private suspend fun queryInstalledExtensions(): List<WebExtension> = queryInstalledExtensionsOrNull().orEmpty()

    /**
     * Engine list query with failure distinct from a genuinely empty list, so
     * transient failures never wipe the open panel, maps, or toolbar count.
     */
    private suspend fun queryInstalledExtensionsOrNull(): List<WebExtension>? {
        return try {
            suspendInstalledExtensions()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Spec 5.3 pinned-engine popup wiring: one shared `ActionDelegate` per
     * installed extension on the single `FlowlynxApp.runtime`. Never a second
     * runtime; engine-owned actions are tracked in memory only.
     */
    private fun refreshExtensionActionDelegates(extensions: List<WebExtension>) {
        for (ext in extensions) {
            try {
                val id = ext.id
                extensionById[id] = ext
                ext.setActionDelegate(extensionPopupActionDelegate)
                ext.setTabDelegate(extensionTabDelegate)
            } catch (_: Exception) {
            }
        }
    }

    /** Track the latest engine-owned default action per extension id. */
    private fun onExtensionAction(extension: WebExtension, action: WebExtension.Action) {
        try {
            val id = extension.id
            extensionById[id] = extension
            extensionActions[id] = action
            refreshExtensionPanel?.invoke()
        } catch (_: Exception) {
        }
    }

    /**
     * Per-row Open popup action from the Extensions surface. The stored
     * engine action click asks the engine for the popup URI; the engine then
     * calls [onPopupRequested], which opens the single bounded sheet.
     * Extensions with no known action show a safe notice immediately, and a
     * click with no engine callback falls back to the same notice.
     */
    private fun openExtensionOptionsPage(extension: WebExtension): Boolean {
        val optionsUrl = runCatching { extension.metaData.optionsPageUrl?.trim() }.getOrNull()
            ?.takeIf { it.isNotEmpty() && !it.any(Char::isWhitespace) }
            ?: return false
        val workspace = runCatching { coordinator.activeWorkspace() }.getOrNull() ?: return false
        if (workspace.isPrivate) {
            val allowedInPrivate = runCatching { extension.metaData.allowedInPrivateBrowsing }.getOrDefault(false)
            if (!allowedInPrivate) {
                Log.w(extTag, "extension_popup:" + ExtensionPopupGuard.OUTCOME_POPUP_DENIED_PRIVATE)
                toastShort(getString(R.string.extensions_popup_private_denied))
                return true
            }
        }
        val session = coordinator.openExtensionTab(optionsUrl, inBackground = false) ?: return false
        attachActiveSession()
        refreshToolbar()
        return true
    }

    private fun openExtensionPopup(extensionId: String) {
        val ext = extensionById[extensionId]
        val action = try {
            extensionActions[extensionId]
        } catch (_: Exception) {
            null
        }
        if (ext == null) {
            Log.w(extTag, "extension_popup:" + ExtensionPopupGuard.OUTCOME_POPUP_UNSUPPORTED)
            toastShort(getString(R.string.extensions_popup_unsupported))
            return
        }
        // Keep GeckoView's active-tab context synchronized before invoking action.click().
        runCatching { coordinator.syncWebExtensionActiveTab(coordinator.activeTabOrNull()?.session) }
        if (action == null) {
            if (!openExtensionOptionsPage(ext)) {
                Log.w(extTag, "extension_popup:" + ExtensionPopupGuard.OUTCOME_POPUP_UNSUPPORTED)
                toastShort(getString(R.string.extensions_popup_unsupported))
            }
            return
        }
        val requestGeneration = popupGeneration
        try {
            action.click()
        } catch (_: Exception) {
            if (!openExtensionOptionsPage(ext)) {
                Log.w(extTag, "extension_popup:" + ExtensionPopupGuard.OUTCOME_POPUP_FAILED)
                toastShort(getString(R.string.extensions_popup_failed))
            }
            return
        }
        // No-popup fallback: an action without a popup URI never calls back.
        // If the extension exposes an options page, fall back to opening it in
        // a tab in the active workspace before reporting unsupported.
        try {
            popupFallbackJob?.cancel()
        } catch (_: Exception) {
        }
        popupFallbackJob = lifecycleScope.launch {
            try {
                kotlinx.coroutines.delay(ExtensionPopupGuard.OPEN_FALLBACK_DELAY_MILLIS)
            } catch (_: Exception) {
                return@launch
            }
            if (isFinishing || isDestroyed) return@launch
            try {
                if (coordinator.tabCoordinator.isStaleCallback(popupGeneration, requestGeneration)) return@launch
                if (extensionPopupSlot.current() == extensionId) return@launch
                if (openExtensionOptionsPage(ext)) return@launch
                Log.w(extTag, "extension_popup:" + ExtensionPopupGuard.OUTCOME_POPUP_UNSUPPORTED)
                toastShort(getString(R.string.extensions_popup_unsupported))
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Pinned-engine popup delegate: render at most one auxiliary popup
     * session in the single bounded bottom sheet on the existing runtime.
     * Runs on Main (open before attach); null means no popup is displayed.
     */
    private fun onPopupRequested(
        extension: WebExtension,
        action: WebExtension.Action,
    ): GeckoResult<GeckoSession>? {
        val extId = try {
            extension.id
        } catch (_: Exception) {
            null
        }
        if (extId.isNullOrBlank()) {
            Log.w(extTag, "extension_popup:" + ExtensionPopupGuard.OUTCOME_POPUP_FAILED)
            toastShort(getString(R.string.extensions_popup_failed))
            return null
        }
        // The engine called back: a pending no-popup fallback must never fire.
        try {
            popupFallbackJob?.cancel()
        } catch (_: Exception) {
        }
        popupFallbackJob = null
        try {
            onExtensionAction(extension, action)
        } catch (_: Exception) {
        }
        // Private authorization + secure-window rules gate rendering before
        // any session opens: standard popups never expose private content.
        // Private access is default-deny (install path), so a private context
        // denies until an explicit authorization surface exists.
        val isPrivateContext = try {
            val workspace = coordinator.activeWorkspace()
            val tabPrivate = try {
                workspace.activeTabOrNull()?.isPrivate == true
            } catch (_: Exception) {
                true
            }
            ExtensionPopupGuard.isPrivateContext(workspace.isPrivate, tabPrivate)
        } catch (_: Exception) {
            true
        }
        val allowedInPrivate = try {
            extension.metaData.allowedInPrivateBrowsing
        } catch (_: Exception) {
            false
        }
        if (!ExtensionPopupGuard.canRenderPopup(isPrivateContext, allowedInPrivate = allowedInPrivate)) {
            Log.w(extTag, "extension_popup:" + ExtensionPopupGuard.OUTCOME_POPUP_DENIED_PRIVATE)
            toastShort(getString(R.string.extensions_popup_private_denied))
            return null
        }
        // Exactly one auxiliary popup: replacing dismisses the old sheet and
        // closes the prior session before another opens; a re-request for the
        // open popup is a no-op. The old sheet's dismiss callback is
        // generation-fenced (see showPopupSheet), so replacing never kills
        // the new popup.
        val decision = extensionPopupSlot.acquireOrReplace(extId)
        if (decision is ExtensionPopupGuard.AcquireResult.AlreadyOpen) {
            val current = popupSession
            return if (current != null && popupOpen) GeckoResult.fromValue(current) else null
        }
        if (decision is ExtensionPopupGuard.AcquireResult.Replaced) {
            val oldSheet = popupSheet
            popupSheet = null
            if (oldSheet != null) {
                try {
                    oldSheet.dismissAllowingStateLoss()
                } catch (_: Exception) {
                }
            }
            teardownPopupSession()
        }
        if (decision is ExtensionPopupGuard.AcquireResult.Rejected) {
            toastShort(getString(R.string.extensions_popup_failed))
        }
        ExtensionPopupGuard.outcomeForAcquire(decision)?.let { outcome ->
            Log.w(extTag, "extension_popup:$outcome")
        }
        if (decision is ExtensionPopupGuard.AcquireResult.Rejected) {
            return null
        }
        val session = try {
            val popupSettings = org.mozilla.geckoview.GeckoSessionSettings.Builder()
                .usePrivateMode(isPrivateContext)
                .build()
            GeckoSession(popupSettings)
        } catch (_: Exception) {
            null
        }
        if (session == null) {
            extensionPopupSlot.release(extId)
            Log.w(extTag, "extension_popup:" + ExtensionPopupGuard.OUTCOME_POPUP_FAILED)
            toastShort(getString(R.string.extensions_popup_failed))
            return null
        }
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onCloseRequest(session: GeckoSession) {
                // Engine-initiated close (popup JS window.close()).
                runOnUiThread {
                    closeExtensionPopup(ExtensionPopupGuard.OUTCOME_POPUP_CLOSED)
                }
            }
        }
        try {
            session.open(coordinator.runtime)
        } catch (_: Exception) {
            extensionPopupSlot.release(extId)
            try {
                session.close()
            } catch (_: Exception) {
            }
            Log.w(extTag, "extension_popup:" + ExtensionPopupGuard.OUTCOME_POPUP_FAILED)
            toastShort(getString(R.string.extensions_popup_failed))
            return null
        }
        popupSession = session
        popupExtensionId = extId
        popupOpen = true
        popupGeneration++
        // FLAG_SECURE precedes the first frame; the gate above already denied
        // private contexts, so this retains standard state.
        try {
            updateSecureFlag()
        } catch (_: Exception) {
        }
        if (!showPopupSheet(extId, session)) {
            closeExtensionPopup(ExtensionPopupGuard.OUTCOME_POPUP_FAILED)
            toastShort(getString(R.string.extensions_popup_failed))
            return null
        }
        try {
            session.setActive(true)
        } catch (_: Exception) {
            closeExtensionPopup(ExtensionPopupGuard.OUTCOME_POPUP_FAILED)
            toastShort(getString(R.string.extensions_popup_failed))
            return null
        }
        // The engine sets isExtensionPopup and loads the popup URI into the
        // returned session; attachment above precedes that load.
        return GeckoResult.fromValue(session)
    }

    /**
     * Attach the popup session to a fresh view in the single bounded sheet
     * via [showSingleSheet]. False when the sheet cannot be shown.
     */
    private fun showPopupSheet(extensionId: String, session: GeckoSession): Boolean {
        return try {
            val title = try {
                val label = extensionById[extensionId]?.metaData?.name?.trim()
                    .takeUnless { it.isNullOrEmpty() } ?: extensionId
                ExtensionInstaller.formatInstalledRow(label, extensionId, true) ?: extensionId
            } catch (_: Exception) {
                extensionId
            }
            val closeLabel = try {
                getString(R.string.extensions_popup_close)
            } catch (_: Exception) {
                "Close"
            }
            val view = GeckoView(this).apply {
                contentDescription = title
            }
            try {
                view.setSession(session)
            } catch (_: Exception) {
                return false
            }
            popupGeckoView = view
            // Generation-fenced dismissal: only the currently owned sheet may
            // end the popup. A replaced sheet's late dismiss carries a stale
            // generation and is a no-op, so replacing never kills the new
            // popup; teardown itself bumps the generation.
            val sheetGeneration = popupGeneration
            val workspace = runCatching { coordinator.activeWorkspace() }.getOrNull()
            val sheet = ExtensionPopupSheet(
                popupTitle = title,
                closeLabel = closeLabel,
                onDismissed = {
                    if (!coordinator.tabCoordinator.isStaleCallback(popupGeneration, sheetGeneration)) {
                        closeExtensionPopup(ExtensionPopupGuard.OUTCOME_POPUP_CLOSED)
                    }
                },
                workspaceTheme = workspace?.theme ?: com.flowlynx.browser.workspaces.WorkspaceTheme.THEME_SYSTEM,
                isPrivate = workspace?.isPrivate == true,
                themeMode = composeThemeMode,
                extraExpressiveRadii = composeExtraExpressiveRadii,
            )
            sheet.setPopupView(view)
            popupSheet = sheet
            showSingleSheet(sheet, "ExtensionPopupSheet")
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Idempotent ownership end: dismissal, tab/workspace switch, disable/
     * error, or Activity loss. The auxiliary session deactivates/detaches/
     * closes exactly once on Main; double-teardown is a no-op. Safe to call
     * from any thread; no popup state is persisted.
     */
    private fun closeExtensionPopup(outcome: String) {
        try {
            if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
                runOnUiThread { closeExtensionPopup(outcome) }
                return
            }
        } catch (_: Exception) {
        }
        if (!popupOpen && popupSession == null && popupSheet == null &&
            !extensionPopupSlot.isOpen()
        ) {
            return
        }
        popupGeneration++
        val owned = popupOpen
        popupOpen = false
        try {
            popupFallbackJob?.cancel()
        } catch (_: Exception) {
        }
        popupFallbackJob = null
        val id = popupExtensionId
        popupExtensionId = null
        extensionPopupSlot.release(id)
        teardownPopupSession(owned)
        val sheet = popupSheet
        popupSheet = null
        if (sheet != null) {
            try {
                sheet.dismissAllowingStateLoss()
            } catch (_: Exception) {
            }
        }
        try {
            updateSecureFlag()
        } catch (_: Exception) {
        }
        if (owned || id != null) {
            Log.w(extTag, "extension_popup:$outcome")
        }
    }

    /**
     * Exactly-once auxiliary session close: deactivate/detach/close on Main.
     * Runs only when [owned] (the single open binding); stale or repeated
     * calls detach the view at most, never double-close.
     */
    private fun teardownPopupSession(owned: Boolean = popupOpen) {
        val session = popupSession
        popupSession = null
        val view = popupGeckoView
        popupGeckoView = null
        try {
            view?.releaseSession()
        } catch (_: Exception) {
        }
        if (session == null || !owned) return
        try {
            session.setActive(false)
        } catch (_: Exception) {
        }
        try {
            session.close()
        } catch (_: Exception) {
        }
    }

    private fun launchXpiPicker() {
        if (extensionInstallActive) {
            toastShort(getString(R.string.extensions_busy))
            return
        }
        try {
            xpiPickerLauncher.launch(arrayOf("*/*"))
        } catch (_: Exception) {
            Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_STAGING_FAILED)
            toastShort(getString(R.string.extensions_picker_unavailable))
        }
    }

    /** Picker result: cancel leaves nothing installed; files stage bounded. */
    private fun onXpiPicked(uri: Uri?) {
        if (uri == null) return
        if (extensionInstallActive) {
            toastShort(getString(R.string.extensions_busy))
            return
        }
        lifecycleScope.launch {
            val staged = withContext(Dispatchers.IO) { stagePickedXpi(uri) }
            if (isFinishing || isDestroyed) {
                ExtensionInstaller.deleteStaging(staged?.file)
                return@launch
            }
            if (staged == null) return@launch
            if (!staged.nameOk) {
                ExtensionInstaller.deleteStaging(staged.file)
                Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_INVALID_URL)
                toastShort(getString(R.string.extensions_pick_xpi))
                return@launch
            }
            beginExtensionInstall(ExtensionInstaller.fileInstallUri(staged.file), staged.file)
        }
    }

    private data class StagedXpi(val file: java.io.File, val nameOk: Boolean)

    /** Bounded cache copy of the picked file. Call off Main. Never throws. */
    private fun stagePickedXpi(uri: Uri): StagedXpi? {
        // A new stage begins: sweep orphans from killed processes while
        // preserving any in-flight copy the engine may still be reading.
        ExtensionInstaller.sweepStaleStaging(cacheDir, pendingStaging)
        val displayName = try {
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index != -1 && cursor.moveToFirst()) cursor.getString(index) else null
            }
        } catch (_: Exception) {
            null
        }
        val nameOk = displayName == null ||
            displayName.trim().endsWith(".xpi", ignoreCase = true)
        val dest = try {
            ExtensionInstaller.stagingFile(cacheDir, displayName)
        } catch (_: Exception) {
            null
        } ?: run {
            Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_STAGING_FAILED)
            toastShort(getString(R.string.extensions_unreadable))
            return null
        }
        val stream = try {
            contentResolver.openInputStream(uri)
        } catch (_: Exception) {
            null
        } ?: run {
            Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_STAGING_FAILED)
            toastShort(getString(R.string.extensions_unreadable))
            return null
        }
        val result = try {
            stream.use { ExtensionInstaller.copyBounded(it, dest) }
        } catch (_: Exception) {
            ExtensionInstaller.deleteStaging(dest)
            ExtensionInstaller.CopyResult.IoError
        }
        return when (result) {
            is ExtensionInstaller.CopyResult.Success -> StagedXpi(dest, nameOk)
            ExtensionInstaller.CopyResult.TooLarge -> {
                Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_OVERSIZED)
                toastShort(getString(R.string.extensions_too_large))
                null
            }
            ExtensionInstaller.CopyResult.IoError -> {
                Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_STAGING_FAILED)
                toastShort(getString(R.string.extensions_unreadable))
                null
            }
        }
    }

    /**
     * Spec 5.2 bundled uBlock Origin entry: duplicate skip via engine-owned
     * list, asset staging off Main, then the shared `beginExtensionInstall`
     * + consent/busy/teardown path. No network fetch, no second runtime.
     */
    private fun onBundledUblockClicked() {
        if (extensionInstallActive) {
            toastShort(getString(R.string.extensions_busy))
            return
        }
        // Claim the whole stage-plus-install window synchronously: the
        // bundled copy targets a fixed path, so a second run must be
        // rejected before any IO starts. Reserve the dest so a concurrent
        // sweep (e.g. reopening the dialog) preserves the in-flight copy.
        extensionInstallActive = true
        extensionCancelToasted = false
        pendingStaging = try {
            ExtensionInstaller.bundledStagingFile(cacheDir)
        } catch (_: Exception) {
            null
        }
        lifecycleScope.launch {
            var staged: java.io.File? = null
            var handedOff = false
            try {
                val installed = try {
                    suspendInstalledExtensions()
                } catch (_: Exception) {
                    null
                }
                val ids = installed?.mapNotNull { ext ->
                    try {
                        ext.id
                    } catch (_: Exception) {
                        null
                    }
                } ?: emptyList()
                if (ExtensionInstaller.shouldSkipBundledInstall(ids)) {
                    Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_ALREADY_INSTALLED)
                    toastShort(getString(R.string.extensions_ublock_already))
                    return@launch
                }
                staged = withContext(Dispatchers.IO) { stageBundledUblock() }
                if (isFinishing || isDestroyed) return@launch
                val target = staged ?: return@launch
                // Atomic handoff on Main: release the claim so the shared
                // install path accepts it (no suspension can interleave, so
                // no second run slips in). It owns the flag, reservation,
                // and teardown from here; the finally below stands down.
                staged = null
                extensionInstallActive = false
                handedOff = true
                beginExtensionInstall(ExtensionInstaller.fileInstallUri(target), target)
            } finally {
                // The install never started (skip, staging failure,
                // activity gone, or scope cancelled): release the window
                // and delete any staged copy so nothing is orphaned.
                if (!handedOff) {
                    extensionInstallActive = false
                    pendingStaging = null
                    ExtensionInstaller.deleteStaging(staged)
                }
            }
        }
    }

    /**
     * Install the bundled Mozilla-signed uBlock Origin add-on during Fast Setup
     * when the user accepts the default ad-blocker toggle (or taps Skip).
     *
     * Runs as a normal signed add-on so Mozilla auto-updates and uninstall remain
     * intact, with Private Tabs access enabled by default. Idempotent if uBlock
     * is already installed; never deadlocks if the engine rejects or times out.
     */
    internal suspend fun installBundledUblockForSetup(): Boolean {
        if (isFinishing || isDestroyed) return false
        val installed = try {
            suspendInstalledExtensions()
        } catch (_: Exception) {
            null
        }
        val ids = installed?.mapNotNull { ext ->
            try {
                ext.id
            } catch (_: Exception) {
                null
            }
        } ?: emptyList()
        if (ExtensionInstaller.shouldSkipBundledInstall(ids)) {
            return true
        }
        if (extensionInstallActive) return false
        extensionInstallActive = true
        extensionCancelToasted = false
        pendingStaging = try {
            ExtensionInstaller.bundledStagingFile(cacheDir)
        } catch (_: Exception) {
            null
        }
        var staged: java.io.File? = null
        var handedOff = false
        val completion = kotlinx.coroutines.CompletableDeferred<Boolean>()
        try {
            staged = withContext(Dispatchers.IO) { stageBundledUblock(silent = true) }
            if (isFinishing || isDestroyed) return false
            val target = staged ?: return false
            staged = null
            extensionInstallActive = false
            handedOff = true
            beginExtensionInstall(
                uriString = ExtensionInstaller.fileInstallUri(target),
                staging = target,
                autoApproveBundled = true,
                allowPrivate = true,
                completion = completion,
            )
        } finally {
            if (!handedOff) {
                extensionInstallActive = false
                pendingStaging = null
                ExtensionInstaller.deleteStaging(staged)
            }
        }
        return kotlinx.coroutines.withTimeoutOrNull(15_000L) {
            completion.await()
        } ?: false
    }

    /**
     * Bounded cache copy of the bundled asset. Call off Main. Never throws;
     * missing/corrupt assets surface the bundled invalid notice with staging
     * cleaned so the browser stays usable.
     */
    private fun stageBundledUblock(silent: Boolean = false): java.io.File? {
        // A new stage begins: sweep orphans from killed processes while
        // preserving any in-flight copy the engine may still be reading.
        ExtensionInstaller.sweepStaleStaging(cacheDir, pendingStaging)
        val dest = try {
            ExtensionInstaller.bundledStagingFile(cacheDir)
        } catch (_: Exception) {
            null
        } ?: run {
            Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_STAGING_FAILED)
            if (!silent) toastShort(getString(R.string.extensions_ublock_missing))
            return null
        }
        val stream = try {
            assets.open(ExtensionInstaller.UBLOCK_ASSET_PATH)
        } catch (_: Exception) {
            ExtensionInstaller.deleteStaging(dest)
            Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_MISSING_ASSET)
            if (!silent) toastShort(getString(R.string.extensions_ublock_missing))
            return null
        }
        val result = try {
            stream.use { ExtensionInstaller.copyAssetBounded(it, dest) }
        } catch (_: Exception) {
            ExtensionInstaller.deleteStaging(dest)
            ExtensionInstaller.CopyResult.IoError
        }
        return when (result) {
            is ExtensionInstaller.CopyResult.Success -> dest
            else -> {
                val outcome = ExtensionInstaller.outcomeForBundledCopy(result)
                Log.w(extTag, "extension_install:$outcome")
                if (!silent) {
                    toastShort(
                        if (outcome == ExtensionInstaller.OUTCOME_OVERSIZED) {
                            getString(R.string.extensions_too_large)
                        } else {
                            getString(R.string.extensions_ublock_missing)
                        },
                    )
                }
                null
            }
        }
    }

    /**
     * Start the engine install from the verified URI on the shared runtime.
     * Never a second runtime; file IO already happened off Main.
     */
    private fun beginExtensionInstall(
        uriString: String,
        staging: java.io.File?,
        autoApproveBundled: Boolean = false,
        allowPrivate: Boolean = false,
        completion: kotlinx.coroutines.CompletableDeferred<Boolean>? = null,
    ) {
        if (extensionInstallActive) {
            if (completion == null) toastShort(getString(R.string.extensions_busy))
            completion?.complete(false)
            ExtensionInstaller.deleteStaging(staging)
            return
        }
        extensionInstallActive = true
        extensionCancelToasted = false
        pendingStaging = staging
        pendingBundledAutoApprove = autoApproveBundled
        pendingInstallAllowPrivate = allowPrivate
        pendingInstallCompletion = completion
        // Consent must be wired before the engine can prompt; without it an
        // install could proceed with no dialog, so abort instead.
        if (!ensureExtensionPromptDelegate()) {
            pendingStaging = null
            extensionInstallActive = false
            pendingBundledAutoApprove = false
            pendingInstallAllowPrivate = false
            pendingInstallCompletion = null
            completion?.complete(false)
            ExtensionInstaller.deleteStaging(staging)
            Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_INSTALL_FAILED)
            if (completion == null) toastShort(getString(R.string.extensions_failed))
            return
        }
        Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_INSTALL_STARTED)
        try {
            coordinator.runtime.webExtensionController.install(uriString).accept(
                { ext -> onExtensionInstallSuccess(ext) },
                { err -> onExtensionInstallFailure(err) },
            )
        } catch (_: Exception) {
            onExtensionInstallFailure(null)
        }
    }

    /**
     * Main-thread `PromptDelegate` wiring: one consent dialog per prompt.
     * Returns false when wiring throws so the install aborts with no
     * consent dialog rather than proceeding without one.
     */
    private fun ensureExtensionPromptDelegate(): Boolean {
        return try {
            coordinator.runtime.webExtensionController.setPromptDelegate(
                object : WebExtensionController.PromptDelegate {
                    override fun onInstallPromptRequest(
                        extension: WebExtension,
                        permissions: Array<String>,
                        origins: Array<String>,
                        dataCollectionPermissions: Array<String>,
                    ): GeckoResult<WebExtension.PermissionPromptResponse>? =
                        onEngineInstallPrompt(extension, permissions, origins, dataCollectionPermissions)
                },
            )
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun onEngineInstallPrompt(
        extension: WebExtension,
        permissions: Array<String>?,
        origins: Array<String>?,
        dataCollection: Array<String>?,
    ): GeckoResult<WebExtension.PermissionPromptResponse> {
        val pending = GeckoResult<WebExtension.PermissionPromptResponse>()
        val extId = try {
            extension.id
        } catch (_: Exception) {
            null
        }
        if (ExtensionInstaller.shouldAutoApprovePrompt(pendingBundledAutoApprove, extId)) {
            // Single-use auto-approval strictly for the pinned bundled uBlock
            // Origin add-on explicitly accepted during Fast Setup.
            pendingBundledAutoApprove = false
            try {
                pending.complete(
                    ExtensionConsent.responseFor(
                        allow = true,
                        allowPrivateBrowsing = ExtensionInstaller.shouldAllowPrivateOnInstall(
                            pendingInstallAllowPrivate,
                            extId,
                        ),
                    ),
                )
            } catch (_: Exception) {
                try {
                    pending.completeExceptionally(IllegalStateException("consent_failed"))
                } catch (_: Exception) {
                }
            }
            return pending
        }
        if (extensionConsentShown) {
            // Single-prompt guard: a second prompt never stacks; deny it.
            try {
                pending.complete(ExtensionConsent.responseFor(false))
            } catch (_: Exception) {
                try {
                    pending.completeExceptionally(IllegalStateException("prompt_busy"))
                } catch (_: Exception) {
                }
            }
            return pending
        }
        extensionConsentShown = true
        extensionPromptGuard.reset()
        pendingPromptResult = pending
        val scopes = try {
            ExtensionInstaller.sanitizeScopes(permissions, origins, dataCollection)
        } catch (_: Exception) {
            emptyList()
        }
        val title = try {
            val raw = extension.metaData.name?.trim().takeUnless { it.isNullOrEmpty() }
                ?: getString(R.string.extensions_unknown_name)
            if (raw.length > 80) raw.take(80) else raw
        } catch (_: Exception) {
            getString(R.string.extensions_unknown_name)
        }
        val message = buildString {
            append(getString(R.string.extensions_consent_requests, title))
            if (scopes.isEmpty()) {
                append("\n").append(getString(R.string.extensions_consent_none))
            } else {
                for (scope in scopes) append("\n• ").append(scope)
            }
            append("\n\n").append(getString(R.string.extensions_consent_private_off))
        }
        runOnUiThread {
            if (isFinishing || isDestroyed) {
                resolveExtensionPrompt(allow = false)
                return@runOnUiThread
            }
            try {
                extensionConsentDialog?.dismiss()
            } catch (_: Exception) {
            }
            extensionConsentChoiceMade = false
            extensionConsentDialog = overlayDialogBuilder(this)
                .setTitle(getString(R.string.extensions_consent_title))
                .setMessage(message)
                .setPositiveButton(getString(R.string.extensions_allow_install)) { dialog, _ ->
                    // Choice first: the synchronous dismiss listener below
                    // must not win the exactly-once guard over Allow.
                    extensionConsentChoiceMade = true
                    dialog.dismiss()
                    resolveExtensionPrompt(allow = true)
                }
                .setNegativeButton(android.R.string.cancel) { dialog, _ ->
                    extensionConsentChoiceMade = true
                    dialog.dismiss()
                    resolveExtensionPrompt(allow = false)
                }
                .setOnCancelListener {
                    if (!extensionConsentChoiceMade) resolveExtensionPrompt(allow = false)
                }
                .setOnDismissListener {
                    // Only an undecided dismissal denies; explicit choices
                    // already resolved exactly once through the guard.
                    if (!extensionConsentChoiceMade) resolveExtensionPrompt(allow = false)
                    extensionConsentDialog = null
                }
                .show()
        }
        return pending
    }

    /** Resolve the pending engine prompt exactly once; deny closes the loop. */
    private fun resolveExtensionPrompt(allow: Boolean) {
        val pending = pendingPromptResult
        if (!extensionPromptGuard.tryResolve()) return
        pendingPromptResult = null
        if (allow) {
            try {
                // Private access denied by default; data collection denied.
                pending?.complete(ExtensionConsent.responseFor(true))
            } catch (_: Exception) {
                try {
                    pending?.completeExceptionally(IllegalStateException("consent_failed"))
                } catch (_: Exception) {
                }
            }
        } else {
            extensionCancelToasted = true
            toastShort(getString(R.string.extensions_cancelled))
            dismissExtensionConsent()
            try {
                pending?.complete(ExtensionConsent.responseFor(false))
            } catch (_: Exception) {
                try {
                    pending?.completeExceptionally(IllegalStateException("consent_denied"))
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun dismissExtensionConsent() {
        extensionConsentShown = false
        try {
            extensionConsentDialog?.dismiss()
        } catch (_: Exception) {
        }
        extensionConsentDialog = null
    }

    private fun onExtensionInstallSuccess(extension: WebExtension?) {
        val extId = try {
            extension?.id
        } catch (_: Exception) {
            null
        }
        val allowPrivate = ExtensionInstaller.shouldAllowPrivateOnInstall(
            pendingInstallAllowPrivate,
            extId,
        )
        val completion = pendingInstallCompletion
        dismissExtensionConsent()
        finishExtensionAttempt()
        if (extension != null) {
            // Private access defaults to denied for third-party/manual installs
            // and enabled only when explicitly requested for bundled uBlock setup.
            val privateApplied = try {
                coordinator.runtime.webExtensionController
                    .setAllowedInPrivateBrowsing(extension, allowPrivate)
            } catch (_: Exception) {
                null
            }
            if (privateApplied != null) {
                privateApplied.accept(
                    { updated ->
                        val activeExt = updated ?: extension
                        try {
                            refreshExtensionActionDelegates(listOf(activeExt))
                        } catch (_: Exception) {
                        }
                        lifecycleScope.launch {
                            try {
                                val fresh = queryInstalledExtensions()
                                syncInstalledExtensionMaps(fresh)
                                updateCachedExtensionCount(fresh)
                                refreshExtensionActionDelegates(fresh)
                                refreshExtensionPanel?.invoke()
                            } catch (_: Exception) {
                            } finally {
                                completion?.complete(true)
                            }
                        }
                    },
                    { _ ->
                        try {
                            refreshExtensionActionDelegates(listOf(extension))
                        } catch (_: Exception) {
                        }
                        lifecycleScope.launch {
                            try {
                                val fresh = queryInstalledExtensions()
                                syncInstalledExtensionMaps(fresh)
                                updateCachedExtensionCount(fresh)
                                refreshExtensionPanel?.invoke()
                            } catch (_: Exception) {
                            } finally {
                                completion?.complete(true)
                            }
                        }
                    },
                )
            } else {
                // Spec 5.3: newly installed extensions join the pinned popup
                // delegate on the same shared runtime.
                try {
                    refreshExtensionActionDelegates(listOf(extension))
                } catch (_: Exception) {
                }
                lifecycleScope.launch {
                    try {
                        val fresh = queryInstalledExtensions()
                        syncInstalledExtensionMaps(fresh)
                        updateCachedExtensionCount(fresh)
                        refreshExtensionPanel?.invoke()
                    } catch (_: Exception) {
                    } finally {
                        completion?.complete(true)
                    }
                }
            }
        } else {
            completion?.complete(false)
        }
        Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_INSTALL_SUCCESS)
        if (completion == null) {
            toastShort(getString(R.string.extensions_installed_ok))
        }
    }

    private fun onExtensionInstallFailure(error: Throwable?) {
        val completion = pendingInstallCompletion
        dismissExtensionConsent()
        finishExtensionAttempt()
        completion?.complete(false)
        val outcome = try {
            val code = (error as? WebExtension.InstallException)?.code
            if (code != null) ExtensionInstaller.outcomeForInstallCode(code)
            else ExtensionInstaller.OUTCOME_INSTALL_FAILED
        } catch (_: Exception) {
            ExtensionInstaller.OUTCOME_INSTALL_FAILED
        }
        Log.w(extTag, "extension_install:$outcome")
        if (completion != null) return
        if (outcome == ExtensionInstaller.OUTCOME_CANCELLED && extensionCancelToasted) return
        toastShort(
            when (outcome) {
                ExtensionInstaller.OUTCOME_DOWNLOAD_FAILED ->
                    getString(R.string.extensions_download_failed)
                ExtensionInstaller.OUTCOME_INVALID_XPI ->
                    getString(R.string.extensions_invalid_xpi)
                ExtensionInstaller.OUTCOME_UNSUPPORTED ->
                    getString(R.string.extensions_unsupported)
                ExtensionInstaller.OUTCOME_CANCELLED,
                ExtensionInstaller.OUTCOME_DENIED,
                -> getString(R.string.extensions_cancelled)
                else -> getString(R.string.extensions_failed)
            },
        )
    }

    /** Idempotent teardown: staging deleted, install flags cleared. */
    private fun finishExtensionAttempt() {
        extensionInstallActive = false
        pendingBundledAutoApprove = false
        pendingInstallAllowPrivate = false
        pendingInstallCompletion = null
        val staged = pendingStaging
        pendingStaging = null
        ExtensionInstaller.deleteStaging(staged)
    }

    private fun toastShort(text: String) {
        runOnUiThread {
            try {
                Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Card overview entry: badge tap and dock UP swipe land here. One
     * adaptive sheet provides current-workspace search and named navigation.
     * Replaces any open overlay via [showSingleSheet]; dismiss
     * restores focus without changing selection or spawning sessions.
     */
    override fun onTabsClick() {
        if (!browserActionsReady()) return
        when (com.flowlynx.browser.toolbar.ZenSidebarPolicy.onTabsButtonAction(
            isWide = isWideLayout(),
            wideTabLayoutMode = wideTabLayoutMode,
            sidebarOpen = zenSidebarOpen,
        )) {
            com.flowlynx.browser.toolbar.ZenSidebarPolicy.TabsAction.OPEN_ZEN_SIDEBAR -> {
                dismissVisibleSheet()
                tabOverviewOverlay?.dismissImmediate()
                if (toolbarFragment.isExpanded()) toolbarFragment.cancelExpandedInput()
                zenSidebarOpen = true
                applyAdaptiveLayout()
            }
            com.flowlynx.browser.toolbar.ZenSidebarPolicy.TabsAction.COLLAPSE_ZEN_SIDEBAR -> {
                zenSidebarUrlExpanded = false
                zenSidebarOpen = false
                applyAdaptiveLayout()
                toolbarFragment.revealControls()
            }
            com.flowlynx.browser.toolbar.ZenSidebarPolicy.TabsAction.OPEN_CARD_VIEW -> {
                openTabsOverview(openSearch = false)
            }
        }
    }

    private fun ensureTabOverviewOverlay(): com.flowlynx.browser.tabs.TabOverviewOverlay {
        tabOverviewOverlay?.let { return it }
        val overlay = com.flowlynx.browser.tabs.TabOverviewOverlay(
            context = this,
            onProgressChanged = { p ->
                val toolbarView = findViewById<View>(R.id.toolbar_fragment)
                if (toolbarView != null) {
                    val alpha = (1f - p * 1.35f).coerceIn(0f, 1f)
                    toolbarView.alpha = alpha
                    toolbarView.visibility = if (alpha <= 0.005f) View.INVISIBLE else View.VISIBLE
                    val shiftPx = (if (isWideLayout()) 20f else 24f) * resources.displayMetrics.density * p
                    if (isWideLayout()) {
                        val railRight = NavigationDockConfig.resolveSideRailPosition(storedSideRail, isRtlLayout()) == AppPreferences.SIDE_RAIL_RIGHT
                        toolbarView.translationX = if (railRight) shiftPx else -shiftPx
                        toolbarView.translationY = 0f
                    } else {
                        toolbarView.translationX = 0f
                        toolbarView.translationY = shiftPx
                    }
                }
            },
            onHidden = {
                val toolbarView = findViewById<View>(R.id.toolbar_fragment)
                toolbarView?.alpha = 1f
                toolbarView?.translationX = 0f
                toolbarView?.translationY = 0f
                applyAdaptiveLayout()
                setTabOverviewAccessibilityModal(false)
                updateSecureFlag()
                updatePictureInPictureParams()
                refreshActiveMediaChip()
                refreshUpgradeBubblePill()
            },
        )
        overlay.view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        val root = findViewById<android.widget.FrameLayout>(R.id.root_horizontal)
        val toolbarIdx = root.indexOfChild(findViewById(R.id.toolbar_fragment))
        val insertIdx = if (toolbarIdx >= 0) toolbarIdx else root.childCount
        root.addView(
            overlay.view,
            insertIdx,
            android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        tabOverviewOverlay = overlay
        return overlay
    }

    /** Expose only the topmost active modal overlay to TalkBack / Switch Access. */
    private fun syncModalAccessibilityIsolation() {
        val root = findViewById<ViewGroup>(R.id.root_horizontal) ?: return
        val opaqueContentOverlay = fastSetupCompose != null ||
            (startupCompose?.visibility == View.VISIBLE)
        val fullScreenModal = opaqueContentOverlay ||
            (::coordinator.isInitialized && !coordinator.isStartupReady)
        root.visibility = if (opaqueContentOverlay) View.INVISIBLE else View.VISIBLE
        if (fullScreenModal) {
            root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            return
        }
        root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        val activeInRootModal: View? = when {
            activeContextMenu != null && contextMenuOverlayView?.visibility == View.VISIBLE -> contextMenuOverlayView
            pageMenuVisible && pageMenuOverlayView?.visibility == View.VISIBLE -> pageMenuOverlayView
            tabOverviewOverlay?.isVisible == true -> tabOverviewOverlay?.view
            else -> null
        }
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            child.importantForAccessibility = when {
                activeInRootModal == null -> View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                child === activeInRootModal -> View.IMPORTANT_FOR_ACCESSIBILITY_YES
                else -> View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
        }
        tabOverviewOverlay?.view?.let { overlayView ->
            val overviewActive = activeInRootModal === overlayView
            runCatching {
                androidx.core.view.ViewCompat.setAccessibilityPaneTitle(
                    overlayView,
                    if (overviewActive) "Tab Manager" else null,
                )
            }
        }
        contextMenuOverlayView?.let { menuView ->
            runCatching {
                androidx.core.view.ViewCompat.setAccessibilityPaneTitle(
                    menuView,
                    if (activeInRootModal === menuView) "Context menu" else null,
                )
            }
        }
        pageMenuOverlayView?.let { menuView ->
            runCatching {
                androidx.core.view.ViewCompat.setAccessibilityPaneTitle(
                    menuView,
                    if (activeInRootModal === menuView) "Page menu" else null,
                )
            }
        }
    }

    /** Expose only the modal Tab Manager to accessibility services while it is open. */
    private fun setTabOverviewAccessibilityModal(modal: Boolean) {
        val overlayView = tabOverviewOverlay?.view
        if (overlayView != null) {
            overlayView.importantForAccessibility = if (modal) {
                View.IMPORTANT_FOR_ACCESSIBILITY_YES
            } else {
                View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            }
        }
        syncModalAccessibilityIsolation()
    }

    /**
     * Warm the hidden Tab Manager Compose tree while the browser is idle so the
     * first tap shows + minimizes the live page on the very next frame instead of
     * blocking on a cold full-screen composition.
     */
    private fun maybeScheduleOverviewPrewarm(delayMs: Long = 380L) {
        if (overviewPrewarmed || !browserActionsReady() || isFinishing || isDestroyed ||
            supportFragmentManager.isStateSaved || tabOverviewOverlay?.isVisible == true ||
            visibleSheet() != null || compactModalDepth > 0 || !hasWindowFocus() ||
            (::toolbarFragment.isInitialized && toolbarFragment.isExpanded())
        ) return
        overviewPrewarmJob?.cancel()
        overviewPrewarmJob = lifecycleScope.launch {
            kotlinx.coroutines.delay(delayMs)
            if (overviewPrewarmed || !browserActionsReady() || isFinishing || isDestroyed ||
                supportFragmentManager.isStateSaved || tabOverviewOverlay?.isVisible == true ||
                visibleSheet() != null || compactModalDepth > 0 || !hasWindowFocus() ||
                (::toolbarFragment.isInitialized && toolbarFragment.isExpanded()) ||
                !::geckoView.isInitialized || geckoView.width <= 0 || geckoView.height <= 0
            ) return@launch
            val workspace = try { coordinator.activeWorkspace() } catch (_: Exception) { return@launch }
            if (workspace.isPrivate) return@launch
            val pageLocation = IntArray(2).also(geckoView::getLocationInWindow)
            val pageViewport = androidx.compose.ui.geometry.Rect(
                pageLocation[0].toFloat(),
                pageLocation[1].toFloat(),
                (pageLocation[0] + geckoView.width).toFloat(),
                (pageLocation[1] + geckoView.height).toFloat(),
            )
            // Hidden Compose tree is never drawn before show() enforces FLAG_SECURE,
            // so warming the full structure (including private-safe rows) is safe.
            val presentation = buildOverviewPresentation(workspace, Any(), true, pageViewport)
            ensureTabOverviewOverlay().prewarm(presentation)
            overviewPrewarmed = true
        }
    }

    /**
     * Keep the hidden warmed Tab Manager tree in sync with live tab titles,
     * counts, active tab and workspace changes (debounced, off the tap path)
     * so opening never has to compose new cards while the hero animation runs.
     */
    private fun maybeRefreshHiddenOverviewWarm(delayMs: Long = 280L) {
        if (!overviewPrewarmed || !browserActionsReady() || isFinishing || isDestroyed ||
            supportFragmentManager.isStateSaved || !hasWindowFocus() ||
            visibleSheet() != null || compactModalDepth > 0 ||
            (::toolbarFragment.isInitialized && toolbarFragment.isExpanded()) ||
            !::geckoView.isInitialized || geckoView.width <= 0 || geckoView.height <= 0
        ) return
        val overlay = tabOverviewOverlay ?: return
        if (overlay.isVisible || overlay.isClosing || !overlay.isPrepared) return
        overviewWarmRefreshJob?.cancel()
        overviewWarmRefreshJob = lifecycleScope.launch {
            kotlinx.coroutines.delay(delayMs)
            if (!overviewPrewarmed || !browserActionsReady() || isFinishing || isDestroyed ||
                supportFragmentManager.isStateSaved || !hasWindowFocus() ||
                visibleSheet() != null || compactModalDepth > 0 ||
                (::toolbarFragment.isInitialized && toolbarFragment.isExpanded()) ||
                !::geckoView.isInitialized || geckoView.width <= 0 || geckoView.height <= 0
            ) return@launch
            if (overlay.isVisible || overlay.isClosing || !overlay.isPrepared) return@launch
            val workspace = try { coordinator.activeWorkspace() } catch (_: Exception) { return@launch }
            if (workspace.isPrivate) return@launch
            val pageLocation = IntArray(2).also(geckoView::getLocationInWindow)
            val pageViewport = androidx.compose.ui.geometry.Rect(
                pageLocation[0].toFloat(),
                pageLocation[1].toFloat(),
                (pageLocation[0] + geckoView.width).toFloat(),
                (pageLocation[1] + geckoView.height).toFloat(),
            )
            overlay.updateHidden(buildOverviewPresentation(workspace, Any(), true, pageViewport))
        }
    }

    private fun openTabsOverview(openSearch: Boolean) {
        if (!browserActionsReady()) return
        // Remember the invoker for focus-return on dismiss. The toolbar badge
        // is the canonical invoker; dock UP swipes fall back to it as well.
        tabsInvoker = com.flowlynx.browser.toolbar.ChromeFocusTarget.TABS
        lifecycleScope.launch {
            if (isFinishing || isDestroyed || supportFragmentManager.isStateSaved) return@launch
            val existingOverlay = tabOverviewOverlay
            var freshCaptured = false
            if (existingOverlay?.isVisible != true) {
                val entryRequest = invalidatePendingSheetRequests()
                val session = geckoView.session
                val entryWorkspace = coordinator.activeWorkspace().id
                // Wait briefly (<=80ms) for a fresh GPU frame of the live tab before
                // opening the overview so Frame 0 never flashes a stale cached preview.
                if (session != null && ::geckoView.isInitialized && geckoView.session === session) {
                    val done = kotlinx.coroutines.withTimeoutOrNull(80L) {
                        kotlinx.coroutines.suspendCancellableCoroutine<Boolean> { cont ->
                            capturePreviewForSession(session) {
                                if (cont.isActive) cont.resumeWith(Result.success(true))
                            }
                        }
                    }
                    freshCaptured = done == true
                }
                if (entryRequest != sheetRequestEpoch || !browserActionsReady() ||
                    supportFragmentManager.isStateSaved || coordinator.activeWorkspace().id != entryWorkspace ||
                    geckoView.session !== session
                ) return@launch
            }
            val workspace = coordinator.activeWorkspace()
            showInWindowOverview(
                workspace = workspace,
                commandToken = Any(),
                initialScrubProgress = null,
                preserveScrub = false,
                openSearch = openSearch,
                skipLiveCapture = freshCaptured,
            )
        }
    }

    private fun showInWindowOverview(
        workspace: com.flowlynx.browser.workspaces.Workspace,
        commandToken: Any,
        initialScrubProgress: Float? = null,
        preserveScrub: Boolean = false,
        openSearch: Boolean = false,
        skipLiveCapture: Boolean = false,
    ) {
        if (!browserActionsReady() || isFinishing || isDestroyed) return
        val secureEnforced = try {
            updateSecureFlag(forceSecure = workspace.isPrivate)
        } catch (_: Exception) {
            false
        }
        if (workspace.isPrivate && !secureEnforced) return
        val pageLocation = IntArray(2).also(geckoView::getLocationInWindow)
        val pageViewport = androidx.compose.ui.geometry.Rect(
            pageLocation[0].toFloat(),
            pageLocation[1].toFloat(),
            (pageLocation[0] + geckoView.width).toFloat(),
            (pageLocation[1] + geckoView.height).toFloat(),
        )
        if (toolbarFragment.isExpanded()) toolbarFragment.cancelExpandedInput()
        if (!preserveScrub) abandonActiveOverviewScrub()
        dismissPageMenuOverlayImmediate()
        visibleSheet()?.let { sheet ->
            runCatching { sheet.dismissNow() }
        }
        // Capture a fresh RAM-only preview of the live foreground tab right as the
        // Tab Manager opens (unless openTabsOverview already captured it just now).
        if (!skipLiveCapture && ::geckoView.isInitialized) {
            geckoView.session?.let { liveSession ->
                capturePreviewForSession(liveSession)
            }
        }
        showOverviewBackdrop(false)
        invalidatePendingSheetRequests(preserveScrub = preserveScrub)
        activeNavigationToken = commandToken
        val presentation = buildOverviewPresentation(workspace, commandToken, secureEnforced, pageViewport)
        overviewWarmRefreshJob?.cancel()
        overviewWarmRefreshJob = null
        val overlay = ensureTabOverviewOverlay()
        val freshHeroBitmap = if (skipLiveCapture) {
            coordinator.activeTabOrNull()?.id?.let { id ->
                if (!workspace.isPrivate || secureEnforced) TabPreviewCache.get(id)?.takeUnless { it.isRecycled } else null
            }
        } else {
            null
        }
        overlay.show(
            next = presentation,
            heroBitmap = freshHeroBitmap,
            initialScrubProgress = initialScrubProgress,
            openSearch = openSearch,
        )
        overlay.view.post {
            if (tabOverviewOverlay === overlay && overlay.isVisible && !overlay.isClosing) {
                setTabOverviewAccessibilityModal(true)
            }
        }
        if (coordinator.pendingDismissCount() > 0) showUndoSnackbar()
    }

    private fun buildOverviewPresentation(
        workspace: com.flowlynx.browser.workspaces.Workspace,
        commandToken: Any,
        secureEnforced: Boolean,
        pageViewport: androidx.compose.ui.geometry.Rect,
    ): TabsSheet.Presentation {
        val pins = coordinator.sharedPinEntries()
        val initialMode = AppPreferences.TAB_SWITCHER_VISUAL_CARDS
        val prefs = coordinator.appPreferences
        val activeId = try {
            coordinator.activeTabOrNull()?.id?.toString()
        } catch (_: Exception) {
            null
        }
        fun isLiveOwner(): Boolean = activeNavigationToken === commandToken && coordinator.ownsUi(this@MainActivity) &&
            !savingTransientState && !supportFragmentManager.isStateSaved &&
            lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) &&
            !isFinishing && !isDestroyed
        return TabsSheet.Presentation(
            tabs = workspace.tabs,
            pageViewport = pageViewport,
            onTabSelected = { index ->
                val activeWs = coordinator.activeWorkspace()
                val alreadyActive = activeWs.activeTabIndex == index &&
                    activeWs.tabs.getOrNull(index)?.session?.let { it === geckoView.session } == true
                if (!alreadyActive) {
                    coordinator.switchToTab(index)
                    attachActiveSession()
                    refreshToolbar()
                }
            },
            onNewTabClicked = {
                coordinator.createTab()
                attachActiveSession()
                refreshToolbar()
            },
            onTabClosed = { index ->
                val closingActive =
                    index == coordinator.activeWorkspace().activeTabIndex
                val closingSession = coordinator.activeWorkspace().tabs.getOrNull(index)?.session
                coordinator.closeTab(index)
                if (closingActive && closingSession != null && geckoView.session === closingSession) {
                    try {
                        geckoView.releaseSession()
                    } catch (_: Exception) {
                    }
                }
                attachActiveSession()
                refreshToolbar()
                showUndoSnackbar()
            },
            onTabDuplicated = { index ->
                val id = workspace.tabs.getOrNull(index)?.id
                val visibleIndex = workspace.visibleTabs().indexOfFirst { it.id == id }
                if (visibleIndex >= 0) coordinator.duplicateTab(visibleIndex)
                attachActiveSession()
                refreshToolbar()
            },
            onTabMoved = { from, to ->
                coordinator.moveTab(from, to)
                refreshToolbar()
            },
            onCloseAllClicked = {
                performCloseAllTabs()
            },
            onPinTab = { index ->
                val tab = coordinator.activeWorkspace().tabs.getOrNull(index)
                if (tab != null) {
                    coordinator.pinTab(tab.id)
                    attachActiveSession()
                    refreshToolbar()
                }
            },
            onUnpinTab = { index ->
                // Unpin resolves the original tab even from a shared entry:
                // shared rows are separate, so the index is always owned here.
                val tab = coordinator.activeWorkspace().tabs.getOrNull(index)
                if (tab != null) {
                    coordinator.unpinTab(tab.id)
                    refreshToolbar()
                }
            },
            onRetryTab = { index ->
                val tab = coordinator.activeWorkspace().tabs.getOrNull(index)
                if (tab != null) {
                    coordinator.retryDestination(tab.id)
                    attachActiveSession()
                    refreshToolbar()
                }
            },
            onMoveSingleRequest = { index ->
                val tab = coordinator.activeWorkspace().tabs.getOrNull(index)
                if (tab != null) {
                    showMovePicker(listOf(tab.id), moveLabelFor(tab))
                }
            },
            onMoveBatchRequest = { indices ->
                val ws = coordinator.activeWorkspace()
                val ids = indices.mapNotNull { ws.tabs.getOrNull(it)?.id }
                if (ids.isNotEmpty()) {
                    val label = if (ids.size == 1) {
                        moveLabelFor(ws.tabs.first { it.id == ids[0] })
                    } else {
                        "${ids.size} tabs"
                    }
                    showMovePicker(ids, label)
                }
            },
            pinnedEntries = pins,
            onOpenPin = { tabId ->
                val uuid = try {
                    java.util.UUID.fromString(tabId)
                } catch (_: Exception) {
                    null
                }
                if (uuid != null) {
                    coordinator.openSharedPin(uuid)
                    attachActiveSession()
                    refreshToolbar()
                }
            },
            isPrivateWorkspace = workspace.isPrivate,
            initialSwitcherMode = initialMode,
            activeTabId = activeId,
            privatePreviewsSecure = secureEnforced,
            workspaces = coordinator.workspaces,
            workspaceId = workspace.id,
            currentPins = { coordinator.sharedPinEntries() },
            currentActiveId = { workspace.activeTabOrNull()?.id?.toString() },
            workspaceName = workspace.name,
            isCurrentOwner = { activeNavigationToken === commandToken && coordinator.ownsUi(this@MainActivity) &&
                !savingTransientState && !supportFragmentManager.isStateSaved &&
                lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) && !isFinishing && !isDestroyed &&
                coordinator.activeWorkspace().id == workspace.id && coordinator.workspaces.any { it === workspace } },
            onWorkspaceSelected = { id ->
                val index = coordinator.workspaces.indexOfFirst { it.id == id }
                if (index >= 0) {
                    coordinator.switchToWorkspace(index)
                    attachActiveSession()
                    refreshToolbar()
                    onTabsClick()
                }
            },
            onManageWorkspaces = { create -> openWorkspaceManager(create, returnToOverview = true) },
            onPageReturnStarted = {
                // Keep overviewBackdrop hidden during close animation so TabsSheet
                // smoothly expands the tab card directly over the live GeckoView.
                if (overviewBackdrop?.visibility == View.VISIBLE) showOverviewBackdrop(false)
            },
            onPageHandoff = {
                if (overviewBackdrop?.visibility == View.VISIBLE) showOverviewBackdrop(false)
            },
            onSwitcherModeChanged = { next ->
                // Global persistence only: mode tokens, never search
                // input, titles, URLs, or previews.
                lifecycleScope.launch {
                    runCatching { prefs?.setTabSwitcherMode(next) }
                }
            },
            onDismissed = {
                if (activeScrubSheet != null) clearActiveScrubState()
                val ownedNavigation = activeNavigationToken === commandToken
                if (ownedNavigation) activeNavigationToken = null
                if (ownedNavigation && !replacingNavigationSurface) finishOverviewReturn()
                focusTabsInvoker()
                updateSecureFlag()
                if (!savingTransientState && !isFinishing && !isDestroyed && coordinator.pendingDismissCount() > 0) showUndoSnackbar()
            },
            historyProvider = { tabId -> coordinator.historyEntriesFor(tabId) },
            onEditWorkspace = edit@{ id ->
                if (!isLiveOwner() || coordinator.activeWorkspace().id != workspace.id) return@edit
                if (coordinator.workspaces.none { it.id == id }) return@edit
                openWorkspaceManager(create = false, returnToOverview = true, startEditingId = id)
            },
            onEnterPrivateMode = enterPrivate@{
                if (!isLiveOwner() || coordinator.activeWorkspace().id != workspace.id) return@enterPrivate
                if (!updateSecureFlag(forceSecure = true)) return@enterPrivate
                val existingPrivateIndex = if (coordinator.activeWorkspace().isPrivate) {
                    coordinator.workspaceIndex
                } else {
                    coordinator.workspaces.indexOfFirst { it.isPrivate }
                }
                if (existingPrivateIndex >= 0) {
                    if (existingPrivateIndex != coordinator.workspaceIndex) {
                        coordinator.switchToWorkspace(existingPrivateIndex)
                    }
                } else if (runCatching { coordinator.createPrivateWorkspace() }.isFailure) {
                    return@enterPrivate
                }
                attachActiveSession()
                refreshToolbar()
                updateSecureFlag()
                onTabsClick()
            },
            onCreatePrivateWorkspace = createPrivate@{
                if (!isLiveOwner() || coordinator.activeWorkspace().id != workspace.id) return@createPrivate
                openWorkspaceManager(create = false, returnToOverview = true, startCreatingPrivate = true)
            },
            onOpenSearchTab = search@{ targetWorkspaceId, tabId ->
                if (!isLiveOwner() || coordinator.activeWorkspace().id != workspace.id) return@search false
                val targetIndex = coordinator.workspaces.indexOfFirst { it.id == targetWorkspaceId }
                val target = coordinator.workspaces.getOrNull(targetIndex) ?: return@search false
                val present = target.tabs.any {
                    it.id == tabId && !it.pendingDelete && !it.pendingDismiss
                }
                if (!present) return@search false
                if (target.isPrivate && !updateSecureFlag(forceSecure = true)) return@search false
                if (targetIndex != coordinator.workspaceIndex) coordinator.switchToWorkspace(targetIndex)
                val active = coordinator.activeWorkspace()
                val index = active.tabs.indexOfFirst {
                    it.id == tabId && !it.pendingDelete && !it.pendingDismiss
                }
                if (index < 0) return@search false
                coordinator.switchToTab(index)
                attachActiveSession()
                refreshToolbar()
                updateSecureFlag()
                true
            },
            onOpenHistoryUrl = history@{ url ->
                if (!isLiveOwner() || coordinator.activeWorkspace().id != workspace.id) return@history false
                val safe = SafeNavigationUrl.revalidate(url)
                    ?: SafeNavigationUrl.produce(url)
                    ?: return@history false
                abandonActiveOverviewScrub()
                coordinator.navigate(safe)
                attachActiveSession()
                refreshToolbar()
                true
            },
            onBatchClose = batchClose@{ tabIds ->
                if (!isLiveOwner() || coordinator.activeWorkspace().id != workspace.id) return@batchClose
                val activeTab = coordinator.activeTabOrNull()
                val activeSession = activeTab?.session
                val closedCount = coordinator.closeTabs(tabIds)
                if (closedCount > 0 && activeSession != null && coordinator.activeTabOrNull()?.session !== activeSession) {
                    try {
                        if (geckoView.session === activeSession) geckoView.releaseSession()
                    } catch (_: Exception) {
                    }
                }
                attachActiveSession()
                refreshToolbar()
                (visibleSheet() as? TabsSheet)?.refreshOwnedState()
                if (closedCount > 0) showUndoSnackbar()
            },
            onDirectMoveToWorkspace = directMove@{ tabId, destWorkspaceId ->
                if (!isLiveOwner() || coordinator.activeWorkspace().id != workspace.id) return@directMove
                val liveTab = workspace.tabs.firstOrNull {
                    it.id == tabId && !it.pendingDelete && !it.pendingDismiss
                } ?: return@directMove
                val dest = coordinator.workspaces.firstOrNull { it.id == destWorkspaceId } ?: return@directMove
                val blockReason = com.flowlynx.browser.workspaces.WorkspaceManager.moveBlockReason(
                    sameWorkspace = workspace.id == dest.id,
                    sourceIsPrivate = liveTab.isPrivate || workspace.isPrivate,
                    destIsPrivate = dest.isPrivate,
                    hasSafeUrl = SafeNavigationUrl.produce(liveTab.currentUrl) != null,
                )
                if (blockReason != null) {
                    try {
                        Toast.makeText(this@MainActivity, blockReason, Toast.LENGTH_SHORT).show()
                    } catch (_: Exception) {
                    }
                    return@directMove
                }
                lifecycleScope.launch {
                    if (!isLiveOwner() || coordinator.activeWorkspace().id != workspace.id) return@launch
                    val outcome = try {
                        coordinator.moveTabsToWorkspace(listOf(tabId), destWorkspaceId)
                    } catch (_: Exception) {
                        FlowlynxApp.MoveOutcome(0, 1)
                    }
                    if (!coordinator.ownsUi(this@MainActivity) || isFinishing || isDestroyed ||
                        !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return@launch
                    attachActiveSession()
                    refreshToolbar()
                    (visibleSheet() as? TabsSheet)?.refreshOwnedState()
                    val summary = com.flowlynx.browser.workspaces.WorkspaceManager
                        .batchMoveSummary(outcome.succeeded, outcome.failed)
                    try {
                        Toast.makeText(this@MainActivity, summary, Toast.LENGTH_SHORT).show()
                    } catch (_: Exception) {
                    }
                }
            },
            onOpenHistory = {
                if (isLiveOwner()) showHistorySheetFromOverview()
            },
            onOpenExtensions = openExt@{
                if (!isLiveOwner() || extensionDialogShown) return@openExt
                historyInvoker = com.flowlynx.browser.toolbar.ChromeFocusTarget.TABS
                (visibleSheet() as? TabsSheet)?.dismissNow()
                showExtensionsDialog()
            },
            onOpenSettings = {
                if (isLiveOwner()) {
                    historyInvoker = com.flowlynx.browser.toolbar.ChromeFocusTarget.TABS
                    showBrowserSettings()
                }
            },
            extensionCount = cachedExtensionCount,
            historyCount = activeTabHistoryCount(),
            extensionCountProvider = { cachedExtensionCount },
            historyCountProvider = { activeTabHistoryCount() },
            hasPendingPrivateHoldsProvider = {
                workspace.isPrivate && coordinator.hasPendingDismissForWorkspace(workspace.id)
            },
            themeMode = composeThemeMode,
            extraExpressiveRadii = composeExtraExpressiveRadii,
        )
    }

    private fun showHistorySheetFromOverview() {
        showHistorySheet(com.flowlynx.browser.toolbar.ChromeFocusTarget.TABS)
    }

    /** Shared Close All authority for both Tab Overview and Tab badge long-press. */
    private fun performCloseAllTabs() {
        if (!browserActionsReady()) return
        val ws = coordinator.activeWorkspace()
        val wasPrivate = ws.isPrivate
        val wsId = ws.id
        val beforeVisible = ws.visibleCount()
        val beforePending = coordinator.pendingDismissCount()
        val hadPrivateContent = wasPrivate &&
            (beforeVisible > 0 || coordinator.hasPendingDismissForWorkspace(wsId))
        val activeSession = coordinator.activeTabOrNull()?.session
        coordinator.closeAllTabs()
        val closedAny = ws.visibleCount() < beforeVisible ||
            (wasPrivate && hadPrivateContent && !coordinator.hasPendingDismissForWorkspace(wsId)) ||
            (!wasPrivate && coordinator.pendingDismissCount() > beforePending)
        if (closedAny && activeSession != null && coordinator.activeTabOrNull()?.session !== activeSession) {
            try {
                if (geckoView.session === activeSession) geckoView.releaseSession()
            } catch (_: Exception) {
            }
        }
        attachActiveSession()
        refreshToolbar()
        (visibleSheet() as? TabsSheet)?.refreshOwnedState()
        if (wasPrivate) {
            val wipedPrivate = hadPrivateContent && coordinator.activeWorkspace().id == wsId &&
                coordinator.activeWorkspace().visibleCount() == 0 &&
                !coordinator.hasPendingDismissForWorkspace(wsId)
            if (coordinator.pendingDismissCount() > 0) {
                if (wipedPrivate) {
                    try {
                        Toast.makeText(this, "Closed all Private tabs", Toast.LENGTH_SHORT).show()
                    } catch (_: Exception) {
                    }
                }
                showUndoSnackbar()
            } else {
                dismissUndoSnackbar()
                if (wipedPrivate) showPrivateCloseAllNotice()
            }
        } else if (closedAny) {
            showUndoSnackbar()
        }
    }

    private fun showPrivateCloseAllNotice() {
        val message = "Closed all Private tabs"
        val overlay = tabOverviewOverlay
        val sheet = visibleSheet() as? TabsSheet
        val root = when {
            overlay?.isVisible == true -> overlay.undoHost
            sheet?.dialog?.isShowing == true -> sheet.undoHost
            else -> {
                ensureActivityUndoHost()
                activityUndoHost
            }
        }
        if (root == null) {
            try {
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
            }
            return
        }
        val bar = Snackbar.make(root, message, Snackbar.LENGTH_SHORT)
        bar.view.contentDescription = message
        styleInvertedSnackbar(bar, includeCountdown = false, remainingFraction = 0f, remainingMs = 0L)
        bar.show()
    }

    /** Focus returns to the badge invoker on switcher dismiss. */
    private fun focusTabsInvoker() {
        runOnUiThread {
            try {
                if (::toolbarFragment.isInitialized) {
                    toolbarFragment.requestControlFocus(tabsInvoker)
                }
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Single rolling Undo banner rooted at the Activity: `Tab closed · UNDO`
     * / `N tabs closed · UNDO ALL` for 4000 ms monotonic, reset per dismissal
     * with no overlapping banners. TalkBack announces the single banner once.
     */
    private fun dismissUndoSnackbar() {
        undoExpiryJob?.cancel()
        undoExpiryJob = null
        undoCountdownAnimator?.cancel()
        undoCountdownAnimator = null
        com.flowlynx.browser.toolbar.UndoToastBanner.dismissImmediate(undoBannerView)
        undoBannerView = null
    }

    private fun styleInvertedSnackbar(
        bar: Snackbar,
        includeCountdown: Boolean,
        remainingFraction: Float,
        remainingMs: Long,
        onSwipedDismiss: (() -> Unit)? = null,
    ) {
        val density = resources.displayMetrics.density
        val darkUi = isResolvedDarkUi()
        val activeWs = runCatching { coordinator.activeWorkspace() }.getOrNull()
        val tokens = com.flowlynx.browser.workspaces.WorkspaceTheme.deriveTonalTokens(
            theme = activeWs?.theme,
            isPrivate = activeWs?.isPrivate == true,
            isDark = darkUi,
        )
        val radiusPx = 22f * density
        val view = bar.view
        com.flowlynx.browser.toolbar.SnackbarSwipeDismiss.bind(bar, onSwipedDismiss)
        view.background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(tokens.onSurface)
            setStroke((1f * density).toInt().coerceAtLeast(1), tokens.outlineVariant)
        }
        view.clipToOutline = true
        view.findViewById<android.widget.TextView>(com.google.android.material.R.id.snackbar_text)?.apply {
            setTextColor(tokens.surface)
        }
        view.findViewById<android.widget.Button>(com.google.android.material.R.id.snackbar_action)?.apply {
            setTextColor(tokens.onPrimary)
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = 999f * density
                setColor(tokens.primary)
            }
            val padH = (12f * density).toInt()
            val padV = (4f * density).toInt()
            setPadding(padH, padV, padH, padV)
        }
        if (includeCountdown && view is android.view.ViewGroup) {
            val barHeightPx = (3f * density).toInt().coerceAtLeast(1)
            val countdownView = View(this).apply {
                tag = "undo_countdown_bar"
                setBackgroundColor(tokens.primary)
                pivotX = 0f
                scaleX = remainingFraction.coerceIn(0f, 1f)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val lp = android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                barHeightPx,
                android.view.Gravity.BOTTOM,
            )
            view.addView(countdownView, lp)
            countdownView.doOnLayout { v ->
                v.pivotX = if (v.layoutDirection == View.LAYOUT_DIRECTION_RTL) v.width.toFloat() else 0f
            }
            if (com.flowlynx.browser.tabs.OverviewMotion.enabled(this) && remainingMs > 0L) {
                countdownView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
                val animator = android.animation.ObjectAnimator.ofFloat(
                    countdownView,
                    View.SCALE_X,
                    remainingFraction.coerceIn(0f, 1f),
                    0f,
                ).apply {
                    duration = remainingMs
                    interpolator = android.view.animation.LinearInterpolator()
                }
                undoCountdownAnimator = animator
                animator.start()
            }
        }
    }

    private fun showUndoSnackbar() {
        val deadline = coordinator.pendingExpiryUptime()
        val now = android.os.SystemClock.elapsedRealtime()
        val remaining = com.flowlynx.browser.tabs.TabCardMotion.countdownRemainingMs(now, deadline)
        val remainingFraction = com.flowlynx.browser.tabs.TabCardMotion.countdownFraction(now, deadline)
        dismissUndoSnackbar()
        if (!browserActionsReady() || coordinator.pendingDismissCount() <= 0 || remaining <= 0L) return
        if (deadline == dismissedUndoDeadline) return
        val overlay = tabOverviewOverlay
        val sheet = visibleSheet() as? TabsSheet
        val root = when {
            overlay?.isVisible == true -> overlay.undoHost
            sheet?.dialog?.isShowing == true -> sheet.undoHost
            else -> {
                ensureActivityUndoHost()
                activityUndoHost
            }
        }
        // Wait for the safe pane's Android host to attach; never use dialog decor.
        if (root == null) {
            val request = sheetRequestEpoch
            window.decorView.post {
                if (request == sheetRequestEpoch && visibleSheet() === sheet) showUndoSnackbar()
            }
            return
        }
        val banner = coordinator.undoBannerText()
        val parts = banner.split(" · ")
        val darkUi = isResolvedDarkUi()
        val activeWs = runCatching { coordinator.activeWorkspace() }.getOrNull()
        val tokens = com.flowlynx.browser.workspaces.WorkspaceTheme.deriveTonalTokens(
            theme = activeWs?.theme,
            isPrivate = activeWs?.isPrivate == true,
            isDark = darkUi,
        )
        val handle = com.flowlynx.browser.toolbar.UndoToastBanner.show(
            host = root,
            message = parts.getOrNull(0) ?: banner,
            actionLabel = parts.getOrNull(1) ?: "UNDO",
            contentDescription = banner,
            containerColor = tokens.onSurface,
            borderColor = tokens.outlineVariant,
            textColor = tokens.surface,
            actionContainerColor = tokens.primary,
            actionTextColor = tokens.onPrimary,
            remainingFraction = remainingFraction,
            remainingMs = remaining,
            onAction = {
                if (browserActionsReady() && coordinator.pendingExpiryUptime() == deadline &&
                    android.os.SystemClock.elapsedRealtime() < deadline) coordinator.undoPendingDismissals()
                dismissedUndoDeadline = -1L
                dismissUndoSnackbar()
                attachActiveSession()
                refreshToolbar()
                (visibleSheet() as? TabsSheet)?.refreshOwnedState()
            },
            onSwipedDismiss = {
                dismissedUndoDeadline = deadline
                undoExpiryJob?.cancel()
                undoExpiryJob = null
                undoCountdownAnimator?.cancel()
                undoCountdownAnimator = null
                undoBannerView = null
            },
        )
        undoBannerView = handle.view
        undoCountdownAnimator = handle.countdownAnimator
        // Accessibility can extend a Snackbar timeout; the command window cannot.
        undoExpiryJob = lifecycleScope.launch {
            kotlinx.coroutines.delay((deadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            if (undoBannerView === handle.view) dismissUndoSnackbar()
        }
    }

    override fun onWorkspaceClick() = openWorkspaceManager(false, false)

    private fun openWorkspaceManager(
        create: Boolean,
        returnToOverview: Boolean,
        startEditingId: java.util.UUID? = null,
        startCreatingPrivate: Boolean = false,
        returnToSettings: Boolean = false,
        returnSettingsRoute: SettingsRoute = SettingsRoute.Root,
    ) {
        if (!browserActionsReady()) return
        val editingPrivate = startEditingId != null &&
            coordinator.workspaces.any { it.id == startEditingId && it.isPrivate }
        if ((editingPrivate || startCreatingPrivate) && !updateSecureFlag(forceSecure = true)) return
        lateinit var sheet: WorkspaceSheet
        val managerToken = Any()
        var sheetCommitted = false
        fun currentManager(): Boolean = activeNavigationToken === managerToken && browserActionsReady() &&
            !savingTransientState && !supportFragmentManager.isStateSaved && !isFinishing && !isDestroyed &&
            lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) &&
            visibleSheet() === sheet && sheet.isAdded && !sheet.isRemoving && sheet.dialog?.isShowing == true
        sheet = WorkspaceSheet(
            isCurrentOwner = ::currentManager,
            startCreating = create,
            startEditingId = startEditingId,
            startCreatingPrivate = startCreatingPrivate,
            themeMode = composeThemeMode,
            extraExpressiveRadii = composeExtraExpressiveRadii,
            onDismissed = {
                if (activeNavigationToken === managerToken) activeNavigationToken = null
                updateSecureFlag()
                val returnEpoch = sheetRequestEpoch
                if (sheetCommitted && (returnToOverview || returnToSettings) && !replacingNavigationSurface && !savingTransientState && !isFinishing && !isDestroyed && !supportFragmentManager.isStateSaved &&
                    lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) window.decorView.post {
                    if (sheetRequestEpoch == returnEpoch && (visibleSheet() == null || visibleSheet() === sheet) && compactModalDepth == 0) {
                        if (returnToSettings) showBrowserSettings(initialRoute = returnSettingsRoute) else onTabsClick()
                    }
                }
            },
            workspaces = coordinator.workspaces,
            activeWorkspaceIndex = coordinator.workspaceIndex,
            onWorkspaceSwitched = command@{ index ->
                if (!currentManager()) return@command
                coordinator.switchToWorkspace(index)
                attachActiveSession()
                refreshToolbar()
            },
            onSaveWorkspace = save@{ id, private, name, emoji, theme ->
                if (!currentManager()) return@save false
                val saved = runCatching {
                    if (id == null) {
                        if (private) coordinator.createPrivateWorkspace(name, emoji, theme)
                        else coordinator.createWorkspace(name, emoji, theme)
                        true
                    } else coordinator.renameWorkspace(id, name, emoji, theme)
                }.getOrDefault(false)
                if (saved) { attachActiveSession(); refreshToolbar() }
                saved
            },
            onNewWorkspaceClicked = command@{
                if (!currentManager()) return@command
                coordinator.createWorkspace()
                attachActiveSession()
                refreshToolbar()
            },
            onCreateWorkspace = command@{ name, emoji, theme ->
                if (!currentManager()) return@command
                try {
                    coordinator.createWorkspace(name, emoji, theme)
                } catch (e: Exception) {
                    val msg = e.message?.takeIf { it.isNotBlank() } ?: "Could not create workspace."
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
                attachActiveSession()
                refreshToolbar()
            },
            onCreatePrivateWorkspace = command@{ name, emoji, theme ->
                if (!currentManager()) return@command
                try {
                    coordinator.createPrivateWorkspace(name, emoji, theme)
                } catch (e: Exception) {
                    val msg = e.message?.takeIf { it.isNotBlank() } ?: "Could not create workspace."
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
                attachActiveSession()
                refreshToolbar()
            },
            onRenameWorkspace = command@{ index, name, emoji, theme ->
                if (!currentManager()) return@command
                val id = coordinator.workspaces.getOrNull(index)?.id
                if (id == null) {
                    Toast.makeText(this, "Workspace not found.", Toast.LENGTH_SHORT).show()
                } else if (!coordinator.renameWorkspace(id, name, emoji, theme)) {
                    Toast.makeText(this, "Could not save workspace.", Toast.LENGTH_SHORT).show()
                }
                refreshToolbar()
            },
            onMoveWorkspace = command@{ from, to ->
                if (!currentManager()) return@command
                coordinator.reorderWorkspaces(from, to)
                refreshToolbar()
            },
            onDeleteWorkspace = command@{ index ->
                if (!currentManager()) return@command false
                val target = coordinator.workspaces.getOrNull(index)
                if (target == null) {
                    Toast.makeText(this, "Workspace not found.", Toast.LENGTH_SHORT).show()
                    false
                } else if (target.isPrivate) {
                    // Private confirm-close lives in-sheet; this path is a
                    // fallback that purges RAM-only with no disk artifact.
                    val isActiveTarget = index == coordinator.workspaceIndex
                    val doomed = target.tabs.mapNotNull { it.session }.toSet() +
                        setOfNotNull(coordinator.activeTabOrNull()?.session?.takeIf { isActiveTarget })
                    val closed = coordinator.closePrivateWorkspace(target.id)
                    if (!closed) {
                        Toast.makeText(this, "Could not close private workspace.", Toast.LENGTH_SHORT).show()
                        false
                    } else {
                        evictWorkspaceSelectionRam(target.id.toString())
                        try {
                            val current = geckoView.session
                            if (current != null && current in doomed) geckoView.releaseSession()
                        } catch (_: Exception) {
                        }
                        attachActiveSession()
                        refreshToolbar()
                        true
                    }
                } else {
                    val isActiveTarget = index == coordinator.workspaceIndex
                    val doomedSession = target.tabs.mapNotNull { it.session }.toSet() +
                        setOfNotNull(coordinator.activeTabOrNull()?.session?.takeIf { isActiveTarget })
                    val deleted = coordinator.deleteWorkspace(target.id)
                    if (!deleted) {
                        Toast.makeText(
                            this,
                            "Cannot delete the last workspace.",
                            Toast.LENGTH_SHORT,
                        ).show()
                        false
                    } else {
                        // Detach the view if it showed a session from the deleted workspace.
                        try {
                            val current = geckoView.session
                            if (current != null && current in doomedSession) {
                                geckoView.releaseSession()
                            }
                        } catch (_: Exception) {
                        }
                        attachActiveSession()
                        refreshToolbar()
                        true
                    }
                }
            },
            onClosePrivateWorkspace = command@{ index ->
                if (!currentManager()) return@command false
                val target = coordinator.workspaces.getOrNull(index)
                if (target == null) {
                    Toast.makeText(this, "Workspace not found.", Toast.LENGTH_SHORT).show()
                    false
                } else {
                    val isActiveTarget = index == coordinator.workspaceIndex
                    val doomed = target.tabs.mapNotNull { it.session }.toSet() +
                        setOfNotNull(coordinator.activeTabOrNull()?.session?.takeIf { isActiveTarget })
                    val closed = coordinator.closePrivateWorkspace(target.id)
                    if (!closed) {
                        Toast.makeText(this, "Could not close private workspace.", Toast.LENGTH_SHORT).show()
                        false
                    } else {
                        evictWorkspaceSelectionRam(target.id.toString())
                        try {
                            val current = geckoView.session
                            if (current != null && current in doomed) geckoView.releaseSession()
                        } catch (_: Exception) {
                        }
                        attachActiveSession()
                        refreshToolbar()
                        true
                    }
                }
            },
        )
        showSingleSheet(
            sheet,
            "WorkspacesSheet",
            navigationToken = managerToken,
            onCommitted = { sheetCommitted = true },
        )
    }

    override fun onPageScroll(session: GeckoSession, workspaceId: java.util.UUID, tabId: java.util.UUID, generation: Long, y: Int) {
        if (!coordinator.ownsUi(this) || isFinishing || isDestroyed) return
        val ws = coordinator.activeWorkspace()
        val tab = ws.activeTabOrNull() ?: return
        if (ws.id == workspaceId && tab.id == tabId && tab.generation == generation &&
            !tab.pendingDelete && !tab.pendingDismiss && tab.session === session &&
            ::geckoView.isInitialized && geckoView.session === session && ::toolbarFragment.isInitialized) {
            activePageScrollY = y
            if (y > 0) pullToRefreshHost?.cancelActiveDrag()
            toolbarFragment.onPageScroll(y)
        }
    }

    override fun onUrlChanged(url: String?) {
        runOnUiThread {
            if (::toolbarFragment.isInitialized) toolbarFragment.updateUrlText(url)
            refreshDrawerNavigation?.invoke()
            renderSideRail()
        }
    }

    override fun onToolbarStateChanged(emoji: String, tabCount: Int, theme: String, isPrivate: Boolean) {
        runOnUiThread {
            updateWorkspaceChromeTheme(theme, isPrivate)
            refreshDrawerNavigation?.invoke()
            if (::toolbarFragment.isInitialized) {
                toolbarFragment.updateToolbarButtons(emoji, tabCount, theme, isPrivate, coordinator.activeWorkspace().name)
            }
            if (coordinator.pendingDismissCount() == 0 || coordinator.pendingExpiryUptime() <= android.os.SystemClock.elapsedRealtime()) dismissUndoSnackbar()
            refreshOverview()
            renderSideRail()
        }
    }

    override fun onNavigationStateChanged(canGoBack: Boolean, canGoForward: Boolean) {
        runOnUiThread {
            if (!browserActionsReady()) return@runOnUiThread
            refreshDrawerNavigation?.invoke()
            try {
                if (::toolbarFragment.isInitialized) toolbarFragment.updateNavigationEnabled(canGoBack, canGoForward)
            } catch (_: Exception) {
            }
            renderSideRail()
        }
    }

    override fun onFocusUrlInput() {
        if (!browserActionsReady()) return
        runOnUiThread {
            try {
                if (isZenSidebarDocked()) {
                    zenSidebarUrlExpanded = true
                    zenSidebarUrlFocusNonce++
                } else if (::toolbarFragment.isInitialized) {
                    toolbarFragment.focusUrlInput()
                }
            } catch (_: Exception) {
            }
        }
    }

    override fun onDuplicateBlocked(reason: String) {
        runOnUiThread {
            try {
                Toast.makeText(this, reason, Toast.LENGTH_LONG).show()
            } catch (_: Exception) {
            }
        }
    }

    override fun onExternalLinkRouted(workspaceName: String) {
        runOnUiThread {
            try {
                Toast.makeText(
                    this,
                    getString(R.string.external_opened_in, workspaceName),
                    Toast.LENGTH_SHORT,
                ).show()
            } catch (_: Exception) {
            }
        }
    }

    override fun onRecoveryLoading(text: String?) {
        showRecoveryLoading()
    }

    override fun onEmptyRecoveryChanged(show: Boolean) {
        // Engine notifications can race a foreground switch; derive only current owner state.
        if (::coordinator.isInitialized && coordinator.ownsUi(this)) refreshRecoveryUi()
    }

    override fun onErrorSurfaceChanged() {
        try {
            refreshRecoveryUi()
        } catch (_: Exception) {
        }
    }

    override fun onSessionRecovered() {
        runOnUiThread {
            if (isFinishing || isDestroyed || !browserActionsReady()) return@runOnUiThread
            try {
                attachActiveSession()
                refreshToolbar()
            } catch (_: Exception) {
            }
        }
    }
}
