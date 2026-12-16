package com.flowlynx.browser.history

import android.content.DialogInterface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flowlynx.R
import com.flowlynx.browser.ime.PrivateKeyboardGuard
import com.flowlynx.browser.panels.ExpressiveDestructivePill
import com.flowlynx.browser.panels.ExpressiveMonoBadge
import com.flowlynx.browser.panels.ExpressivePanelEntry
import com.flowlynx.browser.panels.ExpressivePanelHeader
import com.flowlynx.browser.panels.ExpressiveTonalCard
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.tabs.OverviewMotion
import com.flowlynx.browser.toolbar.SafeChromeOverlay
import com.flowlynx.browser.workspaces.WorkspaceTheme
import com.flowlynx.ui.theme.FlowlynxIcons
import com.flowlynx.ui.theme.FlowlynxMonoStyle
import com.flowlynx.ui.theme.Flowlynx_Theme
import com.flowlynx.ui.theme.LocalFlowlynxRadii
import com.flowlynx.ui.theme.resolveDarkTheme
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

/**
 * Spec 3.4 / CAP-7 Material 3 Expressive History panel for the active tab.
 *
 * Entries show ordinal position + domain labels only (never full URLs/query),
 * the current row is highlighted and marked selected, and tapping an entry
 * navigates the same session via delta-stepped goBack/goForward. Domain
 * filtering stays strictly RAM-only (`isSaveEnabled = false`, `remember` state).
 * Private Mode forces Obsidian-Violet dark tokens + `FLAG_SECURE`.
 */
class HistorySheet : BottomSheetDialogFragment() {

    var snapshot: HistoryInspector.HistorySnapshot =
        HistoryInspector.HistorySnapshot(emptyList(), 0, 0)
        private set
    var onEntrySelected: (Int) -> Unit = {}
    var onDismissed: () -> Unit = {}
    var onClearHistory: (() -> Unit)? = null
    var workspaceTheme: String = WorkspaceTheme.THEME_SYSTEM
    var isPrivateWorkspace: Boolean = false
    var themeMode: String = AppPreferences.DEFAULT_THEME_MODE
    var extraExpressiveRadii: Boolean = AppPreferences.DEFAULT_EXTRA_EXPRESSIVE_RADII

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        arguments?.let { args ->
            snapshot = readSnapshot(args)
            if (args.containsKey(KEY_WORKSPACE_THEME)) {
                workspaceTheme = args.getString(KEY_WORKSPACE_THEME) ?: WorkspaceTheme.THEME_SYSTEM
            }
            if (args.containsKey(KEY_IS_PRIVATE)) {
                isPrivateWorkspace = args.getBoolean(KEY_IS_PRIVATE, false)
            }
            if (args.containsKey(KEY_THEME_MODE)) {
                themeMode = AppPreferences.resolveThemeMode(args.getString(KEY_THEME_MODE))
            }
            if (args.containsKey(KEY_EXTRA_RADII)) {
                extraExpressiveRadii = args.getBoolean(KEY_EXTRA_RADII, false)
            }
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): android.app.Dialog {
        val systemDark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val resolvedDark = resolveDarkTheme(themeMode, systemDark)
        val lightBars = !isPrivateWorkspace && !resolvedDark
        val surfaceArgb = com.flowlynx.ui.theme.surfaceColorForTheme(workspaceTheme, isPrivateWorkspace, resolvedDark)
        fun applyBars(win: android.view.Window?) {
            val window = win ?: return
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(surfaceArgb))
            window.decorView.setBackgroundColor(surfaceArgb)
            androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = lightBars
                isAppearanceLightNavigationBars = lightBars
            }
        }
        val dialog = object : BottomSheetDialog(requireContext(), getTheme()) {
            override fun onAttachedToWindow() {
                super.onAttachedToWindow()
                findViewById<View>(com.google.android.material.R.id.container)?.apply {
                    fitsSystemWindows = false
                    setPadding(0, 0, 0, 0)
                }
                findViewById<View>(com.google.android.material.R.id.coordinator)?.apply {
                    fitsSystemWindows = false
                    setPadding(0, 0, 0, 0)
                }
                findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.apply {
                    background = null
                    setPadding(0, 0, 0, 0)
                    androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(this, null)
                }
                applyBars(window)
                window?.decorView?.post { if (isAdded) applyBars(window) }
            }
        }
        if (isPrivateWorkspace) {
            dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        applyBars(dialog.window)
        return dialog
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        try {
            onDismissed()
        } catch (_: Exception) {
        }
    }

    override fun onStart() {
        super.onStart()
        dialog?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.let { sheet ->
            sheet.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            sheet.layoutParams = sheet.layoutParams.apply {
                width = ViewGroup.LayoutParams.MATCH_PARENT
                height = ViewGroup.LayoutParams.MATCH_PARENT
            }
        }
        dialog?.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        (dialog as? BottomSheetDialog)?.behavior?.apply {
            maxWidth = ViewGroup.LayoutParams.MATCH_PARENT
            isDraggable = false
            state = BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }
        try {
            if (!OverviewMotion.enabled(requireContext())) {
                dialog?.window?.setWindowAnimations(0)
            } else {
                dialog?.window?.setWindowAnimations(R.style.Animation_Flowlynx_Panel)
            }
        } catch (_: Exception) {
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = ComposeView(requireContext()).apply {
        // Volatile: history domains and filter text never enter saved state.
        isSaveEnabled = false
        isSaveFromParentEnabled = false
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            Flowlynx_Theme(
                workspaceTheme = workspaceTheme,
                isPrivate = isPrivateWorkspace,
                themeMode = themeMode,
                extraExpressiveRadii = extraExpressiveRadii,
            ) {
                val radii = LocalFlowlynxRadii.current
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    SafeChromeOverlay(preferRight = false, avoidIme = false) {
                        ExpressivePanelEntry(Modifier.fillMaxSize()) {
                            HistoryPanelContent(
                                snapshot = snapshot,
                                isPrivate = isPrivateWorkspace,
                                onBack = { dismissAllowingStateLoss() },
                                onSelectEntry = { index ->
                                    dismissAllowingStateLoss()
                                    try {
                                        onEntrySelected(index)
                                    } catch (_: Exception) {
                                    }
                                },
                                onClearHistory = onClearHistory?.let { clearAction ->
                                    {
                                        dismissAllowingStateLoss()
                                        try {
                                            clearAction()
                                        } catch (_: Exception) {
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val KEY_URLS = "history_sheet_urls"
        private const val KEY_DOMAINS = "history_sheet_domains"
        private const val KEY_ENGINE_INDICES = "history_sheet_engine_indices"
        private const val KEY_CURRENT_INDEX = "history_sheet_current_index"
        private const val KEY_CURRENT_ENGINE_OFFSET = "history_sheet_current_engine_offset"
        private const val KEY_WORKSPACE_THEME = "history_sheet_theme"
        private const val KEY_IS_PRIVATE = "history_sheet_private"
        private const val KEY_THEME_MODE = "history_sheet_theme_mode"
        private const val KEY_EXTRA_RADII = "history_sheet_extra_radii"

        /** Rotation-safe construction: the snapshot and presentation tokens travel in arguments. */
        fun newInstance(
            snapshot: HistoryInspector.HistorySnapshot,
            workspaceTheme: String = WorkspaceTheme.THEME_SYSTEM,
            isPrivateWorkspace: Boolean = false,
            themeMode: String = AppPreferences.DEFAULT_THEME_MODE,
            extraExpressiveRadii: Boolean = AppPreferences.DEFAULT_EXTRA_EXPRESSIVE_RADII,
        ): HistorySheet =
            HistorySheet().apply {
                this.snapshot = snapshot
                this.workspaceTheme = workspaceTheme
                this.isPrivateWorkspace = isPrivateWorkspace
                this.themeMode = AppPreferences.resolveThemeMode(themeMode)
                this.extraExpressiveRadii = extraExpressiveRadii
                arguments = Bundle().apply {
                    putStringArrayList(KEY_URLS, ArrayList(snapshot.entries.map { it.url }))
                    putStringArrayList(KEY_DOMAINS, ArrayList(snapshot.entries.map { it.domain }))
                    putIntArray(KEY_ENGINE_INDICES, snapshot.entries.map { it.engineIndex }.toIntArray())
                    putInt(KEY_CURRENT_INDEX, snapshot.currentIndex)
                    putInt(KEY_CURRENT_ENGINE_OFFSET, snapshot.currentEngineOffset)
                    putString(KEY_WORKSPACE_THEME, workspaceTheme)
                    putBoolean(KEY_IS_PRIVATE, isPrivateWorkspace)
                    putString(KEY_THEME_MODE, AppPreferences.resolveThemeMode(themeMode))
                    putBoolean(KEY_EXTRA_RADII, extraExpressiveRadii)
                }
            }

        private fun readSnapshot(args: Bundle): HistoryInspector.HistorySnapshot {
            return try {
                val urls = args.getStringArrayList(KEY_URLS) ?: return emptySnapshot()
                val domains = args.getStringArrayList(KEY_DOMAINS) ?: return emptySnapshot()
                val engineIndices = args.getIntArray(KEY_ENGINE_INDICES) ?: return emptySnapshot()
                if (urls.size != domains.size || urls.size != engineIndices.size) {
                    return emptySnapshot()
                }
                val entries = urls.indices.map { i ->
                    HistoryInspector.HistoryEntry(urls[i], domains[i], engineIndices[i])
                }
                HistoryInspector.HistorySnapshot(
                    entries = entries,
                    currentIndex = args.getInt(KEY_CURRENT_INDEX, 0),
                    currentEngineOffset = args.getInt(KEY_CURRENT_ENGINE_OFFSET, 0),
                )
            } catch (_: Exception) {
                emptySnapshot()
            }
        }

        private fun emptySnapshot(): HistoryInspector.HistorySnapshot =
            HistoryInspector.HistorySnapshot(emptyList(), 0, 0)
    }
}

@Composable
internal fun HistoryPanelContent(
    snapshot: HistoryInspector.HistorySnapshot,
    isPrivate: Boolean,
    onBack: () -> Unit,
    onSelectEntry: (Int) -> Unit,
    onClearHistory: (() -> Unit)?,
) {
    // RAM-only filter query: never rememberSaveable, never persisted or logged.
    var filterQuery by remember { mutableStateOf("") }
    val fallbackDomain = stringResource(R.string.side_rail_new_tab)
    val filteredEntries = remember(snapshot, filterQuery, fallbackDomain) {
        HistoryFilter.filter(snapshot, filterQuery, fallbackDomain)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("history-panel"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ExpressivePanelHeader(
            title = stringResource(R.string.history_sheet_title),
            subtitle = if (snapshot.entries.isEmpty()) {
                null
            } else {
                pluralStringResource(
                    R.plurals.history_sheet_entry_count,
                    snapshot.entries.size,
                    snapshot.entries.size,
                )
            },
            isPrivate = isPrivate,
            onBack = onBack,
            backContentDescription = "Close history",
            backTestTag = "history-back-button",
            trailing = if (onClearHistory != null) {
                {
                    ExpressiveDestructivePill(
                        label = stringResource(R.string.history_clear_action),
                        onClick = onClearHistory,
                        modifier = Modifier.testTag("history-clear-button"),
                    )
                }
            } else {
                null
            },
        )

        if (snapshot.entries.isNotEmpty()) {
            PrivateKeyboardGuard(enabled = isPrivate) {
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it.take(HistoryFilter.MAX_QUERY_LENGTH) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("history-filter-input"),
                    singleLine = true,
                    shape = CircleShape,
                    placeholder = { Text(stringResource(R.string.history_filter_placeholder)) },
                    trailingIcon = if (filterQuery.isNotEmpty()) {
                        {
                            TextButton(
                                onClick = { filterQuery = "" },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("history-filter-clear")
                                    .semantics { contentDescription = "Clear filter" },
                            ) {
                                Icon(FlowlynxIcons.Close, null, Modifier.size(18.dp))
                            }
                        }
                    } else {
                        null
                    },
                )
            }
        }

        if (snapshot.entries.isEmpty()) {
            ExpressiveTonalCard(cornerRadius = 20.dp) {
                Text(
                    text = stringResource(R.string.history_sheet_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("history-empty-state"),
                )
            }
        } else if (filteredEntries.isEmpty()) {
            ExpressiveTonalCard(cornerRadius = 20.dp) {
                Text(
                    text = stringResource(R.string.history_filter_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("history-filter-empty"),
                )
                FilledTonalButton(
                    onClick = { filterQuery = "" },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.history_filter_clear))
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (item in filteredEntries) {
                    HistoryEntryCard(
                        item = item,
                        onClick = { onSelectEntry(item.originalIndex) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryEntryCard(
    item: HistoryFilter.FilteredEntry,
    onClick: () -> Unit,
) {
    val position = item.originalIndex + 1
    val label = if (item.isCurrent) {
        stringResource(R.string.history_sheet_entry_current, position, item.displayDomain)
    } else {
        stringResource(R.string.history_sheet_entry, position, item.displayDomain)
    }
    val description = stringResource(R.string.history_sheet_entry_desc, label)
    val containerColor = if (item.isCurrent) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (item.isCurrent) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .testTag("history-entry-${item.originalIndex}")
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                selected = item.isCurrent
            },
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(36.dp),
                shape = RoundedCornerShape(14.dp),
                color = if (item.isCurrent) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                },
                contentColor = if (item.isCurrent) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = position.toString(),
                        style = FlowlynxMonoStyle.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = item.displayDomain,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (item.isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = contentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.isCurrent) {
                    Text(
                        text = "Current page",
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.85f),
                    )
                }
            }
            if (item.isCurrent) {
                ExpressiveMonoBadge(text = "NOW", highlighted = true)
            }
        }
    }
}
