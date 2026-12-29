package com.flowlynx.browser.panels

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowlynx.browser.input.rememberFlowlynxHaptics
import com.flowlynx.browser.tabs.OverviewMotion
import com.flowlynx.browser.tabs.rememberOverviewMotionEnabled
import com.flowlynx.ui.theme.FlowlynxIcons
import com.flowlynx.ui.theme.FlowlynxMonoStyle
import com.flowlynx.ui.theme.PrivateModeBadge

/**
 * Shared Material 3 Expressive V4 primitives for History, Extensions, Settings,
 * and sub-editor panels. Strictly opaque tonal surfaces + `1dp` `outlineVariant`
 * borders, zero blur, `>=48dp` touch targets, single-stop TalkBack switch rows,
 * and compositor-only `graphicsLayer` entry motion with instant reduced-motion
 * fallback.
 */

/** Pure-JVM resolved compositor transform for [ExpressivePanelEntry]. */
data class PanelEntryTransform(
    val alpha: Float,
    val translationY: Float,
)

/**
 * Resolve compositor-only panel entry [alpha] and [translationY].
 * When [motionEnabled] is false (reduced motion), always snaps immediately to
 * `alpha = 1f`, `translationY = 0f` regardless of [rawProgress] so no panel
 * can remain stuck at an intermediate transform.
 */
fun resolvePanelEntryTransform(
    motionEnabled: Boolean,
    rawProgress: Float,
    enterOffsetPx: Float,
): PanelEntryTransform {
    if (!motionEnabled) return PanelEntryTransform(alpha = 1f, translationY = 0f)
    val p = if (rawProgress.isFinite()) rawProgress.coerceIn(0f, 1f) else 1f
    val safeOffset = if (enterOffsetPx.isFinite()) enterOffsetPx else 0f
    return PanelEntryTransform(
        alpha = p,
        translationY = (1f - p) * safeOffset,
    )
}

/**
 * True Material 3 Shared Axis X transition (sequential fade-out, then fade-in).
 *
 * Outgoing content fades out completely in the first 80ms before incoming content
 * begins fading and sliding in, eliminating transparent text/card ghosting across
 * Settings, Extensions, and Fast Setup transitions.
 */
fun expressiveSharedAxisXTransition(
    forward: Boolean,
    motionEnabled: Boolean,
): ContentTransform {
    if (!motionEnabled) {
        return ContentTransform(
            targetContentEnter = fadeIn(tween(0)),
            initialContentExit = fadeOut(tween(0)),
            sizeTransform = SizeTransform(clip = false),
        )
    }
    val exitFadeMs = 80
    val enterDelayMs = 85
    val enterFadeMs = 170
    val enterSlideMs = 200
    val enter = slideInHorizontally(
        animationSpec = tween(
            durationMillis = enterSlideMs,
            delayMillis = enterDelayMs,
            easing = OverviewMotion.EMPHASIZED_DECELERATE,
        ),
        initialOffsetX = { fullWidth -> if (forward) fullWidth / 10 else -fullWidth / 10 },
    ) + fadeIn(
        animationSpec = tween(
            durationMillis = enterFadeMs,
            delayMillis = enterDelayMs,
            easing = OverviewMotion.EMPHASIZED_DECELERATE,
        ),
    )
    val exit = slideOutHorizontally(
        animationSpec = tween(
            durationMillis = exitFadeMs,
            easing = OverviewMotion.EMPHASIZED_ACCELERATE,
        ),
        targetOffsetX = { fullWidth -> if (forward) -fullWidth / 12 else fullWidth / 12 },
    ) + fadeOut(
        animationSpec = tween(
            durationMillis = exitFadeMs,
            easing = LinearEasing,
        ),
    )
    return ContentTransform(
        targetContentEnter = enter,
        initialContentExit = exit,
        sizeTransform = SizeTransform(clip = false),
    )
}

/**
 * Compositor-only `graphicsLayer` entry motion for V4 panels.
 * Animates `alpha` and `translationY` with V4's spatial spring when
 * [OverviewMotion.enabled] is true; snaps immediately with zero stuck
 * transforms when reduced motion is enabled.
 */
@Composable
fun ExpressivePanelEntry(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val motionEnabled = rememberOverviewMotionEnabled()
    val progress = remember { Animatable(if (motionEnabled) 0f else 1f) }
    val enterOffsetPx = with(LocalDensity.current) { 8.dp.toPx() }
    LaunchedEffect(motionEnabled) {
        if (motionEnabled) {
            if (progress.value < 1f) {
                progress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 200, easing = OverviewMotion.EMPHASIZED_DECELERATE),
                )
            }
        } else {
            progress.snapTo(1f)
        }
    }
    Box(
        modifier = modifier.graphicsLayer {
            val resolved = resolvePanelEntryTransform(
                motionEnabled = motionEnabled,
                rawProgress = progress.value,
                enterOffsetPx = enterOffsetPx,
            )
            alpha = resolved.alpha
            translationY = resolved.translationY
        },
    ) {
        content()
    }
}

/**
 * V4 panel header with a `48dp` circular tonal back/close button, bold
 * display title, optional subtitle, Private Mode badge, and trailing action.
 */
@Composable
fun ExpressivePanelHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    isPrivate: Boolean = false,
    backGlyph: String = "←",
    backContentDescription: String = "Back",
    backTestTag: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val haptics = rememberFlowlynxHaptics()
    Row(
        modifier = modifier.fillMaxWidth().padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            modifier = Modifier
                .size(40.dp)
                .then(if (backTestTag != null) Modifier.testTag(backTestTag) else Modifier)
                .clickable(role = Role.Button) {
                    haptics.tap()
                    onBack()
                }
                .semantics { contentDescription = backContentDescription },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (backGlyph == "×") FlowlynxIcons.Close else FlowlynxIcons.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp).clearAndSetSemantics {},
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isPrivate) PrivateModeBadge()
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                content = trailing,
            )
        }
    }
}

/** Section label positioned above a grouped `26dp` tonal card. */
@Composable
fun ExpressiveSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text.uppercase(),
        modifier = modifier.padding(horizontal = 6.dp),
        style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.9.sp,
        ),
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Opaque V4 tonal card (`26dp` default corner radius) on `surface`. */
@Composable
fun ExpressiveTonalCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 26.dp,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    borderColor: Color? = null,
    contentPaddingHorizontal: Dp = 16.dp,
    contentPaddingVertical: Dp = 14.dp,
    verticalSpacing: Dp = 10.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        contentColor = contentColor,
        border = borderColor?.let { BorderStroke(1.dp, it) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = contentPaddingHorizontal, vertical = contentPaddingVertical),
            verticalArrangement = Arrangement.spacedBy(verticalSpacing),
            content = content,
        )
    }
}

/** Subtle opaque `1dp` divider inside grouped V4 tonal cards. */
@Composable
fun ExpressiveCardDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier.fillMaxWidth(),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
    )
}

/**
 * Single-stop TalkBack switch row: merges the whole row via
 * `Modifier.toggleable(role = Role.Switch)` with an inner
 * `Switch(onCheckedChange = null)` so screen readers focus and announce
 * title, summary, and On/Off state in one stop.
 */
@Composable
fun ExpressiveSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
    badge: String? = null,
) {
    val haptics = rememberFlowlynxHaptics()
    val contentAlpha = if (enabled) 1f else 0.45f
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = { next ->
                    onCheckedChange(next)
                    haptics.toggle(next)
                },
            )
            .semantics(mergeDescendants = true) {
                stateDescription = if (checked) "On" else "Off"
            }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!badge.isNullOrBlank()) {
                    ExpressiveMonoBadge(
                        text = badge,
                        highlighted = checked,
                    )
                }
            }
            if (!summary.isNullOrBlank()) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = null,
        )
    }
}

/** Clickable `>=48dp` row inside a V4 tonal card with optional value badge and chevron. */
@Composable
fun ExpressiveActionRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    valueBadge: String? = null,
    enabled: Boolean = true,
    trailingChevron: Boolean = true,
) {
    val haptics = rememberFlowlynxHaptics()
    val contentAlpha = if (enabled) 1f else 0.45f
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(enabled = enabled, role = Role.Button) {
                haptics.tap()
                onClick()
            }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!summary.isNullOrBlank()) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!valueBadge.isNullOrBlank()) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
            ) {
                Text(
                    text = valueBadge,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailingChevron) {
            Icon(
                imageVector = FlowlynxIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha * 0.7f),
                modifier = Modifier.size(19.dp).clearAndSetSemantics {},
            )
        }
    }
}

/** Monospace status pill (e.g., `ON`, `OFF`, version, count). */
@Composable
fun ExpressiveMonoBadge(
    text: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        contentColor = if (highlighted) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            style = FlowlynxMonoStyle.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Opaque segmented choice pills (`selectableGroup`) for mutually exclusive
 * options like Theme Mode (`System` / `Light` / `Dark`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ExpressiveSegmentedPills(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    testTagPrefix: String? = null,
) {
    val haptics = rememberFlowlynxHaptics()
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for ((value, label) in options) {
            val isSelected = value == selected
            val containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
            val contentColor = if (isSelected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            val effectiveContent = if (enabled) contentColor else contentColor.copy(alpha = 0.45f)
            Surface(
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .then(
                        if (testTagPrefix != null) {
                            Modifier.testTag("$testTagPrefix-${value.toString().lowercase()}")
                        } else {
                            Modifier
                        },
                    )
                    .selectable(
                        selected = isSelected,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = {
                            haptics.tick()
                            onSelect(value)
                        },
                    ),
                shape = CircleShape,
                color = containerColor,
                contentColor = effectiveContent,
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = effectiveContent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Opaque `>=48dp` destructive pill button (`errorContainer` / `onErrorContainer`). */
@Composable
fun ExpressiveDestructivePill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescriptionText: String = label,
) {
    val haptics = rememberFlowlynxHaptics()
    val contentColor = if (enabled) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.45f)
    }
    Surface(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, role = Role.Button) {
                haptics.reject()
                onClick()
            }
            .semantics { contentDescription = contentDescriptionText },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = contentColor,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.error.copy(alpha = if (enabled) 0.6f else 0.25f),
        ),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Opaque V4 tonal single-choice radio list (`18dp` cards, `>=48dp` targets). */
@Composable
fun <T> ExpressiveChoiceList(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberFlowlynxHaptics()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for ((value, label) in options) {
            val isSelected = value == selected
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .selectable(
                        selected = isSelected,
                        onClick = {
                            haptics.tick()
                            onSelect(value)
                        },
                        role = Role.RadioButton,
                    ),
                shape = RoundedCornerShape(18.dp),
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                contentColor = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                border = BorderStroke(
                    1.dp,
                    if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RadioButton(selected = isSelected, onClick = null)
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                    )
                }
            }
        }
    }
}
