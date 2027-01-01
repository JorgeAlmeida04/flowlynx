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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.flowlynx.browser.input.rememberFlowlynxHaptics
import com.flowlynx.browser.panels.ExpressiveDestructivePill
import com.flowlynx.browser.panels.ExpressiveMonoBadge
import com.flowlynx.browser.panels.ExpressivePanelEntry
import com.flowlynx.browser.panels.ExpressivePanelHeader
import com.flowlynx.browser.panels.ExpressiveSectionLabel
import com.flowlynx.browser.panels.ExpressiveTonalCard
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.tabs.OverviewMotion
import com.flowlynx.browser.toolbar.SafeChromeOverlay
import com.flowlynx.browser.workspaces.WorkspaceTheme
import com.flowlynx.ui.theme.FlowlynxIcons
import com.flowlynx.ui.theme.FlowlynxMonoStyle
import com.flowlynx.ui.theme.Flowlynx_Theme
import com.flowlynx.ui.theme.resolveDarkTheme
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import java.util.Locale

/**
 * Material 3 Expressive History panel supporting both:
 * - **All History** (v1.5.1 privacy-safe Global Browsing History for standard
 *   workspaces: sanitized URLs with query/fragment stripped, grouped by
 *   Today / Yesterday / Earlier, live RAM-only search, single-item delete).
 * - **This Tab** (current tab back/forward stack via delta-stepped navigation).
 *
 * Private Mode forces Obsidian-Violet dark tokens + `FLAG_SECURE`, defaults to
 * This Tab, and never exposes or records global browsing history.
 */
class HistorySheet : BottomSheetDialogFragment() {

    enum class InitialTab {
        ALL_HISTORY,
        THIS_TAB,
    }

    var snapshot: HistoryInspector.HistorySnapshot =
        HistoryInspector.HistorySnapshot(emptyList(), 0, 0)
        private set
    var globalEntries: List<GlobalHistoryPolicy.GlobalHistoryItem> = emptyList()
    var initialTab: InitialTab = InitialTab.THIS_TAB
    var onEntrySelected: (Int) -> Unit = {}
    var onOpenGlobalUrl: (String, Boolean) -> Unit = { _, _ -> }
    var onDeleteGlobalEntry: (String) -> Unit = {}
    var onBackClicked: (() -> Unit)? = null
    var onDismissed: () -> Unit = {}
    var onClearHistory: (() -> Unit)? = null
    var workspaceTheme: String = WorkspaceTheme.THEME_SYSTEM
    var isPrivateWorkspace: Boolean = false
    var themeMode: String = AppPreferences.DEFAULT_THEME_MODE
    var extraExpressiveRadii: Boolean = AppPreferences.DEFAULT_EXTRA_EXPRESSIVE_RADII

    private var globalEntriesState by mutableStateOf<List<GlobalHistoryPolicy.GlobalHistoryItem>>(emptyList())

    fun updateGlobalEntries(items: List<GlobalHistoryPolicy.GlobalHistoryItem>) {
        globalEntries = items
        globalEntriesState = items
    }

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
            if (args.containsKey(KEY_INITIAL_TAB)) {
                initialTab = runCatching {
                    InitialTab.valueOf(args.getString(KEY_INITIAL_TAB) ?: InitialTab.THIS_TAB.name)
                }.getOrDefault(InitialTab.THIS_TAB)
            }
        }
        globalEntriesState = globalEntries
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
        val systemDark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val resolvedDark = resolveDarkTheme(themeMode, systemDark)
        val lightBars = !isPrivateWorkspace && !resolvedDark
        val surfaceArgb = com.flowlynx.ui.theme.surfaceColorForTheme(workspaceTheme, isPrivateWorkspace, resolvedDark)
        fun applyStartBars(win: android.view.Window?) {
            val window = win ?: return
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(surfaceArgb))
            window.decorView.setBackgroundColor(surfaceArgb)
            androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = lightBars
                isAppearanceLightNavigationBars = lightBars
            }
        }
        applyStartBars(dialog?.window)
        dialog?.window?.decorView?.post { if (isAdded) applyStartBars(dialog?.window) }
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
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    SafeChromeOverlay(preferRight = false, avoidIme = false) {
                        androidx.activity.compose.BackHandler(enabled = onBackClicked != null) {
                            onBackClicked?.invoke()
                            dismissAllowingStateLoss()
                        }
                        ExpressivePanelEntry(Modifier.fillMaxSize()) {
                            HistoryPanelContent(
                                snapshot = snapshot,
                                globalEntries = globalEntriesState,
                                initialTab = if (isPrivateWorkspace) InitialTab.THIS_TAB else initialTab,
                                isPrivate = isPrivateWorkspace,
                                onBack = {
                                    onBackClicked?.invoke()
                                    dismissAllowingStateLoss()
                                },
                                onSelectEntry = { index ->
                                    dismissAllowingStateLoss()
                                    try {
                                        onEntrySelected(index)
                                    } catch (_: Exception) {
                                    }
                                },
                                onOpenGlobalUrl = { url, inNewTab ->
                                    dismissAllowingStateLoss()
                                    try {
                                        onOpenGlobalUrl(url, inNewTab)
                                    } catch (_: Exception) {
                                    }
                                },
                                onDeleteGlobalEntry = { id ->
                                    globalEntriesState = globalEntriesState.filterNot { it.id == id }
                                    globalEntries = globalEntriesState
                                    try {
                                        onDeleteGlobalEntry(id)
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
        private const val KEY_INITIAL_TAB = "history_sheet_initial_tab"

        /** Rotation-safe construction: the snapshot and presentation tokens travel in arguments. */
        fun newInstance(
            snapshot: HistoryInspector.HistorySnapshot,
            workspaceTheme: String = WorkspaceTheme.THEME_SYSTEM,
            isPrivateWorkspace: Boolean = false,
            themeMode: String = AppPreferences.DEFAULT_THEME_MODE,
            extraExpressiveRadii: Boolean = AppPreferences.DEFAULT_EXTRA_EXPRESSIVE_RADII,
            initialTab: InitialTab = InitialTab.THIS_TAB,
            globalEntries: List<GlobalHistoryPolicy.GlobalHistoryItem> = emptyList(),
        ): HistorySheet =
            HistorySheet().apply {
                this.snapshot = snapshot
                this.globalEntries = globalEntries
                this.globalEntriesState = globalEntries
                val resolvedInitialTab = if (isPrivateWorkspace) InitialTab.THIS_TAB else initialTab
                this.initialTab = resolvedInitialTab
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
                    putString(KEY_INITIAL_TAB, resolvedInitialTab.name)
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
    globalEntries: List<GlobalHistoryPolicy.GlobalHistoryItem> = emptyList(),
    initialTab: HistorySheet.InitialTab = HistorySheet.InitialTab.THIS_TAB,
    isPrivate: Boolean,
    onBack: () -> Unit,
    onSelectEntry: (Int) -> Unit,
    onOpenGlobalUrl: (String, Boolean) -> Unit = { _, _ -> },
    onDeleteGlobalEntry: (String) -> Unit = {},
    onClearHistory: (() -> Unit)?,
) {
    val haptics = rememberFlowlynxHaptics()
    var selectedTab by remember(initialTab, isPrivate) {
        mutableStateOf(if (isPrivate) HistorySheet.InitialTab.THIS_TAB else initialTab)
    }
    // RAM-only filter query: never rememberSaveable, never persisted or logged.
    var filterQuery by remember { mutableStateOf("") }
    val fallbackDomain = stringResource(R.string.side_rail_new_tab)
    val nowEpochMs = remember(globalEntries) { System.currentTimeMillis() }

    val filteredTabEntries = remember(snapshot, filterQuery, fallbackDomain) {
        HistoryFilter.filter(snapshot, filterQuery, fallbackDomain)
    }
    val filteredGlobalEntries = remember(globalEntries, filterQuery) {
        GlobalHistoryPolicy.filter(globalEntries, filterQuery)
    }
    val groupedGlobalSections = remember(filteredGlobalEntries, nowEpochMs) {
        GlobalHistoryPolicy.groupByDate(filteredGlobalEntries, nowEpochMs)
    }

    val activeCount = if (selectedTab == HistorySheet.InitialTab.ALL_HISTORY && !isPrivate) {
        globalEntries.size
    } else {
        snapshot.entries.size
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("history-panel"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ExpressivePanelHeader(
            title = stringResource(R.string.history_sheet_title),
            subtitle = if (activeCount == 0) {
                null
            } else {
                pluralStringResource(
                    R.plurals.history_sheet_entry_count,
                    activeCount,
                    activeCount,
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

        // M3 Expressive segmented pill toggle: All History | This Tab
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("history-mode-toggle"),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val tabs = listOf(
                    HistorySheet.InitialTab.ALL_HISTORY to stringResource(R.string.history_tab_all),
                    HistorySheet.InitialTab.THIS_TAB to stringResource(R.string.history_tab_current),
                )
                for ((tabKey, label) in tabs) {
                    val isSelected = selectedTab == tabKey
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 42.dp)
                            .testTag(
                                if (tabKey == HistorySheet.InitialTab.ALL_HISTORY) {
                                    "history-mode-all"
                                } else {
                                    "history-mode-this-tab"
                                },
                            )
                            .clickable(role = Role.Tab) {
                                if (selectedTab != tabKey) {
                                    haptics.tap()
                                    selectedTab = tabKey
                                }
                            }
                            .semantics {
                                selected = isSelected
                                contentDescription = label
                            },
                        shape = CircleShape,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            androidx.compose.ui.graphics.Color.Transparent
                        },
                        contentColor = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        val showSearch = when {
            selectedTab == HistorySheet.InitialTab.ALL_HISTORY && isPrivate -> false
            selectedTab == HistorySheet.InitialTab.ALL_HISTORY -> globalEntries.isNotEmpty()
            else -> snapshot.entries.isNotEmpty()
        }

        if (showSearch) {
            PrivateKeyboardGuard(enabled = isPrivate) {
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it.take(GlobalHistoryPolicy.MAX_QUERY_LENGTH) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("history-filter-input"),
                    singleLine = true,
                    shape = CircleShape,
                    leadingIcon = {
                        Icon(
                            imageVector = FlowlynxIcons.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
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

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (selectedTab == HistorySheet.InitialTab.ALL_HISTORY) {
                if (isPrivate) {
                    item(key = "private-notice") {
                        ExpressiveTonalCard(cornerRadius = 22.dp) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = FlowlynxIcons.ShieldLock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp),
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = stringResource(R.string.history_private_paused_title),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = stringResource(R.string.history_private_paused_body),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.testTag("history-private-notice"),
                                    )
                                }
                            }
                        }
                    }
                } else if (globalEntries.isEmpty()) {
                    item(key = "global-empty") {
                        ExpressiveTonalCard(cornerRadius = 20.dp) {
                            Text(
                                text = stringResource(R.string.history_global_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("history-global-empty-state"),
                            )
                        }
                    }
                } else if (groupedGlobalSections.isEmpty()) {
                    item(key = "global-filter-empty") {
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
                    }
                } else {
                    for (section in groupedGlobalSections) {
                        item(key = "section-${section.bucket.name}") {
                            ExpressiveSectionLabel(
                                text = section.bucket.label,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        items(
                            items = section.items,
                            key = { it.id },
                        ) { entry ->
                            GlobalHistoryEntryCard(
                                entry = entry,
                                relativeTime = GlobalHistoryPolicy.relativeTimeLabel(
                                    entry.visitedAtEpochMs,
                                    nowEpochMs,
                                ),
                                onOpen = {
                                    haptics.tap()
                                    onOpenGlobalUrl(entry.sanitizedUrl, false)
                                },
                                onOpenNewTab = {
                                    haptics.tap()
                                    onOpenGlobalUrl(entry.sanitizedUrl, true)
                                },
                                onDelete = {
                                    haptics.tap()
                                    onDeleteGlobalEntry(entry.id)
                                },
                            )
                        }
                    }
                }
            } else {
                if (snapshot.entries.isEmpty()) {
                    item(key = "tab-empty") {
                        ExpressiveTonalCard(cornerRadius = 20.dp) {
                            Text(
                                text = stringResource(R.string.history_sheet_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("history-empty-state"),
                            )
                        }
                    }
                } else if (filteredTabEntries.isEmpty()) {
                    item(key = "tab-filter-empty") {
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
                    }
                } else {
                    items(
                        items = filteredTabEntries,
                        key = { "tab-${it.originalIndex}" },
                    ) { item ->
                        HistoryEntryCard(
                            item = item,
                            onClick = { onSelectEntry(item.originalIndex) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalHistoryEntryCard(
    entry: GlobalHistoryPolicy.GlobalHistoryItem,
    relativeTime: String,
    onOpen: () -> Unit,
    onOpenNewTab: () -> Unit,
    onDelete: () -> Unit,
) {
    val badgeChar = GlobalHistoryPolicy.avatarLetterForHost(entry.host) ?: "?"

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .testTag("global-history-entry-${entry.id}")
            .clickable(role = Role.Button, onClick = onOpen)
            .semantics {
                contentDescription = "${entry.displayTitle}, ${entry.host}, $relativeTime"
            },
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(38.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = badgeChar,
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
                    text = entry.displayTitle,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${entry.host} · $relativeTime",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                onClick = onOpenNewTab,
                modifier = Modifier
                    .size(36.dp)
                    .testTag("global-history-open-new-${entry.id}")
                    .semantics { contentDescription = "Open ${entry.host} in new tab" },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = FlowlynxIcons.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Surface(
                onClick = onDelete,
                modifier = Modifier
                    .size(36.dp)
                    .testTag("global-history-delete-${entry.id}")
                    .semantics { contentDescription = "Remove ${entry.displayTitle} from history" },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = FlowlynxIcons.Close,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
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
