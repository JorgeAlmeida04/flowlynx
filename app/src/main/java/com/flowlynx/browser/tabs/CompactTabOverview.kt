package com.flowlynx.browser.tabs

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flowlynx.R
import com.flowlynx.browser.workspaces.Workspace
import com.flowlynx.browser.workspaces.WorkspaceManager
import com.flowlynx.ui.theme.LocalFlowlynxRadii
import com.flowlynx.ui.theme.PrivateModeBadge
import java.util.UUID

/** Transient UI only. Paging never selects a tab or creates a session. */
@Composable
fun CompactTabOverview(
    tabs: List<Tab>, activeId: String?, workspaceName: String,
    workspaces: List<Workspace>, workspaceId: UUID?, secure: Boolean,
    pins: List<WorkspaceManager.SharedPinEntry>,
    onWorkspace: (UUID) -> Unit, onManage: (Boolean) -> Unit,
    onSelect: (UUID) -> Unit, onClose: (UUID) -> Unit, onNew: () -> Unit,
    onDuplicate: (UUID) -> Unit, onPin: (UUID, Boolean) -> Unit, onRetry: (UUID) -> Unit,
    onReorder: (UUID, Int) -> Unit, onMove: (List<UUID>) -> Unit,
    onCloseAll: () -> Unit, onOpenPin: (String) -> Unit,
    onCollapseRegistration: ((() -> Boolean)?) -> Unit,
    coordinatorRevision: Int = 0,
    interactive: Boolean = true,
    selectorPosition: Pair<Int, Int> = 0 to 0,
    onSelectorPositionChanged: (Int, Int) -> Unit = { _, _ -> },
    onPreviewBounds: (UUID, Rect?) -> Unit = { _, _ -> },
    isPrivate: Boolean = workspaces.any { it.id == workspaceId && it.isPrivate },
    heroProgress: () -> Float = { 1f },
) {
    val focus = LocalFocusManager.current
    var query by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(setOf<UUID>()) }
    var revision by remember { mutableIntStateOf(0) }
    LaunchedEffect(interactive) {
        if (!interactive) { more = false; expanded = false; selecting = false; selection = emptySet(); query = ""; focus.clearFocus(force = true) }
    }
    @Suppress("UNUSED_VARIABLE") val observed = revision + TabPreviewCache.revision + coordinatorRevision
    val visibleWorkspaces = workspaces.filter { secure || !it.isPrivate }
    val selectorState = rememberLazyListState(selectorPosition.first, selectorPosition.second)
    val selectorCallback by rememberUpdatedState(onSelectorPositionChanged)
    LaunchedEffect(selectorState, interactive) {
        if (interactive) snapshotFlow { selectorState.firstVisibleItemIndex to selectorState.firstVisibleItemScrollOffset }
            .collect { (index, offset) -> selectorCallback(index, offset) }
    }
    LaunchedEffect(workspaceId, interactive) {
        if (interactive && visibleWorkspaces.isNotEmpty()) {
            val selectedIndex = visibleWorkspaces.indexOfFirst { it.id == workspaceId }
            if (selectedIndex >= 0) {
                val layout = snapshotFlow { selectorState.layoutInfo }.first { it.visibleItemsInfo.isNotEmpty() }
                val selectedItem = layout.visibleItemsInfo.firstOrNull { it.key == workspaceId }
                if (selectedItem == null || selectedItem.offset < layout.viewportStartOffset ||
                    selectedItem.offset + selectedItem.size > layout.viewportEndOffset)
                    selectorState.requestScrollToItem((selectedIndex - 1).coerceAtLeast(0))
            }
        }
    }
    fun rememberSelectorPosition() = onSelectorPositionChanged(selectorState.firstVisibleItemIndex, selectorState.firstVisibleItemScrollOffset)
    val owned = tabs.filterNot { it.pendingDelete || it.pendingDismiss || (it.isPrivate && !secure) }
    val ownedIds = owned.map { it.id }.toSet()
    val currentSelection = selection.intersect(ownedIds)
    LaunchedEffect(ownedIds) { selection = selection.intersect(ownedIds) }
    val filtered = owned.filter { TabsSheet.matchesTabFilter(it.title, TabsSheet.domainLabelForUrl(it.currentUrl), query) }
    fun mutate(action: () -> Unit) { action(); revision++ }
    fun collapse(): Boolean = when {
        more -> { more = false; true }
        expanded -> { expanded = false; true }
        selecting -> { selecting = false; selection = emptySet(); true }
        else -> false
    }
    DisposableEffect(onCollapseRegistration) {
        onCollapseRegistration(::collapse)
        onDispose { onCollapseRegistration(null) }
    }
    BackHandler(interactive && (expanded || selecting || more)) { collapse() }
    BoxWithConstraints(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 16.dp)) {
        val density = LocalDensity.current
        val neighborPartPx = with(density) { PageCardGeometry.NEIGHBOR_PART_DP.dp.toPx() }
        val neighborLiftPx = with(density) { PageCardGeometry.NEIGHBOR_LIFT_DP.dp.toPx() }
        val previewClipShape = RoundedCornerShape(LocalFlowlynxRadii.current.cardInnerPreview)
        var headerHeight by remember { mutableIntStateOf(0) }
        var footerHeight by remember { mutableIntStateOf(0) }
        val cardLayoutReady = headerHeight > 0 && footerHeight > 0
        val cardHeight = (maxHeight - with(density) { (headerHeight + footerHeight).toDp() } - 24.dp)
            .coerceAtLeast(260.dp * density.fontScale)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("overview-content"),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.fillMaxWidth().onSizeChanged { headerHeight = it.height }, horizontalAlignment = Alignment.CenterHorizontally) {
            LazyRow(Modifier.fillMaxWidth().testTag("compact-workspace-selector"), state = selectorState,
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                items(visibleWorkspaces, key = { it.id }) { ws ->
                    val chosen = ws.id == workspaceId
                    val description = pluralStringResource(R.plurals.workspace_tab_count, ws.visibleCount(), ws.name, ws.visibleCount())
                    Surface(shape = CircleShape,
                        color = if (chosen) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        border = if (chosen) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null) {
                        TextButton(onClick = { rememberSelectorPosition(); query = ""; selection = emptySet(); selecting = false; expanded = false; onWorkspace(ws.id) },
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics {
                                contentDescription = if (ws.isPrivate) "Private workspace. $description" else description; selected = chosen
                            }) { Text("${if (ws.isPrivate) "🔒 " else ""}${ws.emoji.ifBlank { "◈" }}") }
                    }
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(workspaceName, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                if (isPrivate) {
                    PrivateModeBadge()
                }
            }
            Text(if (owned.size == 1) "1 tab" else "${owned.size} tabs", modifier = Modifier.padding(top = 2.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = { onManage(true) }) { Text("Create workspace") }
                TextButton(onClick = { expanded = !expanded; if (expanded) focus.clearFocus() }) {
                    Text(if (expanded) "Hide workspaces" else "All workspaces")
                }
            }
            if (expanded) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 200.dp).testTag("named-workspace-list")) {
                    items(workspaces.filter { secure || !it.isPrivate }, key = { it.id }) { ws ->
                        val description = pluralStringResource(if (ws.id == workspaceId) R.plurals.workspace_tab_count_selected else R.plurals.workspace_tab_count,
                            ws.visibleCount(), ws.name, ws.visibleCount())
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                            query = ""; selection = emptySet(); selecting = false; expanded = false; onWorkspace(ws.id)
                        }.padding(8.dp).semantics { selected = ws.id == workspaceId; contentDescription = if (ws.isPrivate) "Private workspace. $description" else description },
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("${if (ws.isPrivate) "🔒 " else ""}${ws.emoji.ifBlank { "◈" }}", Modifier.padding(end = 8.dp))
                            Text(if (ws.id == workspaceId) "✓ ${ws.name}" else ws.name, Modifier.weight(1f))
                            Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                                Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).padding(4.dp), contentAlignment = Alignment.Center) { Text(ws.visibleCount().toString()) }
                            }
                        }
                    }
                }
            }
            OutlinedTextField(value = query, onValueChange = { query = it.take(TabsSheet.FILTER_MAX_LENGTH) },
                enabled = interactive,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search tabs in current workspace" },
                shape = RoundedCornerShape(28.dp), singleLine = true,
                label = { Text("Search tabs") }, trailingIcon = { if (query.isNotEmpty()) TextButton(onClick = { query = "" }) { Text("Clear") } })
            if (selecting) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${currentSelection.size} selected", Modifier.align(Alignment.CenterVertically))
                TextButton(onClick = { onMove(currentSelection.toList()) }, enabled = currentSelection.isNotEmpty()) {
                    Text(pluralStringResource(R.plurals.move_tab_count, currentSelection.size, currentSelection.size))
                }
                TextButton(onClick = { selecting = false; selection = emptySet() }) { Text("Cancel") }
            }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 12.dp).height(cardHeight)) {
                if (filtered.isEmpty()) Text(if (query.isBlank()) "No tabs in this workspace" else TabsSheet.FILTER_EMPTY_MESSAGE,
                    Modifier.align(Alignment.Center).padding(16.dp))
                val cardWidth = (maxWidth * 0.90f).coerceAtMost(480.dp)
                val activeCardIndex = filtered.indexOfFirst { it.id.toString() == activeId }
                val cardState = remember(query) { LazyListState(if (query.isBlank()) filtered.indexOfFirst { it.id.toString() == activeId }.coerceAtLeast(0) else 0, 0) }
                LazyRow(Modifier.fillMaxSize().testTag("compact-tab-cards"), state = cardState,
                    flingBehavior = rememberSnapFlingBehavior(cardState), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)) {
                    itemsIndexed(filtered, key = { _, tab -> tab.id }) { cardIndex, tab ->
                        val neighborDirection = when {
                            activeCardIndex < 0 -> 0
                            cardIndex < activeCardIndex -> -1
                            cardIndex > activeCardIndex -> 1
                            else -> 0
                        }
                        val reportBounds by rememberUpdatedState(onPreviewBounds)
                        DisposableEffect(tab.id) { onDispose { reportBounds(tab.id, null) } }
                        val domain = TabsSheet.domainLabelForUrl(tab.currentUrl)
                        val label = TabsSheet.neutralLabel(tab.title, domain)
                        val needsRecovery = tab.certBlocked || tab.isCrashed || tab.restoreFailed
                        val status = when {
                            tab.certBlocked -> "Certificate blocked"
                            tab.isCrashed -> "Tab crashed"
                            tab.restoreFailed -> "This page could not be restored"
                            tab.loadFailed -> "Couldn't load"
                            tab.isReloading -> "Reloading"
                            else -> TabsSheet.cardStatusText(tab.session != null, tab.recoveryQuality)
                        }
                        val isCurrent = tab.id.toString() == activeId
                        val isActiveCard = isCurrent
                        val highlighted = if (selecting) tab.id in currentSelection else isCurrent
                        var menu by remember { mutableStateOf(false) }
                        LaunchedEffect(interactive) { if (!interactive) menu = false }
                        Card(Modifier.testTag("tab-card-${tab.id}").width(cardWidth).fillParentMaxHeight()
                            .graphicsLayer {
                                if (neighborDirection != 0) {
                                    val p = heroProgress()
                                    translationX = PageCardGeometry.neighborTranslationX(p, neighborDirection, neighborPartPx)
                                    translationY = PageCardGeometry.neighborTranslationY(p, neighborLiftPx)
                                    val scale = PageCardGeometry.neighborScale(p)
                                    scaleX = scale
                                    scaleY = scale
                                    alpha = PageCardGeometry.neighborAlpha(p)
                                } else {
                                    translationX = 0f
                                    translationY = 0f
                                    scaleX = 1f
                                    scaleY = 1f
                                    alpha = 1f
                                }
                            }
                            .semantics { selected = highlighted },
                            shape = RoundedCornerShape(24.dp),
                            border = BorderStroke(1.dp,
                                if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
                            val stackedHeader = cardWidth < 200.dp * LocalDensity.current.fontScale
                            FlowRow(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp)
                                .graphicsLayer {
                                    alpha = if (isActiveCard) PageCardGeometry.headerAlpha(heroProgress()) else 1f
                                },
                                itemVerticalAlignment = Alignment.CenterVertically) {
                                Box((if (stackedHeader) Modifier.fillMaxWidth() else Modifier.weight(1f))
                                    .testTag("tab-identity-${tab.id}")) {
                                    Column(Modifier.fillMaxWidth().testTag("tab-title-${tab.id}").clickable {
                                        if (selecting) selection = if (tab.id in currentSelection) selection - tab.id else selection + tab.id else onSelect(tab.id)
                                    }.heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically)
                                        .padding(vertical = 6.dp).padding(end = 4.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (isCurrent) Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape)
                                                .testTag("tab-current-${tab.id}").semantics { contentDescription = "Current tab" })
                                            if (selecting && highlighted) Text("✓", Modifier.testTag("tab-batch-${tab.id}")
                                                .semantics { contentDescription = "Selected for batch" }, style = MaterialTheme.typography.titleSmall)
                                            Text(label, Modifier.weight(1f).testTag("tab-label-${tab.id}"),
                                                style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                        if (domain.isNotBlank() && domain != label) Text(domain,
                                            Modifier.testTag("tab-domain-${tab.id}"), style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                if (!selecting) {
                                    Box {
                                        IconButton(onClick = { menu = true }, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = "Actions for tab $label" }) { Text("⋮") }
                                        DropdownMenu(expanded = menu && interactive, onDismissRequest = { menu = false }) {
                                            fun command(action: () -> Unit) { menu = false; mutate(action) }
                                            DropdownMenuItem(modifier = Modifier.semantics { contentDescription = "Move tab $label" }, text = { Text("Move to workspace") }, onClick = { command { onMove(listOf(tab.id)) } })
                                            DropdownMenuItem(modifier = Modifier.semantics { contentDescription = "Duplicate tab $label" }, text = { Text("Duplicate") }, onClick = { command { onDuplicate(tab.id) } })
                                            if (!tab.isPrivate) DropdownMenuItem(modifier = Modifier.semantics { contentDescription = "${if (tab.isSharedPinned) "Unpin" else "Pin"} tab $label" }, text = { Text(if (tab.isSharedPinned) "Unpin" else "Pin") }, onClick = { command { onPin(tab.id, !tab.isSharedPinned) } })
                                            DropdownMenuItem(modifier = Modifier.semantics { contentDescription = "Move earlier tab $label" }, text = { Text("Move earlier") }, enabled = query.isBlank() && owned.indexOf(tab) > 0, onClick = { command { onReorder(tab.id, -1) } })
                                            DropdownMenuItem(modifier = Modifier.semantics { contentDescription = "Move later tab $label" }, text = { Text("Move later") }, enabled = query.isBlank() && owned.indexOf(tab) < owned.lastIndex, onClick = { command { onReorder(tab.id, 1) } })
                                        }
                                    }
                                    IconButton(onClick = { mutate { onClose(tab.id) } }, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = "Close tab $label" }) { Text("×") }
                                }
                            }
                            Column(Modifier.fillMaxWidth().weight(1f).onGloballyPositioned {
                                val visible = it.boundsInWindow()
                                val full = it.boundsInWindow(clipBounds = false)
                                // The first pass measures header/footer; its provisional
                                // card is taller than the final viewport and must not retire the morph.
                                if (cardLayoutReady) onPreviewBounds(tab.id, full.takeIf { !visible.isEmpty &&
                                    visible.width >= full.width - 1f && visible.height >= full.height - 1f })
                            }.graphicsLayer {
                                shape = previewClipShape
                                clip = true
                            }.testTag("tab-preview-${tab.id}").clickable {
                                if (selecting) selection = if (tab.id in currentSelection) selection - tab.id else selection + tab.id else onSelect(tab.id)
                            }.semantics {
                                contentDescription = TabsSheet.cardContentDescription(label, status, owned.indexOf(tab) + 1, owned.size, highlighted)
                                selected = highlighted
                            }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                val bitmap = if (!tab.isPrivate || secure) TabPreviewCache.get(tab.id) else null
                                if (bitmap != null && !bitmap.isRecycled) Image(bitmap.asImageBitmap(), "Page preview for $domain", Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                                else {
                                    Icon(painterResource(R.drawable.ic_site), null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("Preview unavailable", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            // Resident status remains in accessibility announcements; only useful
                            // recovery/error information consumes preview space.
                            if (status != "Active") Column(Modifier.fillMaxWidth().padding(12.dp).testTag("tab-status-${tab.id}")) {
                                Text(status,
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (needsRecovery && !selecting) TextButton(onClick = { onSelect(tab.id) },
                                    modifier = Modifier.semantics { contentDescription = "Open to recover tab $label" }) { Text("Open to recover") }
                                if (tab.loadFailed && !needsRecovery && !selecting) TextButton(onClick = { mutate { onRetry(tab.id) } }, enabled = !tab.retryInFlight,
                                    modifier = Modifier.semantics { contentDescription = "Retry tab $label" }) { Text("Retry") }
                            }
                        }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().onSizeChanged { footerHeight = it.height }, horizontalAlignment = Alignment.CenterHorizontally) {
            val shared = pins.filter { TabsSheet.matchesPinnedFilter(it.domainLabel, it.ownerName, query) }
            if (shared.isNotEmpty()) {
                Text("Shared pinned tabs", style = MaterialTheme.typography.labelMedium)
                LazyRow(Modifier.heightIn(max = 120.dp).testTag("shared-pins")) {
                    items(shared, key = { it.tabId }) { pin -> TextButton(onClick = { onOpenPin(pin.tabId) }) { Text("${pin.domainLabel} · ${pin.ownerName}") } }
                }
            }
            FlowRow(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.Center) {
                FilledTonalButton(onClick = onNew) { Text("New tab") }
                Box {
                    TextButton(onClick = { more = true }) { Text("More") }
                    DropdownMenu(expanded = more && interactive, onDismissRequest = { more = false }) {
                        DropdownMenuItem(text = { Text("Select tabs") }, enabled = owned.isNotEmpty(), onClick = { more = false; selecting = true; selection = emptySet() })
                        DropdownMenuItem(text = { Text("Manage workspaces") }, onClick = { more = false; onManage(false) })
                        DropdownMenuItem(text = { Text(if (query.isNotBlank()) "Close all tabs in this workspace (${if (owned.size == 1) "1 tab" else "${owned.size} tabs"}), including tabs hidden by search" else "Close all tabs") }, enabled = owned.isNotEmpty(), modifier = Modifier.semantics {
                            contentDescription = TabsSheet.closeAllContentDescription(query.isNotBlank())
                        }, onClick = { more = false; mutate(onCloseAll) })
                    }
                }
            }
            }
        }
    }
}
