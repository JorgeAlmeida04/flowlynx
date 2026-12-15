package com.flowlynx.browser.tabs

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.testTag

/** One coordinate space and one top-aligned crop for both ends of the transition. */
internal object PageCardGeometry {
    /** Inner tab-preview corner radius reached at progress 1. */
    const val PREVIEW_CORNER_RADIUS_DP = 20f
    /** Card identity/header fades in only after this progress. */
    const val HEADER_FADE_START = 0.35f
    /** Neighbor parting travel at the page end. */
    const val NEIGHBOR_PART_DP = 56f
    /** Slight vertical lift accompanying neighbor parting. */
    const val NEIGHBOR_LIFT_DP = 12f
    const val NEIGHBOR_MIN_SCALE = 0.9f

    fun clampProgress(progress: Float): Float =
        if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f

    fun frame(page: Rect, card: Rect, progress: Float): Rect {
        val t = clampProgress(progress)
        fun mix(a: Float, b: Float) = a + (b - a) * t
        return Rect(mix(page.left, card.left), mix(page.top, card.top),
            mix(page.right, card.right), mix(page.bottom, card.bottom))
    }

    /** Uniform cover-fit draw rectangle so page text never squashes. */
    fun imageRect(width: Int, height: Int, viewport: Rect): Rect {
        if (width <= 0 || height <= 0 || viewport.isEmpty) return Rect.Zero
        val scale = maxOf(viewport.width / width, viewport.height / height)
        val left = viewport.center.x - width * scale / 2f
        return Rect(left, viewport.top, left + width * scale, viewport.top + height * scale)
    }

    /** Animated rounded clip: 0dp at the page end, 20dp at the settled card. */
    fun cornerRadius(progress: Float, maxRadiusPx: Float): Float {
        if (!maxRadiusPx.isFinite()) return 0f
        return clampProgress(progress) * maxRadiusPx.coerceAtLeast(0f)
    }

    /** Corner radius in dp, clamped to [0, 20]. */
    fun cornerRadiusDp(progress: Float): Float =
        cornerRadius(progress, PREVIEW_CORNER_RADIUS_DP)

    /** Card header/identity alpha: hidden through 0.35, then fades to 1 at p=1. */
    fun headerAlpha(progress: Float): Float {
        val p = clampProgress(progress)
        if (p <= HEADER_FADE_START) return 0f
        return ((p - HEADER_FADE_START) / (1f - HEADER_FADE_START)).coerceIn(0f, 1f)
    }

    /** Neighbor cards scale 0.9 -> 1 as progress runs 0 -> 1. */
    fun neighborScale(progress: Float): Float =
        NEIGHBOR_MIN_SCALE + (1f - NEIGHBOR_MIN_SCALE) * clampProgress(progress)

    /** Neighbor parting translation: `(1-p) * direction * 56dp` (direction -1/0/+1). */
    fun neighborTranslationX(progress: Float, direction: Int, maxOffsetPx: Float): Float {
        if (!maxOffsetPx.isFinite()) return 0f
        val clampedDirection = direction.coerceIn(-1, 1)
        return (1f - clampProgress(progress)) * clampedDirection * maxOffsetPx.coerceAtLeast(0f)
    }

    /** Slight vertical lift paired with neighbor parting: `(1-p) * 12dp`. */
    fun neighborTranslationY(progress: Float, maxLiftPx: Float): Float {
        if (!maxLiftPx.isFinite()) return 0f
        return (1f - clampProgress(progress)) * maxLiftPx.coerceAtLeast(0f)
    }

    /** Neighbor opacity ramp so parted cards enter with the overview. */
    fun neighborAlpha(progress: Float): Float =
        (clampProgress(progress) * 1.4f).coerceIn(0f, 1f)
}

/** Immutable RAM-only preview; no engine, storage or session ownership. */
@Composable
internal fun PageCardSnapshot(
    bitmap: Bitmap,
    frame: () -> Rect,
    modifier: Modifier = Modifier,
    cornerRadius: () -> Float = { 0f },
) {
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val path = remember { Path() }
    Canvas(modifier.fillMaxSize().testTag("page-card-transition")) {
        val frame = frame()
        if (!bitmap.isRecycled && !frame.isEmpty) drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val dst = PageCardGeometry.imageRect(bitmap.width, bitmap.height, frame)
            val radius = cornerRadius().takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
            val maxRadius = minOf(frame.width, frame.height) / 2f
            val clamped = radius.coerceAtMost(maxRadius)
            val save = native.save()
            if (clamped > 0.01f) {
                path.reset()
                path.addRoundRect(
                    RectF(frame.left, frame.top, frame.right, frame.bottom),
                    clamped,
                    clamped,
                    Path.Direction.CW,
                )
                native.clipPath(path)
            } else {
                native.clipRect(frame.left, frame.top, frame.right, frame.bottom)
            }
            native.drawBitmap(bitmap, null, RectF(dst.left, dst.top, dst.right, dst.bottom), paint)
            native.restoreToCount(save)
        }
    }
}

/** Native first-frame bridge while the Compose window prepares its first layout. */
internal class PageSnapshotDrawable(
    private val bitmap: Bitmap,
    private val viewport: () -> Rect,
    private val color: Int,
    private val cornerRadius: () -> Float = { 0f },
) : android.graphics.drawable.Drawable() {
    constructor(
        bitmap: Bitmap,
        viewport: () -> Rect,
        color: Int,
        cornerRadiusPx: Float,
    ) : this(bitmap, viewport, color, { cornerRadiusPx })

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    fun retarget(viewport: () -> Rect) = PageSnapshotDrawable(bitmap, viewport, color, cornerRadius)
    override fun draw(canvas: android.graphics.Canvas) {
        canvas.drawColor(color)
        val frame = viewport()
        if (!bitmap.isRecycled && !frame.isEmpty) {
            val image = PageCardGeometry.imageRect(bitmap.width, bitmap.height, frame)
            val radius = cornerRadius().takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
            val clamped = radius.coerceAtMost(minOf(frame.width, frame.height) / 2f)
            val save = canvas.save()
            if (clamped > 0.01f) {
                path.reset()
                path.addRoundRect(
                    RectF(frame.left, frame.top, frame.right, frame.bottom),
                    clamped,
                    clamped,
                    Path.Direction.CW,
                )
                canvas.clipPath(path)
            } else {
                canvas.clipRect(frame.left, frame.top, frame.right, frame.bottom)
            }
            canvas.drawBitmap(bitmap, null, RectF(image.left, image.top, image.right, image.bottom), paint)
            canvas.restoreToCount(save)
        }
    }
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) = Unit
    @Deprecated("Native compatibility")
    override fun getOpacity(): Int = android.graphics.PixelFormat.OPAQUE
}
