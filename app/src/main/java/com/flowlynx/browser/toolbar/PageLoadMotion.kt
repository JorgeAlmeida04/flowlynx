package com.flowlynx.browser.toolbar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure-JVM policy for drag-down-to-reload eligibility and drag physics.
 * Kept strictly guarded to scroll-top (`scrollY <= 0`) and single-pane,
 * non-fullscreen content so scrolling YouTube comments, pinch-zooming, or
 * exiting overlays never triggers accidental reloads.
 */
object PullToRefreshPolicy {
    const val TRIGGER_DISTANCE_DP = 76f
    const val MAX_PULL_DP = 124f
    const val DRAG_RESISTANCE = 0.45f
    const val MAX_PROGRESS = 1.4f

    fun isEligible(
        scrollY: Int,
        hasSession: Boolean,
        isFullscreen: Boolean,
        isSplitMode: Boolean,
        isEmptySurface: Boolean,
        modalOpen: Boolean,
        isReloadableUrl: Boolean = true,
        canContentScrollUp: Boolean = false,
    ): Boolean =
        scrollY <= 0 &&
            hasSession &&
            isReloadableUrl &&
            !canContentScrollUp &&
            !isFullscreen &&
            !isSplitMode &&
            !isEmptySurface &&
            !modalOpen

    fun pullProgress(rawDyPx: Float, density: Float): Float {
        if (rawDyPx <= 0f) return 0f
        val safeDensity = density.coerceAtLeast(0.1f)
        val triggerPx = TRIGGER_DISTANCE_DP * safeDensity
        return ((rawDyPx * DRAG_RESISTANCE) / triggerPx).coerceIn(0f, MAX_PROGRESS)
    }

    fun visualOffsetPx(rawDyPx: Float, density: Float): Float {
        if (rawDyPx <= 0f) return 0f
        val safeDensity = density.coerceAtLeast(0.1f)
        val maxPx = MAX_PULL_DP * safeDensity
        return (rawDyPx * DRAG_RESISTANCE).coerceIn(0f, maxPx)
    }

    fun shouldTriggerReload(rawDyPx: Float, density: Float): Boolean =
        pullProgress(rawDyPx, density) >= 1f
}

/**
 * Pure-JVM policy for pill-integrated page loading/reloading animation.
 * Keeps an immediate subtle lead (`MIN_VISIBLE_PROGRESS`) as soon as a load
 * starts so tapping reload or submitting a URL gives instant visual feedback.
 */
object PageLoadProgressPolicy {
    const val MIN_VISIBLE_PROGRESS = 0.08f
    const val INDETERMINATE_CUTOFF = 18
    const val STALLED_AFTER_PAINT_SETTLE_MS = 4_000L

    fun shouldShowIndicator(isLoading: Boolean, rawProgress: Int): Boolean =
        isLoading && rawProgress < 100

    fun normalizeProgress(isLoading: Boolean, rawProgress: Int): Float {
        if (!isLoading) return 0f
        val clamped = rawProgress.coerceIn(0, 100) / 100f
        return clamped.coerceAtLeast(MIN_VISIBLE_PROGRESS)
    }

    fun isIndeterminateLead(isLoading: Boolean, rawProgress: Int): Boolean =
        isLoading && rawProgress.coerceIn(0, 100) < INDETERMINATE_CUTOFF

    /**
     * True when a tab's progress indicator should auto-settle to idle because
     * the page has already painted content (or activated media) and Gecko's
     * load progress has stopped advancing for [STALLED_AFTER_PAINT_SETTLE_MS].
     * Prevents frozen progress rings on streaming MP4/WebM media documents and
     * long-lived subresource requests where `onPageStop` is delayed.
     */
    fun shouldSettleStalledProgress(
        isLoading: Boolean,
        rawProgress: Int,
        hasPaintedOrMediaReady: Boolean,
        stalledDurationMs: Long,
    ): Boolean = isLoading &&
        rawProgress in 1..99 &&
        hasPaintedOrMediaReady &&
        stalledDurationMs >= STALLED_AFTER_PAINT_SETTLE_MS
}

/**
 * Lightweight native pull-to-refresh container wrapping `GeckoView`.
 * Never resizes or translates `GeckoView` itself; renders an expressive
 * floating circular M3 indicator descending from the top safe edge and
 * delegates reload triggers cleanly to the host callback.
 */
internal class PullToRefreshHost(
    context: Context,
    private val canPull: () -> Boolean,
    private val onTriggerReload: () -> Unit,
    private val canFullscreenSwipeExit: (startYPx: Float, viewportHeightPx: Float) -> Boolean = { _, _ -> false },
    private val onFullscreenSwipeExit: () -> Unit = {},
) : FrameLayout(context) {

    private val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val indicatorSizePx = (44f * density).toInt()
    private val restHiddenOffsetPx = -(indicatorSizePx + (24f * density))
    private val activeRefreshOffsetPx = 18f * density

    private var downX = 0f
    private var downY = 0f
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var dragging = false
    private var crossedThreshold = false
    private var refreshing = false
    private var lastRawDy = 0f

    private var fullscreenSwipeCandidate = false
    private var fullscreenSwipeActive = false
    private var fullscreenLastDx = 0f
    private var fullscreenLastDy = 0f
    private var fullscreenVelocityTracker: android.view.VelocityTracker? = null

    private fun resetFullscreenSwipe() {
        fullscreenSwipeCandidate = false
        fullscreenSwipeActive = false
        fullscreenLastDx = 0f
        fullscreenLastDy = 0f
        fullscreenVelocityTracker?.recycle()
        fullscreenVelocityTracker = null
    }

    private val indicatorView = ReloadPillIndicatorView(context).apply {
        visibility = View.GONE
        elevation = 6f * density
        translationY = restHiddenOffsetPx
    }

    init {
        isSaveEnabled = false
        clipChildren = false
        clipToPadding = false
        val indicatorLp = LayoutParams(indicatorSizePx, indicatorSizePx, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        addView(indicatorView, indicatorLp)
    }

    override fun addView(child: View?, index: Int, params: android.view.ViewGroup.LayoutParams?) {
        super.addView(child, index, params)
        // Always keep the floating reload indicator on top of GeckoView.
        if (child !== indicatorView && indicatorView.parent === this) {
            indicatorView.bringToFront()
        }
    }

    fun updatePalette(containerArgb: Int, accentArgb: Int, borderArgb: Int) {
        indicatorView.updatePalette(containerArgb, accentArgb, borderArgb)
    }

    fun setRefreshing(isRefreshing: Boolean) {
        if (refreshing == isRefreshing) return
        refreshing = isRefreshing
        if (isRefreshing) {
            indicatorView.setSpinning(true)
        } else if (!dragging) {
            settleHidden()
        }
    }

    fun cancelActiveDrag() {
        dragging = false
        crossedThreshold = false
        if (!fullscreenSwipeCandidate && !fullscreenSwipeActive) {
            activePointerId = MotionEvent.INVALID_POINTER_ID
        }
        lastRawDy = 0f
        if (!refreshing) settleHidden()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resetFullscreenSwipe()
                activePointerId = ev.getPointerId(0)
                downX = ev.x
                downY = ev.y
                dragging = false
                crossedThreshold = false
                lastRawDy = 0f
                if (canFullscreenSwipeExit(ev.y, height.toFloat())) {
                    fullscreenSwipeCandidate = true
                    fullscreenVelocityTracker = android.view.VelocityTracker.obtain().apply {
                        addMovement(ev)
                    }
                }
                return false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Never intercept multi-touch (e.g., pinch zoom).
                resetFullscreenSwipe()
                cancelActiveDrag()
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (ev.pointerCount > 1) {
                    resetFullscreenSwipe()
                    cancelActiveDrag()
                    return false
                }
                val idx = ev.findPointerIndex(activePointerId)
                if (idx < 0) return false
                val dx = ev.getX(idx) - downX
                val dy = ev.getY(idx) - downY
                if (fullscreenSwipeCandidate) {
                    fullscreenVelocityTracker?.addMovement(ev)
                    fullscreenLastDx = dx
                    fullscreenLastDy = dy
                    if (!fullscreenSwipeActive &&
                        FullscreenPolicy.shouldInterceptFullscreenVerticalSwipe(dx, dy, density)
                    ) {
                        fullscreenSwipeActive = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                    return fullscreenSwipeActive
                }
                if (refreshing || !canPull()) {
                    if (dragging) cancelActiveDrag()
                    return false
                }
                if (!dragging && dy > touchSlop * 1.5f && dy > abs(dx) * 1.5f && canPull()) {
                    dragging = true
                    lastRawDy = dy
                    indicatorView.animate().cancel()
                    indicatorView.setSpinning(false)
                    indicatorView.visibility = View.VISIBLE
                    indicatorView.bringToFront()
                    updatePullVisual(dy)
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                return dragging
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL,
            -> {
                activePointerId = MotionEvent.INVALID_POINTER_ID
                dragging = false
                resetFullscreenSwipe()
                return false
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (fullscreenSwipeActive) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_POINTER_DOWN -> {
                    resetFullscreenSwipe()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val idx = ev.findPointerIndex(activePointerId)
                    if (idx < 0) return true
                    fullscreenVelocityTracker?.addMovement(ev)
                    fullscreenLastDx = ev.getX(idx) - downX
                    fullscreenLastDy = ev.getY(idx) - downY
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val idx = ev.findPointerIndex(activePointerId)
                    if (idx >= 0) {
                        fullscreenVelocityTracker?.addMovement(ev)
                        fullscreenLastDx = ev.getX(idx) - downX
                        fullscreenLastDy = ev.getY(idx) - downY
                    }
                    fullscreenVelocityTracker?.computeCurrentVelocity(1000)
                    val vy = fullscreenVelocityTracker?.yVelocity ?: 0f
                    val shouldExit = FullscreenPolicy.shouldExitFullscreenForVerticalSwipe(
                        dxPx = fullscreenLastDx,
                        dyPx = fullscreenLastDy,
                        velocityYPxPerSec = vy,
                        density = density,
                    )
                    resetFullscreenSwipe()
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                    if (shouldExit) {
                        com.flowlynx.browser.input.FlowlynxHaptics.tick(this)
                        onFullscreenSwipeExit()
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    resetFullscreenSwipe()
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                    return true
                }
            }
            return true
        }
        if (!dragging) return super.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val idx = ev.findPointerIndex(activePointerId)
                if (idx < 0) return true
                val dy = (ev.getY(idx) - downY).coerceAtLeast(0f)
                lastRawDy = dy
                updatePullVisual(dy)
                return true
            }
            MotionEvent.ACTION_UP -> {
                val shouldReload = PullToRefreshPolicy.shouldTriggerReload(lastRawDy, density)
                dragging = false
                activePointerId = MotionEvent.INVALID_POINTER_ID
                lastRawDy = 0f
                if (shouldReload) {
                    refreshing = true
                    indicatorView.setSpinning(true)
                    indicatorView.animate()
                        .translationY(activeRefreshOffsetPx)
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(150L)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                    onTriggerReload()
                } else {
                    settleHidden()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelActiveDrag()
                return true
            }
        }
        return true
    }

    private fun updatePullVisual(rawDyPx: Float) {
        val progress = PullToRefreshPolicy.pullProgress(rawDyPx, density)
        val offsetPx = PullToRefreshPolicy.visualOffsetPx(rawDyPx, density)
        val ready = progress >= 1f
        if (ready && !crossedThreshold) {
            crossedThreshold = true
            com.flowlynx.browser.input.FlowlynxHaptics.tick(this)
        } else if (!ready && crossedThreshold) {
            crossedThreshold = false
        }
        indicatorView.translationY = restHiddenOffsetPx + offsetPx + indicatorSizePx
        indicatorView.alpha = progress.coerceIn(0.2f, 1f)
        val scale = (0.78f + 0.22f * progress.coerceAtMost(1f))
        indicatorView.scaleX = scale
        indicatorView.scaleY = scale
        indicatorView.setPullProgress(progress)
    }

    private fun settleHidden() {
        indicatorView.setSpinning(false)
        if (indicatorView.visibility != View.VISIBLE) return
        indicatorView.animate()
            .translationY(restHiddenOffsetPx)
            .alpha(0f)
            .scaleX(0.75f)
            .scaleY(0.75f)
            .setDuration(170L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                if (!dragging && !refreshing) {
                    indicatorView.visibility = View.GONE
                }
            }
            .start()
    }

    private class ReloadPillIndicatorView(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.6f * density
            strokeCap = Paint.Cap.ROUND
            color = 0xFF6750A4.toInt()
        }
        private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xFF6750A4.toInt()
        }
        private val bgDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFFEADDFF.toInt())
            setStroke((1f * density).toInt().coerceAtLeast(1), 0x33000000)
        }
        private val arcRect = RectF()
        private var pullProgress = 0f
        private var spinning = false
        private var spinAngle = 0f
        private val spinTick = object : Runnable {
            override fun run() {
                if (!spinning) return
                spinAngle = (spinAngle + 14f) % 360f
                invalidate()
                postOnAnimation(this)
            }
        }

        init {
            background = bgDrawable
        }

        fun updatePalette(containerArgb: Int, accentArgb: Int, borderArgb: Int) {
            bgDrawable.setColor(containerArgb)
            bgDrawable.setStroke((1f * density).toInt().coerceAtLeast(1), borderArgb)
            arcPaint.color = accentArgb
            arrowPaint.color = accentArgb
            invalidate()
        }

        fun setPullProgress(progress: Float) {
            pullProgress = progress.coerceIn(0f, PullToRefreshPolicy.MAX_PROGRESS)
            invalidate()
        }

        fun setSpinning(active: Boolean) {
            if (spinning == active) return
            spinning = active
            removeCallbacks(spinTick)
            if (active) {
                postOnAnimation(spinTick)
            } else {
                invalidate()
            }
        }

        override fun onDetachedFromWindow() {
            removeCallbacks(spinTick)
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = (min(width, height) * 0.28f).coerceAtLeast(4f * density)
            arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)
            if (spinning) {
                canvas.drawArc(arcRect, spinAngle - 90f, 250f, false, arcPaint)
            } else {
                val sweep = (40f + 240f * pullProgress.coerceAtMost(1f))
                val startAngle = -90f + pullProgress * 160f
                canvas.drawArc(arcRect, startAngle, sweep, false, arcPaint)
                // Draw crisp arrowhead at the tip of the arc.
                val endRad = Math.toRadians((startAngle + sweep).toDouble())
                val tipX = cx + (radius * cos(endRad)).toFloat()
                val tipY = cy + (radius * sin(endRad)).toFloat()
                canvas.drawCircle(tipX, tipY, 2.2f * density, arrowPaint)
            }
        }
    }
}
