package com.flowlynx.browser.tabs

import com.flowlynx.browser.workspaces.WorkspaceManager
import kotlin.math.abs

/**
 * Pure-JVM CAP-5 gesture, drop-target, and Undo countdown math.
 *
 * - Gesture arbitration: `LazyRow` owns horizontal paging; vertical card
 *   gestures lock only when `|dy| > touchSlop && |dy| > |dx| * 1.2f` while not
 *   in Batch Mode or hero flight.
 * - Swipe-up close: commits when dragged past `-75dp` or released with an
 *   upward fling (`> 0.55 dp/ms` while displaced upward).
 * - Drag-down move: scales card down to `0.84` and hit-tests only visible
 *   workspace dock pills (`±16dp` slop) whose [WorkspaceManager.moveBlockReason]
 *   is null.
 * - Countdown Undo: maps monotonic `pendingExpiryUptime()` to `[0f, 1f]`.
 */
object TabCardMotion {

    /** Vertical dominance ratio required before locking card drag over horizontal paging. */
    const val AXIS_LOCK_RATIO: Float = 1.2f

    /** Upward drag distance (dp) past which release closes the tab card. */
    const val SWIPE_CLOSE_THRESHOLD_DP: Float = 75f

    /** Upward fling velocity (dp/ms, positive = upward) that closes the tab card. */
    const val SWIPE_CLOSE_VELOCITY_DP_PER_MS: Float = 0.55f

    /** Minimum upward displacement (dp) required before an upward fling commits close. */
    const val SWIPE_FLING_MIN_DISPLACEMENT_DP: Float = 12f

    /** Resting scale target for a card being dragged downward toward the workspace dock. */
    const val DRAG_DOWN_SCALE: Float = 0.84f

    /** Downward travel (dp) over which card scale interpolates from 1.0 to [DRAG_DOWN_SCALE]. */
    const val DRAG_DOWN_SCALE_RANGE_DP: Float = 48f

    /** Downward travel (dp) at which reduced-motion drag snaps directly to [DRAG_DOWN_SCALE]. */
    const val DRAG_DOWN_REDUCED_THRESHOLD_DP: Float = 18f

    /** Slop margin (dp) expanded around each visible dock pill during drag-down hit-testing. */
    const val DROP_TARGET_SLOP_DP: Float = 16f

    /** Scale applied to the currently hovered eligible dock pill. */
    const val DROP_TARGET_HIGHLIGHT_SCALE: Float = 1.1f

    /** Minimum alpha floor while dragging a card upward toward close. */
    const val SWIPE_CLOSE_MIN_ALPHA: Float = 0.35f

    enum class AxisDecision {
        UNDECIDED,
        LOCK_VERTICAL,
        YIELD_HORIZONTAL,
    }

    /** Pure-JVM rectangle representing a dock pill's bounds in root coordinates. */
    data class Bounds(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
    ) {
        val isEmpty: Boolean get() = right <= left || bottom <= top
        val centerX: Float get() = (left + right) * 0.5f
        val centerY: Float get() = (top + bottom) * 0.5f
    }

    /** Candidate workspace pill in the bottom dock. */
    data class DropTarget(
        val workspaceId: String,
        val isPrivate: Boolean,
        val bounds: Bounds,
    )

    /**
     * Decide whether a card gesture should lock vertically, yield to the
     * horizontal `LazyRow`, or keep waiting for touch slop.
     */
    fun evaluateAxisLock(
        dxPx: Float,
        dyPx: Float,
        touchSlopPx: Float,
        selecting: Boolean,
        heroActive: Boolean,
    ): AxisDecision {
        if (selecting || heroActive) return AxisDecision.YIELD_HORIZONTAL
        if (!dxPx.isFinite() || !dyPx.isFinite() || !touchSlopPx.isFinite()) {
            return AxisDecision.UNDECIDED
        }
        val slop = touchSlopPx.coerceAtLeast(0f)
        val ax = abs(dxPx)
        val ay = abs(dyPx)
        if (ay > slop && ay > ax * AXIS_LOCK_RATIO) return AxisDecision.LOCK_VERTICAL
        if (ax > slop && ay <= ax * AXIS_LOCK_RATIO) return AxisDecision.YIELD_HORIZONTAL
        return AxisDecision.UNDECIDED
    }

    fun shouldLockVertical(
        dxPx: Float,
        dyPx: Float,
        touchSlopPx: Float,
        selecting: Boolean,
        heroActive: Boolean,
    ): Boolean = evaluateAxisLock(dxPx, dyPx, touchSlopPx, selecting, heroActive) ==
        AxisDecision.LOCK_VERTICAL

    /**
     * True when releasing a vertical card drag should close the tab via rolling Undo:
     * strictly past `-75dp`, or an upward fling while displaced upward.
     * Always false while in Batch Mode (`selecting`) or hero flight.
     */
    fun shouldCommitSwipeUpClose(
        offsetYDp: Float,
        upwardVelocityDpPerMs: Float,
        selecting: Boolean = false,
        heroActive: Boolean = false,
    ): Boolean {
        if (selecting || heroActive) return false
        if (!offsetYDp.isFinite()) return false
        val velocity = if (upwardVelocityDpPerMs.isFinite()) upwardVelocityDpPerMs else 0f
        if (offsetYDp < -SWIPE_CLOSE_THRESHOLD_DP) return true
        return offsetYDp < -SWIPE_FLING_MIN_DISPLACEMENT_DP &&
            velocity > SWIPE_CLOSE_VELOCITY_DP_PER_MS
    }

    /**
     * Card scale during vertical drag: stays `1f` when dragging up, eases down
     * to `0.84f` when dragging down toward the workspace dock (snapping under
     * reduced motion).
     */
    fun dragCardScale(offsetYDp: Float, reducedMotion: Boolean = false): Float {
        if (!offsetYDp.isFinite() || offsetYDp <= 0f) return 1f
        if (reducedMotion) {
            return if (offsetYDp >= DRAG_DOWN_REDUCED_THRESHOLD_DP) DRAG_DOWN_SCALE else 1f
        }
        val t = (offsetYDp / DRAG_DOWN_SCALE_RANGE_DP).coerceIn(0f, 1f)
        return (1f - (1f - DRAG_DOWN_SCALE) * t).coerceIn(DRAG_DOWN_SCALE, 1f)
    }

    /** Card alpha while dragging upward toward close; stays `1f` at or below rest. */
    fun swipeUpAlpha(offsetYDp: Float): Float {
        if (!offsetYDp.isFinite() || offsetYDp >= 0f) return 1f
        val progress = (-offsetYDp / (SWIPE_CLOSE_THRESHOLD_DP * 2f)).coerceIn(0f, 1f)
        return (1f - progress * (1f - SWIPE_CLOSE_MIN_ALPHA)).coerceIn(SWIPE_CLOSE_MIN_ALPHA, 1f)
    }

    /**
     * Hit-test a downward-dragged card's pointer against visible dock workspace
     * pills (`±slopPx`). Filters out offscreen pills (`visibleWorkspaceKeys`)
     * and ineligible destinations (`WorkspaceManager.moveBlockReason != null`).
     * Returns the closest matching eligible workspace ID, or null.
     */
    fun hitTestDropTarget(
        pointerXPx: Float,
        pointerYPx: Float,
        visibleWorkspaceKeys: Set<String>,
        targets: List<DropTarget>,
        sourceWorkspaceId: String,
        sourceIsPrivate: Boolean,
        hasSafeUrl: Boolean,
        slopPx: Float,
    ): String? {
        if (!pointerXPx.isFinite() || !pointerYPx.isFinite() || !slopPx.isFinite()) return null
        val pad = slopPx.coerceAtLeast(0f)
        var bestId: String? = null
        var bestDistSq = Float.POSITIVE_INFINITY
        for (target in targets) {
            if (target.workspaceId !in visibleWorkspaceKeys) continue
            val b = target.bounds
            if (b.isEmpty) continue
            if (!b.left.isFinite() || !b.top.isFinite() || !b.right.isFinite() || !b.bottom.isFinite()) continue
            val blocked = WorkspaceManager.moveBlockReason(
                sameWorkspace = target.workspaceId == sourceWorkspaceId,
                sourceIsPrivate = sourceIsPrivate,
                destIsPrivate = target.isPrivate,
                hasSafeUrl = hasSafeUrl,
            )
            if (blocked != null) continue
            if (pointerXPx < b.left - pad || pointerXPx > b.right + pad) continue
            if (pointerYPx < b.top - pad || pointerYPx > b.bottom + pad) continue
            val dx = pointerXPx - b.centerX
            val dy = pointerYPx - b.centerY
            val distSq = dx * dx + dy * dy
            if (distSq < bestDistSq) {
                bestDistSq = distSq
                bestId = target.workspaceId
            }
        }
        return bestId
    }

    /** Remaining Undo countdown fraction in `[0f, 1f]` synced to `pendingExpiryUptime()`. */
    fun countdownFraction(
        nowUptimeMs: Long,
        expiryUptimeMs: Long,
        windowMs: Long = TabSessionCoordinator.UNDO_WINDOW_MILLIS,
    ): Float {
        if (windowMs <= 0L || expiryUptimeMs <= 0L) return 0f
        val remaining = expiryUptimeMs - nowUptimeMs
        if (remaining <= 0L) return 0f
        return (remaining.toFloat() / windowMs.toFloat()).coerceIn(0f, 1f)
    }

    /** Remaining Undo duration in milliseconds (`>= 0L`). */
    fun countdownRemainingMs(nowUptimeMs: Long, expiryUptimeMs: Long): Long {
        if (expiryUptimeMs <= 0L) return 0L
        return (expiryUptimeMs - nowUptimeMs).coerceAtLeast(0L)
    }

    /**
     * Computes the top-left `(x, y)` coordinates for the floating drag-to-workspace
     * pill so it always spawns and tracks centered directly under the user's pointer,
     * clamped inside the overview container bounds.
     */
    fun dragProxyTopLeft(
        pointerXPx: Float,
        pointerYPx: Float,
        proxyWidthPx: Float,
        proxyHeightPx: Float,
        containerWidthPx: Float,
        containerHeightPx: Float,
        edgeMarginPx: Float = 0f,
    ): Pair<Float, Float> {
        if (!pointerXPx.isFinite() || !pointerYPx.isFinite() ||
            !proxyWidthPx.isFinite() || !proxyHeightPx.isFinite()
        ) {
            return 0f to 0f
        }
        val w = proxyWidthPx.coerceAtLeast(0f)
        val h = proxyHeightPx.coerceAtLeast(0f)
        val margin = if (edgeMarginPx.isFinite()) edgeMarginPx.coerceAtLeast(0f) else 0f
        val rawX = pointerXPx - w * 0.5f
        val rawY = pointerYPx - h * 0.5f
        val x = if (containerWidthPx.isFinite() && containerWidthPx > 0f) {
            val minX = margin.coerceAtMost((containerWidthPx - w).coerceAtLeast(0f) * 0.5f)
            val maxX = (containerWidthPx - w - minX).coerceAtLeast(minX)
            rawX.coerceIn(minX, maxX)
        } else {
            rawX
        }
        val y = if (containerHeightPx.isFinite() && containerHeightPx > 0f) {
            val maxY = (containerHeightPx - h).coerceAtLeast(0f)
            rawY.coerceIn(0f, maxY)
        } else {
            rawY
        }
        return x to y
    }
}
