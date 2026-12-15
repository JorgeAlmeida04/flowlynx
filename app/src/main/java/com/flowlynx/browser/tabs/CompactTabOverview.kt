package com.flowlynx.browser.tabs

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.flowlynx.R
import com.flowlynx.browser.history.HistoryInspector
import com.flowlynx.browser.menu.OverviewScopedMenu
import com.flowlynx.browser.storage.SafeNavigationUrl
import com.flowlynx.browser.workspaces.Workspace
import com.flowlynx.browser.workspaces.WorkspaceManager
import com.flowlynx.ui.theme.FlowlynxMonoStyle
import com.flowlynx.ui.theme.LocalFlowlynxRadii
import com.flowlynx.ui.theme.PrivateModeBadge
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID

/** Bounded history snapshot scan: keeps per-open-search parsing finite. */
private const val SEARCH_HISTORY_TAB_SCAN_CAP = 64
private const val SEARCH_HISTORY_INPUT_CAP = 64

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
    historyProvider: (UUID) -> HistoryInspector.HistorySnapshot = {
        HistoryInspector.HistorySnapshot(emptyList(), 0)
    },
    onEditWorkspace: (UUID) -> Unit = {},
    onEnterPrivateMode: () -> Unit = {},
    onCreatePrivateWorkspace: () -> Unit = {},
    onOpenSearchTab: (UUID, UUID) -> Unit = { _, _ -> },
    onOpenHistoryUrl: (String) -> Unit = {},
    searchRequestRevision: Int = 0,
    rebindRevision: Int = 0,
    indicatorMemory: WorkspaceDockIndicatorMemory? = null,
    onSearchRequestConsumed: () -> Unit = {},
    onBatchClose: (List<UUID>) -> Unit = { ids -> ids.forEach(onClose) },
    onDirectMove: (UUID, UUID) -> Unit = { _, _ -> },
    onOpenHistory: () -> Unit = {},
    onOpenExtensions: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    extensionCount: Int = 0,
    historyCount: Int = 0,
    hasPendingPrivateHolds: Boolean = false,
) {
    val focus = LocalFocusManager.current
    val motionEnabled = rememberOverviewMotionEnabled()
    var query by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(setOf<UUID>()) }
    var revision by remember { mutableIntStateOf(0) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var consumedSearchRequest by remember { mutableIntStateOf(0) }
    var overviewOrigin by remember { mutableStateOf(Offset.Zero) }
    var activeDragTabId by remember { mutableStateOf<UUID?>(null) }
    var hoveredDropWorkspaceId by remember { mutableStateOf<UUID?>(null) }
    var dragProxyTab by remember { mutableStateOf<Tab?>(null) }
    var dragProxyLabel by remember { mutableStateOf("") }
    var dragProxyOffsetInOverview by remember { mutableStateOf(Offset.Zero) }
    var dragProxySize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val searchFocus = remember { FocusRequester() }

    fun resetLocalTransient() {
        query = ""
        selection = emptySet()
        selecting = false
        expanded = false
        more = false
        searchOpen = false
        searchQuery = ""
        activeDragTabId = null
        hoveredDropWorkspaceId = null
        dragProxyTab = null
        focus.clearFocus(force = true)
    }

    LaunchedEffect(interactive) {
        if (!interactive) {
            resetLocalTransient()
        }
    }
    var lastRebindRevision by remember { mutableIntStateOf(rebindRevision) }
    LaunchedEffect(rebindRevision, interactive) {
        if (interactive && rebindRevision != lastRebindRevision) {
            lastRebindRevision = rebindRevision
            consumedSearchRequest = 0
            resetLocalTransient()
        }
    }
    var lastWorkspaceId by remember { mutableStateOf(workspaceId) }
    LaunchedEffect(workspaceId, interactive) {
        if (interactive && workspaceId != lastWorkspaceId) {
            lastWorkspaceId = workspaceId
            resetLocalTransient()
        }
    }
    LaunchedEffect(searchRequestRevision, interactive) {
        if (!interactive) return@LaunchedEffect
        if (searchRequestRevision <= consumedSearchRequest) return@LaunchedEffect
        consumedSearchRequest = searchRequestRevision
        if (!searchOpen) {
            searchOpen = true
            searchQuery = ""
        }
        onSearchRequestConsumed()
    }
    LaunchedEffect(searchOpen, consumedSearchRequest) {
        if (interactive && searchOpen) {
            runCatching { searchFocus.requestFocus() }
        }
    }

    @Suppress("UNUSED_VARIABLE") val observed = revision + TabPreviewCache.revision + coordinatorRevision
    // Private workspaces render last as lock/shield pills; hidden without secure.
    val standardWorkspaces = workspaces.filterNot { it.isPrivate }
    val privateWorkspaces = if (secure) workspaces.filter { it.isPrivate } else emptyList()
    val visibleWorkspaces = standardWorkspaces + privateWorkspaces
    val namedWorkspaces = standardWorkspaces + if (secure) workspaces.filter { it.isPrivate } else emptyList()
    val showPrivateEntry = privateWorkspaces.isEmpty()
    val selectorState = rememberLazyListState(selectorPosition.first, selectorPosition.second)
    val selectorCallback by rememberUpdatedState(onSelectorPositionChanged)
    LaunchedEffect(selectorState, interactive) {
        if (interactive) snapshotFlow { selectorState.firstVisibleItemIndex to selectorState.firstVisibleItemScrollOffset }
            .collect { (index, offset) -> selectorCallback(index, offset) }
    }
    LaunchedEffect(workspaceId, interactive, secure) {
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
    val filtered = owned.filter { TabsSheet.matchesTabFilter(it.title, TabsSheet.domainLabelForUrl(it.currentUrl), query) }
    val filteredIds = filtered.map { it.id }.toSet()
    val currentSelection = selection.intersect(filteredIds)
    LaunchedEffect(filteredIds) { selection = selection.intersect(filteredIds) }
    // Private Mode hides and excludes Shared Pins, including during transitions.
    val sharedPins = if (isPrivate) emptyList() else pins.filter {
        TabsSheet.matchesPinnedFilter(it.domainLabel, it.ownerName, query)
    }
    fun mutate(action: () -> Unit) { action(); revision++ }
    fun closeSearch() {
        searchOpen = false
        searchQuery = ""
        focus.clearFocus(force = true)
    }
    fun collapse(): Boolean = when {
        more -> { more = false; true }
        searchOpen -> { closeSearch(); true }
        expanded -> { expanded = false; true }
        selecting -> { selecting = false; selection = emptySet(); true }
        else -> false
    }
    DisposableEffect(onCollapseRegistration) {
        onCollapseRegistration(::collapse)
        onDispose { onCollapseRegistration(null) }
    }
    BackHandler(interactive && (searchOpen || expanded || selecting || more)) { collapse() }

    // Live cross-workspace search inputs/results (volatile RAM-only).
    val allowedSearchWorkspaces = remember(
        workspaces, workspaceId, isPrivate, secure, coordinatorRevision, rebindRevision, activeId,
    ) {
        workspaces.filter { ws ->
            when {
                !ws.isPrivate -> true
                isPrivate && secure && ws.id == workspaceId -> true
                else -> false
            }
        }
    }
    val searchWorkspaceInputs = remember(allowedSearchWorkspaces) {
        allowedSearchWorkspaces.map { ws ->
            val wsPrivate = ws.isPrivate
            val tabInputs = ws.tabs
                .filterNot { it.pendingDelete || it.pendingDismiss }
                .filterNot { it.isPrivate && !wsPrivate }
                .map { tab ->
                    val domain = TabsSheet.domainLabelForUrl(tab.currentUrl)
                    TabSearch.TabInput(
                        tabId = tab.id.toString(),
                        title = TabsSheet.neutralLabel(tab.title, domain),
                        domain = domain,
                        isPrivate = tab.isPrivate || wsPrivate,
                    )
                }
            TabSearch.WorkspaceInput(ws.id.toString(), ws.name, wsPrivate, tabInputs)
        }
    }
    val searchPinInputs = remember(isPrivate, pins, workspaces, coordinatorRevision, rebindRevision, activeId) {
        if (isPrivate) emptyList() else pins.map { pin ->
            val ownerTitle = workspaces
                .filterNot { it.isPrivate }
                .flatMap { it.tabs }
                .firstOrNull { it.id.toString() == pin.tabId && !it.pendingDelete && !it.pendingDismiss }
                ?.title.orEmpty()
            TabSearch.PinInput(
                tabId = pin.tabId,
                title = ownerTitle.trim().ifEmpty { pin.domainLabel },
                domain = pin.domainLabel,
                ownerWorkspaceId = pin.ownerWorkspaceId,
                ownerName = pin.ownerName,
            )
        }
    }
    // History snapshots are cached independently of the typed query and bounded.
    val searchHistoryInputs = remember(
        searchOpen, allowedSearchWorkspaces, workspaceId, isPrivate, secure,
        coordinatorRevision, rebindRevision, activeId, historyProvider,
    ) {
        if (!searchOpen) emptyList() else {
            val out = ArrayList<TabSearch.HistoryInput>()
            var scannedTabs = 0
            tabScan@ for (ws in allowedSearchWorkspaces) {
                val wsPrivate = ws.isPrivate
                for (tab in ws.tabs) {
                    if (out.size >= SEARCH_HISTORY_INPUT_CAP) break@tabScan
                    if (scannedTabs >= SEARCH_HISTORY_TAB_SCAN_CAP) break@tabScan
                    if (tab.pendingDelete || tab.pendingDismiss) continue
                    if (tab.isPrivate && !wsPrivate) continue
                    val tabPrivate = tab.isPrivate || wsPrivate
                    if (tabPrivate && !(isPrivate && secure && ws.id == workspaceId)) continue
                    scannedTabs++
                    val snapshot = runCatching { historyProvider(tab.id) }.getOrNull() ?: continue
                    for (entry in snapshot.entries) {
                        if (out.size >= SEARCH_HISTORY_INPUT_CAP) break
                        out += TabSearch.HistoryInput(
                            tabId = tab.id.toString(),
                            title = entry.domain,
                            domain = entry.domain,
                            safeUrl = entry.url,
                            isPrivate = tabPrivate,
                            workspaceId = ws.id.toString(),
                            workspaceName = ws.name,
                            ownerName = ws.name,
                        )
                    }
                }
            }
            out
        }
    }
    val searchResults = remember(
        searchOpen, searchQuery, searchWorkspaceInputs, searchPinInputs,
        searchHistoryInputs, workspaceId, isPrivate, secure,
    ) {
        if (!searchOpen) emptyList() else {
            TabSearch.search(
                query = searchQuery,
                workspaces = searchWorkspaceInputs,
                activeWorkspaceId = workspaceId?.toString(),
                activeIsPrivate = isPrivate,
                secure = secure,
                pins = searchPinInputs,
                history = searchHistoryInputs,
            )
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { overviewOrigin = it.positionInRoot() }) {
        val density = LocalDensity.current
        val neighborPartPx = with(density) { PageCardGeometry.NEIGHBOR_PART_DP.dp.toPx() }
        val neighborLiftPx = with(density) { PageCardGeometry.NEIGHBOR_LIFT_DP.dp.toPx() }
        val previewClipShape = RoundedCornerShape(LocalFlowlynxRadii.current.cardInnerPreview)
        var headerHeight by remember { mutableIntStateOf(0) }
        var footerHeight by remember { mutableIntStateOf(0) }
        var dockHeight by remember { mutableIntStateOf(0) }
        val cardLayoutReady = headerHeight > 0 && footerHeight > 0 && dockHeight > 0
        val measuredChromeDp = with(density) { (headerHeight + footerHeight + dockHeight).toDp() }
        val cardHeight = (maxHeight - measuredChromeDp - 24.dp)
            .coerceAtLeast(260.dp * density.fontScale)

        // Dock indicator/wash state (compositor-only transforms).
        val indicatorBasePx = with(density) { WorkspaceDockMotion.INDICATOR_BASE_DP.dp.toPx() }
        val pillBounds = remember { mutableMapOf<String, Rect>() }
        // Viewport-relative active pill slot (offset,width in px), driven by the
        // selector's layout info so scroll and selection changes always update it.
        var activePillSlot by remember { mutableStateOf<Pair<Int, Int>?>(null) }
        var activePillHeightPx by remember { mutableIntStateOf(0) }
        val activePillHeightDp = activePillHeightPx.takeIf { it > 0 }
            ?.let { with(density) { it.toDp() } } ?: 48.dp
        val seedFrame = remember { indicatorMemory?.frame }
        var indicatorPlaced by remember { mutableStateOf(seedFrame != null) }
        val indicatorX = remember { androidx.compose.animation.core.Animatable(seedFrame?.translationX ?: 0f) }
        val indicatorScale = remember { androidx.compose.animation.core.Animatable(seedFrame?.scaleX ?: 0f) }
        var washCenter by remember { mutableStateOf(Offset.Zero) }
        var washProgress by remember { mutableFloatStateOf(0f) }
        var washActive by remember { mutableStateOf(false) }
        var washNonce by remember { mutableIntStateOf(0) }
        val washHalfPx = with(density) { 60.dp.toPx() }

        LaunchedEffect(selectorState, workspaceId, interactive) {
            if (!interactive) return@LaunchedEffect
            snapshotFlow {
                selectorState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.key == workspaceId }
                    ?.let { it.offset to it.size }
            }.collect { activePillSlot = it }
        }
        LaunchedEffect(activePillSlot, motionEnabled) {
            val slot = activePillSlot
            if (slot == null) {
                indicatorScale.snapTo(0f)
                return@LaunchedEffect
            }
            val frame = WorkspaceDockMotion.indicatorFrame(
                translationXPx = slot.first.toFloat(),
                targetWidthPx = slot.second.toFloat(),
                baseWidthPx = indicatorBasePx,
            )
            if (interactive) indicatorMemory?.frame = frame
            if (!motionEnabled || !indicatorPlaced) {
                indicatorX.snapTo(frame.translationX)
                indicatorScale.snapTo(frame.scaleX)
                indicatorPlaced = true
            } else {
                coroutineScope {
                    launch { indicatorX.animateTo(frame.translationX, OverviewMotion.spatialSpring()) }
                    launch { indicatorScale.animateTo(frame.scaleX, OverviewMotion.spatialSpring()) }
                }
            }
        }
        LaunchedEffect(motionEnabled) {
            if (!motionEnabled) {
                washActive = false
                washProgress = 1f
                val slot = activePillSlot
                if (slot != null) {
                    val frame = WorkspaceDockMotion.indicatorFrame(
                        translationXPx = slot.first.toFloat(),
                        targetWidthPx = slot.second.toFloat(),
                        baseWidthPx = indicatorBasePx,
                    )
                    indicatorX.snapTo(frame.translationX)
                    indicatorScale.snapTo(frame.scaleX)
                } else {
                    indicatorScale.snapTo(0f)
                }
            }
        }
        LaunchedEffect(washNonce, motionEnabled) {
            if (!washActive || !motionEnabled) {
                if (!motionEnabled) washActive = false
                return@LaunchedEffect
            }
            animate(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = tween(WorkspaceDockMotion.WASH_DURATION_MS, easing = FastOutSlowInEasing),
            ) { value, _ ->
                washProgress = value
            }
            washActive = false
        }
        fun triggerWash(key: String) {
            if (!WorkspaceDockMotion.shouldPlayWash(!motionEnabled)) return
            val bounds = pillBounds[key] ?: return
            val center = Offset(bounds.center.x - overviewOrigin.x, bounds.center.y - overviewOrigin.y)
            washCenter = center
            washProgress = 0f
            washActive = true
            washNonce++
        }

        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).testTag("overview-content"),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.fillMaxWidth().onSizeChanged { headerHeight = it.height }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Spacer(Modifier.size(48.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    workspaceName,
                                    style = MaterialTheme.typography.titleMedium,
                                    textAlign = TextAlign.Center,
                                )
                                if (isPrivate) {
                                    PrivateModeBadge()
                                }
                            }
                            Text(
                                if (owned.size == 1) "1 tab" else "${owned.size} tabs",
                                modifier = Modifier.padding(top = 2.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = { if (interactive) { focus.clearFocus(force = true); more = !more } },
                            modifier = Modifier
                                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("overview-menu-button")
                                .semantics {
                                    contentDescription = "Overview menu"
                                    stateDescription = if (more) "Expanded" else "Collapsed"
                                },
                        ) {
                            Surface(
                                modifier = Modifier.size(36.dp),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("⋮", style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.Center) {
                        TextButton(
                            onClick = {
                                if (searchOpen) closeSearch() else {
                                    searchOpen = true
                                    searchQuery = ""
                                }
                            },
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("overview-search-button")
                                .semantics {
                                    contentDescription = "Search tabs, pins, and history"
                                    stateDescription = if (searchOpen) "Expanded" else "Collapsed"
                                },
                        ) { Text("Search") }
                        TextButton(onClick = { expanded = !expanded; if (expanded) focus.clearFocus() }) {
                            Text(if (expanded) "Hide workspaces" else "All workspaces")
                        }
                    }
                    if (expanded) {
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 200.dp).testTag("named-workspace-list")) {
                            items(namedWorkspaces, key = { it.id }) { ws ->
                                val description = pluralStringResource(
                                    if (ws.id == workspaceId) R.plurals.workspace_tab_count_selected else R.plurals.workspace_tab_count,
                                    ws.visibleCount(), ws.name, ws.visibleCount(),
                                )
                                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                                    resetLocalTransient()
                                    onWorkspace(ws.id)
                                }.padding(8.dp).semantics {
                                    selected = ws.id == workspaceId
                                    contentDescription = if (ws.isPrivate) "Private workspace. $description" else description
                                }, verticalAlignment = Alignment.CenterVertically) {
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

                    if (searchOpen) {
                        val emptySearchMessage = TabSearch.resultMessage(searchResults, searchQuery)
                        Column(
                            Modifier.fillMaxWidth().padding(top = 8.dp).testTag("cross-workspace-search-panel")
                                .semantics {
                                    stateDescription = if (isPrivate) "Private search" else "All workspaces search"
                                },
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it.take(TabSearch.QUERY_MAX_LENGTH) },
                                enabled = interactive,
                                modifier = Modifier.fillMaxWidth()
                                    .focusRequester(searchFocus)
                                    .testTag("cross-workspace-search")
                                    .semantics { contentDescription = "Search all workspaces, pins, and history" },
                                shape = RoundedCornerShape(28.dp),
                                singleLine = true,
                                label = { Text("Search all workspaces, pins & history") },
                                trailingIcon = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (searchQuery.isNotEmpty()) {
                                            TextButton(onClick = { searchQuery = "" }) { Text("Clear") }
                                        }
                                        TextButton(
                                            onClick = { closeSearch() },
                                            modifier = Modifier.semantics { contentDescription = "Close tab search" },
                                        ) { Text("Close") }
                                    }
                                },
                            )
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                if (searchResults.isEmpty() && emptySearchMessage != null) {
                                    Text(
                                        emptySearchMessage,
                                        Modifier.fillMaxWidth().padding(16.dp)
                                            .semantics { contentDescription = emptySearchMessage },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                } else {
                                    LazyColumn(
                                        Modifier.fillMaxWidth().heightIn(max = 260.dp).testTag("cross-workspace-search-results"),
                                        contentPadding = PaddingValues(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        itemsIndexed(
                                            searchResults,
                                            key = { index, result -> "${result.kind}-${result.id}-$index" },
                                        ) { _, result ->
                                            val openResult = {
                                                if (interactive) {
                                                    when (result.kind) {
                                                        TabSearch.Kind.TAB -> {
                                                            val wsId = result.workspaceId?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                                                            val tabId = runCatching { UUID.fromString(result.tabId) }.getOrNull()
                                                            if (wsId != null && tabId != null) onOpenSearchTab(wsId, tabId)
                                                        }
                                                        TabSearch.Kind.PIN -> onOpenPin(result.tabId)
                                                        TabSearch.Kind.HISTORY -> result.safeUrl?.let(onOpenHistoryUrl)
                                                    }
                                                }
                                            }
                                            val resultDesc = TabSearch.descriptionFor(result)
                                            Surface(
                                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                                    .clickable { openResult() }
                                                    .semantics { contentDescription = resultDesc },
                                                shape = RoundedCornerShape(18.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                            ) {
                                                Row(
                                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    Column(Modifier.weight(1f)) {
                                                        Text(result.title, style = MaterialTheme.typography.titleSmall,
                                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        if (result.domain.isNotBlank() && result.domain != result.title) {
                                                            Text(result.domain, style = FlowlynxMonoStyle,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        }
                                                    }
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    ) {
                                                        Text(
                                                            TabSearch.labelFor(result),
                                                            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                            style = FlowlynxMonoStyle,
                                                            maxLines = 1,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Breathable Shared Pins chip strip above the carousel; absent in Private Mode.
                    if (sharedPins.isNotEmpty()) {
                        Text(
                            "Shared Pins",
                            Modifier.fillMaxWidth().padding(top = 8.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        LazyRow(
                            Modifier.fillMaxWidth().testTag("shared-pins"),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 6.dp),
                        ) {
                            items(sharedPins, key = { it.tabId }) { pin ->
                                val label = WorkspaceManager.sharedPinLabel(pin)
                                Surface(
                                    modifier = Modifier.heightIn(min = 48.dp)
                                        .clickable { if (interactive) onOpenPin(pin.tabId) }
                                        .semantics { contentDescription = "Open pinned tab $label in its owning workspace" },
                                    shape = RoundedCornerShape(LocalFlowlynxRadii.current.pinChip),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 12.dp).height(cardHeight)) {
                    val localEmptyMessage = when {
                        query.isBlank() -> "No tabs in this workspace"
                        else -> TabSearch.localFilterEmptyMessage(query, filtered.size, sharedPins.size)
                    }
                    if (filtered.isEmpty() && localEmptyMessage != null) {
                        Text(localEmptyMessage, Modifier.align(Alignment.Center).padding(16.dp))
                    }
                    val cardWidth = (maxWidth * 0.90f).coerceAtMost(480.dp)
                    val cardHeightPx = with(density) { cardHeight.toPx() }
                    val dropSlopPx = with(density) { TabCardMotion.DROP_TARGET_SLOP_DP.dp.toPx() }
                    val activeCardIndex = filtered.indexOfFirst { it.id.toString() == activeId }
                    val cardState = remember(query) { LazyListState(if (query.isBlank()) filtered.indexOfFirst { it.id.toString() == activeId }.coerceAtLeast(0) else 0, 0) }
                    val currentSelecting by rememberUpdatedState(selecting)
                    val currentInteractive by rememberUpdatedState(interactive)
                    val currentVisibleWorkspaces by rememberUpdatedState(visibleWorkspaces)
                    val currentWorkspaceId by rememberUpdatedState(workspaceId)
                    val currentIsPrivate by rememberUpdatedState(isPrivate)
                    val currentMotion by rememberUpdatedState(motionEnabled)
                    val currentOnClose by rememberUpdatedState(onClose)
                    val currentOnDirectMove by rememberUpdatedState(onDirectMove)
                    val currentHeroProgress by rememberUpdatedState(heroProgress)
                    LaunchedEffect(selecting) {
                        if (selecting) {
                            activeDragTabId = null
                            hoveredDropWorkspaceId = null
                            dragProxyTab = null
                        }
                    }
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
                            val cardIsPrivate = isPrivate || tab.isPrivate
                            var menu by remember { mutableStateOf(false) }
                            var dragOffsetYPx by remember(tab.id) { mutableFloatStateOf(0f) }
                            var isDraggingVertical by remember(tab.id) { mutableStateOf(false) }
                            var closingInFlight by remember(tab.id) { mutableStateOf(false) }
                            var cardRootOrigin by remember(tab.id) { mutableStateOf(Offset.Zero) }
                            var cardLayoutSize by remember(tab.id) { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
                            var settleJob by remember(tab.id) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
                            val cardScope = rememberCoroutineScope()
                            LaunchedEffect(interactive, selecting) {
                                if (!interactive) menu = false
                                if ((!interactive || selecting) && !closingInFlight) {
                                    settleJob?.cancel()
                                    dragOffsetYPx = 0f
                                    isDraggingVertical = false
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .width(cardWidth)
                                    .fillParentMaxHeight()
                                    .zIndex(if (isDraggingVertical) 10f else 0f)
                                    .onGloballyPositioned {
                                        cardRootOrigin = it.positionInRoot()
                                        cardLayoutSize = it.size
                                    }
                                    .pointerInput(tab.id, cardHeightPx, dropSlopPx, density.density) {
                                        awaitEachGesture {
                                            val down = awaitFirstDown(requireUnconsumed = false)
                                            if (currentSelecting || !currentInteractive || closingInFlight ||
                                                (activeDragTabId != null && activeDragTabId != tab.id) ||
                                                currentHeroProgress() < 0.99f) {
                                                return@awaitEachGesture
                                            }
                                            var totalDx = 0f
                                            var totalDy = 0f
                                            var lockedVertical = false
                                            var releasedNormally = false
                                            val velocityTracker = VelocityTracker()
                                            velocityTracker.addPosition(down.uptimeMillis, Offset.Zero)
                                            try {
                                                while (true) {
                                                    val event = awaitPointerEvent()
                                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                                    if (!change.pressed) {
                                                        if (lockedVertical) {
                                                            val finalDelta = change.positionChange()
                                                            totalDx += finalDelta.x
                                                            totalDy += finalDelta.y
                                                            change.consume()
                                                            dragOffsetYPx = totalDy
                                                            velocityTracker.addPosition(change.uptimeMillis, Offset(0f, totalDy))
                                                        }
                                                        releasedNormally = true
                                                        break
                                                    }
                                                    val delta = change.positionChange()
                                                    if (!lockedVertical) {
                                                        if (change.isConsumed || closingInFlight ||
                                                            (activeDragTabId != null && activeDragTabId != tab.id)) {
                                                            return@awaitEachGesture
                                                        }
                                                        totalDx += delta.x
                                                        totalDy += delta.y
                                                        when (
                                                            TabCardMotion.evaluateAxisLock(
                                                                dxPx = totalDx,
                                                                dyPx = totalDy,
                                                                touchSlopPx = viewConfiguration.touchSlop,
                                                                selecting = currentSelecting,
                                                                heroActive = currentHeroProgress() < 0.99f,
                                                            )
                                                        ) {
                                                            TabCardMotion.AxisDecision.YIELD_HORIZONTAL -> return@awaitEachGesture
                                                            TabCardMotion.AxisDecision.UNDECIDED -> continue
                                                            TabCardMotion.AxisDecision.LOCK_VERTICAL -> {
                                                                if (activeDragTabId != null && activeDragTabId != tab.id) {
                                                                    return@awaitEachGesture
                                                                }
                                                                settleJob?.cancel()
                                                                lockedVertical = true
                                                                isDraggingVertical = true
                                                                activeDragTabId = tab.id
                                                                change.consume()
                                                                dragOffsetYPx = totalDy
                                                                velocityTracker.addPosition(change.uptimeMillis, Offset(0f, totalDy))
                                                            }
                                                        }
                                                    } else {
                                                        totalDx += delta.x
                                                        totalDy += delta.y
                                                        change.consume()
                                                        dragOffsetYPx = totalDy
                                                        velocityTracker.addPosition(change.uptimeMillis, Offset(0f, totalDy))
                                                    }
                                                    if (lockedVertical && activeDragTabId == tab.id) {
                                                        if (totalDy > 0f) {
                                                            val pointerRoot = cardRootOrigin + change.position
                                                            dragProxyTab = tab
                                                            dragProxyLabel = label
                                                            dragProxyOffsetInOverview = (cardRootOrigin - overviewOrigin) + Offset(totalDx, totalDy)
                                                            dragProxySize = cardLayoutSize
                                                            val visibleKeys = selectorState.layoutInfo.visibleItemsInfo
                                                                .mapNotNull { (it.key as? UUID)?.toString() }
                                                                .toSet()
                                                            val targets = currentVisibleWorkspaces.mapNotNull { ws ->
                                                                val r = pillBounds[ws.id.toString()] ?: return@mapNotNull null
                                                                TabCardMotion.DropTarget(
                                                                    workspaceId = ws.id.toString(),
                                                                    isPrivate = ws.isPrivate,
                                                                    bounds = TabCardMotion.Bounds(r.left, r.top, r.right, r.bottom),
                                                                )
                                                            }
                                                            val hit = TabCardMotion.hitTestDropTarget(
                                                                pointerXPx = pointerRoot.x,
                                                                pointerYPx = pointerRoot.y,
                                                                visibleWorkspaceKeys = visibleKeys,
                                                                targets = targets,
                                                                sourceWorkspaceId = currentWorkspaceId?.toString().orEmpty(),
                                                                sourceIsPrivate = currentIsPrivate || tab.isPrivate,
                                                                hasSafeUrl = SafeNavigationUrl.produce(tab.currentUrl) != null,
                                                                slopPx = dropSlopPx,
                                                            )
                                                            hoveredDropWorkspaceId = hit?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                                                        } else {
                                                            hoveredDropWorkspaceId = null
                                                            if (dragProxyTab?.id == tab.id) dragProxyTab = null
                                                        }
                                                    }
                                                }
                                            } finally {
                                                val ownsDrag = activeDragTabId == tab.id
                                                val dropTargetId = if (ownsDrag) hoveredDropWorkspaceId else null
                                                if (ownsDrag) {
                                                    activeDragTabId = null
                                                    hoveredDropWorkspaceId = null
                                                    if (dragProxyTab?.id == tab.id) dragProxyTab = null
                                                }
                                                isDraggingVertical = false
                                                if (lockedVertical) {
                                                    val offsetYDp = totalDy / density.density
                                                    val velPxPerSec = velocityTracker.calculateVelocity().y
                                                    val upwardVelDpPerMs = (-velPxPerSec / density.density) / 1000f
                                                    val heroActive = currentHeroProgress() < 0.99f
                                                    when {
                                                        releasedNormally && currentInteractive && totalDy > 0f && dropTargetId != null && !currentSelecting && !heroActive -> {
                                                            dragOffsetYPx = 0f
                                                            mutate { currentOnDirectMove(tab.id, dropTargetId) }
                                                        }
                                                        releasedNormally && currentInteractive && TabCardMotion.shouldCommitSwipeUpClose(
                                                            offsetYDp = offsetYDp,
                                                            upwardVelocityDpPerMs = upwardVelDpPerMs,
                                                            selecting = currentSelecting,
                                                            heroActive = heroActive,
                                                        ) -> {
                                                            if (!currentMotion) {
                                                                mutate { currentOnClose(tab.id) }
                                                                dragOffsetYPx = 0f
                                                            } else {
                                                                val startY = dragOffsetYPx
                                                                closingInFlight = true
                                                                settleJob = cardScope.launch {
                                                                    try {
                                                                        animate(
                                                                            initialValue = startY,
                                                                            targetValue = -(cardHeightPx * 1.1f).coerceAtLeast(400f),
                                                                            animationSpec = tween(140, easing = FastOutSlowInEasing),
                                                                        ) { value, _ -> dragOffsetYPx = value }
                                                                        mutate { currentOnClose(tab.id) }
                                                                        withFrameNanos { }
                                                                        // Only reset if the card stayed composed (e.g. non-mutating test callback).
                                                                        dragOffsetYPx = 0f
                                                                    } finally {
                                                                        closingInFlight = false
                                                                    }
                                                                }
                                                            }
                                                        }
                                                        else -> {
                                                            if (!currentMotion) {
                                                                dragOffsetYPx = 0f
                                                            } else {
                                                                val startY = dragOffsetYPx
                                                                settleJob = cardScope.launch {
                                                                    animate(
                                                                        initialValue = startY,
                                                                        targetValue = 0f,
                                                                        animationSpec = OverviewMotion.spatialSpring(),
                                                                    ) { value, _ -> dragOffsetYPx = value }
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    },
                            ) {
                                Card(
                                    Modifier.testTag("tab-card-${tab.id}").fillMaxSize()
                                        .graphicsLayer {
                                            val draggingDownWithProxy = isDraggingVertical && dragOffsetYPx > 0f && dragProxyTab?.id == tab.id
                                            val dragDp = dragOffsetYPx / density.density
                                            val dragCardScale = if (draggingDownWithProxy) 1f else TabCardMotion.dragCardScale(dragDp, reducedMotion = !motionEnabled)
                                            val dragAlpha = if (draggingDownWithProxy) 0.3f else TabCardMotion.swipeUpAlpha(dragDp)
                                            val effectiveOffsetY = if (draggingDownWithProxy) 0f else dragOffsetYPx
                                            if (neighborDirection != 0) {
                                                val p = heroProgress()
                                                translationX = PageCardGeometry.neighborTranslationX(p, neighborDirection, neighborPartPx)
                                                translationY = PageCardGeometry.neighborTranslationY(p, neighborLiftPx) + effectiveOffsetY
                                                val scale = PageCardGeometry.neighborScale(p) * dragCardScale
                                                scaleX = scale
                                                scaleY = scale
                                                alpha = PageCardGeometry.neighborAlpha(p) * dragAlpha
                                            } else {
                                                translationX = 0f
                                                translationY = effectiveOffsetY
                                                scaleX = dragCardScale
                                                scaleY = dragCardScale
                                                alpha = dragAlpha
                                            }
                                        }
                                        .semantics { selected = highlighted },
                                    shape = RoundedCornerShape(LocalFlowlynxRadii.current.card),
                                    border = BorderStroke(
                                        if (highlighted) 2.dp else 1.dp,
                                        if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    ),
                                ) {
                                    val stackedHeader = cardWidth < 200.dp * LocalDensity.current.fontScale
                                    FlowRow(
                                        Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp)
                                            .graphicsLayer {
                                                alpha = if (isActiveCard) PageCardGeometry.headerAlpha(heroProgress()) else 1f
                                            },
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        itemVerticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            (if (stackedHeader) Modifier.fillMaxWidth() else Modifier.weight(1f))
                                                .testTag("tab-identity-${tab.id}"),
                                        ) {
                                            Column(
                                                Modifier.fillMaxWidth().testTag("tab-title-${tab.id}").clickable {
                                                    if (selecting) selection = if (tab.id in currentSelection) selection - tab.id else selection + tab.id else onSelect(tab.id)
                                                }.heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically)
                                                    .padding(vertical = 6.dp).padding(end = 4.dp),
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    if (isCurrent) Box(
                                                        Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape)
                                                            .testTag("tab-current-${tab.id}").semantics { contentDescription = "Current tab" },
                                                    )
                                                    Text(
                                                        label,
                                                        Modifier.weight(1f).testTag("tab-label-${tab.id}"),
                                                        style = MaterialTheme.typography.titleSmall,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                if (domain.isNotBlank() && domain != label) Text(
                                                    domain,
                                                    Modifier.testTag("tab-domain-${tab.id}"),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        if (!selecting) {
                                            Box {
                                                IconButton(
                                                    onClick = { menu = true },
                                                    modifier = Modifier
                                                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                                        .testTag("tab-menu-${tab.id}")
                                                        .semantics { contentDescription = "Actions for tab $label" },
                                                ) {
                                                    Surface(
                                                        modifier = Modifier.size(36.dp),
                                                        shape = CircleShape,
                                                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) { Text("⋮") }
                                                    }
                                                }
                                                DropdownMenu(expanded = menu && interactive, onDismissRequest = { menu = false }) {
                                                    fun command(action: () -> Unit) { menu = false; mutate(action) }
                                                    if (!cardIsPrivate) {
                                                        DropdownMenuItem(
                                                            modifier = Modifier.semantics { contentDescription = "${if (tab.isSharedPinned) "Unpin" else "Pin"} tab $label" },
                                                            text = { Text(if (tab.isSharedPinned) "Unpin" else "Pin") },
                                                            onClick = { command { onPin(tab.id, !tab.isSharedPinned) } },
                                                        )
                                                        DropdownMenuItem(
                                                            modifier = Modifier.semantics { contentDescription = "Move tab $label" },
                                                            text = { Text("Move to workspace") },
                                                            onClick = { command { onMove(listOf(tab.id)) } },
                                                        )
                                                    }
                                                    DropdownMenuItem(
                                                        modifier = Modifier.semantics { contentDescription = "Duplicate tab $label" },
                                                        text = { Text("Duplicate") },
                                                        onClick = { command { onDuplicate(tab.id) } },
                                                    )
                                                    DropdownMenuItem(
                                                        modifier = Modifier.semantics { contentDescription = "Select multiple tabs starting with $label" },
                                                        text = { Text("Select Multiple…") },
                                                        onClick = {
                                                            menu = false
                                                            selecting = true
                                                            selection = setOf(tab.id)
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        modifier = Modifier.semantics { contentDescription = "Move earlier tab $label" },
                                                        text = { Text("Move earlier") },
                                                        enabled = query.isBlank() && owned.indexOf(tab) > 0,
                                                        onClick = { command { onReorder(tab.id, -1) } },
                                                    )
                                                    DropdownMenuItem(
                                                        modifier = Modifier.semantics { contentDescription = "Move later tab $label" },
                                                        text = { Text("Move later") },
                                                        enabled = query.isBlank() && owned.indexOf(tab) < owned.lastIndex,
                                                        onClick = { command { onReorder(tab.id, 1) } },
                                                    )
                                                }
                                            }
                                            IconButton(
                                                onClick = { mutate { onClose(tab.id) } },
                                                modifier = Modifier
                                                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                                    .testTag("tab-close-${tab.id}")
                                                    .semantics { contentDescription = "Close tab $label" },
                                            ) {
                                                Surface(
                                                    modifier = Modifier.size(36.dp),
                                                    shape = CircleShape,
                                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) { Text("×") }
                                                }
                                            }
                                        } else {
                                            IconButton(
                                                onClick = {
                                                    selection = if (tab.id in currentSelection) selection - tab.id else selection + tab.id
                                                },
                                                modifier = Modifier
                                                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                                    .testTag("tab-checkbox-${tab.id}")
                                                    .semantics {
                                                        contentDescription = if (highlighted) "Deselect tab $label" else "Select tab $label"
                                                        selected = highlighted
                                                    },
                                            ) {
                                                Surface(
                                                    modifier = Modifier.size(28.dp),
                                                    shape = CircleShape,
                                                    color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
                                                    contentColor = if (highlighted) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    border = if (highlighted) null else BorderStroke(1.5.dp, MaterialTheme.colorScheme.outlineVariant),
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        if (highlighted) {
                                                            Text(
                                                                "✓",
                                                                Modifier.testTag("tab-batch-${tab.id}").semantics {
                                                                    contentDescription = "Selected for batch"
                                                                },
                                                                style = MaterialTheme.typography.labelLarge,
                                                                color = MaterialTheme.colorScheme.onPrimary,
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    Column(
                                        Modifier.fillMaxWidth().weight(1f).onGloballyPositioned {
                                            val visible = it.boundsInWindow()
                                            val full = it.boundsInWindow(clipBounds = false)
                                            // The first pass measures header/footer; its provisional
                                            // card is taller than the final viewport and must not retire the morph.
                                            if (cardLayoutReady) onPreviewBounds(
                                                tab.id,
                                                full.takeIf {
                                                    !visible.isEmpty &&
                                                        visible.width >= full.width - 1f && visible.height >= full.height - 1f
                                                },
                                            )
                                        }.graphicsLayer {
                                            shape = previewClipShape
                                            clip = true
                                        }.testTag("tab-preview-${tab.id}").clickable {
                                            if (selecting) selection = if (tab.id in currentSelection) selection - tab.id else selection + tab.id else onSelect(tab.id)
                                        }.semantics {
                                            contentDescription = TabsSheet.cardContentDescription(label, status, owned.indexOf(tab) + 1, owned.size, highlighted)
                                            selected = highlighted
                                        },
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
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
                                        Text(
                                            status,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        if (needsRecovery && !selecting) TextButton(
                                            onClick = { onSelect(tab.id) },
                                            modifier = Modifier.semantics { contentDescription = "Open to recover tab $label" },
                                        ) { Text("Open to recover") }
                                        if (tab.loadFailed && !needsRecovery && !selecting) TextButton(
                                            onClick = { mutate { onRetry(tab.id) } },
                                            enabled = !tab.retryInFlight,
                                            modifier = Modifier.semantics { contentDescription = "Retry tab $label" },
                                        ) { Text("Retry") }
                                    }
                                }
                            }
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().onSizeChanged { footerHeight = it.height }, horizontalAlignment = Alignment.CenterHorizontally) {
                    FlowRow(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.Center) {
                        FilledTonalButton(onClick = onNew) { Text("New tab") }
                    }
                }
            }

            if (selecting) {
                // CAP-5 Batch Action Bar swaps cleanly for the Workspace Dock while selecting.
                val allFilteredSelected = filtered.isNotEmpty() && filtered.all { it.id in currentSelection }
                Column(
                    Modifier.fillMaxWidth().navigationBarsPadding().onSizeChanged { dockHeight = it.height }
                        .padding(top = 8.dp, bottom = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().testTag("batch-action-bar"),
                        shape = RoundedCornerShape(26.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = { selecting = false; selection = emptySet() },
                                modifier = Modifier
                                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                    .testTag("batch-exit-button")
                                    .semantics { contentDescription = "Cancel selection" },
                            ) {
                                Text("×", style = MaterialTheme.typography.titleMedium)
                            }
                            Text(
                                text = "${currentSelection.size} selected",
                                modifier = Modifier.padding(horizontal = 4.dp).testTag("batch-count-label"),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            TextButton(
                                onClick = {
                                    selection = if (allFilteredSelected) emptySet() else selection + filtered.map { it.id }
                                },
                                enabled = filtered.isNotEmpty(),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("batch-select-all-button"),
                            ) {
                                Text(if (allFilteredSelected) "Deselect all" else "Select all")
                            }
                            if (!isPrivate) {
                                val moveDescription = pluralStringResource(
                                    R.plurals.move_tab_count,
                                    currentSelection.size,
                                    currentSelection.size,
                                )
                                FilledTonalButton(
                                    onClick = { onMove(currentSelection.toList()) },
                                    enabled = currentSelection.isNotEmpty(),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("batch-move-button")
                                        .semantics { contentDescription = moveDescription },
                                ) {
                                    Text("Move")
                                }
                            }
                            Button(
                                onClick = {
                                    val ids = currentSelection.toList()
                                    selecting = false
                                    selection = emptySet()
                                    mutate { onBatchClose(ids) }
                                },
                                enabled = currentSelection.isNotEmpty(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("batch-close-button")
                                    .semantics { contentDescription = "Close ${currentSelection.size} selected tabs" },
                            ) {
                                Text("Close")
                            }
                        }
                    }
                }
            } else {
                // Bottom-anchored Workspace Dock: sliding indicator, wash, private pills/entry.
                Column(
                    Modifier.fillMaxWidth().navigationBarsPadding().onSizeChanged { dockHeight = it.height }
                        .padding(top = 8.dp, bottom = 4.dp).testTag("workspace-dock"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.fillMaxWidth().clipToBounds()) {
                        Box(
                            Modifier.align(Alignment.CenterStart).width(1.dp).height(activePillHeightDp)
                                .graphicsLayer {
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                    translationX = indicatorX.value
                                    scaleX = indicatorScale.value
                                    alpha = if (activePillSlot != null && indicatorScale.value > 0f) 1f else 0f
                                }
                                .background(MaterialTheme.colorScheme.primary, CircleShape)
                                .testTag("workspace-dock-indicator"),
                        )
                        LazyRow(
                            Modifier.fillMaxWidth().testTag("compact-workspace-selector"),
                            state = selectorState,
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            contentPadding = PaddingValues(horizontal = 4.dp),
                        ) {
                            items(visibleWorkspaces, key = { it.id }) { ws ->
                                val chosen = ws.id == workspaceId
                                val isDropHovered = hoveredDropWorkspaceId == ws.id
                                val pillScale by animateFloatAsState(
                                    targetValue = if (isDropHovered) TabCardMotion.DROP_TARGET_HIGHLIGHT_SCALE else 1f,
                                    animationSpec = if (motionEnabled) OverviewMotion.spatialSpring() else snap(),
                                    label = "Workspace pill drop scale",
                                )
                                val description = pluralStringResource(R.plurals.workspace_tab_count, ws.visibleCount(), ws.name, ws.visibleCount())
                                val a11y = if (ws.isPrivate) "Private workspace. $description" else description
                                Surface(
                                    modifier = Modifier
                                        .testTag("workspace-pill-${ws.id}")
                                        .graphicsLayer {
                                            scaleX = pillScale
                                            scaleY = pillScale
                                        },
                                    shape = CircleShape,
                                    color = when {
                                        isDropHovered -> MaterialTheme.colorScheme.primaryContainer
                                        chosen -> Color.Transparent
                                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    contentColor = when {
                                        isDropHovered -> MaterialTheme.colorScheme.onPrimaryContainer
                                        chosen -> MaterialTheme.colorScheme.onPrimary
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    border = when {
                                        isDropHovered -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                        chosen -> null
                                        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    },
                                ) {
                                    Box(
                                        Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                            .onGloballyPositioned { coords ->
                                                pillBounds[ws.id.toString()] = coords.boundsInRoot()
                                                if (chosen && coords.size.height > 0) {
                                                    activePillHeightPx = coords.size.height
                                                }
                                            }
                                            .combinedClickable(
                                                onClickLabel = "Switch workspace",
                                                onLongClickLabel = "Edit workspace",
                                                onClick = {
                                                    rememberSelectorPosition()
                                                    triggerWash(ws.id.toString())
                                                    resetLocalTransient()
                                                    onWorkspace(ws.id)
                                                },
                                                onLongClick = { if (interactive) onEditWorkspace(ws.id) },
                                            )
                                            .semantics {
                                                contentDescription = a11y
                                                selected = chosen
                                            }
                                            .padding(horizontal = 12.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text("${if (ws.isPrivate) "🔒 " else ""}${ws.emoji.ifBlank { "◈" }}")
                                    }
                                }
                            }
                            if (showPrivateEntry) {
                                item(key = "__private_entry__") {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    ) {
                                        Box(
                                            Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                                .onGloballyPositioned { coords ->
                                                    pillBounds["__private_entry__"] = coords.boundsInRoot()
                                                }
                                                .combinedClickable(
                                                    onClickLabel = "Enter Private Mode",
                                                    onLongClickLabel = "New private workspace",
                                                    onClick = {
                                                        rememberSelectorPosition()
                                                        triggerWash("__private_entry__")
                                                        resetLocalTransient()
                                                        onEnterPrivateMode()
                                                    },
                                                    onLongClick = { if (interactive) onCreatePrivateWorkspace() },
                                                )
                                                .semantics { contentDescription = "Private"; selected = false }
                                                .padding(horizontal = 12.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Text("🔒")
                                                Text("Private")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    FlowRow(
                        Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TextButton(
                            onClick = { if (interactive) onManage(true) },
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .semantics { contentDescription = "Create workspace" },
                        ) { Text("Create workspace") }
                    }
                }
            }
        }

        // Radial color-wash from the tapped pill; skipped under reduced motion.
        Box(
            Modifier.align(Alignment.TopStart).size(120.dp)
                .graphicsLayer {
                    translationX = washCenter.x - washHalfPx
                    translationY = washCenter.y - washHalfPx
                    val wash = WorkspaceDockMotion.wash(washProgress, reducedMotion = !motionEnabled)
                    scaleX = wash.scale
                    scaleY = wash.scale
                    alpha = if (washActive && motionEnabled) wash.alpha else 0f
                }
                .background(MaterialTheme.colorScheme.primary, CircleShape)
                .testTag("workspace-dock-wash"),
        )

        // Unclipped root-level compositor drag proxy so downward-dragged cards travel smoothly over the dock.
        dragProxyTab?.let { proxyTab ->
            val proxyBitmap = if (!proxyTab.isPrivate || secure) TabPreviewCache.get(proxyTab.id) else null
            val proxyW = with(density) { dragProxySize.width.toDp() }.coerceAtLeast(180.dp)
            val proxyH = with(density) { dragProxySize.height.toDp() }.coerceAtLeast(180.dp)
            Card(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .size(proxyW, proxyH)
                    .graphicsLayer {
                        translationX = dragProxyOffsetInOverview.x
                        translationY = dragProxyOffsetInOverview.y
                        scaleX = TabCardMotion.DRAG_DOWN_SCALE
                        scaleY = TabCardMotion.DRAG_DOWN_SCALE
                        shadowElevation = 12.dp.toPx()
                    }
                    .testTag("tab-drag-proxy-${proxyTab.id}"),
                shape = RoundedCornerShape(LocalFlowlynxRadii.current.card),
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
            ) {
                Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = dragProxyLabel,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .graphicsLayer {
                                shape = previewClipShape
                                clip = true
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (proxyBitmap != null && !proxyBitmap.isRecycled) {
                            Image(
                                bitmap = proxyBitmap.asImageBitmap(),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                                alignment = Alignment.TopCenter,
                            )
                        } else {
                            Icon(
                                painterResource(R.drawable.ic_site),
                                contentDescription = null,
                                modifier = Modifier.size(32.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // CAP-6 Top-right modal overlay hosting OverviewScopedMenu inside TabsSheet.
        if (more && interactive) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.24f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { more = false },
                    )
                    .semantics { contentDescription = "Dismiss overview menu" }
                    .testTag("overview-menu-scrim"),
            )
            OverviewScopedMenu(
                workspaceName = workspaceName,
                isPrivate = isPrivate,
                tabCount = owned.size,
                filterActive = query.isNotBlank(),
                historyCount = historyCount,
                extensionCount = extensionCount,
                hasPendingPrivateHolds = hasPendingPrivateHolds,
                onSelectBatch = {
                    more = false
                    selecting = true
                    selection = emptySet()
                },
                onManageWorkspaces = {
                    more = false
                    onManage(false)
                },
                onCloseAll = {
                    more = false
                    selecting = false
                    selection = emptySet()
                    mutate(onCloseAll)
                },
                onOpenHistory = {
                    more = false
                    onOpenHistory()
                },
                onOpenExtensions = {
                    more = false
                    onOpenExtensions()
                },
                onOpenSettings = {
                    more = false
                    onOpenSettings()
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .navigationBarsPadding()
                    .padding(top = 56.dp, end = 16.dp, bottom = 16.dp)
                    .heightIn(max = (maxHeight - 72.dp).coerceAtLeast(200.dp)),
            )
        }
    }
}
