package com.flowlynx.browser.workspaces

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.toolbar.SafeChromeOverlay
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
    override fun onCreateDialog(savedInstanceState: Bundle?) = super.onCreateDialog(savedInstanceState).also {
        it.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        it.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val active = entryWorkspace()
        val activePrivate = startCreatingPrivate || active?.isPrivate == true
        val systemDark = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val darkUi = resolveDarkTheme(themeMode, systemDark)
        val lightBars = !activePrivate && !darkUi
        it.window?.let { win ->
            win.setBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(
                    com.flowlynx.ui.theme.surfaceColorForTheme(active?.theme, activePrivate, darkUi),
                ),
            )
            androidx.core.view.WindowCompat.getInsetsController(win, win.decorView).apply {
                isAppearanceLightStatusBars = lightBars
                isAppearanceLightNavigationBars = lightBars
            }
        }
    }
    override fun onStart() {
        super.onStart()
        (dialog as? com.google.android.material.bottomsheet.BottomSheetDialog)?.behavior?.apply {
            state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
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
        fun cancelEditor() { if (directStart) dismiss() else editing = false }
        BackHandler(editing || confirm != null) { if (confirm != null) confirm = null else cancelEditor() }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            if (editing) key(targetId, privateDraft) {
                Editor(targetId, privateDraft, onCancel = ::cancelEditor)
            } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text("Workspaces", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(16.dp))
                workspaces.toList().forEach { ws ->
                    val current = workspaces.indexOfFirst { it.id == ws.id }
                    val count = ws.tabs.count { !it.pendingDelete && !it.pendingDismiss }
                    val label = "${ws.emoji} ${ws.name}"
                    val countLabel = pluralStringResource(R.plurals.workspace_tab_count, count,
                        if (ws.isPrivate) "Private" else "Standard", count)
                    val description = pluralStringResource(if (ws.id == selectedWorkspaceId) R.plurals.workspace_tab_count_selected else R.plurals.workspace_tab_count,
                        count, "${if (ws.isPrivate) "Private " else ""}$label", count)
                    Surface(Modifier.fillMaxWidth().padding(bottom = 8.dp), shape = RoundedCornerShape(16.dp),
                        color = if (ws.id == selectedWorkspaceId) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
                        Column {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).heightIn(min = 64.dp).clickable {
                                    if (canMutate()) workspaces.indexOfFirst { it.id == ws.id }.takeIf { it >= 0 }?.let { onWorkspaceSwitched(it); dismiss() }
                                }.padding(12.dp).semantics {
                                    contentDescription = description
                                    selected = ws.id == selectedWorkspaceId
                                }) {
                                    Text(label, style = MaterialTheme.typography.titleMedium)
                                    Text(countLabel, style = MaterialTheme.typography.bodySmall)
                                }
                                Box {
                                    IconButton(onClick = { menu = ws.id }, modifier = Modifier.semantics { contentDescription = "Actions for workspace $label" }) { Text("⋮") }
                                    DropdownMenu(expanded = menu == ws.id, onDismissRequest = { menu = null }) {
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
                            if (ws.isPrivate) Text(WorkspaceManager.PRIVATE_LIFETIME_NOTICE, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                            if (confirm == ws.id) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(if (ws.isPrivate) "Close $label? Tabs in this private workspace will disappear. This cannot be undone."
                                        else "Delete $label and all its tabs? This cannot be undone.")
                                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                    FlowRow {
                                        TextButton(onClick = { confirm = null }) { Text("Cancel") }
                                        TextButton(onClick = {
                                            if (canMutate()) {
                                                val index = workspaces.indexOfFirst { it.id == ws.id }
                                                if (index >= 0 && (if (ws.isPrivate) onClosePrivateWorkspace(index) else onDeleteWorkspace(index))) dismiss()
                                                else error = "Could not remove workspace. Try again."
                                            }
                                        }) { Text(if (ws.isPrivate) "Close" else "Delete") }
                                    }
                                }
                            }
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { if (canMutate()) { targetId = null; privateDraft = false; editing = true } }) { Text("New workspace") }
                    TextButton(onClick = {
                        if (canMutate() && dialog?.window?.attributes?.flags?.and(WindowManager.LayoutParams.FLAG_SECURE) == WindowManager.LayoutParams.FLAG_SECURE) {
                            targetId = null; privateDraft = true; editing = true
                        }
                    }) { Text("New private workspace") }
                }
                TextButton(onClick = { dismiss() }) { Text("Done") }
            }
        }
    }

    @Composable
    private fun Editor(id: UUID?, isPrivate: Boolean, onCancel: () -> Unit) {
        val original = workspaces.firstOrNull { it.id == id }
        var name by remember { mutableStateOf(original?.name.orEmpty()) }
        var emoji by remember { mutableStateOf(original?.emoji.orEmpty()) }
        var theme by remember { mutableStateOf(original?.theme ?: WorkspaceTheme.THEME_SYSTEM) }
        var advanced by remember { mutableStateOf(false) }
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
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (id != null) "Edit workspace" else if (isPrivate) "New private workspace" else "New workspace", style = MaterialTheme.typography.headlineSmall)
                if (isPrivate) PrivateModeBadge()
            }
            if (isPrivate) Text(WorkspaceManager.PRIVATE_LIFETIME_NOTICE)
            OutlinedTextField(name, { name = it; nameError = null }, Modifier.fillMaxWidth(), label = { Text("Workspace name") },
                isError = nameError != null, supportingText = { nameError?.let { Text(it) } })
            OutlinedTextField(emoji, { emoji = it; emojiError = null }, Modifier.fillMaxWidth(), label = { Text("Emoji (optional)") },
                isError = emojiError != null, supportingText = { emojiError?.let { Text(it) } })
            Text("Color", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkspaceTheme.PRESETS.forEachIndexed { index, preset ->
                    val selected = WorkspaceTheme.sanitizeTheme(theme) == preset && (WorkspaceTheme.isSystemTheme(theme) || WorkspaceTheme.isValidHex(theme))
                    val surfaces = WorkspaceTheme.deriveSurfaces(preset, darkTheme)
                    val swatchContainer = if (index == 0 && systemDynamicScheme != null) {
                        systemDynamicScheme.primaryContainer
                    } else {
                        Color(surfaces.container)
                    }
                    val swatchOnContainer = if (index == 0 && systemDynamicScheme != null) {
                        systemDynamicScheme.onPrimaryContainer
                    } else {
                        Color(surfaces.onContainer)
                    }
                    val swatchLabel = WorkspaceTheme.presetLabel(preset)
                        ?: WorkspaceTheme.PRESET_LABELS.getOrElse(index) { preset }
                    Surface(shape = CircleShape, color = swatchContainer,
                        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
                        TextButton(onClick = { theme = preset; themeError = null }, Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics {
                            contentDescription = swatchLabel; this.selected = selected
                        }) { Text(if (selected) "✓" else if (index == 0) "◐" else "●", color = swatchOnContainer) }
                    }
                }
            }
            Text(WorkspaceTheme.presetLabel(theme) ?: "Custom color")
            Flowlynx_Theme(
                workspaceTheme = WorkspaceTheme.sanitizeTheme(theme),
                isPrivate = isPrivate,
                themeMode = themeMode,
                extraExpressiveRadii = extraExpressiveRadii,
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("${emoji.ifBlank { "•" }} ${name.ifBlank { "Workspace preview" }}", style = MaterialTheme.typography.titleMedium)
                        Text("Tabs and site data stay in this workspace.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "Hide advanced color options" else "Advanced color options") }
            if (advanced) {
                OutlinedTextField(theme, { theme = it; themeError = null }, Modifier.fillMaxWidth(), label = { Text("Custom color: system or #RRGGBB") },
                    isError = themeError != null, supportingText = { themeError?.let { Text(it) } })
                if (WorkspaceTheme.isSystemTheme(theme) || WorkspaceTheme.isValidHex(theme)) {
                    Text(
                        "Light ${WorkspaceTheme.statusLabel(theme, false)}\nDark ${WorkspaceTheme.statusLabel(theme, true)}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.semantics {
                            contentDescription = WorkspaceManager.themeEditorDescription(theme, darkTheme)
                        },
                    )
                }
                TextButton(onClick = {
                    theme = WorkspaceTheme.autoFixToAccessibleTone(theme)
                    themeError = null
                }) { Text("Use accessible tone") }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { contentDescription = it }) }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onCancel) { Text("Cancel") }
                Button(onClick = {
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
                }) { Text(if (id == null) "Create" else "Save") }
            }
        }
    }
}
