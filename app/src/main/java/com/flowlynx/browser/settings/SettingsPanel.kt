package com.flowlynx.browser.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flowlynx.R
import com.flowlynx.browser.panels.ExpressiveActionRow
import com.flowlynx.browser.panels.ExpressiveCardDivider
import com.flowlynx.browser.panels.ExpressiveMonoBadge
import com.flowlynx.browser.panels.ExpressivePanelHeader
import com.flowlynx.browser.panels.ExpressiveSectionLabel
import com.flowlynx.browser.panels.ExpressiveSegmentedPills
import com.flowlynx.browser.panels.ExpressiveSwitchRow
import com.flowlynx.browser.panels.ExpressiveTonalCard
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.toolbar.CompactHandle
import com.flowlynx.browser.toolbar.ZenSidebarPolicy
import com.flowlynx.ui.theme.FlowlynxIcons
import kotlin.math.roundToInt

/**
 * Material 3 Expressive Settings hub.
 *
 * Organizes all backed Flowlynx preferences into four clear category hubs
 * (`Appearance`, `Navigation & Controls`, `Search & Links`, `Tabs & Workspaces`),
 * a direct `Clear browsing data` row, and the `primaryContainer` `About` card.
 * Zero mockup controls or redundant wrappers.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsPanel(
    isPrivate: Boolean,
    appVersion: String,
    onBack: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenNavigationControls: () -> Unit,
    onOpenSearchAndLinks: () -> Unit,
    onOpenTabsAndWorkspaces: () -> Unit,
    onOpenClearBrowsingData: () -> Unit,
    onOpenUrl: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings-panel"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
            ExpressivePanelHeader(
                title = "Settings",
                subtitle = stringResource(R.string.setting_hub_subtitle),
                isPrivate = isPrivate,
                onBack = onBack,
                backContentDescription = "Close settings",
                backTestTag = "settings-back-button",
            )

            // 4 scannable category hubs
            ExpressiveTonalCard(
                modifier = Modifier.testTag("settings-card-hub"),
                cornerRadius = 26.dp,
                verticalSpacing = 4.dp,
            ) {
                SettingsHubCategoryRow(
                    icon = FlowlynxIcons.Palette,
                    title = stringResource(R.string.setting_appearance_section),
                    summary = stringResource(R.string.setting_hub_appearance_summary),
                    onClick = onOpenAppearance,
                    modifier = Modifier.testTag("settings-hub-appearance"),
                )
                ExpressiveCardDivider()
                SettingsHubCategoryRow(
                    icon = FlowlynxIcons.Tune,
                    title = stringResource(R.string.setting_nav_controls_section),
                    summary = stringResource(R.string.setting_hub_controls_summary),
                    onClick = onOpenNavigationControls,
                    modifier = Modifier.testTag("settings-hub-controls"),
                )
                ExpressiveCardDivider()
                SettingsHubCategoryRow(
                    icon = FlowlynxIcons.Search,
                    title = stringResource(R.string.setting_search_links_section),
                    summary = stringResource(R.string.setting_hub_search_summary),
                    onClick = onOpenSearchAndLinks,
                    modifier = Modifier.testTag("settings-hub-search"),
                )
                ExpressiveCardDivider()
                SettingsHubCategoryRow(
                    icon = FlowlynxIcons.FolderOpen,
                    title = stringResource(R.string.setting_tabs_memory_section),
                    summary = stringResource(R.string.setting_hub_tabs_summary),
                    onClick = onOpenTabsAndWorkspaces,
                    modifier = Modifier.testTag("settings-hub-tabs"),
                )
            }

            // Direct Clear browsing data action (no empty Privacy wrapper)
            ExpressiveTonalCard(
                modifier = Modifier.testTag("settings-card-clear-data"),
                cornerRadius = 26.dp,
                verticalSpacing = 4.dp,
            ) {
                SettingsHubCategoryRow(
                    icon = FlowlynxIcons.DeleteSweep,
                    title = stringResource(R.string.clear_browsing_data_title),
                    summary = stringResource(R.string.setting_hub_clear_data_summary),
                    onClick = onOpenClearBrowsingData,
                    iconContainerColor = MaterialTheme.colorScheme.errorContainer,
                    iconContentColor = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.testTag("settings-clear-browsing-data-pill"),
                )
            }

            // About (primaryContainer V4 hero card)
            ExpressiveSectionLabel(stringResource(R.string.setting_about_section))
            ExpressiveTonalCard(
                modifier = Modifier.testTag("settings-card-about"),
                cornerRadius = 26.dp,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Flowlynx",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    ExpressiveMonoBadge(
                        text = "v${appVersion.ifBlank { "1.0" }}",
                        highlighted = false,
                    )
                }
                Text(
                    text = "Workspace-first Android browser powered by Mozilla GeckoView.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExpressiveMonoBadge(text = "GeckoView", highlighted = false)
                    ExpressiveMonoBadge(text = "M3 Expressive", highlighted = false)
                    ExpressiveMonoBadge(text = "MIT License", highlighted = false)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AboutLinkPill(
                        label = stringResource(R.string.setting_about_privacy),
                        onClick = { onOpenUrl(ABOUT_PRIVACY_URL) },
                    )
                    AboutLinkPill(
                        label = stringResource(R.string.setting_about_notices),
                        onClick = { onOpenUrl(ABOUT_NOTICES_URL) },
                    )
                    AboutLinkPill(
                        label = stringResource(R.string.setting_about_issues),
                        onClick = { onOpenUrl(ABOUT_ISSUES_URL) },
                    )
                }
            }
        }
}

@Composable
private fun SettingsHubCategoryRow(
    icon: ImageVector,
    title: String,
    summary: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    iconContentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Surface(
            modifier = Modifier.size(40.dp),
            shape = RoundedCornerShape(13.dp),
            color = iconContainerColor,
            contentColor = iconContentColor,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp).clearAndSetSemantics {},
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = FlowlynxIcons.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(20.dp).clearAndSetSemantics {},
        )
    }
}

/** Category sub-page: Appearance (Theme mode, Extra-Expressive radii, App icon). */
@Composable
fun AppearanceSettingsPage(
    isPrivate: Boolean,
    prefsAvailable: Boolean,
    themeMode: String,
    extraExpressiveRadii: Boolean,
    appIconVariant: String,
    appIconDark: Boolean,
    onBack: () -> Unit,
    onThemeModeChange: (String) -> Unit,
    onExtraExpressiveRadiiChange: (Boolean) -> Unit,
    onAppIconChange: (variant: String, dark: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val themeModeOptions = listOf(
        AppPreferences.THEME_MODE_SYSTEM to stringResource(R.string.setting_theme_system),
        AppPreferences.THEME_MODE_LIGHT to stringResource(R.string.setting_theme_light),
        AppPreferences.THEME_MODE_DARK to stringResource(R.string.setting_theme_dark),
    )
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ExpressivePanelHeader(
            title = stringResource(R.string.setting_appearance_section),
            subtitle = stringResource(R.string.setting_hub_appearance_summary),
            isPrivate = isPrivate,
            onBack = onBack,
            backContentDescription = "Back to Settings",
            backTestTag = "settings-back-button",
        )
        ExpressiveTonalCard(
            modifier = Modifier.testTag("settings-card-appearance"),
            cornerRadius = 26.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.setting_theme_mode_title),
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                ExpressiveSegmentedPills(
                    options = themeModeOptions,
                    selected = AppPreferences.resolveThemeMode(themeMode),
                    onSelect = onThemeModeChange,
                    enabled = prefsAvailable,
                    testTagPrefix = "settings-theme-mode",
                )
                if (isPrivate) {
                    Text(
                        text = stringResource(R.string.setting_theme_private_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            ExpressiveCardDivider()
            ExpressiveSwitchRow(
                title = stringResource(R.string.setting_extra_radii_title),
                summary = stringResource(R.string.setting_extra_radii_summary),
                checked = extraExpressiveRadii,
                enabled = prefsAvailable,
                onCheckedChange = onExtraExpressiveRadiiChange,
                modifier = Modifier.testTag("settings-extra-radii-row"),
            )
            ExpressiveCardDivider()
            AppIconPickerSection(
                selectedVariant = AppIconPolicy.sanitizeVariant(appIconVariant),
                darkMode = appIconDark,
                enabled = prefsAvailable,
                onSelect = onAppIconChange,
            )
        }
    }
}

/** Category sub-page: Navigation & Controls (bubble behavior, side rail, reveal handle). */
@Composable
fun NavigationControlsSettingsPage(
    isPrivate: Boolean,
    prefsAvailable: Boolean,
    autoMorphBubble: Boolean,
    bubbleMagneticSnap: Boolean,
    sideRailSummary: String,
    handleSummary: String,
    onBack: () -> Unit,
    onAutoMorphBubbleChange: (Boolean) -> Unit,
    onBubbleMagneticSnapChange: (Boolean) -> Unit,
    onOpenSideRailPosition: () -> Unit,
    onOpenHandlePosition: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ExpressivePanelHeader(
            title = stringResource(R.string.setting_nav_controls_section),
            subtitle = stringResource(R.string.setting_hub_controls_summary),
            isPrivate = isPrivate,
            onBack = onBack,
            backContentDescription = "Back to Settings",
            backTestTag = "settings-back-button",
        )
        ExpressiveTonalCard(
            modifier = Modifier.testTag("settings-card-controls"),
            cornerRadius = 26.dp,
        ) {
            ExpressiveSwitchRow(
                title = stringResource(R.string.setting_auto_morph_title),
                summary = stringResource(R.string.setting_auto_morph_summary),
                checked = autoMorphBubble,
                enabled = prefsAvailable,
                onCheckedChange = onAutoMorphBubbleChange,
                modifier = Modifier.testTag("settings-auto-morph-row"),
            )
            ExpressiveCardDivider()
            ExpressiveSwitchRow(
                title = stringResource(R.string.setting_magnetic_snap_title),
                summary = stringResource(R.string.setting_magnetic_snap_summary),
                checked = bubbleMagneticSnap,
                enabled = prefsAvailable,
                onCheckedChange = onBubbleMagneticSnapChange,
                modifier = Modifier.testTag("settings-magnetic-snap-row"),
            )
            ExpressiveCardDivider()
            ExpressiveActionRow(
                title = stringResource(R.string.overflow_sidebar_position),
                valueBadge = sideRailSummary,
                enabled = prefsAvailable,
                onClick = onOpenSideRailPosition,
                modifier = Modifier.testTag("settings-side-rail-row"),
            )
            ExpressiveCardDivider()
            ExpressiveActionRow(
                title = stringResource(R.string.handle_position_title),
                valueBadge = handleSummary,
                enabled = prefsAvailable,
                onClick = onOpenHandlePosition,
                modifier = Modifier.testTag("settings-handle-position-row"),
            )
        }
    }
}

/** Category sub-page: Search & Links (default browser, search engine, desktop site, external routing, inbox). */
@Composable
fun SearchLinksSettingsPage(
    isPrivate: Boolean,
    prefsAvailable: Boolean,
    searchProviderSummary: String,
    desktopSiteSummary: String,
    externalRoutingSummary: String,
    inboxWorkspaceSummary: String,
    onBack: () -> Unit,
    onOpenSearchSettings: () -> Unit,
    onOpenDesktopSettings: () -> Unit,
    onOpenRoutingMode: () -> Unit,
    onOpenInboxPicker: () -> Unit,
    modifier: Modifier = Modifier,
    isDefaultBrowser: Boolean = false,
    onSetDefaultBrowser: () -> Unit = {},
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ExpressivePanelHeader(
            title = stringResource(R.string.setting_search_links_section),
            subtitle = stringResource(R.string.setting_hub_search_summary),
            isPrivate = isPrivate,
            onBack = onBack,
            backContentDescription = "Back to Settings",
            backTestTag = "settings-back-button",
        )
        ExpressiveTonalCard(
            modifier = Modifier.testTag("settings-card-search"),
            cornerRadius = 26.dp,
        ) {
            ExpressiveActionRow(
                title = stringResource(R.string.setting_default_browser_title),
                summary = stringResource(
                    if (isDefaultBrowser) R.string.setting_default_browser_summary_on
                    else R.string.setting_default_browser_summary_off,
                ),
                valueBadge = stringResource(
                    if (isDefaultBrowser) R.string.setting_default_browser_badge_on
                    else R.string.setting_default_browser_badge_off,
                ),
                onClick = onSetDefaultBrowser,
                modifier = Modifier.testTag("settings-default-browser-row"),
            )
            ExpressiveCardDivider()
            ExpressiveActionRow(
                title = "Search provider",
                valueBadge = searchProviderSummary,
                enabled = prefsAvailable,
                onClick = onOpenSearchSettings,
                modifier = Modifier.testTag("settings-search-provider-row"),
            )
            ExpressiveCardDivider()
            ExpressiveActionRow(
                title = "Desktop site",
                valueBadge = desktopSiteSummary,
                enabled = prefsAvailable,
                onClick = onOpenDesktopSettings,
                modifier = Modifier.testTag("settings-desktop-site-row"),
            )
            ExpressiveCardDivider()
            ExpressiveActionRow(
                title = stringResource(R.string.external_routing_title),
                valueBadge = externalRoutingSummary,
                enabled = prefsAvailable,
                onClick = onOpenRoutingMode,
                modifier = Modifier.testTag("settings-external-routing-row"),
            )
            ExpressiveCardDivider()
            ExpressiveActionRow(
                title = stringResource(R.string.external_inbox_title),
                valueBadge = inboxWorkspaceSummary,
                enabled = prefsAvailable,
                onClick = onOpenInboxPicker,
                modifier = Modifier.testTag("settings-inbox-workspace-row"),
            )
        }
    }
}

/** Category sub-page: Tabs & Workspaces (workspaces, large-screen tab layout, resident pool). */
@Composable
fun TabsWorkspacesSettingsPage(
    isPrivate: Boolean,
    prefsAvailable: Boolean,
    workspaceName: String,
    wideTabLayoutMode: String,
    wideTabSettingState: ZenSidebarPolicy.WideTabSettingState,
    residentPoolSummary: String,
    onBack: () -> Unit,
    onOpenWorkspaces: () -> Unit,
    onWideTabLayoutModeChange: (String) -> Unit,
    onOpenPoolSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val wideTabLayoutOptions = listOf(
        AppPreferences.WIDE_TAB_LAYOUT_CARD_VIEW to stringResource(R.string.setting_wide_tab_layout_card_view),
        AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR to stringResource(R.string.setting_wide_tab_layout_zen_sidebar),
    )
    val wideTabRowEnabled = prefsAvailable &&
        wideTabSettingState != ZenSidebarPolicy.WideTabSettingState.DISABLED_SLAB_PHONE
    val wideTabSummary = when (wideTabSettingState) {
        ZenSidebarPolicy.WideTabSettingState.ACTIVE_LARGE_SCREEN ->
            stringResource(R.string.setting_wide_tab_layout_summary)
        ZenSidebarPolicy.WideTabSettingState.CLOSED_FOLDABLE_HINT ->
            stringResource(R.string.setting_wide_tab_layout_summary_foldable_closed)
        ZenSidebarPolicy.WideTabSettingState.DISABLED_SLAB_PHONE ->
            stringResource(R.string.setting_wide_tab_layout_summary_phone_disabled)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ExpressivePanelHeader(
            title = stringResource(R.string.setting_tabs_memory_section),
            subtitle = stringResource(R.string.setting_hub_tabs_summary),
            isPrivate = isPrivate,
            onBack = onBack,
            backContentDescription = "Back to Settings",
            backTestTag = "settings-back-button",
        )
        ExpressiveTonalCard(
            modifier = Modifier.testTag("settings-card-tabs"),
            cornerRadius = 26.dp,
        ) {
            ExpressiveActionRow(
                title = "Workspaces",
                summary = "Manage palettes, icons, and workspace order",
                valueBadge = workspaceName.ifBlank { "Workspace" },
                onClick = onOpenWorkspaces,
                modifier = Modifier.testTag("settings-workspaces-row"),
            )
            ExpressiveCardDivider()
            Column(
                modifier = Modifier
                    .alpha(if (wideTabSettingState == ZenSidebarPolicy.WideTabSettingState.DISABLED_SLAB_PHONE) 0.5f else 1f)
                    .testTag("settings-wide-tab-layout-row"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.setting_wide_tab_layout_title),
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = wideTabSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ExpressiveSegmentedPills(
                    options = wideTabLayoutOptions,
                    selected = AppPreferences.resolveWideTabLayoutMode(wideTabLayoutMode),
                    onSelect = onWideTabLayoutModeChange,
                    enabled = wideTabRowEnabled,
                    testTagPrefix = "settings-wide-tab-layout",
                )
            }
            ExpressiveCardDivider()
            ExpressiveActionRow(
                title = "Active tabs in memory",
                summary = "How many open tabs stay awake before older ones sleep to save RAM",
                valueBadge = residentPoolSummary,
                enabled = prefsAvailable,
                onClick = onOpenPoolSettings,
                modifier = Modifier.testTag("settings-resident-pool-row"),
            )
        }
    }
}

private const val ABOUT_PRIVACY_URL = "https://github.com/JorgeAlmeida04/flowlynx/blob/main/PRIVACY.md"
private const val ABOUT_NOTICES_URL = "https://github.com/JorgeAlmeida04/flowlynx/blob/main/THIRD_PARTY_NOTICES.md"
private const val ABOUT_ISSUES_URL = "https://github.com/JorgeAlmeida04/flowlynx/issues"

@Composable
private fun AboutLinkPill(
    label: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.12f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1,
        )
    }
}

/**
 * V4 Compose sub-page for Movable Bubble / Handle edge and vertical position.
 * Replaces the legacy modal AlertDialog so editing happens smoothly inside Settings.
 */
@Composable
fun HandlePositionSettingsContent(
    side: String,
    heightFraction: Float,
    onSideChange: (String) -> Unit,
    onHeightChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sideOptions = listOf(
        AppPreferences.SIDE_RAIL_LEFT to stringResource(R.string.handle_position_left_edge),
        AppPreferences.SIDE_RAIL_RIGHT to stringResource(R.string.handle_position_right_edge),
    )
    val clampedHeight = CompactHandle.height(heightFraction)
    ExpressiveTonalCard(
        modifier = modifier.testTag("settings-handle-position-card"),
        cornerRadius = 26.dp,
        verticalSpacing = 14.dp,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Docked edge",
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
            )
            ExpressiveSegmentedPills(
                options = sideOptions,
                selected = if (side == AppPreferences.SIDE_RAIL_LEFT) {
                    AppPreferences.SIDE_RAIL_LEFT
                } else {
                    AppPreferences.SIDE_RAIL_RIGHT
                },
                onSelect = onSideChange,
                testTagPrefix = "handle-edge",
            )
        }
        ExpressiveCardDivider()
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Vertical height",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                ExpressiveMonoBadge(
                    text = "${(clampedHeight * 100f).roundToInt()}%",
                    highlighted = true,
                )
            }
            Text(
                text = "Lower values sit near the top edge; higher values sit near the thumb zone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Slider(
                value = clampedHeight,
                onValueChange = { onHeightChange(CompactHandle.height(it)) },
                valueRange = 0f..1f,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun AppIconPickerSection(
    selectedVariant: String,
    darkMode: Boolean,
    enabled: Boolean,
    onSelect: (variant: String, dark: Boolean) -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val previewDark = darkMode || systemDark
    val modeOptions = listOf(
        AppIconPolicy.MODE_AUTO to stringResource(R.string.setting_app_icon_mode_auto),
        AppIconPolicy.MODE_DARK to stringResource(R.string.setting_app_icon_mode_dark),
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings-app-icon-section"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.setting_app_icon_title),
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.setting_app_icon_summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ExpressiveSegmentedPills(
            options = modeOptions,
            selected = if (darkMode) AppIconPolicy.MODE_DARK else AppIconPolicy.MODE_AUTO,
            onSelect = { mode ->
                onSelect(selectedVariant, mode == AppIconPolicy.MODE_DARK)
            },
            enabled = enabled,
            testTagPrefix = "settings-app-icon-mode",
        )
        val rows = AppIconPolicy.catalog.chunked(3)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            rows.forEach { rowIcons ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rowIcons.forEach { spec ->
                        val isSelected = spec.id == selectedVariant
                        val gradColors = (if (previewDark) spec.darkGradientArgb else spec.standardGradientArgb)
                            .map { Color(it) }
                        val shape = RoundedCornerShape(18.dp)
                        val label = stringResource(spec.labelRes)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable(
                                    enabled = enabled,
                                    role = Role.RadioButton,
                                    onClick = { onSelect(spec.id, darkMode) },
                                )
                                .semantics { selected = isSelected }
                                .padding(vertical = 6.dp, horizontal = 4.dp)
                                .testTag("settings-app-icon-${spec.id}"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .then(
                                        if (isSelected) {
                                            Modifier.border(
                                                BorderStroke(2.5.dp, MaterialTheme.colorScheme.primary),
                                                shape,
                                            )
                                        } else {
                                            Modifier.border(
                                                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                                                shape,
                                            )
                                        },
                                    )
                                    .padding(3.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(15.dp))
                                        .background(Brush.linearGradient(gradColors)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Image(
                                        painter = painterResource(spec.foregroundRes),
                                        contentDescription = label,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.requiredSize(88.dp),
                                    )
                                }
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = FlowlynxIcons.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                }
                            }
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
