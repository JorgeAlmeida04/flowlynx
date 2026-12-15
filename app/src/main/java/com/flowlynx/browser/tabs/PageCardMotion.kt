package com.flowlynx.browser.tabs

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.withClip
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
    fun frame(page: Rect, card: Rect, progress: Float): Rect {
        val t = progress.coerceIn(0f, 1f)
        fun mix(a: Float, b: Float) = a + (b - a) * t
        return Rect(mix(page.left, card.left), mix(page.top, card.top),
            mix(page.right, card.right), mix(page.bottom, card.bottom))
    }

    fun imageRect(width: Int, height: Int, viewport: Rect): Rect {
        if (width <= 0 || height <= 0 || viewport.isEmpty) return Rect.Zero
        val scale = maxOf(viewport.width / width, viewport.height / height)
        val left = viewport.center.x - width * scale / 2f
        return Rect(left, viewport.top, left + width * scale, viewport.top + height * scale)
    }
}

/** Immutable RAM-only preview; no engine, storage or session ownership. */
@Composable
internal fun PageCardSnapshot(bitmap: Bitmap, frame: () -> Rect, modifier: Modifier = Modifier) {
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    Canvas(modifier.fillMaxSize().testTag("page-card-transition")) {
        val frame = frame()
        if (!bitmap.isRecycled && !frame.isEmpty) drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val dst = PageCardGeometry.imageRect(bitmap.width, bitmap.height, frame)
            native.withClip(frame.left, frame.top, frame.right, frame.bottom) {
                drawBitmap(bitmap, null, RectF(dst.left, dst.top, dst.right, dst.bottom), paint)
            }
        }
    }
}

/** Native first-frame bridge while the Compose window prepares its first layout. */
internal class PageSnapshotDrawable(
    private val bitmap: Bitmap,
    private val viewport: () -> Rect,
    private val color: Int,
) : android.graphics.drawable.Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    fun retarget(viewport: () -> Rect) = PageSnapshotDrawable(bitmap, viewport, color)
    override fun draw(canvas: android.graphics.Canvas) {
        canvas.drawColor(color)
        val frame = viewport()
        if (!bitmap.isRecycled && !frame.isEmpty) {
            val image = PageCardGeometry.imageRect(bitmap.width, bitmap.height, frame)
            canvas.withClip(frame.left, frame.top, frame.right, frame.bottom) {
                drawBitmap(bitmap, null, RectF(image.left, image.top, image.right, image.bottom), paint)
            }
        }
    }
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) = Unit
    @Deprecated("Native compatibility")
    override fun getOpacity(): Int = android.graphics.PixelFormat.OPAQUE
}
