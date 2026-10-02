package com.flowlynx.browser.workspaces

import android.annotation.SuppressLint
import android.content.ClipData
import android.os.Bundle
import android.text.InputType
import android.view.DragEvent
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel

/**
 * Full workspace management surface built inside the existing sheet: switch,
 * in-sheet create, rename/emoji edit, drag plus Move Up/Down reorder, and
 * confirmed deletion.
 *
 * No stacked modals: the editor and the delete confirmation expand inline
 * inside this same sheet, and Cancel preserves prior values. Invalid
 * label/emoji input shows an accessible error and saves nothing.
 */
class WorkspaceSheet(
    private val workspaces: List<Workspace>,
    private val activeWorkspaceIndex: Int,
    private val onWorkspaceSwitched: (Int) -> Unit,
    private val onNewWorkspaceClicked: () -> Unit,
    private val onCreateWorkspace: (String, String) -> Unit = { _, _ -> onNewWorkspaceClicked() },
    private val onRenameWorkspace: (Int, String, String) -> Unit = { _, _, _ -> },
    private val onMoveWorkspace: (Int, Int) -> Unit = { _, _ -> },
    private val onDeleteWorkspace: (Int) -> Unit = {},
) : BottomSheetDialogFragment() {

    /** Row currently expanded into the inline editor; -1 means none. */
    private var editingPosition: Int = -1

    /** Row currently expanded into the inline delete confirmation; -1 means none. */
    private var confirmingPosition: Int = -1

    /** Inline creator visibility. */
    private var creating: Boolean = false

    @SuppressLint("ResourceType")
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        density = resources.displayMetrics.density
        scrollView = ScrollView(requireContext())
        rootLayout = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dpToPx(16)
            setPadding(pad, pad, pad, pad)
        }
        scrollView!!.addView(rootLayout)
        populate()
        return scrollView!!
    }

    private var density: Float = 1f
    private var scrollView: ScrollView? = null
    private var rootLayout: LinearLayout? = null

    private fun dpToPx(dp: Int): Int = (dp * density).toInt()

    private fun populate() {
        val root = rootLayout ?: return
        val ctx = runCatching { requireContext() }.getOrNull() ?: return
        root.removeAllViews()

        val workspaceTitle = TextView(ctx).apply {
            text = "Workspaces"
            textSize = 16f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, 0, 0, dpToPx(8))
        }
        root.addView(workspaceTitle)

        val visibleCount = workspaces.size
        for ((position, workspace) in workspaces.withIndex()) {
            root.addView(
                workspaceRow(position, workspace, visibleCount, ::dpToPx),
            )
            if (position == editingPosition) {
                root.addView(editorView(position, workspace, ::dpToPx))
            }
            if (position == confirmingPosition) {
                root.addView(confirmDeleteView(position, workspace, ::dpToPx))
            }
        }

        if (creating) {
            root.addView(editorView(-1, null, ::dpToPx))
        } else {
            val newWorkspaceBtn = MaterialButton(ctx).apply {
                text = "+ New workspace"
                contentDescription = "Create a new workspace"
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                insetTop = 0
                insetBottom = 0
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    setMargins(0, dpToPx(8), 0, 0)
                }
                setOnClickListener {
                    creating = true
                    editingPosition = -1
                    confirmingPosition = -1
                    refresh()
                }
            }
            root.addView(newWorkspaceBtn)
        }
    }

    private fun workspaceRow(
        position: Int,
        workspace: Workspace,
        visibleCount: Int,
        dpToPx: (Int) -> Int,
    ): View {
        val label = rowLabel(position, workspace)
        val row = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                setMargins(0, 0, 0, dpToPx(8))
            }
            setOnDragListener { _, event ->
                if (event.action == DragEvent.ACTION_DROP) {
                    val from = try {
                        event.clipData.getItemAt(0).text.toString().toInt()
                    } catch (_: Exception) {
                        -1
                    }
                    if (from != -1 && from != position) {
                        onMoveWorkspace(from, position)
                        refresh()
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

        val dragHandle = smallButton("⠿", "Reorder workspace $label. Use move up or down to reorder.", dpToPx).apply {
            setOnLongClickListener { view ->
                val data = ClipData.newPlainText("workspace-position", position.toString())
                view.startDragAndDrop(data, View.DragShadowBuilder(row), null, 0)
                true
            }
        }

        val selectButton = MaterialButton(requireContext()).apply {
            text = label
            contentDescription = if (position == activeWorkspaceIndex) {
                "Selected workspace $label"
            } else {
                "Switch to workspace $label"
            }
            alpha = if (position == activeWorkspaceIndex) 1.0f else 0.85f
            shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setAllCorners(CornerFamily.ROUNDED, 48f)
                .build()
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, dpToPx(4), 0)
            }
            setOnClickListener {
                onWorkspaceSwitched(position)
                dismiss()
            }
        }

        val moveUpBtn = smallButton(
            "↑",
            "Move workspace $label up",
            dpToPx,
            enabled = position > 0,
        ).apply {
            setOnClickListener {
                if (position > 0) {
                    onMoveWorkspace(position, position - 1)
                    refresh()
                }
            }
        }

        val moveDownBtn = smallButton(
            "↓",
            "Move workspace $label down",
            dpToPx,
            enabled = position < visibleCount - 1,
        ).apply {
            setOnClickListener {
                if (position < visibleCount - 1) {
                    onMoveWorkspace(position, position + 1)
                    refresh()
                }
            }
        }

        val editBtn = smallButton("✎", "Edit workspace $label", dpToPx).apply {
            setOnClickListener {
                editingPosition = if (editingPosition == position) -1 else position
                confirmingPosition = -1
                creating = false
                refresh()
            }
        }

        val deleteBtn = smallButton("🗑", "Delete workspace $label", dpToPx).apply {
            setOnClickListener {
                confirmingPosition = if (confirmingPosition == position) -1 else position
                editingPosition = -1
                creating = false
                refresh()
            }
        }

        row.addView(dragHandle)
        row.addView(selectButton)
        row.addView(moveUpBtn)
        row.addView(moveDownBtn)
        row.addView(editBtn)
        row.addView(deleteBtn)
        return row
    }

    private fun editorView(position: Int, workspace: Workspace?, dpToPx: (Int) -> Int): View {
        val isCreate = position == -1
        val editor = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                setMargins(0, 0, 0, dpToPx(8))
            }
            setPadding(dpToPx(8), dpToPx(8), dpToPx(8), dpToPx(8))
        }

        val nameInput = EditText(requireContext()).apply {
            hint = "Workspace name"
            contentDescription = if (isCreate) "New workspace name" else "Workspace name"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setText(if (isCreate) "" else workspace?.name.orEmpty())
            setSingleLine(true)
        }
        val emojiInput = EditText(requireContext()).apply {
            hint = "Emoji (optional)"
            contentDescription = if (isCreate) "New workspace emoji, optional" else "Workspace emoji, optional"
            inputType = InputType.TYPE_CLASS_TEXT
            setText(if (isCreate) "" else workspace?.emoji.orEmpty())
            setSingleLine(true)
        }
        val errorView = TextView(requireContext()).apply {
            visibility = View.GONE
            setPadding(0, dpToPx(4), 0, dpToPx(4))
        }

        val buttonRow = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val cancelBtn = MaterialButton(requireContext()).apply {
            text = "Cancel"
            contentDescription = "Cancel without saving"
            insetTop = 0
            insetBottom = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                setMargins(0, 0, dpToPx(8), 0)
            }
            setOnClickListener {
                // Cancel preserves prior values: collapse without saving.
                editingPosition = -1
                creating = false
                refresh()
            }
        }
        val saveBtn = MaterialButton(requireContext()).apply {
            text = if (isCreate) "Create" else "Save"
            contentDescription = if (isCreate) "Create workspace" else "Save workspace changes"
            insetTop = 0
            insetBottom = 0
            setOnClickListener {
                val name = nameInput.text?.toString().orEmpty()
                val emoji = emojiInput.text?.toString().orEmpty()
                val error = WorkspaceManager.validateWorkspaceInput(name, emoji)
                if (error != null) {
                    errorView.text = error
                    errorView.contentDescription = error
                    errorView.visibility = View.VISIBLE
                    return@setOnClickListener
                }
                if (isCreate) {
                    onCreateWorkspace(name.trim(), emoji.trim())
                } else {
                    onRenameWorkspace(position, name.trim(), emoji.trim())
                }
                dismiss()
            }
        }
        buttonRow.addView(cancelBtn)
        buttonRow.addView(saveBtn)

        editor.addView(nameInput)
        editor.addView(emojiInput)
        editor.addView(errorView)
        editor.addView(buttonRow)
        return editor
    }

    private fun confirmDeleteView(position: Int, workspace: Workspace, dpToPx: (Int) -> Int): View {
        val label = rowLabel(position, workspace)
        val box = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                setMargins(0, 0, 0, dpToPx(8))
            }
            setPadding(dpToPx(8), dpToPx(8), dpToPx(8), dpToPx(8))
        }
        val prompt = "Delete workspace $label and all its tabs? This cannot be undone."
        box.addView(
            TextView(requireContext()).apply {
                text = prompt
                contentDescription = prompt
            },
        )
        val buttonRow = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val cancelBtn = MaterialButton(requireContext()).apply {
            text = "Cancel"
            contentDescription = "Cancel deletion"
            insetTop = 0
            insetBottom = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                setMargins(0, 0, dpToPx(8), 0)
            }
            setOnClickListener {
                // Cancel preserves all state.
                confirmingPosition = -1
                refresh()
            }
        }
        val deleteBtn = MaterialButton(requireContext()).apply {
            text = "Delete"
            contentDescription = "Confirm deletion of workspace $label"
            insetTop = 0
            insetBottom = 0
            setOnClickListener {
                onDeleteWorkspace(position)
                dismiss()
            }
        }
        buttonRow.addView(cancelBtn)
        buttonRow.addView(deleteBtn)
        box.addView(buttonRow)
        return box
    }

    private fun rowLabel(position: Int, workspace: Workspace): String {
        val count = workspace.tabs.count { !it.pendingDelete && !it.pendingDismiss }
        val selected = if (position == activeWorkspaceIndex) "selected" else "not selected"
        val emoji = workspace.emoji.ifEmpty { "•" }
        val name = workspace.name.ifEmpty { "Untitled" }
        return "$emoji $name · $count tabs · standard · $selected"
    }

    private fun smallButton(
        text: String,
        description: String,
        dpToPx: (Int) -> Int,
        enabled: Boolean = true,
    ): MaterialButton = MaterialButton(requireContext()).apply {
        this.text = text
        contentDescription = description
        tooltipText = description
        isEnabled = enabled
        isFocusable = true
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
    }

    private fun refresh() {
        // Rebuild in place: single sheet, no stacked modals, prior values
        // preserved on Cancel (nothing is saved until Save/Create validates).
        populate()
    }
}
