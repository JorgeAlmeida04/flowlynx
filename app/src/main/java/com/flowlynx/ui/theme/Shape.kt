package com.flowlynx.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Material 3 Expressive V4 corner radii tokens.
 * Default radii use `28dp` cards / `32dp` sheets; `extraExpressiveRadii = true`
 * elevates cards to `34dp` and sheets to `38dp`.
 */
@Immutable
data class FlowlynxRadii(
    val card: Dp = 28.dp,
    val cardInnerPreview: Dp = 20.dp,
    val sheet: Dp = 32.dp,
    val phonePill: Dp = 31.dp,
    val wideRail: Dp = 36.dp,
    val bubble: Dp = 22.dp,
    val pinChip: Dp = 18.dp,
    val actionRow: Dp = 18.dp,
) {
    companion object {
        val Default: FlowlynxRadii = FlowlynxRadii()
        val ExtraExpressive: FlowlynxRadii = FlowlynxRadii(
            card = 34.dp,
            sheet = 38.dp,
        )

        fun forExtraExpressive(extraExpressive: Boolean): FlowlynxRadii =
            if (extraExpressive) ExtraExpressive else Default
    }
}

val LocalFlowlynxRadii = staticCompositionLocalOf { FlowlynxRadii.Default }

fun flowlynxShapes(radii: FlowlynxRadii = FlowlynxRadii.Default): Shapes = Shapes(
    small = RoundedCornerShape(radii.pinChip),
    medium = RoundedCornerShape(radii.bubble),
    large = RoundedCornerShape(radii.card),
    extraLarge = RoundedCornerShape(radii.sheet),
)
