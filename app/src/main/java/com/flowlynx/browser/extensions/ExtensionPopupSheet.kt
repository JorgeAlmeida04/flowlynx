package com.flowlynx.browser.extensions

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton

/**
 * Spec 5.3 single bounded extension action popup surface.
 *
 * One bottom sheet hosting exactly one popup view (the `GeckoView` created,
 * opened, and owned by `MainActivity` on the shared runtime). The popup
 * container is bounded at 60% of the viewport height with internal scroll so
 * long popup content never grows the sheet; title and Close stay reachable
 * at 200% font scale via the outer scroll. No popup preview or state is
 * persisted; teardown runs through [onDismissed] exactly once per dismissal.
 *
 * Follows the `MoveDestinationSheet` programmatic LinearLayout/ScrollView
 * pattern: no layout XML, 48 dp touch targets, TalkBack labels.
 */
class ExtensionPopupSheet(
    private val popupTitle: String,
    private val closeLabel: String,
    private val onDismissed: () -> Unit = {},
) : BottomSheetDialogFragment() {

    private var popupView: View? = null
    private var popupHost: FrameLayout? = null
    private var density: Float = 1f

    /** Attach the engine-bound popup view before showing. Never persisted. */
    fun setPopupView(view: View) {
        popupView = view
        val host = popupHost
        if (host != null) {
            host.removeAllViews()
            host.addView(view, popupLayoutParams())
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        density = resources.displayMetrics.density
        val maxHeight = ExtensionPopupGuard.popupMaxHeightPx(
            resources.displayMetrics.heightPixels,
        )
        val ctx = requireContext()
        val scroll = ScrollView(ctx)
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dpToPx(16)
            setPadding(pad, pad, pad, pad)
        }
        root.addView(
            TextView(ctx).apply {
                text = popupTitle
                contentDescription = popupTitle
                textSize = 16f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(0, 0, 0, dpToPx(8))
            },
        )
        val host = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                maxHeight.coerceAtLeast(dpToPx(48)),
            )
            contentDescription = popupTitle
        }
        popupHost = host
        popupView?.let { view ->
            try {
                (view.parent as? ViewGroup)?.removeView(view)
            } catch (_: Exception) {
            }
            host.addView(view, popupLayoutParams())
        }
        root.addView(host)
        root.addView(
            MaterialButton(ctx).apply {
                text = closeLabel
                contentDescription = closeLabel
                minimumHeight = dpToPx(48)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    setMargins(0, dpToPx(12), 0, 0)
                }
                setOnClickListener { dismiss() }
            },
        )
        scroll.addView(root)
        return scroll
    }

    override fun onDestroyView() {
        try {
            popupHost?.removeAllViews()
        } catch (_: Exception) {
        }
        popupHost = null
        // The view itself is owned by MainActivity (deactivate/detach/close
        // there); drop only the sheet's reference so no stale view leaks.
        popupView = null
        super.onDestroyView()
    }

    override fun onDismiss(dialog: android.content.DialogInterface) {
        super.onDismiss(dialog)
        try {
            onDismissed()
        } catch (_: Exception) {
        }
    }

    private fun popupLayoutParams(): FrameLayout.LayoutParams =
        FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        )

    private fun dpToPx(dp: Int): Int = (dp * density).toInt()
}
