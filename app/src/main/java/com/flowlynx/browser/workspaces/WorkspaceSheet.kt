package com.flowlynx.browser.workspaces

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel

class WorkspaceSheet(
    private val workspaces: List<Workspace>,
    private val activeWorkspaceIndex: Int,
    private val onWorkspaceSwitched: (Int) -> Unit,
    private val onNewWorkspaceClicked: () -> Unit
) : BottomSheetDialogFragment() {

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {

        // Helper to convert dp to pixels for consistent sizing
        val density = resources.displayMetrics.density
        val dpToPx = { dp: Int -> (dp * density).toInt() }

        val rootLayout = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(16), dpToPx(16), dpToPx(16), dpToPx(16))
        }

        val workspaceTitle = TextView(requireContext()).apply {
            text = "Workspaces"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dpToPx(16))
        }
        rootLayout.addView(workspaceTitle)

        val horizontalScroll = HorizontalScrollView(requireContext()).apply {
            // Hides the scrollbar for a cleaner look
            isHorizontalScrollBarEnabled = false
        }

        val workspaceRow = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            // Centers all buttons vertically within the row so they align perfectly
            gravity = Gravity.CENTER_VERTICAL
        }

        for ((index, workspace) in workspaces.withIndex()) {
            // Switched to MaterialButton to enable shape manipulation
            val wsButton = MaterialButton(requireContext()).apply {
                text = workspace.emoji
                alpha = if (index == activeWorkspaceIndex) 1.0f else 0.5f

                // Applies the Material 3 Expressive roundness
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()

                // Strips default padding/insets to make it a neat, compact circle/square
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                minimumWidth = 0
                minWidth = 0

                // Locks the height and width to 48dp, adding a right margin for spacing
                layoutParams = LinearLayout.LayoutParams(
                    dpToPx(48),
                    dpToPx(48)
                ).apply {
                    setMargins(0, 0, dpToPx(8), 0)
                }

                setOnClickListener {
                    onWorkspaceSwitched(index)
                    dismiss()
                }
            }
            workspaceRow.addView(wsButton)
        }

        val newWorkspaceBtn = MaterialButton(requireContext()).apply {
            text = "+ New Workspace"

            shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setAllCorners(CornerFamily.ROUNDED, 48f)
                .build()

            // Stripping the insets shrinks it down from being "quite big"
            insetTop = 0
            insetBottom = 0

            // Matching the height to the emoji buttons (48dp)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dpToPx(48)
            )

            val ta = requireContext().obtainStyledAttributes(
                intArrayOf(
                    com.google.android.material.R.attr.colorTertiaryContainer,
                    com.google.android.material.R.attr.colorOnTertiaryContainer
                )
            )
            backgroundTintList = ColorStateList.valueOf(ta.getColor(0, 0))
            setTextColor(ta.getColor(1, 0))
            ta.recycle()

            setOnClickListener {
                onNewWorkspaceClicked()
                dismiss()
            }
        }

        workspaceRow.addView(newWorkspaceBtn)
        horizontalScroll.addView(workspaceRow)
        rootLayout.addView(horizontalScroll)

        return rootLayout
    }
}