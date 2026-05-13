package com.flowlynx.browser.tabs

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel

// Notice we use BottomSheetDialogFragment here!
class TabsSheet(
    private val tabs: List<Tab>, // We pass the list of tabs in!
    private val onTabSelected: (Int) -> Unit, // A callback for when a tab is clicked
    private val onNewTabClicked: () -> Unit, // A callback for the "New Tab" button
    private val onTabClosed: (Int) -> Unit
) : BottomSheetDialogFragment() {

    @SuppressLint("ResourceType")
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {

        // Helper lambda to easily convert dp values to pixels
        val density = resources.displayMetrics.density
        val dpToPx = { dp: Int -> (dp * density).toInt() }

        val rootLayout = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(16), dpToPx(16), dpToPx(16), dpToPx(16))
        }

        for ((index, tab) in tabs.withIndex()) {

            val tabRow = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL // Centers the buttons vertically within the row
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(0, 0, 0, dpToPx(8)) // Spacing between the rows
                }
            }

            val tabButton = MaterialButton(requireContext()).apply {
                text = if (tab.title.isEmpty()) {
                    if (tab.currentUrl.isEmpty()) "New Tab" else tab.currentUrl
                } else {
                    tab.title
                }

                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()

                // WEIGHT = 1f: This makes the tab button expand to fill all remaining horizontal space
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply {
                    setMargins(0, 0, dpToPx(8), 0) // Space between the Tab button and the X button
                }

                setOnClickListener {
                    onTabSelected(index)
                    dismiss()
                }
            }

            val closeBtn = MaterialButton(requireContext()).apply {
                text = "X"

                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()

                // Stripping default Material insets/padding to make it a compact square/circle
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0

                // Explicitly setting width and height to 48dp
                layoutParams = LinearLayout.LayoutParams(
                    dpToPx(48),
                    dpToPx(48)
                )

                setOnClickListener {
                    onTabClosed(index)
                    dismiss()
                }
            }

            tabRow.addView(tabButton)
            tabRow.addView(closeBtn)
            rootLayout.addView(tabRow)
        }

        val newTabButton = MaterialButton(requireContext()).apply {
            text = "+ New Tab"
            shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setAllCorners(CornerFamily.ROUNDED, 48f)
                .build()

            // Forces the New Tab button to span the entire width of the container
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, dpToPx(8), 0, 0)
            }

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
                onNewTabClicked()
                dismiss()
            }
        }

        rootLayout.addView(newTabButton)

        return rootLayout
    }
}