package com.flowlynx.browser.toolbar

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import com.flowlynx.R
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.workspaces.WorkspaceTheme
import com.flowlynx.ui.theme.Flowlynx_Theme
import com.flowlynx.ui.theme.LocalFlowlynxRadii
import com.flowlynx.ui.theme.resolveDarkTheme
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar

/**
 * Pure-Compose adaptive browser chrome fragment hosting [CompactChrome] and [AdaptiveChromeBar].
 * Legacy XML `tool_bar.xml` / `CompactBarLayout` inflation is retired; all controls,
 * volatile omnibox input, gestures, and compositor morphs run in Jetpack Compose.
 */
class ToolbarFragment : Fragment() {
    private val chrome = CompactChromeState()

    private var wide by mutableStateOf(false)
    private var railRight by mutableStateOf(false)
    private var handleSide by mutableStateOf(AppPreferences.DEFAULT_HANDLE_SIDE)
    private var handleHeight by mutableFloatStateOf(AppPreferences.DEFAULT_HANDLE_HEIGHT)
    private var bubbleAnchored by mutableStateOf(AppPreferences.DEFAULT_BUBBLE_ANCHORED)
    private var bubbleMagneticSnap by mutableStateOf(AppPreferences.DEFAULT_BUBBLE_MAGNETIC_SNAP)
    private var bubbleIdleAlpha by mutableFloatStateOf(AppPreferences.DEFAULT_BUBBLE_ALPHA)
    private var chromeTheme by mutableStateOf(WorkspaceTheme.THEME_SYSTEM)
    private var chromePrivate by mutableStateOf(false)
    private var chromeThemeMode by mutableStateOf(AppPreferences.DEFAULT_THEME_MODE)
    private var chromeExtraExpressiveRadii by mutableStateOf(AppPreferences.DEFAULT_EXTRA_EXPRESSIVE_RADII)

    private var startupReadyState by mutableStateOf(true)
    private var expanded by mutableStateOf(false)
    private var fullscreenSuppressedState by mutableStateOf(false)
    private var sidebarDockedSuppressedState by mutableStateOf(false)
    private var recoveryVisible by mutableStateOf(false)
    private var emptySurfaceVisibleState by mutableStateOf(false)
    private var hostedRecoveryCard by mutableStateOf<View?>(null)
    private var recoveryRevision by mutableIntStateOf(0)

    /** Committed page URL (domain source + cancel-restore value). RAM only. */
    private var lastUrl by mutableStateOf("")

    /** Volatile omnibox draft input; never persisted to saved state, DataStore, or Room. */
    private var draftUrl by mutableStateOf("")

    /** Engine-truthful lock signal (`onSecurityChange.isSecure`), or null for scheme fallback. */
    private var lastEngineSecure by mutableStateOf<Boolean?>(null)

    private var workspaceEmoji by mutableStateOf("\uD83D\uDCBC")
    private var workspaceName by mutableStateOf("")
    private var tabCount by mutableIntStateOf(0)
    private var canGoBack by mutableStateOf(false)
    private var canGoForward by mutableStateOf(false)
    private var extensionCount by mutableIntStateOf(0)
    private var pageLoading by mutableStateOf(false)
    private var pageLoadProgress by mutableIntStateOf(0)
    private var recoveryCardState by mutableStateOf<com.flowlynx.browser.recovery.RecoveryCardUiState?>(null)

    private var editorFocusVersion = 0L
    private var pendingEditorFocus: Runnable? = null
    private var editorFocusRequestId by mutableLongStateOf(0L)
    private var editorSelectAll by mutableStateOf(true)
    private var editorFocused by mutableStateOf(false)
    private var submitErrorRaised = false

    private var focusReturnTarget by mutableStateOf<ChromeFocusTarget?>(null)
    private var focusReturnNonce by mutableLongStateOf(0L)
    private var handlePositionRevision by mutableIntStateOf(0)

    /** Monotonic time of the last expand request (timing-contract probe). */
    private var expandRequestUptime: Long = -1L

    private var gestureActive = false
    var listener: ToolbarListener? = null
    var modalActive: () -> Boolean = { false }
    var editorBlocked: () -> Boolean = { modalActive() }
    var onHandlePosition: (String, Float) -> Unit = { _, _ -> }
    var onBubbleExpanded: () -> Boolean = { false }
    var onExpandedChanged: (Boolean) -> Unit = {}
    private var wideBubbleUserPositioned = false

    private fun setExpandedState(value: Boolean) {
        if (expanded == value) return
        expanded = value
        onExpandedChanged(value)
    }

    private val actionListener: ToolbarListener?
        get() = listener.takeIf { startupReadyState }

    private fun cancelPendingEditorFocus() {
        editorFocusVersion++
        view?.let { root -> pendingEditorFocus?.let(root::removeCallbacks) }
        pendingEditorFocus = null
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        return ComposeView(requireContext()).apply {
            isSaveEnabled = false
            isSaveFromParentEnabled = false
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                Flowlynx_Theme(
                    workspaceTheme = chromeTheme,
                    isPrivate = chromePrivate,
                    themeMode = chromeThemeMode,
                    extraExpressiveRadii = chromeExtraExpressiveRadii,
                ) {
                    val card = hostedRecoveryCard
                    val cardRevision = recoveryRevision
                    CompactChrome(
                        state = chrome,
                        wide = wide,
                        editing = expanded,
                        railRight = railRight,
                        handleSide = handleSide,
                        handleHeight = handleHeight,
                        bubbleAnchored = bubbleAnchored,
                        magneticSnap = bubbleMagneticSnap,
                        bubbleIdleAlpha = bubbleIdleAlpha,
                        handlePositionRevision = handlePositionRevision,
                        onHandlePosition = { side, height ->
                            wideBubbleUserPositioned = true
                            handleSide = side
                            handleHeight = height
                            onHandlePosition(side, height)
                        },
                        onRailSideChanged = { position ->
                            val sanitized = AppPreferences.sanitizeSideRailPosition(position) ?: return@CompactChrome
                            wideBubbleUserPositioned = false
                            railRight = sanitized == AppPreferences.SIDE_RAIL_RIGHT
                            handleSide = sanitized
                            actionListener?.onRailSideChanged(sanitized)
                        },
                        onBubbleExpanded = { onBubbleExpanded() },
                        onGestureActive = { gestureActive = it },
                        recoveryVisible = recoveryVisible,
                        emptyVisible = emptySurfaceVisibleState,
                        fullscreenSuppressed = fullscreenSuppressedState || sidebarDockedSuppressedState,
                        pageLoading = pageLoading,
                        pageLoadProgress = pageLoadProgress,
                        currentUrl = lastUrl,
                        recoveryCard = when {
                            recoveryCardState != null -> {
                                val composeCard = recoveryCardState!!
                                {
                                    com.flowlynx.browser.recovery.ExpressiveRecoveryCard(
                                        state = composeCard,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                            card != null -> {
                                {
                                    val radii = LocalFlowlynxRadii.current
                                    Surface(
                                        shape = RoundedCornerShape(radii.card),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        shadowElevation = 6.dp,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        AndroidView(
                                            factory = { ctx ->
                                                android.widget.ScrollView(ctx).apply {
                                                    isSaveEnabled = false
                                                    (card.parent as? ViewGroup)?.removeView(card)
                                                    addView(card)
                                                }
                                            },
                                            update = { scrollView ->
                                                @Suppress("UNUSED_EXPRESSION")
                                                cardRevision
                                                if (card.parent !== scrollView) {
                                                    (card.parent as? ViewGroup)?.removeView(card)
                                                    scrollView.removeAllViews()
                                                    scrollView.addView(card)
                                                }
                                                applyRecoveryCardTonalText(card, chromeTheme, chromePrivate)
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                            else -> null
                        },
                    ) { barModifier, interactive ->
                        AdaptiveChromeBar(
                            state = AdaptiveChromeUiState(
                                url = lastUrl,
                                draftUrl = draftUrl,
                                engineSecure = lastEngineSecure,
                                canGoBack = canGoBack,
                                canGoForward = canGoForward,
                                tabCount = tabCount,
                                workspaceEmoji = workspaceEmoji,
                                workspaceName = workspaceName,
                                isPrivate = chromePrivate,
                                wide = wide,
                                railRight = railRight,
                                expanded = expanded,
                                startupReady = startupReadyState,
                                extensionCount = extensionCount,
                                isLoading = pageLoading,
                                loadProgress = pageLoadProgress,
                                editorFocusRequestId = editorFocusRequestId,
                                editorSelectAll = editorSelectAll,
                                focusReturnTarget = focusReturnTarget,
                                focusReturnNonce = focusReturnNonce,
                            ),
                            callbacks = AdaptiveChromeCallbacks(
                                onBackClick = { actionListener?.onBackClicked() },
                                onBackLongPress = { actionListener?.onBackLongPress() },
                                onForwardClick = { actionListener?.onForwardClicked() },
                                onForwardLongPress = { actionListener?.onForwardLongPress() },
                                onSecurityClick = { actionListener?.onSecurityInfoClicked() },
                                onUrlPillClick = { expand() },
                                onDraftUrlChange = { draftUrl = it },
                                onUrlSubmit = { handleSubmit() },
                                onUrlCancel = { cancelExpandedInput() },
                                onCopyUrlClick = { copyCurrentUrlToClipboard() },
                                onTabsClick = { actionListener?.onTabsClick() },
                                onTabsLongPress = { actionListener?.onTabsLongPress() },
                                onMenuClick = { actionListener?.onMenuClick() },
                                onExtensionsClick = { actionListener?.onExtensionsClick() },
                                onRailSideChanged = { position ->
                                    val sanitized = AppPreferences.sanitizeSideRailPosition(position)
                                        ?: return@AdaptiveChromeCallbacks
                                    wideBubbleUserPositioned = false
                                    railRight = sanitized == AppPreferences.SIDE_RAIL_RIGHT
                                    handleSide = sanitized
                                    actionListener?.onRailSideChanged(sanitized)
                                },
                                onPillScrubPreview = { steps -> actionListener?.scrubPreviewLabel(steps) },
                                onPillScrubCommit = { steps -> actionListener?.onPillScrubCommit(steps) },
                                onPillScrubCancel = { actionListener?.onPillScrubCancel() },
                                onWorkspaceSwipe = { direction -> actionListener?.onWorkspaceSwipe(direction) },
                                onDockSwipeUp = { actionListener?.onDockSwipeUp() },
                                onDockScrubStart = { actionListener?.onDockScrubStart() ?: false },
                                onDockScrubProgress = { progress -> actionListener?.onDockScrubProgress(progress) },
                                onDockScrubEnd = { progress, velocity, cancelled ->
                                    actionListener?.onDockScrubEnd(progress, velocity, cancelled)
                                },
                                onPreviousTab = { actionListener?.onPreviousTab() },
                                onNextTab = { actionListener?.onNextTab() },
                                onPreviousWorkspace = { actionListener?.onPreviousWorkspace() },
                                onNextWorkspace = { actionListener?.onNextWorkspace() },
                                onGestureActive = { gestureActive = it },
                                onEditorFocusChanged = { editorFocused = it },
                                onFocusReturnHandled = {
                                    focusReturnTarget = null
                                    focusReturnNonce = 0L
                                },
                            ),
                            interactive = interactive,
                            modifier = barModifier,
                        )
                    }
                }
            }
        }
    }

    fun configureLayout(isWide: Boolean, right: Boolean) {
        val dockChanged = wide != isWide || railRight != right
        wide = isWide
        railRight = right
        if (dockChanged) {
            wideBubbleUserPositioned = false
        }
        if (isWide && (!chrome.hidden || !wideBubbleUserPositioned)) {
            val dockSide = BubbleGeometry.bubbleSideForWideDock(right)
            if (handleSide != dockSide) {
                handleSide = dockSide
                handlePositionRevision++
            }
        }
    }

    fun configureHandle(side: String, height: Float) {
        val sanitized = AppPreferences.sanitizeSideRailPosition(side) ?: AppPreferences.SIDE_RAIL_RIGHT
        handleSide = if (wide && !wideBubbleUserPositioned) {
            BubbleGeometry.bubbleSideForWideDock(railRight)
        } else {
            sanitized
        }
        handleHeight = CompactHandle.height(height)
    }

    /** Apply and persist bubble/handle edge + vertical position from Settings. */
    fun applyHandlePosition(side: String, height: Float) {
        wideBubbleUserPositioned = true
        handleSide = AppPreferences.sanitizeSideRailPosition(side) ?: AppPreferences.SIDE_RAIL_RIGHT
        handleHeight = CompactHandle.height(height)
        handlePositionRevision++
        onHandlePosition(handleSide, handleHeight)
    }

    fun configureBubbleSettings(
        autoMorph: Boolean,
        magneticSnap: Boolean,
        scrollUpReveal: Boolean = chrome.scrollUpRevealEnabled,
        idleAlpha: Float = bubbleIdleAlpha,
        anchored: Boolean = bubbleAnchored,
    ) {
        chrome.autoMorphEnabled = autoMorph
        bubbleAnchored = anchored
        bubbleMagneticSnap = magneticSnap
        chrome.scrollUpRevealEnabled = scrollUpReveal
        bubbleIdleAlpha = AppPreferences.sanitizeBubbleAlpha(idleAlpha)
    }

    fun configureAutoMorphBubble(enabled: Boolean) {
        chrome.autoMorphEnabled = enabled
    }

    fun configureBubbleAnchored(enabled: Boolean) {
        bubbleAnchored = enabled
    }

    fun configureBubbleMagneticSnap(enabled: Boolean) {
        bubbleMagneticSnap = enabled
    }

    fun configureBubbleScrollUpReveal(enabled: Boolean) {
        chrome.scrollUpRevealEnabled = enabled
    }

    fun configureBubbleAlpha(alpha: Float) {
        bubbleIdleAlpha = AppPreferences.sanitizeBubbleAlpha(alpha)
    }

    fun setEmptySurfaceVisible(visible: Boolean) {
        emptySurfaceVisibleState = visible
        if (visible) chrome.reveal()
    }

    /** Suppress all floating chrome (pill, rail, bubble) during HTML5 fullscreen playback. */
    fun setFullscreenSuppressed(suppressed: Boolean) {
        fullscreenSuppressedState = suppressed
        if (suppressed) {
            if (expanded) cancelExpandedInput() else cancelPendingEditorFocus()
            gestureActive = false
        }
    }

    /** Suppress floating wide rail/bubble while the docked Zen Sidebar is unfolded. */
    fun setSidebarDockedSuppressed(suppressed: Boolean) {
        sidebarDockedSuppressedState = suppressed
        if (suppressed) {
            if (expanded) cancelExpandedInput() else cancelPendingEditorFocus()
            gestureActive = false
        }
    }

    fun isFullscreenSuppressed(): Boolean = fullscreenSuppressedState

    fun onPageScroll(y: Int) {
        if (fullscreenSuppressedState || sidebarDockedSuppressedState) return
        val density = context?.resources?.displayMetrics?.density ?: return
        chrome.scroll(
            y = y,
            density = density,
            protected = expanded || gestureActive || modalActive() || recoveryVisible || emptySurfaceVisibleState,
        )
    }

    /** Auto-morph to bubble after navigating away from an empty/home surface. */
    fun collapseForNavigation() {
        if (wide) {
            val dockSide = BubbleGeometry.bubbleSideForWideDock(railRight)
            if (handleSide != dockSide) {
                handleSide = dockSide
                handlePositionRevision++
            }
        }
        chrome.collapseForNavigation(
            protected = gestureActive || modalActive() || recoveryVisible || emptySurfaceVisibleState,
        )
    }

    /** Manual user collapse into the floating bubble from the overflow menu. */
    fun collapseToBubble(): Boolean {
        if (wide) {
            val dockSide = BubbleGeometry.bubbleSideForWideDock(railRight)
            if (handleSide != dockSide) {
                handleSide = dockSide
                handlePositionRevision++
            }
        }
        return chrome.collapseManually(
            protected = expanded || gestureActive || recoveryVisible || emptySurfaceVisibleState,
        )
    }

    fun showHandlePositionPicker() {
        val ctx = context ?: return
        if (!isAdded || view == null) return
        val dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle(ctx.getString(R.string.handle_position_title))
            .setItems(arrayOf(
                ctx.getString(R.string.handle_position_left_edge),
                ctx.getString(R.string.handle_position_right_edge),
                ctx.getString(R.string.handle_position_move_up),
                ctx.getString(R.string.handle_position_move_down),
            )) { _, which ->
                handleSide = when (which) {
                    0 -> AppPreferences.SIDE_RAIL_LEFT
                    1 -> AppPreferences.SIDE_RAIL_RIGHT
                    else -> handleSide
                }
                handleHeight = CompactHandle.height(
                    handleHeight + when (which) {
                        2 -> -0.15f
                        3 -> 0.15f
                        else -> 0f
                    },
                )
                handlePositionRevision++
                onHandlePosition(handleSide, handleHeight)
            }.create()
        if (chromePrivate) {
            dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        dialog.show()
    }

    fun resetPageScroll() = chrome.resetScroll()
    fun revealControls() = chrome.reveal()
    fun controlsHidden(): Boolean = chrome.hidden

    fun updateRecoveryCard(state: com.flowlynx.browser.recovery.RecoveryCardUiState?) {
        recoveryCardState = state
        recoveryVisibilityChanged(state != null)
    }

    fun hostRecoveryCard(card: View) {
        hostedRecoveryCard = card
        applyRecoveryCardTonalText(card, chromeTheme, chromePrivate)
        recoveryVisibilityChanged(card.isVisible)
    }

    fun recoveryVisibilityChanged(visible: Boolean) {
        recoveryVisible = visible
        if (visible) chrome.reveal()
        recoveryRevision++
    }

    fun setStartupReady(ready: Boolean) {
        startupReadyState = ready
        if (!ready) {
            cancelPendingEditorFocus()
            view?.clearFocus()
            hideKeyboard()
        }
        view?.importantForAccessibility = if (ready) {
            View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        } else {
            View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
    }

    fun updateSecurityState(engineSecure: Boolean?) {
        lastEngineSecure = engineSecure
    }

    fun updateLoadingState(isLoading: Boolean, progress: Int) {
        pageLoading = isLoading
        pageLoadProgress = progress.coerceIn(0, 100)
    }

    fun updateUrlText(url: String?) {
        val next = url ?: ""
        lastUrl = next
        if (!expanded && draftUrl != next) {
            draftUrl = next
        }
    }

    fun updateTheme(theme: String, isPrivate: Boolean) {
        chromeTheme = theme
        chromePrivate = isPrivate
        hostedRecoveryCard?.let { applyRecoveryCardTonalText(it, theme, isPrivate) }
    }

    fun updateAppearance(themeMode: String, extraExpressiveRadii: Boolean) {
        chromeThemeMode = AppPreferences.resolveThemeMode(themeMode)
        chromeExtraExpressiveRadii = extraExpressiveRadii
        hostedRecoveryCard?.let { applyRecoveryCardTonalText(it, chromeTheme, chromePrivate) }
    }

    fun updateToolbarButtons(
        emoji: String,
        tabCount: Int,
        theme: String = WorkspaceTheme.THEME_SYSTEM,
        isPrivate: Boolean = false,
        workspaceName: String = this.workspaceName,
    ) {
        this.workspaceEmoji = emoji
        this.tabCount = tabCount
        this.workspaceName = workspaceName
        updateTheme(theme, isPrivate)
    }

    fun updateNavigationEnabled(canGoBack: Boolean, canGoForward: Boolean) {
        this.canGoBack = canGoBack
        this.canGoForward = canGoForward
    }

    fun updateExtensionCount(count: Int) {
        extensionCount = count.coerceAtLeast(0)
    }

    /** Request Compose focus return to a specific chrome button after dismissing a sheet. */
    fun requestControlFocus(target: ChromeFocusTarget) {
        chrome.reveal()
        focusReturnTarget = target
        focusReturnNonce++
    }

    fun focusUrlInput() {
        expand()
    }

    fun isUrlExpanded(): Boolean = expanded
    fun isExpanded(): Boolean = expanded
    fun lastExpandRequestUptime(): Long = expandRequestUptime

    /** Read-only state probes for instrumentation tests without XML view IDs. */
    fun currentUrlText(): String = lastUrl
    fun currentDraftUrl(): String = draftUrl
    fun currentTabCount(): Int = tabCount
    fun isEditorFocused(): Boolean = editorFocused

    /** Programmatic editor submission entry point (exercises the exact same UrlPill path). */
    fun submitDraftInput(rawInput: String) {
        draftUrl = rawInput
        handleSubmit()
    }

    private fun expand() {
        if (fullscreenSuppressedState || sidebarDockedSuppressedState || !startupReadyState || !isAdded || view == null || editorBlocked()) return
        expandRequestUptime = SystemClock.uptimeMillis()
        cancelPendingEditorFocus()
        val version = editorFocusVersion
        chrome.reveal()
        draftUrl = lastUrl
        setExpandedState(true)
        postEditorFocus(version, selectAll = true)
    }

    /** A dismissing overview can return window focus after its first posted request. */
    fun resumeEditorFocus() {
        if (!expanded || view == null) return
        postEditorFocus(editorFocusVersion, selectAll = false)
    }

    private fun postEditorFocus(version: Long, selectAll: Boolean) {
        val host = view ?: return
        val request = Runnable {
            if (version != editorFocusVersion || !expanded || !startupReadyState || !isAdded || isRemoving ||
                view == null || listener == null ||
                !viewLifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) ||
                activity?.isFinishing != false || activity?.isDestroyed != false || modalActive()
            ) return@Runnable
            pendingEditorFocus = null
            editorSelectAll = selectAll
            editorFocusRequestId++
        }
        pendingEditorFocus?.let(host::removeCallbacks)
        pendingEditorFocus = request
        host.post(request)
    }

    private fun collapseAfterSubmit() {
        cancelPendingEditorFocus()
        setExpandedState(false)
        editorFocused = false
        hideKeyboard()
    }

    /** Back/cancel: restore committed URL, hide keyboard, no history change. */
    fun cancelExpandedInput() {
        draftUrl = lastUrl
        collapseAfterSubmit()
    }

    /** Router-null path from the host: brief local error, stays expanded. */
    fun showSubmitError() {
        submitErrorRaised = true
        if (!expanded) expand()
        try {
            val root = view ?: return
            Snackbar.make(root, R.string.url_router_error, Snackbar.LENGTH_SHORT).show()
        } catch (_: Exception) {
        }
    }

    private fun handleSubmit() {
        val raw = draftUrl
        when (UrlPill.classifySubmit(raw)) {
            is UrlPill.SubmitDecision.NoopCollapse -> {
                collapseAfterSubmit()
            }
            is UrlPill.SubmitDecision.Navigate -> {
                submitErrorRaised = false
                val listener = actionListener
                listener?.onGoCLicked(raw)
                if (listener != null && !submitErrorRaised) {
                    collapseAfterSubmit()
                }
            }
            is UrlPill.SubmitDecision.RouterError -> {
                showSubmitError()
            }
        }
    }

    private fun copyCurrentUrlToClipboard() {
        val text = lastUrl
        if (text.isBlank()) return
        try {
            val ctx = context ?: return
            val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText(ctx.getString(R.string.desc_url_pill), text))
        } catch (_: Exception) {
        }
    }

    /** CONFIRM haptic for a committed workspace switch. */
    fun playConfirmHaptic() {
        com.flowlynx.browser.input.FlowlynxHaptics.confirm(view)
    }

    private fun hideKeyboard() {
        try {
            val token = view?.windowToken ?: return
            val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(token, 0)
        } catch (_: Exception) {
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        // Privacy: query/full input text never enters saved state.
        try {
            outState.remove("url_bar")
            outState.remove("query")
            outState.remove("url_input")
        } catch (_: Exception) {
        }
        super.onSaveInstanceState(outState)
    }

    override fun onPause() {
        super.onPause()
        cancelPendingEditorFocus()
        gestureActive = false
    }

    override fun onDestroyView() {
        cancelPendingEditorFocus()
        setExpandedState(false)
        gestureActive = false
        listener = null
        super.onDestroyView()
    }

    private fun applyRecoveryCardTonalText(card: View, theme: String, isPrivate: Boolean) {
        val ctx = context ?: return
        val systemDark = (ctx.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val dark = resolveDarkTheme(chromeThemeMode, systemDark)
        val tokens = WorkspaceTheme.deriveTonalTokens(theme, isPrivate, dark)
        card.findViewById<android.widget.TextView>(R.id.empty_recovery_text)
            ?.setTextColor(tokens.onSurface)
    }
}
