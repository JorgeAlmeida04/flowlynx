package com.flowlynx.browser.input

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import com.flowlynx.browser.storage.AppPreferences

/**
 * Centralized tactile feedback controller for Flowlynx native browser UI.
 *
 * Respects both the user's in-app `Haptic feedback` preference ([enabled])
 * and Android's per-view / system haptic feedback setting (`view.isHapticFeedbackEnabled`).
 * Never invokes haptics for webpage content; strictly scoped to browser chrome.
 */
object FlowlynxHaptics {

    @Volatile
    var enabled: Boolean = AppPreferences.DEFAULT_HAPTIC_FEEDBACK_ENABLED

    /** Pure-JVM gate combining Flowlynx's preference with the Android view/system flag. */
    fun shouldPerform(appEnabled: Boolean = enabled, viewEnabled: Boolean = true): Boolean =
        appEnabled && viewEnabled

    /** Light mechanical tap for browser buttons, tabs, menu rows, and navigation controls. */
    fun tap(view: View?) {
        perform(view, HapticFeedbackConstants.KEYBOARD_TAP)
    }

    /** Crisp micro-tick for segmented pills, zoom steps, drag thresholds, and scrub snaps. */
    fun tick(view: View?) {
        perform(view, HapticFeedbackConstants.CLOCK_TICK)
    }

    /** Hardware-style switch toggle pulse (TOGGLE_ON / TOGGLE_OFF on API 34+, CLOCK_TICK fallback). */
    fun toggle(view: View?, checked: Boolean) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (checked) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        perform(view, constant)
    }

    /** Satisfying confirmation pulse for workspace switches, pins, installs, and copy actions. */
    fun confirm(view: View?) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.KEYBOARD_TAP
        }
        perform(view, constant)
    }

    /** Distinct warning pulse for destructive actions (closing tabs, Close All, uninstalling). */
    fun reject(view: View?) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        perform(view, constant)
    }

    /** Long-press feedback for history popups and workspace context menus. */
    fun longPress(view: View?) {
        perform(view, HapticFeedbackConstants.LONG_PRESS)
    }

    private fun perform(view: View?, feedbackConstant: Int) {
        if (view == null) return
        if (!shouldPerform(appEnabled = enabled, viewEnabled = view.isHapticFeedbackEnabled)) return
        try {
            view.performHapticFeedback(feedbackConstant)
        } catch (_: Exception) {
        }
    }
}

/** Compose-friendly handle bound to `LocalView.current`. */
class ComposeFlowlynxHaptics(private val view: View) {
    fun tap() = FlowlynxHaptics.tap(view)
    fun tick() = FlowlynxHaptics.tick(view)
    fun toggle(checked: Boolean) = FlowlynxHaptics.toggle(view, checked)
    fun confirm() = FlowlynxHaptics.confirm(view)
    fun reject() = FlowlynxHaptics.reject(view)
    fun longPress() = FlowlynxHaptics.longPress(view)
}

@Composable
fun rememberFlowlynxHaptics(): ComposeFlowlynxHaptics {
    val view = LocalView.current
    return remember(view) { ComposeFlowlynxHaptics(view) }
}
