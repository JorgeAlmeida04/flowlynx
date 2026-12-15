package com.flowlynx.browser.tabs

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

/** Motion belongs to the opaque overview content, never its native window. */
internal object OverviewMotion {
    const val WORKSPACE_MS = 220
    const val ENTER_MS = 220
    const val EXIT_MS = 160

    /** V4 expressive spatial spring shared by the hero/overview progress. */
    const val SPRING_DAMPING_RATIO = 0.78f
    const val SPRING_STIFFNESS = Spring.StiffnessMediumLow

    /** Upward Phone scrub geometry: p = (upDp - 10) / 210, clamped 0..1. */
    const val SCRUB_START_DP = 10f
    const val SCRUB_RANGE_DP = 210f

    /** Release commit gates (progress strictly greater, or upward velocity strictly greater). */
    const val SCRUB_COMMIT_PROGRESS = 0.26f
    const val SCRUB_COMMIT_VELOCITY_DP_PER_MS = 0.45f

    /** Reduced-motion upward swipe opens directly once travel reaches 48dp. */
    const val REDUCED_MOTION_SWIPE_DP = 48f

    fun spatialSpring(): SpringSpec<Float> = spring(
        dampingRatio = SPRING_DAMPING_RATIO,
        stiffness = SPRING_STIFFNESS,
    )

    /** Clamp progress into 0..1; non-finite input falls back to the page end. */
    fun clampProgress(progress: Float): Float =
        if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f

    /** 1:1 Phone scrub progress: `(upDp - 10) / 210`, clamped to 0..1. */
    fun progressForScrub(upDp: Float): Float {
        if (!upDp.isFinite()) return 0f
        return ((upDp - SCRUB_START_DP) / SCRUB_RANGE_DP).coerceIn(0f, 1f)
    }

    /**
     * Release commit gate: commit when clamped progress exceeds 0.26 or upward
     * velocity (positive upward, dp/ms) exceeds 0.45. Non-finite velocity
     * never commits.
     */
    fun shouldCommitScrub(progress: Float, upwardVelocityDpPerMs: Float): Boolean {
        val p = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f
        val v = if (upwardVelocityDpPerMs.isFinite()) upwardVelocityDpPerMs else 0f
        return p > SCRUB_COMMIT_PROGRESS || v > SCRUB_COMMIT_VELOCITY_DP_PER_MS
    }

    /** Reduced-motion upward swipe opens directly at/above 48dp. */
    fun shouldOpenReducedMotion(upDp: Float): Boolean =
        upDp.isFinite() && upDp >= REDUCED_MOTION_SWIPE_DP

    fun enabled(context: Context): Boolean =
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f &&
            Settings.Global.getFloat(context.contentResolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f) > 0f
}

@Composable
internal fun rememberOverviewMotionEnabled(): Boolean {
    val context = LocalContext.current
    var enabled by remember(context) { mutableStateOf(OverviewMotion.enabled(context)) }
    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { enabled = OverviewMotion.enabled(context) }
        }
        for (key in listOf(Settings.Global.ANIMATOR_DURATION_SCALE, Settings.Global.TRANSITION_ANIMATION_SCALE))
            context.contentResolver.registerContentObserver(Settings.Global.getUriFor(key), false, observer)
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return enabled
}
