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
import android.widget.HorizontalScrollView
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
    private val onCreateWorkspace: (String, String, String) -> Unit = { _, _, _ -> onNewWorkspaceClicked() },
    private val onRenameWorkspace: (Int, String, String, String) -> Unit = { _, _, _, _ -> },
    private val onMoveWorkspace: (Int, Int) -> Unit = { _, _ -> },
    private val onDeleteWorkspace: (Int) -> Boolean = { true },
    private val onCreatePrivateWorkspace: (String, String, String) -> Unit = { _, _, _ -> },
    private val onClosePrivateWorkspace: (Int) -> Boolean = { true },
) : BottomSheetDialogFragment() {

    /** Row currently expanded into the inline editor; -1 means none. */
    private var editingPosition: Int = -1

    /** Row currently expanded into the inline delete confirmation; -1 means none. */
    private var confirmingPosition: Int = -1

    /** Inline creator visibility. */
    private var creating: Boolean = false

    /** Inline private creator visibility (separate from standard, no stacked modals). */
    private var creatingPrivate: Boolean = false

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
            // Graphite-purple lifetime notice stays visible under private rows.
            if (workspace.isPrivate) {
                root.addView(
                    TextView(ctx).apply {
                        text = WorkspaceManager.PRIVATE_LIFETIME_NOTICE
                        contentDescription = WorkspaceManager.PRIVATE_LIFETIME_NOTICE
                        textSize = 12f
                        setPadding(dpToPx(52), 0, 0, dpToPx(8))
                    },
                )
            }
            if (position == editingPosition) {
                root.addView(editorView(position, workspace, ::dpToPx))
            }
            if (position == confirmingPosition) {
                root.addView(confirmDeleteView(position, workspace, ::dpToPx))
            }
        }

        if (creating) {
            root.addView(editorView(-1, null, ::dpToPx, isPrivateCreate = false))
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
                    creatingPrivate = false
                    editingPosition = -1
                    confirmingPosition = -1
                    refresh()
                }
            }
            root.addView(newWorkspaceBtn)
        }

        if (creatingPrivate) {
            root.addView(editorView(-1, null, ::dpToPx, isPrivateCreate = true))
        } else {
            val newPrivateBtn = MaterialButton(ctx).apply {
                text = "\uD83D\uDD12 New private workspace"
                contentDescription = "Create a new private workspace. Tabs exist only in memory."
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
                    creatingPrivate = true
                    creating = false
                    editingPosition = -1
                    confirmingPosition = -1
                    refresh()
                }
            }
            root.addView(newPrivateBtn)
        }
    }

    private fun workspaceRow(
        position: Int,
        workspace: Workspace,
        visibleCount: Int,
        dpToPx: (Int) -> Int,
    ): View {
        val data = rowData(position, workspace)
        val label = WorkspaceManager.sheetRowLabel(data)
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
            contentDescription = WorkspaceManager.sheetSelectDescription(data, label)
            alpha = if (position == activeWorkspaceIndex) 1.0f else 0.85f
            shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setAllCorners(CornerFamily.ROUNDED, 48f)
                .build()
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, dpToPx(4), 0)
            }
            // Graphite-purple private chrome: distinct stroke + tint while
            // reusing the same row/drag/Move Up/Down pattern.
            if (workspace.isPrivate) {
                val night = (resources.configuration.uiMode and
                    android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
                val privateStroke = if (night) 0xFFCFBCFF.toInt() else 0xFF65558F.toInt()
                strokeWidth = (2 * resources.displayMetrics.density).toInt()
                setStrokeColor(android.content.res.ColorStateList.valueOf(privateStroke))
            } else if (!com.flowlynx.browser.workspaces.WorkspaceTheme.isSystemTheme(workspace.theme)) {
                // Custom tint pill: container tint so the row previews the saved palette.
                try {
                    val night = (resources.configuration.uiMode and
                        android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                        android.content.res.Configuration.UI_MODE_NIGHT_YES
                    val tint = com.flowlynx.ui.theme.containerTintForTheme(
                        workspace.theme, false, night,
                    )
                    backgroundTintList = android.content.res.ColorStateList.valueOf(tint)
                } catch (_: Exception) {
                }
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
                creatingPrivate = false
                refresh()
            }
        }

        val deleteDescription = if (workspace.isPrivate) "Close private workspace $label" else "Delete workspace $label"
        val deleteBtn = smallButton("🗑", deleteDescription, dpToPx).apply {
            setOnClickListener {
                confirmingPosition = if (confirmingPosition == position) -1 else position
                editingPosition = -1
                creating = false
                creatingPrivate = false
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

    private fun editorView(
        position: Int,
        workspace: Workspace?,
        dpToPx: (Int) -> Int,
        isPrivateCreate: Boolean = false,
    ): View {
        val isCreate = position == -1
        var draftTheme: String = if (isCreate) {
            WorkspaceTheme.THEME_SYSTEM
        } else {
            WorkspaceManager.sanitizeTheme(workspace?.theme)
        }
        val editor = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                setMargins(0, 0, 0, dpToPx(8))
            }
            setPadding(dpToPx(16), dpToPx(16), dpToPx(16), dpToPx(16))
            // In-sheet customizer slot: surface-container-high, lg radius,
            // outline-variant border, 16dp padding (native dp mapping).
            try {
                backgroundTintList = android.content.res.ColorStateList.valueOf(
                    com.flowlynx.ui.theme.containerTintForTheme(
                        draftTheme,
                        workspace?.isPrivate == true || isPrivateCreate,
                        isDarkUi(),
                    ),
                )
            } catch (_: Exception) {
            }
        }

        if (isPrivateCreate) {
            val notice = WorkspaceManager.PRIVATE_LIFETIME_NOTICE
            editor.addView(
                TextView(requireContext()).apply {
                    text = "\uD83D\uDD12 Private workspace — $notice"
                    contentDescription = "Private workspace. $notice"
                    textSize = 13f
                    setPadding(0, 0, 0, dpToPx(4))
                },
            )
        }

        val nameInput = EditText(requireContext()).apply {
            hint = "Workspace name"
            contentDescription = if (isCreate) {
                if (isPrivateCreate) "New private workspace name" else "New workspace name"
            } else {
                "Workspace name"
            }
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setText(if (isCreate) "" else workspace?.name.orEmpty())
            setSingleLine(true)
            minimumHeight = dpToPx(48)
        }
        val emojiInput = EditText(requireContext()).apply {
            hint = "Emoji (optional)"
            contentDescription = if (isCreate) {
                if (isPrivateCreate) "New private workspace emoji, optional"
                else "New workspace emoji, optional"
            } else {
                "Workspace emoji, optional"
            }
            inputType = InputType.TYPE_CLASS_TEXT
            setText(if (isCreate) "" else workspace?.emoji.orEmpty())
            setSingleLine(true)
            minimumHeight = dpToPx(48)
        }
        val errorView = TextView(requireContext()).apply {
            visibility = View.GONE
            setPadding(0, dpToPx(4), 0, dpToPx(4))
        }

        // --- Tint preset row (System + DESIGN presets). ---
        val presetRow = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val hexInput = EditText(requireContext()).apply {
            hint = "System or #RRGGBB"
            contentDescription = "Workspace tint. Enter System or a hex color like #7B2CBF."
            inputType = InputType.TYPE_CLASS_TEXT
            setText(draftTheme)
            setSingleLine(true)
            minimumHeight = dpToPx(48)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val statusView = TextView(requireContext()).apply {
            textSize = 13f
            setPadding(0, dpToPx(4), 0, dpToPx(4))
        }
        val previewRow = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val pillPreview = TextView(requireContext()).apply {
            textSize = 14f
            setPadding(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(8))
            layoutParams = LinearLayout.LayoutParams(0, dpToPx(48), 1f).apply {
                setMargins(0, 0, dpToPx(4), 0)
            }
        }
        val toolbarPreview = View(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(0, dpToPx(48), 1f).apply {
                setMargins(0, 0, dpToPx(4), 0)
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            isFocusable = true
        }
        val sheetPreview = View(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(0, dpToPx(48), 1f)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            isFocusable = true
        }
        previewRow.addView(pillPreview)
        previewRow.addView(toolbarPreview)
        previewRow.addView(sheetPreview)

        fun refreshTintUi() {
            val invalidTint = !WorkspaceTheme.isSystemTheme(draftTheme) &&
                !WorkspaceTheme.isValidHex(draftTheme)
            if (invalidTint) {
                val invalidMsg = "Invalid tint — ${WorkspaceManager.ERROR_BAD_THEME}"
                statusView.text = invalidMsg
                statusView.contentDescription =
                    "Workspace tint. Invalid tint ${draftTheme.trim()}. ${WorkspaceManager.ERROR_BAD_THEME}"
                pillPreview.text = "${emojiInput.text?.toString().ifNullOrBlank("•")} " +
                    "${nameInput.text?.toString().ifNullOrBlank("Preview")} · pill"
                pillPreview.contentDescription = "Pill preview. Invalid tint."
                return
            }
            val light = WorkspaceTheme.deriveSurfaces(draftTheme, false)
            val dark = WorkspaceTheme.deriveSurfaces(draftTheme, true)
            val lightLabel = "Light " + WorkspaceTheme.statusLabel(draftTheme, false)
            val darkLabel = "Dark " + WorkspaceTheme.statusLabel(draftTheme, true)
            statusView.text = "$lightLabel\n$darkLabel"
            statusView.contentDescription =
                "Workspace tint. $lightLabel. $darkLabel. " +
                    "Failing contrast blocks saving until Auto-Fix passes."
            val previewSurfaces = if (isDarkUi()) dark else light
            val bothVerdicts =
                "Light ${WorkspaceManager.themeStatusLabel(draftTheme, false)}. " +
                    "Dark ${WorkspaceManager.themeStatusLabel(draftTheme, true)}"
            pillPreview.text = "${emojiInput.text?.toString().ifNullOrBlank("•")} " +
                "${nameInput.text?.toString().ifNullOrBlank("Preview")} · pill"
            pillPreview.contentDescription = "Pill preview. $bothVerdicts"
            try {
                pillPreview.backgroundTintList =
                    android.content.res.ColorStateList.valueOf(previewSurfaces.container)
                pillPreview.setTextColor(previewSurfaces.onContainer)
                toolbarPreview.backgroundTintList =
                    android.content.res.ColorStateList.valueOf(previewSurfaces.primary)
                toolbarPreview.contentDescription = "Toolbar preview. $bothVerdicts"
                sheetPreview.backgroundTintList =
                    android.content.res.ColorStateList.valueOf(previewSurfaces.container)
                sheetPreview.contentDescription = "Sheet preview. $bothVerdicts"
            } catch (_: Exception) {
            }
        }

        for (preset in WorkspaceTheme.PRESETS) {
            val label = if (WorkspaceTheme.isSystemTheme(preset)) "System" else preset
            presetRow.addView(
                MaterialButton(requireContext()).apply {
                    text = label
                    contentDescription = "Tint preset $label. " +
                        "Light ${WorkspaceManager.themeStatusLabel(preset, false)}. " +
                        "Dark ${WorkspaceManager.themeStatusLabel(preset, true)}"
                    insetTop = 0
                    insetBottom = 0
                    minimumHeight = dpToPx(48)
                    setOnClickListener {
                        draftTheme = WorkspaceManager.sanitizeTheme(preset)
                        hexInput.setText(draftTheme)
                        refreshTintUi()
                    }
                },
            )
        }

        val autoFixBtn = MaterialButton(requireContext()).apply {
            text = "Auto-Fix to Accessible Tone"
            contentDescription = "Auto-fix tint to an accessible tone meeting 4.5 to 1 body and 3 to 1 large contrast"
            insetTop = 0
            insetBottom = 0
            minimumHeight = dpToPx(48)
            setOnClickListener {
                if (WorkspaceTheme.isSystemTheme(hexInput.text?.toString())) return@setOnClickListener
                draftTheme = WorkspaceTheme.autoFixToAccessibleTone(
                    WorkspaceTheme.normalizeHex(hexInput.text?.toString())
                        ?: WorkspaceTheme.SIGNATURE_LIGHT_PRIMARY_HEX,
                )
                hexInput.setText(draftTheme)
                refreshTintUi()
            }
        }

        hexInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) {
                val raw = s?.toString().orEmpty()
                draftTheme = if (WorkspaceTheme.isSystemTheme(raw)) {
                    WorkspaceTheme.THEME_SYSTEM
                } else {
                    WorkspaceTheme.normalizeHex(raw) ?: raw.trim()
                }
                refreshTintUi()
            }
        })
        // Keep the pill preview label in sync with the name/emoji fields.
        val labelWatcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) = refreshTintUi()
        }
        nameInput.addTextChangedListener(labelWatcher)
        emojiInput.addTextChangedListener(labelWatcher)

        val buttonRow = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val cancelBtn = MaterialButton(requireContext()).apply {
            text = "Cancel"
            contentDescription = "Cancel without saving"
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
                // Cancel preserves prior values: collapse without saving.
                editingPosition = -1
                creating = false
                creatingPrivate = false
                refresh()
            }
        }
        val saveBtn = MaterialButton(requireContext()).apply {
            text = if (isCreate) "Create" else "Save"
            contentDescription = if (isCreate) {
                if (isPrivateCreate) "Create private workspace" else "Create workspace"
            } else {
                "Save workspace changes"
            }
            insetTop = 0
            insetBottom = 0
            minimumHeight = dpToPx(48)
            setOnClickListener {
                val name = nameInput.text?.toString().orEmpty()
                val emoji = emojiInput.text?.toString().orEmpty()
                val rawTheme = hexInput.text?.toString().orEmpty()
                val error = WorkspaceManager.validateWorkspaceInputWithTheme(name, emoji, rawTheme)
                if (error != null) {
                    errorView.text = error
                    errorView.contentDescription = error
                    errorView.visibility = View.VISIBLE
                    return@setOnClickListener
                }
                val finalTheme = WorkspaceManager.sanitizeTheme(rawTheme)
                // Save blocked while body < 4.5:1 or large/icons < 3:1 (both modes).
                if (!WorkspaceTheme.isSystemTheme(finalTheme)) {
                    if (!WorkspaceTheme.passesGate(finalTheme, false) ||
                        !WorkspaceTheme.passesGate(finalTheme, true)
                    ) {
                        val msg = "Contrast fails WCAG-AA — Light ${WorkspaceTheme.statusLabel(finalTheme, false)}; " +
                            "Dark ${WorkspaceTheme.statusLabel(finalTheme, true)}. Use Auto-Fix."
                        errorView.text = msg
                        errorView.contentDescription = msg
                        errorView.visibility = View.VISIBLE
                        return@setOnClickListener
                    }
                }
                if (isCreate) {
                    if (isPrivateCreate) {
                        onCreatePrivateWorkspace(name.trim(), emoji.trim(), finalTheme)
                    } else {
                        onCreateWorkspace(name.trim(), emoji.trim(), finalTheme)
                    }
                } else {
                    onRenameWorkspace(position, name.trim(), emoji.trim(), finalTheme)
                }
                dismiss()
            }
        }
        buttonRow.addView(cancelBtn)
        buttonRow.addView(saveBtn)

        editor.addView(nameInput)
        editor.addView(emojiInput)
        editor.addView(
            HorizontalScrollView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                isFillViewport = true
                addView(presetRow)
            },
        )
        editor.addView(hexInput)
        editor.addView(autoFixBtn)
        editor.addView(statusView)
        editor.addView(previewRow)
        editor.addView(errorView)
        editor.addView(buttonRow)
        refreshTintUi()
        return editor
    }

    private fun isDarkUi(): Boolean = try {
        (requireContext().resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
    } catch (_: Exception) {
        false
    }

    private fun CharSequence?.ifNullOrBlank(fallback: String): String {
        val s = this?.toString().orEmpty()
        return s.ifBlank { fallback }
    }

    private fun confirmDeleteView(position: Int, workspace: Workspace, dpToPx: (Int) -> Int): View {
        val label = rowLabel(position, workspace)
        val isPrivate = workspace.isPrivate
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
        val prompt = if (isPrivate) {
            "Close private workspace $label? ${WorkspaceManager.PRIVATE_LIFETIME_NOTICE} This cannot be undone."
        } else {
            "Delete workspace $label and all its tabs? This cannot be undone."
        }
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
            contentDescription = if (isPrivate) "Cancel closing" else "Cancel deletion"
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
            text = if (workspace.isPrivate) "Close" else "Delete"
            contentDescription = if (workspace.isPrivate) {
                "Confirm closing of private workspace $label"
            } else {
                "Confirm deletion of workspace $label"
            }
            insetTop = 0
            insetBottom = 0
            setOnClickListener {
                val confirmed = if (workspace.isPrivate) {
                    onClosePrivateWorkspace(position)
                } else {
                    onDeleteWorkspace(position)
                }
                if (confirmed) dismiss()
            }
        }
        buttonRow.addView(cancelBtn)
        buttonRow.addView(deleteBtn)
        box.addView(buttonRow)
        return box
    }

    private fun rowLabel(position: Int, workspace: Workspace): String =
        WorkspaceManager.sheetRowLabel(rowData(position, workspace))

    /**
     * Data-only snapshot for the pure sheet row helpers: the selected tab's
     * residency + recovery quality drives the honest target preview without
     * new modals; TalkBack announces the state via the select description.
     */
    private fun rowData(position: Int, workspace: Workspace): WorkspaceManager.SheetRowData {
        val target = workspace.activeTabOrNull()
        return WorkspaceManager.SheetRowData(
            name = workspace.name,
            emoji = workspace.emoji,
            visibleTabCount = workspace.tabs.count { !it.pendingDelete && !it.pendingDismiss },
            isPrivate = workspace.isPrivate,
            isSelected = position == activeWorkspaceIndex,
            hasTab = target != null,
            hasSession = target?.session != null,
            quality = target?.recoveryQuality,
        )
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
