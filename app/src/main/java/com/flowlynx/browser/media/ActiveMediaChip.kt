package com.flowlynx.browser.media

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.flowlynx.R
import com.flowlynx.browser.input.rememberFlowlynxHaptics
import com.flowlynx.browser.tabs.rememberOverviewMotionEnabled
import com.flowlynx.ui.theme.FlowlynxIcons
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Compact pulsing floating chip surfaced when media plays in a background tab
 * (same or another workspace). Draggable with magnetic edge snapping inside safe
 * insets, dismissible for the current playback session without pausing audio,
 * and toggleable in Settings -> Media & Playback.
 */
@Composable
fun ActiveMediaChipOverlay(
    model: ActiveMediaChipPolicy.ChipModel?,
    onJumpToTab: () -> Unit,
    onPauseMedia: () -> Unit,
    onDismiss: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val motionEnabled = rememberOverviewMotionEnabled()
    val haptics = rememberFlowlynxHaptics()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    var snappedRight by remember { mutableStateOf(true) }
    var chipWidthPx by remember { mutableIntStateOf(0) }
    var chipHeightPx by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }

    val edgeMarginPx = with(density) { 12.dp.toPx() }
    val topMarginPx = with(density) { 10.dp.toPx() }
    val bottomMarginPx = with(density) { 88.dp.toPx() }

    val offsetX = remember { Animatable(0f) }
    val offsetY = remember { Animatable(topMarginPx) }
    var initializedPosition by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        val paneWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val paneHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val effectiveChipW = chipWidthPx.toFloat().coerceAtLeast(with(density) { 160.dp.toPx() })
        val effectiveChipH = chipHeightPx.toFloat().coerceAtLeast(with(density) { 44.dp.toPx() })
        val leftSnapX = edgeMarginPx
        val rightSnapX = (paneWidthPx - effectiveChipW - edgeMarginPx).coerceAtLeast(edgeMarginPx)

        LaunchedEffect(paneWidthPx, paneHeightPx, chipWidthPx, chipHeightPx, snappedRight) {
            if (dragging) return@LaunchedEffect
            val targetX = if (snappedRight) rightSnapX else leftSnapX
            val clampedY = ActiveMediaChipPolicy.clampVerticalOffsetPx(
                yPx = if (initializedPosition) offsetY.value else topMarginPx,
                chipHeightPx = effectiveChipH,
                paneHeightPx = paneHeightPx,
                topMarginPx = topMarginPx,
                bottomMarginPx = bottomMarginPx,
            )
            initializedPosition = true
            offsetX.snapTo(targetX)
            offsetY.snapTo(clampedY)
        }

        AnimatedVisibility(
            visible = model != null,
            enter = if (motionEnabled) {
                fadeIn(tween(180)) + scaleIn(tween(220), initialScale = 0.92f)
            } else {
                fadeIn(tween(0))
            },
            exit = if (motionEnabled) {
                fadeOut(tween(140)) + scaleOut(tween(160), targetScale = 0.94f)
            } else {
                fadeOut(tween(0))
            },
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset { IntOffset(offsetX.value.roundToInt(), offsetY.value.roundToInt()) }
                .onSizeChanged { size ->
                    chipWidthPx = size.width
                    chipHeightPx = size.height
                }
                .pointerInput(paneWidthPx, paneHeightPx, effectiveChipW, effectiveChipH, motionEnabled) {
                    var dragStartX = 0f
                    var dragStartY = 0f
                    var totalDx = 0f
                    var totalDy = 0f
                    detectDragGestures(
                        onDragStart = {
                            dragging = true
                            dragStartX = offsetX.value
                            dragStartY = offsetY.value
                            totalDx = 0f
                            totalDy = 0f
                        },
                        onDragCancel = {
                            dragging = false
                            val targetX = if (snappedRight) rightSnapX else leftSnapX
                            scope.launch {
                                if (motionEnabled) {
                                    offsetX.animateTo(targetX, spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium))
                                } else {
                                    offsetX.snapTo(targetX)
                                }
                            }
                        },
                        onDragEnd = {
                            dragging = false
                            haptics.tick()
                            val currentX = offsetX.value
                            val centerX = currentX + effectiveChipW / 2f
                            val snapRight = ActiveMediaChipPolicy.snapToRightEdge(centerX, paneWidthPx)
                            snappedRight = snapRight
                            val targetX = if (snapRight) rightSnapX else leftSnapX
                            val targetY = ActiveMediaChipPolicy.clampVerticalOffsetPx(
                                yPx = offsetY.value,
                                chipHeightPx = effectiveChipH,
                                paneHeightPx = paneHeightPx,
                                topMarginPx = topMarginPx,
                                bottomMarginPx = bottomMarginPx,
                            )
                            scope.launch {
                                if (motionEnabled) {
                                    launch {
                                        offsetX.animateTo(targetX, spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium))
                                    }
                                    launch {
                                        offsetY.animateTo(targetY, spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMedium))
                                    }
                                } else {
                                    offsetX.snapTo(targetX)
                                    offsetY.snapTo(targetY)
                                }
                            }
                        },
                    ) { change, dragAmount ->
                        change.consume()
                        totalDx += dragAmount.x
                        totalDy += dragAmount.y
                        val nextX = (dragStartX + totalDx).coerceIn(edgeMarginPx, rightSnapX)
                        val nextY = ActiveMediaChipPolicy.clampVerticalOffsetPx(
                            yPx = dragStartY + totalDy,
                            chipHeightPx = effectiveChipH,
                            paneHeightPx = paneHeightPx,
                            topMarginPx = topMarginPx,
                            bottomMarginPx = bottomMarginPx,
                        )
                        scope.launch {
                            offsetX.snapTo(nextX)
                            offsetY.snapTo(nextY)
                        }
                    }
                },
        ) {
            val active = model ?: return@AnimatedVisibility
            ActiveMediaChipPill(
                model = active,
                motionEnabled = motionEnabled,
                onJumpToTab = onJumpToTab,
                onPauseMedia = onPauseMedia,
                onDismiss = onDismiss,
            )
        }
    }
}

@Composable
private fun ActiveMediaChipPill(
    model: ActiveMediaChipPolicy.ChipModel,
    motionEnabled: Boolean,
    onJumpToTab: () -> Unit,
    onPauseMedia: () -> Unit,
    onDismiss: () -> Unit,
) {
    val pulseAlpha = if (motionEnabled) {
        val transition = rememberInfiniteTransition(label = "media-chip-pulse")
        val anim by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "media-chip-dot-alpha",
        )
        anim
    } else {
        1f
    }

    val jumpCd = stringResource(R.string.media_chip_jump_cd, model.label)
    val pauseCd = stringResource(R.string.media_action_pause)
    val haptics = rememberFlowlynxHaptics()

    Surface(
        modifier = Modifier
            .widthIn(max = 280.dp)
            .testTag("active-media-chip"),
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.96f),
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable(role = Role.Button) {
                    haptics.tap()
                    onJumpToTab()
                }
                .semantics { contentDescription = jumpCd }
                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .alpha(pulseAlpha)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
            )
            Text(
                text = if (model.workspaceLabel != null) {
                    "${model.label} · ${model.workspaceLabel}"
                } else {
                    model.label
                },
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Surface(
                onClick = {
                    haptics.tap()
                    onPauseMedia()
                },
                modifier = Modifier
                    .size(30.dp)
                    .testTag("active-media-chip-pause")
                    .semantics { contentDescription = pauseCd },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(R.drawable.ic_media_pause),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Surface(
                onClick = {
                    haptics.tap()
                    onDismiss()
                },
                modifier = Modifier
                    .size(26.dp)
                    .testTag("active-media-chip-dismiss")
                    .semantics { contentDescription = "Hide floating media chip" },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = FlowlynxIcons.Close,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}
