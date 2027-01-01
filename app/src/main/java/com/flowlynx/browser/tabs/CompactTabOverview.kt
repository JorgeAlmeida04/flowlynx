package com.flowlynx.browser.tabs

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.flowlynx.R
import com.flowlynx.browser.ime.PrivateKeyboardGuard
import com.flowlynx.browser.input.rememberFlowlynxHaptics
import com.flowlynx.browser.history.HistoryInspector
import com.flowlynx.browser.menu.OverviewScopedMenu
import com.flowlynx.browser.storage.SafeNavigationUrl
import com.flowlynx.browser.workspaces.Workspace
import com.flowlynx.browser.workspaces.WorkspaceManager
import com.flowlynx.ui.theme.FlowlynxIcons
import com.flowlynx.ui.theme.FlowlynxMonoStyle
import com.flowlynx.ui.theme.LocalFlowlynxRadii
import com.flowlynx.ui.theme.OutfitFontFamily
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
    onDismissOverview: () -> Unit = {},
    hiddenHeroTabId: UUID? = null,
    hiddenWarm: Boolean = false,
) {
    val focus = LocalFocusManager.current
    val motionEnabled = rememberOverviewMotionEnabled()
    val haptics = rememberFlowlynxHaptics()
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
    var overviewSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    var activeDragTabId by remember { mutableStateOf<UUID?>(null) }
    var hoveredDropWorkspaceId by remember { mutableStateOf<UUID?>(null) }
    var dragProxyTab by remember { mutableStateOf<Tab?>(null) }
    var dragProxyLabel by remember { mutableStateOf("") }
    var dragProxyPointerInOverview by remember { mutableStateOf(Offset.Zero) }
    var dragProxyHorizontalDeltaPx by remember { mutableFloatStateOf(0f) }
    val dropTrayBounds = remember { mutableStateMapOf<String, Rect>() }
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
        dragProxyHorizontalDeltaPx = 0f
        dropTrayBounds.clear()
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
    val searchWorkspaceInputs = remember(searchOpen, allowedSearchWorkspaces) {
        if (!searchOpen) emptyList() else allowedSearchWorkspaces.map { ws ->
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
    val searchPinInputs = remember(searchOpen, isPrivate, pins, workspaces, coordinatorRevision, rebindRevision, activeId) {
        if (!searchOpen || isPrivate) emptyList() else pins.map { pin ->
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

    BoxWithConstraints(
        Modifier.fillMaxSize().onGloballyPositioned {
            overviewOrigin = it.positionInRoot()
            overviewSize = it.size
        },
    ) {
        val density = LocalDensity.current
        val neighborPartPx = with(density) { PageCardGeometry.NEIGHBOR_PART_DP.dp.toPx() }
        val neighborLiftPx = with(density) { PageCardGeometry.NEIGHBOR_LIFT_DP.dp.toPx() }
        val previewClipShape = RoundedCornerShape(LocalFlowlynxRadii.current.cardInnerPreview)
        var headerHeight by remember { mutableIntStateOf(0) }
        var footerHeight by remember { mutableIntStateOf(0) }
        var dockHeight by remember { mutableIntStateOf(0) }
        val cardLayoutReady = headerHeight > 0 && dockHeight > 0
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
                    launch { indicatorX.animateTo(frame.translationX, OverviewMotion.snappySpring()) }
                    launch { indicatorScale.animateTo(frame.scaleX, OverviewMotion.snappySpring()) }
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

        val activeWsEmoji = workspaces.firstOrNull { it.id == workspaceId }?.emoji.orEmpty()
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxWidth().weight(1f).testTag("overview-content"),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp).onSizeChanged { headerHeight = it.height },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // V4 Clean 1-Line Header: Workspace Icon Box + Outfit Title + Tab Badge + Search / Menu / Close
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            modifier = Modifier.size(40.dp),
                            shape = RoundedCornerShape(15.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                com.flowlynx.ui.theme.WorkspaceGlyph(
                                    token = activeWsEmoji,
                                    isPrivate = isPrivate,
                                    size = 21.dp,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = workspaceName,
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ) {
                                Text(
                                    text = if (owned.size == 1) "1 tab" else "${owned.size} tabs",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 0.sp,
                                    ),
                                    maxLines = 1,
                                )
                            }
                            if (isPrivate) {
                                PrivateModeBadge()
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (isPrivate && owned.isNotEmpty()) {
                                Surface(
                                    onClick = {
                                        if (interactive) {
                                            haptics.reject()
                                            mutate(onCloseAll)
                                        }
                                    },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier
                                        .height(36.dp)
                                        .testTag("overview-close-all-private")
                                        .semantics { contentDescription = "Close All Private Tabs" },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = FlowlynxIcons.DeleteSweep,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                            Surface(
                                onClick = {
                                    if (!interactive) return@Surface
                                    haptics.tap()
                                    if (searchOpen) closeSearch() else {
                                        searchOpen = true
                                        searchQuery = ""
                                    }
                                },
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("overview-search-button")
                                    .semantics {
                                        contentDescription = "Search tabs, pins, and history"
                                        stateDescription = if (searchOpen) "Expanded" else "Collapsed"
                                    },
                                shape = CircleShape,
                                color = if (searchOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = if (searchOpen) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = FlowlynxIcons.Search,
                                        contentDescription = null,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }
                            Surface(
                                onClick = {
                                    if (interactive) {
                                        haptics.tap()
                                        focus.clearFocus(force = true)
                                        more = !more
                                    }
                                },
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("overview-menu-button")
                                    .semantics {
                                        contentDescription = "Overview menu"
                                        stateDescription = if (more) "Expanded" else "Collapsed"
                                    },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = FlowlynxIcons.MoreVert,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                            Surface(
                                onClick = {
                                    if (interactive) {
                                        haptics.tap()
                                        onDismissOverview()
                                    }
                                },
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("overview-close-button")
                                    .semantics { contentDescription = "Close Tab Manager" },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = FlowlynxIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }

                    // V4 Expandable Cross-Workspace Search Pill (hidden by default until tapped)
                    AnimatedVisibility(
                        visible = searchOpen,
                        enter = if (motionEnabled) {
                            expandVertically(tween(220, easing = OverviewMotion.EMPHASIZED_DECELERATE)) +
                                fadeIn(tween(180, easing = OverviewMotion.EMPHASIZED_DECELERATE))
                        } else {
                            fadeIn(tween(0))
                        },
                        exit = if (motionEnabled) {
                            shrinkVertically(tween(170, easing = OverviewMotion.EMPHASIZED_ACCELERATE)) +
                                fadeOut(tween(130, easing = OverviewMotion.EMPHASIZED_ACCELERATE))
                        } else {
                            fadeOut(tween(0))
                        },
                    ) {
                        val emptySearchMessage = TabSearch.resultMessage(searchResults, searchQuery)
                        Column(
                            Modifier.fillMaxWidth().padding(bottom = 8.dp).testTag("cross-workspace-search-panel")
                                .semantics {
                                    stateDescription = if (isPrivate) "Private search" else "All workspaces search"
                                },
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(start = 14.dp, end = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = FlowlynxIcons.Search,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Box(
                                        modifier = Modifier.weight(1f),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        if (searchQuery.isEmpty()) {
                                            Text(
                                                text = "Search all workspaces, pins & history…",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        PrivateKeyboardGuard(enabled = isPrivate) {
                                            BasicTextField(
                                                value = searchQuery,
                                                onValueChange = { searchQuery = it.take(TabSearch.QUERY_MAX_LENGTH) },
                                                enabled = interactive,
                                                singleLine = true,
                                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    fontWeight = FontWeight.Bold,
                                                ),
                                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .focusRequester(searchFocus)
                                                    .testTag("cross-workspace-search")
                                                    .semantics { contentDescription = "Search all workspaces, pins, and history" },
                                            )
                                        }
                                    }
                                    Surface(
                                        onClick = { closeSearch() },
                                        modifier = Modifier
                                            .size(28.dp)
                                            .semantics { contentDescription = "Close tab search" },
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = FlowlynxIcons.Close,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                    }
                                }
                            }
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
                                                shape = RoundedCornerShape(16.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                            ) {
                                                Row(
                                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = when (result.kind) {
                                                            TabSearch.Kind.PIN -> FlowlynxIcons.PushPin
                                                            TabSearch.Kind.HISTORY -> FlowlynxIcons.History
                                                            TabSearch.Kind.TAB -> FlowlynxIcons.Language
                                                        },
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(18.dp),
                                                    )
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
                                                            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                            style = MaterialTheme.typography.labelSmall,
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

                    // V4 Breathable Shared Pins chip strip above the carousel; absent in Private Mode.
                    if (sharedPins.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = FlowlynxIcons.PushPin,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                "SHARED PINS",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            )
                        }
                        LazyRow(
                            Modifier.fillMaxWidth().testTag("shared-pins").padding(bottom = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(sharedPins, key = { it.tabId }) { pin ->
                                val label = WorkspaceManager.sharedPinLabel(pin)
                                Surface(
                                    modifier = Modifier
                                        .clickable { if (interactive) onOpenPin(pin.tabId) }
                                        .semantics { contentDescription = "Open pinned tab $label in its owning workspace" },
                                    shape = RoundedCornerShape(LocalFlowlynxRadii.current.pinChip),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    ) {
                                        Icon(
                                            imageVector = FlowlynxIcons.PushPin,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Text(
                                            label,
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).padding(vertical = 8.dp)) {
                    val actualCardHeight = maxHeight.coerceAtLeast(220.dp)
                    val localEmptyMessage = when {
                        query.isBlank() -> "No tabs in this workspace"
                        else -> TabSearch.localFilterEmptyMessage(query, filtered.size, sharedPins.size)
                    }
                    if (filtered.isEmpty() && localEmptyMessage != null) {
                        Column(
                            modifier = Modifier.align(Alignment.Center).padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Surface(
                                modifier = Modifier.size(56.dp),
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isPrivate) FlowlynxIcons.ShieldLock else FlowlynxIcons.Explore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(26.dp),
                                    )
                                }
                            }
                            Text(
                                localEmptyMessage,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                "Tap New Tab below to start browsing",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    val cardWidth = (maxWidth * 0.78f).coerceAtMost(360.dp)
                    val horizontalEdgePadding = ((maxWidth - cardWidth) / 2f).coerceAtLeast(24.dp)
                    val cardHeightPx = with(density) { actualCardHeight.toPx() }
                    val dropSlopPx = with(density) { TabCardMotion.DROP_TARGET_SLOP_DP.dp.toPx() }
                    val activeCardIndex = filtered.indexOfFirst { it.id.toString() == activeId }
                    val cardState = remember(query) { LazyListState(if (query.isBlank()) filtered.indexOfFirst { it.id.toString() == activeId }.coerceAtLeast(0) else 0, 0) }
                    var focusedActiveKey by remember { mutableStateOf<String?>(null) }
                    LaunchedEffect(interactive, hiddenWarm, activeId, workspaceId, query) {
                        if (!interactive && !hiddenWarm) {
                            focusedActiveKey = null
                            return@LaunchedEffect
                        }
                        if (query.isNotBlank()) return@LaunchedEffect
                        val key = "${workspaceId?.toString().orEmpty()}|${activeId.orEmpty()}"
                        if (focusedActiveKey == key) return@LaunchedEffect
                        focusedActiveKey = key
                        if (activeCardIndex >= 0 && cardState.firstVisibleItemIndex != activeCardIndex) {
                            cardState.scrollToItem(activeCardIndex)
                        }
                    }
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
                            dragProxyHorizontalDeltaPx = 0f
                            dropTrayBounds.clear()
                        }
                    }
                    LazyRow(
                        Modifier.fillMaxSize().testTag("compact-tab-cards"),
                        state = cardState,
                        flingBehavior = rememberSnapFlingBehavior(cardState),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(horizontal = horizontalEdgePadding),
                    ) {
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
                                                            dragProxyPointerInOverview = pointerRoot - overviewOrigin
                                                            dragProxyHorizontalDeltaPx = delta.x
                                                            dragProxyTab = tab
                                                            dragProxyLabel = label
                                                            val useTray = dropTrayBounds.isNotEmpty()
                                                            val targetKeys = if (useTray) {
                                                                currentVisibleWorkspaces.map { it.id.toString() }.toSet()
                                                            } else {
                                                                selectorState.layoutInfo.visibleItemsInfo
                                                                    .mapNotNull { (it.key as? UUID)?.toString() }
                                                                    .toSet()
                                                            }
                                                            val activeBounds = if (useTray) dropTrayBounds else pillBounds
                                                            val targets = currentVisibleWorkspaces.mapNotNull { ws ->
                                                                val r = activeBounds[ws.id.toString()] ?: return@mapNotNull null
                                                                TabCardMotion.DropTarget(
                                                                    workspaceId = ws.id.toString(),
                                                                    isPrivate = ws.isPrivate,
                                                                    bounds = TabCardMotion.Bounds(r.left, r.top, r.right, r.bottom),
                                                                )
                                                            }
                                                            val hit = TabCardMotion.hitTestDropTarget(
                                                                pointerXPx = pointerRoot.x,
                                                                pointerYPx = pointerRoot.y,
                                                                visibleWorkspaceKeys = targetKeys,
                                                                targets = targets,
                                                                sourceWorkspaceId = currentWorkspaceId?.toString().orEmpty(),
                                                                sourceIsPrivate = currentIsPrivate || tab.isPrivate,
                                                                hasSafeUrl = SafeNavigationUrl.produce(tab.currentUrl) != null,
                                                                slopPx = dropSlopPx,
                                                            )
                                                            val nextHover = hit?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                                                            if (nextHover != null && nextHover != hoveredDropWorkspaceId) {
                                                                haptics.tick()
                                                            }
                                                            hoveredDropWorkspaceId = nextHover
                                                        } else {
                                                            hoveredDropWorkspaceId = null
                                                            if (dragProxyTab?.id == tab.id) {
                                                                dragProxyTab = null
                                                                dragProxyHorizontalDeltaPx = 0f
                                                            }
                                                        }
                                                    }
                                                }
                                            } finally {
                                                val ownsDrag = activeDragTabId == tab.id
                                                val dropTargetId = if (ownsDrag) hoveredDropWorkspaceId else null
                                                if (ownsDrag) {
                                                    activeDragTabId = null
                                                    hoveredDropWorkspaceId = null
                                                    if (dragProxyTab?.id == tab.id) {
                                                        dragProxyTab = null
                                                        dragProxyHorizontalDeltaPx = 0f
                                                    }
                                                    dropTrayBounds.clear()
                                                }
                                                isDraggingVertical = false
                                                if (lockedVertical) {
                                                    val offsetYDp = totalDy / density.density
                                                    val velPxPerSec = velocityTracker.calculateVelocity().y
                                                    val upwardVelDpPerMs = (-velPxPerSec / density.density) / 1000f
                                                    val heroActive = currentHeroProgress() < 0.99f
                                                    when {
                                                        releasedNormally && currentInteractive && totalDy > 0f && dropTargetId != null && !currentSelecting && !heroActive -> {
                                                            haptics.confirm()
                                                            dragOffsetYPx = 0f
                                                            mutate { currentOnDirectMove(tab.id, dropTargetId) }
                                                        }
                                                        releasedNormally && currentInteractive && TabCardMotion.shouldCommitSwipeUpClose(
                                                            offsetYDp = offsetYDp,
                                                            upwardVelocityDpPerMs = upwardVelDpPerMs,
                                                            selecting = currentSelecting,
                                                            heroActive = heroActive,
                                                        ) -> {
                                                            haptics.reject()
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
                                                            // Downward drags used the floating pill while the card stayed parked at 0f;
                                                            // reset immediately so the card doesn't flash-jump down on release.
                                                            if (!currentMotion || totalDy >= 0f) {
                                                                dragOffsetYPx = 0f
                                                            } else {
                                                                val startY = dragOffsetYPx
                                                                settleJob = cardScope.launch {
                                                                    animate(
                                                                        initialValue = startY,
                                                                        targetValue = 0f,
                                                                        animationSpec = OverviewMotion.snappySpring(),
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
                                            // Pure-GPU center-focus depth parallax while swiping through the carousel.
                                            // Keep settled 1:1 scale during hero transition so target rect matches seamlessly.
                                            val heroSettled = heroProgress() >= 0.99f
                                            val layoutInfo = cardState.layoutInfo
                                            val viewportSpan = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).toFloat()
                                            val itemInfo = layoutInfo.visibleItemsInfo.firstOrNull { it.key == tab.id }
                                            val focusFraction = if (motionEnabled && heroSettled && itemInfo != null && viewportSpan > 0f && !isDraggingVertical) {
                                                val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
                                                val itemCenter = itemInfo.offset + itemInfo.size / 2f
                                                val distance = kotlin.math.abs(itemCenter - viewportCenter)
                                                (distance / (itemInfo.size.toFloat().coerceAtLeast(1f))).coerceIn(0f, 1f)
                                            } else {
                                                0f
                                            }
                                            val carouselScale = 1f - 0.055f * focusFraction
                                            val carouselAlpha = 1f - 0.16f * focusFraction
                                            if (neighborDirection != 0) {
                                                val p = heroProgress()
                                                translationX = PageCardGeometry.neighborTranslationX(p, neighborDirection, neighborPartPx)
                                                translationY = PageCardGeometry.neighborTranslationY(p, neighborLiftPx) + effectiveOffsetY
                                                val scale = PageCardGeometry.neighborScale(p) * dragCardScale * carouselScale
                                                scaleX = scale
                                                scaleY = scale
                                                alpha = PageCardGeometry.neighborAlpha(p) * dragAlpha * carouselAlpha
                                            } else {
                                                translationX = 0f
                                                translationY = effectiveOffsetY
                                                val scale = dragCardScale * carouselScale
                                                scaleX = scale
                                                scaleY = scale
                                                alpha = dragAlpha * carouselAlpha
                                            }
                                        }
                                        .semantics { selected = highlighted },
                                    shape = RoundedCornerShape(LocalFlowlynxRadii.current.card),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                    ),
                                    border = BorderStroke(
                                        if (highlighted) 3.dp else 1.dp,
                                        if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    ),
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxSize().padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .graphicsLayer {
                                                    alpha = if (isActiveCard) PageCardGeometry.headerAlpha(heroProgress()) else 1f
                                                },
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Surface(
                                                modifier = Modifier.size(30.dp),
                                                shape = CircleShape,
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        imageVector = if (cardIsPrivate) FlowlynxIcons.ShieldLock else FlowlynxIcons.Language,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                }
                                            }
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("tab-identity-${tab.id}")
                                                    .testTag("tab-title-${tab.id}")
                                                    .clickable {
                                                        if (selecting) selection = if (tab.id in currentSelection) selection - tab.id else selection + tab.id else onSelect(tab.id)
                                                    },
                                            ) {
                                                Text(
                                                    label,
                                                    Modifier.testTag("tab-label-${tab.id}"),
                                                    style = MaterialTheme.typography.titleSmall.copy(
                                                        fontFamily = OutfitFontFamily,
                                                        fontWeight = FontWeight.ExtraBold,
                                                    ),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (domain.isNotBlank() && domain != label) {
                                                    Text(
                                                        domain,
                                                        Modifier.testTag("tab-domain-${tab.id}"),
                                                        style = FlowlynxMonoStyle.copy(fontSize = 10.sp),
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                            if (!selecting) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Box {
                                                        Surface(
                                                            onClick = { menu = true },
                                                            modifier = Modifier
                                                                .size(32.dp)
                                                                .testTag("tab-menu-${tab.id}")
                                                                .semantics { contentDescription = "Actions for tab $label" },
                                                            shape = CircleShape,
                                                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                                            contentColor = MaterialTheme.colorScheme.onSurface,
                                                        ) {
                                                            Box(contentAlignment = Alignment.Center) {
                                                                Icon(
                                                                    imageVector = FlowlynxIcons.MoreVert,
                                                                    contentDescription = null,
                                                                    modifier = Modifier.size(18.dp),
                                                                )
                                                            }
                                                        }
                                                        DropdownMenu(
                                                            expanded = menu && interactive,
                                                            onDismissRequest = { menu = false },
                                                            shape = RoundedCornerShape(22.dp),
                                                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                                        ) {
                                                            fun command(action: () -> Unit) { menu = false; mutate(action) }
                                                            if (!cardIsPrivate) {
                                                                DropdownMenuItem(
                                                                    modifier = Modifier.semantics { contentDescription = "${if (tab.isSharedPinned) "Unpin" else "Pin"} tab $label" },
                                                                    leadingIcon = { Icon(FlowlynxIcons.PushPin, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) },
                                                                    text = { Text(if (tab.isSharedPinned) "Unpin" else "Pin", style = MaterialTheme.typography.titleSmall) },
                                                                    onClick = { command { onPin(tab.id, !tab.isSharedPinned) } },
                                                                )
                                                                DropdownMenuItem(
                                                                    modifier = Modifier.semantics { contentDescription = "Move tab $label" },
                                                                    leadingIcon = { Icon(FlowlynxIcons.DriveFileMove, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) },
                                                                    text = { Text("Move to workspace", style = MaterialTheme.typography.titleSmall) },
                                                                    onClick = { command { onMove(listOf(tab.id)) } },
                                                                )
                                                            }
                                                            DropdownMenuItem(
                                                                modifier = Modifier.semantics { contentDescription = "Duplicate tab $label" },
                                                                leadingIcon = { Icon(FlowlynxIcons.Duplicate, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) },
                                                                text = { Text("Duplicate", style = MaterialTheme.typography.titleSmall) },
                                                                onClick = { command { onDuplicate(tab.id) } },
                                                            )
                                                            DropdownMenuItem(
                                                                modifier = Modifier.semantics { contentDescription = "Select multiple tabs starting with $label" },
                                                                leadingIcon = { Icon(FlowlynxIcons.Checklist, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) },
                                                                text = { Text("Select Multiple…", style = MaterialTheme.typography.titleSmall) },
                                                                onClick = {
                                                                    menu = false
                                                                    selecting = true
                                                                    selection = setOf(tab.id)
                                                                },
                                                            )
                                                            DropdownMenuItem(
                                                                modifier = Modifier.semantics { contentDescription = "Move earlier tab $label" },
                                                                text = { Text("Move earlier", style = MaterialTheme.typography.bodyMedium) },
                                                                enabled = query.isBlank() && owned.indexOf(tab) > 0,
                                                                onClick = { command { onReorder(tab.id, -1) } },
                                                            )
                                                            DropdownMenuItem(
                                                                modifier = Modifier.semantics { contentDescription = "Move later tab $label" },
                                                                text = { Text("Move later", style = MaterialTheme.typography.bodyMedium) },
                                                                enabled = query.isBlank() && owned.indexOf(tab) < owned.lastIndex,
                                                                onClick = { command { onReorder(tab.id, 1) } },
                                                            )
                                                        }
                                                    }
                                                    Surface(
                                                        onClick = {
                                                            haptics.reject()
                                                            mutate { onClose(tab.id) }
                                                        },
                                                        modifier = Modifier
                                                            .size(32.dp)
                                                            .testTag("tab-close-${tab.id}")
                                                            .semantics { contentDescription = "Close tab $label" },
                                                        shape = CircleShape,
                                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Icon(
                                                                imageVector = FlowlynxIcons.Close,
                                                                contentDescription = null,
                                                                modifier = Modifier.size(17.dp),
                                                            )
                                                        }
                                                    }
                                                }
                                            } else {
                                                Surface(
                                                    onClick = {
                                                        selection = if (tab.id in currentSelection) selection - tab.id else selection + tab.id
                                                    },
                                                    modifier = Modifier
                                                        .size(30.dp)
                                                        .testTag("tab-checkbox-${tab.id}")
                                                        .semantics {
                                                            contentDescription = if (highlighted) "Deselect tab $label" else "Select tab $label"
                                                            selected = highlighted
                                                        },
                                                    shape = CircleShape,
                                                    color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
                                                    contentColor = if (highlighted) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    border = if (highlighted) null else BorderStroke(1.5.dp, MaterialTheme.colorScheme.outlineVariant),
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        if (highlighted) {
                                                            Icon(
                                                                imageVector = FlowlynxIcons.Check,
                                                                contentDescription = "Selected for batch",
                                                                tint = MaterialTheme.colorScheme.onPrimary,
                                                                modifier = Modifier.size(17.dp).testTag("tab-batch-${tab.id}"),
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        Box(
                                            Modifier.fillMaxWidth().weight(1f).onGloballyPositioned {
                                                val visible = it.boundsInWindow()
                                                val full = it.boundsInWindow(clipBounds = false)
                                                if (!visible.isEmpty && full.width > 48f && full.height > 48f) {
                                                    onPreviewBounds(tab.id, full)
                                                }
                                            }.graphicsLayer {
                                                shape = previewClipShape
                                                clip = true
                                            }.background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                                .testTag("tab-preview-${tab.id}").clickable {
                                                    haptics.tap()
                                                    if (selecting) selection = if (tab.id in currentSelection) selection - tab.id else selection + tab.id else onSelect(tab.id)
                                                }.semantics {
                                                    contentDescription = TabsSheet.cardContentDescription(label, status, owned.indexOf(tab) + 1, owned.size, highlighted)
                                                    selected = highlighted
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            val bitmap = if (!tab.isPrivate || secure) TabPreviewCache.get(tab.id) else null
                                            if (bitmap != null && !bitmap.isRecycled) {
                                                Image(
                                                    bitmap.asImageBitmap(),
                                                    "Page preview for $domain",
                                                    Modifier.fillMaxSize().graphicsLayer {
                                                        // Keep the real preview ready underneath while the hero snapshot
                                                        // cross-fades out over the final 8% of the flight for zero pop.
                                                        alpha = if (hiddenHeroTabId == tab.id) {
                                                            ((heroProgress() - 0.90f) / 0.10f).coerceIn(0f, 1f)
                                                        } else {
                                                            1f
                                                        }
                                                    },
                                                    contentScale = ContentScale.Crop,
                                                    alignment = Alignment.TopCenter,
                                                )
                                            } else {
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = if (cardIsPrivate) FlowlynxIcons.ShieldLock else FlowlynxIcons.Language,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(34.dp),
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                                    )
                                                    Text(
                                                        domain.ifBlank { "New tab" },
                                                        style = FlowlynxMonoStyle,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                                    )
                                                }
                                            }
                                            // V4 bottom-left status badge inside framed preview
                                            val pillText = when {
                                                selecting && highlighted -> "Selected"
                                                isCurrent -> "Active"
                                                else -> domain.ifBlank { "Tab" }
                                            }
                                            Surface(
                                                modifier = Modifier
                                                    .align(Alignment.BottomStart)
                                                    .padding(10.dp)
                                                    .graphicsLayer {
                                                        alpha = if (isActiveCard) PageCardGeometry.headerAlpha(heroProgress()) else 1f
                                                    },
                                                shape = CircleShape,
                                                color = if (isCurrent || (selecting && highlighted)) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                                },
                                                contentColor = if (isCurrent || (selecting && highlighted)) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                ) {
                                                    if (isCurrent) {
                                                        Box(
                                                            Modifier
                                                                .size(6.dp)
                                                                .background(MaterialTheme.colorScheme.onPrimary, CircleShape)
                                                                .testTag("tab-current-${tab.id}")
                                                                .semantics { contentDescription = "Current tab" },
                                                        )
                                                    }
                                                    Text(
                                                        text = pillText,
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontWeight = FontWeight.ExtraBold,
                                                            letterSpacing = 0.sp,
                                                        ),
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        }
                                        if (status != "Active") {
                                            Row(
                                                Modifier.fillMaxWidth().padding(horizontal = 4.dp).testTag("tab-status-${tab.id}"),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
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
                    }
                }
                if (filtered.isNotEmpty()) {
                    Text(
                        text = "Swipe up to close · Drag down to a workspace to move",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        textAlign = TextAlign.Center,
                    )
                }
            }

            if (selecting) {
                // CAP-5 Batch Action Bar swaps cleanly for the Workspace Dock while selecting.
                val allFilteredSelected = filtered.isNotEmpty() && filtered.all { it.id in currentSelection }
                Column(
                    Modifier.fillMaxWidth().navigationBarsPadding().onSizeChanged { dockHeight = it.height }
                        .padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().testTag("batch-action-bar"),
                        shape = RoundedCornerShape(26.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shadowElevation = 6.dp,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    onClick = { selecting = false; selection = emptySet() },
                                    modifier = Modifier
                                        .size(36.dp)
                                        .testTag("batch-exit-button")
                                        .semantics { contentDescription = "Cancel selection" },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(FlowlynxIcons.Close, null, Modifier.size(18.dp))
                                    }
                                }
                                Column {
                                    Text(
                                        text = "${currentSelection.size} selected",
                                        modifier = Modifier.testTag("batch-count-label"),
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontFamily = OutfitFontFamily,
                                            fontWeight = FontWeight.ExtraBold,
                                        ),
                                    )
                                    Text(
                                        text = if (allFilteredSelected) "Deselect all" else "Select all",
                                        modifier = Modifier
                                            .clickable(enabled = filtered.isNotEmpty()) {
                                                selection = if (allFilteredSelected) emptySet() else selection + filtered.map { it.id }
                                            }
                                            .testTag("batch-select-all-button"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (!isPrivate) {
                                    val moveDescription = pluralStringResource(
                                        R.plurals.move_tab_count,
                                        currentSelection.size,
                                        currentSelection.size,
                                    )
                                    Button(
                                        onClick = { onMove(currentSelection.toList()) },
                                        enabled = currentSelection.isNotEmpty(),
                                        shape = CircleShape,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .height(38.dp)
                                            .testTag("batch-move-button")
                                            .semantics { contentDescription = moveDescription },
                                    ) {
                                        Icon(FlowlynxIcons.DriveFileMove, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("Move", style = MaterialTheme.typography.labelMedium)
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
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.errorContainer,
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                    ),
                                    modifier = Modifier
                                        .height(38.dp)
                                        .testTag("batch-close-button")
                                        .semantics { contentDescription = "Close ${currentSelection.size} selected tabs" },
                                ) {
                                    Icon(FlowlynxIcons.Delete, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Close", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            } else {
                // V4 Bottom Zen Workspace Dock: Named pills + smooth rounded pill indicator + New Workspace / New Tab footer
                Column(
                    Modifier.fillMaxWidth().navigationBarsPadding().onSizeChanged { dockHeight = it.height }
                        .padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 14.dp).testTag("workspace-dock"),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val indicatorColor = MaterialTheme.colorScheme.primary
                    Box(Modifier.fillMaxWidth().clipToBounds()) {
                        // Zero-relayout GPU-drawn active workspace pill indicator.
                        Box(
                            Modifier
                                .align(Alignment.CenterStart)
                                .fillMaxWidth()
                                .height(activePillHeightDp)
                                .drawBehind {
                                    val w = (indicatorScale.value * indicatorBasePx).coerceAtLeast(0f)
                                    if (activePillSlot != null && w > 0.5f) {
                                        val h = size.height
                                        val radius = h / 2f
                                        drawRoundRect(
                                            color = indicatorColor,
                                            topLeft = Offset(indicatorX.value, 0f),
                                            size = Size(w, h),
                                            cornerRadius = CornerRadius(radius, radius),
                                        )
                                    }
                                }
                                .testTag("workspace-dock-indicator"),
                        )
                        LazyRow(
                            Modifier.fillMaxWidth().testTag("compact-workspace-selector"),
                            state = selectorState,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(horizontal = 2.dp),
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
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                    border = when {
                                        isDropHovered -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                        chosen -> null
                                        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    },
                                ) {
                                    Row(
                                        Modifier
                                            .height(40.dp)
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
                                                    haptics.confirm()
                                                    rememberSelectorPosition()
                                                    triggerWash(ws.id.toString())
                                                    resetLocalTransient()
                                                    onWorkspace(ws.id)
                                                },
                                                onLongClick = {
                                                    if (interactive) {
                                                        haptics.longPress()
                                                        onEditWorkspace(ws.id)
                                                    }
                                                },
                                            )
                                            .semantics {
                                                contentDescription = a11y
                                                selected = chosen
                                            }
                                            .padding(horizontal = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    ) {
                                        com.flowlynx.ui.theme.WorkspaceGlyph(
                                            token = ws.emoji,
                                            isPrivate = ws.isPrivate,
                                            size = 16.dp,
                                        )
                                        Text(
                                            text = ws.name,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Surface(
                                            shape = CircleShape,
                                            color = if (chosen) {
                                                MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.2f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHighest
                                            },
                                        ) {
                                            Text(
                                                text = ws.visibleCount().toString(),
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontWeight = FontWeight.ExtraBold,
                                                    letterSpacing = 0.sp,
                                                ),
                                                color = if (chosen) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            )
                                        }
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
                                        Row(
                                            Modifier
                                                .height(40.dp)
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
                                                .padding(horizontal = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(
                                                imageVector = FlowlynxIcons.ShieldLock,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Text(
                                                "Private",
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            onClick = {
                                if (interactive) {
                                    haptics.tap()
                                    onManage(true)
                                }
                            },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier
                                .height(44.dp)
                                .semantics { contentDescription = "Create workspace" },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Icon(
                                    imageVector = FlowlynxIcons.CreateNewFolder,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    "New Workspace",
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                )
                            }
                        }
                        Surface(
                            onClick = {
                                haptics.confirm()
                                onNew()
                            },
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            shadowElevation = 6.dp,
                            modifier = Modifier.height(44.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = FlowlynxIcons.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    if (isPrivate) "New Private Tab" else "New Tab",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontFamily = OutfitFontFamily,
                                        fontWeight = FontWeight.ExtraBold,
                                    ),
                                    maxLines = 1,
                                )
                            }
                        }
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

        // Sleek spring-expanded wrapped workspace drop tray while dragging a tab downward:
        // makes every workspace reachable one-handed with zero horizontal scrolling.
        val dropTrayVisible = dragProxyTab != null && visibleWorkspaces.isNotEmpty()
        val dropScrimAlpha by animateFloatAsState(
            targetValue = if (dropTrayVisible) 0.28f else 0f,
            animationSpec = if (motionEnabled) tween(160) else snap(),
            label = "workspace-drop-scrim-alpha",
        )
        if (dropScrimAlpha > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = dropScrimAlpha)),
            )
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = dropTrayVisible,
            enter = if (motionEnabled) {
                androidx.compose.animation.fadeIn(tween(150)) +
                    androidx.compose.animation.slideInVertically(
                        animationSpec = spring(
                            dampingRatio = 0.78f,
                            stiffness = Spring.StiffnessMedium,
                        ),
                        initialOffsetY = { it / 3 },
                    ) +
                    androidx.compose.animation.scaleIn(
                        animationSpec = spring(
                            dampingRatio = 0.78f,
                            stiffness = Spring.StiffnessMedium,
                        ),
                        initialScale = 0.94f,
                    )
            } else {
                androidx.compose.animation.fadeIn(tween(0))
            },
            exit = if (motionEnabled) {
                androidx.compose.animation.fadeOut(tween(110)) +
                    androidx.compose.animation.slideOutVertically(
                        animationSpec = tween(120),
                        targetOffsetY = { it / 3 },
                    )
            } else {
                androidx.compose.animation.fadeOut(tween(0))
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 12.dp, end = 12.dp, bottom = 74.dp)
                .testTag("workspace-drop-tray"),
        ) {
            val draggedTab = dragProxyTab
            val sourceIsPriv = isPrivate || draggedTab?.isPrivate == true
            val hasSafeDragUrl = draggedTab != null && SafeNavigationUrl.produce(draggedTab.currentUrl) != null
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.97f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)),
                shadowElevation = 10.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = if (hoveredDropWorkspaceId != null) {
                            val targetName = visibleWorkspaces.firstOrNull { it.id == hoveredDropWorkspaceId }?.name.orEmpty()
                            "Drop to move to $targetName"
                        } else {
                            "Drop on a workspace to move"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = OutfitFontFamily,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = if (hoveredDropWorkspaceId != null) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                    androidx.compose.foundation.layout.FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        visibleWorkspaces.forEach { ws ->
                            val isCurrent = ws.id == workspaceId
                            val isHovered = hoveredDropWorkspaceId == ws.id
                            val eligible = com.flowlynx.browser.workspaces.WorkspaceManager.moveBlockReason(
                                sameWorkspace = isCurrent,
                                sourceIsPrivate = sourceIsPriv,
                                destIsPrivate = ws.isPrivate,
                                hasSafeUrl = hasSafeDragUrl,
                            ) == null
                            val chipScale by animateFloatAsState(
                                targetValue = if (isHovered) 1.08f else 1f,
                                animationSpec = if (motionEnabled) {
                                    spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMedium)
                                } else {
                                    snap()
                                },
                                label = "drop-tray-chip-scale-${ws.id}",
                            )
                            Surface(
                                modifier = Modifier
                                    .testTag("workspace-drop-chip-${ws.id}")
                                    .graphicsLayer {
                                        scaleX = chipScale
                                        scaleY = chipScale
                                        alpha = if (eligible) 1f else 0.45f
                                    }
                                    .onGloballyPositioned { coords ->
                                        dropTrayBounds[ws.id.toString()] = coords.boundsInRoot()
                                    },
                                shape = CircleShape,
                                color = when {
                                    isHovered -> MaterialTheme.colorScheme.primaryContainer
                                    isCurrent -> MaterialTheme.colorScheme.surfaceContainerHighest
                                    else -> MaterialTheme.colorScheme.surfaceContainer
                                },
                                contentColor = when {
                                    isHovered -> MaterialTheme.colorScheme.onPrimaryContainer
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                border = when {
                                    isHovered -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                    else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                },
                                shadowElevation = if (isHovered) 6.dp else 0.dp,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .height(42.dp)
                                        .padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    com.flowlynx.ui.theme.WorkspaceGlyph(
                                        token = ws.emoji,
                                        isPrivate = ws.isPrivate,
                                        size = 16.dp,
                                    )
                                    Text(
                                        text = ws.name,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (isHovered) FontWeight.ExtraBold else FontWeight.SemiBold,
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Surface(
                                        shape = CircleShape,
                                        color = if (isHovered) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        },
                                    ) {
                                        Text(
                                            text = ws.visibleCount().toString(),
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = if (isHovered) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Expressive miniature portrait tab card following the user's pointer smoothly.
        dragProxyTab?.let { proxyTab ->
            val proxyBitmap = if (!proxyTab.isPrivate || secure) TabPreviewCache.get(proxyTab.id) else null
            val edgeMarginPx = with(density) { 10.dp.toPx() }
            val hoveringTarget = hoveredDropWorkspaceId != null
            val hoveredTargetName = visibleWorkspaces.firstOrNull { it.id == hoveredDropWorkspaceId }?.name
            val miniCardScale = remember(proxyTab.id) { Animatable(if (motionEnabled) 0.72f else 1f) }
            LaunchedEffect(proxyTab.id, hoveringTarget, motionEnabled) {
                val targetScale = if (hoveringTarget) 0.88f else 1f
                if (motionEnabled) {
                    miniCardScale.animateTo(
                        targetValue = targetScale,
                        animationSpec = spring(
                            dampingRatio = 0.72f,
                            stiffness = Spring.StiffnessMedium,
                        ),
                    )
                } else {
                    miniCardScale.snapTo(targetScale)
                }
            }
            val targetTilt = if (motionEnabled) {
                (dragProxyHorizontalDeltaPx * 0.22f).coerceIn(-6f, 6f)
            } else {
                0f
            }
            val animatedTilt by animateFloatAsState(
                targetValue = targetTilt,
                animationSpec = if (motionEnabled) {
                    spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow)
                } else {
                    snap()
                },
                label = "mini-card-drag-tilt",
            )
            Surface(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .size(width = 116.dp, height = 152.dp)
                    .graphicsLayer {
                        val (tx, ty) = TabCardMotion.dragProxyTopLeft(
                            pointerXPx = dragProxyPointerInOverview.x,
                            pointerYPx = dragProxyPointerInOverview.y,
                            proxyWidthPx = size.width,
                            proxyHeightPx = size.height,
                            containerWidthPx = overviewSize.width.toFloat(),
                            containerHeightPx = overviewSize.height.toFloat(),
                            edgeMarginPx = edgeMarginPx,
                        )
                        translationX = tx
                        translationY = ty
                        scaleX = miniCardScale.value
                        scaleY = miniCardScale.value
                        rotationZ = animatedTilt
                        shadowElevation = if (hoveringTarget) 14.dp.toPx() else 10.dp.toPx()
                    }
                    .testTag("tab-drag-proxy-${proxyTab.id}"),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(
                    width = if (hoveringTarget) 2.dp else 1.25.dp,
                    color = if (hoveringTarget) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    // Miniature card header bar matching full Flowlynx tab cards
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Surface(
                            modifier = Modifier.size(18.dp),
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    painterResource(R.drawable.ic_site),
                                    contentDescription = null,
                                    modifier = Modifier.size(11.dp),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                        Text(
                            text = dragProxyLabel.ifBlank { "Moving tab" },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = OutfitFontFamily,
                                fontWeight = FontWeight.Bold,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    // Miniature live preview body
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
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
                                    modifier = Modifier.size(28.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                )
                            }
                            if (!hoveredTargetName.isNullOrBlank()) {
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(6.dp),
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ) {
                                    Text(
                                        text = "\u2192 $hoveredTargetName",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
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
