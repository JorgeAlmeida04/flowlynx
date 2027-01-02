package com.flowlynx.browser.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.flowlynx.browser.settings.AppIconPolicy
import com.flowlynx.browser.tabs.rememberOverviewMotionEnabled
import com.flowlynx.ui.theme.LocalFlowlynxDarkTheme

/**
 * Shared single-source-of-truth Flowlynx crest badge used across About Flowlynx,
 * the Settings hub row, the App Icon picker, Fast Setup, and the page-restoring overlay.
 *
 * Honors both the selected [iconVariant] and the **Auto** / **Dark** mode toggle:
 * when set to Auto (`iconDark = false`), adapts to Flowlynx's active resolved theme
 * ([LocalFlowlynxDarkTheme], falling back to system dark theme outside `Flowlynx_Theme`);
 * when set to Dark (`iconDark = true`), locks to the obsidian dark gradient.
 */
@Composable
fun FlowlynxAppIconBadge(
    size: Dp,
    iconVariant: String = AppIconPolicy.DEFAULT_ICON_VARIANT,
    iconDark: Boolean = AppIconPolicy.DEFAULT_ICON_DARK,
    resolvedAppDark: Boolean = LocalFlowlynxDarkTheme.current ?: isSystemInDarkTheme(),
    cornerRadius: Dp = size * 0.30f,
    contentDescription: String? = "Flowlynx",
    modifier: Modifier = Modifier,
) {
    val iconSpec = remember(iconVariant) { AppIconPolicy.specFor(iconVariant) }
    val gradColors = remember(iconVariant, iconDark, resolvedAppDark) {
        AppIconPolicy.gradientArgbFor(iconVariant, iconDark, resolvedAppDark).map { Color(it) }
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(Brush.linearGradient(gradColors)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(iconSpec.foregroundRes),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = Modifier.requiredSize(size * 1.40f),
        )
    }
}

/**
 * Native Compose Flowlynx crest with spring scale-in entrance and gentle
 * breathing orbital sweep. Strictly respects Android reduced-motion settings
 * (`rememberOverviewMotionEnabled`) with zero external animation dependencies.
 */
@Composable
fun FlowlynxAnimatedCrest(
    size: Dp = 76.dp,
    spinningFast: Boolean = false,
    iconVariant: String = AppIconPolicy.DEFAULT_ICON_VARIANT,
    iconDark: Boolean = AppIconPolicy.DEFAULT_ICON_DARK,
    resolvedAppDark: Boolean = LocalFlowlynxDarkTheme.current ?: isSystemInDarkTheme(),
    harmonizeRingWithIcon: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val motionEnabled = rememberOverviewMotionEnabled()
    val (ringColor, secondaryRing) = if (harmonizeRingWithIcon) {
        val (primaryArgb, secondaryArgb) = remember(iconVariant, resolvedAppDark) {
            AppIconPolicy.ringColorsArgbFor(iconVariant, resolvedAppDark)
        }
        Color(primaryArgb) to Color(secondaryArgb)
    } else {
        MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.tertiary
    }

    val entranceScale = remember { Animatable(if (motionEnabled) 0.78f else 1f) }
    LaunchedEffect(motionEnabled) {
        if (motionEnabled) {
            entranceScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.68f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        } else {
            entranceScale.snapTo(1f)
        }
    }

    val orbitAngle: Float
    val breathScale: Float
    if (motionEnabled) {
        val transition = rememberInfiniteTransition(label = "flowlynx-crest-motion")
        val angleAnim by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = if (spinningFast) 1400 else 6400,
                    easing = LinearEasing,
                ),
                repeatMode = RepeatMode.Restart,
            ),
            label = "flowlynx-crest-orbit",
        )
        val breathAnim by transition.animateFloat(
            initialValue = 0.98f,
            targetValue = 1.03f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "flowlynx-crest-breath",
        )
        orbitAngle = angleAnim
        breathScale = breathAnim
    } else {
        orbitAngle = 45f
        breathScale = 1f
    }

    val badgeSize = size * 0.64f

    Box(
        modifier = modifier
            .size(size)
            .scale(entranceScale.value),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val strokePx = 2.6.dp.toPx()
            val inset = strokePx * 1.4f
            val arcSize = Size(this.size.width - inset * 2f, this.size.height - inset * 2f)
            val topLeft = Offset(inset, inset)
            drawArc(
                color = ringColor.copy(alpha = 0.16f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx),
            )
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        ringColor.copy(alpha = 0f),
                        ringColor.copy(alpha = 0.85f),
                        secondaryRing.copy(alpha = 0.65f),
                        ringColor.copy(alpha = 0f),
                    ),
                ),
                startAngle = orbitAngle,
                sweepAngle = 120f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
        }
        FlowlynxAppIconBadge(
            size = badgeSize,
            iconVariant = iconVariant,
            iconDark = iconDark,
            resolvedAppDark = resolvedAppDark,
            modifier = Modifier.scale(breathScale),
        )
    }
}
