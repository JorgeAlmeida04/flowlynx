package com.flowlynx.browser.release

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.flowlynx.browser.tabs.rememberOverviewMotionEnabled
import com.flowlynx.ui.theme.FlowlynxIcons
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Lightweight, unobtrusive floating pill with zero-lag bidirectional horizontal
 * swipe-to-dismiss. Shared between the returning-upgrader "What's new" pill and
 * the non-Play "Update available" Start Page nudge.
 */
@Composable
fun UpgradeBubblePillOverlay(
    model: UpgradeBannerPolicy.BubblePillModel?,
    onTap: (UpgradeBannerPolicy.BubblePillModel) -> Unit,
    onDismiss: (UpgradeBannerPolicy.BubblePillModel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val motionEnabled = rememberOverviewMotionEnabled()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 88.dp.toPx() }
    val flyOutPx = with(density) { 360.dp.toPx() }
    val dragOffsetX = remember { Animatable(0f) }

    LaunchedEffect(model) {
        dragOffsetX.snapTo(0f)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(top = 12.dp, start = 14.dp, end = 14.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        AnimatedVisibility(
            visible = model != null,
            enter = if (motionEnabled) {
                fadeIn(tween(200)) + slideInVertically(tween(240)) { -it / 2 }
            } else {
                fadeIn(tween(0))
            },
            exit = if (motionEnabled) {
                fadeOut(tween(150)) + slideOutVertically(tween(170)) { -it / 2 }
            } else {
                fadeOut(tween(0))
            },
        ) {
            val active = model ?: return@AnimatedVisibility
            val title = when (active) {
                is UpgradeBannerPolicy.BubblePillModel.UpgradeWhatsNew -> active.title
                is UpgradeBannerPolicy.BubblePillModel.EnableNotifications -> active.title
                is UpgradeBannerPolicy.BubblePillModel.UpdateAvailable -> active.title
            }
            val subtitle = when (active) {
                is UpgradeBannerPolicy.BubblePillModel.UpgradeWhatsNew -> active.subtitle
                is UpgradeBannerPolicy.BubblePillModel.EnableNotifications -> active.subtitle
                is UpgradeBannerPolicy.BubblePillModel.UpdateAvailable -> active.subtitle
            }
            val icon = when (active) {
                is UpgradeBannerPolicy.BubblePillModel.UpgradeWhatsNew -> FlowlynxIcons.AutoAwesome
                is UpgradeBannerPolicy.BubblePillModel.EnableNotifications -> FlowlynxIcons.Notifications
                is UpgradeBannerPolicy.BubblePillModel.UpdateAvailable -> FlowlynxIcons.Download
            }
            val dragFraction = (abs(dragOffsetX.value) / (dismissThresholdPx * 2.2f)).coerceIn(0f, 0.85f)

            Surface(
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    .offset { IntOffset(dragOffsetX.value.roundToInt(), 0) }
                    .alpha(1f - dragFraction)
                    .testTag("upgrade-bubble-pill")
                    .pointerInput(active) {
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                scope.launch {
                                    dragOffsetX.snapTo(dragOffsetX.value + dragAmount)
                                }
                            },
                            onDragEnd = {
                                val current = dragOffsetX.value
                                if (abs(current) >= dismissThresholdPx) {
                                    val target = if (current >= 0f) flyOutPx else -flyOutPx
                                    scope.launch {
                                        if (motionEnabled) {
                                            dragOffsetX.animateTo(target, tween(140))
                                        }
                                        onDismiss(active)
                                    }
                                } else {
                                    scope.launch {
                                        if (motionEnabled) {
                                            dragOffsetX.animateTo(
                                                0f,
                                                spring(
                                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                                    stiffness = Spring.StiffnessMedium,
                                                ),
                                            )
                                        } else {
                                            dragOffsetX.snapTo(0f)
                                        }
                                    }
                                }
                            },
                            onDragCancel = {
                                scope.launch { dragOffsetX.snapTo(0f) }
                            },
                        )
                    },
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.97f),
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shadowElevation = 8.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .clickable(role = Role.Button) { onTap(active) }
                        .semantics { contentDescription = "$title. $subtitle" }
                        .padding(start = 12.dp, end = 8.dp, top = 9.dp, bottom = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        modifier = Modifier.size(34.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Surface(
                        onClick = { onDismiss(active) },
                        modifier = Modifier
                            .size(30.dp)
                            .testTag("upgrade-bubble-pill-dismiss")
                            .semantics { contentDescription = "Dismiss" },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.12f),
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = FlowlynxIcons.Close,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
