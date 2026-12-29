package com.flowlynx.browser.toolbar

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flowlynx.R
import com.flowlynx.browser.storage.AppPreferences

/**
 * Legacy dock primitives retained for gesture/configuration compatibility.
 * UX-COMPACT-01 production chrome lives in CompactChrome and ToolbarFragment.
 * Original adaptive navigation surface (spec 3.1): a 64 dp bottom dock below 600 dp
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

    /** Dimmed alpha for a Back/Forward direction whose tap cannot go. */
    const val NAV_DISABLED_ALPHA = 0.38f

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

/**
 * Region-locked dock gesture arbitration for spec 3.3 (pure, no Android
 * deps): one recognizer owns each gesture after touch-slop/axis lock.
 *
 * Regions: the collapsed URL pill owns horizontal tab scrub, the outer dock
 * surface (inside dock bounds but outside pill/button targets) owns
 * horizontal workspace switch plus upward switcher entry, and buttons own
 * page-history taps only. Expanded-editor drags are excluded before any
 * dock detector runs (editor-first precedent from spec 3.2).
 */
object DockGestures {
    /** Horizontal travel per scrubbed tab boundary. */
    const val SCRUB_STEP_DP = 32

    enum class GestureRegion { PILL, OUTER_DOCK, BUTTON, OUTSIDE }

    enum class Axis { UNDECIDED, HORIZONTAL, VERTICAL }

    /**
     * Region classification for a dock touch. Button targets win over the
     * pill (Back/Forward own page-history only), the pill wins over the
     * dock (no workspace switch from the pill region).
     */
    fun classifyRegion(inDock: Boolean, inPill: Boolean, inButton: Boolean): GestureRegion {
        if (inButton) return GestureRegion.BUTTON
        if (inPill) return GestureRegion.PILL
        if (inDock) return GestureRegion.OUTER_DOCK
        return GestureRegion.OUTSIDE
    }

    /**
     * Single-owner axis lock: below touch slop the gesture is undecided so
     * taps/long-presses still route normally; at/above slop the dominant
     * axis wins and diagonal input resolves to exactly one owner.
     */
    fun lockAxis(dxPx: Float, dyPx: Float, slopPx: Float): Axis {
        val ax = kotlin.math.abs(dxPx)
        val ay = kotlin.math.abs(dyPx)
        if (ax < slopPx && ay < slopPx) return Axis.UNDECIDED
        return if (ax >= ay) Axis.HORIZONTAL else Axis.VERTICAL
    }

    /** Upward switcher entry: negative vertical travel opens the tab surface. */
    fun isUpward(dyPx: Float): Boolean = dyPx < 0f

    /**
     * Whole tab boundaries crossed using natural browser swipe direction:
     * swiping left (`dxPx < 0`) advances to the next tab (`+1`), while swiping
     * right (`dxPx > 0`) returns to the previous tab (`-1`). Truncates toward
     * zero symmetrically so small nudges below [stepPx] never jump a tab.
     */
    fun stepsFromDisplacement(dxPx: Float, stepPx: Float): Int {
        if (stepPx <= 0f) return 0
        return -((dxPx / stepPx).toInt())
    }

    /**
     * Resolve committed horizontal nav-bar swipe steps: honors full scrub step
     * boundaries and ensures quick flicks past [quickSwipeMinPx] in either
     * direction commit at least one tab step symmetrically.
     */
    fun resolveNavBarSwipeSteps(dxPx: Float, stepPx: Float, quickSwipeMinPx: Float): Int {
        val raw = stepsFromDisplacement(dxPx, stepPx)
        if (raw != 0) return raw
        if (quickSwipeMinPx > 0f && kotlin.math.abs(dxPx) >= quickSwipeMinPx) {
            return directionFromDx(dxPx)
        }
        return 0
    }

    /** Natural horizontal direction: swiping left advances (+1), swiping right goes back (-1). */
    fun directionFromDx(dxPx: Float): Int = when {
        dxPx < 0f -> 1
        dxPx > 0f -> -1
        else -> 0
    }

    /** Scrub is only meaningful with at least two ordered tabs. */
    fun isScrubbable(tabCount: Int): Boolean = tabCount >= 2

    /**
     * Visible-list scrub target clamped with no wrap: boundary drags stay
     * at the end. Returns -1 when there is nothing to scrub.
     */
    fun clampScrubPosition(startPosition: Int, steps: Int, count: Int): Int {
        if (count <= 0) return -1
        return (startPosition + steps).coerceIn(0, count - 1)
    }

    /**
     * Release commit gate: exactly one activation on release when the
     * preview moved, never on cancel or when the drag returned to start.
     */
    fun shouldCommitScrub(steps: Int, cancelled: Boolean, tabCount: Int): Boolean =
        !cancelled && steps != 0 && isScrubbable(tabCount)

    /**
     * Map a visible-list scrub offset back to the full workspace tab index,
     * skipping pending-delete/dismiss entries that shift filtered positions.
     * Returns null when the start tab is unknown or nothing is visible.
     */
    fun scrubFullIndex(
        visibleFullIndices: List<Int>,
        startFullIndex: Int,
        steps: Int,
    ): Int? {
        if (visibleFullIndices.isEmpty()) return null
        val startPos = visibleFullIndices.indexOf(startFullIndex)
        if (startPos < 0) return null
        val targetPos = (startPos + steps).coerceIn(0, visibleFullIndices.size - 1)
        return visibleFullIndices[targetPos]
    }

    /**
     * Adjacent workspace in order, no wrap: at the ends or on cancel (zero
     * direction) there is no switch. Direction follows the scrub convention
     * (positive = next, negative = previous).
     */
    fun adjacentWorkspaceIndex(current: Int, direction: Int, count: Int): Int? {
        if (count <= 0 || current !in 0 until count) return null
        val step = when {
            direction > 0 -> 1
            direction < 0 -> -1
            else -> return null
        }
        val target = current + step
        return if (target in 0 until count) target else null
    }

    /**
     * Editor-first exclusion: expanded-editor drags (text selection/cursor)
     * never reach scrub/switch detectors.
     */
    fun shouldIgnoreDockGesture(isExpanded: Boolean, startedInEditor: Boolean): Boolean =
        isExpanded || startedInEditor

    /** User haptic setting gate (callers also honor the view/system toggle). */
    fun shouldPlayHaptic(userHapticsEnabled: Boolean): Boolean = userHapticsEnabled
}

/** Snapshot of toolbar state shared by the dock and the sidebar. */
data class DockState(
    val interactionsEnabled: Boolean = true,
    val url: String = "",
    val workspaceEmoji: String = "\uD83D\uDCBC",
    val workspaceName: String = "",
    val tabCount: Int = 0,
    val activeTabIndex: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val sideRailPosition: String = AppPreferences.SIDE_RAIL_LEFT,
    /** Spec 3.3: workspace order context for outer-dock switch (no wrap). */
    val workspaceIndex: Int = 0,
    val workspaceCount: Int = 1,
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
    val onBackLongPress: () -> Unit = {},
    val onForwardLongPress: () -> Unit = {},
    val onUrlClick: () -> Unit = {},
    val onWorkspaceClick: () -> Unit = {},
    val onWorkspaceLongPress: () -> Unit = {},
    val onTabsClick: () -> Unit = {},
    val onTabsLongPress: () -> Unit = {},
    val onMenuClick: () -> Unit = {},
    val onTabSelected: (Int) -> Unit = {},
    val onNewTab: () -> Unit = {},
    /** Spec 3.3 single-action equivalents of the scrub/switch drags. */
    val onPreviousTab: () -> Unit = {},
    val onNextTab: () -> Unit = {},
    val onPreviousWorkspace: () -> Unit = {},
    val onNextWorkspace: () -> Unit = {},
)
 {
    fun gated(ready: Boolean): DockCallbacks = if (ready) this else DockCallbacks()
}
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
    val guardedCallbacks = callbacks.gated(state.interactionsEnabled)
    val workspaceDescription = if (state.workspaceName.isBlank()) {
        stringResource(R.string.desc_workspace)
    } else {
        stringResource(R.string.desc_workspace_pill, state.workspaceName)
    }
    val urlDescription = state.url.ifEmpty { stringResource(R.string.desc_url_pill) }
    val pillText = NavigationDockConfig.pillLabelFor(state.url)
        .ifEmpty { stringResource(R.string.url_hint) }
    // Spec 3.3 single-action labels (hoisted: action lambdas are not @Composable).
    val prevTabLabel = stringResource(R.string.action_prev_tab)
    val nextTabLabel = stringResource(R.string.action_next_tab)
    val prevWorkspaceLabel = stringResource(R.string.action_prev_workspace)
    val nextWorkspaceLabel = stringResource(R.string.action_next_workspace)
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
                onClick = {},
                modifier = Modifier
                    .combinedClickable(
                        // Spec 3.4: long-press stays reachable even when the
                        // tap direction is disabled; taps keep gating, and
                        // the dimmed alpha keeps disabled visuals.
                        onClick = { if (state.canGoBack) guardedCallbacks.onBack() },
                        onLongClick = guardedCallbacks.onBackLongPress,
                    )
                    .alpha(if (state.canGoBack) 1f else NavigationDockConfig.NAV_DISABLED_ALPHA)
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    painter = androidx.compose.ui.res.painterResource(android.R.drawable.ic_menu_revert),
                    contentDescription = stringResource(R.string.tooltip_back_history),
                )
            }
            IconButton(
                onClick = {},
                modifier = Modifier
                    .combinedClickable(
                        onClick = { if (state.canGoForward) guardedCallbacks.onForward() },
                        onLongClick = guardedCallbacks.onForwardLongPress,
                    )
                    .alpha(if (state.canGoForward) 1f else NavigationDockConfig.NAV_DISABLED_ALPHA)
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    painter = androidx.compose.ui.res.painterResource(android.R.drawable.ic_media_next),
                    contentDescription = stringResource(R.string.tooltip_forward_history),
                )
            }
            AssistChip(
                onClick = guardedCallbacks.onUrlClick,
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
                    .semantics {
                        contentDescription = urlDescription
                        // Spec 3.3 single actions: same tab commands as pill scrub.
                        customActions = listOf(
                            CustomAccessibilityAction(prevTabLabel) {
                                guardedCallbacks.onPreviousTab(); true
                            },
                            CustomAccessibilityAction(nextTabLabel) {
                                guardedCallbacks.onNextTab(); true
                            },
                        )
                    },
            )
            FilterChip(
                selected = true,
                onClick = guardedCallbacks.onWorkspaceClick,
                label = { Text(state.workspaceEmoji, maxLines = 1) },
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics {
                        contentDescription = workspaceDescription
                        // Spec 3.3 single actions: same commands as dock switch.
                        customActions = listOf(
                            CustomAccessibilityAction(prevWorkspaceLabel) {
                                guardedCallbacks.onPreviousWorkspace(); true
                            },
                            CustomAccessibilityAction(nextWorkspaceLabel) {
                                guardedCallbacks.onNextWorkspace(); true
                            },
                        )
                    },
            )
            AssistChip(
                onClick = guardedCallbacks.onTabsClick,
                label = { Text(state.tabCount.toString(), maxLines = 1) },
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics {
                        contentDescription = badgeDescription
                        selected = state.tabCount > 0
                    },
            )
            IconButton(
                onClick = guardedCallbacks.onMenuClick,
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
    val guardedCallbacks = callbacks.gated(state.interactionsEnabled)
    val workspaceDescription = if (state.workspaceName.isBlank()) {
        stringResource(R.string.desc_workspace)
    } else {
        stringResource(R.string.desc_workspace_pill, state.workspaceName)
    }
    // Spec 3.3 sidebar gesture state. Drag detectors wrap (never replace)
    // the chips so taps/long-presses still route when no drag locks; the
    // volatile scrub preview shows/hides instantly (0 ms motion).
    val hostView = LocalView.current
    val scrubStepPx = with(LocalDensity.current) { DockGestures.SCRUB_STEP_DP.dp.toPx() }
    val prevTabLabel = stringResource(R.string.action_prev_tab)
    val nextTabLabel = stringResource(R.string.action_next_tab)
    val prevWorkspaceLabel = stringResource(R.string.action_prev_workspace)
    val nextWorkspaceLabel = stringResource(R.string.action_next_workspace)
    var scrubSteps by remember { mutableStateOf<Int?>(null) }
    // Captured once at drag start: a mid-gesture tab-list change must not
    // retarget the release commit.
    var scrubStartPos by remember { mutableIntStateOf(-1) }
    val scrubTargetPos = scrubSteps?.let {
        DockGestures.clampScrubPosition(scrubStartPos, it, tabs.size)
    } ?: -1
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
            // Spec 3.3: horizontal drag on the workspace target switches one
            // adjacent workspace in order (host no-ops at the ends); the
            // combinedClickable tap/long-press still owns taps.
            Box(
                modifier = Modifier.pointerInput(state.workspaceIndex, state.workspaceCount, state.interactionsEnabled) {
                    var accum = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { accum = 0f },
                        onHorizontalDrag = { change, dragAmount ->
                            accum += dragAmount
                            change.consume()
                        },
                        onDragEnd = {
                            val direction = DockGestures.directionFromDx(accum)
                            if (direction > 0) guardedCallbacks.onNextWorkspace()
                            else if (direction < 0) guardedCallbacks.onPreviousWorkspace()
                        },
                        onDragCancel = {},
                    )
                },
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
                            onClick = guardedCallbacks.onWorkspaceClick,
                            onLongClick = guardedCallbacks.onWorkspaceLongPress,
                        )
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .semantics {
                            contentDescription = workspaceDescription
                            customActions = listOf(
                                CustomAccessibilityAction(prevWorkspaceLabel) {
                                    guardedCallbacks.onPreviousWorkspace(); true
                                },
                                CustomAccessibilityAction(nextWorkspaceLabel) {
                                    guardedCallbacks.onNextWorkspace(); true
                                },
                            )
                        },
                )
            }
            Spacer(Modifier.height(4.dp))
            // Spec 3.3: horizontal drag on the pill scrubs ordered tabs with
            // a floating volatile title preview + CLOCK_TICK per boundary.
            // Release activates once via onTabSelected (host resolves the
            // stable id to the full index); cancel restores with no call.
            Box(
                modifier = Modifier
                    .widthIn(max = 80.dp)
                    .heightIn(min = 48.dp)
                    .semantics {
                        customActions = listOf(
                            CustomAccessibilityAction(prevTabLabel) {
                                guardedCallbacks.onPreviousTab(); true
                            },
                            CustomAccessibilityAction(nextTabLabel) {
                                guardedCallbacks.onNextTab(); true
                            },
                        )
                    }
                    .pointerInput(tabs, scrubStepPx, state.interactionsEnabled) {
                        var accum = 0f
                        detectHorizontalDragGestures(
                            onDragStart = {
                                accum = 0f
                                scrubStartPos = tabs.indexOfFirst { it.isSelected }
                                    .let { if (it < 0) 0 else it }
                                if (tabs.size >= 2) scrubSteps = 0
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                accum += dragAmount
                                val steps = DockGestures.stepsFromDisplacement(accum, scrubStepPx)
                                if (scrubSteps != null && steps != scrubSteps) {
                                    scrubSteps = steps
                                    if (DockGestures.shouldPlayHaptic(
                                            com.flowlynx.browser.input.FlowlynxHaptics.shouldPerform(
                                                viewEnabled = hostView.isHapticFeedbackEnabled,
                                            ),
                                        )
                                    ) {
                                        hostView.performHapticFeedback(
                                            android.view.HapticFeedbackConstants.CLOCK_TICK,
                                        )
                                    }
                                }
                                change.consume()
                            },
                            onDragEnd = {
                                val steps = scrubSteps
                                scrubSteps = null
                                if (steps != null &&
                                    DockGestures.shouldCommitScrub(steps, false, tabs.size)
                                ) {
                                    val target = DockGestures.clampScrubPosition(
                                        scrubStartPos,
                                        steps,
                                        tabs.size,
                                    )
                                    if (target >= 0 && target != scrubStartPos) {
                                        guardedCallbacks.onTabSelected(target)
                                    }
                                }
                            },
                            onDragCancel = { scrubSteps = null },
                        )
                    },
            ) {
                AssistChip(
                    onClick = guardedCallbacks.onUrlClick,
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
                if (scrubSteps != null && tabs.size >= 2 && scrubTargetPos >= 0) {
                    val previewTitle = tabs.getOrNull(scrubTargetPos)?.title.orEmpty()
                    val previewDescription = stringResource(
                        R.string.scrub_preview_desc,
                        previewTitle,
                    )
                    Text(
                        text = previewTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .semantics { contentDescription = previewDescription },
                    )
                }
            }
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
                                onClick = { guardedCallbacks.onTabSelected(index) },
                            )
                            .semantics {
                                selected = tab.isSelected
                                contentDescription = rowDescription
                            }
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                    )
                }
            }
            // Spec 3.3: upward drag on the badge opens the existing tab
            // surface with no horizontal commit (tap already does the same).
            Box(
                modifier = Modifier.pointerInput(state.interactionsEnabled) {
                    var accum = 0f
                    detectVerticalDragGestures(
                        onDragStart = { accum = 0f },
                        onVerticalDrag = { change, dragAmount ->
                            accum += dragAmount
                            change.consume()
                        },
                        onDragEnd = {
                            if (DockGestures.isUpward(accum) && accum != 0f) {
                                guardedCallbacks.onTabsClick()
                            }
                        },
                        onDragCancel = {},
                    )
                },
            ) {
                AssistChip(
                    // Same tap/long-press routing as the workspace chip above.
                    onClick = {},
                    label = { Text(state.tabCount.toString(), maxLines = 1) },
                    modifier = Modifier
                        .combinedClickable(
                            onClick = guardedCallbacks.onTabsClick,
                            onLongClick = guardedCallbacks.onTabsLongPress,
                        )
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .semantics {
                            contentDescription = badgeDescription
                            selected = state.tabCount > 0
                        },
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {},
                    modifier = Modifier
                        .combinedClickable(
                            onClick = { if (state.canGoBack) guardedCallbacks.onBack() },
                            onLongClick = guardedCallbacks.onBackLongPress,
                        )
                        .alpha(if (state.canGoBack) 1f else NavigationDockConfig.NAV_DISABLED_ALPHA)
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        painter = androidx.compose.ui.res.painterResource(android.R.drawable.ic_menu_revert),
                        contentDescription = stringResource(R.string.tooltip_back_history),
                    )
                }
                IconButton(
                    onClick = {},
                    modifier = Modifier
                        .combinedClickable(
                            onClick = { if (state.canGoForward) guardedCallbacks.onForward() },
                            onLongClick = guardedCallbacks.onForwardLongPress,
                        )
                        .alpha(if (state.canGoForward) 1f else NavigationDockConfig.NAV_DISABLED_ALPHA)
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        painter = androidx.compose.ui.res.painterResource(android.R.drawable.ic_media_next),
                        contentDescription = stringResource(R.string.tooltip_forward_history),
                    )
                }
            }
            IconButton(
                onClick = guardedCallbacks.onMenuClick,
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
