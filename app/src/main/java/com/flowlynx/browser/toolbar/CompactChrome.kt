package com.flowlynx.browser.toolbar

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.tabs.OverviewMotion
import com.flowlynx.browser.tabs.rememberOverviewMotionEnabled
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Page coordinates are Gecko screen pixels. Downward travel hides chrome; optional upward travel reveals it. */
class CompactChromeState {
    var hidden by mutableStateOf(false)
        private set
    var autoMorphEnabled by mutableStateOf(AppPreferences.DEFAULT_AUTO_MORPH_BUBBLE)
    var scrollUpRevealEnabled by mutableStateOf(AppPreferences.DEFAULT_BUBBLE_SCROLL_UP_REVEAL)
    private var previousY: Int? = null
    private var downward = 0f
    private var upward = 0f

    fun resetScroll() {
        previousY = null
        downward = 0f
        upward = 0f
    }

    fun reveal() {
        hidden = false
        downward = 0f
        upward = 0f
    }

    fun scroll(y: Int, density: Float, protected: Boolean) {
        val delta = previousY?.let { y.toLong() - it.toLong() } ?: 0L
        previousY = y
        if (protected) {
            downward = 0f
            upward = 0f
            return
        }
        val safeDensity = density.coerceAtLeast(0.1f)
        if (delta < 0) {
            downward = 0f
            if (hidden && scrollUpRevealEnabled) {
                upward += (-delta).toFloat() / safeDensity
                if (upward >= SCROLL_UP_REVEAL_THRESHOLD_DP) {
                    reveal()
                }
            } else {
                upward = 0f
            }
            return
        }
        if (delta == 0L) return
        upward = 0f
        if (!autoMorphEnabled) {
            downward = 0f
            return
        }
        downward += delta.toFloat() / safeDensity
        if (downward >= 48f) hidden = true
    }

    /** Auto-morph after navigating from an empty/home surface when enabled and unprotected. */
    fun collapseForNavigation(protected: Boolean = false) {
        downward = 0f
        upward = 0f
        if (!autoMorphEnabled || protected) return
        hidden = true
    }

    /** Manual user collapse into the floating bubble (works even if auto-morph is disabled). */
    fun collapseManually(protected: Boolean = false): Boolean {
        downward = 0f
        upward = 0f
        if (protected) return false
        hidden = true
        return true
    }

    companion object {
        const val SCROLL_UP_REVEAL_THRESHOLD_DP = 36f
    }
}

/** Global geometry only. No tab/workspace identity belongs in handle preferences. */
object CompactHandle {
    fun height(value: Float): Float = AppPreferences.sanitizeHandleHeight(value)
    fun side(x: Float, width: Float): String =
        if (x < width / 2f) AppPreferences.SIDE_RAIL_LEFT else AppPreferences.SIDE_RAIL_RIGHT

    fun top(height: Float, available: Float): Float = height(height) * available.coerceAtLeast(0f)
}

data class BubblePosition(val xPx: Float, val yPx: Float)

data class MorphVector(
    val dxPx: Float,
    val dyPx: Float,
    val scaleX: Float,
    val scaleY: Float,
)

data class ExclusionRectPx(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
}

/**
 * Pure-JVM geometry & motion constants for CAP-2 adaptive navigation chrome:
 * Phone 62dp pill, Wide 72dp rail + horizontal omnibox popout, and 46dp visual
 * (48dp touch-target) dual-contrast bubble with optional static anchor mode.
 */
object BubbleGeometry {
    const val BUBBLE_SIZE_DP = 46f
    const val BUBBLE_TOUCH_TARGET_DP = 48f
    const val EDGE_INSET_DP = 12f
    const val PHONE_PILL_HEIGHT_DP = 62f
    const val PHONE_PILL_INSET_DP = 12f
    const val WIDE_RAIL_WIDTH_DP = 72f
    const val WIDE_RAIL_INSET_DP = 14f
    const val MAX_EXCLUSION_HEIGHT_DP = 200f
    const val BUBBLE_INITIAL_SCALE = 0.55f
    const val BUBBLE_DRAG_SCALE = 1.08f
    const val BUBBLE_IDLE_ALPHA = AppPreferences.DEFAULT_BUBBLE_ALPHA
    const val BUBBLE_MIN_ALPHA = AppPreferences.MIN_BUBBLE_ALPHA
    const val BUBBLE_DRAG_ALPHA = 0.94f
    const val BUBBLE_CONTAINER_ALPHA = 0.72f
    const val BUBBLE_MIN_CONTAINER_ALPHA = 0.16f
    const val BUBBLE_OUTER_HALO_MIN_ALPHA = 0.42f
    const val BUBBLE_OUTER_HALO_MAX_ALPHA = 0.58f
    const val BUBBLE_INNER_STROKE_MIN_ALPHA = 0.58f
    const val BUBBLE_INNER_STROKE_MAX_ALPHA = 0.86f
    const val BUBBLE_GLYPH_MIN_ALPHA = 0.72f
    const val BUBBLE_GLYPH_MAX_ALPHA = 0.98f
    const val SHORTS_TUCK_WIDTH_DP = 16f
    const val SHORTS_TUCK_HEIGHT_DP = 46f
    const val SHORTS_TUCK_ALPHA = 0.46f

    /**
     * Normalized slider progress `[0f, 1f]` across `[MIN_BUBBLE_ALPHA, MAX_BUBBLE_ALPHA]`.
     */
    private fun normalizedAlphaProgress(idleAlpha: Float): Float {
        val clamped = AppPreferences.sanitizeBubbleAlpha(idleAlpha)
        val span = (AppPreferences.MAX_BUBBLE_ALPHA - AppPreferences.MIN_BUBBLE_ALPHA).coerceAtLeast(0.01f)
        return ((clamped - AppPreferences.MIN_BUBBLE_ALPHA) / span).coerceIn(0f, 1f)
    }

    /**
     * Resolve container glass fill alpha decoupled from rim/glyph legibility:
     * - `MIN_BUBBLE_ALPHA` (20%) -> ultra-glassy `0.16f`
     * - `BUBBLE_IDLE_ALPHA` (62%) -> frosted `BUBBLE_CONTAINER_ALPHA` (`0.72f`)
     * - `MAX_BUBBLE_ALPHA` (100%) -> solid `1.0f`
     */
    fun resolvedBubbleContainerAlpha(idleAlpha: Float): Float {
        val clamped = AppPreferences.sanitizeBubbleAlpha(idleAlpha)
        return if (clamped >= BUBBLE_IDLE_ALPHA) {
            val t = ((clamped - BUBBLE_IDLE_ALPHA) / (1f - BUBBLE_IDLE_ALPHA)).coerceIn(0f, 1f)
            lerp(BUBBLE_CONTAINER_ALPHA, 1f, t)
        } else {
            val span = (BUBBLE_IDLE_ALPHA - BUBBLE_MIN_ALPHA).coerceAtLeast(0.01f)
            val t = ((clamped - BUBBLE_MIN_ALPHA) / span).coerceIn(0f, 1f)
            lerp(BUBBLE_MIN_CONTAINER_ALPHA, BUBBLE_CONTAINER_ALPHA, t)
        }
    }

    /**
     * Dark outer contrast hairline alpha (`Color.Black`) that keeps the bubble
     * crisp on pure `#FFFFFF` white pages even at minimum slider transparency.
     */
    fun resolvedBubbleOuterHaloAlpha(idleAlpha: Float): Float =
        lerp(BUBBLE_OUTER_HALO_MIN_ALPHA, BUBBLE_OUTER_HALO_MAX_ALPHA, normalizedAlphaProgress(idleAlpha))

    /**
     * Crisp light inner rim alpha (`Color.White`) that keeps the bubble
     * crisp on pure `#000000` black pages even at minimum slider transparency.
     */
    fun resolvedBubbleInnerStrokeAlpha(idleAlpha: Float): Float =
        lerp(BUBBLE_INNER_STROKE_MIN_ALPHA, BUBBLE_INNER_STROKE_MAX_ALPHA, normalizedAlphaProgress(idleAlpha))

    /**
     * Arrow and progress-ring alpha with a high readability floor so the icon
     * stays clearly visible when the glass fill is turned down.
     */
    fun resolvedBubbleGlyphAlpha(idleAlpha: Float): Float =
        lerp(BUBBLE_GLYPH_MIN_ALPHA, BUBBLE_GLYPH_MAX_ALPHA, normalizedAlphaProgress(idleAlpha))

    /** Default anchor side when Anchor mode is enabled (factory default edge). */
    fun anchoredHandleSide(wide: Boolean, railRight: Boolean): String =
        if (wide) bubbleSideForWideDock(railRight) else AppPreferences.DEFAULT_HANDLE_SIDE

    /** Factory-default static position used when Anchor mode is ON (ignores prior drags). */
    fun anchoredRestingPosition(
        wide: Boolean,
        railRight: Boolean,
        bubbleSizePx: Float,
        paneWidthPx: Float,
        paneHeightPx: Float,
        insetPx: Float,
    ): BubblePosition = restingPosition(
        handleSide = anchoredHandleSide(wide = wide, railRight = railRight),
        handleHeight = AppPreferences.DEFAULT_HANDLE_HEIGHT,
        bubbleSizePx = bubbleSizePx,
        paneWidthPx = paneWidthPx,
        paneHeightPx = paneHeightPx,
        insetPx = insetPx,
    )

    /**
     * Detect vertical short-form video pages (YouTube Shorts, Reels, TikTok)
     * where the right-edge action stack collides with a full-sized 56dp bubble.
     */
    fun isVerticalShortVideoUrl(rawUrl: String?): Boolean {
        val url = rawUrl?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return false
        return url.contains("youtube.com/shorts/") ||
            url.contains("youtu.be/shorts/") ||
            url.contains("instagram.com/reels/") ||
            url.contains("instagram.com/reel/") ||
            url.contains("tiktok.com/")
    }
    const val OMNIBOX_POPOUT_MAX_WIDTH_DP = 350f
    const val OMNIBOX_POPOUT_MAX_WIDTH_FRACTION = 0.74f
    const val SPATIAL_SPRING_DAMPING = 0.78f

    /**
     * Inward arrow rotation (base arrow icon points UP = 0°):
     * - Phone: 0° when bubble is in lower portion (y > 38% of pane height), 180° near top.
     * - Wide: -90° when bubble center is on right half (inward left), +90° when on left half.
     */
    fun arrowRotationDegrees(
        wide: Boolean,
        bubbleXPx: Float,
        bubbleYPx: Float,
        bubbleSizePx: Float,
        paneWidthPx: Float,
        paneHeightPx: Float,
    ): Float {
        val safeW = paneWidthPx.coerceAtLeast(1f)
        val safeH = paneHeightPx.coerceAtLeast(1f)
        return if (!wide) {
            if (bubbleYPx > safeH * 0.38f) 0f else 180f
        } else {
            if (bubbleXPx + bubbleSizePx / 2f >= safeW / 2f) -90f else 90f
        }
    }

    /** Clamp bubble top-left inside safe pane honoring [insetPx] on all edges. */
    fun clampPosition(
        xPx: Float,
        yPx: Float,
        bubbleSizePx: Float,
        paneWidthPx: Float,
        paneHeightPx: Float,
        insetPx: Float,
    ): BubblePosition {
        val safeInsetX = insetPx.coerceAtLeast(0f)
            .coerceAtMost(((paneWidthPx - bubbleSizePx) / 2f).coerceAtLeast(0f))
        val safeInsetY = insetPx.coerceAtLeast(0f)
            .coerceAtMost(((paneHeightPx - bubbleSizePx) / 2f).coerceAtLeast(0f))
        val maxX = (paneWidthPx - bubbleSizePx - safeInsetX).coerceAtLeast(safeInsetX)
        val maxY = (paneHeightPx - bubbleSizePx - safeInsetY).coerceAtLeast(safeInsetY)
        return BubblePosition(
            xPx = if (xPx.isFinite()) xPx.coerceIn(safeInsetX, maxX) else safeInsetX,
            yPx = if (yPx.isFinite()) yPx.coerceIn(safeInsetY, maxY) else safeInsetY,
        )
    }

    /** Resting bubble coordinates derived from persisted side + vertical fraction. */
    fun restingPosition(
        handleSide: String,
        handleHeight: Float,
        bubbleSizePx: Float,
        paneWidthPx: Float,
        paneHeightPx: Float,
        insetPx: Float,
    ): BubblePosition {
        val safeInsetX = insetPx.coerceAtLeast(0f)
            .coerceAtMost(((paneWidthPx - bubbleSizePx) / 2f).coerceAtLeast(0f))
        val safeInsetY = insetPx.coerceAtLeast(0f)
            .coerceAtMost(((paneHeightPx - bubbleSizePx) / 2f).coerceAtLeast(0f))
        val maxX = (paneWidthPx - bubbleSizePx - safeInsetX).coerceAtLeast(safeInsetX)
        val maxY = (paneHeightPx - bubbleSizePx - safeInsetY).coerceAtLeast(safeInsetY)
        val x = if (handleSide == AppPreferences.SIDE_RAIL_LEFT) safeInsetX else maxX
        val y = safeInsetY + CompactHandle.height(handleHeight) * (maxY - safeInsetY).coerceAtLeast(0f)
        return clampPosition(x, y, bubbleSizePx, paneWidthPx, paneHeightPx, insetPx)
    }

    /**
     * Resolve drag-release position: always clamped inside safe pane with [insetPx];
     * snaps X to nearest left/right inset when [magneticSnap] is true, keeps X when false.
     */
    fun resolveReleasePosition(
        xPx: Float,
        yPx: Float,
        bubbleSizePx: Float,
        paneWidthPx: Float,
        paneHeightPx: Float,
        insetPx: Float,
        magneticSnap: Boolean,
    ): BubblePosition {
        val clamped = clampPosition(xPx, yPx, bubbleSizePx, paneWidthPx, paneHeightPx, insetPx)
        if (!magneticSnap) return clamped
        val safeInsetX = insetPx.coerceAtLeast(0f)
            .coerceAtMost(((paneWidthPx - bubbleSizePx) / 2f).coerceAtLeast(0f))
        val maxX = (paneWidthPx - bubbleSizePx - safeInsetX).coerceAtLeast(safeInsetX)
        val centerX = clamped.xPx + bubbleSizePx / 2f
        val snappedX = if (centerX < paneWidthPx / 2f) safeInsetX else maxX
        return BubblePosition(snappedX, clamped.yPx)
    }

    /** Normalized [0f, 1f] vertical travel fraction for persisting bubble Y. */
    fun heightFraction(
        yPx: Float,
        bubbleSizePx: Float,
        paneHeightPx: Float,
        insetPx: Float,
    ): Float {
        val safeInsetY = insetPx.coerceAtLeast(0f)
            .coerceAtMost(((paneHeightPx - bubbleSizePx) / 2f).coerceAtLeast(0f))
        val travel = paneHeightPx - bubbleSizePx - safeInsetY * 2f
        if (travel <= 0f) return 0f
        return CompactHandle.height((yPx - safeInsetY) / travel)
    }

    /**
     * Exact compositor morph vector from bar center toward bubble center, plus target
     * scale (`bubbleSize / barW`, `bubbleSize / barH`).
     */
    fun morphVector(
        barLeftPx: Float,
        barTopPx: Float,
        barWidthPx: Float,
        barHeightPx: Float,
        bubbleXPx: Float,
        bubbleYPx: Float,
        bubbleSizePx: Float,
    ): MorphVector {
        val safeBarW = barWidthPx.coerceAtLeast(1f)
        val safeBarH = barHeightPx.coerceAtLeast(1f)
        val barCenterX = barLeftPx + safeBarW / 2f
        val barCenterY = barTopPx + safeBarH / 2f
        val bubbleCenterX = bubbleXPx + bubbleSizePx / 2f
        val bubbleCenterY = bubbleYPx + bubbleSizePx / 2f
        return MorphVector(
            dxPx = bubbleCenterX - barCenterX,
            dyPx = bubbleCenterY - barCenterY,
            scaleX = (bubbleSizePx / safeBarW).coerceIn(0.05f, 1f),
            scaleY = (bubbleSizePx / safeBarH).coerceIn(0.05f, 1f),
        )
    }

    /**
     * System gesture exclusion rect bounded strictly to the visible bubble and
     * capped at Android's 200dp vertical exclusion budget.
     */
    fun exclusionRectPx(
        bubbleXPx: Float,
        bubbleYPx: Float,
        bubbleSizePx: Float,
        density: Float,
    ): ExclusionRectPx {
        val maxHeightPx = (MAX_EXCLUSION_HEIGHT_DP * density.coerceAtLeast(0.1f))
            .roundToInt()
            .coerceAtLeast(1)
        val sizePx = bubbleSizePx.roundToInt().coerceAtLeast(1)
        val cappedHeight = sizePx.coerceAtMost(maxHeightPx)
        val left = bubbleXPx.roundToInt().coerceAtLeast(0)
        val top = bubbleYPx.roundToInt().coerceAtLeast(0)
        return ExclusionRectPx(
            left = left,
            top = top,
            right = left + sizePx,
            bottom = top + cappedHeight,
        )
    }

    /** Horizontal omnibox popout width: <= 350dp and <= 74% of available pane width. */
    fun omniboxPopoutWidthDp(paneWidthDp: Float): Float {
        val maxByFraction = (paneWidthDp * OMNIBOX_POPOUT_MAX_WIDTH_FRACTION).coerceAtLeast(0f)
        return minOf(OMNIBOX_POPOUT_MAX_WIDTH_DP, maxByFraction)
    }

    /** Side that a wide rail should dock to when expanding from a bubble at [bubbleXPx]. */
    fun railSideForBubble(bubbleXPx: Float, bubbleSizePx: Float, paneWidthPx: Float): String =
        CompactHandle.side(bubbleXPx + bubbleSizePx / 2f, paneWidthPx.coerceAtLeast(1f))

    /**
     * Resolve the bubble edge when collapsing a wide-screen Navigation Rail or
     * Zen Sidebar so controls always collapse toward their own docked edge
     * instead of teleporting across the viewport to a stale default edge.
     */
    fun bubbleSideForWideDock(railRight: Boolean): String =
        if (railRight) AppPreferences.SIDE_RAIL_RIGHT else AppPreferences.SIDE_RAIL_LEFT
}

data class ChromeFold(val left: Int, val top: Int, val right: Int, val bottom: Int, val vertical: Boolean)
data class ChromePane(val left: Int, val top: Int, val right: Int, val bottom: Int)
internal data class OverlayGeometry(val paneLeft: Int = 0, val fullWidth: Int = 0)
internal val LocalOverlayGeometry = compositionLocalOf { OverlayGeometry() }

/** Window-local geometry, independent of browsing/session state and handle preference. */
fun chromeSafePane(
    width: Int,
    height: Int,
    folds: List<ChromeFold>,
    preferRight: Boolean,
    minTargetPx: Int = 48,
    fitsControls: (Int, Int) -> Boolean = { w, h -> w >= minTargetPx && h >= minTargetPx * 2 },
): ChromePane {
    var pane = ChromePane(0, 0, width.coerceAtLeast(0), height.coerceAtLeast(0))
    for (fold in folds) {
        val (left, top, right, bottom) = pane
        val candidates = when {
            fold.vertical && fold.left < right && fold.right > left && fold.bottom > top && fold.top < bottom -> {
                val a = ChromePane(left, top, fold.left.coerceIn(left, right), bottom)
                val b = ChromePane(fold.right.coerceIn(left, right), top, right, bottom)
                if (preferRight) listOf(b, a) else listOf(a, b)
            }
            !fold.vertical && fold.top < bottom && fold.bottom > top && fold.right > left && fold.left < right ->
                listOf(
                    ChromePane(left, fold.bottom.coerceIn(top, bottom), right, bottom),
                    ChromePane(left, top, right, fold.top.coerceIn(top, bottom)),
                )
            else -> emptyList()
        }
        // Measure the complete current group at each candidate's usable width.
        // If neither fits, the largest pane hosts the same scrollable group.
        if (candidates.isNotEmpty()) pane = candidates.firstOrNull {
            fitsControls(it.right - it.left, it.bottom - it.top)
        } ?: candidates.maxBy { (it.right - it.left).toLong() * (it.bottom - it.top) }
    }
    return pane
}

/** Insets and separating/occluding folds constrain controls without resizing the page. */
@Composable
fun SafeChromeOverlay(
    preferRight: Boolean,
    avoidIme: Boolean = true,
    fitsControls: ((Int, Int) -> Boolean)? = null,
    content: @Composable BoxWithConstraintsScope.() -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) {
        var current = context
        while (current is android.content.ContextWrapper && current !is android.app.Activity) current = current.baseContext
        current as? android.app.Activity
    }
    var folds by remember { mutableStateOf(emptyList<ChromeFold>()) }
    LaunchedEffect(activity) {
        if (activity != null) {
            // Yield past Frame 0 so Jetpack WindowManager sidecar binding never stalls cold start.
            androidx.compose.runtime.withFrameNanos { }
            androidx.window.layout.WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).collect { info ->
                folds = info.displayFeatures.filterIsInstance<androidx.window.layout.FoldingFeature>()
                    .filter { it.isSeparating || it.occlusionType == androidx.window.layout.FoldingFeature.OcclusionType.FULL }
                    .map {
                        ChromeFold(
                            it.bounds.left,
                            it.bounds.top,
                            it.bounds.right,
                            it.bounds.bottom,
                            it.orientation == androidx.window.layout.FoldingFeature.Orientation.VERTICAL,
                        )
                    }
            }
        }
    }
    var origin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val density = LocalDensity.current
    val safeInsets = if (avoidIme) WindowInsets.safeDrawing.union(WindowInsets.ime)
    else WindowInsets.systemBars.union(WindowInsets.displayCutout)
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(safeInsets)
            .onGloballyPositioned { origin = it.positionInWindow() },
    ) {
        val localFolds = folds.map {
            ChromeFold(
                it.left - origin.x.toInt(),
                it.top - origin.y.toInt(),
                it.right - origin.x.toInt(),
                it.bottom - origin.y.toInt(),
                it.vertical,
            )
        }
        val pane = chromeSafePane(
            constraints.maxWidth,
            constraints.maxHeight,
            localFolds,
            preferRight,
            with(density) { 48.dp.roundToPx() },
            fitsControls ?: { w, h ->
                w >= with(density) { 48.dp.roundToPx() } && h >= with(density) { 96.dp.roundToPx() }
            },
        )
        CompositionLocalProvider(LocalOverlayGeometry provides OverlayGeometry(pane.left, constraints.maxWidth)) {
            BoxWithConstraints(
                Modifier
                    .align(AbsoluteAlignment.TopLeft)
                    .absoluteOffset { IntOffset(pane.left, pane.top) }
                    .size(
                        with(density) { (pane.right - pane.left).toDp() },
                        with(density) { (pane.bottom - pane.top).toDp() },
                    ),
                content = content,
            )
        }
    }
}

/**
 * Bidirectional (left or right) fast swipe-to-dismiss logic for Snackbar hosts.
 * Works directly on `SafeUndoHost`'s `FrameLayout` without requiring `CoordinatorLayout`.
 */
object SnackbarSwipeDismiss {
    const val MIN_DISMISS_DISTANCE_DP = 72f
    const val MIN_DISMISS_WIDTH_FRACTION = 0.25f
    const val MIN_FLING_VELOCITY_DP_PER_SEC = 600f
    const val MIN_FLING_DISTANCE_DP = 24f

    private val dismissCallbacks = java.util.WeakHashMap<android.view.View, () -> Unit>()
    private val immediateSwipeCallbacks = java.util.WeakHashMap<android.view.View, () -> Unit>()

    fun bind(
        bar: com.google.android.material.snackbar.Snackbar,
        onSwipedDismiss: (() -> Unit)? = null,
    ) {
        if (onSwipedDismiss != null) {
            immediateSwipeCallbacks[bar.view] = onSwipedDismiss
        }
        dismissCallbacks[bar.view] = {
            bar.view.visibility = android.view.View.GONE
            bar.dismiss()
        }
    }

    fun bindView(
        view: android.view.View,
        onSwipedDismiss: () -> Unit,
    ) {
        immediateSwipeCallbacks[view] = onSwipedDismiss
        dismissCallbacks[view] = {
            view.visibility = android.view.View.GONE
            (view.parent as? android.view.ViewGroup)?.removeView(view)
        }
    }

    internal fun immediateSwipeActionFor(view: android.view.View): (() -> Unit)? =
        immediateSwipeCallbacks[view]

    internal fun dismissActionFor(view: android.view.View): (() -> Unit)? = dismissCallbacks[view]

    /** Pure-JVM bidirectional dismiss decision for fast left/right flicks or drags. */
    fun shouldDismiss(
        dxPx: Float,
        widthPx: Float,
        velocityPxPerSec: Float,
        density: Float,
    ): Boolean {
        val safeDensity = density.coerceAtLeast(0.1f)
        val absDx = kotlin.math.abs(dxPx)
        val distanceThreshold = if (widthPx > 0f) {
            minOf(widthPx * MIN_DISMISS_WIDTH_FRACTION, MIN_DISMISS_DISTANCE_DP * safeDensity)
        } else {
            MIN_DISMISS_DISTANCE_DP * safeDensity
        }
        if (absDx >= distanceThreshold) return true
        val sameDirection = (dxPx > 0f && velocityPxPerSec > 0f) || (dxPx < 0f && velocityPxPerSec < 0f)
        val absVelocity = kotlin.math.abs(velocityPxPerSec)
        return sameDirection &&
            absDx >= MIN_FLING_DISTANCE_DP * safeDensity &&
            absVelocity >= MIN_FLING_VELOCITY_DP_PER_SEC * safeDensity
    }
}

/**
 * Direct, zero-lag Undo banner hosted inside [SwipeDismissUndoHostLayout] without
 * Material's `SnackbarManager` queue or hidden exit animations blocking taps underneath.
 * Preserves `snackbar_text`, `snackbar_action`, and `undo_countdown_bar` IDs/tags.
 */
internal object UndoToastBanner {
    data class Handle(
        val view: android.view.View,
        val countdownAnimator: android.animation.ObjectAnimator?,
    )

    fun show(
        host: android.widget.FrameLayout,
        message: String,
        actionLabel: String,
        contentDescription: String,
        containerColor: Int,
        borderColor: Int,
        textColor: Int,
        actionContainerColor: Int,
        actionTextColor: Int,
        remainingFraction: Float,
        remainingMs: Long,
        onAction: () -> Unit,
        onSwipedDismiss: () -> Unit,
    ): Handle {
        val context = host.context
        val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        val banner = android.widget.FrameLayout(context).apply {
            this.contentDescription = contentDescription
            isClickable = true
            isFocusable = false
            elevation = 8f * density
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = 22f * density
                setColor(containerColor)
                setStroke((1f * density).toInt().coerceAtLeast(1), borderColor)
            }
            clipToOutline = true
        }
        val row = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            val padStart = (16f * density).toInt()
            val padEnd = (10f * density).toInt()
            val padV = (10f * density).toInt()
            setPadding(padStart, padV, padEnd, padV)
        }
        val textView = android.widget.TextView(context).apply {
            id = com.google.android.material.R.id.snackbar_text
            text = message
            setTextColor(textColor)
            textSize = 14f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val actionButton = android.widget.Button(context, null, 0).apply {
            id = com.google.android.material.R.id.snackbar_action
            text = actionLabel
            isAllCaps = true
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(actionTextColor)
            minWidth = 0
            minimumWidth = 0
            minHeight = (36f * density).toInt()
            minimumHeight = (36f * density).toInt()
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = 999f * density
                setColor(actionContainerColor)
            }
            val padH = (14f * density).toInt()
            val padV = (6f * density).toInt()
            setPadding(padH, padV, padH, padV)
            setOnClickListener { onAction() }
        }
        row.addView(
            textView,
            android.widget.LinearLayout.LayoutParams(
                0,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                1f,
            ).apply {
                marginEnd = (12f * density).toInt()
            },
        )
        row.addView(
            actionButton,
            android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        banner.addView(
            row,
            android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val barHeightPx = (3f * density).toInt().coerceAtLeast(1)
        val countdownView = android.view.View(context).apply {
            tag = "undo_countdown_bar"
            setBackgroundColor(actionContainerColor)
            pivotX = 0f
            scaleX = remainingFraction.coerceIn(0f, 1f)
            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        banner.addView(
            countdownView,
            android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                barHeightPx,
                android.view.Gravity.BOTTOM,
            ),
        )
        countdownView.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            v.pivotX = if (v.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL) v.width.toFloat() else 0f
        }
        // Exclude banner bounds from Android edge back gesture so swiping left
        // from near the UNDO button dismisses the toast instead of triggering Back.
        banner.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            if (v.width > 0 && v.height > 0) {
                androidx.core.view.ViewCompat.setSystemGestureExclusionRects(
                    v,
                    listOf(android.graphics.Rect(0, 0, v.width, v.height)),
                )
            }
        }
        val animator = if (com.flowlynx.browser.tabs.OverviewMotion.enabled(context) && remainingMs > 0L) {
            countdownView.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
            android.animation.ObjectAnimator.ofFloat(
                countdownView,
                android.view.View.SCALE_X,
                remainingFraction.coerceIn(0f, 1f),
                0f,
            ).apply {
                duration = remainingMs
                interpolator = android.view.animation.LinearInterpolator()
                start()
            }
        } else {
            null
        }

        SnackbarSwipeDismiss.bindView(banner, onSwipedDismiss)
        val lp = android.widget.FrameLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL,
        ).apply {
            val marginH = (12f * density).toInt()
            marginStart = marginH
            marginEnd = marginH
            bottomMargin = (8f * density).toInt()
        }
        host.addView(banner, lp)
        if (com.flowlynx.browser.tabs.OverviewMotion.enabled(context)) {
            banner.alpha = 0f
            banner.translationY = 14f * density
            banner.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(120L)
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .start()
        }
        return Handle(banner, animator)
    }

    fun dismissImmediate(view: android.view.View?) {
        val target = view ?: return
        target.animate().cancel()
        target.findViewById<android.view.View>(com.google.android.material.R.id.snackbar_action)?.isEnabled = false
        target.visibility = android.view.View.GONE
        (target.parent as? android.view.ViewGroup)?.removeView(target)
    }
}

internal class SwipeDismissUndoHostLayout(context: android.content.Context) : android.widget.FrameLayout(context) {
    private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val density = context.resources.displayMetrics.density
    private val dismissingViews = java.util.Collections.newSetFromMap(java.util.WeakHashMap<android.view.View, Boolean>())
    private var activeChild: android.view.View? = null
    private var downRawX = 0f
    private var downRawY = 0f
    private var dragging = false
    private var velocityTracker: android.view.VelocityTracker? = null

    private fun findVisibleChildAt(localX: Float, localY: Float): android.view.View? {
        for (i in childCount - 1 downTo 0) {
            val child = getChildAt(i)
            if (child in dismissingViews) continue
            if (!child.isShown || child.alpha <= 0.01f || child.width <= 0 || child.height <= 0) continue
            val left = child.left + child.translationX
            val top = child.top + child.translationY
            val right = left + child.width
            val bottom = top + child.height
            if (localX >= left && localX <= right && localY >= top && localY <= bottom) {
                return child
            }
        }
        return null
    }

    private fun resetTracking() {
        dragging = false
        activeChild = null
        velocityTracker?.recycle()
        velocityTracker = null
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            val hit = findVisibleChildAt(ev.x, ev.y)
            if (hit == null) {
                resetTracking()
                return false
            }
            // Immediately claim parent disallow-intercept so Compose AndroidView
            // PointerInteropFilter does not let underlying LazyRow/cards steal drags.
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onInterceptTouchEvent(ev: android.view.MotionEvent): Boolean {
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                resetTracking()
                val hit = findVisibleChildAt(ev.x, ev.y) ?: return false
                activeChild = hit
                downRawX = ev.rawX
                downRawY = ev.rawY
                velocityTracker = android.view.VelocityTracker.obtain().apply { addMovement(ev) }
                parent?.requestDisallowInterceptTouchEvent(true)
                return false
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                val child = activeChild ?: return false
                if (child in dismissingViews || !child.isShown) {
                    resetTracking()
                    return false
                }
                velocityTracker?.addMovement(ev)
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (!dragging && kotlin.math.abs(dx) > touchSlop && kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    child.animate().cancel()
                    child.translationX = dx
                    val fadeSpan = (child.width.toFloat().takeIf { it > 0f } ?: (280f * density)) * 0.85f
                    child.alpha = (1f - kotlin.math.abs(dx) / fadeSpan).coerceIn(0.15f, 1f)
                    return true
                }
                return dragging
            }
            android.view.MotionEvent.ACTION_UP,
            android.view.MotionEvent.ACTION_CANCEL,
            -> {
                if (!dragging) resetTracking()
                return false
            }
        }
        return false
    }

    override fun onTouchEvent(ev: android.view.MotionEvent): Boolean {
        val child = activeChild ?: return super.onTouchEvent(ev)
        if (child in dismissingViews || !child.isShown) {
            resetTracking()
            return false
        }
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                return true
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(ev)
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (!dragging) {
                    if (kotlin.math.abs(dx) > touchSlop && kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                        dragging = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                    } else {
                        return true
                    }
                }
                child.animate().cancel()
                child.translationX = dx
                val fadeSpan = (child.width.toFloat().takeIf { it > 0f } ?: (280f * density)) * 0.85f
                child.alpha = (1f - kotlin.math.abs(dx) / fadeSpan).coerceIn(0.15f, 1f)
                return true
            }
            android.view.MotionEvent.ACTION_UP,
            android.view.MotionEvent.ACTION_CANCEL,
            -> {
                if (!dragging) {
                    resetTracking()
                    return true
                }
                velocityTracker?.addMovement(ev)
                val dx = ev.rawX - downRawX
                velocityTracker?.computeCurrentVelocity(1000)
                val vx = velocityTracker?.xVelocity ?: 0f
                val cancelled = ev.actionMasked == android.view.MotionEvent.ACTION_CANCEL
                val commitDismiss = !cancelled && SnackbarSwipeDismiss.shouldDismiss(
                    dxPx = dx,
                    widthPx = child.width.toFloat(),
                    velocityPxPerSec = vx,
                    density = density,
                )
                resetTracking()
                if (commitDismiss) {
                    // Release touches underneath IMMEDIATELY (0ms lag) before exit animation runs.
                    dismissingViews.add(child)
                    child.isClickable = false
                    child.isFocusable = false
                    child.findViewById<android.view.View>(com.google.android.material.R.id.snackbar_action)?.isEnabled = false
                    SnackbarSwipeDismiss.immediateSwipeActionFor(child)?.invoke()
                    val dismiss = SnackbarSwipeDismiss.dismissActionFor(child)
                    if (!OverviewMotion.enabled(context)) {
                        if (dismiss != null) dismiss() else {
                            child.visibility = android.view.View.GONE
                            removeView(child)
                        }
                    } else {
                        val exitDistance = (child.width.toFloat().takeIf { it > 0f } ?: (320f * density)) + 24f * density
                        val targetX = if (dx >= 0f) exitDistance else -exitDistance
                        child.animate()
                            .translationX(targetX)
                            .alpha(0f)
                            .setDuration(110L)
                            .setInterpolator(android.view.animation.AccelerateInterpolator())
                            .withEndAction {
                                if (dismiss != null) dismiss() else {
                                    child.visibility = android.view.View.GONE
                                    removeView(child)
                                }
                            }
                            .start()
                    }
                } else {
                    if (!OverviewMotion.enabled(context)) {
                        child.translationX = 0f
                        child.alpha = 1f
                    } else {
                        child.animate()
                            .translationX(0f)
                            .alpha(1f)
                            .setDuration(150L)
                            .setInterpolator(android.view.animation.DecelerateInterpolator())
                            .start()
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(ev)
    }
}

/** Snackbar must stop its parent search at this already inset/fold-safe host. */
@Composable
fun SafeUndoHost(
    bottomClearance: androidx.compose.ui.unit.Dp = 0.dp,
    onHost: (android.widget.FrameLayout) -> Unit,
) {
    AndroidView(
        factory = { context ->
            SwipeDismissUndoHostLayout(context).apply {
                id = android.R.id.content
                isSaveEnabled = false
                onHost(this)
            }
        },
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = bottomClearance),
    )
}

/**
 * Pure-Compose adaptive chrome host inside [SafeChromeOverlay].
 * Hiding, revealing, morphing, and dragging animate strictly via GPU compositor
 * `graphicsLayer` transforms and never resize `GeckoView`.
 */
@Composable
fun CompactChrome(
    state: CompactChromeState,
    wide: Boolean,
    editing: Boolean,
    railRight: Boolean,
    handleSide: String,
    handleHeight: Float,
    bubbleAnchored: Boolean = AppPreferences.DEFAULT_BUBBLE_ANCHORED,
    magneticSnap: Boolean = true,
    bubbleIdleAlpha: Float = BubbleGeometry.BUBBLE_IDLE_ALPHA,
    handlePositionRevision: Int = 0,
    onHandlePosition: (String, Float) -> Unit,
    onRailSideChanged: (String) -> Unit = {},
    onBubbleExpanded: () -> Boolean = { false },
    onGestureActive: (Boolean) -> Unit,
    recoveryVisible: Boolean = false,
    emptyVisible: Boolean = false,
    fullscreenSuppressed: Boolean = false,
    pageLoading: Boolean = false,
    pageLoadProgress: Int = 0,
    currentUrl: String = "",
    recoveryCard: (@Composable () -> Unit)? = null,
    barContent: @Composable BoxWithConstraintsScope.(
        barModifier: Modifier,
        interactive: Boolean,
    ) -> Unit,
) {
    if (fullscreenSuppressed) return
    val density = LocalDensity.current
    val motionEnabled = rememberOverviewMotionEnabled()
    val hidden = state.hidden && !editing && !recoveryVisible && !emptyVisible
    val fitsControls: (Int, Int) -> Boolean = remember(wide, editing, hidden, density) {
        val d = density.density
        val minWdp: Float
        val minHdp: Float
        when {
            hidden -> {
                minWdp = BubbleGeometry.BUBBLE_SIZE_DP + BubbleGeometry.EDGE_INSET_DP * 2f
                minHdp = minWdp
            }
            wide && editing -> {
                minWdp = BubbleGeometry.WIDE_RAIL_WIDTH_DP + BubbleGeometry.WIDE_RAIL_INSET_DP + 10f + 12f + 160f
                minHdp = 80f
            }
            wide -> {
                minWdp = BubbleGeometry.WIDE_RAIL_WIDTH_DP + BubbleGeometry.WIDE_RAIL_INSET_DP * 2f
                minHdp = 340f
            }
            else -> {
                minWdp = 240f
                minHdp = BubbleGeometry.PHONE_PILL_HEIGHT_DP + BubbleGeometry.PHONE_PILL_INSET_DP * 2f
            }
        }
        val minW = (minWdp * d).roundToInt()
        val minH = (minHdp * d).roundToInt()
        val fits: (Int, Int) -> Boolean = { widthPx, heightPx -> widthPx >= minW && heightPx >= minH }
        fits
    }

    val effectiveHandleSide = if (bubbleAnchored) {
        BubbleGeometry.anchoredHandleSide(wide = wide, railRight = railRight)
    } else {
        handleSide
    }

    SafeChromeOverlay(
        preferRight = if (hidden) effectiveHandleSide == AppPreferences.SIDE_RAIL_RIGHT else railRight,
        fitsControls = fitsControls,
    ) {
        val geometry = LocalOverlayGeometry.current
        val scope = rememberCoroutineScope()
        val bubbleSizePx = with(density) { BubbleGeometry.BUBBLE_SIZE_DP.dp.toPx() }
        val edgeInsetPx = with(density) { BubbleGeometry.EDGE_INSET_DP.dp.toPx() }
        val paneWidthPx = with(density) { maxWidth.toPx() }
        val paneHeightPx = with(density) { maxHeight.toPx() }

        val spatialSpring = remember { OverviewMotion.snappySpring() }
        val animatedMorphState = animateFloatAsState(
            targetValue = if (hidden) 1f else 0f,
            animationSpec = spatialSpring,
            label = "compact-chrome-morph",
        )
        fun currentMorphProgress(): Float =
            if (motionEnabled) animatedMorphState.value else if (hidden) 1f else 0f

        var freeBubbleXPx by remember { mutableStateOf<Float?>(null) }
        var lastLocalPersistedSide by remember { mutableStateOf(handleSide) }
        var previousMagneticSnap by remember { mutableStateOf(magneticSnap) }
        var previousWide by remember { mutableStateOf(wide) }
        var previousHandleRevision by remember { mutableIntStateOf(handlePositionRevision) }
        val paneIsFullWidth = geometry.paneLeft == 0 &&
            kotlin.math.abs(paneWidthPx - geometry.fullWidth.toFloat()) < 1f
        LaunchedEffect(handleSide, magneticSnap, wide, handlePositionRevision) {
            val sideChanged = handleSide != lastLocalPersistedSide
            val snapToggledOn = magneticSnap && !previousMagneticSnap
            val layoutChanged = wide != previousWide
            val revisionChanged = handlePositionRevision != previousHandleRevision
            previousMagneticSnap = magneticSnap
            previousWide = wide
            previousHandleRevision = handlePositionRevision
            if (sideChanged || snapToggledOn || layoutChanged || revisionChanged) {
                freeBubbleXPx = null
                lastLocalPersistedSide = handleSide
            }
        }

        val resting = remember(
            bubbleAnchored,
            wide,
            railRight,
            handleSide,
            handleHeight,
            freeBubbleXPx,
            magneticSnap,
            bubbleSizePx,
            paneWidthPx,
            paneHeightPx,
            edgeInsetPx,
        ) {
            if (bubbleAnchored) {
                BubbleGeometry.anchoredRestingPosition(
                    wide = wide,
                    railRight = railRight,
                    bubbleSizePx = bubbleSizePx,
                    paneWidthPx = paneWidthPx,
                    paneHeightPx = paneHeightPx,
                    insetPx = edgeInsetPx,
                )
            } else {
                val base = BubbleGeometry.restingPosition(
                    handleSide = handleSide,
                    handleHeight = handleHeight,
                    bubbleSizePx = bubbleSizePx,
                    paneWidthPx = paneWidthPx,
                    paneHeightPx = paneHeightPx,
                    insetPx = edgeInsetPx,
                )
                val freeX = freeBubbleXPx
                if (freeX != null) {
                    BubbleGeometry.clampPosition(freeX, base.yPx, bubbleSizePx, paneWidthPx, paneHeightPx, edgeInsetPx)
                } else {
                    base
                }
            }
        }

        val bubbleAnimX = remember { Animatable(resting.xPx) }
        val bubbleAnimY = remember { Animatable(resting.yPx) }
        var bubbleInitialized by remember { mutableStateOf(false) }
        var draggingBubble by remember { mutableStateOf(false) }
        var dragDeltaX by remember { mutableFloatStateOf(0f) }
        var dragDeltaY by remember { mutableFloatStateOf(0f) }

        LaunchedEffect(bubbleAnchored) {
            if (bubbleAnchored && draggingBubble) {
                draggingBubble = false
                dragDeltaX = 0f
                dragDeltaY = 0f
                onGestureActive(false)
            }
        }

        LaunchedEffect(resting, motionEnabled) {
            if (!draggingBubble) {
                if (!bubbleInitialized || !motionEnabled) {
                    bubbleAnimX.snapTo(resting.xPx)
                    bubbleAnimY.snapTo(resting.yPx)
                    bubbleInitialized = true
                } else {
                    launch { bubbleAnimX.animateTo(resting.xPx, spatialSpring) }
                    launch { bubbleAnimY.animateTo(resting.yPx, spatialSpring) }
                }
            }
        }

        val clampedBubblePos = BubbleGeometry.clampPosition(
            xPx = bubbleAnimX.value + dragDeltaX,
            yPx = bubbleAnimY.value + dragDeltaY,
            bubbleSizePx = bubbleSizePx,
            paneWidthPx = paneWidthPx,
            paneHeightPx = paneHeightPx,
            insetPx = edgeInsetPx,
        )

        var measuredBarLeft by remember { mutableFloatStateOf(0f) }
        var measuredBarTop by remember { mutableFloatStateOf(0f) }
        var measuredBarWidth by remember { mutableFloatStateOf(0f) }
        var measuredBarHeight by remember { mutableFloatStateOf(0f) }

        val fallbackBarW = with(density) {
            if (wide) BubbleGeometry.WIDE_RAIL_WIDTH_DP.dp.toPx()
            else (maxWidth - (BubbleGeometry.PHONE_PILL_INSET_DP * 2f).dp).coerceAtLeast(56.dp).toPx()
        }
        val fallbackBarH = with(density) {
            if (wide) (maxHeight * 0.65f).coerceAtLeast(240.dp).toPx()
            else BubbleGeometry.PHONE_PILL_HEIGHT_DP.dp.toPx()
        }
        val fallbackBarLeft = with(density) {
            if (wide) {
                val inset = BubbleGeometry.WIDE_RAIL_INSET_DP.dp.toPx()
                if (railRight) (paneWidthPx - fallbackBarW - inset).coerceAtLeast(0f) else inset
            } else {
                BubbleGeometry.PHONE_PILL_INSET_DP.dp.toPx()
            }
        }
        val fallbackBarTop = with(density) {
            if (wide) ((paneHeightPx - fallbackBarH) / 2f).coerceAtLeast(0f)
            else (paneHeightPx - fallbackBarH - BubbleGeometry.PHONE_PILL_INSET_DP.dp.toPx()).coerceAtLeast(0f)
        }

        val morphVector = BubbleGeometry.morphVector(
            barLeftPx = if (measuredBarWidth > 0f) measuredBarLeft else fallbackBarLeft,
            barTopPx = if (measuredBarHeight > 0f) measuredBarTop else fallbackBarTop,
            barWidthPx = if (measuredBarWidth > 0f) measuredBarWidth else fallbackBarW,
            barHeightPx = if (measuredBarHeight > 0f) measuredBarHeight else fallbackBarH,
            bubbleXPx = clampedBubblePos.xPx,
            bubbleYPx = clampedBubblePos.yPx,
            bubbleSizePx = bubbleSizePx,
        )

        // Optional recovery card hosted inside SafeChromeOverlay above/beside chrome.
        if (recoveryVisible && recoveryCard != null) {
            val recoveryPadding = if (wide) {
                val railReserve = (BubbleGeometry.WIDE_RAIL_WIDTH_DP + BubbleGeometry.WIDE_RAIL_INSET_DP + 12f).dp
                Modifier.padding(
                    start = if (!railRight) railReserve else 14.dp,
                    end = if (railRight) railReserve else 14.dp,
                    top = 12.dp,
                    bottom = 14.dp,
                )
            } else {
                Modifier.padding(
                    start = 12.dp,
                    end = 12.dp,
                    top = 8.dp,
                    bottom = (BubbleGeometry.PHONE_PILL_HEIGHT_DP + BubbleGeometry.PHONE_PILL_INSET_DP + 10f).dp,
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .then(recoveryPadding)
                    .heightIn(max = (maxHeight - 96.dp).coerceAtLeast(48.dp)),
            ) {
                recoveryCard()
            }
        }

        // Layer 1: Phone Pill / Wide Rail (compositor-only morph toward bubble center).
        val showBarLayer by remember(hidden, motionEnabled) {
            derivedStateOf { !hidden || (motionEnabled && animatedMorphState.value < 0.99f) }
        }
        if (showBarLayer) {
            val barModifier = Modifier
                .onGloballyPositioned { coords ->
                    if (!hidden) {
                        val pos = coords.positionInParent()
                        measuredBarLeft = pos.x
                        measuredBarTop = pos.y
                        measuredBarWidth = coords.size.width.toFloat()
                        measuredBarHeight = coords.size.height.toFloat()
                    }
                }
                .graphicsLayer {
                    val p = currentMorphProgress()
                    translationX = morphVector.dxPx * p
                    translationY = morphVector.dyPx * p
                    scaleX = lerp(1f, morphVector.scaleX, p).coerceAtLeast(0.05f)
                    scaleY = lerp(1f, morphVector.scaleY, p).coerceAtLeast(0.05f)
                    alpha = (1f - p).coerceIn(0f, 1f)
                }
            barContent(barModifier, !hidden)
        }

        // Layer 2: 46dp visual (48dp touch) Dual-Contrast Expand Bubble (movable or anchored).
        val showBubbleLayer by remember(hidden, motionEnabled) {
            derivedStateOf { hidden || (motionEnabled && animatedMorphState.value > 0.01f) }
        }
        if (showBubbleLayer) {
            MovableExpandBubble(
                wide = wide,
                railRight = railRight,
                handleSide = effectiveHandleSide,
                handleHeight = if (bubbleAnchored) AppPreferences.DEFAULT_HANDLE_HEIGHT else handleHeight,
                anchored = bubbleAnchored,
                magneticSnap = magneticSnap,
                motionEnabled = motionEnabled,
                visible = hidden,
                morphProgress = currentMorphProgress(),
                morphVector = morphVector,
                bubblePos = clampedBubblePos,
                bubbleSizePx = bubbleSizePx,
                paneWidthPx = paneWidthPx,
                paneHeightPx = paneHeightPx,
                edgeInsetPx = edgeInsetPx,
                dragging = draggingBubble,
                bubbleIdleAlpha = bubbleIdleAlpha,
                isLoading = pageLoading,
                loadProgress = pageLoadProgress,
                tuckedForVerticalVideo = BubbleGeometry.isVerticalShortVideoUrl(currentUrl),
                onDragStart = {
                    if (bubbleAnchored) return@MovableExpandBubble
                    draggingBubble = true
                    dragDeltaX = 0f
                    dragDeltaY = 0f
                    onGestureActive(true)
                },
                onDragDelta = { dx, dy ->
                    if (bubbleAnchored) return@MovableExpandBubble
                    dragDeltaX += dx
                    dragDeltaY += dy
                },
                onDragEnd = { cancelled ->
                    if (bubbleAnchored) return@MovableExpandBubble
                    val currentX = bubbleAnimX.value + dragDeltaX
                    val currentY = bubbleAnimY.value + dragDeltaY
                    val target = if (cancelled) {
                        resting
                    } else {
                        BubbleGeometry.resolveReleasePosition(
                            xPx = currentX,
                            yPx = currentY,
                            bubbleSizePx = bubbleSizePx,
                            paneWidthPx = paneWidthPx,
                            paneHeightPx = paneHeightPx,
                            insetPx = edgeInsetPx,
                            magneticSnap = magneticSnap,
                        )
                    }
                    draggingBubble = false
                    dragDeltaX = 0f
                    dragDeltaY = 0f
                    onGestureActive(false)
                    if (!cancelled) {
                        val persistedSide = CompactHandle.side(
                            geometry.paneLeft + target.xPx + bubbleSizePx / 2f,
                            geometry.fullWidth.toFloat().coerceAtLeast(paneWidthPx),
                        )
                        val persistedHeight = BubbleGeometry.heightFraction(
                            yPx = target.yPx,
                            bubbleSizePx = bubbleSizePx,
                            paneHeightPx = paneHeightPx,
                            insetPx = edgeInsetPx,
                        )
                        lastLocalPersistedSide = persistedSide
                        freeBubbleXPx = if (magneticSnap && paneIsFullWidth) null else target.xPx
                        onHandlePosition(persistedSide, persistedHeight)
                    }
                    val startClamped = BubbleGeometry.clampPosition(
                        currentX,
                        currentY,
                        bubbleSizePx,
                        paneWidthPx,
                        paneHeightPx,
                        edgeInsetPx,
                    )
                    scope.launch {
                        bubbleAnimX.snapTo(startClamped.xPx)
                        bubbleAnimY.snapTo(startClamped.yPx)
                        if (motionEnabled) {
                            launch { bubbleAnimX.animateTo(target.xPx, spatialSpring) }
                            launch { bubbleAnimY.animateTo(target.yPx, spatialSpring) }
                        } else {
                            bubbleAnimX.snapTo(target.xPx)
                            bubbleAnimY.snapTo(target.yPx)
                        }
                    }
                },
                onAccessibilityMove = { side, height ->
                    if (bubbleAnchored) return@MovableExpandBubble
                    lastLocalPersistedSide = side
                    freeBubbleXPx = null
                    onHandlePosition(side, CompactHandle.height(height))
                },
                onExpand = {
                    if (wide) {
                        val bubbleSide = BubbleGeometry.railSideForBubble(
                            geometry.paneLeft + clampedBubblePos.xPx,
                            bubbleSizePx,
                            geometry.fullWidth.toFloat().coerceAtLeast(paneWidthPx),
                        )
                        val targetRight = bubbleSide == AppPreferences.SIDE_RAIL_RIGHT
                        if (targetRight != railRight) {
                            onRailSideChanged(bubbleSide)
                        }
                    }
                    onBubbleExpanded()
                    state.reveal()
                },
            )
        }
    }
}
