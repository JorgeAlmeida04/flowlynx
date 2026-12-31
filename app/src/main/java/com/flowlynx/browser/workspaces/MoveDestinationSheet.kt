package com.flowlynx.browser.workspaces

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.flowlynx.browser.storage.SafeNavigationUrl
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel

/**
 * Single-surface Move destination picker (story 2.5).
 *
 * One sheet, no stacked modals: eligible destinations plus the account/reset
 * notice, with Cancel and Move in the same surface. The source is unchanged
 * until Move confirms. Blocked destinations show a copy-free readable
 * reason with Move disabled for that row. Same-workspace Move is disabled.
 */
class MoveDestinationSheet(
    private val sourceLabel: String,
    private val destinations: List<DestinationRow>,
    private val onConfirm: (String) -> Unit,
    private val onCancel: () -> Unit = {},
    private val titlePrefix: String = "Move",
    private val confirmLabel: String = "Move",
    private val cancelLabel: String = "Cancel",
    private val isCurrentOwner: () -> Boolean = { true },
) : BottomSheetDialogFragment() {

    data class DestinationRow(
        val workspaceId: String,
        val label: String,
        val blockReason: String?,
    )

    companion object {
        /** Build rows from workspaces with per-destination block reasons. */
        fun rowsFor(
            workspaces: List<Workspace>,
            sourceWorkspaceId: String,
            sourceIsPrivate: Boolean,
            sourceUrl: String,
        ): List<DestinationRow> {
            val hasSafe = SafeNavigationUrl.produce(sourceUrl) != null
            return workspaces.map { ws ->
                val emoji = ws.emoji.ifEmpty { "•" }
                val name = ws.name.ifEmpty { "Untitled" }
                val type = if (ws.isPrivate) WorkspaceManager.PRIVATE_BADGE else WorkspaceManager.STANDARD_BADGE
                DestinationRow(
                    workspaceId = ws.id.toString(),
                    label = "$emoji $name · $type",
                    blockReason = WorkspaceManager.moveBlockReason(
                        sameWorkspace = ws.id.toString() == sourceWorkspaceId,
                        sourceIsPrivate = sourceIsPrivate,
                        destIsPrivate = ws.isPrivate,
                        hasSafeUrl = hasSafe,
                    ),
                )
            }
        }

        /** Spec 3.5 prompt rows: standard workspaces only, no private Inbox. */
        fun externalRowsFor(workspaces: List<Workspace>): List<DestinationRow> =
            workspaces.filterNot { it.isPrivate }.map { ws ->
                val emoji = ws.emoji.ifEmpty { "•" }
                val name = ws.name.ifEmpty { "Untitled" }
                DestinationRow(
                    workspaceId = ws.id.toString(),
                    label = "$emoji $name · ${WorkspaceManager.STANDARD_BADGE}",
                    blockReason = null,
                )
            }
    }

    // Destinations may include private workspace names even for a standard source.
    // Enforce security on this dialog's own window before its rows compose.
    override fun onCreateDialog(savedInstanceState: Bundle?): android.app.Dialog =
        super.onCreateDialog(savedInstanceState).also {
            it.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }

    private var responded = false

    private fun cancelChoice() {
        if (responded || !isCurrentOwner()) return
        responded = true
        onCancel()
    }

    // Dialog cancellation is user Back/scrim/drag. Programmatic retirement uses
    // dismiss/remove and does not call onCancel, retaining an unchosen delivery.
    override fun onCancel(dialog: android.content.DialogInterface) {
        cancelChoice()
        super.onCancel(dialog)
    }

    private var selectedId: String? = null
    private var rootLayout: LinearLayout? = null
    private var density: Float = 1f

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        density = resources.displayMetrics.density
        val scroll = ScrollView(requireContext())
        val root = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dpToPx(16)
            setPadding(pad, pad, pad, pad)
        }
        rootLayout = root
        scroll.addView(root)
        populate()
        return scroll
    }

    override fun onDestroyView() {
        // Retained command callbacks may outlive this picker. Release its eager
        // row tree at retirement rather than retaining all destination controls.
        rootLayout?.removeAllViews()
        rootLayout = null
        super.onDestroyView()
    }

    override fun onStart() {
        super.onStart()
        val systemDark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        dialog?.window?.let { win ->
            win.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(win, false)
            androidx.core.view.WindowCompat.getInsetsController(win, win.decorView).apply {
                isAppearanceLightStatusBars = !systemDark
                isAppearanceLightNavigationBars = !systemDark
            }
        }
        (dialog as? com.google.android.material.bottomsheet.BottomSheetDialog)?.behavior?.apply {
            state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }
    }

    private fun dpToPx(dp: Int): Int = (dp * density).toInt()

    private fun populate() {
        val root = rootLayout ?: return
        val ctx = runCatching { requireContext() }.getOrNull() ?: return
        root.removeAllViews()

        root.addView(
            TextView(ctx).apply {
                text = "$titlePrefix $sourceLabel"
                contentDescription = "$titlePrefix $sourceLabel to another workspace"
                textSize = 16f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(0, 0, 0, dpToPx(4))
            },
        )
        root.addView(
            TextView(ctx).apply {
                text = WorkspaceManager.MOVE_RESET_NOTICE
                contentDescription = WorkspaceManager.MOVE_RESET_NOTICE
                textSize = 13f
                setPadding(0, 0, 0, dpToPx(8))
            },
        )
        if (destinations.isEmpty()) {
            root.addView(
                TextView(ctx).apply {
                    text = "No workspaces available."
                    contentDescription = "No workspaces available."
                },
            )
        } else if (destinations.none { it.blockReason == null }) {
            // No eligible destination: every row is blocked, so Move can
            // never enable. State this explicitly for TalkBack.
            root.addView(
                TextView(ctx).apply {
                    text = "No eligible destinations for this tab."
                    contentDescription = "No eligible destinations for this tab. Move is unavailable."
                    textSize = 13f
                    setPadding(0, 0, 0, dpToPx(8))
                },
            )
        }
        for (row in destinations) {
            val rowLayout = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    setMargins(0, 0, 0, dpToPx(8))
                }
            }
            val button = MaterialButton(ctx).apply {
                text = row.label
                contentDescription = if (row.blockReason != null) {
                    "${row.label}, ${row.blockReason}"
                } else if (row.workspaceId == selectedId) {
                    "Selected destination ${row.label}"
                } else {
                    "Move destination ${row.label}"
                }
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                isEnabled = row.blockReason == null
                alpha = if (row.blockReason == null) 1.0f else 0.5f
                strokeWidth = if (row.workspaceId == selectedId && row.blockReason == null) {
                    (2 * density).toInt()
                } else {
                    0
                }
                minimumHeight = dpToPx(48)
                setOnClickListener {
                    selectedId = row.workspaceId
                    populate()
                }
            }
            rowLayout.addView(button)
            if (row.blockReason != null) {
                rowLayout.addView(
                    TextView(ctx).apply {
                        text = row.blockReason
                        contentDescription = row.blockReason
                        textSize = 12f
                        setPadding(dpToPx(8), 0, 0, 0)
                    },
                )
            }
            root.addView(rowLayout)
            // Expose state text for TalkBack/visibility without color alone.
            if (row.blockReason == null && row.workspaceId == selectedId) {
                root.addView(
                    TextView(ctx).apply {
                        text = "Selected: ${row.label}"
                        contentDescription = "Selected destination ${row.label}"
                        textSize = 12f
                        setPadding(0, 0, 0, dpToPx(4))
                    },
                )
            }
        }

        val buttonRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val cancelBtn = MaterialButton(ctx).apply {
            text = cancelLabel
            contentDescription = "$cancelLabel without changing anything"
            insetTop = 0
            insetBottom = 0
            minimumHeight = dpToPx(48)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                setMargins(0, 0, dpToPx(8), 0)
            }
            setOnClickListener {
                cancelChoice()
                dismiss()
            }
        }
        val moveBtn = MaterialButton(ctx).apply {
            text = confirmLabel
            contentDescription = "Confirm $confirmLabel to the selected workspace"
            insetTop = 0
            insetBottom = 0
            minimumHeight = dpToPx(48)
            isEnabled = selectedId != null &&
                destinations.any { it.workspaceId == selectedId && it.blockReason == null }
            setOnClickListener {
                if (responded || !isCurrentOwner()) return@setOnClickListener
                val id = selectedId ?: return@setOnClickListener
                responded = true
                onConfirm(id)
                dismiss()
            }
        }
        buttonRow.addView(cancelBtn)
        buttonRow.addView(moveBtn)
        root.addView(buttonRow)
    }
}
