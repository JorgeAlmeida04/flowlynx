package com.flowlynx.browser.recovery

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.flowlynx.browser.input.rememberFlowlynxHaptics
import com.flowlynx.browser.onboarding.FlowlynxAnimatedCrest
import com.flowlynx.browser.settings.AppIconPolicy
import com.flowlynx.browser.tabs.rememberOverviewMotionEnabled
import com.flowlynx.ui.theme.LocalFlowlynxDarkTheme
import com.flowlynx.ui.theme.OutfitFontFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Pure-JVM caption & Easter-egg progression for the Flowlynx page-restoring
 * overlay. Kept lightweight and deterministic for unit testing.
 */
object RestoringOverlayPolicy {
    const val EASTER_EGG_LONG_WAIT_MS: Long = 3200L

    private val LYNX_QUIPS = listOf(
        "Waking the lynx\u2026",
        "Stretching its paws\u2026",
        "Pouncing back in\u2026",
        "Almost back\u2026",
    )

    /**
     * Resolve the caption shown below the Flowlynx crest:
     * - Default during quick restores: the exact engine status (`baseLabel`).
     * - If the user playfully taps the crest or a restore takes >3.2s on a
     *   constrained device: cycles subtle lynx Easter-egg captions.
     */
    fun resolveCaption(
        baseLabel: String,
        tapCount: Int,
        elapsedMs: Long,
    ): String {
        val safeBase = baseLabel.trim().ifEmpty { "Restoring page\u2026" }
        if (tapCount <= 0 && elapsedMs < EASTER_EGG_LONG_WAIT_MS) {
            return safeBase
        }
        val step = if (tapCount > 0) {
            tapCount - 1
        } else {
            ((elapsedMs - EASTER_EGG_LONG_WAIT_MS) / 2400L).toInt().coerceAtLeast(0)
        }
        return LYNX_QUIPS[step % LYNX_QUIPS.size]
    }
}

/**
 * Expressive restoring/reloading overlay replacing the stark top-left debug text:
 * softly blurred/dimmed last tab preview + breathing Flowlynx crest + tap-reactive
 * lynx Easter egg. Uses compositor-only motion and strictly honors reduced motion.
 */
@Composable
fun RestoringPageOverlay(
    visible: Boolean,
    statusText: String,
    previewBitmap: Bitmap?,
    appIconVariant: String = AppIconPolicy.DEFAULT_ICON_VARIANT,
    appIconDark: Boolean = AppIconPolicy.DEFAULT_ICON_DARK,
    modifier: Modifier = Modifier,
) {
    val motionEnabled = rememberOverviewMotionEnabled()
    val haptics = rememberFlowlynxHaptics()
    val scope = rememberCoroutineScope()

    var tapCount by remember(visible) { mutableIntStateOf(0) }
    var elapsedMs by remember(visible) { mutableStateOf(0L) }
    val hopScale = remember { Animatable(1f) }
    val hopTilt = remember { Animatable(0f) }

    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        tapCount = 0
        elapsedMs = 0L
        delay(RestoringOverlayPolicy.EASTER_EGG_LONG_WAIT_MS)
        elapsedMs = RestoringOverlayPolicy.EASTER_EGG_LONG_WAIT_MS
        while (true) {
            delay(2400L)
            elapsedMs += 2400L
        }
    }

    val caption = RestoringOverlayPolicy.resolveCaption(
        baseLabel = statusText,
        tapCount = tapCount,
        elapsedMs = elapsedMs,
    )

    AnimatedVisibility(
        visible = visible && statusText.isNotBlank(),
        enter = fadeIn(tween(if (motionEnabled) 140 else 0)),
        exit = fadeOut(tween(if (motionEnabled) 180 else 0)),
        modifier = modifier
            .fillMaxSize()
            .testTag("restoring-page-overlay")
            .semantics {
                contentDescription = statusText
                liveRegion = LiveRegionMode.Polite
            },
    ) {
        val surfaceColor = MaterialTheme.colorScheme.surface
        val resolvedAppDark = LocalFlowlynxDarkTheme.current ?: isSystemInDarkTheme()
        val glowTint = remember(appIconVariant, resolvedAppDark) {
            Color(AppIconPolicy.ringColorsArgbFor(appIconVariant, resolvedAppDark).first)
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(surfaceColor),
            contentAlignment = Alignment.Center,
        ) {
            val livePreview = previewBitmap?.takeUnless { it.isRecycled }
            if (livePreview != null) {
                val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Modifier.blur(20.dp)
                } else {
                    Modifier
                }
                Image(
                    bitmap = livePreview.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(blurMod)
                        .graphicsLayer { alpha = 0.42f },
                )
            }
            // Frosted tonal scrim with a subtle centered ambient glow harmonized to the active icon.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                glowTint.copy(alpha = 0.16f),
                                surfaceColor.copy(alpha = if (livePreview != null) 0.72f else 0.94f),
                            ),
                        ),
                    ),
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.padding(horizontal = 32.dp),
            ) {
                Box(
                    modifier = Modifier
                        .graphicsLayer {
                            scaleX = hopScale.value
                            scaleY = hopScale.value
                            rotationZ = hopTilt.value
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            tapCount++
                            haptics.tick()
                            if (motionEnabled) {
                                val tiltDir = if (tapCount % 2 == 1) 8f else -8f
                                scope.launch {
                                    hopScale.snapTo(0.88f)
                                    launch {
                                        hopScale.animateTo(
                                            targetValue = 1f,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                stiffness = Spring.StiffnessMedium,
                                            ),
                                        )
                                    }
                                    hopTilt.snapTo(tiltDir)
                                    hopTilt.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessMediumLow,
                                        ),
                                    )
                                }
                            }
                        }
                        .testTag("restoring-page-crest"),
                ) {
                    FlowlynxAnimatedCrest(
                        size = 92.dp,
                        spinningFast = true,
                        iconVariant = appIconVariant,
                        iconDark = appIconDark,
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)),
                    shadowElevation = 4.dp,
                ) {
                    AnimatedContent(
                        targetState = caption,
                        transitionSpec = {
                            fadeIn(tween(if (motionEnabled) 180 else 0)) togetherWith
                                fadeOut(tween(if (motionEnabled) 120 else 0))
                        },
                        label = "restoring-caption",
                    ) { text ->
                        Text(
                            text = text,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = OutfitFontFamily,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                        )
                    }
                }
            }
        }
    }
}
