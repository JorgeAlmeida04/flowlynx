package com.flowlynx.browser.tabs

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.DragEvent
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel
import com.flowlynx.browser.storage.SafeNavigationUrl

// Notice we use BottomSheetDialogFragment here!
class TabsSheet(
    private val tabs: List<Tab>, // We pass the list of tabs in!
    private val onTabSelected: (Int) -> Unit, // A callback for when a tab is clicked
    private val onNewTabClicked: () -> Unit, // A callback for the "New Tab" button
    private val onTabClosed: (Int) -> Unit,
    private val onTabDuplicated: (Int) -> Unit = {},
    private val onTabMoved: (Int, Int) -> Unit = { _, _ -> },
    private val onCloseAllClicked: () -> Unit = {},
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

        val visible = tabs.mapIndexedNotNull { index, tab ->
            if (tab.pendingDelete || tab.pendingDismiss) null else index to tab
        }

        for ((position, entry) in visible.withIndex()) {
            val (index, tab) = entry
            val baseLabel = if (tab.title.isEmpty()) {
                if (tab.currentUrl.isEmpty()) {
                    "New Tab"
                } else {
                    // Never show raw URLs (query/fragment); domain labels only.
                    val domain = SafeNavigationUrl.domainLabel(
                        SafeNavigationUrl.produce(tab.currentUrl),
                    )
                    if (domain.isEmpty()) "New Tab" else domain
                }
            } else {
                tab.title
            }
            // Residency is separate from recovery quality: suspended tabs name
            // what will happen (restore vs reload); fresh tabs with no
            // recovery info get no suffix. TalkBack mirrors the visible label.
            val qualitySuffix = ResidentPoolPolicy.suspendLabelSuffix(
                tab.session != null,
                tab.recoveryQuality,
            ).ifEmpty {
                if (tab.session != null) {
                    when (tab.recoveryQuality) {
                        com.flowlynx.browser.recovery.RecoveryQuality.CHECKPOINT -> " \u2022 Restoring"
                        com.flowlynx.browser.recovery.RecoveryQuality.RELOAD_ONLY -> " \u2022 Reloading"
                        else -> ""
                    }
                } else {
                    ""
                }
            }
            val label = baseLabel + qualitySuffix

            val tabRow = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL // Centers the buttons vertically within the row
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(0, 0, 0, dpToPx(8)) // Spacing between the rows
                }
                // Drop target for drag-handle reorder.
                setOnDragListener { _, event ->
                    if (event.action == DragEvent.ACTION_DROP) {
                        val from = try {
                            event.clipData.getItemAt(0).text.toString().toInt()
                        } catch (_: Exception) {
                            -1
                        }
                        if (from != -1 && from != position) {
                            onTabMoved(from, position)
                            dismiss()
                        }
                        true
                    } else {
                        event.action == DragEvent.ACTION_DRAG_STARTED ||
                            event.action == DragEvent.ACTION_DRAG_ENTERED ||
                            event.action == DragEvent.ACTION_DRAG_LOCATION ||
                            event.action == DragEvent.ACTION_DRAG_ENDED
                    }
                }
            }

            val dragHandle = MaterialButton(requireContext()).apply {
                text = "⠿"
                contentDescription = "Reorder tab $label. Use move up or down to reorder."
                tooltipText = contentDescription
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48)).apply {
                    setMargins(0, 0, dpToPx(4), 0)
                }
                setOnLongClickListener { view ->
                    val data = ClipData.newPlainText("tab-position", position.toString())
                    view.startDragAndDrop(data, View.DragShadowBuilder(tabRow), null, 0)
                    true
                }
            }

            val tabButton = MaterialButton(requireContext()).apply {
                text = label
                contentDescription = "Select tab $label"

                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()

                // WEIGHT = 1f: This makes the tab button expand to fill all remaining horizontal space
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply {
                    setMargins(0, 0, dpToPx(4), 0) // Space between the Tab button and action buttons
                }

                setOnClickListener {
                    onTabSelected(index)
                    dismiss()
                }
            }

            val duplicateBtn = MaterialButton(requireContext()).apply {
                text = "⧉"
                contentDescription = "Duplicate tab $label"
                tooltipText = contentDescription
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
                layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48)).apply {
                    setMargins(0, 0, dpToPx(4), 0)
                }
                setOnClickListener {
                    onTabDuplicated(index)
                    dismiss()
                }
            }

            val moveUpBtn = MaterialButton(requireContext()).apply {
                text = "↑"
                contentDescription = "Move tab $label up"
                tooltipText = contentDescription
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
                isEnabled = position > 0
                layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48)).apply {
                    setMargins(0, 0, dpToPx(4), 0)
                }
                setOnClickListener {
                    if (position > 0) {
                        onTabMoved(position, position - 1)
                        dismiss()
                    }
                }
            }

            val moveDownBtn = MaterialButton(requireContext()).apply {
                text = "↓"
                contentDescription = "Move tab $label down"
                tooltipText = contentDescription
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
                isEnabled = position < visible.size - 1
                layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48)).apply {
                    setMargins(0, 0, dpToPx(4), 0)
                }
                setOnClickListener {
                    if (position < visible.size - 1) {
                        onTabMoved(position, position + 1)
                        dismiss()
                    }
                }
            }

            val closeBtn = MaterialButton(requireContext()).apply {
                text = "X"
                contentDescription = "Close tab $label"
                tooltipText = contentDescription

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

            tabRow.addView(dragHandle)
            tabRow.addView(tabButton)
            tabRow.addView(duplicateBtn)
            tabRow.addView(moveUpBtn)
            tabRow.addView(moveDownBtn)
            tabRow.addView(closeBtn)
            rootLayout.addView(tabRow)
        }

        val newTabButton = MaterialButton(requireContext()).apply {
            text = "+ New Tab"
            contentDescription = "Create a new tab"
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

        // Close All overflow row: active workspace only. Dismisses every
        // visible entry as one rolling batch behind the single Undo snackbar.
        if (visible.isNotEmpty()) {
            val closeAllButton = MaterialButton(requireContext()).apply {
                text = "Close All"
                contentDescription = "Close all tabs in this workspace"
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(0, dpToPx(8), 0, 0)
                }
                setOnClickListener {
                    onCloseAllClicked()
                    dismiss()
                }
            }
            rootLayout.addView(closeAllButton)
        }

        return rootLayout
    }
}
