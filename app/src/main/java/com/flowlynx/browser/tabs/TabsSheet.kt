package com.flowlynx.browser.tabs

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalFocusManager
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.DragEvent
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.flowlynx.browser.recovery.RecoveryQuality
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.storage.SafeNavigationUrl
import com.flowlynx.browser.workspaces.WorkspaceManager
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel
import java.util.Locale

/**
 * Tab management surface (story 2.5): owned-tab rows with Pin/Unpin,
 * single-tab Move, inline destination recovery (Will reload / Reloading /
 * Couldn't load + Retry), a shared Pinned section referencing original tabs,
 * and an explicit `Select tabs` batch mode with highlighted rows.
 *
 * Selection is transient, keyed by stable tab UUIDs, never persisted.
 * Shared pins open the original owner tab; they are never batch candidates.
 */
class TabsSheet(
    initialPresentation: Presentation,
    initialScrubProgress: Float? = null,
) : BottomSheetDialogFragment() {
    data class Presentation(
        val tabs: List<Tab>,
        val pageViewport: Rect? = null,
        val onTabSelected: (Int) -> Unit,
        val onNewTabClicked: () -> Unit,
        val onTabClosed: (Int) -> Unit,
        val onTabDuplicated: (Int) -> Unit = {},
        val onTabMoved: (Int, Int) -> Unit = { _, _ -> },
        val onCloseAllClicked: () -> Unit = {},
        val onPinTab: (Int) -> Unit = {},
        val onUnpinTab: (Int) -> Unit = {},
        val onRetryTab: (Int) -> Unit = {},
        val onMoveSingleRequest: (Int) -> Unit = {},
        val onMoveBatchRequest: (List<Int>) -> Unit = {},
        val pinnedEntries: List<WorkspaceManager.SharedPinEntry> = emptyList(),
        val onOpenPin: (String) -> Unit = {},
        val isPrivateWorkspace: Boolean = false,
        val initialSwitcherMode: String = AppPreferences.DEFAULT_TAB_SWITCHER_MODE,
        val activeTabId: String? = null,
        val onSwitcherModeChanged: (String) -> Unit = {},
        val onDismissed: () -> Unit = {},
        val privatePreviewsSecure: Boolean = true,
        val workspaces: List<com.flowlynx.browser.workspaces.Workspace> = emptyList(),
        val workspaceId: java.util.UUID? = null,
        val currentPins: () -> List<WorkspaceManager.SharedPinEntry> = { pinnedEntries },
        val currentActiveId: () -> String? = { activeTabId },
        val workspaceName: String = "Tabs",
        val isCurrentOwner: () -> Boolean = { true },
        val onWorkspaceSelected: (java.util.UUID) -> Unit = {},
        val onManageWorkspaces: (Boolean) -> Unit = {},
        val onPageHandoff: () -> Unit = {},
        val onPageReturnStarted: () -> Unit = {},
        val historyProvider: (java.util.UUID) -> com.flowlynx.browser.history.HistoryInspector.HistorySnapshot = {
            com.flowlynx.browser.history.HistoryInspector.HistorySnapshot(emptyList(), 0)
        },
        val onEditWorkspace: (java.util.UUID) -> Unit = {},
        val onEnterPrivateMode: () -> Unit = {},
        val onCreatePrivateWorkspace: () -> Unit = {},
        val onOpenSearchTab: (java.util.UUID, java.util.UUID) -> Boolean = { _, _ -> true },
        val onOpenHistoryUrl: (String) -> Boolean = { true },
        val onBatchClose: (List<java.util.UUID>) -> Unit = { ids ->
            ids.asReversed().forEach { id ->
                val index = tabs.indexOfFirst { it.id == id && !it.pendingDelete && !it.pendingDismiss }
                if (index >= 0) onTabClosed(index)
            }
        },
        val onDirectMoveToWorkspace: (java.util.UUID, java.util.UUID) -> Unit = { _, _ -> },
        val onOpenHistory: () -> Unit = {},
        val onOpenExtensions: () -> Unit = {},
        val onOpenSettings: () -> Unit = {},
        val extensionCount: Int = 0,
        val historyCount: Int = 0,
        val extensionCountProvider: () -> Int = { extensionCount },
        val historyCountProvider: () -> Int = { historyCount },
        val hasPendingPrivateHoldsProvider: () -> Boolean = { false },
        val themeMode: String = AppPreferences.DEFAULT_THEME_MODE,
        val extraExpressiveRadii: Boolean = AppPreferences.DEFAULT_EXTRA_EXPRESSIVE_RADII,
    )

    constructor(
        tabs: List<Tab>,
        onTabSelected: (Int) -> Unit,
        onNewTabClicked: () -> Unit,
        onTabClosed: (Int) -> Unit,
        onTabDuplicated: (Int) -> Unit = {},
        onTabMoved: (Int, Int) -> Unit = { _, _ -> },
        onCloseAllClicked: () -> Unit = {},
        onPinTab: (Int) -> Unit = {},
        onUnpinTab: (Int) -> Unit = {},
        onRetryTab: (Int) -> Unit = {},
        onMoveSingleRequest: (Int) -> Unit = {},
        onMoveBatchRequest: (List<Int>) -> Unit = {},
        pinnedEntries: List<WorkspaceManager.SharedPinEntry> = emptyList(),
        onOpenPin: (String) -> Unit = {},
        isPrivateWorkspace: Boolean = false,
        initialSwitcherMode: String = AppPreferences.DEFAULT_TAB_SWITCHER_MODE,
        activeTabId: String? = null,
        onSwitcherModeChanged: (String) -> Unit = {},
        onDismissed: () -> Unit = {},
        privatePreviewsSecure: Boolean = true,
        workspaces: List<com.flowlynx.browser.workspaces.Workspace> = emptyList(),
        workspaceId: java.util.UUID? = null,
        currentPins: () -> List<WorkspaceManager.SharedPinEntry> = { pinnedEntries },
        currentActiveId: () -> String? = { activeTabId },
        workspaceName: String = "Tabs",
        isCurrentOwner: () -> Boolean = { true },
        onWorkspaceSelected: (java.util.UUID) -> Unit = {},
        onManageWorkspaces: (Boolean) -> Unit = {},
    ) : this(Presentation(
        tabs = tabs,
        onTabSelected = onTabSelected,
        onNewTabClicked = onNewTabClicked,
        onTabClosed = onTabClosed,
        onTabDuplicated = onTabDuplicated,
        onTabMoved = onTabMoved,
        onCloseAllClicked = onCloseAllClicked,
        onPinTab = onPinTab,
        onUnpinTab = onUnpinTab,
        onRetryTab = onRetryTab,
        onMoveSingleRequest = onMoveSingleRequest,
        onMoveBatchRequest = onMoveBatchRequest,
        pinnedEntries = pinnedEntries,
        onOpenPin = onOpenPin,
        isPrivateWorkspace = isPrivateWorkspace,
        initialSwitcherMode = initialSwitcherMode,
        activeTabId = activeTabId,
        onSwitcherModeChanged = onSwitcherModeChanged,
        onDismissed = onDismissed,
        privatePreviewsSecure = privatePreviewsSecure,
        workspaces = workspaces,
        workspaceId = workspaceId,
        currentPins = currentPins,
        currentActiveId = currentActiveId,
        workspaceName = workspaceName,
        isCurrentOwner = isCurrentOwner,
        onWorkspaceSelected = onWorkspaceSelected,
        onManageWorkspaces = onManageWorkspaces,
    ))

    private var presentation by androidx.compose.runtime.mutableStateOf(initialPresentation)
    private var closing by mutableStateOf(false)
    internal val isClosing get() = closing
    private val previewBounds = mutableMapOf<java.util.UUID, Rect>()
    private var previewBoundsRevision by mutableIntStateOf(0)
    private val previewLayouts = mutableSetOf<java.util.UUID>()
    private fun isSystemDarkUi(): Boolean = context?.resources?.configuration?.uiMode
        ?.and(android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES

    private fun isPresentationPrivate(target: Presentation = presentation): Boolean =
        target.isPrivateWorkspace || target.workspaces.any { it.id == target.workspaceId && it.isPrivate }

    private fun themeForPresentation(target: Presentation = presentation): String =
        target.workspaces.firstOrNull { it.id == target.workspaceId }?.theme
            ?: com.flowlynx.browser.workspaces.WorkspaceTheme.THEME_SYSTEM

    private fun isResolvedDarkUi(target: Presentation = presentation): Boolean =
        com.flowlynx.ui.theme.resolveDarkTheme(target.themeMode, isSystemDarkUi())

    private fun baseColor(target: Presentation = presentation): Int =
        com.flowlynx.ui.theme.surfaceColorForTheme(
            theme = themeForPresentation(target),
            isPrivate = isPresentationPrivate(target),
            darkTheme = isResolvedDarkUi(target),
        )

    private fun syncDialogSystemBars(win: android.view.Window? = dialog?.window, target: Presentation = presentation) {
        val window = win ?: return
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        val lightBars = !isPresentationPrivate(target) && !isResolvedDarkUi(target)
        // Keep the native dialog window transparent so the live GeckoView webpage
        // remains visible underneath until the Compose backdrop & hero card animate in.
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        window.decorView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }
    }

    private fun clearPageBackground(
        target: Presentation = presentation,
        win: android.view.Window? = dialog?.window,
    ) {
        win?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        win?.decorView?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
    }
    private var motionTabId by mutableStateOf(initialPresentation.activeTabId?.let { runCatching { java.util.UUID.fromString(it) }.getOrNull() })
    private var motionBitmap by mutableStateOf<android.graphics.Bitmap?>(null)
    private var motionTarget by mutableStateOf<Rect?>(null)
    private var canvasOrigin by mutableStateOf(Offset.Zero)
    private var windowOrigin by mutableStateOf(Offset.Zero)
    private val heroProgressState = mutableFloatStateOf(
        initialScrubProgress?.let(OverviewMotion::clampProgress) ?: 0f,
    )
    private var scrubControlled by mutableStateOf(initialScrubProgress != null)
    /** Explicit overlay lifetime: spring overshoot must never hide/show the snapshot. */
    private var heroOverlayActive by mutableStateOf(false)

    internal fun heroProgress(): Float = OverviewMotion.clampProgress(heroProgressState.floatValue)
    internal fun rawHeroProgress(): Float = heroProgressState.floatValue
    internal val isScrubControlled: Boolean get() = scrubControlled

    /** Live 1:1 scrub progress from the Phone dock gesture. */
    internal fun setScrubProgress(progress: Float) {
        if (closing || retired) return
        if (context?.let(OverviewMotion::enabled) == false) {
            heroProgressState.floatValue = 0f
            heroOverlayActive = false
            return
        }
        scrubControlled = true
        heroProgressState.floatValue = OverviewMotion.clampProgress(progress)
        if (!heroOverlayActive && motionBitmap != null && motionTarget != null) heroOverlayActive = true
    }

    /** Release committed: spring the existing progress to the settled card. */
    internal fun commitScrub() {
        if (closing || retired) return
        scrubControlled = false
    }
    private fun snapshotFor(id: java.util.UUID): android.graphics.Bitmap? {
        val tab = presentation.tabs.firstOrNull { it.id == id && !it.pendingDelete && !it.pendingDismiss } ?: return null
        if (tab.session == null || !tab.previewDocumentReady || tab.certBlocked || tab.isCrashed || tab.restoreFailed || tab.loadFailed) return null
        if (tab.isPrivate || presentation.isPrivateWorkspace) {
            val flags = dialog?.window?.attributes?.flags ?: return null
            if (!presentation.privatePreviewsSecure || flags and android.view.WindowManager.LayoutParams.FLAG_SECURE == 0) return null
        }
        return TabPreviewCache.get(id)
    }
    internal var pageCardFrame: Rect? = null
        private set
    internal var pageCardRunning: Boolean = false
        private set
    private val contentScale = Animatable(.96f)
    internal val contentScaleValue get() = contentScale.value
    internal val contentAlphaValue get() = heroProgress()
    private var retired = false
    private var selectorIndex = 0
    private var selectorOffset = 0
    @Volatile internal var workspaceTransitionRunning: Boolean = false
        private set
    /** Rebinding clears transient Compose search/filter/selection state. */
    private var rebindRevision by mutableIntStateOf(0)
    /** Monotonic Ctrl+K/header search request consumed by the Compose surface. */
    private var searchRequestRevision by mutableIntStateOf(0)
    /** Pending initial/open request survives deferred creation and rebind. */
    private var pendingSearchOpen by mutableStateOf(false)
    private var handledCrossSearchChord = false

    /**
     * CAP-4: open and focus cross-workspace Tab Search. Safe to call before
     * the Compose view attaches (the initial request is consumed on first
     * composition) and while the overview is already open.
     */
    fun openCrossWorkspaceSearch() {
        if (retired || closing) return
        pendingSearchOpen = true
        searchRequestRevision++
    }

    /** Dialog-window Ctrl/Cmd+K handling; consumes only chord events we handle. */
    private fun handleCrossSearchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode != android.view.KeyEvent.KEYCODE_K ||
            !(event.isCtrlPressed || event.isMetaPressed)) return false
        return when (event.action) {
            android.view.KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount != 0 || retired || closing) return false
                handledCrossSearchChord = true
                openCrossWorkspaceSearch()
                true
            }
            android.view.KeyEvent.ACTION_UP -> {
                if (!handledCrossSearchChord) return false
                handledCrossSearchChord = false
                true
            }
            else -> false
        }
    }
    private val tabs get() = presentation.tabs
    private val onTabSelected get() = presentation.onTabSelected
    private val onNewTabClicked get() = presentation.onNewTabClicked
    private val onTabClosed get() = presentation.onTabClosed
    private val onTabDuplicated get() = presentation.onTabDuplicated
    private val onTabMoved get() = presentation.onTabMoved
    private val onCloseAllClicked get() = presentation.onCloseAllClicked
    private val onPinTab get() = presentation.onPinTab
    private val onUnpinTab get() = presentation.onUnpinTab
    private val onRetryTab get() = presentation.onRetryTab
    private val onMoveSingleRequest get() = presentation.onMoveSingleRequest
    private val onMoveBatchRequest get() = presentation.onMoveBatchRequest
    private val pinnedEntries get() = presentation.pinnedEntries
    private val onOpenPin get() = presentation.onOpenPin
    private val isPrivateWorkspace get() = presentation.isPrivateWorkspace
    private val activeTabId get() = presentation.activeTabId
    private val onSwitcherModeChanged get() = presentation.onSwitcherModeChanged
    private val onDismissed get() = presentation.onDismissed
    private val privatePreviewsSecure get() = presentation.privatePreviewsSecure
    private val workspaces get() = presentation.workspaces
    val workspaceId get() = presentation.workspaceId
    private val currentPins get() = presentation.currentPins
    private val currentActiveId get() = presentation.currentActiveId
    private val workspaceName get() = presentation.workspaceName
    private val isCurrentOwner get() = presentation.isCurrentOwner
    private val onWorkspaceSelected get() = presentation.onWorkspaceSelected
    private val onManageWorkspaces get() = presentation.onManageWorkspaces

    /** Rebind one native overview window; old callback owners retire before publication. */
    fun updatePresentation(next: Presentation): Boolean {
        if (retired || closing || !isAdded || isRemoving || dialog?.isShowing != true || parentFragmentManager.isStateSaved) return false
        if (next.privatePreviewsSecure && (next.isPrivateWorkspace || next.tabs.any { it.isPrivate })) {
            dialog?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            dialog?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
        selectedIds.clear(); selectionMode = false; filterQuery = ""
        previewBounds.clear()
        previewLayouts.clear()
        presentation = next
        clearPageBackground(next)
        syncDialogSystemBars(target = next)
        motionBitmap = null
        motionTarget = null
        heroOverlayActive = false
        scrubControlled = false
        heroProgressState.floatValue = 1f
        motionTabId = next.activeTabId?.let { runCatching { java.util.UUID.fromString(it) }.getOrNull() }
        coordinatorRevision++
        rebindRevision++
        if (!pendingSearchOpen) searchRequestRevision = 0
        return true
    }

    override fun getTheme(): Int = com.flowlynx.R.style.ThemeOverlay_Flowlynx_TabOverview

    override fun onCreateDialog(savedInstanceState: Bundle?): android.app.Dialog =
        object : com.google.android.material.bottomsheet.BottomSheetDialog(requireContext(), getTheme()) {
            override fun onAttachedToWindow() {
                super.onAttachedToWindow()
                findViewById<View>(com.google.android.material.R.id.container)?.apply {
                    fitsSystemWindows = false
                    setPadding(0, 0, 0, 0)
                }
                findViewById<View>(com.google.android.material.R.id.coordinator)?.apply {
                    fitsSystemWindows = false
                    setPadding(0, 0, 0, 0)
                }
                findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.apply {
                    background = null
                    setPadding(0, 0, 0, 0)
                    layoutParams = layoutParams.apply {
                        width = ViewGroup.LayoutParams.MATCH_PARENT
                        height = ViewGroup.LayoutParams.MATCH_PARENT
                    }
                    androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(this, null)
                }
                behavior.maxWidth = ViewGroup.LayoutParams.MATCH_PARENT
                behavior.isDraggable = false
                behavior.skipCollapsed = true
                behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
                syncDialogSystemBars(window, presentation)
                window?.decorView?.post {
                    if (isAdded) syncDialogSystemBars(window, presentation)
                }
            }

            override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
                if (this@TabsSheet.handleCrossSearchKeyEvent(event)) return true
                return super.dispatchKeyEvent(event)
            }

            override fun cancel() {
                // A completed drag already supplied its exit motion. Ordinary cancellation
                // keeps the window until the Compose close has finished.
                if (this@TabsSheet.isAdded && this@TabsSheet.view != null &&
                    behavior.state != com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_HIDDEN &&
                    OverviewMotion.enabled(context)) this@TabsSheet.dismiss()
                else super.cancel()
            }
        }.also {
            // Expand before the first native layout; setting this after show can
            // start a second, independent slide underneath the page/card motion.
            it.behavior.skipCollapsed = true
            it.behavior.isDraggable = false
            it.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
            // This native dialog resizes its content for IME; Compose must not
            // subtract the same IME inset again inside that resized viewport.
            it.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            (it as? androidx.activity.ComponentDialog)?.onBackPressedDispatcher?.addCallback(this,
                object : androidx.activity.OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() { dismiss() }
                })
            if (privatePreviewsSecure && (isPrivateWorkspace || tabs.any { tab -> tab.isPrivate })) {
                it.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                it.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            }
            clearPageBackground(presentation, it.window)
            syncDialogSystemBars(it.window, presentation)
        }

    /**
     * Spec 4.1 dual-mode state: global Compact List / Visual Cards choice,
     * sanitized on init (unknown/blank -> COMPACT_LIST). Selection anchors
     * ([selectedIds], [selectionMode]) are never cleared by a mode toggle.
     */
    private var switcherMode: String =
        AppPreferences.sanitizeTabSwitcherMode(initialPresentation.initialSwitcherMode)

    companion object {
        /** Cross-fade budget: <=100 ms, 0 ms under reduced motion. */
        const val CROSSFADE_MS = 80L

        /** Tap-select sheet dismiss budget: <=100 ms, 0 ms reduced motion. */
        const val TAP_SELECT_DISMISS_MS = 100L

        /** Compact row density: fixed minimum height for scanability. */
        const val COMPACT_ROW_MIN_HEIGHT_DP = 48

        /** Extra height per wrapped text line inside a dense compact row. */
        const val COMPACT_EXTRA_LINE_DP = 20

        /** Horizontal swipe-to-dismiss fraction of row width. */
        const val DISMISS_FRACTION = 0.4f

        /** Rows visible without scroll on 6-in 1080p baseline. */
        const val VISIBLE_ROWS_WITHOUT_SCROLL = 7

        /** Inter-row spacing used for the bounded scroll viewport math. */
        const val ROW_SPACING_DP = 8

        /** Font scale above which compact rows reflow to two lines. */
        const val LARGE_FONT_SCALE = 1.3f

        fun crossfadeDurationMs(reducedMotion: Boolean): Long =
            if (reducedMotion) 0L else CROSSFADE_MS

        fun tapSelectDismissMs(reducedMotion: Boolean): Long =
            if (reducedMotion) 0L else TAP_SELECT_DISMISS_MS

        /** Snap-back budget reuses the dismiss budget: 100 ms, 0 ms reduced. */
        fun snapBackDurationMs(reducedMotion: Boolean): Long =
            tapSelectDismissMs(reducedMotion)

        /**
         * Reduced motion honors both the animator scale and the system
         * transition-animation scale (plus their unreadable/absent states).
         * Either signal at 0 ms renders 0 ms transitions.
         */
        fun isReducedMotionScales(animatorScale: Float?, transitionScale: Float?): Boolean =
            animatorScale == 0f || transitionScale == 0f

        /** Wide (>= 600 dp) presents the same controls as a side sheet. */
        fun isWideLayout(widthDp: Int): Boolean = widthDp >= 600

        /**
         * Neutral item label: title when present, else domain-only fallback,
         * else "New Tab". Never the full URL/query.
         */
        fun neutralLabel(title: String, domainFallback: String): String =
            when {
                title.isNotBlank() -> title
                domainFallback.isNotBlank() -> domainFallback
                else -> "New Tab"
            }

        /**
         * Neutral domain-initial fallback glyph (no network fetch, no bitmap).
         * Prefers the domain initial, then title initial, else "N".
         */
        fun fallbackInitial(title: String, domainFallback: String): String {
            val fromDomain = com.flowlynx.browser.history.GlobalHistoryPolicy.avatarLetterForHost(domainFallback)
            if (fromDomain != null) {
                return fromDomain
            }
            val fromTitle = title.trim().firstOrNull()
            if (fromTitle != null && fromTitle.isLetterOrDigit()) {
                return fromTitle.uppercaseChar().toString()
            }
            return "N"
        }

        /** 40% width dismissal threshold in px for a row of [widthPx]. */
        fun dismissThresholdPx(widthPx: Int): Float =
            (widthPx.coerceAtLeast(0) * DISMISS_FRACTION)

        /** True when a horizontal drag of [dxPx] passes the 40% threshold. */
        fun shouldDismissBySwipe(dxPx: Float, widthPx: Int): Boolean {
            if (widthPx <= 0) return false
            if (!dxPx.isFinite()) return false
            return kotlin.math.abs(dxPx) >= dismissThresholdPx(widthPx)
        }

        /** Compact rows stay single-line until >130% font scale, then 2 lines. */
        fun maxLinesForFontScale(fontScale: Float): Int =
            if (fontScale > LARGE_FONT_SCALE) 2 else 1

        /** True once a drag is horizontal-dominant past touch slop. */
        fun shouldStartSwipe(dxPx: Float, dyPx: Float, slopPx: Int): Boolean {
            if (!dxPx.isFinite() || !dyPx.isFinite()) return false
            val ax = kotlin.math.abs(dxPx)
            return ax > slopPx.coerceAtLeast(0).toFloat() && ax > kotlin.math.abs(dyPx)
        }

        /** True once vertical motion dominates an in-progress swipe: bail out. */
        fun shouldBailToVertical(dxPx: Float, dyPx: Float, slopPx: Int): Boolean {
            if (!dxPx.isFinite() || !dyPx.isFinite()) return false
            val ay = kotlin.math.abs(dyPx)
            return ay > slopPx.coerceAtLeast(0).toFloat() && ay > kotlin.math.abs(dxPx)
        }

        /** Clamp row translation to +-one row width so rows can't be flung off. */
        fun clampSwipeTranslation(dxPx: Float, widthPx: Int): Float {
            if (!dxPx.isFinite()) return 0f
            if (widthPx <= 0) return dxPx
            val w = widthPx.toFloat()
            return dxPx.coerceIn(-w, w)
        }

        /**
         * Resolve a stable tab UUID to its current backing index at gesture
         * completion. Returns -1 when the tab is gone or hidden (pending
         * delete/dismiss): the caller snaps back instead of closing.
         */
        fun resolveBackingIndex(
            backingIds: List<String>,
            hiddenIds: Set<String>,
            tabId: String,
        ): Int {
            val index = backingIds.indexOf(tabId)
            if (index == -1 || tabId in hiddenIds) return -1
            return index
        }

        /** Reorder guard: both visible indices must be in range. */
        fun isValidReorder(fromVisible: Int, toVisible: Int, size: Int): Boolean {
            if (size <= 1) return false
            if (fromVisible !in 0 until size) return false
            if (toVisible !in 0 until size) return false
            return fromVisible != toVisible
        }

        /** Estimated compact row height: 48 dp single-line, +20 dp per wrap. */
        fun compactRowHeightDp(maxLines: Int): Int =
            COMPACT_ROW_MIN_HEIGHT_DP + ((maxLines - 1).coerceAtLeast(0) * COMPACT_EXTRA_LINE_DP)

        /**
         * Bounded scroll viewport height (dp) showing >=7 full rows without
         * scrolling. Scales with the applied max-lines so 7 two-line rows
         * still fit above 130% font; at 200% scale rows may outgrow the
         * estimate and fewer rows are allowed. Null when everything fits.
         */
        fun rowsViewportHeightDp(visibleCount: Int, maxLines: Int = 1): Int? =
            if (visibleCount > VISIBLE_ROWS_WITHOUT_SCROLL) {
                VISIBLE_ROWS_WITHOUT_SCROLL * (compactRowHeightDp(maxLines) + ROW_SPACING_DP)
            } else {
                null
            }

        /** TalkBack Close action label with the same tab-count suffix as rows. */
        fun closeActionLabel(label: String, countSuffix: String): String =
            "Close tab $label, $countSuffix"

        /**
         * Spec 4.3 honest card status from residency + recovery quality.
         * Residency is never conflated with recovery quality: a live session
         * is Active, a suspended tab with a checkpoint is Suspended, a
         * suspended tab with only a safe URL Will reload, and a fresh tab
         * with no recovery info is Suspended (no reload promised, no
         * preserved-form claim).
         */
        fun cardStatusText(hasSession: Boolean, quality: RecoveryQuality): String =
            when {
                hasSession -> "Active"
                quality == RecoveryQuality.CHECKPOINT -> "Suspended"
                quality == RecoveryQuality.RELOAD_ONLY -> "Will reload"
                else -> "Suspended"
            }

        /**
         * Spec 4.3 preview-slot decision: domain label plus neutral fallback
         * icon renders immediately on cache miss, eviction, or post-restart
         * (no retry loop), and private bitmaps never render unless the host
         * enforced FLAG_SECURE first.
         */
        fun shouldShowCardFallback(
            hasPreview: Boolean,
            isPrivate: Boolean,
            secureEnforced: Boolean,
        ): Boolean {
            if (isPrivate && !secureEnforced) return true
            return !hasPreview
        }

        /** TalkBack card announcement: identity, recovery status, order. */
        fun cardContentDescription(
            label: String,
            status: String,
            positionOneBased: Int,
            count: Int,
            isActive: Boolean,
        ): String {
            val verb = if (isActive) "Selected" else "Select"
            return "$verb tab $label, $status, tab $positionOneBased of $count"
        }

        /** TalkBack Move Up/Down action label with the tab-count suffix. */
        fun moveActionLabel(label: String, countSuffix: String, up: Boolean): String =
            "Move tab $label ${if (up) "up" else "down"}, $countSuffix"

        // --- Spec 4.4 transient filter + organization guards (pure-JVM). ---
        //
        // Filtering is local, case-insensitive substring on volatile
        // titles/domains, transient (never persisted/logged), and survives
        // mode toggle within the surface. Close All always targets the whole
        // active workspace, never the filtered subset. Filtered reorder stays
        // disabled until the filter clears (no unambiguous before/after
        // anchors while filtered).

        /** Accessible empty-results text; copy-free, no browsing data. */
        const val FILTER_EMPTY_MESSAGE: String = "No matching tabs"

        /** Accessible search field description. */
        const val FILTER_HINT: String = "Search tabs"

        /** Hard cap shared by the search field LengthFilter and sanitize. */
        const val FILTER_MAX_LENGTH: Int = 200

        /** View tag for the transient search field (focus-restore lookup). */
        const val SEARCH_INPUT_TAG: String = "tabs_sheet_search_input"

        /** Volatile-only sanitization: trim + bound length, never persisted/logged. */
        fun sanitizeFilterQuery(raw: String?): String {
            if (raw.isNullOrEmpty()) return ""
            return raw.trim().take(FILTER_MAX_LENGTH)
        }

        /** True when a non-blank filter is active. */
        fun isFilterActive(query: String): Boolean = query.trim().isNotEmpty()

        /**
         * Local real-time match: case-insensitive substring on volatile
         * title or domain. Blank query matches everything (Clear restores).
         * Locale.ROOT so casing never depends on the device language.
         */
        fun matchesTabFilter(title: String, domain: String, query: String): Boolean {
            val q = query.trim().lowercase(Locale.ROOT)
            if (q.isEmpty()) return true
            return title.lowercase(Locale.ROOT).contains(q) ||
                domain.lowercase(Locale.ROOT).contains(q)
        }

        /** Pinned-section match on volatile domain label or owner name. */
        fun matchesPinnedFilter(domainLabel: String, ownerName: String, query: String): Boolean {
            val q = query.trim().lowercase(Locale.ROOT)
            if (q.isEmpty()) return true
            return domainLabel.lowercase(Locale.ROOT).contains(q) ||
                ownerName.lowercase(Locale.ROOT).contains(q)
        }

        /**
         * Filtered-reorder guard: reorder is allowed only with no active
         * filter. While filtered, positions lack unambiguous before/after
         * anchors, so controls stay disabled until the filter clears.
         */
        fun canReorderWhileFiltered(query: String): Boolean = query.trim().isEmpty()

        /**
         * Accessible empty-results message when a filter is active but
         * nothing matches. Null when no message should show (no filter, or
         * at least one match). Never includes browsing data.
         */
        fun filterEmptyMessage(filteredCount: Int, query: String): String? {
            if (!isFilterActive(query)) return null
            if (filteredCount != 0) return null
            return FILTER_EMPTY_MESSAGE
        }

        /** Close All scope: always the whole active workspace, never filtered matches. */
        fun isCloseAllScopedToFilter(): Boolean = false

        /** Close All visibility: whole-workspace count, never the filtered subset. */
        fun shouldShowCloseAll(visibleCount: Int): Boolean = visibleCount > 0

        /**
         * Close All TalkBack scope cue. The visible label stays "Close All";
         * while filtering the description discloses whole-workspace scope.
         */
        fun closeAllContentDescription(filterActive: Boolean): String =
            if (filterActive) {
                "Close all tabs in this workspace, including tabs hidden by search"
            } else {
                "Close all tabs in this workspace"
            }

        /**
         * Volatile domain label for one URL: safe-URL host or empty. Never
         * the full URL/query, never persisted. The exact composition the
         * sheet rows, cards, and filter share.
         */
        fun domainLabelForUrl(currentUrl: String): String {
            if (currentUrl.isBlank()) return ""
            return runCatching {
                SafeNavigationUrl.domainLabel(
                    SafeNavigationUrl.produce(currentUrl),
                )
            }.getOrDefault("")
        }

        /** Filtered subset preserving stable order; blank query returns all. */
        fun applyTabFilter(inputs: List<TabFilterInput>, query: String): List<TabFilterInput> {
            if (!isFilterActive(query)) return inputs
            return inputs.filter { matchesTabFilter(it.title, it.domain, query) }
        }
    }

    /** Data-only filter input so the matrix stays unit-testable. */
    data class TabFilterInput(
        val title: String,
        val domain: String,
    )

    /** Transient batch selection keyed by stable tab UUIDs; never persisted. */
    private val selectedIds = LinkedHashSet<String>()

    /** Explicit `Select tabs` mode; tapping toggles selection without opening. */
    private var selectionMode: Boolean = false

    /**
     * Spec 4.4 transient filter query: volatile RAM-only, never persisted,
     * logged, or written to saved state. Survives Compact<->Cards toggle
     * (switchMode never clears it) and Clear restores the full list.
     */
    private var filterQuery: String = ""

    private var rootLayout: LinearLayout? = null
    internal var rowsScroller: android.widget.ScrollView? = null
    internal var cardsScroller: android.widget.ScrollView? = null
    private var density: Float = 1f

    /** TalkBack action ids per tab UUID ("$tabId:close/up/down"); test-visible. */
    internal val rowActionIds = mutableMapOf<String, Int>()

    /** Selection/scroll anchors preserved across mode cross-fades. */
    private var anchoredScrollY: Int = 0

    @SuppressLint("ResourceType")
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        androidx.compose.ui.platform.ComposeView(requireContext()).apply {
            isSaveEnabled = false
            clearPageBackground(presentation)
            if (presentation.pageViewport != null) {
                motionBitmap = motionTabId?.let(::snapshotFor)
                if (motionBitmap != null && OverviewMotion.enabled(requireContext())) {
                    heroOverlayActive = true
                }
            }
            setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val current = presentation
                val motion = rememberOverviewMotionEnabled()
                val focus = LocalFocusManager.current
                val dockIndicatorMemory = remember { WorkspaceDockIndicatorMemory() }
                val radius20Px = with(LocalDensity.current) {
                    PageCardGeometry.PREVIEW_CORNER_RADIUS_DP.dp.toPx()
                }
                LaunchedEffect(current.workspaceId) { focus.clearFocus(force = true) }
                // Scrub can be shown before its bounded capture lands; adopt the
                // snapshot as soon as both the bitmap and card geometry exist.
                LaunchedEffect(scrubControlled, motion, current.workspaceId) {
                    if (!scrubControlled || !motion || closing) return@LaunchedEffect
                    if (current.pageViewport == null) return@LaunchedEffect
                    snapshotFlow {
                        Triple(TabPreviewCache.revision, previewBoundsRevision, motionTabId)
                    }.collect {
                        if (retired || closing || !scrubControlled) return@collect
                        val id = motionTabId
                        val bitmap = id?.let(::snapshotFor)
                        val bounds = id?.let { previewBounds[it] }
                        if (bitmap == null || bounds == null) {
                            if (motionBitmap != null) motionBitmap = null
                            if (motionTarget != null) motionTarget = null
                            if (heroOverlayActive) heroOverlayActive = false
                            return@collect
                        }
                        // No late adoption once the scrub is already settled at the card.
                        if (heroProgress() >= 1f) return@collect
                        if (motionBitmap !== bitmap) motionBitmap = bitmap
                        if (motionTarget != bounds) motionTarget = bounds
                        if (!heroOverlayActive) heroOverlayActive = true
                    }
                }
                LaunchedEffect(closing, motion, current.workspaceId, scrubControlled) {
                    val viewport = current.pageViewport
                    val id = motionTabId
                    if (scrubControlled) {
                        contentScale.snapTo(1f)
                        if (!motion) {
                            // Reduced-motion observer reset: leave scrub control and
                            // settle cleanly on the normal instant final-state path.
                            scrubControlled = false
                            heroOverlayActive = false
                            motionBitmap = null
                            motionTarget = null
                            heroProgressState.floatValue = if (closing) 0f else 1f
                            if (!closing) clearPageBackground()
                        }
                        return@LaunchedEffect
                    }
                    if (motion && !closing && viewport != null && id != null) {
                        if (heroProgressState.floatValue <= 0f) {
                            if (motionBitmap == null) motionBitmap = motionTabId?.let(::snapshotFor)
                            if (motionBitmap != null) {
                                heroOverlayActive = true
                                kotlinx.coroutines.withTimeoutOrNull(320L) {
                                    snapshotFlow {
                                        previewBoundsRevision; coordinatorRevision
                                        id in previewLayouts || motionTabId != id ||
                                            current.tabs.none { it.id == id && !it.pendingDelete && !it.pendingDismiss }
                                    }.first { it }
                                }
                                motionTarget = previewBounds[id]
                                if (motionTarget == null || snapshotFor(id) == null) {
                                    motionBitmap = null
                                    motionTarget = null
                                    heroOverlayActive = false
                                }
                            }
                        } else if (motionBitmap == null && heroProgress() < 1f) {
                            // Commit from a scrub may land just before a late capture.
                            val late = snapshotFor(id)
                            if (late != null && previewBounds[id] != null) {
                                motionBitmap = late
                                motionTarget = previewBounds[id]
                            }
                        }
                        heroOverlayActive = motionBitmap != null && motionTarget != null
                    }
                    if (!motion) heroOverlayActive = false
                    val target = if (closing) 0f else 1f
                    val scaleTarget = if (closing) 1.035f else 1f
                    if (motion) {
                        val morph = motionBitmap != null && motionTarget != null && viewport != null
                        coroutineScope {
                            launch {
                                animate(
                                    initialValue = heroProgressState.floatValue,
                                    targetValue = target,
                                    animationSpec = OverviewMotion.smoothSpring(),
                                ) { value, _ -> heroProgressState.floatValue = value }
                            }
                            launch {
                                if (morph) contentScale.snapTo(1f)
                                else {
                                    val duration = if (closing) OverviewMotion.EXIT_MS else OverviewMotion.ENTER_MS
                                    val easing = if (closing) OverviewMotion.EMPHASIZED_ACCELERATE else OverviewMotion.EMPHASIZED_DECELERATE
                                    contentScale.animateTo(scaleTarget, tween(duration, easing = easing))
                                }
                            }
                        }
                    } else {
                        heroProgressState.floatValue = target
                        contentScale.snapTo(1f)
                    }
                    if (closing) {
                        heroOverlayActive = false
                        if (isAdded && !parentFragmentManager.isStateSaved) finishAnimatedDismiss()
                    } else {
                        heroOverlayActive = false
                        motionBitmap = null
                        motionTarget = null
                        clearPageBackground()
                    }
                }
                com.flowlynx.ui.theme.Flowlynx_Theme(
                    isPrivate = isPresentationPrivate(current),
                    workspaceTheme = themeForPresentation(current),
                    themeMode = current.themeMode,
                    extraExpressiveRadii = current.extraExpressiveRadii,
                ) {
                    val bitmap = motionBitmap?.takeUnless { it.isRecycled }
                    @Suppress("UNUSED_VARIABLE") val geometryRevision = if (bitmap != null) previewBoundsRevision else 0
                    val target = if (bitmap != null) motionTarget else null
                    val source = current.pageViewport?.translate(-windowOrigin - canvasOrigin)
                    val morph = motion && bitmap != null && source != null && !source.isEmpty && target != null
                    // Keep the hero snapshot visible from Frame 1 (at source rect while p == 0)
                    // so the live webpage never flashes blank while waiting for target bounds.
                    val overlayVisible = motion && bitmap != null && source != null && !source.isEmpty && heroOverlayActive
                    val overviewHeroProgress: () -> Float =
                        if (morph || overlayVisible) {
                            { heroProgress() }
                        } else {
                            { 1f }
                        }
                    SideEffect { pageCardRunning = overlayVisible; if (!overlayVisible) pageCardFrame = null }
                    val background by animateColorAsState(androidx.compose.material3.MaterialTheme.colorScheme.surface,
                        tween(if (motion) OverviewMotion.WORKSPACE_MS else 0), label = "Overview background")
                    androidx.compose.material3.Surface(
                        androidx.compose.ui.Modifier.fillMaxSize().drawBehind {
                            val alpha = if (motion) {
                                (heroProgress() * 1.35f).coerceIn(0f, 1f)
                            } else if (closing) {
                                0f
                            } else {
                                1f
                            }
                            if (alpha > 0.001f) drawRect(background.copy(alpha = alpha))
                        }.onGloballyPositioned {
                            canvasOrigin = it.positionInWindow()
                            val location = IntArray(2)
                            dialog?.window?.decorView?.getLocationOnScreen(location)
                            windowOrigin = Offset(location[0].toFloat(), location[1].toFloat())
                        },
                        color = androidx.compose.ui.graphics.Color.Transparent,
                    ) {
                        com.flowlynx.browser.toolbar.SafeChromeOverlay(preferRight = false, avoidIme = false) {
                            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().clipToBounds()) {
                                val transition = updateTransition(current.workspaceId, label = "Overview workspace")
                                val running = transition.isRunning
                                SideEffect { workspaceTransitionRunning = running }
                                transition.AnimatedContent(
                                    modifier = androidx.compose.ui.Modifier.fillMaxSize().graphicsLayer {
                                        val p = heroProgress()
                                        val isTransitioning = motion && (overlayVisible || p < 0.999f || closing)
                                        // Only allocate an offscreen layer while alpha-compositing a transition;
                                        // settled scrolling stays on Auto so scrolling runs at full GPU speed.
                                        compositingStrategy = if (isTransitioning) {
                                            CompositingStrategy.Offscreen
                                        } else {
                                            CompositingStrategy.Auto
                                        }
                                        // Keep the incoming overview composed at 0.001f on Frame 1 so
                                        // preview bounds measure immediately without flashing visibly.
                                        alpha = if (motion) {
                                            if (overlayVisible && p == 0f) 0.001f else p
                                        } else if (closing) 0f else 1f
                                        val scale = if (motion && !morph && !overlayVisible) {
                                            if (scrubControlled) 0.96f + 0.04f * p else contentScale.value
                                        } else 1f
                                        scaleX = scale; scaleY = scale
                                    },
                                    contentKey = { it },
                                    transitionSpec = {
                                        val enterMs = if (motion) 230 else 0
                                        val exitMs = if (motion) 160 else 0
                                        (fadeIn(tween(enterMs, easing = OverviewMotion.EMPHASIZED_DECELERATE)) +
                                            scaleIn(
                                                tween(enterMs, easing = OverviewMotion.EMPHASIZED_DECELERATE),
                                                initialScale = .975f,
                                            )) togetherWith
                                            (fadeOut(tween(exitMs, easing = OverviewMotion.EMPHASIZED_ACCELERATE)) +
                                                scaleOut(
                                                    tween(exitMs, easing = OverviewMotion.EMPHASIZED_ACCELERATE),
                                                    targetScale = 1.015f,
                                                ))
                                    },
                                ) { workspace ->
                                    var previous by remember(workspace) { mutableStateOf(current) }
                                    SideEffect { if (workspace == current.workspaceId) previous = current }
                                    val binding = if (workspace == current.workspaceId) current else previous
                                    val active = binding === presentation && !closing
                                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()
                                        .then(if (active) androidx.compose.ui.Modifier else androidx.compose.ui.Modifier
                                            .clearAndSetSemantics { }.pointerInput(Unit) {
                                                awaitPointerEventScope {
                                                    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                                                }
                                            })) {
                                        RenderOverview(
                                            binding = binding,
                                            heroProgress = overviewHeroProgress,
                                            dockIndicatorMemory = dockIndicatorMemory,
                                            hiddenHeroTabId = if (overlayVisible) motionTabId else null,
                                        )
                                    }
                                }
                                com.flowlynx.browser.toolbar.SafeUndoHost(bottomClearance = 140.dp) { undoHost = it }
                            }
                        }
                        if (overlayVisible) PageCardSnapshot(bitmap!!, {
                            val page = current.pageViewport!!.translate(-windowOrigin - canvasOrigin)
                            val liveTarget = motionTabId?.let { previewBounds[it] } ?: motionTarget
                            val destination = liveTarget?.translate(-canvasOrigin) ?: page
                            PageCardGeometry.frame(page, destination, heroProgress()).also { if (!retired) pageCardFrame = it }
                        }, cornerRadius = {
                            PageCardGeometry.cornerRadius(heroProgress(), radius20Px)
                        })
                    }
                }
            }
        }

    @Composable
    private fun RenderOverview(
        binding: Presentation,
        heroProgress: () -> Float,
        dockIndicatorMemory: WorkspaceDockIndicatorMemory,
        hiddenHeroTabId: java.util.UUID? = null,
    ) {
        fun active() = !retired && isAdded && !isRemoving && dialog?.isShowing == true &&
            binding === presentation && !closing && binding.isCurrentOwner()
        fun withBoundTab(id: java.util.UUID, command: (Int) -> Unit) {
            if (!active()) return
            val index = binding.tabs.indexOfFirst { it.id == id && !it.pendingDelete && !it.pendingDismiss }
            if (index >= 0) command(index)
        }
        val secure = binding.privatePreviewsSecure && dialog?.window?.attributes?.flags?.let {
            it and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0
        } == true
        val safeName = if (!secure && (binding.isPrivateWorkspace || binding.workspaces.any { it.id == binding.workspaceId && it.isPrivate }))
            "Private workspace" else binding.workspaceName
        val registerCollapse = remember(binding) {
            { callback: (() -> Boolean)? -> if (binding === presentation) collapseWorkspaceList = callback }
        }
        // Never leak Shared Pins while the active presentation is Private,
        // including the outgoing standard layer during a workspace transition.
        val activePresentationPrivate = isPresentationPrivate(presentation)
        CompactTabOverview(binding.tabs, binding.currentActiveId(), safeName, binding.workspaces, binding.workspaceId,
            secure, if (activePresentationPrivate) emptyList() else binding.currentPins(),
            onWorkspace = { if (active()) binding.onWorkspaceSelected(it) },
            onManage = { if (active()) binding.onManageWorkspaces(it) },
            onSelect = { id -> withBoundTab(id) {
                motionTabId = id
                motionBitmap = snapshotFor(id)
                motionTarget = previewBounds[id]
                binding.onTabSelected(it)
                dismiss()
            } },
            onClose = { id -> withBoundTab(id, binding.onTabClosed) },
            onNew = { if (active()) { dismissNow(); binding.onNewTabClicked() } },
            onDismissOverview = { if (active()) dismiss() },
            onDuplicate = { id -> withBoundTab(id, binding.onTabDuplicated) },
            onPin = { id, pin -> withBoundTab(id, if (pin) binding.onPinTab else binding.onUnpinTab) },
            onRetry = { id -> withBoundTab(id, binding.onRetryTab) },
            onReorder = { id, direction ->
                if (active()) {
                    val visible = binding.tabs.filterNot { it.pendingDelete || it.pendingDismiss }
                    val from = visible.indexOfFirst { it.id == id }; val to = from + direction
                    if (from in visible.indices && to in visible.indices) binding.onTabMoved(from, to)
                }
            },
            onMove = { ids ->
                if (active()) {
                    val indices = ids.mapNotNull { id -> binding.tabs.indexOfFirst { it.id == id && !it.pendingDelete && !it.pendingDismiss }.takeIf { it >= 0 } }
                    if (indices.size == 1) binding.onMoveSingleRequest(indices[0]) else if (indices.isNotEmpty()) binding.onMoveBatchRequest(indices)
                }
            },
            onCloseAll = { if (active()) binding.onCloseAllClicked() },
            onOpenPin = { if (active()) { binding.onOpenPin(it); dismiss() } },
            onCollapseRegistration = registerCollapse,
            coordinatorRevision = coordinatorRevision,
            interactive = binding === presentation && !closing,
            selectorPosition = selectorIndex to selectorOffset,
            onPreviewBounds = { id, bounds ->
                if (binding === presentation && !closing) {
                    val next = bounds?.takeUnless { it.isEmpty }
                    val firstLayout = previewLayouts.add(id)
                    if (previewBounds[id] != next || firstLayout) {
                        if (next == null) previewBounds.remove(id) else previewBounds[id] = next
                        // Normal paging only records geometry. Recompose the overlay
                        // during a morph; never feed layout writes back into a scroll.
                        if (firstLayout || motionBitmap != null && id == motionTabId) previewBoundsRevision++
                    }
                }
            },
            onSelectorPositionChanged = { index, offset ->
                if (binding === presentation) { selectorIndex = index; selectorOffset = offset }
            },
            isPrivate = isPresentationPrivate(binding),
            heroProgress = heroProgress,
            historyProvider = binding.historyProvider,
            onEditWorkspace = { id -> if (active()) binding.onEditWorkspace(id) },
            onEnterPrivateMode = { if (active()) binding.onEnterPrivateMode() },
            onCreatePrivateWorkspace = { if (active()) binding.onCreatePrivateWorkspace() },
            onOpenSearchTab = { workspaceId, tabId ->
                if (active()) {
                    val accepted = binding.onOpenSearchTab(workspaceId, tabId)
                    if (accepted && !closing && binding === presentation) dismiss()
                }
            },
            onOpenHistoryUrl = { url ->
                if (active()) {
                    val accepted = binding.onOpenHistoryUrl(url)
                    if (accepted && !closing && binding === presentation) dismiss()
                }
            },
            searchRequestRevision = searchRequestRevision,
            rebindRevision = rebindRevision,
            indicatorMemory = dockIndicatorMemory,
            onSearchRequestConsumed = { if (binding === presentation) pendingSearchOpen = false },
            onBatchClose = { ids ->
                if (active()) {
                    val liveIds = ids.filter { id ->
                        binding.tabs.any { it.id == id && !it.pendingDelete && !it.pendingDismiss }
                    }
                    if (liveIds.isNotEmpty()) binding.onBatchClose(liveIds)
                }
            },
            onDirectMove = { tabId, destWorkspaceId ->
                if (active()) {
                    val live = binding.tabs.any { it.id == tabId && !it.pendingDelete && !it.pendingDismiss }
                    if (live) binding.onDirectMoveToWorkspace(tabId, destWorkspaceId)
                }
            },
            onOpenHistory = { if (active()) binding.onOpenHistory() },
            onOpenExtensions = { if (active()) binding.onOpenExtensions() },
            onOpenSettings = { if (active()) binding.onOpenSettings() },
            extensionCount = binding.extensionCountProvider(),
            historyCount = binding.historyCountProvider(),
            hasPendingPrivateHolds = binding.hasPendingPrivateHoldsProvider(),
            hiddenHeroTabId = hiddenHeroTabId,
        )
    }

    override fun dismiss() {
        if (closing) return
        if (!isAdded || view == null) { super.dismiss(); return }
        if (context?.let(OverviewMotion::enabled) != true) {
            scrubControlled = false
            heroOverlayActive = false
            presentation.onPageReturnStarted(); presentation.onPageHandoff(); super.dismiss(); return
        }
        if (heroProgress() >= 1f && motionBitmap == null) {
            motionTabId = presentation.currentActiveId()?.let { runCatching { java.util.UUID.fromString(it) }.getOrNull() }
        }
        if (motionBitmap == null) motionBitmap = motionTabId?.let(::snapshotFor)
        if (motionTarget == null) motionTarget = motionTabId?.let { previewBounds[it] }
        if (motionTarget == null || motionTabId?.let(::snapshotFor) == null) {
            motionBitmap = null
            motionTarget = null
        }
        heroOverlayActive = motionBitmap != null && motionTarget != null &&
            presentation.pageViewport != null
        scrubControlled = false
        presentation.onPageReturnStarted()
        closing = true
    }

    private fun finishAnimatedDismiss() { presentation.onPageHandoff(); super.dismiss() }

    internal var undoHost: android.widget.FrameLayout? = null
        private set

    private var coordinatorRevision by androidx.compose.runtime.mutableIntStateOf(0)
    fun refreshOwnedState() { coordinatorRevision++ }

    private var collapseWorkspaceList: (() -> Boolean)? = null
    fun collapseWorkspaceList(): Boolean = collapseWorkspaceList?.invoke() == true

    private fun withTab(id: java.util.UUID, command: (Int) -> Unit) {
        if (!isCurrentOwner()) return
        val index = tabs.indexOfFirst { it.id == id && !it.pendingDelete && !it.pendingDismiss }
        if (index >= 0) command(index)
    }

    private fun dpToPx(dp: Int): Int = (dp * density).toInt()

    override fun onStart() {
        super.onStart()
        dialog?.findViewById<View>(com.google.android.material.R.id.container)?.fitsSystemWindows = false
        dialog?.findViewById<View>(com.google.android.material.R.id.coordinator)?.fitsSystemWindows = false
        dialog?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.let { sheet ->
            sheet.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            sheet.layoutParams = sheet.layoutParams.apply {
                width = ViewGroup.LayoutParams.MATCH_PARENT
                height = ViewGroup.LayoutParams.MATCH_PARENT
            }
        }
        applyAdaptivePresentation()
        if (privatePreviewsSecure && (isPrivateWorkspace || tabs.any { it.isPrivate })) {
            dialog?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            dialog?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
        (dialog as? com.google.android.material.bottomsheet.BottomSheetDialog)?.behavior?.apply {
            maxWidth = ViewGroup.LayoutParams.MATCH_PARENT
            isDraggable = false
            state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }
    }

    override fun onDismiss(dialog: android.content.DialogInterface) {
        try {
            rootLayout?.animate()?.cancel()
        } catch (_: Exception) {
        }
        super.onDismiss(dialog)
        // Dismiss via handle/scrim/Back: focus returns to the invoker via
        // the host callback; selection is unchanged and no session spawns.
        try {
            onDismissed()
        } catch (_: Exception) {
        }
    }

    override fun onDestroyView() {
        retired = true
        scrubControlled = false
        heroOverlayActive = false
        motionBitmap = null
        motionTarget = null
        previewBounds.clear()
        previewLayouts.clear()
        if (dialog?.window?.decorView?.foreground !is PageSnapshotDrawable) clearPageBackground()
        pageCardFrame = null
        pageCardRunning = false
        workspaceTransitionRunning = false
        try {
            rootLayout?.animate()?.cancel()
        } catch (_: Exception) {
        }
        rootLayout = null
        undoHost = null
        rowsScroller = null
        cardsScroller = null
        super.onDestroyView()
    }

    /**
     * Spec 4.1 adaptive presentation: same controls in a side sheet at
     * >=600 dp (end-anchored, fixed width) while sidebar tabs stay
     * accessible underneath. Compact widths keep the bottom-sheet default.
     */
    private fun applyAdaptivePresentation() {
        try {
            val window = dialog?.window ?: return
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            window.setGravity(Gravity.FILL)
        } catch (_: Exception) {
        }
    }

    /** True when animator or transition scales request 0 ms transitions. */
    private fun isReducedMotion(): Boolean {
        return try {
            val resolver = requireContext().contentResolver
            val animator = android.provider.Settings.Global.getFloat(
                resolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
            val transition = android.provider.Settings.Global.getFloat(
                resolver,
                android.provider.Settings.Global.TRANSITION_ANIMATION_SCALE,
                1f,
            )
            isReducedMotionScales(animator, transition)
        } catch (_: Exception) {
            false
        }
    }

    /** Persist + cross-fade to the new mode, preserving anchors. */
    private fun switchMode(next: String) {
        // Anchor: keep batch selection + scroll position across the toggle.
        // Spec 4.4: filterQuery is volatile and survives the toggle untouched
        // (transitionModeState never assigns it).
        val currentScroll = try {
            rowsScroller?.scrollY ?: cardsScroller?.scrollY ?: rootLayout?.scrollY ?: 0
        } catch (_: Exception) {
            0
        }
        if (!transitionModeState(next)) return
        anchoredScrollY = currentScroll
        try {
            onSwitcherModeChanged(switcherMode)
        } catch (_: Exception) {
        }
        val duration = crossfadeDurationMs(isReducedMotion())
        val root = rootLayout
        if (root == null || duration <= 0L) {
            populate(restoreScrollY = anchoredScrollY)
            return
        }
        try {
            root.animate().alpha(0f).setDuration(duration / 2).withEndAction {
                populate(restoreScrollY = anchoredScrollY)
                try {
                    root.alpha = 0f
                    root.animate().alpha(1f).setDuration(duration / 2).start()
                } catch (_: Exception) {
                    root.alpha = 1f
                }
            }.start()
        } catch (_: Exception) {
            populate(restoreScrollY = anchoredScrollY)
        }
    }

    private fun populate(restoreScrollY: Int = 0) {
        val root = rootLayout ?: return
        val ctx = runCatching { requireContext() }.getOrNull() ?: return
        root.removeAllViews()
        rowsScroller = null
        cardsScroller = null
        rowActionIds.clear()
        @Suppress("ResourceType")
        val buildRows = {
            buildTabRows(ctx, root)
        }
        buildRows()
        if (restoreScrollY != 0) {
            try {
                val scroller = rowsScroller ?: cardsScroller
                if (scroller != null) {
                    scroller.post { runCatching { scroller.scrollTo(0, restoreScrollY) } }
                } else {
                    root.scrollTo(0, restoreScrollY)
                }
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Volatile domain label for one tab: safe-URL domain or empty. Never the
     * full URL/query, never persisted. Shared by compact, cards, and filter.
     */
    private fun domainFor(tab: Tab): String = domainLabelForUrl(tab.currentUrl)

    /**
     * Pure mode state transition shared by [switchMode] and tests: sanitize
     * the next mode and assign it. [filterQuery] is deliberately untouched so
     * the transient filter survives Compact<->Cards toggles.
     */
    internal fun transitionModeState(next: String): Boolean {
        val sanitized = AppPreferences.sanitizeTabSwitcherMode(next)
        if (sanitized == switcherMode) return false
        switcherMode = sanitized
        return true
    }

    /** Test-only writer for the transient filter (sanitized like typing). */
    internal fun setFilterForTest(query: String) {
        filterQuery = sanitizeFilterQuery(query)
    }

    /** Test-only reader for the transient filter. */
    internal fun filterForTest(): String = filterQuery

    /** Test-only reader for the current switcher mode. */
    internal fun switcherModeForTest(): String = switcherMode

    /**
     * Clear the transient filter (Clear button path). Returns true when
     * anything was cleared; the caller repopulates to restore the full list.
     */
    internal fun clearFilterState(): Boolean {
        if (filterQuery.isEmpty()) return false
        filterQuery = ""
        return true
    }

    /** Reorder affordance gate used by every reorder control. */
    internal fun isReorderEnabled(): Boolean = canReorderWhileFiltered(filterQuery)

    /** Whole-workspace visible count backing Close All (never filtered). */
    internal fun wholeWorkspaceVisibleCount(): Int =
        tabs.count { !it.pendingDelete && !it.pendingDismiss }

    /**
     * Close All handler decision on whole-workspace scope: runs the existing
     * workspace-wide command and reports whether it ran. The caller dismisses
     * the sheet afterwards. Headless-safe (no dismiss here) for tests.
     */
    internal fun performCloseAll(): Boolean {
        if (!shouldShowCloseAll(wholeWorkspaceVisibleCount())) return false
        try {
            onCloseAllClicked()
        } catch (_: Exception) {
            return false
        }
        return true
    }

    /**
     * Resolve a stable tab UUID to its current backing index and run the same
     * dismissal command as the explicit close button. Returns false when the
     * tab is gone (caller snaps back). Internal for instrumented tests.
     */
    internal fun closeTabById(tabId: String): Boolean {
        val backingIds = tabs.map { it.id.toString() }
        val hidden = tabs.filter { it.pendingDelete || it.pendingDismiss }
            .map { it.id.toString() }.toSet()
        val current = resolveBackingIndex(backingIds, hidden, tabId)
        if (current == -1) return false
        try {
            onTabClosed(current)
        } catch (_: Exception) {
            return false
        }
        try {
            dismiss()
        } catch (_: Exception) {
            // Sheet already gone mid-gesture; close still ran.
        }
        return true
    }

    /**
     * Spec 4.3 tap-select: resolve the stable tab UUID to its current backing
     * index at tap time and run the existing switch command, dismissing the
     * sheet synchronously (well within the <=100 ms budget, 0 ms reduced
     * motion). Returns false when the tab is gone (no selection change).
     * Internal for instrumented tests.
     */
    internal fun selectTabById(tabId: String): Boolean {
        val backingIds = tabs.map { it.id.toString() }
        val hidden = tabs.filter { it.pendingDelete || it.pendingDismiss }
            .map { it.id.toString() }.toSet()
        val current = resolveBackingIndex(backingIds, hidden, tabId)
        if (current == -1) return false
        try {
            onTabSelected(current)
        } catch (_: Exception) {
            return false
        }
        try {
            dismiss()
        } catch (_: Exception) {
            // Sheet already gone mid-tap; selection still ran.
        }
        return true
    }

    /**
     * Spec 4.2 horizontal swipe-to-dismiss: past 40% row width the same
     * [onTabClosed] command + rolling 4000 ms Undo batch runs; subthreshold
     * or cancel snaps back, and vertical scroll never dismisses. The returned
     * listener is attached to both the row background and the row's tap
     * target (button) so swipes starting on either dismiss; clicks still work
     * because the listener returns false until a horizontal swipe trips, and
     * consumes the gesture once it does (suppressing the tap).
     *
     * The tab is resolved from its stable UUID tag to the *current* backing
     * index at completion: a tab that vanished mid-gesture snaps back.
     * Internal for instrumented swipe tests.
     */
    @SuppressLint("ClickableViewAccessibility")
    internal fun swipeTouchListener(
        row: View,
        tabId: String,
        reducedMotion: Boolean,
    ): View.OnTouchListener {
        val slop = try {
            android.view.ViewConfiguration.get(row.context).scaledTouchSlop
        } catch (_: Exception) {
            (8 * density).toInt().coerceAtLeast(8)
        }
        return object : View.OnTouchListener {
            var downX = 0f
            var downY = 0f
            var activePointerId = -1
            var swiping = false

            fun snapBack(v: View) {
                val duration = snapBackDurationMs(reducedMotion)
                if (duration <= 0L) {
                    v.translationX = 0f
                } else {
                    try {
                        v.animate().translationX(0f).setDuration(duration).start()
                    } catch (_: Exception) {
                        v.translationX = 0f
                    }
                }
            }

            fun release(v: View) {
                try {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                } catch (_: Exception) {
                }
            }

            fun complete(v: View, dx: Float) {
                release(v)
                if (shouldDismissBySwipe(dx, v.width)) {
                    // Resolve the UUID tag to the current backing index: the
                    // build-time position may be stale if tabs changed.
                    if (!closeTabById(tabId)) {
                        snapBack(v)
                    }
                } else {
                    snapBack(v)
                }
                activePointerId = -1
                swiping = false
            }

            override fun onTouch(v: View, event: android.view.MotionEvent): Boolean {
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        try {
                            v.animate().cancel()
                        } catch (_: Exception) {
                        }
                        activePointerId = event.getPointerId(0)
                        downX = event.x
                        downY = event.y
                        swiping = false
                        return false
                    }
                    android.view.MotionEvent.ACTION_POINTER_DOWN -> {
                        // Extra fingers never hijack the tracked swipe.
                        return swiping
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        val pointerIndex = event.findPointerIndex(activePointerId)
                        if (pointerIndex == -1) return false
                        val dx = event.getX(pointerIndex) - downX
                        val dy = event.getY(pointerIndex) - downY
                        if (!swiping) {
                            if (shouldStartSwipe(dx, dy, slop)) {
                                swiping = true
                                try {
                                    v.parent?.requestDisallowInterceptTouchEvent(true)
                                } catch (_: Exception) {
                                }
                            } else {
                                return false
                            }
                        } else if (shouldBailToVertical(dx, dy, slop)) {
                            // User turned vertical mid-swipe: hand back to
                            // the scroll container instead of dismissing.
                            snapBack(v)
                            release(v)
                            activePointerId = -1
                            swiping = false
                            return false
                        }
                        v.translationX = clampSwipeTranslation(dx, v.width)
                        return true
                    }
                    android.view.MotionEvent.ACTION_UP -> {
                        val pointerIndex = event.findPointerIndex(activePointerId)
                        if (!swiping || pointerIndex == -1) {
                            activePointerId = -1
                            swiping = false
                            return false
                        }
                        complete(
                            v,
                            event.getX(pointerIndex) - downX,
                        )
                        return true
                    }
                    android.view.MotionEvent.ACTION_POINTER_UP -> {
                        if (event.getPointerId(event.actionIndex) != activePointerId) {
                            return swiping
                        }
                        if (!swiping) {
                            activePointerId = -1
                            return false
                        }
                        complete(
                            v,
                            event.getX(event.actionIndex) - downX,
                        )
                        return true
                    }
                    android.view.MotionEvent.ACTION_CANCEL -> {
                        if (!swiping) {
                            activePointerId = -1
                            return false
                        }
                        release(v)
                        snapBack(v)
                        activePointerId = -1
                        swiping = false
                        return true
                    }
                    else -> return false
                }
            }
        }
    }

    @SuppressLint("ResourceType")
    private fun buildTabRows(ctx: android.content.Context, root: LinearLayout) {
        val dpToPx = { dp: Int -> (dp * density).toInt() }

        val visible = tabs.mapIndexedNotNull { index, tab ->
            if (tab.pendingDelete || tab.pendingDismiss) null else index to tab
        }
        // Prune stale selection against current visible owned ids so the
        // count and Move never stay inflated after close/move.
        selectedIds.retainAll(visible.map { it.second.id.toString() }.toSet())

        // --- Spec 4.1 dual-mode segmented toggle (always visible, even empty). ---
        val toggleRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            contentDescription = "Tab switcher view mode"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                setMargins(0, 0, 0, dpToPx(8))
            }
        }
        val isCompact = switcherMode == AppPreferences.TAB_SWITCHER_COMPACT_LIST
        val compactBtn = MaterialButton(ctx).apply {
            text = "Compact List"
            isCheckable = true
            isChecked = isCompact
            isSelected = isCompact
            contentDescription = if (isCompact) {
                "Compact List mode, selected"
            } else {
                "Compact List mode"
            }
            insetTop = 0
            insetBottom = 0
            minimumHeight = dpToPx(48)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, dpToPx(4), 0)
            }
            setOnClickListener { switchMode(AppPreferences.TAB_SWITCHER_COMPACT_LIST) }
        }
        val visualBtn = MaterialButton(ctx).apply {
            text = "Visual Cards"
            isCheckable = true
            isChecked = !isCompact
            isSelected = !isCompact
            contentDescription = if (!isCompact) {
                "Visual Cards mode, selected"
            } else {
                "Visual Cards mode"
            }
            insetTop = 0
            insetBottom = 0
            minimumHeight = dpToPx(48)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { switchMode(AppPreferences.TAB_SWITCHER_VISUAL_CARDS) }
        }
        toggleRow.addView(compactBtn)
        toggleRow.addView(visualBtn)
        root.addView(toggleRow)

        // --- Spec 4.4 transient search header: local case-insensitive
        // title/domain filter, volatile only (never persisted/logged), kept
        // across Compact<->Cards toggle via [filterQuery]. Clear restores. ---
        val filterActive = isFilterActive(filterQuery)
        val allowReorder = isReorderEnabled()
        val searchRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                setMargins(0, 0, 0, dpToPx(8))
            }
        }
        val searchInput = android.widget.EditText(ctx).apply {
            tag = SEARCH_INPUT_TAG
            hint = FILTER_HINT
            contentDescription = FILTER_HINT
            setSingleLine(true)
            // Filter-style input with no personalized learning: transient
            // query text must never feed keyboards, history, or saved state.
            inputType = (
                android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_VARIATION_FILTER
                )
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            isSaveEnabled = false
            filters = arrayOf(android.text.InputFilter.LengthFilter(FILTER_MAX_LENGTH))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            minimumHeight = dpToPx(48)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, dpToPx(8), 0)
            }
            setText(filterQuery)
            setSelection(text?.length ?: 0)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: android.text.Editable?) {
                    val next = sanitizeFilterQuery(s?.toString())
                    if (next == filterQuery) return
                    filterQuery = next
                    // Keep the list scroll anchor across filter keystrokes.
                    val savedScroll = try {
                        rowsScroller?.scrollY ?: cardsScroller?.scrollY ?: 0
                    } catch (_: Exception) {
                        0
                    }
                    populate(restoreScrollY = savedScroll)
                    // Restore focus to the recreated search field so typing
                    // continues without dismissal; selection stays at the end.
                    try {
                        val recreated =
                            root.findViewWithTag<android.widget.EditText>(SEARCH_INPUT_TAG)
                        recreated?.requestFocus()
                        recreated?.setSelection(recreated.text?.length ?: 0)
                    } catch (_: Exception) {
                    }
                }
            })
        }
        searchRow.addView(searchInput)
        searchRow.addView(
            MaterialButton(ctx).apply {
                text = "Clear"
                contentDescription = "Clear search"
                insetTop = 0
                insetBottom = 0
                minimumHeight = dpToPx(48)
                isEnabled = filterActive
                setOnClickListener {
                    val savedScroll = try {
                        rowsScroller?.scrollY ?: cardsScroller?.scrollY ?: 0
                    } catch (_: Exception) {
                        0
                    }
                    if (clearFilterState()) populate(restoreScrollY = savedScroll)
                }
            },
        )
        root.addView(searchRow)

        // Filtered derivation: stable UUID order from visibleTabs(), local
        // real-time subset on volatile title/domain. Selection pruning above
        // uses the full visible set so filtering never drops selection.
        val filtered = if (!filterActive) {
            visible
        } else {
            visible.filter { (_, tab) ->
                matchesTabFilter(tab.title, domainFor(tab), filterQuery)
            }
        }
        val filteredPins = if (isPrivateWorkspace) {
            emptyList()
        } else if (!filterActive) {
            pinnedEntries
        } else {
            pinnedEntries.filter { matchesPinnedFilter(it.domainLabel, it.ownerName, filterQuery) }
        }

        // --- Empty workspace: toggle + empty state with URL entry path. ---
        // No session is opened here; New Tab creates a session-less tab and
        // focuses URL input via the host callback.
        if (visible.isEmpty() && (pinnedEntries.isEmpty() || isPrivateWorkspace) && !filterActive) {
            root.addView(
                TextView(ctx).apply {
                    text = "No tabs open"
                    contentDescription = "No tabs open in this workspace"
                    textSize = 14f
                    setPadding(0, dpToPx(4), 0, dpToPx(8))
                },
            )
        }

        // Accessible empty-results message when the filter matches nothing.
        // Never echoes titles/URLs; Clear restores the full list.
        val emptyMessage = filterEmptyMessage(filtered.size + filteredPins.size, filterQuery)
        if (emptyMessage != null) {
            root.addView(
                TextView(ctx).apply {
                    text = emptyMessage
                    contentDescription = emptyMessage
                    textSize = 14f
                    setPadding(0, dpToPx(4), 0, dpToPx(8))
                },
            )
        }

        // --- Shared Pinned section (standard workspaces only). ---
        // Spec 4.4: filtered by the same transient query; tap switches to the
        // owning workspace/account via the existing command (no copy).
        if (!isPrivateWorkspace && filteredPins.isNotEmpty()) {
            root.addView(
                TextView(ctx).apply {
                    text = "Pinned"
                    contentDescription = "Pinned tabs shared from other workspaces"
                    textSize = 14f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setPadding(0, 0, 0, dpToPx(4))
                },
            )
            for (entry in filteredPins) {
                val label = WorkspaceManager.sharedPinLabel(entry)
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        setMargins(0, 0, 0, dpToPx(8))
                    }
                }
                val openBtn = MaterialButton(ctx).apply {
                    text = "📌 $label"
                    contentDescription = "Open pinned tab $label in its owning workspace"
                    shapeAppearanceModel = ShapeAppearanceModel.builder()
                        .setAllCorners(CornerFamily.ROUNDED, 48f)
                        .build()
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    minimumHeight = dpToPx(48)
                    setOnClickListener {
                        onOpenPin(entry.tabId)
                        dismiss()
                    }
                }
                row.addView(openBtn)
                root.addView(row)
            }
        }

        // --- Header: title + Select tabs toggle. ---
        val headerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                setMargins(0, 0, 0, dpToPx(8))
            }
        }
        headerRow.addView(
            TextView(ctx).apply {
                text = if (selectionMode) {
                    val count = selectedIds.size
                    if (count == 0) "Select tabs" else "Selected $count"
                } else {
                    "Tabs"
                }
                contentDescription = if (selectionMode) {
                    val count = selectedIds.size
                    if (count == 0) "Select tabs mode. No tabs selected." else "$count tabs selected."
                } else {
                    "Tabs"
                }
                textSize = 16f
                setTypeface(null, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            },
        )
        if (!selectionMode) {
            headerRow.addView(
                MaterialButton(ctx).apply {
                    text = "Select tabs"
                    contentDescription = "Enter tab selection mode"
                    insetTop = 0
                    insetBottom = 0
                    minimumHeight = dpToPx(48)
                    setOnClickListener {
                        selectionMode = true
                        selectedIds.clear()
                        populate()
                    }
                },
            )
        }
        root.addView(headerRow)

        // --- Spec 4.3 Visual Cards: 2-column scrolling grid of hardened
        // cards. Each card shows a bounded RAM-only preview slot (bitmap, or
        // domain label plus neutral fallback icon on miss/eviction/restart),
        // favicon, volatile title/domain fallback, domain, a >=48 dp close
        // target, a selected ring, and honest Active/Suspended/Will reload
        // text with TalkBack status. Stable order/count from the same visible
        // list + stable ids; tap selects via the existing switchToTab command
        // path and 40% swipe / close share the same Undo dismissal command;
        // no sessions are opened, activated, or closed here.
        // Spec 4.4: grid renders the transient filtered subset; reorder has no
        // card affordance while filtered (guard lives on rows). ---
        if (switcherMode == AppPreferences.TAB_SWITCHER_VISUAL_CARDS && !selectionMode) {
            val reducedMotion = isReducedMotion()
            val grid = android.widget.GridLayout(ctx).apply {
                columnCount = 2
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            for ((position, entry) in filtered.withIndex()) {
                val tab = entry.second
                val tabId = tab.id.toString()
                val domain = domainFor(tab)
                val base = neutralLabel(tab.title, domain)
                val isActive = tabId == activeTabId
                val status = cardStatusText(tab.session != null, tab.recoveryQuality)
                val countSuffix = "tab ${position + 1} of ${filtered.size}"
                val cardDesc = cardContentDescription(base, status, position + 1, filtered.size, isActive)
                val card = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    // Stable UUID rendering: tag follows the tab id, never position.
                    tag = tabId
                    layoutParams = android.widget.GridLayout.LayoutParams().apply {
                        width = 0
                        columnSpec = android.widget.GridLayout.spec(
                            position % 2,
                            1f,
                        )
                        setMargins(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4))
                    }
                }
                // Preview slot: bounded RAM-only bitmap when present and
                // allowed, else domain label + neutral fallback icon rendered
                // immediately (no retry loop; card stays selectable). A
                // recycled bitmap (post-eviction race) falls back like a miss.
                val rawBitmap = try {
                    if (tab.isPrivate && !privatePreviewsSecure) {
                        null
                    } else {
                        TabPreviewCache.get(tab.id)
                    }
                } catch (_: Exception) {
                    null
                }
                val bitmap = try {
                    if (rawBitmap?.isRecycled == true) null else rawBitmap
                } catch (_: Exception) {
                    null
                }
                if (!shouldShowCardFallback(bitmap != null, tab.isPrivate, privatePreviewsSecure)) {
                    val preview = android.widget.ImageView(ctx).apply {
                        contentDescription = null
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            dpToPx(96),
                        )
                        try {
                            setImageBitmap(bitmap)
                        } catch (_: Exception) {
                        }
                    }
                    card.addView(preview)
                } else {
                    val fallbackBox = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            dpToPx(96),
                        )
                    }
                    fallbackBox.addView(
                        TextView(ctx).apply {
                            text = fallbackInitial(tab.title, domain)
                            contentDescription = null
                            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                            gravity = Gravity.CENTER
                            textSize = 24f
                            setTypeface(null, android.graphics.Typeface.BOLD)
                        },
                    )
                    fallbackBox.addView(
                        TextView(ctx).apply {
                            text = domain.ifEmpty { "New Tab" }
                            contentDescription = null
                            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                            gravity = Gravity.CENTER
                            textSize = 12f
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                        },
                    )
                    card.addView(fallbackBox)
                }
                // Title row: favicon slot (neutral initial only, decorative)
                // plus the select control announcing identity + status + order.
                val titleRow = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    )
                }
                titleRow.addView(
                    TextView(ctx).apply {
                        text = fallbackInitial(tab.title, domain)
                        contentDescription = null
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        gravity = Gravity.CENTER
                        textSize = 14f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        layoutParams = LinearLayout.LayoutParams(dpToPx(32), dpToPx(32)).apply {
                            setMargins(0, 0, dpToPx(8), 0)
                        }
                    },
                )
                val selectBtn = MaterialButton(ctx).apply {
                    text = base
                    contentDescription = cardDesc
                    // Stable UUID tag so tests can find the labeled button.
                    tag = tabId
                    minimumHeight = dpToPx(48)
                    maxLines = 1
                    isSingleLine = true
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    insetTop = 0
                    insetBottom = 0
                    shapeAppearanceModel = ShapeAppearanceModel.builder()
                        .setAllCorners(CornerFamily.ROUNDED, 48f)
                        .build()
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    if (isActive) {
                        try {
                            val ta = context.obtainStyledAttributes(
                                intArrayOf(com.google.android.material.R.attr.colorOutline),
                            )
                            strokeWidth = (2 * density).toInt()
                            setStrokeColor(ColorStateList.valueOf(ta.getColor(0, 0)))
                            ta.recycle()
                        } catch (_: Exception) {
                        }
                    }
                    setOnClickListener {
                        selectTabById(tabId)
                    }
                }
                titleRow.addView(selectBtn)
                card.addView(titleRow)
                // Meta row: domain + honest recovery status (decorative; the
                // select control announces) plus the >=48 dp close target
                // sharing the same dismissal command as swipe.
                val metaRow = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    )
                }
                metaRow.addView(
                    TextView(ctx).apply {
                        text = if (domain.isEmpty()) status else "$domain • $status"
                        contentDescription = null
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        textSize = 12f
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    },
                )
                metaRow.addView(
                    MaterialButton(ctx).apply {
                        text = "X"
                        contentDescription = closeActionLabel(base, countSuffix)
                        tooltipText = contentDescription
                        shapeAppearanceModel = ShapeAppearanceModel.builder()
                            .setAllCorners(CornerFamily.ROUNDED, 48f)
                            .build()
                        insetTop = 0
                        insetBottom = 0
                        setPadding(0, 0, 0, 0)
                        minWidth = 0
                        minimumWidth = 0
                        layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48))
                        setOnClickListener {
                            closeTabById(tabId)
                        }
                    },
                )
                card.addView(metaRow)
                // 40% swipe on the card or its select target runs the same
                // Undo dismissal; subthreshold/cancel snaps back and vertical
                // scroll hands back to the grid scroller (never dismisses).
                card.setOnTouchListener(
                    swipeTouchListener(card, tabId, reducedMotion),
                )
                selectBtn.setOnTouchListener(
                    swipeTouchListener(card, tabId, reducedMotion),
                )
                // TalkBack Close equivalent on the announced select control.
                try {
                    rowActionIds["$tabId:close"] =
                        androidx.core.view.ViewCompat.addAccessibilityAction(
                            selectBtn,
                            closeActionLabel(base, countSuffix),
                        ) { _, _ ->
                            closeTabById(tabId)
                            true
                        }
                } catch (_: Exception) {
                }
                grid.addView(card)
            }
            // Bounded grid viewport reuses the shared compact cap so very
            // large workspaces scroll instead of mis-measuring the sheet.
            val cardsViewportDp = rowsViewportHeightDp(filtered.size)
            val gridScroll = android.widget.ScrollView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    if (cardsViewportDp != null) dpToPx(cardsViewportDp) else LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                isFillViewport = false
                addView(grid)
            }
            cardsScroller = gridScroll
            root.addView(gridScroll)
            // Footer stays shared: New Tab is the URL entry path for empty
            // and populated workspaces alike.
            val newTabButton = MaterialButton(ctx).apply {
                text = "+ New Tab"
                contentDescription = "Create a new tab"
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    setMargins(0, dpToPx(8), 0, 0)
                }
                setOnClickListener {
                    onNewTabClicked()
                    dismiss()
                }
            }
            root.addView(newTabButton)
            return
        }

        // --- Spec 4.2 dense compact rows in a bounded scroll viewport. ---
        // >=7 full >=48 dp rows visible at 6-in 1080p baseline; extra rows
        // scroll. Scroll position is anchored across mode toggles.
        val fontScale = try {
            ctx.resources.configuration.fontScale
        } catch (_: Exception) {
            1f
        }
        val rowMaxLines = maxLinesForFontScale(fontScale)
        val reducedMotion = isReducedMotion()
        val rowsBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        val viewportDp = rowsViewportHeightDp(filtered.size, rowMaxLines)
        val rowsScroll = android.widget.ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                if (viewportDp != null) dpToPx(viewportDp) else LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            isFillViewport = false
            // Never intercept horizontal swipes as vertical scrolls: the row
            // claims horizontal-dominant gestures via disallow-intercept.
            addView(rowsBox)
        }
        rowsScroller = rowsScroll
        root.addView(rowsScroll)

        for ((position, entry) in filtered.withIndex()) {
            val (index, tab) = entry
            val domain = domainFor(tab)
            // Volatile only: never persisted, never the full URL/query.
            val baseLabel = neutralLabel(tab.title, domain)
            val qualitySuffix = ResidentPoolPolicy.suspendLabelSuffix(
                tab.session != null,
                tab.recoveryQuality,
            ).ifEmpty {
                if (tab.session != null) {
                    when (tab.recoveryQuality) {
                        RecoveryQuality.CHECKPOINT -> " • Restoring"
                        RecoveryQuality.RELOAD_ONLY -> " • Reloading"
                        else -> ""
                    }
                } else {
                    ""
                }
            }
            // Inline destination recovery state (durable across dismiss: RAM on the tab).
            val recoverySuffix = when {
                tab.loadFailed -> " • Couldn't load"
                tab.isReloading -> " • Reloading"
                tab.session == null && (tab.currentUrl.isNotEmpty() || tab.recoveryFallbackUrl.isNotEmpty()) ->
                    " • Will reload"
                else -> ""
            }
            val label = baseLabel + qualitySuffix + recoverySuffix
            val selected = tab.id.toString() in selectedIds
            val isActiveRow = tab.id.toString() == activeTabId
            // TalkBack identity/count/selection/recovery in one announcement.
            // Spec 4.4: count reflects the transient filtered subset.
            val countSuffix = "tab ${position + 1} of ${filtered.size}"
            val rowIdentityDesc = if (selectionMode) {
                if (selected) "Selected tab $label, $countSuffix" else "Not selected tab $label, $countSuffix"
            } else if (isActiveRow) {
                "Selected tab $label, $countSuffix"
            } else {
                "Select tab $label, $countSuffix"
            }

            val tabRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                // Stable UUID rendering: tag follows the tab id, never position.
                tag = tab.id.toString()
                minimumHeight = dpToPx(COMPACT_ROW_MIN_HEIGHT_DP)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    setMargins(0, 0, 0, dpToPx(8))
                }
                if (selectionMode && selected) {
                    // Tinted background plus clear outline; no checkbox controls.
                    try {
                        val ta = context.obtainStyledAttributes(
                            intArrayOf(
                                com.google.android.material.R.attr.colorSecondaryContainer,
                                com.google.android.material.R.attr.colorOutline,
                            ),
                        )
                        backgroundTintList = ColorStateList.valueOf(ta.getColor(0, 0))
                        ta.recycle()
                    } catch (_: Exception) {
                    }
                }
                setOnDragListener { _, event ->
                    if (selectionMode || !allowReorder) {
                        false
                    } else if (event.action == DragEvent.ACTION_DROP) {
                        val from = try {
                            event.clipData.getItemAt(0).text.toString().toInt()
                        } catch (_: Exception) {
                            -1
                        }
                        if (from != -1 && from != position) {
                            onTabMoved(from, position)
                            dismiss()
                        }
                        true
                    } else {
                        event.action == DragEvent.ACTION_DRAG_STARTED ||
                            event.action == DragEvent.ACTION_DRAG_ENTERED ||
                            event.action == DragEvent.ACTION_DRAG_LOCATION ||
                            event.action == DragEvent.ACTION_DRAG_ENDED
                    }
                }
            }

            val tabButton = MaterialButton(ctx).apply {
                // Spec 4.2 dense compact item: title/domain fallback with the
                // active dot as the single active marker (no text prefix).
                // Order/count come from the same visible list; tap reuses
                // switchToTab and dismisses <=100 ms (0 ms reduced motion).
                // No sessions opened/closed here.
                text = label
                contentDescription = rowIdentityDesc
                // Stable UUID tag so tests can find the labeled button.
                tag = tab.id.toString()
                minimumHeight = dpToPx(COMPACT_ROW_MIN_HEIGHT_DP)
                // >130% font reflows to 2 lines; baseline stays single-line.
                maxLines = rowMaxLines
                isSingleLine = rowMaxLines == 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(0, 0, dpToPx(4), 0)
                }
                if (selectionMode && selected) {
                    try {
                        val ta = context.obtainStyledAttributes(
                            intArrayOf(com.google.android.material.R.attr.colorOutline),
                        )
                        strokeWidth = (2 * density).toInt()
                        setStrokeColor(ColorStateList.valueOf(ta.getColor(0, 0)))
                        ta.recycle()
                    } catch (_: Exception) {
                    }
                }
                setOnClickListener {
                    if (selectionMode) {
                        val id = tab.id.toString()
                        if (!selectedIds.remove(id)) selectedIds.add(id)
                        populate()
                    } else {
                        onTabSelected(index)
                        dismiss()
                    }
                }
            }

            // Favicon slot: neutral domain-initial fallback only (no fetch,
            // no bitmap, no persistence). Decorative; the button announces.
            val faviconFallback = TextView(ctx).apply {
                text = fallbackInitial(tab.title, domain)
                contentDescription = null
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                gravity = Gravity.CENTER
                textSize = 14f
                setTypeface(null, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(dpToPx(32), dpToPx(32)).apply {
                    setMargins(0, 0, dpToPx(8), 0)
                }
            }
            // Active dot: visible marker for the foreground tab (decorative;
            // selection is announced by the button description).
            val activeDot = TextView(ctx).apply {
                text = "●"
                contentDescription = null
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                textSize = 8f
                visibility = if (isActiveRow && !selectionMode) View.VISIBLE else View.INVISIBLE
                layoutParams = LinearLayout.LayoutParams(dpToPx(16), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(0, 0, dpToPx(4), 0)
                }
            }
            tabRow.addView(faviconFallback)
            tabRow.addView(activeDot)
            tabRow.addView(tabButton)

            if (!selectionMode) {
                // Swipe starts on the row background or the tap target; each
                // view gets its own listener driving the shared row offset.
                tabRow.setOnTouchListener(
                    swipeTouchListener(tabRow, tab.id.toString(), reducedMotion),
                )
                tabButton.setOnTouchListener(
                    swipeTouchListener(tabRow, tab.id.toString(), reducedMotion),
                )
                // TalkBack Close/Move equivalents live on the labeled button
                // (the reachable announced control), with tab-count suffixes.
                try {
                    rowActionIds["${tab.id}:close"] =
                        androidx.core.view.ViewCompat.addAccessibilityAction(
                            tabButton,
                            closeActionLabel(label, countSuffix),
                        ) { _, _ ->
                            closeTabById(tab.id.toString())
                            true
                        }
                    // Spec 4.4 filtered-reorder guard: no unambiguous
                    // before/after anchors while filtered, so Move actions
                    // stay disabled until the filter clears.
                    if (allowReorder && isValidReorder(position, position - 1, filtered.size)) {
                        rowActionIds["${tab.id}:up"] =
                            androidx.core.view.ViewCompat.addAccessibilityAction(
                                tabButton,
                                moveActionLabel(label, countSuffix, true),
                            ) { _, _ ->
                                onTabMoved(position, position - 1)
                                dismiss()
                                true
                            }
                    }
                    if (allowReorder && isValidReorder(position, position + 1, filtered.size)) {
                        rowActionIds["${tab.id}:down"] =
                            androidx.core.view.ViewCompat.addAccessibilityAction(
                                tabButton,
                                moveActionLabel(label, countSuffix, false),
                            ) { _, _ ->
                                onTabMoved(position, position + 1)
                                dismiss()
                                true
                            }
                    }
                } catch (_: Exception) {
                }
            }

            if (selectionMode) {
                rowsBox.addView(tabRow)
                // Inline retry stays out of selection mode (simplified actions).
                continue
            }

            // Inline retry for failed committed destinations (≥ 48dp target).
            if (tab.loadFailed) {
                val retryBtn = MaterialButton(ctx).apply {
                    text = "Retry"
                    contentDescription = "Retry loading $label"
                    tooltipText = contentDescription
                    shapeAppearanceModel = ShapeAppearanceModel.builder()
                        .setAllCorners(CornerFamily.ROUNDED, 48f)
                        .build()
                    insetTop = 0
                    insetBottom = 0
                    setPadding(0, 0, 0, 0)
                    minWidth = 0
                    minimumWidth = 0
                    isEnabled = !tab.retryInFlight
                    layoutParams = LinearLayout.LayoutParams(dpToPx(72), dpToPx(48)).apply {
                        setMargins(0, 0, dpToPx(4), 0)
                    }
                    setOnClickListener {
                        onRetryTab(index)
                        dismiss()
                    }
                }
                tabRow.addView(retryBtn)
            }

            val pinBtn = if (tab.isSharedPinned) {
                MaterialButton(ctx).apply {
                    text = "📍"
                    contentDescription = "Unpin tab $label. The original tab stays open."
                    tooltipText = contentDescription
                    shapeAppearanceModel = ShapeAppearanceModel.builder()
                        .setAllCorners(CornerFamily.ROUNDED, 48f)
                        .build()
                    insetTop = 0
                    insetBottom = 0
                    setPadding(0, 0, 0, 0)
                    minWidth = 0
                    minimumWidth = 0
                    layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48)).apply {
                        setMargins(0, 0, dpToPx(4), 0)
                    }
                    setOnClickListener {
                        onUnpinTab(index)
                        dismiss()
                    }
                }
            } else {
                MaterialButton(ctx).apply {
                    text = "📌"
                    // The coordinator always rejects pins from private
                    // workspaces, so the control stays disabled there.
                    val pinBlocked = tab.isPrivate || isPrivateWorkspace
                    contentDescription = when {
                        isPrivateWorkspace -> "Pin unavailable in private workspaces"
                        tab.isPrivate -> "Pin unavailable for private tab $label"
                        else -> "Pin tab $label to all workspaces"
                    }
                    tooltipText = contentDescription
                    shapeAppearanceModel = ShapeAppearanceModel.builder()
                        .setAllCorners(CornerFamily.ROUNDED, 48f)
                        .build()
                    insetTop = 0
                    insetBottom = 0
                    setPadding(0, 0, 0, 0)
                    minWidth = 0
                    minimumWidth = 0
                    isEnabled = !pinBlocked
                    layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48)).apply {
                        setMargins(0, 0, dpToPx(4), 0)
                    }
                    setOnClickListener {
                        onPinTab(index)
                        dismiss()
                    }
                }
            }
            tabRow.addView(pinBtn)

            val moveBtn = MaterialButton(ctx).apply {
                text = "⇄"
                contentDescription = "Move tab $label to another workspace"
                tooltipText = contentDescription
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
                layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48)).apply {
                    setMargins(0, 0, dpToPx(4), 0)
                }
                setOnClickListener {
                    // Single surface: dismiss this sheet before the picker
                    // opens so sheets never stack.
                    dismiss()
                    onMoveSingleRequest(index)
                }
            }
            tabRow.addView(moveBtn)

            val dragHandle = MaterialButton(ctx).apply {
                text = "⠿"
                // Spec 4.4: while filtered, reorder lacks unambiguous
                // anchors, so the handle stays disabled until Clear.
                contentDescription = if (allowReorder) {
                    "Reorder tab $label. Use move up or down to reorder."
                } else {
                    "Reorder unavailable while search is active. Clear search to reorder."
                }
                tooltipText = contentDescription
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
                isFocusable = true
                isEnabled = allowReorder
                layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48)).apply {
                    setMargins(0, 0, dpToPx(4), 0)
                }
                setOnLongClickListener { view ->
                    if (!allowReorder) return@setOnLongClickListener false
                    val data = ClipData.newPlainText("tab-position", position.toString())
                    view.startDragAndDrop(data, View.DragShadowBuilder(tabRow), null, 0)
                    true
                }
            }

            val duplicateBtn = MaterialButton(ctx).apply {
                text = "⧉"
                contentDescription = "Duplicate tab $label"
                tooltipText = contentDescription
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
                layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48)).apply {
                    setMargins(0, 0, dpToPx(4), 0)
                }
                setOnClickListener {
                    onTabDuplicated(index)
                    dismiss()
                }
            }

            val moveUpBtn = MaterialButton(ctx).apply {
                text = "↑"
                contentDescription = if (allowReorder) {
                    "Move tab $label up"
                } else {
                    "Move tab $label up unavailable while search is active"
                }
                tooltipText = contentDescription
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
                isEnabled = allowReorder && position > 0
                layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48)).apply {
                    setMargins(0, 0, dpToPx(4), 0)
                }
                setOnClickListener {
                    if (allowReorder && position > 0) {
                        onTabMoved(position, position - 1)
                        dismiss()
                    }
                }
            }

            val moveDownBtn = MaterialButton(ctx).apply {
                text = "↓"
                contentDescription = if (allowReorder) {
                    "Move tab $label down"
                } else {
                    "Move tab $label down unavailable while search is active"
                }
                tooltipText = contentDescription
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
                isEnabled = allowReorder && position < filtered.size - 1
                layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48)).apply {
                    setMargins(0, 0, dpToPx(4), 0)
                }
                setOnClickListener {
                    if (allowReorder && position < filtered.size - 1) {
                        onTabMoved(position, position + 1)
                        dismiss()
                    }
                }
            }

            val closeBtn = MaterialButton(ctx).apply {
                text = "X"
                // Explicit close shares identical semantics with swipe
                // dismissal: same onTabClosed command + rolling Undo batch,
                // and the same TalkBack Close equivalence.
                contentDescription = "Close tab $label, $countSuffix"
                tooltipText = contentDescription
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
                layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48))
                setOnClickListener {
                    onTabClosed(index)
                    dismiss()
                }
            }

            tabRow.addView(dragHandle)
            tabRow.addView(duplicateBtn)
            tabRow.addView(moveUpBtn)
            tabRow.addView(moveDownBtn)
            tabRow.addView(closeBtn)
            rowsBox.addView(tabRow)
        }

        // --- Selection-mode action row: count, Move, Cancel. ---
        if (selectionMode) {
            val actionRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    setMargins(0, dpToPx(8), 0, 0)
                }
            }
            val cancelBtn = MaterialButton(ctx).apply {
                text = "Cancel"
                contentDescription = "Cancel tab selection without changing anything"
                insetTop = 0
                insetBottom = 0
                minimumHeight = dpToPx(48)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    setMargins(0, 0, dpToPx(8), 0)
                }
                setOnClickListener {
                    selectionMode = false
                    selectedIds.clear()
                    populate()
                }
            }
            val moveBtn = MaterialButton(ctx).apply {
                text = "Move"
                contentDescription = if (selectedIds.isEmpty()) {
                    "Move selected tabs. Disabled with no owned tabs selected."
                } else {
                    "Move ${selectedIds.size} selected tabs"
                }
                insetTop = 0
                insetBottom = 0
                minimumHeight = dpToPx(48)
                isEnabled = selectedIds.isNotEmpty()
                setOnClickListener {
                    // Map stable ids back to current indices of owned tabs,
                    // then hand off to the single destination picker without
                    // stacking sheets.
                    val indices = visible.mapNotNull { (index, tab) ->
                        if (tab.id.toString() in selectedIds) index else null
                    }
                    if (indices.isNotEmpty()) {
                        dismiss()
                        onMoveBatchRequest(indices)
                    }
                }
            }
            actionRow.addView(cancelBtn)
            actionRow.addView(moveBtn)
            root.addView(actionRow)
            return
        }

        val newTabButton = MaterialButton(ctx).apply {
            text = "+ New Tab"
            contentDescription = "Create a new tab"
            shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setAllCorners(CornerFamily.ROUNDED, 48f)
                .build()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                setMargins(0, dpToPx(8), 0, 0)
            }
            val ta = ctx.obtainStyledAttributes(
                intArrayOf(
                    com.google.android.material.R.attr.colorTertiaryContainer,
                    com.google.android.material.R.attr.colorOnTertiaryContainer,
                ),
            )
            backgroundTintList = ColorStateList.valueOf(ta.getColor(0, 0))
            setTextColor(ta.getColor(1, 0))
            ta.recycle()
            setOnClickListener {
                onNewTabClicked()
                dismiss()
            }
        }
        root.addView(newTabButton)

        // Spec 4.4: Close All always targets the whole active workspace,
        // never the filtered subset (isCloseAllScopedToFilter() == false).
        // The label stays "Close All"; the description discloses scope.
        if (shouldShowCloseAll(visible.size)) {
            val closeAllButton = MaterialButton(ctx).apply {
                text = "Close All"
                contentDescription = closeAllContentDescription(filterActive)
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    setMargins(0, dpToPx(8), 0, 0)
                }
                setOnClickListener {
                    if (performCloseAll()) {
                        try {
                            dismiss()
                        } catch (_: Exception) {
                        }
                    }
                }
            }
            root.addView(closeAllButton)
        }
    }
}
