package com.flowlynx.browser.toolbar

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.flowlynx.R
import com.flowlynx.browser.ime.PrivateKeyboardGuard
import com.flowlynx.browser.input.FlowlynxHaptics
import com.flowlynx.browser.input.rememberFlowlynxHaptics
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.tabs.OverviewMotion
import com.flowlynx.browser.tabs.rememberOverviewMotionEnabled
import com.flowlynx.ui.theme.FlowlynxIcons
import com.flowlynx.ui.theme.FlowlynxMonoStyle
import com.flowlynx.ui.theme.OutfitFontFamily
import com.flowlynx.ui.theme.LocalFlowlynxRadii
import kotlin.math.abs

/** Stable Compose test tags for CAP-2 adaptive chrome controls. */
object ChromeTestTags {
    const val PHONE_PILL = "chrome-phone-pill"
    const val WIDE_RAIL = "chrome-wide-rail"
    const val BUBBLE = "chrome-expand-bubble"
    const val DRAG_BAR = "chrome-drag-bar"
    const val BTN_BACK = "chrome-btn-back"
    const val BTN_FORWARD = "chrome-btn-forward"
    const val BTN_SECURITY = "chrome-btn-security"
    const val URL_PILL = "chrome-url-pill"
    const val URL_INPUT = "chrome-url-input"
    const val BTN_TABS = "chrome-btn-tabs"
    const val BTN_MENU = "chrome-btn-menu"
    const val BTN_EXTENSIONS = "chrome-btn-extensions"
    const val BTN_RAIL_SWAP = "chrome-btn-rail-swap"
    const val RAIL_DRAG_HANDLE = "chrome-rail-drag-handle"
    const val OMNIBOX_POPOUT = "chrome-omnibox-popout"
    const val BTN_COPY_URL = "chrome-btn-copy-url"
    const val BTN_CLOSE_OMNIBOX = "chrome-btn-close-omnibox"
    const val SCRUB_PREVIEW = "chrome-scrub-preview"
    const val RAIL_DROPZONE_LEFT = "chrome-rail-dropzone-left"
    const val RAIL_DROPZONE_RIGHT = "chrome-rail-dropzone-right"
}

enum class ChromeFocusTarget {
    BACK,
    FORWARD,
    TABS,
    MENU,
    URL_PILL,
}

data class AdaptiveChromeUiState(
    val url: String = "",
    val draftUrl: String = "",
    val engineSecure: Boolean? = null,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val tabCount: Int = 0,
    val workspaceEmoji: String = "\uD83D\uDCBC",
    val workspaceName: String = "",
    val isPrivate: Boolean = false,
    val wide: Boolean = false,
    val railRight: Boolean = false,
    val expanded: Boolean = false,
    val startupReady: Boolean = true,
    val extensionCount: Int = 0,
    val isLoading: Boolean = false,
    val loadProgress: Int = 0,
    val editorFocusRequestId: Long = 0L,
    val editorSelectAll: Boolean = true,
    val focusReturnTarget: ChromeFocusTarget? = null,
    val focusReturnNonce: Long = 0L,
)

data class AdaptiveChromeCallbacks(
    val onBackClick: () -> Unit = {},
    val onBackLongPress: () -> Unit = {},
    val onForwardClick: () -> Unit = {},
    val onForwardLongPress: () -> Unit = {},
    val onSecurityClick: () -> Unit = {},
    val onUrlPillClick: () -> Unit = {},
    val onDraftUrlChange: (String) -> Unit = {},
    val onUrlSubmit: () -> Unit = {},
    val onUrlCancel: () -> Unit = {},
    val onCopyUrlClick: () -> Unit = {},
    val onTabsClick: () -> Unit = {},
    val onTabsLongPress: () -> Unit = {},
    val onMenuClick: () -> Unit = {},
    val onExtensionsClick: () -> Unit = {},
    val onRailSideChanged: (String) -> Unit = {},
    val onPillScrubPreview: (Int) -> String? = { null },
    val onPillScrubCommit: (Int) -> Unit = {},
    val onPillScrubCancel: () -> Unit = {},
    val onWorkspaceSwipe: (Int) -> Unit = {},
    val onDockSwipeUp: () -> Unit = {},
    val onDockScrubStart: () -> Boolean = { false },
    val onDockScrubProgress: (Float) -> Unit = {},
    val onDockScrubEnd: (Float, Float, Boolean) -> Unit = { _, _, _ -> },
    val onPreviousTab: () -> Unit = {},
    val onNextTab: () -> Unit = {},
    val onPreviousWorkspace: () -> Unit = {},
    val onNextWorkspace: () -> Unit = {},
    val onGestureActive: (Boolean) -> Unit = {},
    val onEditorFocusChanged: (Boolean) -> Unit = {},
    val onFocusReturnHandled: () -> Unit = {},
)

/**
 * Pure-Compose adaptive navigation bar hosting either the 5-control Phone pill
 * (`<600dp`) or the `72dp` left/right dockable Wide rail + horizontal omnibox popout (`>=600dp`).
 */
@Composable
fun BoxWithConstraintsScope.AdaptiveChromeBar(
    state: AdaptiveChromeUiState,
    callbacks: AdaptiveChromeCallbacks,
    interactive: Boolean,
    modifier: Modifier = Modifier,
) {
    val backFocus = remember { FocusRequester() }
    val forwardFocus = remember { FocusRequester() }
    val tabsFocus = remember { FocusRequester() }
    val menuFocus = remember { FocusRequester() }
    val pillFocus = remember { FocusRequester() }
    val editorFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    // Volatile editor TextFieldValue: strictly RAM-only (never rememberSaveable).
    var editorValue by remember { mutableStateOf(TextFieldValue(state.draftUrl)) }
    LaunchedEffect(state.draftUrl) {
        if (editorValue.text != state.draftUrl) {
            editorValue = TextFieldValue(state.draftUrl, TextRange(state.draftUrl.length))
        }
    }
    LaunchedEffect(state.editorFocusRequestId, state.expanded, interactive) {
        if (state.expanded && interactive && state.editorFocusRequestId > 0L) {
            if (state.editorSelectAll) {
                editorValue = TextFieldValue(state.draftUrl, TextRange(0, state.draftUrl.length))
            }
            runCatching { editorFocus.requestFocus() }
            keyboardController?.show()
        }
    }
    LaunchedEffect(state.expanded) {
        if (!state.expanded) {
            keyboardController?.hide()
            runCatching { focusManager.clearFocus(force = true) }
        }
    }
    LaunchedEffect(state.focusReturnNonce, interactive) {
        if (interactive && state.focusReturnNonce > 0L) {
            val requester = when (state.focusReturnTarget) {
                ChromeFocusTarget.BACK -> backFocus
                ChromeFocusTarget.FORWARD -> forwardFocus
                ChromeFocusTarget.TABS -> tabsFocus
                ChromeFocusTarget.MENU -> menuFocus
                ChromeFocusTarget.URL_PILL -> pillFocus
                null -> null
            }
            requester?.let { runCatching { it.requestFocus() } }
            callbacks.onFocusReturnHandled()
        }
    }

    val handleEditorCloseOrClear: () -> Unit = {
        when (UrlPill.resolveEditorCloseAction(editorValue.text)) {
            UrlPill.EditorCloseAction.CLEAR_TEXT -> {
                editorValue = TextFieldValue("")
                callbacks.onDraftUrlChange("")
                runCatching { editorFocus.requestFocus() }
                keyboardController?.show()
            }
            UrlPill.EditorCloseAction.DISMISS_EDITOR -> {
                callbacks.onUrlCancel()
            }
        }
    }

    if (!state.wide) {
        PhoneNavigationPill(
            state = state,
            callbacks = callbacks,
            interactive = interactive,
            editorValue = editorValue,
            onEditorValueChange = { next ->
                editorValue = next
                callbacks.onDraftUrlChange(next.text)
            },
            onEditorCloseOrClear = handleEditorCloseOrClear,
            backFocus = backFocus,
            forwardFocus = forwardFocus,
            tabsFocus = tabsFocus,
            menuFocus = menuFocus,
            pillFocus = pillFocus,
            editorFocus = editorFocus,
            modifier = modifier,
        )
    } else {
        WideNavigationRailWithPopout(
            state = state,
            callbacks = callbacks,
            interactive = interactive,
            editorValue = editorValue,
            onEditorValueChange = { next ->
                editorValue = next
                callbacks.onDraftUrlChange(next.text)
            },
            onEditorCloseOrClear = handleEditorCloseOrClear,
            backFocus = backFocus,
            forwardFocus = forwardFocus,
            tabsFocus = tabsFocus,
            menuFocus = menuFocus,
            pillFocus = pillFocus,
            editorFocus = editorFocus,
            modifier = modifier,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BoxWithConstraintsScope.PhoneNavigationPill(
    state: AdaptiveChromeUiState,
    callbacks: AdaptiveChromeCallbacks,
    interactive: Boolean,
    editorValue: TextFieldValue,
    onEditorValueChange: (TextFieldValue) -> Unit,
    onEditorCloseOrClear: () -> Unit,
    backFocus: FocusRequester,
    forwardFocus: FocusRequester,
    tabsFocus: FocusRequester,
    menuFocus: FocusRequester,
    pillFocus: FocusRequester,
    editorFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val radii = LocalFlowlynxRadii.current
    val density = LocalDensity.current
    val hostView = LocalView.current
    val motionEnabled = rememberOverviewMotionEnabled()
    val densityScale = density.density
    val scrubStepPx = with(density) { DockGestures.SCRUB_STEP_DP.dp.toPx() }

    val actionsEnabled = interactive && state.startupReady
    val domainText = UrlPill.domainLabelFor(state.url).ifEmpty { stringResource(R.string.url_hint) }
    val lockState = UrlPill.lockStateFor(state.url, state.engineSecure)
    val lockDesc = securityDescription(lockState)
    val collapsedUrlDesc = stringResource(R.string.desc_url_pill_collapsed)
    val badgeDesc = pluralStringResource(R.plurals.badge_announcement, state.tabCount, state.tabCount, state.workspaceName)
    val prevTabLabel = stringResource(R.string.action_prev_tab)
    val nextTabLabel = stringResource(R.string.action_next_tab)
    val prevWorkspaceLabel = stringResource(R.string.action_prev_workspace)
    val nextWorkspaceLabel = stringResource(R.string.action_next_workspace)
    val historyLabel = stringResource(R.string.action_show_history)

    var scrubPreviewText by remember { mutableStateOf<String?>(null) }
    var barRootOrigin by remember { mutableStateOf(Offset.Zero) }
    var barOriginInWindow by remember { mutableStateOf(Offset.Zero) }
    var pillRectInBar by remember { mutableStateOf(Rect.Zero) }
    val buttonRects = remember { mutableMapOf<String, Rect>() }
    val liveCallbacks = rememberUpdatedState(callbacks)
    val liveDomainText = rememberUpdatedState(domainText)

    LaunchedEffect(state.expanded, interactive) {
        if (state.expanded || !interactive) {
            scrubPreviewText = null
        }
    }

    val gestureArbiter = Modifier.pointerInput(
        state.expanded,
        state.startupReady,
        state.tabCount,
        interactive,
        scrubStepPx,
        motionEnabled,
        densityScale,
    ) {
        val touchSlop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!interactive || !state.startupReady ||
                DockGestures.shouldIgnoreDockGesture(state.expanded, startedInEditor = false)
            ) {
                return@awaitEachGesture
            }
            val edgeSlop = android.view.ViewConfiguration.get(hostView.context).scaledEdgeSlop
            val rootView = hostView.rootView
            val windowX = barOriginInWindow.x + down.position.x
            val windowY = barOriginInWindow.y + down.position.y
            if (edgeSlop > 0 && rootView.width > 0 && rootView.height > 0 && (
                    windowX <= edgeSlop || windowY <= edgeSlop ||
                        windowX >= rootView.width - edgeSlop || windowY >= rootView.height - edgeSlop
                    )
            ) {
                return@awaitEachGesture
            }
            val cb = liveCallbacks.value
            cb.onGestureActive(true)
            val startPos = down.position
            val startedInPill = pillRectInBar.contains(startPos)
            val startedInButton = buttonRects.values.any { it.contains(startPos) }
            val region = DockGestures.classifyRegion(
                inDock = true,
                inPill = startedInPill,
                inButton = startedInButton,
            )
            var axis = DockGestures.Axis.UNDECIDED
            var scrubActive = false
            var workspaceSwipeActive = false
            var scrubSteps = 0
            var multiTouch = false
            var cancelled = false
            var lastDx = 0f
            var lastDy = 0f
            var dockScrubActive = false
            var dockScrubReported = false
            var dockScrubProgress = 0f
            val velocityWindowMs = 100L
            val maxVelocitySamples = 8
            val moveSamples = ArrayList<Pair<Long, Float>>()
            moveSamples.add(down.uptimeMillis to 0f)
            var releaseEventTime = -1L

            fun recordMoveSample(upPx: Float, eventTime: Long) {
                moveSamples.add(eventTime to upPx)
                while (moveSamples.size > maxVelocitySamples) moveSamples.removeAt(0)
                while (moveSamples.size > 1 && eventTime - moveSamples.first().first > velocityWindowMs) {
                    moveSamples.removeAt(0)
                }
            }

            fun releaseUpwardDpPerMs(finalUpPx: Float, eventTime: Long): Float {
                moveSamples.add(eventTime to finalUpPx)
                while (moveSamples.size > maxVelocitySamples) moveSamples.removeAt(0)
                while (moveSamples.size > 1 && eventTime - moveSamples.first().first > velocityWindowMs) {
                    moveSamples.removeAt(0)
                }
                if (moveSamples.size < 2) return 0f
                val first = moveSamples.first()
                val last = moveSamples.last()
                val dt = last.first - first.first
                if (dt <= 0L) return 0f
                val velocityPxPerMs = (last.second - first.second) / dt
                if (!velocityPxPerMs.isFinite()) return 0f
                return velocityPxPerMs / densityScale
            }

            fun reportDockScrubProgress(upPx: Float) {
                if (!dockScrubActive) return
                val upDp = upPx / densityScale
                if (!dockScrubReported && upDp <= OverviewMotion.SCRUB_START_DP) return
                val next = OverviewMotion.progressForScrub(upDp)
                if (!dockScrubReported || next != dockScrubProgress) {
                    dockScrubReported = true
                    dockScrubProgress = next
                    cb.onDockScrubProgress(next)
                }
            }

            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val activeChanges = event.changes.filter { it.pressed }
                    if (event.changes.size > 1 || activeChanges.size > 1) {
                        if (!multiTouch) {
                            multiTouch = true
                            if (scrubActive) {
                                scrubActive = false
                                scrubPreviewText = null
                                cb.onPillScrubCancel()
                            }
                            if (dockScrubActive) {
                                dockScrubActive = false
                                val p = OverviewMotion.progressForScrub(-lastDy / densityScale)
                                cb.onDockScrubEnd(p, 0f, true)
                            }
                        }
                        event.changes.forEach { it.consume() }
                        if (activeChanges.isEmpty()) break
                        continue
                    }

                    val primary = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                    if (primary == null) {
                        cancelled = true
                        break
                    }
                    lastDx = primary.position.x - startPos.x
                    lastDy = primary.position.y - startPos.y
                    if (primary.pressed) recordMoveSample(-lastDy, primary.uptimeMillis)

                    if (!primary.pressed) {
                        releaseEventTime = primary.uptimeMillis
                        // Compose synthesizes ACTION_CANCEL as an already-consumed up event.
                        cancelled = primary.isConsumed
                        if (axis == DockGestures.Axis.VERTICAL || scrubActive || workspaceSwipeActive) {
                            primary.consume()
                        }
                        break
                    }

                    if (axis == DockGestures.Axis.UNDECIDED) {
                        val locked = DockGestures.lockAxis(lastDx, lastDy, touchSlop)
                        if (locked != DockGestures.Axis.UNDECIDED) {
                            axis = locked
                            when (axis) {
                                DockGestures.Axis.VERTICAL -> {
                                    primary.consume()
                                    if (motionEnabled && lastDy < 0f) {
                                        dockScrubActive = cb.onDockScrubStart()
                                        if (dockScrubActive) reportDockScrubProgress(-lastDy)
                                    }
                                }
                                DockGestures.Axis.HORIZONTAL -> {
                                    if (UrlPill.isScrubbable(state.tabCount)) {
                                        scrubActive = true
                                        scrubSteps = 0
                                        val preview = cb.onPillScrubPreview(0)
                                        scrubPreviewText = preview?.takeIf { it.isNotBlank() } ?: liveDomainText.value
                                        primary.consume()
                                    } else if (region == DockGestures.GestureRegion.OUTER_DOCK) {
                                        workspaceSwipeActive = true
                                        primary.consume()
                                    }
                                }
                                DockGestures.Axis.UNDECIDED -> Unit
                            }
                        }
                    } else {
                        when {
                            axis == DockGestures.Axis.VERTICAL -> {
                                primary.consume()
                                if (dockScrubActive) reportDockScrubProgress(-lastDy)
                            }
                            scrubActive -> {
                                val nextSteps = DockGestures.stepsFromDisplacement(lastDx, scrubStepPx)
                                if (nextSteps != scrubSteps) {
                                    scrubSteps = nextSteps
                                    val preview = cb.onPillScrubPreview(nextSteps)
                                    scrubPreviewText = preview?.takeIf { it.isNotBlank() } ?: liveDomainText.value
                                    if (DockGestures.shouldPlayHaptic(FlowlynxHaptics.shouldPerform(viewEnabled = hostView.isHapticFeedbackEnabled))) {
                                        FlowlynxHaptics.tick(hostView)
                                    }
                                }
                                primary.consume()
                            }
                            workspaceSwipeActive -> primary.consume()
                        }
                    }
                }
            } catch (cancelledEx: kotlinx.coroutines.CancellationException) {
                cancelled = true
                throw cancelledEx
            } finally {
                cb.onGestureActive(false)
                if (scrubActive) {
                    scrubPreviewText = null
                    val commitSteps = DockGestures.resolveNavBarSwipeSteps(
                        dxPx = lastDx,
                        stepPx = scrubStepPx,
                        quickSwipeMinPx = 20f * densityScale,
                    )
                    if (!cancelled && !multiTouch &&
                        DockGestures.shouldCommitScrub(commitSteps, cancelled = false, state.tabCount)
                    ) {
                        cb.onPillScrubCommit(commitSteps)
                    } else {
                        cb.onPillScrubCancel()
                    }
                } else if (dockScrubActive) {
                    dockScrubActive = false
                    val finalUpPx = -lastDy
                    val p = OverviewMotion.progressForScrub(finalUpPx / densityScale)
                    val releaseTime = if (releaseEventTime >= 0L) releaseEventTime else SystemClock.uptimeMillis()
                    val upwardDpPerMs = releaseUpwardDpPerMs(finalUpPx, releaseTime)
                    // Below the 10dp scrub start threshold the grab only releases
                    // its pending capture; never commit from velocity alone.
                    cb.onDockScrubEnd(p, upwardDpPerMs, cancelled || multiTouch || !dockScrubReported)
                } else if (!cancelled && !multiTouch) {
                    if (axis == DockGestures.Axis.VERTICAL &&
                        OverviewMotion.shouldOpenReducedMotion(-lastDy / densityScale)
                    ) {
                        cb.onDockSwipeUp()
                    } else if (workspaceSwipeActive && abs(lastDx) >= touchSlop) {
                        val direction = DockGestures.directionFromDx(lastDx)
                        if (direction != 0) cb.onWorkspaceSwipe(direction)
                    }
                }
            }
        }
    }

    val narrowPane = maxWidth < 300.dp
    Surface(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(
                horizontal = BubbleGeometry.PHONE_PILL_INSET_DP.dp,
                vertical = BubbleGeometry.PHONE_PILL_INSET_DP.dp,
            )
            .then(modifier)
            .fillMaxWidth()
            .heightIn(min = BubbleGeometry.PHONE_PILL_HEIGHT_DP.dp)
            .testTag(ChromeTestTags.PHONE_PILL)
            .onGloballyPositioned { coords ->
                barRootOrigin = coords.positionInRoot()
                barOriginInWindow = coords.positionInWindow()
            }
            .then(gestureArbiter),
        shape = RoundedCornerShape(radii.phonePill),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 6.dp,
    ) {
        AnimatedContent(
            targetState = state.expanded,
            transitionSpec = {
                if (!motionEnabled) {
                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                } else {
                    (fadeIn(tween(190, easing = OverviewMotion.EMPHASIZED_DECELERATE)) +
                        scaleIn(tween(190, easing = OverviewMotion.EMPHASIZED_DECELERATE), initialScale = 0.96f)) togetherWith
                        (fadeOut(tween(120, easing = OverviewMotion.EMPHASIZED_ACCELERATE)) +
                            scaleOut(tween(120, easing = OverviewMotion.EMPHASIZED_ACCELERATE), targetScale = 0.98f))
                }
            },
            label = "phone-pill-omnibox",
        ) { isExpanded ->
        if (isExpanded) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = BubbleGeometry.PHONE_PILL_HEIGHT_DP.dp)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SecurityGlyphIcon(
                            isPrivate = state.isPrivate,
                            lockState = lockState,
                            isEditor = true,
                        )
                        VolatileOmniboxInput(
                            value = editorValue,
                            onValueChange = onEditorValueChange,
                            enabled = actionsEnabled,
                            onSubmit = callbacks.onUrlSubmit,
                            focusRequester = editorFocus,
                            onFocusChanged = callbacks.onEditorFocusChanged,
                            isPrivate = state.isPrivate,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                val isClearAction = UrlPill.resolveEditorCloseAction(editorValue.text) ==
                    UrlPill.EditorCloseAction.CLEAR_TEXT
                ChromeIconTarget(
                    tag = ChromeTestTags.BTN_CLOSE_OMNIBOX,
                    contentDescription = stringResource(
                        if (isClearAction) R.string.desc_clear_url_editor else R.string.desc_close_url_editor,
                    ),
                    enabled = actionsEnabled,
                    onClick = onEditorCloseOrClear,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = ChromeIcons.Close,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp)
                    .then(if (narrowPane) Modifier.horizontalScroll(rememberScrollState()) else Modifier),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                    // 1. Back
                    HistoryNavButton(
                        tag = ChromeTestTags.BTN_BACK,
                        icon = FlowlynxIcons.ArrowBack,
                        description = stringResource(R.string.tooltip_back_history),
                        historyActionLabel = historyLabel,
                        canGo = state.canGoBack,
                        enabled = actionsEnabled,
                        focusRequester = backFocus,
                        onClick = callbacks.onBackClick,
                        onLongPress = callbacks.onBackLongPress,
                        modifier = Modifier
                            .size(width = 36.dp, height = 40.dp)
                            .recordRectInBar(barRootOrigin) { buttonRects["back"] = it },
                    )
                    // 2. Forward
                    HistoryNavButton(
                        tag = ChromeTestTags.BTN_FORWARD,
                        icon = FlowlynxIcons.ArrowForward,
                        description = stringResource(R.string.tooltip_forward_history),
                        historyActionLabel = historyLabel,
                        canGo = state.canGoForward,
                        enabled = actionsEnabled,
                        focusRequester = forwardFocus,
                        onClick = callbacks.onForwardClick,
                        onLongPress = callbacks.onForwardLongPress,
                        modifier = Modifier
                            .size(width = 36.dp, height = 40.dp)
                            .recordRectInBar(barRootOrigin) { buttonRects["forward"] = it },
                    )
                    // 3. URL Pill + inline lock/shield security icon + volatile scrub preview
                    val urlPillModifier = if (narrowPane) {
                        Modifier.widthIn(min = 124.dp).height(40.dp)
                    } else {
                        Modifier.weight(1f).widthIn(min = 80.dp).height(40.dp)
                    }
                    Surface(
                        modifier = urlPillModifier
                            .recordRectInBar(barRootOrigin) { pillRectInBar = it },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            PillLoadingOverlay(
                                isLoading = state.isLoading,
                                loadProgress = state.loadProgress,
                                motionEnabled = motionEnabled,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(start = 6.dp, end = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                // Inline security/shield-lock (or search focus when empty) target
                                val emptySearchPrompt = stringResource(R.string.url_hint)
                                val isEmptySearchIcon = !state.isPrivate && state.url.isBlank()
                                Box(
                                    modifier = Modifier
                                        .testTag(ChromeTestTags.BTN_SECURITY)
                                        .size(width = 30.dp, height = 40.dp)
                                        .clickable(
                                            enabled = actionsEnabled,
                                            role = Role.Button,
                                            onClick = {
                                                FlowlynxHaptics.tap(hostView)
                                                if (isEmptySearchIcon) {
                                                    callbacks.onUrlPillClick()
                                                } else {
                                                    callbacks.onSecurityClick()
                                                }
                                            },
                                        )
                                        .semantics {
                                            contentDescription = if (isEmptySearchIcon) emptySearchPrompt else lockDesc
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (state.isPrivate) {
                                        Icon(
                                            imageVector = FlowlynxIcons.ShieldLock,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    } else if (state.url.isBlank()) {
                                        Icon(
                                            imageVector = FlowlynxIcons.Search,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    } else {
                                        SecurityGlyphIcon(
                                            isPrivate = false,
                                            lockState = lockState,
                                            isEditor = false,
                                        )
                                    }
                                }
                                // Domain capsule click area
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .testTag(ChromeTestTags.URL_PILL)
                                        .focusRequester(pillFocus)
                                        .focusable()
                                        .clickable(
                                            enabled = actionsEnabled,
                                            role = Role.Button,
                                            onClick = {
                                                FlowlynxHaptics.tap(hostView)
                                                callbacks.onUrlPillClick()
                                            },
                                        )
                                        .semantics {
                                            contentDescription = collapsedUrlDesc
                                            customActions = listOf(
                                                CustomAccessibilityAction(prevTabLabel) {
                                                    callbacks.onPreviousTab()
                                                    true
                                                },
                                                CustomAccessibilityAction(nextTabLabel) {
                                                    callbacks.onNextTab()
                                                    true
                                                },
                                            )
                                        },
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    Text(
                                        text = domainText,
                                        style = FlowlynxMonoStyle.copy(
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            // Volatile floating scrub preview strictly inside the URL pill bounds
                            val preview = scrubPreviewText
                            if (preview != null) {
                                val previewDesc = stringResource(R.string.scrub_preview_desc, preview)
                                Surface(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .testTag(ChromeTestTags.SCRUB_PREVIEW)
                                        .semantics {
                                            contentDescription = previewDesc
                                            liveRegion = LiveRegionMode.Polite
                                        },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 12.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = preview,
                                            style = FlowlynxMonoStyle.copy(
                                                color = MaterialTheme.colorScheme.onSurface,
                                                fontWeight = FontWeight.Bold,
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    // 4. Tabs badge
                    TabsCountButton(
                        tag = ChromeTestTags.BTN_TABS,
                        count = state.tabCount,
                        badgeDesc = badgeDesc,
                        prevWorkspaceLabel = prevWorkspaceLabel,
                        nextWorkspaceLabel = nextWorkspaceLabel,
                        enabled = actionsEnabled,
                        cornerRadius = 16.dp,
                        focusRequester = tabsFocus,
                        onClick = callbacks.onTabsClick,
                        onLongPress = callbacks.onTabsLongPress,
                        onPreviousWorkspace = callbacks.onPreviousWorkspace,
                        onNextWorkspace = callbacks.onNextWorkspace,
                        modifier = Modifier
                            .size(width = 40.dp, height = 40.dp)
                            .recordRectInBar(barRootOrigin) { buttonRects["tabs"] = it },
                    )
                    // 5. Overflow Menu
                    ChromeIconTarget(
                        tag = ChromeTestTags.BTN_MENU,
                        contentDescription = stringResource(R.string.desc_menu),
                        enabled = actionsEnabled,
                        onClick = callbacks.onMenuClick,
                        focusRequester = menuFocus,
                        modifier = Modifier
                            .size(width = 36.dp, height = 40.dp)
                            .recordRectInBar(barRootOrigin) { buttonRects["menu"] = it },
                    ) {
                        Icon(
                            imageVector = FlowlynxIcons.MoreVert,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BoxWithConstraintsScope.WideNavigationRailWithPopout(
    state: AdaptiveChromeUiState,
    callbacks: AdaptiveChromeCallbacks,
    interactive: Boolean,
    editorValue: TextFieldValue,
    onEditorValueChange: (TextFieldValue) -> Unit,
    onEditorCloseOrClear: () -> Unit,
    backFocus: FocusRequester,
    forwardFocus: FocusRequester,
    tabsFocus: FocusRequester,
    menuFocus: FocusRequester,
    pillFocus: FocusRequester,
    editorFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val radii = LocalFlowlynxRadii.current
    val density = LocalDensity.current
    val densityScale = density.density
    val hostView = LocalView.current
    val liveCallbacks = rememberUpdatedState(callbacks)
    val paneWidthPx = with(density) { maxWidth.toPx() }
    val railWidthPx = with(density) { BubbleGeometry.WIDE_RAIL_WIDTH_DP.dp.toPx() }
    val railInsetPx = with(density) { BubbleGeometry.WIDE_RAIL_INSET_DP.dp.toPx() }
    val actionsEnabled = interactive && state.startupReady

    val domainText = UrlPill.domainLabelFor(state.url).ifEmpty { stringResource(R.string.side_rail_search) }
    val lockState = UrlPill.lockStateFor(state.url, state.engineSecure)
    val lockDesc = securityDescription(lockState)
    val collapsedUrlDesc = stringResource(R.string.desc_url_pill_collapsed)
    val extensionsDesc = stringResource(R.string.extensions_title)
    val badgeDesc = pluralStringResource(R.plurals.badge_announcement, state.tabCount, state.tabCount, state.workspaceName)
    val prevTabLabel = stringResource(R.string.action_prev_tab)
    val nextTabLabel = stringResource(R.string.action_next_tab)
    val prevWorkspaceLabel = stringResource(R.string.action_prev_workspace)
    val nextWorkspaceLabel = stringResource(R.string.action_next_workspace)
    val historyLabel = stringResource(R.string.action_show_history)
    val dockLeftLabel = stringResource(R.string.rail_dock_left)
    val dockRightLabel = stringResource(R.string.rail_dock_right)
    val dragHandleDesc = stringResource(R.string.rail_dock_handle_desc)
    val dockToLeftDesc = stringResource(R.string.rail_dock_to_left_desc)
    val dockToRightDesc = stringResource(R.string.rail_dock_to_right_desc)
    val copyUrlDesc = stringResource(R.string.action_copy_url)
    val clearUrlDesc = stringResource(R.string.desc_clear_url_editor)
    val closeUrlDesc = stringResource(R.string.desc_close_url_editor)

    var draggingRail by remember { mutableStateOf(false) }
    var railDragOffsetX by remember { mutableFloatStateOf(0f) }
    var railTabSwipeOffsetX by remember { mutableFloatStateOf(0f) }
    var railRootOrigin by remember { mutableStateOf(Offset.Zero) }
    var dragHandleRectInRail by remember { mutableStateOf(Rect.Zero) }

    val railTabSwipeArbiter = Modifier.pointerInput(
        state.expanded,
        state.startupReady,
        state.tabCount,
        interactive,
        densityScale,
    ) {
        val touchSlop = viewConfiguration.touchSlop
        val commitThresholdPx = 24f * densityScale
        val maxVisualShiftPx = 10f * densityScale
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!interactive || !state.startupReady ||
                DockGestures.shouldIgnoreDockGesture(state.expanded, startedInEditor = false) ||
                !UrlPill.isScrubbable(state.tabCount) ||
                dragHandleRectInRail.contains(down.position)
            ) {
                return@awaitEachGesture
            }
            val cb = liveCallbacks.value
            val startPos = down.position
            var axis = DockGestures.Axis.UNDECIDED
            var horizontalActive = false
            var multiTouch = false
            var cancelled = false
            var hapticFired = false
            var lastDx = 0f
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val activeChanges = event.changes.filter { it.pressed }
                    if (event.changes.size > 1 || activeChanges.size > 1) {
                        multiTouch = true
                        if (horizontalActive) event.changes.forEach { it.consume() }
                        if (activeChanges.isEmpty()) break
                        continue
                    }
                    val primary = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                    if (primary == null) {
                        cancelled = true
                        break
                    }
                    lastDx = primary.position.x - startPos.x
                    val lastDy = primary.position.y - startPos.y
                    if (!primary.pressed) {
                        cancelled = primary.isConsumed
                        if (horizontalActive) primary.consume()
                        break
                    }
                    if (axis == DockGestures.Axis.UNDECIDED) {
                        val locked = DockGestures.lockAxis(lastDx, lastDy, touchSlop)
                        if (locked == DockGestures.Axis.VERTICAL) {
                            break
                        } else if (locked == DockGestures.Axis.HORIZONTAL) {
                            axis = locked
                            horizontalActive = true
                            cb.onGestureActive(true)
                            primary.consume()
                        }
                    } else if (horizontalActive) {
                        primary.consume()
                        railTabSwipeOffsetX = (lastDx * 0.28f).coerceIn(-maxVisualShiftPx, maxVisualShiftPx)
                        if (!hapticFired && abs(lastDx) >= commitThresholdPx) {
                            hapticFired = true
                            if (DockGestures.shouldPlayHaptic(FlowlynxHaptics.shouldPerform(viewEnabled = hostView.isHapticFeedbackEnabled))) {
                                FlowlynxHaptics.tick(hostView)
                            }
                        }
                    }
                }
            } catch (cancelledEx: kotlinx.coroutines.CancellationException) {
                cancelled = true
                throw cancelledEx
            } finally {
                railTabSwipeOffsetX = 0f
                if (horizontalActive) {
                    cb.onGestureActive(false)
                    if (!cancelled && !multiTouch && abs(lastDx) >= commitThresholdPx) {
                        val direction = DockGestures.directionFromDx(lastDx)
                        if (direction != 0) cb.onPillScrubCommit(direction)
                    }
                }
            }
        }
    }

    val baseRailCenterX = if (state.railRight) {
        paneWidthPx - railInsetPx - railWidthPx / 2f
    } else {
        railInsetPx + railWidthPx / 2f
    }
    val draggedCenterX = baseRailCenterX + railDragOffsetX
    val hoverRight = draggedCenterX >= paneWidthPx / 2f

    // Drop-zone indicators while dragging the wide rail to re-dock Left/Right
    if (draggingRail && interactive) {
        RailDropZone(
            tag = ChromeTestTags.RAIL_DROPZONE_LEFT,
            label = dockLeftLabel,
            highlighted = !hoverRight,
            modifier = Modifier
                .align(AbsoluteAlignment.CenterLeft)
                .padding(start = BubbleGeometry.WIDE_RAIL_INSET_DP.dp, top = 24.dp, bottom = 24.dp),
        )
        RailDropZone(
            tag = ChromeTestTags.RAIL_DROPZONE_RIGHT,
            label = dockRightLabel,
            highlighted = hoverRight,
            modifier = Modifier
                .align(AbsoluteAlignment.CenterRight)
                .padding(end = BubbleGeometry.WIDE_RAIL_INSET_DP.dp, top = 24.dp, bottom = 24.dp),
        )
    }

    // 72dp vertical rail anchored left or right
    val railAlignment = if (state.railRight) AbsoluteAlignment.CenterRight else AbsoluteAlignment.CenterLeft
    Surface(
        modifier = Modifier
            .align(railAlignment)
            .padding(
                horizontal = BubbleGeometry.WIDE_RAIL_INSET_DP.dp,
                vertical = BubbleGeometry.WIDE_RAIL_INSET_DP.dp,
            )
            .then(modifier)
            .graphicsLayer {
                translationX = railDragOffsetX + railTabSwipeOffsetX
            }
            .width(BubbleGeometry.WIDE_RAIL_WIDTH_DP.dp)
            .heightIn(max = (maxHeight - (BubbleGeometry.WIDE_RAIL_INSET_DP * 2f).dp).coerceAtLeast(96.dp))
            .testTag(ChromeTestTags.WIDE_RAIL)
            .onGloballyPositioned { coords ->
                railRootOrigin = coords.positionInRoot()
            }
            .then(railTabSwipeArbiter),
        shape = RoundedCornerShape(radii.wideRail),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 6.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 10.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // 1. Horizontal drag-to-dock handle
            Box(
                modifier = Modifier
                    .testTag(ChromeTestTags.RAIL_DRAG_HANDLE)
                    .fillMaxWidth()
                    .height(48.dp)
                    .recordRectInBar(railRootOrigin) { dragHandleRectInRail = it }
                    .semantics { contentDescription = dragHandleDesc }
                    .pointerInput(state.railRight, paneWidthPx, actionsEnabled) {
                        if (!actionsEnabled) return@pointerInput
                        var railDragActive = false
                        fun finishRailDrag(commit: Boolean) {
                            if (!railDragActive) return
                            railDragActive = false
                            val nextSide = if (baseRailCenterX + railDragOffsetX >= paneWidthPx / 2f) {
                                AppPreferences.SIDE_RAIL_RIGHT
                            } else {
                                AppPreferences.SIDE_RAIL_LEFT
                            }
                            draggingRail = false
                            railDragOffsetX = 0f
                            callbacks.onGestureActive(false)
                            if (commit) callbacks.onRailSideChanged(nextSide)
                        }
                        try {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    railDragActive = true
                                    draggingRail = true
                                    railDragOffsetX = 0f
                                    callbacks.onGestureActive(true)
                                },
                                onDragCancel = { finishRailDrag(commit = false) },
                                onDragEnd = { finishRailDrag(commit = true) },
                            ) { change, dragAmount ->
                                change.consume()
                                railDragOffsetX = (railDragOffsetX + dragAmount)
                                    .coerceIn(-paneWidthPx * 0.85f, paneWidthPx * 0.85f)
                            }
                        } finally {
                            finishRailDrag(commit = false)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = FlowlynxIcons.DragIndicator,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(19.dp),
                )
            }

            // 2. Left / Right dock swap toggle
            Surface(
                modifier = Modifier
                    .testTag(ChromeTestTags.BTN_RAIL_SWAP)
                    .size(width = 40.dp, height = 34.dp)
                    .clickable(
                        enabled = actionsEnabled,
                        role = Role.Button,
                        onClick = {
                            val next = if (state.railRight) {
                                AppPreferences.SIDE_RAIL_LEFT
                            } else {
                                AppPreferences.SIDE_RAIL_RIGHT
                            }
                            callbacks.onRailSideChanged(next)
                        },
                    )
                    .semantics {
                        contentDescription = if (state.railRight) dockToLeftDesc else dockToRightDesc
                    },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = FlowlynxIcons.SwapHoriz,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            // 3. Back & Forward
            HistoryNavButton(
                tag = ChromeTestTags.BTN_BACK,
                icon = FlowlynxIcons.ArrowBack,
                description = stringResource(R.string.tooltip_back_history),
                historyActionLabel = historyLabel,
                canGo = state.canGoBack,
                enabled = actionsEnabled,
                focusRequester = backFocus,
                onClick = callbacks.onBackClick,
                onLongPress = callbacks.onBackLongPress,
                modifier = Modifier.size(width = 44.dp, height = 38.dp),
            )
            HistoryNavButton(
                tag = ChromeTestTags.BTN_FORWARD,
                icon = FlowlynxIcons.ArrowForward,
                description = stringResource(R.string.tooltip_forward_history),
                historyActionLabel = historyLabel,
                canGo = state.canGoForward,
                enabled = actionsEnabled,
                focusRequester = forwardFocus,
                onClick = callbacks.onForwardClick,
                onLongPress = callbacks.onForwardLongPress,
                modifier = Modifier.size(width = 44.dp, height = 38.dp),
            )

            // 4. Vertical -90° Rotated Domain Capsule
            Surface(
                modifier = Modifier
                    .width(52.dp)
                    .heightIn(min = 96.dp, max = 168.dp),
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp, horizontal = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val emptySearchPrompt = stringResource(R.string.url_hint)
                    val isEmptySearchIcon = !state.isPrivate && state.url.isBlank()
                    Box(
                        modifier = Modifier
                            .testTag(ChromeTestTags.BTN_SECURITY)
                            .size(48.dp)
                            .clickable(
                                enabled = actionsEnabled,
                                role = Role.Button,
                                onClick = {
                                    if (isEmptySearchIcon) {
                                        callbacks.onUrlPillClick()
                                    } else {
                                        callbacks.onSecurityClick()
                                    }
                                },
                            )
                            .semantics {
                                contentDescription = if (isEmptySearchIcon) emptySearchPrompt else lockDesc
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (state.isPrivate) {
                            Icon(
                                imageVector = FlowlynxIcons.ShieldLock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                        } else if (state.url.isBlank()) {
                            Icon(
                                imageVector = FlowlynxIcons.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                        } else {
                            SecurityGlyphIcon(
                                isPrivate = false,
                                lockState = lockState,
                                isEditor = false,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .testTag(ChromeTestTags.URL_PILL)
                            .focusRequester(pillFocus)
                            .focusable()
                            .fillMaxWidth()
                            .heightIn(min = 56.dp, max = 120.dp)
                            .clickable(
                                enabled = actionsEnabled,
                                role = Role.Button,
                                onClick = {
                                    if (state.expanded) callbacks.onUrlCancel()
                                    else callbacks.onUrlPillClick()
                                },
                            )
                            .semantics {
                                contentDescription = collapsedUrlDesc
                                customActions = listOf(
                                    CustomAccessibilityAction(prevTabLabel) {
                                        callbacks.onPreviousTab()
                                        true
                                    },
                                    CustomAccessibilityAction(nextTabLabel) {
                                        callbacks.onNextTab()
                                        true
                                    },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = domainText,
                            style = FlowlynxMonoStyle.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.rotateCounterClockwise90(),
                        )
                    }
                }
            }

            // 5. Tabs count badge
            TabsCountButton(
                tag = ChromeTestTags.BTN_TABS,
                count = state.tabCount,
                badgeDesc = badgeDesc,
                prevWorkspaceLabel = prevWorkspaceLabel,
                nextWorkspaceLabel = nextWorkspaceLabel,
                enabled = actionsEnabled,
                cornerRadius = 18.dp,
                focusRequester = tabsFocus,
                onClick = callbacks.onTabsClick,
                onLongPress = callbacks.onTabsLongPress,
                onPreviousWorkspace = callbacks.onPreviousWorkspace,
                onNextWorkspace = callbacks.onNextWorkspace,
                modifier = Modifier.size(48.dp),
            )

            // 6. Extensions pill
            Surface(
                modifier = Modifier
                    .testTag(ChromeTestTags.BTN_EXTENSIONS)
                    .size(width = 48.dp, height = 48.dp)
                    .clickable(
                        enabled = actionsEnabled,
                        role = Role.Button,
                        onClick = callbacks.onExtensionsClick,
                    )
                    .semantics {
                        contentDescription = extensionsDesc
                    },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = FlowlynxIcons.Extension,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    if (state.extensionCount > 0) {
                        Text(
                            text = state.extensionCount.toString(),
                            style = FlowlynxMonoStyle.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            modifier = Modifier.padding(start = 2.dp),
                        )
                    }
                }
            }

            // 7. Overflow Menu
            ChromeIconTarget(
                tag = ChromeTestTags.BTN_MENU,
                contentDescription = stringResource(R.string.desc_menu),
                enabled = actionsEnabled,
                onClick = callbacks.onMenuClick,
                focusRequester = menuFocus,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = FlowlynxIcons.MoreVert,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }

    // Horizontal Omnibox Popout beside the Wide Rail (<=350dp, <=74% width, Copy + Close)
    val wideMotionEnabled = rememberOverviewMotionEnabled()
    val railClearanceDp = BubbleGeometry.WIDE_RAIL_WIDTH_DP + BubbleGeometry.WIDE_RAIL_INSET_DP + 10f
    val popoutWidth = BubbleGeometry.omniboxPopoutWidthDp(maxWidth.value).dp
        .coerceAtMost((maxWidth - (railClearanceDp + 12f).dp).coerceAtLeast(160.dp))
    val popoutAlignment = if (state.railRight) AbsoluteAlignment.CenterRight else AbsoluteAlignment.CenterLeft
    val popoutPadding = if (state.railRight) {
        Modifier.padding(end = railClearanceDp.dp, start = 12.dp)
    } else {
        Modifier.padding(start = railClearanceDp.dp, end = 12.dp)
    }
    AnimatedVisibility(
        visible = state.expanded && interactive,
        modifier = Modifier
            .align(popoutAlignment)
            .then(popoutPadding),
        enter = if (wideMotionEnabled) {
            fadeIn(tween(200, easing = OverviewMotion.EMPHASIZED_DECELERATE)) +
                slideInHorizontally(
                    animationSpec = tween(220, easing = OverviewMotion.EMPHASIZED_DECELERATE),
                    initialOffsetX = { if (state.railRight) it / 4 else -it / 4 },
                )
        } else {
            fadeIn(tween(0))
        },
        exit = if (wideMotionEnabled) {
            fadeOut(tween(140, easing = OverviewMotion.EMPHASIZED_ACCELERATE)) +
                slideOutHorizontally(
                    animationSpec = tween(150, easing = OverviewMotion.EMPHASIZED_ACCELERATE),
                    targetOffsetX = { if (state.railRight) it / 5 else -it / 5 },
                )
        } else {
            fadeOut(tween(0))
        },
    ) {
        Surface(
            modifier = Modifier
                .width(popoutWidth)
                .heightIn(min = 56.dp)
                .testTag(ChromeTestTags.OMNIBOX_POPOUT),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
            shadowElevation = 8.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier.padding(start = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    SecurityGlyphIcon(
                        isPrivate = state.isPrivate,
                        lockState = lockState,
                        isEditor = true,
                    )
                }
                VolatileOmniboxInput(
                    value = editorValue,
                    onValueChange = onEditorValueChange,
                    enabled = actionsEnabled,
                    onSubmit = callbacks.onUrlSubmit,
                    focusRequester = editorFocus,
                    onFocusChanged = callbacks.onEditorFocusChanged,
                    isPrivate = state.isPrivate,
                    modifier = Modifier.weight(1f),
                )
                // Copy URL button
                Surface(
                    modifier = Modifier
                        .testTag(ChromeTestTags.BTN_COPY_URL)
                        .size(48.dp)
                        .clickable(
                            enabled = actionsEnabled,
                            role = Role.Button,
                            onClick = callbacks.onCopyUrlClick,
                        )
                        .semantics { contentDescription = copyUrlDesc },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = ChromeIcons.Copy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                // Clear text when non-empty (keeping keyboard open), or close popout when empty.
                val wideIsClearAction = UrlPill.resolveEditorCloseAction(editorValue.text) ==
                    UrlPill.EditorCloseAction.CLEAR_TEXT
                Surface(
                    modifier = Modifier
                        .testTag(ChromeTestTags.BTN_CLOSE_OMNIBOX)
                        .size(48.dp)
                        .clickable(
                            enabled = actionsEnabled,
                            role = Role.Button,
                            onClick = onEditorCloseOrClear,
                        )
                        .semantics { contentDescription = if (wideIsClearAction) clearUrlDesc else closeUrlDesc },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = ChromeIcons.Close,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 46dp visual (48dp touch-target) dual-contrast expand bubble driven strictly via GPU `graphicsLayer`.
 * Decouples container glass fill opacity from its dark outer halo + light inner rim + glyph floor so it
 * stays legible on solid white and solid black pages at low transparency, and supports static Anchor mode.
 * Enforces `<=200dp` system gesture exclusion bounded to the visible bubble and exposes TalkBack actions.
 */
@Composable
internal fun BoxWithConstraintsScope.MovableExpandBubble(
    wide: Boolean,
    railRight: Boolean,
    handleSide: String,
    handleHeight: Float,
    anchored: Boolean = false,
    magneticSnap: Boolean,
    motionEnabled: Boolean,
    visible: Boolean,
    morphProgress: Float,
    morphVector: MorphVector,
    bubblePos: BubblePosition,
    bubbleSizePx: Float,
    paneWidthPx: Float,
    paneHeightPx: Float,
    edgeInsetPx: Float,
    dragging: Boolean,
    bubbleIdleAlpha: Float = BubbleGeometry.BUBBLE_IDLE_ALPHA,
    isLoading: Boolean = false,
    loadProgress: Int = 0,
    tuckedForVerticalVideo: Boolean = false,
    onDragStart: () -> Unit,
    onDragDelta: (Float, Float) -> Unit,
    onDragEnd: (cancelled: Boolean) -> Unit,
    onAccessibilityMove: (String, Float) -> Unit,
    onExpand: () -> Unit,
) {
    val radii = LocalFlowlynxRadii.current
    val density = LocalDensity.current
    val spatialSpring = remember {
        spring<Float>(
            dampingRatio = BubbleGeometry.SPATIAL_SPRING_DAMPING,
            stiffness = Spring.StiffnessMediumLow,
        )
    }
    val targetArrowDegrees = BubbleGeometry.arrowRotationDegrees(
        wide = wide,
        bubbleXPx = bubblePos.xPx,
        bubbleYPx = bubblePos.yPx,
        bubbleSizePx = bubbleSizePx,
        paneWidthPx = paneWidthPx,
        paneHeightPx = paneHeightPx,
    )
    val animatedArrowDegrees by animateFloatAsState(
        targetValue = targetArrowDegrees,
        animationSpec = spatialSpring,
        label = "bubble-arrow-rotation",
    )
    val arrowDegrees = if (motionEnabled) animatedArrowDegrees else targetArrowDegrees

    val isTuckedEdgeHandle = tuckedForVerticalVideo && visible && !dragging
    val isRightHalf = bubblePos.xPx + bubbleSizePx / 2f >= paneWidthPx / 2f
    val targetWidthDp = if (isTuckedEdgeHandle) BubbleGeometry.SHORTS_TUCK_WIDTH_DP else BubbleGeometry.BUBBLE_SIZE_DP
    val targetHeightDp = if (isTuckedEdgeHandle) BubbleGeometry.SHORTS_TUCK_HEIGHT_DP else BubbleGeometry.BUBBLE_SIZE_DP
    val animatedWidthDp by animateFloatAsState(
        targetValue = targetWidthDp,
        animationSpec = spatialSpring,
        label = "bubble-tuck-width",
    )
    val animatedHeightDp by animateFloatAsState(
        targetValue = targetHeightDp,
        animationSpec = spatialSpring,
        label = "bubble-tuck-height",
    )
    val effectiveWidthDp = if (motionEnabled) animatedWidthDp else targetWidthDp
    val effectiveHeightDp = if (motionEnabled) animatedHeightDp else targetHeightDp
    val effectiveWidthPx = with(density) { effectiveWidthDp.dp.toPx() }
    val tuckedTranslationX = if (isTuckedEdgeHandle) {
        if (isRightHalf) (paneWidthPx - effectiveWidthPx).coerceAtLeast(0f) else 0f
    } else {
        bubblePos.xPx
    }

    val animatedDragScale by animateFloatAsState(
        targetValue = if (dragging) BubbleGeometry.BUBBLE_DRAG_SCALE else 1f,
        animationSpec = spatialSpring,
        label = "bubble-drag-scale",
    )
    val resolvedIdleAlpha = AppPreferences.sanitizeBubbleAlpha(bubbleIdleAlpha)
    val targetFillAlpha = when {
        dragging -> maxOf(BubbleGeometry.BUBBLE_DRAG_ALPHA, BubbleGeometry.resolvedBubbleContainerAlpha(resolvedIdleAlpha))
        isTuckedEdgeHandle -> minOf(BubbleGeometry.SHORTS_TUCK_ALPHA, BubbleGeometry.resolvedBubbleContainerAlpha(resolvedIdleAlpha))
        else -> BubbleGeometry.resolvedBubbleContainerAlpha(resolvedIdleAlpha)
    }
    val animatedFillAlpha by animateFloatAsState(
        targetValue = targetFillAlpha,
        animationSpec = spatialSpring,
        label = "bubble-fill-alpha",
    )
    val fillAlpha = if (motionEnabled) animatedFillAlpha else targetFillAlpha
    val outerHaloAlpha = if (dragging) {
        BubbleGeometry.BUBBLE_OUTER_HALO_MAX_ALPHA
    } else {
        BubbleGeometry.resolvedBubbleOuterHaloAlpha(resolvedIdleAlpha)
    }
    val innerStrokeAlpha = if (dragging) {
        BubbleGeometry.BUBBLE_INNER_STROKE_MAX_ALPHA
    } else {
        BubbleGeometry.resolvedBubbleInnerStrokeAlpha(resolvedIdleAlpha)
    }
    val glyphAlpha = if (dragging) {
        BubbleGeometry.BUBBLE_GLYPH_MAX_ALPHA
    } else {
        BubbleGeometry.resolvedBubbleGlyphAlpha(resolvedIdleAlpha)
    }
    val dragScale = if (motionEnabled) animatedDragScale else if (dragging) BubbleGeometry.BUBBLE_DRAG_SCALE else 1f
    val morphScale = lerp(BubbleGeometry.BUBBLE_INITIAL_SCALE, 1f, morphProgress).coerceAtLeast(0.05f)
    val inv = 1f - morphProgress

    val exclusionModifier = if (visible) {
        Modifier.systemGestureExclusion { coords ->
            val rect = BubbleGeometry.exclusionRectPx(
                bubbleXPx = 0f,
                bubbleYPx = 0f,
                bubbleSizePx = minOf(coords.size.width.toFloat(), coords.size.height.toFloat()),
                density = density.density,
            )
            Rect(
                left = rect.left.toFloat(),
                top = rect.top.toFloat(),
                right = rect.right.toFloat(),
                bottom = rect.bottom.toFloat(),
            )
        }
    } else {
        Modifier
    }

    val showControlsDesc = stringResource(R.string.bubble_show_controls_desc)
    val moveLeftLabel = stringResource(R.string.bubble_move_handle_left)
    val moveRightLabel = stringResource(R.string.bubble_move_handle_right)
    val moveUpLabel = stringResource(R.string.bubble_move_handle_up)
    val moveDownLabel = stringResource(R.string.bubble_move_handle_down)
    val revealControlsLabel = stringResource(R.string.bubble_reveal_controls)
    val latestOnDragStart = rememberUpdatedState(onDragStart)
    val latestOnDragDelta = rememberUpdatedState(onDragDelta)
    val latestOnDragEnd = rememberUpdatedState(onDragEnd)
    val latestOnExpand = rememberUpdatedState(onExpand)
    val bubbleHaptics = rememberFlowlynxHaptics()
    val dragModifier = if (visible && !anchored) {
        Modifier.pointerInput(wide, magneticSnap, paneWidthPx, paneHeightPx, edgeInsetPx) {
            var dragActive = false
            fun finishDrag(cancelled: Boolean) {
                if (!dragActive) return
                dragActive = false
                latestOnDragEnd.value(cancelled)
            }
            try {
                detectDragGestures(
                    onDragStart = {
                        dragActive = true
                        latestOnDragStart.value()
                    },
                    onDragCancel = { finishDrag(cancelled = true) },
                    onDragEnd = { finishDrag(cancelled = false) },
                ) { change, dragAmount ->
                    change.consume()
                    latestOnDragDelta.value(dragAmount.x, dragAmount.y)
                }
            } finally {
                finishDrag(cancelled = true)
            }
        }
    } else {
        Modifier
    }
    val interactiveModifier = if (visible) {
        Modifier
            .clickable(role = Role.Button, onClick = {
                bubbleHaptics.tap()
                latestOnExpand.value()
            })
            .then(dragModifier)
    } else {
        Modifier
    }

    val bubbleShape = if (isTuckedEdgeHandle) {
        if (isRightHalf) {
            RoundedCornerShape(topStart = 10.dp, bottomStart = 10.dp, topEnd = 0.dp, bottomEnd = 0.dp)
        } else {
            RoundedCornerShape(topStart = 0.dp, bottomStart = 0.dp, topEnd = 10.dp, bottomEnd = 10.dp)
        }
    } else {
        RoundedCornerShape(radii.bubble)
    }
    val touchWidthDp = if (isTuckedEdgeHandle) effectiveWidthDp else maxOf(effectiveWidthDp, BubbleGeometry.BUBBLE_TOUCH_TARGET_DP)
    val touchHeightDp = if (isTuckedEdgeHandle) maxOf(effectiveHeightDp, BubbleGeometry.BUBBLE_TOUCH_TARGET_DP) else maxOf(effectiveHeightDp, BubbleGeometry.BUBBLE_TOUCH_TARGET_DP)
    val touchOffsetXPx = with(density) { ((touchWidthDp - effectiveWidthDp) / 2f).dp.toPx() }
    val touchOffsetYPx = with(density) { ((touchHeightDp - effectiveHeightDp) / 2f).dp.toPx() }

    Box(
        modifier = Modifier
            .align(AbsoluteAlignment.TopLeft)
            .graphicsLayer {
                translationX = tuckedTranslationX - touchOffsetXPx - morphVector.dxPx * 0.25f * inv
                translationY = bubblePos.yPx - touchOffsetYPx - morphVector.dyPx * 0.25f * inv
                scaleX = morphScale * dragScale
                scaleY = morphScale * dragScale
                alpha = morphProgress.coerceIn(0f, 1f)
            }
            .size(width = touchWidthDp.dp, height = touchHeightDp.dp)
            .testTag(ChromeTestTags.BUBBLE)
            .then(exclusionModifier)
            .semantics {
                contentDescription = showControlsDesc
                role = Role.Button
                customActions = if (anchored) {
                    listOf(
                        CustomAccessibilityAction(revealControlsLabel) {
                            onExpand()
                            true
                        },
                    )
                } else {
                    listOf(
                        CustomAccessibilityAction(moveLeftLabel) {
                            onAccessibilityMove(AppPreferences.SIDE_RAIL_LEFT, handleHeight)
                            true
                        },
                        CustomAccessibilityAction(moveRightLabel) {
                            onAccessibilityMove(AppPreferences.SIDE_RAIL_RIGHT, handleHeight)
                            true
                        },
                        CustomAccessibilityAction(moveUpLabel) {
                            onAccessibilityMove(handleSide, handleHeight - 0.15f)
                            true
                        },
                        CustomAccessibilityAction(moveDownLabel) {
                            onAccessibilityMove(handleSide, handleHeight + 0.15f)
                            true
                        },
                        CustomAccessibilityAction(revealControlsLabel) {
                            onExpand()
                            true
                        },
                    )
                }
            }
            .then(interactiveModifier),
        contentAlignment = Alignment.Center,
    ) {
        // Dual-contrast shell: dark outer halo guarantees edge visibility on solid #FFFFFF,
        // inner crisp light rim guarantees edge visibility on solid #000000, while glass fill
        // follows the user's opacity slider cleanly.
        Surface(
            modifier = Modifier
                .size(width = effectiveWidthDp.dp, height = effectiveHeightDp.dp),
            shape = bubbleShape,
            color = MaterialTheme.colorScheme.primary.copy(alpha = fillAlpha),
            contentColor = MaterialTheme.colorScheme.onPrimary,
            border = BorderStroke(1.25.dp, Color.Black.copy(alpha = outerHaloAlpha)),
            shadowElevation = 0.dp,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(1.25.dp)
                    .border(
                        width = 1.25.dp,
                        color = Color.White.copy(alpha = innerStrokeAlpha),
                        shape = bubbleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (isTuckedEdgeHandle) {
                    Box(
                        modifier = Modifier
                            .size(width = 4.dp, height = 20.dp)
                            .border(
                                width = 0.75.dp,
                                color = Color.Black.copy(alpha = outerHaloAlpha * 0.85f),
                                shape = CircleShape,
                            )
                            .background(
                                color = Color.White.copy(alpha = glyphAlpha),
                                shape = CircleShape,
                            ),
                    )
                } else {
                    if (PageLoadProgressPolicy.shouldShowIndicator(isLoading, loadProgress)) {
                        val bubbleProgress by animateFloatAsState(
                            targetValue = PageLoadProgressPolicy.normalizeProgress(isLoading, loadProgress),
                            animationSpec = if (motionEnabled) {
                                tween(durationMillis = 170, easing = OverviewMotion.EMPHASIZED_DECELERATE)
                            } else {
                                tween(durationMillis = 0)
                            },
                            label = "bubble-load-progress",
                        )
                        val ringColor = MaterialTheme.colorScheme.onPrimary
                        androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize().padding(3.dp)) {
                            drawArc(
                                color = ringColor.copy(alpha = 0.25f * glyphAlpha),
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()),
                            )
                            drawArc(
                                color = ringColor.copy(alpha = glyphAlpha),
                                startAngle = -90f,
                                sweepAngle = (bubbleProgress.coerceIn(0f, 1f) * 360f).coerceAtLeast(36f),
                                useCenter = false,
                                style = androidx.compose.ui.graphics.drawscope.Stroke(
                                    width = 2.dp.toPx(),
                                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                                ),
                            )
                        }
                    }
                    // Opposing-luminance halo under the arrow guarantees crisp contrast in both
                    // Light theme (white arrow + dark halo) and Dark theme (dark arrow + light halo)
                    // over pure white and pure black pages even at 20% glass fill.
                    val glyphBase = MaterialTheme.colorScheme.onPrimary
                    val glyphHaloColor = if (glyphBase.luminance() > 0.5f) Color.Black else Color.White
                    val glyphHaloAlpha = if (glyphBase.luminance() > 0.5f) {
                        outerHaloAlpha * 0.80f
                    } else {
                        innerStrokeAlpha * 0.90f
                    }
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = FlowlynxIcons.ArrowUpward,
                            contentDescription = null,
                            tint = glyphHaloColor.copy(alpha = glyphHaloAlpha),
                            modifier = Modifier
                                .size(22.dp)
                                .graphicsLayer {
                                    rotationZ = arrowDegrees
                                    scaleX = 1.18f
                                    scaleY = 1.18f
                                },
                        )
                        Icon(
                            imageVector = FlowlynxIcons.ArrowUpward,
                            contentDescription = null,
                            tint = glyphBase.copy(alpha = glyphAlpha),
                            modifier = Modifier
                                .size(22.dp)
                                .graphicsLayer { rotationZ = arrowDegrees },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RailDropZone(
    tag: String,
    label: String,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .testTag(tag)
            .width(BubbleGeometry.WIDE_RAIL_WIDTH_DP.dp)
            .fillMaxHeight(0.75f),
        shape = RoundedCornerShape(LocalFlowlynxRadii.current.wideRail),
        color = if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
        },
        border = BorderStroke(
            width = 2.dp,
            color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = if (highlighted) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryNavButton(
    tag: String,
    icon: ImageVector,
    description: String,
    historyActionLabel: String,
    canGo: Boolean,
    enabled: Boolean,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Spec 3.4 tap/long-press split: long-press stays reachable even when
    // the tap direction is disabled; taps gate on [canGo] and dim visually.
    val haptics = rememberFlowlynxHaptics()
    Box(
        modifier = modifier
            .testTag(tag)
            .focusRequester(focusRequester)
            .focusable()
            .alpha(if (canGo) 1f else NavigationDockConfig.NAV_DISABLED_ALPHA)
            .combinedClickable(
                enabled = enabled,
                onClick = {
                    if (canGo) {
                        haptics.tap()
                        onClick()
                    }
                },
                onLongClick = {
                    haptics.longPress()
                    onLongPress()
                },
            )
            .semantics {
                contentDescription = description
                role = Role.Button
                if (!canGo) disabled()
                customActions = listOf(
                    CustomAccessibilityAction(historyActionLabel) {
                        if (enabled) onLongPress()
                        true
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(20.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TabsCountButton(
    tag: String,
    count: Int,
    badgeDesc: String,
    prevWorkspaceLabel: String,
    nextWorkspaceLabel: String,
    enabled: Boolean,
    cornerRadius: androidx.compose.ui.unit.Dp,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onPreviousWorkspace: () -> Unit,
    onNextWorkspace: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberFlowlynxHaptics()
    Box(
        modifier = modifier
            .testTag(tag)
            .focusRequester(focusRequester)
            .focusable()
            .combinedClickable(
                enabled = enabled,
                onClick = {
                    haptics.tap()
                    onClick()
                },
                onLongClick = {
                    haptics.longPress()
                    onLongPress()
                },
            )
            .semantics {
                contentDescription = badgeDesc
                role = Role.Button
                customActions = listOf(
                    CustomAccessibilityAction(prevWorkspaceLabel) {
                        if (enabled) onPreviousWorkspace()
                        true
                    },
                    CustomAccessibilityAction(nextWorkspaceLabel) {
                        if (enabled) onNextWorkspace()
                        true
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.size(width = 40.dp, height = 40.dp),
            shape = RoundedCornerShape(cornerRadius),
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Box(Modifier.fillMaxSize()) {
                Text(
                    text = count.toString(),
                    modifier = Modifier.align(Alignment.Center),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = OutfitFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                    ),
                    maxLines = 1,
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 6.dp, end = 6.dp)
                        .size(6.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                )
            }
        }
    }
}

@Composable
private fun ChromeIconTarget(
    tag: String,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    icon: @Composable () -> Unit,
) {
    val haptics = rememberFlowlynxHaptics()
    Box(
        modifier = modifier
            .testTag(tag)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester).focusable() else Modifier)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    haptics.tap()
                    onClick()
                },
            )
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Button
            },
        contentAlignment = Alignment.Center,
    ) {
        icon()
    }
}

@Composable
private fun VolatileOmniboxInput(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    enabled: Boolean,
    onSubmit: () -> Unit,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    isPrivate: Boolean,
    modifier: Modifier = Modifier,
) {
    val hint = stringResource(R.string.url_hint)
    val inputDesc = stringResource(R.string.desc_url_input)
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.text.isEmpty()) {
            Text(
                text = hint,
                style = FlowlynxMonoStyle.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        PrivateKeyboardGuard(enabled = isPrivate) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = true,
                textStyle = FlowlynxMonoStyle.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.sp,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Go,
                    autoCorrectEnabled = false,
                ),
                keyboardActions = KeyboardActions(
                    onGo = { onSubmit() },
                    onDone = { onSubmit() },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(ChromeTestTags.URL_INPUT)
                    .focusRequester(focusRequester)
                    .onFocusChanged { onFocusChanged(it.isFocused) }
                    .semantics { contentDescription = inputDesc },
            )
        }
    }
}

@Composable
private fun SecurityGlyphIcon(
    isPrivate: Boolean,
    lockState: UrlPill.LockState,
    isEditor: Boolean,
) {
    if (isPrivate) {
        Icon(
            imageVector = ChromeIcons.ShieldLock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
        )
        return
    }
    if (isEditor) {
        Icon(
            painter = painterResource(R.drawable.ic_search),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
        return
    }
    when (lockState) {
        UrlPill.LockState.SECURE -> Icon(
            imageVector = ChromeIcons.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
        )
        UrlPill.LockState.NOT_SECURE -> Icon(
            imageVector = ChromeIcons.Warning,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(16.dp),
        )
        UrlPill.LockState.NONE -> Icon(
            imageVector = ChromeIcons.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun securityDescription(lockState: UrlPill.LockState): String = when (lockState) {
    UrlPill.LockState.SECURE -> stringResource(R.string.desc_lock_secure)
    UrlPill.LockState.NOT_SECURE -> stringResource(R.string.desc_lock_insecure)
    UrlPill.LockState.NONE -> stringResource(R.string.desc_lock_none)
}

/** Records a child's bounds relative to the bar container root for DockGestures region classification. */
private fun Modifier.recordRectInBar(
    barRootOrigin: Offset,
    onRect: (Rect) -> Unit,
): Modifier = onGloballyPositioned { coords ->
    val rootPos = coords.positionInRoot()
    val left = rootPos.x - barRootOrigin.x
    val top = rootPos.y - barRootOrigin.y
    onRect(Rect(left, top, left + coords.size.width, top + coords.size.height))
}

/** Rotates content `-90°` while swapping measured width/height so layout bounds match visual bounds. */
private fun Modifier.rotateCounterClockwise90(): Modifier =
    layout { measurable, constraints ->
        val transposed = constraints.copy(
            minWidth = constraints.minHeight,
            maxWidth = constraints.maxHeight,
            minHeight = constraints.minWidth,
            maxHeight = constraints.maxWidth,
        )
        val placeable = measurable.measure(transposed)
        layout(placeable.height, placeable.width) {
            placeable.placeWithLayer(
                x = (placeable.height - placeable.width) / 2,
                y = (placeable.width - placeable.height) / 2,
            ) {
                rotationZ = -90f
            }
        }
    }

/** Crisp self-contained vector glyphs avoiding extra icon-pack dependencies. */
private object ChromeIcons {
    val ArrowBack: ImageVector by lazy {
        ImageVector.Builder("ArrowBack", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                fill = SolidColor(Color.Black),
                pathFillType = PathFillType.NonZero,
            ) {
                moveTo(20f, 11f)
                horizontalLineTo(7.83f)
                lineTo(13.42f, 5.41f)
                lineTo(12f, 4f)
                lineTo(4f, 12f)
                lineTo(12f, 20f)
                lineTo(13.41f, 18.59f)
                lineTo(7.83f, 13f)
                horizontalLineTo(20f)
                verticalLineTo(11f)
                close()
            }
        }.build()
    }

    val ArrowForward: ImageVector by lazy {
        ImageVector.Builder("ArrowForward", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 4f)
                lineTo(10.59f, 5.41f)
                lineTo(16.17f, 11f)
                horizontalLineTo(4f)
                verticalLineTo(13f)
                horizontalLineTo(16.17f)
                lineTo(10.59f, 18.59f)
                lineTo(12f, 20f)
                lineTo(20f, 12f)
                close()
            }
        }.build()
    }

    val ArrowUpward: ImageVector by lazy {
        ImageVector.Builder("ArrowUpward", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(4f, 12f)
                lineTo(5.41f, 13.41f)
                lineTo(11f, 7.83f)
                verticalLineTo(20f)
                horizontalLineTo(13f)
                verticalLineTo(7.83f)
                lineTo(18.58f, 13.42f)
                lineTo(20f, 12f)
                lineTo(12f, 4f)
                close()
            }
        }.build()
    }

    val Lock: ImageVector by lazy {
        ImageVector.Builder("Lock", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(18f, 8f)
                horizontalLineTo(17f)
                verticalLineTo(6f)
                curveTo(17f, 3.24f, 14.76f, 1f, 12f, 1f)
                reflectiveCurveTo(7f, 3.24f, 7f, 6f)
                verticalLineTo(8f)
                horizontalLineTo(6f)
                curveTo(4.9f, 8f, 4f, 8.9f, 4f, 10f)
                verticalLineTo(20f)
                curveTo(4f, 21.1f, 4.9f, 22f, 6f, 22f)
                horizontalLineTo(18f)
                curveTo(19.1f, 22f, 20f, 21.1f, 20f, 20f)
                verticalLineTo(10f)
                curveTo(20f, 8.9f, 19.1f, 8f, 18f, 8f)
                close()
                moveTo(12f, 17f)
                curveTo(10.9f, 17f, 10f, 16.1f, 10f, 15f)
                reflectiveCurveTo(10.9f, 13f, 12f, 13f)
                reflectiveCurveTo(14f, 13.9f, 14f, 15f)
                reflectiveCurveTo(13.1f, 17f, 12f, 17f)
                close()
                moveTo(15.1f, 8f)
                horizontalLineTo(8.9f)
                verticalLineTo(6f)
                curveTo(8.9f, 4.29f, 10.29f, 2.9f, 12f, 2.9f)
                reflectiveCurveTo(15.1f, 4.29f, 15.1f, 6f)
                verticalLineTo(8f)
                close()
            }
        }.build()
    }

    val ShieldLock: ImageVector by lazy {
        ImageVector.Builder("ShieldLock", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 2f)
                lineTo(4f, 5f)
                verticalLineTo(11.09f)
                curveTo(4f, 16.14f, 7.41f, 20.85f, 12f, 22f)
                curveTo(16.59f, 20.85f, 20f, 16.14f, 20f, 11.09f)
                verticalLineTo(5f)
                lineTo(12f, 2f)
                close()
                moveTo(14.5f, 15f)
                horizontalLineTo(9.5f)
                verticalLineTo(11f)
                horizontalLineTo(10.5f)
                verticalLineTo(9.8f)
                curveTo(10.5f, 8.81f, 11.17f, 8f, 12f, 8f)
                reflectiveCurveTo(13.5f, 8.81f, 13.5f, 9.8f)
                verticalLineTo(11f)
                horizontalLineTo(14.5f)
                verticalLineTo(15f)
                close()
            }
        }.build()
    }

    val Warning: ImageVector by lazy {
        ImageVector.Builder("Warning", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(1f, 21f)
                horizontalLineTo(23f)
                lineTo(12f, 2f)
                lineTo(1f, 21f)
                close()
                moveTo(13f, 18f)
                horizontalLineTo(11f)
                verticalLineTo(16f)
                horizontalLineTo(13f)
                verticalLineTo(18f)
                close()
                moveTo(13f, 14f)
                horizontalLineTo(11f)
                verticalLineTo(10f)
                horizontalLineTo(13f)
                verticalLineTo(14f)
                close()
            }
        }.build()
    }

    val Info: ImageVector by lazy {
        ImageVector.Builder("Info", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 2f)
                curveTo(6.48f, 2f, 2f, 6.48f, 2f, 12f)
                reflectiveCurveTo(6.48f, 22f, 12f, 22f)
                reflectiveCurveTo(22f, 17.52f, 22f, 12f)
                reflectiveCurveTo(17.52f, 2f, 12f, 2f)
                close()
                moveTo(13f, 17f)
                horizontalLineTo(11f)
                verticalLineTo(11f)
                horizontalLineTo(13f)
                verticalLineTo(17f)
                close()
                moveTo(13f, 9f)
                horizontalLineTo(11f)
                verticalLineTo(7f)
                horizontalLineTo(13f)
                verticalLineTo(9f)
                close()
            }
        }.build()
    }

    val Copy: ImageVector by lazy {
        ImageVector.Builder("Copy", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(16f, 1f)
                horizontalLineTo(4f)
                curveTo(2.9f, 1f, 2f, 1.9f, 2f, 3f)
                verticalLineTo(17f)
                horizontalLineTo(4f)
                verticalLineTo(3f)
                horizontalLineTo(16f)
                verticalLineTo(1f)
                close()
                moveTo(19f, 5f)
                horizontalLineTo(8f)
                curveTo(6.9f, 5f, 6f, 5.9f, 6f, 7f)
                verticalLineTo(21f)
                curveTo(6f, 22.1f, 6.9f, 23f, 8f, 23f)
                horizontalLineTo(19f)
                curveTo(20.1f, 23f, 21f, 22.1f, 21f, 21f)
                verticalLineTo(7f)
                curveTo(21f, 5.9f, 20.1f, 5f, 19f, 5f)
                close()
                moveTo(19f, 21f)
                horizontalLineTo(8f)
                verticalLineTo(7f)
                horizontalLineTo(19f)
                verticalLineTo(21f)
                close()
            }
        }.build()
    }

    val Close: ImageVector by lazy {
        ImageVector.Builder("Close", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(19f, 6.41f)
                lineTo(17.59f, 5f)
                lineTo(12f, 10.59f)
                lineTo(6.41f, 5f)
                lineTo(5f, 6.41f)
                lineTo(10.59f, 12f)
                lineTo(5f, 17.59f)
                lineTo(6.41f, 19f)
                lineTo(12f, 13.41f)
                lineTo(17.59f, 19f)
                lineTo(19f, 17.59f)
                lineTo(13.41f, 12f)
                close()
            }
        }.build()
    }

    val SwapHoriz: ImageVector by lazy {
        ImageVector.Builder("SwapHoriz", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(6.99f, 11f)
                lineTo(3f, 15f)
                lineTo(6.99f, 19f)
                verticalLineTo(16f)
                horizontalLineTo(14f)
                verticalLineTo(14f)
                horizontalLineTo(6.99f)
                verticalLineTo(11f)
                close()
                moveTo(21f, 9f)
                lineTo(17.01f, 5f)
                verticalLineTo(8f)
                horizontalLineTo(10f)
                verticalLineTo(10f)
                horizontalLineTo(17.01f)
                verticalLineTo(13f)
                lineTo(21f, 9f)
                close()
            }
        }.build()
    }

    val DragHandle: ImageVector by lazy {
        ImageVector.Builder("DragHandle", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(5f, 9f)
                horizontalLineTo(19f)
                moveTo(5f, 15f)
                horizontalLineTo(19f)
            }
        }.build()
    }
}

/**
 * Pill-integrated Material 3 loading/reloading progress overlay.
 * Renders a subtle tonal sweep plus a 2.5dp inner bottom edge bar clipped
 * cleanly inside the URL pill so GeckoView height never shifts during loads.
 */
@Composable
private fun PillLoadingOverlay(
    isLoading: Boolean,
    loadProgress: Int,
    motionEnabled: Boolean,
) {
    val visible = PageLoadProgressPolicy.shouldShowIndicator(isLoading, loadProgress)
    val targetProgress = PageLoadProgressPolicy.normalizeProgress(isLoading, loadProgress)
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = if (motionEnabled) {
            tween(durationMillis = 170, easing = OverviewMotion.EMPHASIZED_DECELERATE)
        } else {
            tween(durationMillis = 0)
        },
        label = "pill-load-progress",
    )
    val indeterminate = PageLoadProgressPolicy.isIndeterminateLead(isLoading, loadProgress)
    val shimmerAlpha = if (motionEnabled && visible && indeterminate) {
        val pulse = rememberInfiniteTransition(label = "pill-load-shimmer")
        pulse.animateFloat(
            initialValue = 0.08f,
            targetValue = 0.22f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 650, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "pill-load-shimmer-alpha",
        ).value
    } else {
        0.14f
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(if (motionEnabled) 120 else 0)),
        exit = fadeOut(tween(if (motionEnabled) 220 else 0)),
        modifier = Modifier.fillMaxSize(),
    ) {
        val primary = MaterialTheme.colorScheme.primary
        val clampedProgress = animatedProgress.coerceIn(0f, 1f)
        Box(modifier = Modifier.fillMaxSize()) {
            // Soft feathered tonal fill sweep behind domain text (no harsh vertical seam)
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(clampedProgress)
                    .background(
                        androidx.compose.ui.graphics.Brush.horizontalGradient(
                            colors = listOf(
                                primary.copy(alpha = shimmerAlpha),
                                primary.copy(alpha = shimmerAlpha * 0.65f),
                                primary.copy(alpha = 0f),
                            ),
                        ),
                    ),
            )
            // Crisp M3 progress accent inset cleanly along the flat bottom inner segment
            // so the capsule's 20dp semicircular corners never slice low-progress slivers.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(clampedProgress)
                        .height(2.5.dp)
                        .background(primary, shape = CircleShape),
                )
            }
        }
    }
}
