package com.flowlynx.browser.extensions

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowlynx.R
import com.flowlynx.browser.ime.PrivateKeyboardGuard
import com.flowlynx.browser.input.rememberFlowlynxHaptics
import com.flowlynx.browser.panels.ExpressiveCardDivider
import com.flowlynx.browser.panels.ExpressiveDestructivePill
import com.flowlynx.browser.panels.ExpressiveMonoBadge
import com.flowlynx.browser.panels.ExpressivePanelEntry
import com.flowlynx.browser.panels.ExpressivePanelHeader
import com.flowlynx.browser.panels.ExpressiveSectionLabel
import com.flowlynx.browser.panels.ExpressiveTonalCard
import com.flowlynx.browser.panels.expressiveSharedAxisXTransition
import com.flowlynx.browser.tabs.OverviewMotion
import com.flowlynx.browser.tabs.rememberOverviewMotionEnabled
import com.flowlynx.ui.theme.FlowlynxIcons
import com.flowlynx.ui.theme.FlowlynxMonoStyle
import com.flowlynx.ui.theme.OutfitFontFamily
import kotlinx.coroutines.delay
import java.util.Locale

private enum class ExtensionsTab {
    INSTALLED,
    STORE,
}

/**
 * CAP-7 Material 3 Expressive Extensions panel with Installed manager and
 * Mozilla Add-ons (AMO) Store discovery.
 *
 * Strictly engine-backed: every installed card shows its real GeckoView icon,
 * real `enable`/`disable(EnableSource.USER)` switch, `Open` popup action, and
 * uninstall flow; the Store tab queries Mozilla Add-ons for Android-compatible
 * extensions and installs verified HTTPS `.xpi` packages through GeckoView's
 * native consent flow (plus offline bundled uBlock Origin).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExtensionsPanel(
    state: ExtensionsPanelState.Snapshot,
    isPrivate: Boolean,
    installActive: Boolean,
    installedIcons: Map<String, Bitmap> = emptyMap(),
    onBack: () -> Unit,
    onToggleEnabled: (extensionId: String, targetEnabled: Boolean) -> Unit,
    onTogglePrivateBrowsing: (extensionId: String, allowInPrivate: Boolean) -> Unit = { _, _ -> },
    onOpenPopup: (extensionId: String) -> Unit,
    onRequestUninstall: (extensionId: String) -> Unit,
    onCancelUninstall: () -> Unit,
    onConfirmUninstall: (extensionId: String) -> Unit,
    onInstallFromUrl: (verifiedUrl: String) -> Unit,
    onInvalidUrl: () -> Unit,
    onPickFile: () -> Unit,
    onInstallBundledUblock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motionEnabled = rememberOverviewMotionEnabled()
    val haptics = rememberFlowlynxHaptics()
    var activeTab by remember { mutableStateOf(ExtensionsTab.INSTALLED) }

    // RAM-only input drafts.
    var urlDraft by remember { mutableStateOf("") }
    var urlError by remember { mutableStateOf<String?>(null) }
    var manualInstallExpanded by remember { mutableStateOf(false) }
    val invalidUrlMessage = stringResource(R.string.extensions_invalid_url)

    // RAM-only AMO Store state.
    var storeQuery by remember { mutableStateOf("") }
    var storeItems by remember { mutableStateOf(AmoExtensionStore.curatedFallback) }
    var storeLoading by remember { mutableStateOf(false) }
    var storeFromNetwork by remember { mutableStateOf(false) }
    var storeLoadedOnce by remember { mutableStateOf(false) }
    var selectedStoreItem by remember { mutableStateOf<AmoExtensionStore.StoreExtensionItem?>(null) }
    val scrollState = rememberScrollState()

    BackHandler(enabled = selectedStoreItem != null) {
        selectedStoreItem = null
    }

    // Live AMO fetch when Store tab is open or search query changes (debounced).
    LaunchedEffect(activeTab, storeQuery) {
        if (activeTab != ExtensionsTab.STORE) return@LaunchedEffect
        val q = storeQuery.trim()
        if (q.isNotEmpty()) {
            delay(280)
        } else if (storeLoadedOnce && storeFromNetwork) {
            return@LaunchedEffect
        }
        storeLoading = true
        val result = AmoExtensionFetcher.fetchStoreExtensions(q)
        storeItems = result.items
        storeFromNetwork = result.fromNetwork
        storeLoadedOnce = true
        storeLoading = false
    }

    val installedById = remember(state.items) { state.items.associateBy { it.id } }

    fun submitUrl() {
        if (installActive) return
        val verified = ExtensionInstaller.validateRemoteXpiUrl(urlDraft)
        if (verified == null) {
            urlError = invalidUrlMessage
            onInvalidUrl()
            return
        }
        urlError = null
        onInstallFromUrl(verified)
    }

    Box(modifier = modifier.fillMaxSize()) {
    ExpressivePanelEntry(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .testTag("extensions-panel"),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ExpressivePanelHeader(
                title = stringResource(R.string.extensions_title),
                subtitle = if (state.items.isEmpty()) {
                    "Browse Mozilla Add-ons or install an .xpi"
                } else {
                    "${state.items.size} installed • ${state.enabledCount} active"
                },
                isPrivate = isPrivate,
                onBack = onBack,
                backContentDescription = "Close extensions",
                backTestTag = "extensions-back-button",
                trailing = if (state.enabledCount > 0) {
                    {
                        ExpressiveMonoBadge(
                            text = "${state.enabledCount} ON",
                            highlighted = true,
                        )
                    }
                } else {
                    null
                },
            )

            // V4 Segmented Mode Switcher: Installed | Store
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("extensions-tab-switcher"),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ExtensionsTabButton(
                        label = if (state.items.isEmpty()) "Installed" else "Installed (${state.items.size})",
                        icon = FlowlynxIcons.Extension,
                        selected = activeTab == ExtensionsTab.INSTALLED,
                        onClick = {
                            haptics.tick()
                            activeTab = ExtensionsTab.INSTALLED
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("extensions-tab-installed"),
                    )
                    ExtensionsTabButton(
                        label = "Store",
                        icon = FlowlynxIcons.Storefront,
                        selected = activeTab == ExtensionsTab.STORE,
                        onClick = {
                            haptics.tick()
                            activeTab = ExtensionsTab.STORE
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("extensions-tab-store"),
                    )
                }
            }

            if (isPrivate) {
                ExpressiveTonalCard(
                    cornerRadius = 20.dp,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Text(
                        text = stringResource(R.string.extensions_private_notice),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }

            AnimatedContent(
                targetState = activeTab,
                transitionSpec = {
                    expressiveSharedAxisXTransition(
                        forward = targetState == ExtensionsTab.STORE,
                        motionEnabled = motionEnabled,
                    )
                },
                label = "extensions-tab-content",
            ) { tab ->
                when (tab) {
                    ExtensionsTab.INSTALLED -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            ExpressiveSectionLabel("Installed")

                            if (state.items.isEmpty()) {
                                ExpressiveTonalCard(cornerRadius = 26.dp, verticalSpacing = 12.dp) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Surface(
                                            modifier = Modifier.size(44.dp),
                                            shape = RoundedCornerShape(15.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(FlowlynxIcons.Extension, null, Modifier.size(22.dp))
                                            }
                                        }
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Text(
                                                text = "No extensions yet",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text = stringResource(R.string.extensions_no_installed),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.testTag("extensions-empty-state"),
                                            )
                                        }
                                    }
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Button(
                                            onClick = { activeTab = ExtensionsTab.STORE },
                                            modifier = Modifier.heightIn(min = 46.dp),
                                        ) {
                                            Icon(FlowlynxIcons.Storefront, null, Modifier.size(18.dp))
                                            Spacer(Modifier.width(7.dp))
                                            Text("Browse Store")
                                        }
                                        if (!state.ublockInstalled) {
                                            FilledTonalButton(
                                                onClick = onInstallBundledUblock,
                                                enabled = !installActive,
                                                modifier = Modifier
                                                    .heightIn(min = 46.dp)
                                                    .testTag("extensions-install-ublock-button"),
                                            ) {
                                                Icon(FlowlynxIcons.ShieldLock, null, Modifier.size(17.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(stringResource(R.string.extensions_install_ublock))
                                            }
                                        }
                                    }
                                }
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    for (item in state.items) {
                                        val isBusy = item.id in state.inFlightIds
                                        val confirmingUninstall = state.pendingUninstallId == item.id
                                        InstalledExtensionCard(
                                            item = item,
                                            iconBitmap = installedIcons[item.id],
                                            busy = isBusy,
                                            confirmingUninstall = confirmingUninstall,
                                            onToggleEnabled = { next -> onToggleEnabled(item.id, next) },
                                            onTogglePrivateBrowsing = { next -> onTogglePrivateBrowsing(item.id, next) },
                                            onOpenPopup = { onOpenPopup(item.id) },
                                            onRequestUninstall = { onRequestUninstall(item.id) },
                                            onCancelUninstall = onCancelUninstall,
                                            onConfirmUninstall = { onConfirmUninstall(item.id) },
                                        )
                                    }
                                }

                                // Quick prompt to discover more extensions
                                Surface(
                                    onClick = { activeTab = ExtensionsTab.STORE },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(22.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 13.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Icon(FlowlynxIcons.Storefront, null, Modifier.size(20.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = "Get more extensions",
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                                            )
                                            Text(
                                                text = "Browse Android add-ons from Mozilla Add-ons",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                            )
                                        }
                                        Icon(FlowlynxIcons.ChevronRight, null, Modifier.size(20.dp))
                                    }
                                }
                            }

                            // Collapsible Advanced Manual Install (.xpi URL / Local File)
                            ExpressiveTonalCard(cornerRadius = 24.dp, verticalSpacing = 10.dp) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(role = Role.Button) {
                                            manualInstallExpanded = !manualInstallExpanded
                                        }
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = FlowlynxIcons.FolderOpen,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = "Install from .xpi URL or file",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = "Direct HTTPS .xpi package or local file",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Icon(
                                        imageVector = if (manualInstallExpanded) FlowlynxIcons.ExpandLess else FlowlynxIcons.ExpandMore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }

                                AnimatedVisibility(
                                    visible = manualInstallExpanded,
                                    enter = if (motionEnabled) {
                                        expandVertically(tween(200, easing = OverviewMotion.EMPHASIZED_DECELERATE)) +
                                            fadeIn(tween(180))
                                    } else {
                                        fadeIn(tween(0))
                                    },
                                    exit = if (motionEnabled) {
                                        shrinkVertically(tween(160, easing = OverviewMotion.EMPHASIZED_ACCELERATE)) +
                                            fadeOut(tween(120))
                                    } else {
                                        fadeOut(tween(0))
                                    },
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        PrivateKeyboardGuard(enabled = isPrivate) {
                                            OutlinedTextField(
                                                value = urlDraft,
                                                onValueChange = { next ->
                                                    urlDraft = next
                                                    if (urlError != null) urlError = null
                                                },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("extensions-url-input"),
                                                singleLine = true,
                                                placeholder = { Text(stringResource(R.string.extensions_url_hint)) },
                                                isError = urlError != null,
                                                supportingText = urlError?.let { err -> { Text(err) } },
                                                keyboardOptions = KeyboardOptions(
                                                    keyboardType = KeyboardType.Uri,
                                                    imeAction = ImeAction.Done,
                                                ),
                                                keyboardActions = KeyboardActions(onDone = { if (!installActive) submitUrl() }),
                                            )
                                        }
                                        FlowRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Button(
                                                onClick = { submitUrl() },
                                                enabled = !installActive,
                                                modifier = Modifier
                                                    .heightIn(min = 46.dp)
                                                    .testTag("extensions-install-url-button"),
                                            ) {
                                                Text(stringResource(R.string.extensions_install))
                                            }
                                            FilledTonalButton(
                                                onClick = onPickFile,
                                                enabled = !installActive,
                                                modifier = Modifier
                                                    .heightIn(min = 46.dp)
                                                    .testTag("extensions-pick-file-button"),
                                            ) {
                                                Text(stringResource(R.string.extensions_pick_file))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    ExtensionsTab.STORE -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("extensions-store-tab"),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            // Store Search Pill
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                                        modifier = Modifier.size(19.dp),
                                    )
                                    Box(
                                        modifier = Modifier.weight(1f),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        if (storeQuery.isEmpty()) {
                                            Text(
                                                text = "Search Mozilla Add-ons…",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        PrivateKeyboardGuard(enabled = isPrivate) {
                                            BasicTextField(
                                                value = storeQuery,
                                                onValueChange = { storeQuery = it.take(AmoExtensionStore.MAX_QUERY_LENGTH) },
                                                singleLine = true,
                                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("extensions-store-search"),
                                            )
                                        }
                                    }
                                    if (storeQuery.isNotEmpty()) {
                                        Surface(
                                            onClick = { storeQuery = "" },
                                            modifier = Modifier
                                                .size(28.dp)
                                                .semantics { contentDescription = "Clear store search" },
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                            contentColor = MaterialTheme.colorScheme.onSurface,
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(FlowlynxIcons.Close, null, Modifier.size(15.dp))
                                            }
                                        }
                                    }
                                }
                            }

                            if (storeLoading) {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .clip(CircleShape),
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                ExpressiveSectionLabel(
                                    if (storeQuery.isBlank()) "Popular for Android" else "Search Results",
                                )
                                ExpressiveMonoBadge(
                                    text = if (storeFromNetwork) "AMO LIVE" else "CURATED",
                                    highlighted = storeFromNetwork,
                                )
                            }

                            if (storeItems.isEmpty() && !storeLoading) {
                                ExpressiveTonalCard(cornerRadius = 22.dp) {
                                    Text(
                                        text = "No matching Android extensions found. Try another search or install a direct .xpi URL from the Installed tab.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    for (storeItem in storeItems) {
                                        val installedItem = installedById[storeItem.id]
                                        StoreExtensionCard(
                                            item = storeItem,
                                            installed = installedItem != null,
                                            installActive = installActive,
                                            onOpenDetails = { selectedStoreItem = storeItem },
                                            onInstall = {
                                                if (storeItem.isBundledUblock) {
                                                    onInstallBundledUblock()
                                                } else {
                                                    onInstallFromUrl(storeItem.xpiUrl)
                                                }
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
    }

        // Single-sheet invariant: in-sheet Store Detail Drawer overlay preserves store scroll position.
        val detailItem = selectedStoreItem
        AnimatedVisibility(
            visible = detailItem != null,
            enter = fadeIn(tween(if (motionEnabled) 180 else 0)),
            exit = fadeOut(tween(if (motionEnabled) 140 else 0)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.48f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { selectedStoreItem = null },
                    )
                    .testTag("store-detail-scrim"),
            )
        }
        AnimatedVisibility(
            visible = detailItem != null,
            enter = slideInVertically(tween(if (motionEnabled) 220 else 0)) { it } +
                fadeIn(tween(if (motionEnabled) 180 else 0)),
            exit = slideOutVertically(tween(if (motionEnabled) 170 else 0)) { it } +
                fadeOut(tween(if (motionEnabled) 140 else 0)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            if (detailItem != null) {
                val installedMatch = installedById[detailItem.id]
                StoreExtensionDetailDrawer(
                    item = detailItem,
                    installed = installedMatch,
                    installedIconBitmap = installedMatch?.let { installedIcons[it.id] },
                    installActive = installActive,
                    onInstall = {
                        selectedStoreItem = null
                        if (detailItem.isBundledUblock) {
                            onInstallBundledUblock()
                        } else {
                            onInstallFromUrl(detailItem.xpiUrl)
                        }
                    },
                    onOpen = {
                        val id = installedMatch?.id ?: detailItem.id
                        selectedStoreItem = null
                        onOpenPopup(id)
                    },
                    onClose = { selectedStoreItem = null },
                )
            }
        }
    }
}

@Composable
private fun ExtensionsTabButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .height(42.dp)
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick,
            ),
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Icon(icon, null, Modifier.size(17.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFamily = OutfitFontFamily,
                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Bold,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ExtensionIconBadge(
    bitmap: Bitmap?,
    isUblock: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.size(40.dp),
        shape = RoundedCornerShape(13.dp),
        color = if (bitmap != null) {
            MaterialTheme.colorScheme.surfaceContainerLowest
        } else {
            MaterialTheme.colorScheme.primaryContainer
        },
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(if (bitmap != null) 5.dp else 0.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null && !bitmap.isRecycled) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(8.dp)),
                )
            } else {
                Icon(
                    imageVector = if (isUblock) FlowlynxIcons.ShieldLock else FlowlynxIcons.Extension,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstalledExtensionCard(
    item: ExtensionsPanelState.InstalledExtensionItem,
    iconBitmap: Bitmap?,
    busy: Boolean,
    confirmingUninstall: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onTogglePrivateBrowsing: (Boolean) -> Unit,
    onOpenPopup: () -> Unit,
    onRequestUninstall: () -> Unit,
    onCancelUninstall: () -> Unit,
    onConfirmUninstall: () -> Unit,
) {
    val openLabel = stringResource(R.string.extensions_open_popup)
    val openDesc = stringResource(R.string.extensions_popup_open_desc, item.name)
    val uninstallLabel = stringResource(R.string.extensions_uninstall)
    val contentAlpha = if (!busy) 1f else 0.5f
    val haptics = rememberFlowlynxHaptics()

    ExpressiveTonalCard(
        modifier = Modifier.testTag("extension-card-${item.id}"),
        cornerRadius = 24.dp,
        verticalSpacing = 10.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .toggleable(
                    value = item.enabled,
                    enabled = !busy,
                    role = Role.Switch,
                    onValueChange = { next ->
                        haptics.toggle(next)
                        onToggleEnabled(next)
                    },
                )
                .semantics(mergeDescendants = true) {
                    stateDescription = if (item.enabled) "On" else "Off"
                }
                .testTag("extension-switch-${item.id}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExtensionIconBadge(
                bitmap = iconBitmap,
                isUblock = ExtensionInstaller.isUblockId(item.id),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = OutfitFontFamily,
                            fontWeight = FontWeight.ExtraBold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    ExpressiveMonoBadge(
                        text = if (item.enabled) "ON" else "OFF",
                        highlighted = item.enabled,
                    )
                }
                val metaLine = buildString {
                    if (item.version.isNotEmpty()) append("v").append(item.version)
                    if (item.description.isNotEmpty()) {
                        if (isNotEmpty()) append(" • ")
                        append(item.description)
                    }
                }
                if (metaLine.isNotEmpty()) {
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Switch(
                checked = item.enabled,
                enabled = !busy,
                onCheckedChange = null,
            )
        }

        ExpressiveCardDivider()

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .toggleable(
                    value = item.allowedInPrivateBrowsing,
                    enabled = !busy,
                    role = Role.Switch,
                    onValueChange = { next ->
                        haptics.toggle(next)
                        onTogglePrivateBrowsing(next)
                    },
                )
                .semantics(mergeDescendants = true) {
                    stateDescription = if (item.allowedInPrivateBrowsing) "Allowed" else "Off"
                }
                .testTag("extension-private-switch-${item.id}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = FlowlynxIcons.ShieldLock,
                contentDescription = null,
                tint = if (item.allowedInPrivateBrowsing) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(18.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = stringResource(R.string.extensions_allow_private_title),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
                )
                Text(
                    text = stringResource(R.string.extensions_allow_private_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                )
            }
            Switch(
                checked = item.allowedInPrivateBrowsing,
                enabled = !busy,
                onCheckedChange = null,
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Three-way Open contract: hide completely when neither popup nor options page exists.
            if (item.isOpenable) {
                FilledTonalButton(
                    onClick = {
                        haptics.tap()
                        onOpenPopup()
                    },
                    enabled = item.enabled && !busy,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 42.dp)
                        .testTag("extension-open-${item.id}")
                        .semantics { contentDescription = openDesc },
                ) {
                    Icon(FlowlynxIcons.OpenInNew, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(openLabel)
                }
            }
            ExpressiveDestructivePill(
                label = uninstallLabel,
                enabled = !busy,
                onClick = onRequestUninstall,
                contentDescriptionText = "$uninstallLabel ${item.name}",
                modifier = Modifier.testTag("extension-uninstall-${item.id}"),
            )
        }

        if (confirmingUninstall) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("extension-uninstall-confirm-${item.id}"),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.extensions_uninstall_confirm, item.name),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            onClick = onCancelUninstall,
                            enabled = !busy,
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Text(
                                text = stringResource(android.R.string.cancel),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                        Button(
                            onClick = onConfirmUninstall,
                            enabled = !busy,
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .testTag("extension-confirm-uninstall-${item.id}"),
                        ) {
                            Text(uninstallLabel)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StoreExtensionCard(
    item: AmoExtensionStore.StoreExtensionItem,
    installed: Boolean,
    installActive: Boolean,
    onOpenDetails: () -> Unit,
    onInstall: () -> Unit,
) {
    var iconBitmap by remember(item.iconUrl) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.iconUrl) {
        iconBitmap = AmoExtensionFetcher.loadRemoteIcon(item.iconUrl)
    }

    val usersLabel = AmoExtensionStore.formatUsersCount(item.dailyUsers)
    val ratingLabel = if (item.averageRating > 0.0) {
        String.format(Locale.US, "%.1f", item.averageRating)
    } else {
        ""
    }

    ExpressiveTonalCard(
        modifier = Modifier
            .clip(RoundedCornerShape(24.dp))
            .clickable(role = Role.Button, onClick = onOpenDetails)
            .testTag("store-extension-card-${item.slug.ifEmpty { item.id }}"),
        cornerRadius = 24.dp,
        verticalSpacing = 10.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExtensionIconBadge(
                bitmap = iconBitmap,
                isUblock = item.isBundledUblock,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = OutfitFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                FlowRow(
                    itemVerticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (ratingLabel.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = FlowlynxIcons.Star,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = ratingLabel,
                                style = FlowlynxMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                    if (usersLabel.isNotEmpty()) {
                        Text(
                            text = "• $usersLabel users",
                            style = FlowlynxMonoStyle.copy(fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    if (item.isBundledUblock && !installed) {
                        ExpressiveMonoBadge(text = "BUNDLED", highlighted = true)
                    }
                }
            }
            if (installed) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(FlowlynxIcons.Check, null, Modifier.size(15.dp))
                        Text(
                            text = "Installed",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                        )
                    }
                }
            } else {
                Button(
                    onClick = onInstall,
                    enabled = !installActive,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.heightIn(min = 40.dp),
                ) {
                    Icon(FlowlynxIcons.Download, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (installActive) "Busy" else "Install",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                }
            }
        }
        if (item.summary.isNotEmpty()) {
            Text(
                text = item.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StoreExtensionDetailDrawer(
    item: AmoExtensionStore.StoreExtensionItem,
    installed: ExtensionsPanelState.InstalledExtensionItem?,
    installedIconBitmap: Bitmap?,
    installActive: Boolean,
    onInstall: () -> Unit,
    onOpen: () -> Unit,
    onClose: () -> Unit,
) {
    var remoteIcon by remember(item.iconUrl) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.iconUrl) {
        if (installedIconBitmap == null) {
            remoteIcon = AmoExtensionFetcher.loadRemoteIcon(item.iconUrl)
        }
    }
    val displayIcon = installedIconBitmap ?: remoteIcon
    val usersLabel = AmoExtensionStore.formatUsersCount(item.dailyUsers)
    val ratingLabel = if (item.averageRating > 0.0) {
        String.format(Locale.US, "%.1f", item.averageRating)
    } else {
        ""
    }
    val canOpen = ExtensionsPanelState.canOpenFromStore(installed)
    val bodyText = item.fullDescription.ifBlank { item.summary }.ifBlank { "No description available." }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.76f)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .testTag("store-detail-drawer"),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 12.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header: Icon, title, author, close button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ExtensionIconBadge(
                    bitmap = displayIcon,
                    isUblock = item.isBundledUblock,
                    modifier = Modifier.size(48.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = OutfitFontFamily,
                            fontWeight = FontWeight.ExtraBold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (item.authorName.isNotEmpty()) {
                        Text(
                            text = "by ${item.authorName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Surface(
                    onClick = onClose,
                    modifier = Modifier
                        .size(36.dp)
                        .semantics { contentDescription = "Close details" }
                        .testTag("store-detail-close-icon"),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(FlowlynxIcons.Close, null, Modifier.size(18.dp))
                    }
                }
            }

            // Metadata row: rating, daily users, version badge
            FlowRow(
                itemVerticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (ratingLabel.isNotEmpty()) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = FlowlynxIcons.Star,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = ratingLabel,
                                style = FlowlynxMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                if (usersLabel.isNotEmpty()) {
                    ExpressiveMonoBadge(text = "$usersLabel users", highlighted = false)
                }
                val versionText = installed?.version?.takeIf { it.isNotEmpty() } ?: item.version
                if (versionText.isNotEmpty()) {
                    val label = if (versionText.first().isDigit()) "v$versionText" else versionText
                    ExpressiveMonoBadge(text = label, highlighted = false)
                }
                if (installed != null) {
                    ExpressiveMonoBadge(text = "INSTALLED", highlighted = true)
                }
            }

            ExpressiveCardDivider()

            // Scrollable sanitized full description
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = bodyText,
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("store-detail-description"),
                )
            }

            ExpressiveCardDivider()

            val detailHaptics = rememberFlowlynxHaptics()
            // Pinned thumb-height primary action footer (header X, scrim tap, and Back handle dismissal)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    installed == null -> {
                        Button(
                            onClick = {
                                detailHaptics.confirm()
                                onInstall()
                            },
                            enabled = !installActive,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("store-detail-install"),
                        ) {
                            Icon(FlowlynxIcons.Download, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(if (installActive) "Installing…" else "Install")
                        }
                    }
                    canOpen -> {
                        Button(
                            onClick = {
                                detailHaptics.tap()
                                onOpen()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("store-detail-open"),
                        ) {
                            Icon(FlowlynxIcons.OpenInNew, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(stringResource(R.string.extensions_open_popup))
                        }
                    }
                    else -> {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            ) {
                                Icon(FlowlynxIcons.Check, null, Modifier.size(17.dp))
                                Text(
                                    text = if (installed.enabled) "Installed" else "Installed (Off)",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
