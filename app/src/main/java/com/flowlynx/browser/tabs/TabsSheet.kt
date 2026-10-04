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
import android.widget.TextView
import com.flowlynx.browser.recovery.RecoveryQuality
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.storage.SafeNavigationUrl
import com.flowlynx.browser.workspaces.WorkspaceManager
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel

/**
 * Tab management surface (story 2.5): owned-tab rows with Pin/Unpin,
 * single-tab Move, inline destination recovery (Will reload / Reloading /
 * Couldn't load + Retry), a shared Pinned section referencing original tabs,
 * and an explicit `Select tabs` batch mode with highlighted rows.
 *
 * Selection is transient, keyed by stable tab UUIDs, never persisted.
 * Shared pins open the original owner tab; they are never batch candidates.
 */
class TabsSheet(
    private val tabs: List<Tab>, // We pass the list of tabs in!
    private val onTabSelected: (Int) -> Unit, // A callback for when a tab is clicked
    private val onNewTabClicked: () -> Unit, // A callback for the "New Tab" button
    private val onTabClosed: (Int) -> Unit,
    private val onTabDuplicated: (Int) -> Unit = {},
    private val onTabMoved: (Int, Int) -> Unit = { _, _ -> },
    private val onCloseAllClicked: () -> Unit = {},
    private val onPinTab: (Int) -> Unit = {},
    private val onUnpinTab: (Int) -> Unit = {},
    private val onRetryTab: (Int) -> Unit = {},
    private val onMoveSingleRequest: (Int) -> Unit = {},
    private val onMoveBatchRequest: (List<Int>) -> Unit = {},
    private val pinnedEntries: List<WorkspaceManager.SharedPinEntry> = emptyList(),
    private val onOpenPin: (String) -> Unit = {},
    private val isPrivateWorkspace: Boolean = false,
    initialSwitcherMode: String = AppPreferences.DEFAULT_TAB_SWITCHER_MODE,
    private val activeTabId: String? = null,
    private val onSwitcherModeChanged: (String) -> Unit = {},
    private val onDismissed: () -> Unit = {},
) : BottomSheetDialogFragment() {

    /**
     * Spec 4.1 dual-mode state: global Compact List / Visual Cards choice,
     * sanitized on init (unknown/blank -> COMPACT_LIST). Selection anchors
     * ([selectedIds], [selectionMode]) are never cleared by a mode toggle.
     */
    private var switcherMode: String =
        AppPreferences.sanitizeTabSwitcherMode(initialSwitcherMode)

    companion object {
        /** Cross-fade budget: <=100 ms, 0 ms under reduced motion. */
        const val CROSSFADE_MS = 80L

        fun crossfadeDurationMs(reducedMotion: Boolean): Long =
            if (reducedMotion) 0L else CROSSFADE_MS

        /** Wide (>= 600 dp) presents the same controls as a side sheet. */
        fun isWideLayout(widthDp: Int): Boolean = widthDp >= 600

        /**
         * Neutral item label: title when present, else domain-only fallback,
         * else "New Tab". Never the full URL/query.
         */
        fun neutralLabel(title: String, domainFallback: String): String =
            when {
                title.isNotBlank() -> title
                domainFallback.isNotBlank() -> domainFallback
                else -> "New Tab"
            }
    }

    /** Transient batch selection keyed by stable tab UUIDs; never persisted. */
    private val selectedIds = LinkedHashSet<String>()

    /** Explicit `Select tabs` mode; tapping toggles selection without opening. */
    private var selectionMode: Boolean = false

    private var rootLayout: LinearLayout? = null
    private var density: Float = 1f

    /** Selection/scroll anchors preserved across mode cross-fades. */
    private var anchoredScrollY: Int = 0

    @SuppressLint("ResourceType")
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        density = resources.displayMetrics.density
        val root = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(16), dpToPx(16), dpToPx(16), dpToPx(16))
        }
        rootLayout = root
        populate()
        return root
    }

    private fun dpToPx(dp: Int): Int = (dp * density).toInt()

    override fun onStart() {
        super.onStart()
        applyAdaptivePresentation()
    }

    override fun onDismiss(dialog: android.content.DialogInterface) {
        try {
            rootLayout?.animate()?.cancel()
        } catch (_: Exception) {
        }
        super.onDismiss(dialog)
        // Dismiss via handle/scrim/Back: focus returns to the invoker via
        // the host callback; selection is unchanged and no session spawns.
        try {
            onDismissed()
        } catch (_: Exception) {
        }
    }

    override fun onDestroyView() {
        try {
            rootLayout?.animate()?.cancel()
        } catch (_: Exception) {
        }
        rootLayout = null
        super.onDestroyView()
    }

    /**
     * Spec 4.1 adaptive presentation: same controls in a side sheet at
     * >=600 dp (end-anchored, fixed width) while sidebar tabs stay
     * accessible underneath. Compact widths keep the bottom-sheet default.
     */
    private fun applyAdaptivePresentation() {
        try {
            val widthDp = resources.configuration.screenWidthDp
            if (!isWideLayout(widthDp)) return
            val window = dialog?.window ?: return
            val widthPx = (400 * density).toInt().coerceAtLeast(dpToPx(320))
            window.setLayout(widthPx, ViewGroup.LayoutParams.MATCH_PARENT)
            window.setGravity(Gravity.END)
        } catch (_: Exception) {
        }
    }

    /** True when system/reduced-motion requests 0 ms transitions. */
    private fun isReducedMotion(): Boolean {
        return try {
            val scale = android.provider.Settings.Global.getFloat(
                requireContext().contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
            scale == 0f
        } catch (_: Exception) {
            false
        }
    }

    /** Persist + cross-fade to the new mode, preserving anchors. */
    private fun switchMode(next: String) {
        val sanitized = AppPreferences.sanitizeTabSwitcherMode(next)
        if (sanitized == switcherMode) return
        // Anchor: keep batch selection + scroll position across the toggle.
        anchoredScrollY = try {
            rootLayout?.scrollY ?: 0
        } catch (_: Exception) {
            0
        }
        switcherMode = sanitized
        try {
            onSwitcherModeChanged(sanitized)
        } catch (_: Exception) {
        }
        val duration = crossfadeDurationMs(isReducedMotion())
        val root = rootLayout
        if (root == null || duration <= 0L) {
            populate(restoreScrollY = anchoredScrollY)
            return
        }
        try {
            root.animate().alpha(0f).setDuration(duration / 2).withEndAction {
                populate(restoreScrollY = anchoredScrollY)
                try {
                    root.alpha = 0f
                    root.animate().alpha(1f).setDuration(duration / 2).start()
                } catch (_: Exception) {
                    root.alpha = 1f
                }
            }.start()
        } catch (_: Exception) {
            populate(restoreScrollY = anchoredScrollY)
        }
    }

    private fun populate(restoreScrollY: Int = 0) {
        val root = rootLayout ?: return
        val ctx = runCatching { requireContext() }.getOrNull() ?: return
        root.removeAllViews()
        @Suppress("ResourceType")
        val buildRows = {
            buildTabRows(ctx, root)
        }
        buildRows()
        if (restoreScrollY != 0) {
            try {
                root.scrollTo(0, restoreScrollY)
            } catch (_: Exception) {
            }
        }
    }

    @SuppressLint("ResourceType")
    private fun buildTabRows(ctx: android.content.Context, root: LinearLayout) {
        val dpToPx = { dp: Int -> (dp * density).toInt() }

        val visible = tabs.mapIndexedNotNull { index, tab ->
            if (tab.pendingDelete || tab.pendingDismiss) null else index to tab
        }
        // Prune stale selection against current visible owned ids so the
        // count and Move never stay inflated after close/move.
        selectedIds.retainAll(visible.map { it.second.id.toString() }.toSet())

        // --- Spec 4.1 dual-mode segmented toggle (always visible, even empty). ---
        val toggleRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            contentDescription = "Tab switcher view mode"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                setMargins(0, 0, 0, dpToPx(8))
            }
        }
        val isCompact = switcherMode == AppPreferences.TAB_SWITCHER_COMPACT_LIST
        val compactBtn = MaterialButton(ctx).apply {
            text = "Compact List"
            isCheckable = true
            isChecked = isCompact
            isSelected = isCompact
            contentDescription = if (isCompact) {
                "Compact List mode, selected"
            } else {
                "Compact List mode"
            }
            insetTop = 0
            insetBottom = 0
            minimumHeight = dpToPx(48)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, dpToPx(4), 0)
            }
            setOnClickListener { switchMode(AppPreferences.TAB_SWITCHER_COMPACT_LIST) }
        }
        val visualBtn = MaterialButton(ctx).apply {
            text = "Visual Cards"
            isCheckable = true
            isChecked = !isCompact
            isSelected = !isCompact
            contentDescription = if (!isCompact) {
                "Visual Cards mode, selected"
            } else {
                "Visual Cards mode"
            }
            insetTop = 0
            insetBottom = 0
            minimumHeight = dpToPx(48)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { switchMode(AppPreferences.TAB_SWITCHER_VISUAL_CARDS) }
        }
        toggleRow.addView(compactBtn)
        toggleRow.addView(visualBtn)
        root.addView(toggleRow)

        // --- Empty workspace: toggle + empty state with URL entry path. ---
        // No session is opened here; New Tab creates a session-less tab and
        // focuses URL input via the host callback.
        if (visible.isEmpty() && (pinnedEntries.isEmpty() || isPrivateWorkspace)) {
            root.addView(
                TextView(ctx).apply {
                    text = "No tabs open"
                    contentDescription = "No tabs open in this workspace"
                    textSize = 14f
                    setPadding(0, dpToPx(4), 0, dpToPx(8))
                },
            )
        }

        // --- Shared Pinned section (standard workspaces only). ---
        if (!isPrivateWorkspace && pinnedEntries.isNotEmpty()) {
            root.addView(
                TextView(ctx).apply {
                    text = "Pinned"
                    contentDescription = "Pinned tabs shared from other workspaces"
                    textSize = 14f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setPadding(0, 0, 0, dpToPx(4))
                },
            )
            for (entry in pinnedEntries) {
                val label = WorkspaceManager.sharedPinLabel(entry)
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        setMargins(0, 0, 0, dpToPx(8))
                    }
                }
                val openBtn = MaterialButton(ctx).apply {
                    text = "📌 $label"
                    contentDescription = "Open pinned tab $label in its owning workspace"
                    shapeAppearanceModel = ShapeAppearanceModel.builder()
                        .setAllCorners(CornerFamily.ROUNDED, 48f)
                        .build()
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    minimumHeight = dpToPx(48)
                    setOnClickListener {
                        onOpenPin(entry.tabId)
                        dismiss()
                    }
                }
                row.addView(openBtn)
                root.addView(row)
            }
        }

        // --- Header: title + Select tabs toggle. ---
        val headerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                setMargins(0, 0, 0, dpToPx(8))
            }
        }
        headerRow.addView(
            TextView(ctx).apply {
                text = if (selectionMode) {
                    val count = selectedIds.size
                    if (count == 0) "Select tabs" else "Selected $count"
                } else {
                    "Tabs"
                }
                contentDescription = if (selectionMode) {
                    val count = selectedIds.size
                    if (count == 0) "Select tabs mode. No tabs selected." else "$count tabs selected."
                } else {
                    "Tabs"
                }
                textSize = 16f
                setTypeface(null, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            },
        )
        if (!selectionMode) {
            headerRow.addView(
                MaterialButton(ctx).apply {
                    text = "Select tabs"
                    contentDescription = "Enter tab selection mode"
                    insetTop = 0
                    insetBottom = 0
                    minimumHeight = dpToPx(48)
                    setOnClickListener {
                        selectionMode = true
                        selectedIds.clear()
                        populate()
                    }
                },
            )
        }
        root.addView(headerRow)

        // --- Spec 4.1 Visual Cards: 2-column grid of neutral selectable
        // cards (title/domain fallback, selected marker). Stable order/count
        // from the same visible list + stable ids; tap selects via the
        // existing switchToTab command path, no sessions spawned here. ---
        if (switcherMode == AppPreferences.TAB_SWITCHER_VISUAL_CARDS && !selectionMode) {
            val grid = android.widget.GridLayout(ctx).apply {
                columnCount = 2
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            for ((position, entry) in visible.withIndex()) {
                val (index, tab) = entry
                val domain = if (tab.currentUrl.isBlank()) {
                    ""
                } else {
                    runCatching {
                        SafeNavigationUrl.domainLabel(
                            SafeNavigationUrl.produce(tab.currentUrl),
                        )
                    }.getOrDefault("")
                }
                val base = neutralLabel(tab.title, domain)
                val isActive = tab.id.toString() == activeTabId
                val card = MaterialButton(ctx).apply {
                    text = if (isActive) "● $base" else base
                    contentDescription = if (isActive) {
                        "Selected tab $base"
                    } else {
                        "Select tab $base"
                    }
                    shapeAppearanceModel = ShapeAppearanceModel.builder()
                        .setAllCorners(CornerFamily.ROUNDED, 48f)
                        .build()
                    minimumHeight = dpToPx(96)
                    insetTop = 0
                    insetBottom = 0
                    layoutParams = android.widget.GridLayout.LayoutParams().apply {
                        width = 0
                        columnSpec = android.widget.GridLayout.spec(
                            position % 2,
                            1f,
                        )
                        setMargins(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4))
                    }
                    if (isActive) {
                        try {
                            val ta = context.obtainStyledAttributes(
                                intArrayOf(com.google.android.material.R.attr.colorOutline),
                            )
                            strokeWidth = (2 * density).toInt()
                            setStrokeColor(ColorStateList.valueOf(ta.getColor(0, 0)))
                            ta.recycle()
                        } catch (_: Exception) {
                        }
                    }
                    setOnClickListener {
                        onTabSelected(index)
                        dismiss()
                    }
                }
                grid.addView(card)
            }
            root.addView(grid)
            // Footer stays shared: New Tab is the URL entry path for empty
            // and populated workspaces alike.
            val newTabButton = MaterialButton(ctx).apply {
                text = "+ New Tab"
                contentDescription = "Create a new tab"
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    setMargins(0, dpToPx(8), 0, 0)
                }
                setOnClickListener {
                    onNewTabClicked()
                    dismiss()
                }
            }
            root.addView(newTabButton)
            return
        }

        for ((position, entry) in visible.withIndex()) {
            val (index, tab) = entry
            val baseLabel = if (tab.title.isBlank()) {
                if (tab.currentUrl.isBlank()) {
                    "New Tab"
                } else {
                    val domain = runCatching {
                        SafeNavigationUrl.domainLabel(
                            SafeNavigationUrl.produce(tab.currentUrl),
                        )
                    }.getOrDefault("")
                    if (domain.isBlank()) "New Tab" else domain
                }
            } else {
                tab.title
            }
            val qualitySuffix = ResidentPoolPolicy.suspendLabelSuffix(
                tab.session != null,
                tab.recoveryQuality,
            ).ifEmpty {
                if (tab.session != null) {
                    when (tab.recoveryQuality) {
                        RecoveryQuality.CHECKPOINT -> " • Restoring"
                        RecoveryQuality.RELOAD_ONLY -> " • Reloading"
                        else -> ""
                    }
                } else {
                    ""
                }
            }
            // Inline destination recovery state (durable across dismiss: RAM on the tab).
            val recoverySuffix = when {
                tab.loadFailed -> " • Couldn't load"
                tab.isReloading -> " • Reloading"
                tab.session == null && (tab.currentUrl.isNotEmpty() || tab.recoveryFallbackUrl.isNotEmpty()) ->
                    " • Will reload"
                else -> ""
            }
            val label = baseLabel + qualitySuffix + recoverySuffix
            val selected = tab.id.toString() in selectedIds

            val tabRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    setMargins(0, 0, 0, dpToPx(8))
                }
                if (selectionMode && selected) {
                    // Tinted background plus clear outline; no checkbox controls.
                    try {
                        val ta = context.obtainStyledAttributes(
                            intArrayOf(
                                com.google.android.material.R.attr.colorSecondaryContainer,
                                com.google.android.material.R.attr.colorOutline,
                            ),
                        )
                        backgroundTintList = ColorStateList.valueOf(ta.getColor(0, 0))
                        ta.recycle()
                    } catch (_: Exception) {
                    }
                }
                setOnDragListener { _, event ->
                    if (selectionMode) {
                        false
                    } else if (event.action == DragEvent.ACTION_DROP) {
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

            val tabButton = MaterialButton(ctx).apply {
                // Spec 4.1 neutral selectable item: title/domain fallback with
                // a stable selected marker for the active tab. Order/count
                // come from the same visible list; tap reuses switchToTab.
                val isActive = tab.id.toString() == activeTabId
                text = if (isActive && !selectionMode) "● $label" else label
                contentDescription = if (selectionMode) {
                    if (selected) "Selected tab $label" else "Not selected tab $label"
                } else if (isActive) {
                    "Selected tab $label"
                } else {
                    "Select tab $label"
                }
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(0, 0, dpToPx(4), 0)
                }
                if (selectionMode && selected) {
                    try {
                        val ta = context.obtainStyledAttributes(
                            intArrayOf(com.google.android.material.R.attr.colorOutline),
                        )
                        strokeWidth = (2 * density).toInt()
                        setStrokeColor(ColorStateList.valueOf(ta.getColor(0, 0)))
                        ta.recycle()
                    } catch (_: Exception) {
                    }
                }
                setOnClickListener {
                    if (selectionMode) {
                        val id = tab.id.toString()
                        if (!selectedIds.remove(id)) selectedIds.add(id)
                        populate()
                    } else {
                        onTabSelected(index)
                        dismiss()
                    }
                }
            }

            tabRow.addView(tabButton)

            if (selectionMode) {
                root.addView(tabRow)
                // Inline retry stays out of selection mode (simplified actions).
                continue
            }

            // Inline retry for failed committed destinations (≥ 48dp target).
            if (tab.loadFailed) {
                val retryBtn = MaterialButton(ctx).apply {
                    text = "Retry"
                    contentDescription = "Retry loading $label"
                    tooltipText = contentDescription
                    shapeAppearanceModel = ShapeAppearanceModel.builder()
                        .setAllCorners(CornerFamily.ROUNDED, 48f)
                        .build()
                    insetTop = 0
                    insetBottom = 0
                    setPadding(0, 0, 0, 0)
                    minWidth = 0
                    minimumWidth = 0
                    isEnabled = !tab.retryInFlight
                    layoutParams = LinearLayout.LayoutParams(dpToPx(72), dpToPx(48)).apply {
                        setMargins(0, 0, dpToPx(4), 0)
                    }
                    setOnClickListener {
                        onRetryTab(index)
                        dismiss()
                    }
                }
                tabRow.addView(retryBtn)
            }

            val pinBtn = if (tab.isSharedPinned) {
                MaterialButton(ctx).apply {
                    text = "📍"
                    contentDescription = "Unpin tab $label. The original tab stays open."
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
                        onUnpinTab(index)
                        dismiss()
                    }
                }
            } else {
                MaterialButton(ctx).apply {
                    text = "📌"
                    // The coordinator always rejects pins from private
                    // workspaces, so the control stays disabled there.
                    val pinBlocked = tab.isPrivate || isPrivateWorkspace
                    contentDescription = when {
                        isPrivateWorkspace -> "Pin unavailable in private workspaces"
                        tab.isPrivate -> "Pin unavailable for private tab $label"
                        else -> "Pin tab $label to all workspaces"
                    }
                    tooltipText = contentDescription
                    shapeAppearanceModel = ShapeAppearanceModel.builder()
                        .setAllCorners(CornerFamily.ROUNDED, 48f)
                        .build()
                    insetTop = 0
                    insetBottom = 0
                    setPadding(0, 0, 0, 0)
                    minWidth = 0
                    minimumWidth = 0
                    isEnabled = !pinBlocked
                    layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48)).apply {
                        setMargins(0, 0, dpToPx(4), 0)
                    }
                    setOnClickListener {
                        onPinTab(index)
                        dismiss()
                    }
                }
            }
            tabRow.addView(pinBtn)

            val moveBtn = MaterialButton(ctx).apply {
                text = "⇄"
                contentDescription = "Move tab $label to another workspace"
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
                    // Single surface: dismiss this sheet before the picker
                    // opens so sheets never stack.
                    dismiss()
                    onMoveSingleRequest(index)
                }
            }
            tabRow.addView(moveBtn)

            val dragHandle = MaterialButton(ctx).apply {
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

            val duplicateBtn = MaterialButton(ctx).apply {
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

            val moveUpBtn = MaterialButton(ctx).apply {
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

            val moveDownBtn = MaterialButton(ctx).apply {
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

            val closeBtn = MaterialButton(ctx).apply {
                text = "X"
                contentDescription = "Close tab $label"
                tooltipText = contentDescription
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
                layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48))
                setOnClickListener {
                    onTabClosed(index)
                    dismiss()
                }
            }

            tabRow.addView(dragHandle)
            tabRow.addView(duplicateBtn)
            tabRow.addView(moveUpBtn)
            tabRow.addView(moveDownBtn)
            tabRow.addView(closeBtn)
            root.addView(tabRow)
        }

        // --- Selection-mode action row: count, Move, Cancel. ---
        if (selectionMode) {
            val actionRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    setMargins(0, dpToPx(8), 0, 0)
                }
            }
            val cancelBtn = MaterialButton(ctx).apply {
                text = "Cancel"
                contentDescription = "Cancel tab selection without changing anything"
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
                    selectionMode = false
                    selectedIds.clear()
                    populate()
                }
            }
            val moveBtn = MaterialButton(ctx).apply {
                text = "Move"
                contentDescription = if (selectedIds.isEmpty()) {
                    "Move selected tabs. Disabled with no owned tabs selected."
                } else {
                    "Move ${selectedIds.size} selected tabs"
                }
                insetTop = 0
                insetBottom = 0
                minimumHeight = dpToPx(48)
                isEnabled = selectedIds.isNotEmpty()
                setOnClickListener {
                    // Map stable ids back to current indices of owned tabs,
                    // then hand off to the single destination picker without
                    // stacking sheets.
                    val indices = visible.mapNotNull { (index, tab) ->
                        if (tab.id.toString() in selectedIds) index else null
                    }
                    if (indices.isNotEmpty()) {
                        dismiss()
                        onMoveBatchRequest(indices)
                    }
                }
            }
            actionRow.addView(cancelBtn)
            actionRow.addView(moveBtn)
            root.addView(actionRow)
            return
        }

        val newTabButton = MaterialButton(ctx).apply {
            text = "+ New Tab"
            contentDescription = "Create a new tab"
            shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setAllCorners(CornerFamily.ROUNDED, 48f)
                .build()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                setMargins(0, dpToPx(8), 0, 0)
            }
            val ta = ctx.obtainStyledAttributes(
                intArrayOf(
                    com.google.android.material.R.attr.colorTertiaryContainer,
                    com.google.android.material.R.attr.colorOnTertiaryContainer,
                ),
            )
            backgroundTintList = ColorStateList.valueOf(ta.getColor(0, 0))
            setTextColor(ta.getColor(1, 0))
            ta.recycle()
            setOnClickListener {
                onNewTabClicked()
                dismiss()
            }
        }
        root.addView(newTabButton)

        if (visible.isNotEmpty()) {
            val closeAllButton = MaterialButton(ctx).apply {
                text = "Close All"
                contentDescription = "Close all tabs in this workspace"
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    setMargins(0, dpToPx(8), 0, 0)
                }
                setOnClickListener {
                    onCloseAllClicked()
                    dismiss()
                }
            }
            root.addView(closeAllButton)
        }
    }
}
