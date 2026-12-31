package com.flowlynx.browser.split

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowlynx.R
import com.flowlynx.ui.theme.FlowlynxIcons
import com.flowlynx.ui.theme.FlowlynxMonoStyle
import kotlin.math.roundToInt

/** Stable Compose test tags for PR 4 multi-pane split chrome. */
object SplitScreenTestTags {
    const val CHROME_OVERLAY = "split-chrome-overlay"
    const val GHOST_GUIDE = "split-ghost-guide"
    const val GHOST_BADGE = "split-ghost-badge"
    fun paneHeader(index: Int) = "split-pane-header-$index"
    fun paneSwap(index: Int) = "split-pane-swap-$index"
    fun paneClose(index: Int) = "split-pane-close-$index"
    fun divider(index: Int) = "split-divider-$index"
}

data class SplitPaneHeaderItem(
    val paneIndex: Int,
    val tabId: String,
    val title: String,
    val domain: String,
    val isFocused: Boolean,
    val leftPx: Int,
    val widthPx: Int,
    val topPx: Int = 0,
    val paneHeightPx: Int = 0,
)

data class SplitChromeUiState(
    val panes: List<SplitPaneHeaderItem> = emptyList(),
    val weights: List<Float> = emptyList(),
    val topInsetPx: Int = 0,
    val bottomInsetPx: Int = 0,
    val contentLeftInWindowPx: Float = 0f,
    val contentWidthPx: Int = 0,
    val axis: SplitScreenPolicy.SplitAxis = SplitScreenPolicy.SplitAxis.SIDE_BY_SIDE,
    val contentTopInWindowPx: Float = 0f,
    val contentHeightPx: Int = 0,
    val floatingRailSide: String? = null,
)

data class SplitChromeCallbacks(
    val onFocusPane: (Int) -> Unit = {},
    val onDismissPane: (Int) -> Unit = {},
    val onSwapPanes: (Int, Int) -> Unit = { _, _ -> },
    val onDividerGhostUpdate: (SplitScreenPolicy.SplitDividerGhost?) -> Unit = {},
    val onDividerGhostCommit: (SplitScreenPolicy.SplitDividerCommit) -> Unit = {},
    val onResetEqualWeights: () -> Unit = {},
)

/**
 * Non-occluding split-mode chrome rendered inside `content_viewport`:
 * - A razor-thin `30dp` focus bar directly above each live GeckoView pane
 *   (Indigo Bloom focus accent, title/domain, drag-or-tap swap, close-pane button).
 * - Interactive `10dp` ghost-guide dividers sitting cleanly in the gaps between panes
 *   (drag to resize via translucent ghost guide, drag past floor to dismiss pane,
 *   double-tap to reset to equal halves/thirds).
 */
@Composable
fun SplitScreenChromeOverlay(
    state: SplitChromeUiState,
    callbacks: SplitChromeCallbacks,
    modifier: Modifier = Modifier,
) {
    if (state.panes.size < 2 || state.contentWidthPx <= 0) return
    val density = LocalDensity.current
    val headerHeightDp = SplitScreenPolicy.PANE_HEADER_HEIGHT_DP.dp
    val dividerWidthDp = SplitScreenPolicy.DIVIDER_WIDTH_DP.dp
    val dividerWidthPx = with(density) { dividerWidthDp.roundToPx() }
    val liveState = rememberUpdatedState(state)
    val liveCallbacks = rememberUpdatedState(callbacks)

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag(SplitScreenTestTags.CHROME_OVERLAY),
    ) {
        // 1. Razor-thin 30dp focus bars aligned strictly above each GeckoView pane
        val isTopBottom = state.axis == SplitScreenPolicy.SplitAxis.TOP_BOTTOM
        for (pane in state.panes) {
            val paneWidthDp = with(density) { pane.widthPx.toDp() }
            val headerTopPx = if (isTopBottom) pane.topPx else state.topInsetPx
            val label = pane.title.ifBlank { pane.domain }.ifBlank { stringResource(R.string.side_rail_new_tab) }
            val nextSwapIndex = (pane.paneIndex + 1) % state.panes.size

            Box(
                modifier = Modifier
                    .offset { IntOffset(pane.leftPx, headerTopPx) }
                    .width(paneWidthDp)
                    .height(headerHeightDp)
                    .background(
                        if (pane.isFocused) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                    )
                    .testTag(SplitScreenTestTags.paneHeader(pane.paneIndex))
                    .semantics {
                        selected = pane.isFocused
                        contentDescription = if (pane.isFocused) {
                            "Focused split pane ${pane.paneIndex + 1}: $label"
                        } else {
                            "Split pane ${pane.paneIndex + 1}: $label. Tap to focus."
                        }
                    }
                    .pointerInput(pane.paneIndex, state.panes.size, isTopBottom) {
                        var accumDelta = 0f
                        var swapped = false
                        val swapThresholdPx = with(density) { 48.dp.toPx() }
                        if (isTopBottom) {
                            detectVerticalDragGestures(
                                onDragStart = {
                                    accumDelta = 0f
                                    swapped = false
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    accumDelta += dragAmount
                                    if (!swapped && kotlin.math.abs(accumDelta) >= swapThresholdPx) {
                                        val dir = if (accumDelta > 0f) 1 else -1
                                        val target = pane.paneIndex + dir
                                        if (target in liveState.value.panes.indices) {
                                            swapped = true
                                            change.consume()
                                            liveCallbacks.value.onSwapPanes(pane.paneIndex, target)
                                        }
                                    }
                                },
                            )
                        } else {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    accumDelta = 0f
                                    swapped = false
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    accumDelta += dragAmount
                                    if (!swapped && kotlin.math.abs(accumDelta) >= swapThresholdPx) {
                                        val dir = if (accumDelta > 0f) 1 else -1
                                        val target = pane.paneIndex + dir
                                        if (target in liveState.value.panes.indices) {
                                            swapped = true
                                            change.consume()
                                            liveCallbacks.value.onSwapPanes(pane.paneIndex, target)
                                        }
                                    }
                                },
                            )
                        }
                    }
                    .clickable(role = Role.Tab) {
                        liveCallbacks.value.onFocusPane(pane.paneIndex)
                    },
            ) {
                // Top 2dp Indigo Bloom focus indicator bar
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(
                            if (pane.isFocused) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            },
                        ),
                )

                val railIsLeft = state.floatingRailSide.equals(
                    com.flowlynx.browser.storage.AppPreferences.SIDE_RAIL_LEFT,
                    ignoreCase = true,
                )
                val railIsRight = state.floatingRailSide.equals(
                    com.flowlynx.browser.storage.AppPreferences.SIDE_RAIL_RIGHT,
                    ignoreCase = true,
                )
                val needsRailClearance = (railIsLeft || railIsRight) && (
                    (isTopBottom && pane.paneIndex > 0) ||
                        (!isTopBottom && ((railIsLeft && pane.paneIndex == 0) || (railIsRight && pane.paneIndex == state.panes.lastIndex)))
                    )
                val railClearanceDp = if (needsRailClearance) {
                    (com.flowlynx.browser.toolbar.BubbleGeometry.WIDE_RAIL_WIDTH_DP +
                        com.flowlynx.browser.toolbar.BubbleGeometry.WIDE_RAIL_INSET_DP + 10f).dp
                } else {
                    8.dp
                }
                val rowStartPad = if (railIsLeft && needsRailClearance) railClearanceDp else 8.dp
                val rowEndPad = if (railIsRight && needsRailClearance) railClearanceDp else 8.dp
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = rowStartPad, end = rowEndPad),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // Subtle active focus dot
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(
                                if (pane.isFocused) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                },
                            ),
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (pane.isFocused) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (pane.isFocused) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    // Compact swap-pane button
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .testTag(SplitScreenTestTags.paneSwap(pane.paneIndex))
                            .clickable(role = Role.Button) {
                                liveCallbacks.value.onSwapPanes(pane.paneIndex, nextSwapIndex)
                            }
                            .semantics {
                                contentDescription = "Swap split pane ${pane.paneIndex + 1}"
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = FlowlynxIcons.SwapHoriz,
                            contentDescription = null,
                            tint = if (pane.isFocused) {
                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                            },
                            modifier = Modifier
                                .size(14.dp)
                                .rotate(if (isTopBottom) 90f else 0f),
                        )
                    }
                    // Dismiss pane back to background tabs (without closing the tab)
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .testTag(SplitScreenTestTags.paneClose(pane.paneIndex))
                            .clickable(role = Role.Button) {
                                liveCallbacks.value.onDismissPane(pane.paneIndex)
                            }
                            .semantics {
                                contentDescription = "Close split pane ${pane.paneIndex + 1}"
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = FlowlynxIcons.Close,
                            contentDescription = null,
                            tint = if (pane.isFocused) {
                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                            },
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }

        // 2. Interactive ghost-guide dividers sitting cleanly in the 10dp gaps between panes
        val dividerCount = state.panes.size - 1
        for (divIdx in 0 until dividerCount) {
            val firstPane = state.panes[divIdx]
            var dragging by remember(divIdx, isTopBottom) { mutableStateOf(false) }

            if (isTopBottom) {
                val dividerTopPx = firstPane.topPx + firstPane.paneHeightPx
                val dividerSpanWidthDp = with(density) { state.contentWidthPx.toDp() }
                Box(
                    modifier = Modifier
                        .offset { IntOffset(firstPane.leftPx, dividerTopPx) }
                        .width(dividerSpanWidthDp)
                        .height(dividerWidthDp)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .testTag(SplitScreenTestTags.divider(divIdx))
                        .semantics {
                            contentDescription = "Resize split panes. Drag vertically to resize, double tap for equal heights."
                        }
                        .pointerInput(divIdx, true) {
                            detectTapGestures(
                                onDoubleTap = {
                                    liveCallbacks.value.onResetEqualWeights()
                                },
                            )
                        }
                        .pointerInput(divIdx, density.density, true) {
                            var startWeights = liveState.value.weights
                            var accumDyPx = 0f
                            var lastGhost: SplitScreenPolicy.SplitDividerGhost? = null
                            detectVerticalDragGestures(
                                onDragStart = {
                                    dragging = true
                                    startWeights = liveState.value.weights
                                    accumDyPx = 0f
                                    val ghost = SplitScreenPolicy.resolveDividerGhostDrag(
                                        dividerIndex = divIdx,
                                        startWeights = startWeights,
                                        dragDeltaXPx = 0f,
                                        contentLeftPx = liveState.value.contentTopInWindowPx,
                                        contentWidthPx = liveState.value.contentHeightPx.toFloat(),
                                        density = density.density,
                                        axis = SplitScreenPolicy.SplitAxis.TOP_BOTTOM,
                                    )
                                    lastGhost = ghost
                                    liveCallbacks.value.onDividerGhostUpdate(ghost)
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    accumDyPx += dragAmount
                                    val ghost = SplitScreenPolicy.resolveDividerGhostDrag(
                                        dividerIndex = divIdx,
                                        startWeights = startWeights,
                                        dragDeltaXPx = accumDyPx,
                                        contentLeftPx = liveState.value.contentTopInWindowPx,
                                        contentWidthPx = liveState.value.contentHeightPx.toFloat(),
                                        density = density.density,
                                        axis = SplitScreenPolicy.SplitAxis.TOP_BOTTOM,
                                    )
                                    lastGhost = ghost
                                    liveCallbacks.value.onDividerGhostUpdate(ghost)
                                },
                                onDragEnd = {
                                    dragging = false
                                    val ghost = lastGhost
                                    lastGhost = null
                                    liveCallbacks.value.onDividerGhostUpdate(null)
                                    if (ghost != null) {
                                        liveCallbacks.value.onDividerGhostCommit(
                                            SplitScreenPolicy.resolveDividerCommit(
                                                ghost = ghost,
                                                cancelled = false,
                                                startWeights = startWeights,
                                            ),
                                        )
                                    }
                                },
                                onDragCancel = {
                                    dragging = false
                                    val ghost = lastGhost
                                    lastGhost = null
                                    liveCallbacks.value.onDividerGhostUpdate(null)
                                    if (ghost != null) {
                                        liveCallbacks.value.onDividerGhostCommit(
                                            SplitScreenPolicy.resolveDividerCommit(
                                                ghost = ghost,
                                                cancelled = true,
                                                startWeights = startWeights,
                                            ),
                                        )
                                    }
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    // Horizontal hairline rule + horizontal grabber pill
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    )
                    Box(
                        modifier = Modifier
                            .width(if (dragging) 48.dp else 34.dp)
                            .height(if (dragging) 4.dp else 3.dp)
                            .clip(CircleShape)
                            .background(
                                if (dragging) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.42f)
                                },
                            ),
                    )
                }
            } else {
                val dividerLeftPx = firstPane.leftPx + firstPane.widthPx
                Box(
                    modifier = Modifier
                        .offset { IntOffset(dividerLeftPx, state.topInsetPx) }
                        .width(dividerWidthDp)
                        .fillMaxHeight()
                        .padding(bottom = with(density) { (state.topInsetPx + state.bottomInsetPx).toDp() })
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .testTag(SplitScreenTestTags.divider(divIdx))
                        .semantics {
                            contentDescription = "Resize split panes. Drag to resize, double tap for equal widths."
                        }
                        .pointerInput(divIdx, false) {
                            detectTapGestures(
                                onDoubleTap = {
                                    liveCallbacks.value.onResetEqualWeights()
                                },
                            )
                        }
                        .pointerInput(divIdx, density.density, false) {
                            var startWeights = liveState.value.weights
                            var accumDxPx = 0f
                            var lastGhost: SplitScreenPolicy.SplitDividerGhost? = null
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    dragging = true
                                    startWeights = liveState.value.weights
                                    accumDxPx = 0f
                                    val ghost = SplitScreenPolicy.resolveDividerGhostDrag(
                                        dividerIndex = divIdx,
                                        startWeights = startWeights,
                                        dragDeltaXPx = 0f,
                                        contentLeftPx = liveState.value.contentLeftInWindowPx,
                                        contentWidthPx = liveState.value.contentWidthPx.toFloat(),
                                        density = density.density,
                                        axis = SplitScreenPolicy.SplitAxis.SIDE_BY_SIDE,
                                    )
                                    lastGhost = ghost
                                    liveCallbacks.value.onDividerGhostUpdate(ghost)
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    accumDxPx += dragAmount
                                    val ghost = SplitScreenPolicy.resolveDividerGhostDrag(
                                        dividerIndex = divIdx,
                                        startWeights = startWeights,
                                        dragDeltaXPx = accumDxPx,
                                        contentLeftPx = liveState.value.contentLeftInWindowPx,
                                        contentWidthPx = liveState.value.contentWidthPx.toFloat(),
                                        density = density.density,
                                        axis = SplitScreenPolicy.SplitAxis.SIDE_BY_SIDE,
                                    )
                                    lastGhost = ghost
                                    liveCallbacks.value.onDividerGhostUpdate(ghost)
                                },
                                onDragEnd = {
                                    dragging = false
                                    val ghost = lastGhost
                                    lastGhost = null
                                    liveCallbacks.value.onDividerGhostUpdate(null)
                                    if (ghost != null) {
                                        liveCallbacks.value.onDividerGhostCommit(
                                            SplitScreenPolicy.resolveDividerCommit(
                                                ghost = ghost,
                                                cancelled = false,
                                                startWeights = startWeights,
                                            ),
                                        )
                                    }
                                },
                                onDragCancel = {
                                    dragging = false
                                    val ghost = lastGhost
                                    lastGhost = null
                                    liveCallbacks.value.onDividerGhostUpdate(null)
                                    if (ghost != null) {
                                        liveCallbacks.value.onDividerGhostCommit(
                                            SplitScreenPolicy.resolveDividerCommit(
                                                ghost = ghost,
                                                cancelled = true,
                                                startWeights = startWeights,
                                            ),
                                        )
                                    }
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    // Hairline center rule + sleek grabber pill
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    )
                    Box(
                        modifier = Modifier
                            .width(if (dragging) 4.dp else 3.dp)
                            .height(if (dragging) 44.dp else 30.dp)
                            .clip(CircleShape)
                            .background(
                                if (dragging) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.42f)
                                },
                            ),
                    )
                }
            }
        }
    }
}

/**
 * Full-window translucent ghost-guide overlay rendered ONLY while dragging
 * a split divider. Commits widths or dismisses a pane on release with zero
 * mid-drag GeckoView reflow.
 */
@Composable
fun SplitDividerGhostOverlay(
    ghost: SplitScreenPolicy.SplitDividerGhost?,
    modifier: Modifier = Modifier,
) {
    if (ghost == null) return
    val density = LocalDensity.current
    val willDismiss = ghost.collapseSide != SplitScreenPolicy.CollapseSide.NONE
    val lineColor = if (willDismiss) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    val lineThicknessPx = with(density) { SplitScreenPolicy.GHOST_LINE_WIDTH_DP.dp.toPx() }
    val badgeText = if (willDismiss) {
        stringResource(R.string.split_release_to_dismiss)
    } else {
        "${ghost.leftPaneWidthDp.roundToInt()} dp | ${ghost.rightPaneWidthDp.roundToInt()} dp"
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag(SplitScreenTestTags.GHOST_GUIDE),
    ) {
        if (ghost.axis == SplitScreenPolicy.SplitAxis.TOP_BOTTOM) {
            val guideTopPx = (ghost.guideYPx - lineThicknessPx / 2f).roundToInt()
            Box(
                modifier = Modifier
                    .offset { IntOffset(0, guideTopPx) }
                    .fillMaxWidth()
                    .height(SplitScreenPolicy.GHOST_LINE_WIDTH_DP.dp)
                    .background(lineColor.copy(alpha = 0.9f)),
            )
            val badgeTopPx = with(density) {
                (ghost.guideYPx - 20.dp.toPx()).coerceAtLeast(12.dp.toPx()).roundToInt()
            }
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset { IntOffset(0, badgeTopPx) }
                    .testTag(SplitScreenTestTags.GHOST_BADGE),
                shape = CircleShape,
                color = if (willDismiss) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                contentColor = if (willDismiss) {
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
        } else {
            val guideLeftPx = (ghost.guideXPx - lineThicknessPx / 2f).roundToInt()
            Box(
                modifier = Modifier
                    .offset { IntOffset(guideLeftPx, 0) }
                    .width(SplitScreenPolicy.GHOST_LINE_WIDTH_DP.dp)
                    .fillMaxHeight()
                    .background(lineColor.copy(alpha = 0.9f)),
            )
            val badgeOffsetPx = with(density) {
                (ghost.guideXPx - 76.dp.toPx()).coerceAtLeast(12.dp.toPx()).roundToInt()
            }
            Surface(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset { IntOffset(badgeOffsetPx, 0) }
                    .testTag(SplitScreenTestTags.GHOST_BADGE),
                shape = CircleShape,
                color = if (willDismiss) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                contentColor = if (willDismiss) {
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
}
