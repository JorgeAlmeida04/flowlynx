package com.flowlynx.browser.workspaces

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel

class WorkspaceSheet(
    private val workspaces: List<Workspace>,
    private val activeWorkspaceIndex: Int, // We need to know which folder we are currently looking at!
    private val onWorkspaceSwitched: (Int) -> Unit,
    private val onNewWorkspaceClicked: () -> Unit
) : BottomSheetDialogFragment() {

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val rootLayout = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        val workspaceTitle = TextView(requireContext()).apply {
            text = "Workspaces"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, 16)
        }
        rootLayout.addView(workspaceTitle)

        // A horizontal row for the Emoji buttons
        val horizontalScroll = HorizontalScrollView(requireContext())
        val workspaceRow = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }

        for ((index, workspace) in workspaces.withIndex()) {
            val wsButton = Button(requireContext()).apply {
                text = workspace.emoji
                // UI Trick: Make the active workspace fully opaque, and others slightly faded
                alpha = if (index == activeWorkspaceIndex) 1.0f else 0.5f
                setOnClickListener {
                    onWorkspaceSwitched(index)
                    dismiss()
                }
            }
            workspaceRow.addView(wsButton)
        }

        val newWorkspaceBtn = MaterialButton(requireContext())

        newWorkspaceBtn.apply{
            text = "+ New Workspace"
            shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setAllCorners(CornerFamily.ROUNDED, 48f)
                .build()

            // Different Material You tone
            val ta = requireContext().obtainStyledAttributes(
                intArrayOf(
                    com.google.android.material.R.attr.colorTertiaryContainer,
                    com.google.android.material.R.attr.colorOnTertiaryContainer
                )
            )
            backgroundTintList = ColorStateList.valueOf(ta.getColor(0, 0))
            setTextColor(ta.getColor(1, 0))
            ta.recycle()
        }

        newWorkspaceBtn.setOnClickListener {
            onNewWorkspaceClicked()
            dismiss()
        }


        workspaceRow.addView(newWorkspaceBtn)
        horizontalScroll.addView(workspaceRow)
        rootLayout.addView(horizontalScroll)

        return rootLayout
    }
}