package com.flowlynx.browser.media

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flowlynx.R
import com.flowlynx.browser.tabs.rememberOverviewMotionEnabled

/**
 * Compact pulsing floating chip surfaced when media plays in a background tab
 * (same or another workspace). Tapping the chip jumps directly to the playing
 * tab; tapping the inline pause button pauses playback in one tap.
 */
@Composable
fun ActiveMediaChipOverlay(
    model: ActiveMediaChipPolicy.ChipModel?,
    onJumpToTab: () -> Unit,
    onPauseMedia: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motionEnabled = rememberOverviewMotionEnabled()
    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(top = 10.dp, end = 12.dp, start = 12.dp),
        contentAlignment = Alignment.TopEnd,
    ) {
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
        ) {
            val active = model ?: return@AnimatedVisibility
            ActiveMediaChipPill(
                model = active,
                motionEnabled = motionEnabled,
                onJumpToTab = onJumpToTab,
                onPauseMedia = onPauseMedia,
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

    Surface(
        modifier = Modifier
            .widthIn(max = 264.dp)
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
                .clickable(role = Role.Button, onClick = onJumpToTab)
                .semantics { contentDescription = jumpCd }
                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                onClick = onPauseMedia,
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
        }
    }
}
