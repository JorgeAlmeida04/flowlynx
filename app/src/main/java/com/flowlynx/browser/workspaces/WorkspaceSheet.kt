package com.flowlynx.browser.workspaces

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import com.flowlynx.R
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowlynx.browser.ime.PrivateKeyboardGuard
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.toolbar.SafeChromeOverlay
import com.flowlynx.ui.theme.FlowlynxIcons
import com.flowlynx.ui.theme.Flowlynx_Theme
import com.flowlynx.ui.theme.PrivateModeBadge
import com.flowlynx.ui.theme.resolveDarkTheme
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import java.util.UUID

/** One transient sheet: manager, dedicated draft editor, or destructive confirmation. */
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
    private val startCreating: Boolean = false,
    private val isCurrentOwner: () -> Boolean = { true },
    private val onDismissed: () -> Unit = {},
    private val onSaveWorkspace: ((java.util.UUID?, Boolean, String, String, String) -> Boolean)? = null,
    private val startEditingId: UUID? = null,
    private val startCreatingPrivate: Boolean = false,
    private val themeMode: String = AppPreferences.DEFAULT_THEME_MODE,
    private val extraExpressiveRadii: Boolean = AppPreferences.DEFAULT_EXTRA_EXPRESSIVE_RADII,
 ) : BottomSheetDialogFragment() {
    private val selectedWorkspaceId = workspaces.getOrNull(activeWorkspaceIndex)?.id
    private fun activeWorkspace(): Workspace? =
        workspaces.firstOrNull { it.id == selectedWorkspaceId } ?: workspaces.getOrNull(activeWorkspaceIndex)
    /** Direct-start edit/private-create uses that workspace's theme immediately. */
    private fun entryWorkspace(): Workspace? =
        startEditingId?.let { id -> workspaces.firstOrNull { it.id == id } } ?: activeWorkspace()
    private var retired = false
    private fun canMutate() = !retired && isAdded && !isRemoving && dialog?.isShowing == true && isCurrentOwner()
    // Secure before even the first private draft, including a manager with no private rows yet.
    override fun onCreateDialog(savedInstanceState: Bundle?): android.app.Dialog {
        val active = entryWorkspace()
        val activePrivate = startCreatingPrivate || active?.isPrivate == true
        val systemDark = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val darkUi = resolveDarkTheme(themeMode, systemDark)
        val lightBars = !activePrivate && !darkUi
        val surfaceArgb = com.flowlynx.ui.theme.surfaceColorForTheme(active?.theme, activePrivate, darkUi)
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
        val dialog = object : com.google.android.material.bottomsheet.BottomSheetDialog(requireContext(), getTheme()) {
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
        val editingPrivate = startEditingId != null && workspaces.any { it.id == startEditingId && it.isPrivate }
        val hasPrivateSurface = startCreatingPrivate || editingPrivate
        if (hasPrivateSurface) {
            dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            dialog.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        dialog.setCanceledOnTouchOutside(false)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        applyBars(dialog.window)
        return dialog
    }
    override fun onStart() {
        super.onStart()
        val active = entryWorkspace()
        val systemDark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val resolvedDark = resolveDarkTheme(themeMode, systemDark)
        val isPrivSurface = startCreatingPrivate || active?.isPrivate == true
        val lightBars = !isPrivSurface && !resolvedDark
        val surfaceArgb = com.flowlynx.ui.theme.surfaceColorForTheme(
            active?.theme ?: WorkspaceTheme.THEME_SYSTEM,
            isPrivSurface,
            resolvedDark,
        )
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
        (dialog as? com.google.android.material.bottomsheet.BottomSheetDialog)?.behavior?.apply {
            maxWidth = ViewGroup.LayoutParams.MATCH_PARENT
            isDraggable = false
            state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }
        try {
            if (!com.flowlynx.browser.tabs.OverviewMotion.enabled(requireContext())) {
                dialog?.window?.setWindowAnimations(0)
            } else {
                dialog?.window?.setWindowAnimations(R.style.Animation_Flowlynx_Panel)
            }
        } catch (_: Exception) {
        }
    }
    override fun onDestroyView() { retired = true; super.onDestroyView() }
    override fun onDismiss(dialog: android.content.DialogInterface) { retired = true; super.onDismiss(dialog); onDismissed() }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        ComposeView(requireContext()).apply {
            isSaveEnabled = false
            isSaveFromParentEnabled = false
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val active = entryWorkspace()
                Flowlynx_Theme(
                    workspaceTheme = active?.theme ?: WorkspaceTheme.THEME_SYSTEM,
                    isPrivate = startCreatingPrivate || active?.isPrivate == true,
                    themeMode = themeMode,
                    extraExpressiveRadii = extraExpressiveRadii,
                ) {
                    SafeChromeOverlay(preferRight = false, avoidIme = false) { Manager() }
                }
            }
        }

    @Composable
    private fun Manager() {
        var revision by remember { mutableIntStateOf(0) }
        val directStart = startCreating || startCreatingPrivate || startEditingId != null
        val initialPrivate = startCreatingPrivate ||
            (startEditingId != null && workspaces.firstOrNull { it.id == startEditingId }?.isPrivate == true)
        var editing by remember { mutableStateOf(directStart) }
        var targetId by remember { mutableStateOf<UUID?>(startEditingId) }
        var privateDraft by remember { mutableStateOf(initialPrivate) }
        var confirm by remember { mutableStateOf<UUID?>(null) }
        var menu by remember { mutableStateOf<UUID?>(null) }
        var error by remember { mutableStateOf<String?>(null) }
        @Suppress("UNUSED_VARIABLE") val observed = revision
        val needsSecureWindow = startCreatingPrivate || privateDraft ||
            (targetId != null && workspaces.any { it.id == targetId && it.isPrivate })
        LaunchedEffect(needsSecureWindow) {
            val win = dialog?.window ?: return@LaunchedEffect
            if (needsSecureWindow) {
                win.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                win.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
        fun cancelEditor() { if (directStart) dismiss() else editing = false }
        BackHandler(editing || confirm != null) { if (confirm != null) confirm = null else cancelEditor() }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            if (editing) key(targetId, privateDraft) {
                Editor(targetId, privateDraft, onCancel = ::cancelEditor)
            } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Workspaces", style = MaterialTheme.typography.headlineSmall)
                    Surface(
                        onClick = { dismiss() },
                        modifier = Modifier.size(38.dp).semantics { contentDescription = "Done" },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(FlowlynxIcons.Close, null, Modifier.size(19.dp))
                        }
                    }
                }
                workspaces.toList().forEach { ws ->
                    val current = workspaces.indexOfFirst { it.id == ws.id }
                    val count = ws.tabs.count { !it.pendingDelete && !it.pendingDismiss }
                    val label = "${ws.emoji} ${ws.name}"
                    val countLabel = pluralStringResource(R.plurals.workspace_tab_count, count,
                        if (ws.isPrivate) "Private" else "Standard", count)
                    val description = pluralStringResource(if (ws.id == selectedWorkspaceId) R.plurals.workspace_tab_count_selected else R.plurals.workspace_tab_count,
                        count, "${if (ws.isPrivate) "Private " else ""}$label", count)
                    val isSelected = ws.id == selectedWorkspaceId
                    Surface(
                        Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    ) {
                        Column {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (canMutate()) workspaces.indexOfFirst { it.id == ws.id }.takeIf { it >= 0 }?.let { onWorkspaceSwitched(it); dismiss() }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp)
                                    .semantics {
                                        contentDescription = description
                                        selected = isSelected
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Surface(
                                    modifier = Modifier.size(40.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                                    contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        com.flowlynx.ui.theme.WorkspaceGlyph(
                                            token = ws.emoji,
                                            isPrivate = ws.isPrivate,
                                            size = 20.dp,
                                        )
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(ws.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        countLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Box {
                                    Surface(
                                        onClick = { menu = ws.id },
                                        modifier = Modifier.size(36.dp).semantics { contentDescription = "Actions for workspace $label" },
                                        shape = CircleShape,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerHighest,
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(FlowlynxIcons.MoreVert, null, Modifier.size(18.dp))
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = menu == ws.id,
                                        onDismissRequest = { menu = null },
                                        shape = RoundedCornerShape(20.dp),
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    ) {
                                        DropdownMenuItem(text = { Text("Edit") }, onClick = {
                                            if (canMutate() && workspaces.any { it.id == ws.id }) {
                                                targetId = ws.id; privateDraft = ws.isPrivate; editing = true; menu = null
                                            }
                                        })
                                        fun move(delta: Int) {
                                            menu = null
                                            if (!canMutate()) return
                                            val from = workspaces.indexOfFirst { it.id == ws.id }
                                            if (from >= 0 && from + delta in workspaces.indices) { onMoveWorkspace(from, from + delta); revision++ }
                                        }
                                        DropdownMenuItem(text = { Text("Move earlier") }, enabled = current > 0, onClick = { move(-1) })
                                        DropdownMenuItem(text = { Text("Move later") }, enabled = current in 0 until workspaces.lastIndex, onClick = { move(1) })
                                        DropdownMenuItem(text = { Text(if (ws.isPrivate) "Close private workspace" else "Delete workspace") },
                                            enabled = ws.isPrivate || workspaces.count { !it.isPrivate } > 1,
                                            onClick = { menu = null; confirm = ws.id; error = null })
                                    }
                                }
                            }
                            if (ws.isPrivate) Text(WorkspaceManager.PRIVATE_LIFETIME_NOTICE, Modifier.padding(horizontal = 14.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall)
                            if (confirm == ws.id) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(if (ws.isPrivate) "Close $label? Tabs in this private workspace will disappear. This cannot be undone."
                                        else "Delete $label and all its tabs? This cannot be undone.")
                                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(onClick = { confirm = null }) { Text("Cancel") }
                                        Button(
                                            onClick = {
                                                if (canMutate()) {
                                                    val index = workspaces.indexOfFirst { it.id == ws.id }
                                                    if (index >= 0 && (if (ws.isPrivate) onClosePrivateWorkspace(index) else onDeleteWorkspace(index))) dismiss()
                                                    else error = "Could not remove workspace. Try again."
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                            ),
                                        ) { Text(if (ws.isPrivate) "Close" else "Delete") }
                                    }
                                }
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = { if (canMutate()) { targetId = null; privateDraft = false; editing = true } },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f).height(46.dp),
                    ) {
                        Icon(FlowlynxIcons.CreateNewFolder, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("New workspace", style = MaterialTheme.typography.labelLarge)
                    }
                    FilledTonalButton(
                        onClick = {
                            if (canMutate() && dialog?.window?.attributes?.flags?.and(WindowManager.LayoutParams.FLAG_SECURE) == WindowManager.LayoutParams.FLAG_SECURE) {
                                targetId = null; privateDraft = true; editing = true
                            }
                        },
                        shape = CircleShape,
                        modifier = Modifier.height(46.dp),
                    ) {
                        Icon(FlowlynxIcons.ShieldLock, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Private", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }

    @Composable
    private fun Editor(id: UUID?, isPrivate: Boolean, onCancel: () -> Unit) {
        val original = workspaces.firstOrNull { it.id == id }
        var name by remember { mutableStateOf(original?.name.orEmpty()) }
        var emoji by remember { mutableStateOf(original?.emoji?.ifBlank { "♥" } ?: "♥") }
        var theme by remember { mutableStateOf(original?.theme ?: WorkspaceTheme.INDIGO_BLOOM.key) }
        var advanced by remember {
            mutableStateOf(
                WorkspaceTheme.isTriColor(original?.theme) ||
                    (WorkspaceTheme.isValidHex(original?.theme) && WorkspaceTheme.paletteFor(original?.theme) == null),
            )
        }
        var error by remember { mutableStateOf<String?>(null) }
        var nameError by remember { mutableStateOf<String?>(null) }
        var emojiError by remember { mutableStateOf<String?>(null) }
        var themeError by remember { mutableStateOf<String?>(null) }
        val darkTheme = resolveDarkTheme(themeMode, androidx.compose.foundation.isSystemInDarkTheme())
        val context = androidx.compose.ui.platform.LocalContext.current
        val systemDynamicScheme = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            null
        }
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(if (id != null) "Edit Workspace" else if (isPrivate) "New Private Workspace" else "New Workspace", style = MaterialTheme.typography.headlineSmall)
                    if (isPrivate) PrivateModeBadge()
                }
                Surface(
                    onClick = onCancel,
                    modifier = Modifier
                        .size(40.dp)
                        .semantics {
                            contentDescription = "Close"
                            role = androidx.compose.ui.semantics.Role.Button
                        },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(FlowlynxIcons.Close, null, Modifier.size(18.dp))
                    }
                }
            }
            if (isPrivate) Text(WorkspaceManager.PRIVATE_LIFETIME_NOTICE, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            PrivateKeyboardGuard(enabled = isPrivate) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; nameError = null },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    singleLine = true,
                    label = { Text("Workspace name") },
                    isError = nameError != null,
                    supportingText = { nameError?.let { Text(it) } },
                )
            }

            // Categorized Built-In Vector Icons + Lightweight Custom Emoji Picker
            if (!isPrivate) {
                var iconTabCustomEmoji by remember {
                    mutableStateOf(WorkspaceIconPolicy.resolveCustomEmoji(emoji, isPrivate = false) != null)
                }
                var selectedCategory by remember { mutableStateOf(WorkspaceIconPolicy.IconCategory.ALL) }
                var customEmojiDraft by remember {
                    mutableStateOf(WorkspaceIconPolicy.resolveCustomEmoji(emoji, isPrivate = false).orEmpty())
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "ICON",
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                onClick = { iconTabCustomEmoji = false },
                                shape = CircleShape,
                                color = if (!iconTabCustomEmoji) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = if (!iconTabCustomEmoji) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            ) {
                                Text(
                                    "Vectors",
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                )
                            }
                            Surface(
                                onClick = { iconTabCustomEmoji = true },
                                shape = CircleShape,
                                color = if (iconTabCustomEmoji) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = if (iconTabCustomEmoji) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            ) {
                                Text(
                                    "Custom Emoji",
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                )
                            }
                        }
                    }

                    if (!iconTabCustomEmoji) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            WorkspaceIconPolicy.IconCategory.entries.forEach { cat ->
                                val active = selectedCategory == cat
                                Surface(
                                    onClick = { selectedCategory = cat },
                                    shape = CircleShape,
                                    color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                    contentColor = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                ) {
                                    Text(
                                        text = cat.label,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    )
                                }
                            }
                        }
                        val visibleIcons = remember(selectedCategory) {
                            if (selectedCategory == WorkspaceIconPolicy.IconCategory.ALL) {
                                FlowlynxIcons.workspaceIconCatalog
                            } else {
                                FlowlynxIcons.workspaceIconCatalog.filter { it.category == selectedCategory }
                            }
                        }
                        visibleIcons.chunked(5).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowItems.forEach { opt ->
                                    val picked = emoji.trim().equals(opt.key, ignoreCase = true)
                                    Surface(
                                        onClick = { emoji = opt.key; emojiError = null },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .semantics {
                                                contentDescription = opt.label
                                                selected = picked
                                            },
                                        shape = RoundedCornerShape(16.dp),
                                        color = if (picked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = if (picked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        border = if (picked) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(opt.icon, null, Modifier.size(22.dp))
                                        }
                                    }
                                }
                                repeat(5 - rowItems.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    } else {
                        // Curated lightweight custom emoji grid + freeform keyboard emoji input
                        WorkspaceIconPolicy.CURATED_CUSTOM_EMOJIS.chunked(6).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowItems.forEach { (glyph, glyphLabel) ->
                                    val token = WorkspaceIconPolicy.formatCustomEmojiToken(glyph) ?: glyph
                                    val picked = WorkspaceIconPolicy.resolveCustomEmoji(emoji, isPrivate = false) == glyph
                                    Surface(
                                        onClick = {
                                            emoji = token
                                            customEmojiDraft = glyph
                                            emojiError = null
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(44.dp)
                                            .semantics {
                                                contentDescription = "$glyphLabel emoji"
                                                selected = picked
                                            },
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (picked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        border = if (picked) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(glyph, fontSize = 20.sp, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = customEmojiDraft,
                                onValueChange = { input ->
                                    customEmojiDraft = input
                                    val trimmed = input.trim()
                                    if (trimmed.isEmpty()) {
                                        emoji = "♥"
                                        emojiError = null
                                    } else {
                                        val formatted = WorkspaceIconPolicy.formatCustomEmojiToken(trimmed)
                                        if (formatted != null) {
                                            emoji = formatted
                                            emojiError = null
                                        } else {
                                            emojiError = WorkspaceManager.ERROR_BAD_EMOJI
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(16.dp),
                                singleLine = true,
                                label = { Text("Any custom emoji (e.g. 🦊)") },
                                isError = emojiError != null,
                                supportingText = emojiError?.let { err -> { Text(err) } },
                            )
                            TextButton(
                                onClick = {
                                    customEmojiDraft = ""
                                    emoji = "♥"
                                    emojiError = null
                                    iconTabCustomEmoji = false
                                },
                            ) {
                                Text("Reset")
                            }
                        }
                    }
                }
            }

            // Material 3 Pixel-style 3-Slice Color Palette Swatches
            if (!isPrivate) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "PALETTE",
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            when {
                                WorkspaceTheme.presetLabel(theme) != null -> WorkspaceTheme.presetLabel(theme)!!
                                WorkspaceTheme.isTriColor(theme) -> "Custom 3-color"
                                else -> "Custom color"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    val sanitizedSheetTheme = WorkspaceTheme.sanitizeTheme(theme)
                    val isCustomSheetTheme = WorkspaceTheme.PRESETS.none {
                        it.equals(sanitizedSheetTheme, ignoreCase = true)
                    }
                    var lastCustomSheetTheme by remember {
                        mutableStateOf(if (isCustomSheetTheme) sanitizedSheetTheme else null)
                    }
                    LaunchedEffect(sanitizedSheetTheme, isCustomSheetTheme) {
                        if (isCustomSheetTheme) {
                            lastCustomSheetTheme = sanitizedSheetTheme
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        WorkspaceTheme.PRESETS.forEachIndexed { index, preset ->
                            val picked = sanitizedSheetTheme == preset &&
                                (WorkspaceTheme.isSystemTheme(theme) || WorkspaceTheme.isValidHex(theme))
                            val swatchLabel = WorkspaceTheme.presetLabel(preset)
                                ?: WorkspaceTheme.PRESET_LABELS.getOrElse(index) { preset }
                            TriColorPresetSwatch(
                                preset = preset,
                                label = swatchLabel,
                                selected = picked,
                                darkTheme = darkTheme,
                                onClick = { theme = preset; themeError = null },
                                size = 46.dp,
                            )
                        }
                        CustomPaletteSwatchSlot(
                            customTheme = if (isCustomSheetTheme) sanitizedSheetTheme else lastCustomSheetTheme,
                            selected = isCustomSheetTheme,
                            darkTheme = darkTheme,
                            onClick = {
                                if (isCustomSheetTheme) {
                                    advanced = !advanced
                                } else if (lastCustomSheetTheme != null) {
                                    theme = lastCustomSheetTheme!!
                                    themeError = null
                                } else {
                                    advanced = true
                                }
                            },
                            size = 46.dp,
                        )
                    }
                }
            }

            if (!isPrivate) {
                if (advanced) {
                    TextButton(onClick = { advanced = false }) {
                        Icon(FlowlynxIcons.Palette, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Hide 3-color HCT studio")
                    }
                    HctTriColorPickerCard(
                        currentTheme = theme,
                        workspaceName = name,
                        workspaceIconToken = emoji,
                        initialDarkPreview = darkTheme,
                        extraExpressiveRadii = extraExpressiveRadii,
                        onThemeChanged = { next ->
                            theme = next
                            themeError = null
                        },
                    )
                    themeError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    // Compact live preview card when HCT studio is collapsed
                    Flowlynx_Theme(
                        workspaceTheme = WorkspaceTheme.sanitizeTheme(theme),
                        isPrivate = isPrivate,
                        themeMode = themeMode,
                        extraExpressiveRadii = extraExpressiveRadii,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Surface(
                                    modifier = Modifier.size(42.dp),
                                    shape = RoundedCornerShape(15.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        com.flowlynx.ui.theme.WorkspaceGlyph(
                                            token = emoji,
                                            isPrivate = isPrivate,
                                            size = 22.dp,
                                        )
                                    }
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(name.ifBlank { "Workspace preview" }, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "Tabs and chrome adapt to this workspace palette.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }
            // Pinned bottom action bar so Cancel / Create are immediately discoverable without scrolling.
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding(),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    error?.let {
                        Text(
                            it,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .padding(horizontal = 18.dp, vertical = 6.dp)
                                .semantics { contentDescription = it },
                        )
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalButton(onClick = onCancel, shape = CircleShape) { Text("Cancel") }
                        Button(
                            shape = CircleShape,
                            onClick = {
                                if (!canMutate()) return@Button
                                error = null
                                nameError = WorkspaceManager.validateName(name)
                                emojiError = WorkspaceManager.validateEmoji(emoji)
                                themeError = WorkspaceManager.validateTheme(theme)
                                if (themeError != null) advanced = true
                                if (nameError != null || emojiError != null || themeError != null) return@Button
                                val finalTheme = WorkspaceTheme.sanitizeTheme(theme)
                                if (!WorkspaceTheme.isSystemTheme(finalTheme) && (!WorkspaceTheme.passesGate(finalTheme, false) || !WorkspaceTheme.passesGate(finalTheme, true))) {
                                    themeError = "Contrast fails in light or dark mode. Use accessible tone."; advanced = true; return@Button
                                }
                                if (id != null && workspaces.none { it.id == id }) { error = "Workspace no longer exists."; return@Button }
                                val saved = runCatching {
                                    onSaveWorkspace?.invoke(id, isPrivate, name.trim(), emoji.trim(), finalTheme) ?: run {
                                        if (id == null) {
                                            if (isPrivate) onCreatePrivateWorkspace(name.trim(), emoji.trim(), finalTheme) else onCreateWorkspace(name.trim(), emoji.trim(), finalTheme)
                                        } else onRenameWorkspace(workspaces.indexOfFirst { it.id == id }, name.trim(), emoji.trim(), finalTheme)
                                        true
                                    }
                                }.getOrDefault(false)
                                if (saved) dismiss() else error = "Could not save workspace. Your draft is kept. Try again."
                            },
                        ) { Text(if (id == null) "Create" else "Save", style = MaterialTheme.typography.labelLarge) }
                    }
                }
            }
        }
    }
}
