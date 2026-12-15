package com.flowlynx.browser.tabs

/**
 * Pure-JVM CAP-4 dock geometry and wash math.
 *
 * The dock indicator is a unit-width (1dp) compositor layer anchored at the
 * left origin of the workspace dock viewport. It moves with `translationX`
 * and stretches with `scaleX = pillWidth / baseWidth`. The tapped-pill color
 * wash expands from `scale = 0` to `2.8` while fading from `alpha = 0.22` to
 * `0`. Reduced motion skips the wash entirely and callers snap the indicator.
 */
object WorkspaceDockMotion {

    /** Unit base width of the indicator layer in dp. */
    const val INDICATOR_BASE_DP: Float = 1f

    /** Wash expansion span contract (fraction 0..1 -> scale 0..2.8). */
    const val WASH_MAX_SCALE: Float = 2.8f

    /** Wash starting alpha contract (fraction 0..1 -> alpha .22..0). */
    const val WASH_MAX_ALPHA: Float = 0.22f

    /** Visual wash duration in ms (skipped under reduced motion). */
    const val WASH_DURATION_MS: Int = 460

    data class IndicatorFrame(
        val translationX: Float,
        val scaleX: Float,
    ) {
        companion object {
            val Zero: IndicatorFrame = IndicatorFrame(0f, 0f)
        }
    }

    data class Wash(
        val scale: Float,
        val alpha: Float,
        val active: Boolean,
    ) {
        companion object {
            val None: Wash = Wash(scale = 0f, alpha = 0f, active = false)
        }
    }

    /** Non-finite and negative geometry/width inputs clamp to zero (base min 1). */
    fun indicatorFrame(
        translationXPx: Float,
        targetWidthPx: Float,
        baseWidthPx: Float,
    ): IndicatorFrame {
        val x = if (translationXPx.isFinite()) translationXPx else 0f
        val width = if (targetWidthPx.isFinite()) targetWidthPx.coerceAtLeast(0f) else 0f
        val base = if (baseWidthPx.isFinite() && baseWidthPx > 0f) baseWidthPx else 1f
        val scale = if (width <= 0f) 0f else {
            val raw = width / base
            if (raw.isFinite() && raw >= 0f) raw else 0f
        }
        return IndicatorFrame(translationX = x, scaleX = scale)
    }

    fun indicatorFrame(
        pillLeftPx: Float,
        pillWidthPx: Float,
        viewportLeftPx: Float,
        baseWidthPx: Float,
    ): IndicatorFrame = indicatorFrame(
        translationXPx = pillLeftPx - viewportLeftPx,
        targetWidthPx = pillWidthPx,
        baseWidthPx = baseWidthPx,
    )

    fun indicatorTranslationX(pillLeftPx: Float, viewportLeftPx: Float): Float {
        if (!pillLeftPx.isFinite() || !viewportLeftPx.isFinite()) return 0f
        val dx = pillLeftPx - viewportLeftPx
        return if (dx.isFinite()) dx else 0f
    }

    fun indicatorScaleX(targetWidthPx: Float, baseWidthPx: Float): Float =
        indicatorFrame(0f, targetWidthPx, baseWidthPx).scaleX

    /** Clamp wash fraction to 0..1; non-finite input starts at 0. */
    fun washProgress(fraction: Float): Float =
        if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0f

    fun washScale(fraction: Float): Float = washProgress(fraction) * WASH_MAX_SCALE

    fun washAlpha(fraction: Float): Float = WASH_MAX_ALPHA * (1f - washProgress(fraction))

    /** Complete wash frame; reduced motion returns an inactive/no-wash frame. */
    fun wash(fraction: Float, reducedMotion: Boolean = false): Wash {
        if (reducedMotion) return Wash.None
        val p = washProgress(fraction)
        return Wash(
            scale = p * WASH_MAX_SCALE,
            alpha = WASH_MAX_ALPHA * (1f - p),
            active = p < 1f,
        )
    }

    fun shouldPlayWash(reducedMotion: Boolean): Boolean = !reducedMotion
}

/**
 * Non-observable memory of the last dock indicator target so a workspace
 * transition (which recreates the animated overview content) can spring the
 * indicator from the previous pill frame instead of snapping from zero.
 */
class WorkspaceDockIndicatorMemory {
    var frame: WorkspaceDockMotion.IndicatorFrame? = null
}
