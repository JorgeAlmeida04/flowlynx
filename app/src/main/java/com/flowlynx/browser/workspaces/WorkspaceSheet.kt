package com.flowlynx.browser.workspaces

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel

// Notice we use BottomSheetDialogFragment here!
class WorkspaceSheet(
    private val workspaces: List<Workspace>, // We pass the list of tabs in!
    private val onWorkspaceSelected: (Int) -> Unit, // A callback for when a tab is clicked
    private val onNewWorkspaceClicked: () -> Unit // A callback for the "New Tab" button
) : BottomSheetDialogFragment() {

    @SuppressLint("ResourceType")
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        // We are building the UI entirely in code right now to keep it simple!
        val rootLayout = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        // We use .withIndex() so we know BOTH the tab data AND its position (0, 1, 2...)
        for ((index, workspace) in workspaces.withIndex()) {

            // 1. Create the button
            val tabButton = MaterialButton(requireContext())

            // 2. Style it (Give it the URL as text. If URL is empty, call it "New Tab")
            if (workspace.currentUrl.isEmpty()) {
                tabButton.text = "New Tab"
            } else {
                tabButton.text = workspace.currentUrl
            }

            tabButton.apply {
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)  // fully rounded = large radius
                    .build()
            }

            // Give it click logic
            tabButton.setOnClickListener {
                onWorkspaceSelected(index) // Tell MainActivity which tab was clicked
                dismiss() // Slide the menu back down
            }

            // 3. Attach it to the screen
            rootLayout.addView(tabButton)
        }

        // 1. Create it
        val newTabButton = MaterialButton(requireContext())

        // 2. Style it — different tone from the others
        newTabButton.apply {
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

        // Click logic
        newTabButton.setOnClickListener {
            onNewWorkspaceClicked()
            dismiss()
        }

        // 3. Attach it to the very bottom of the list
        rootLayout.addView(newTabButton)

        return rootLayout
    }
}