package com.flowlynx.browser.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flowlynx.R
import com.flowlynx.browser.input.rememberFlowlynxHaptics
import com.flowlynx.browser.onboarding.FlowlynxAppIconBadge
import com.flowlynx.browser.panels.ExpressiveActionRow
import com.flowlynx.browser.panels.ExpressiveCardDivider
import com.flowlynx.browser.panels.ExpressiveMonoBadge
import com.flowlynx.browser.panels.ExpressivePanelHeader
import com.flowlynx.browser.panels.ExpressiveSectionLabel
import com.flowlynx.browser.panels.ExpressiveSegmentedPills
import com.flowlynx.browser.panels.ExpressiveSwitchRow
import com.flowlynx.browser.panels.ExpressiveTonalCard
import com.flowlynx.browser.release.ReleaseNotesPolicy
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.toolbar.CompactHandle
import com.flowlynx.browser.toolbar.ZenSidebarPolicy
import com.flowlynx.ui.theme.FlowlynxIcons
import com.flowlynx.ui.theme.LocalFlowlynxDarkTheme
import com.flowlynx.ui.theme.OutfitFontFamily
import kotlin.math.roundToInt

/**
 * Material 3 Expressive Settings hub.
 *
 * Organizes all backed Flowlynx preferences into clear category hubs
 * (`Appearance`, `Navigation & Controls`, `Search & Links`, `Media & Playback`,
 * `Tabs & Workspaces`), a direct `Clear browsing data` row, and the promoted
 * `About Flowlynx` sub-page row. Zero mockup controls or redundant wrappers.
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
    onOpenMediaAndPlayback: () -> Unit,
    onOpenTabsAndWorkspaces: () -> Unit,
    onOpenBackupAndRestore: () -> Unit = {},
    onOpenClearBrowsingData: () -> Unit,
    onOpenAbout: () -> Unit,
    updateAvailableTag: String? = null,
    appIconVariant: String = AppIconPolicy.DEFAULT_ICON_VARIANT,
    appIconDark: Boolean = AppIconPolicy.DEFAULT_ICON_DARK,
    backContentDescription: String = "Close settings",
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
                backContentDescription = backContentDescription,
                backTestTag = "settings-back-button",
            )

            // Scannable category hubs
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
                    icon = FlowlynxIcons.MusicNote,
                    title = stringResource(R.string.setting_media_playback_section),
                    summary = stringResource(R.string.setting_hub_media_summary),
                    onClick = onOpenMediaAndPlayback,
                    modifier = Modifier.testTag("settings-hub-media"),
                )
                ExpressiveCardDivider()
                SettingsHubCategoryRow(
                    icon = FlowlynxIcons.FolderOpen,
                    title = stringResource(R.string.setting_tabs_memory_section),
                    summary = stringResource(R.string.setting_hub_tabs_summary),
                    onClick = onOpenTabsAndWorkspaces,
                    modifier = Modifier.testTag("settings-hub-tabs"),
                )
                ExpressiveCardDivider()
                SettingsHubCategoryRow(
                    icon = FlowlynxIcons.Download,
                    title = stringResource(R.string.setting_backup_restore_title),
                    summary = stringResource(R.string.setting_hub_backup_summary),
                    onClick = onOpenBackupAndRestore,
                    modifier = Modifier.testTag("settings-hub-backup"),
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

            // Promoted About Flowlynx hub row
            ExpressiveTonalCard(
                modifier = Modifier.testTag("settings-card-about"),
                cornerRadius = 26.dp,
                verticalSpacing = 4.dp,
            ) {
                SettingsHubCategoryRow(
                    icon = FlowlynxIcons.AutoAwesome,
                    title = stringResource(R.string.setting_about_flowlynx_title),
                    summary = if (!updateAvailableTag.isNullOrBlank()) {
                        stringResource(R.string.setting_check_updates_available, updateAvailableTag)
                    } else {
                        stringResource(R.string.setting_hub_about_summary, appVersion.ifBlank { "1.0" })
                    },
                    onClick = onOpenAbout,
                    leadingContent = {
                        FlowlynxAppIconBadge(
                            size = 40.dp,
                            iconVariant = appIconVariant,
                            iconDark = appIconDark,
                            cornerRadius = 13.dp,
                            contentDescription = null,
                        )
                    },
                    modifier = Modifier.testTag("settings-hub-about"),
                )
            }
        }
}

sealed interface SettingsUpdateStatus {
    data object Idle : SettingsUpdateStatus
    data object Checking : SettingsUpdateStatus
    data class UpToDate(val latestTag: String) : SettingsUpdateStatus
    data class UpdateAvailable(
        val latestTag: String,
        val releaseUrl: String,
        val directPackage: com.flowlynx.browser.release.UpdateCheckPolicy.DirectUpdatePackage? = null,
    ) : SettingsUpdateStatus
    data class Downloading(
        val latestTag: String,
        val progressPercent: Int,
        val downloadedMb: String,
        val totalMb: String,
    ) : SettingsUpdateStatus
    data class Verifying(val latestTag: String) : SettingsUpdateStatus
    data class ReadyToInstall(
        val latestTag: String,
        val apkPath: String,
        val needsInstallPermission: Boolean,
    ) : SettingsUpdateStatus
    data class InstallError(
        val latestTag: String,
        val message: String,
        val releaseUrl: String,
    ) : SettingsUpdateStatus
    data object Failed : SettingsUpdateStatus
}

/** Category sub-page: Privacy-Safe Versioned JSON Backup & Restore (SAF). */
@Composable
fun BackupRestoreSettingsPage(
    isPrivate: Boolean,
    exportOptions: com.flowlynx.browser.storage.BackupCodec.ExportOptions,
    pendingImport: com.flowlynx.browser.storage.BackupCodec.ParseResult.Success?,
    statusMessage: String?,
    errorMessage: String?,
    onBack: () -> Unit,
    onExportOptionsChange: (com.flowlynx.browser.storage.BackupCodec.ExportOptions) -> Unit,
    onExportClick: () -> Unit,
    onChooseImportFileClick: () -> Unit,
    onConfirmImport: (com.flowlynx.browser.storage.BackupCodec.ImportMode) -> Unit,
    onCancelImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedMode by remember(pendingImport) {
        mutableStateOf(com.flowlynx.browser.storage.BackupCodec.ImportMode.MERGE)
    }
    val modeOptions = listOf(
        com.flowlynx.browser.storage.BackupCodec.ImportMode.MERGE.name to "Merge with current",
        com.flowlynx.browser.storage.BackupCodec.ImportMode.REPLACE.name to "Replace current",
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings-backup-restore-page"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ExpressivePanelHeader(
            title = stringResource(R.string.setting_backup_restore_title),
            subtitle = stringResource(R.string.setting_hub_backup_summary),
            isPrivate = isPrivate,
            onBack = onBack,
            backContentDescription = "Back to Settings",
            backTestTag = "settings-back-button",
        )

        if (!statusMessage.isNullOrBlank()) {
            ExpressiveTonalCard(
                modifier = Modifier.testTag("settings-backup-status"),
                cornerRadius = 22.dp,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                )
            }
        }
        if (!errorMessage.isNullOrBlank()) {
            ExpressiveTonalCard(
                modifier = Modifier.testTag("settings-backup-error"),
                cornerRadius = 22.dp,
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                )
            }
        }

        // Export card
        ExpressiveTonalCard(
            modifier = Modifier.testTag("settings-card-backup-export"),
            cornerRadius = 26.dp,
            verticalSpacing = 8.dp,
        ) {
            Text(
                text = "Export JSON backup",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            ExpressiveSwitchRow(
                title = "Workspaces",
                summary = "Names, order, vector or custom emoji icons, and 3-color palettes",
                checked = exportOptions.includeWorkspaces,
                enabled = true,
                onCheckedChange = { checked ->
                    onExportOptionsChange(
                        exportOptions.copy(
                            includeWorkspaces = checked,
                            includeTabs = if (checked) exportOptions.includeTabs else false,
                        ),
                    )
                },
                modifier = Modifier.testTag("backup-opt-workspaces"),
            )
            ExpressiveCardDivider()
            ExpressiveSwitchRow(
                title = "Open tabs",
                summary = "Clean HTTP(S) tab URLs, titles, and pins (query tokens stripped)",
                checked = exportOptions.includeTabs && exportOptions.includeWorkspaces,
                enabled = exportOptions.includeWorkspaces,
                onCheckedChange = { checked ->
                    onExportOptionsChange(exportOptions.copy(includeTabs = checked))
                },
                modifier = Modifier.testTag("backup-opt-tabs"),
            )
            ExpressiveCardDivider()
            ExpressiveSwitchRow(
                title = "Browser settings",
                summary = "Appearance, search engine, navigation, media, and memory limit",
                checked = exportOptions.includeSettings,
                enabled = true,
                onCheckedChange = { checked ->
                    onExportOptionsChange(exportOptions.copy(includeSettings = checked))
                },
                modifier = Modifier.testTag("backup-opt-settings"),
            )
            Button(
                onClick = onExportClick,
                enabled = exportOptions.includeWorkspaces || exportOptions.includeSettings,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("backup-export-button"),
            ) {
                Icon(FlowlynxIcons.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
                Text("Export JSON backup", style = MaterialTheme.typography.labelLarge)
            }
        }

        // Import card with safe Import Preview + Merge vs Replace
        ExpressiveTonalCard(
            modifier = Modifier.testTag("settings-card-backup-import"),
            cornerRadius = 26.dp,
            verticalSpacing = 12.dp,
        ) {
            Text(
                text = "Import backup",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (pendingImport == null) {
                Text(
                    text = "Pick a Flowlynx JSON backup file to preview its contents before anything is written.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(
                    onClick = onChooseImportFileClick,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("backup-choose-file-button"),
                ) {
                    Icon(FlowlynxIcons.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
                    Text("Choose backup file…", style = MaterialTheme.typography.labelLarge)
                }
            } else {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup-import-preview-card"),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Import Preview",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        )
                        Text(
                            text = pendingImport.preview.summaryLine(),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Text(
                            text = "Schema v${pendingImport.preview.schemaVersion} · Flowlynx ${pendingImport.preview.appVersion}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                        )
                    }
                }
                ExpressiveSegmentedPills(
                    options = modeOptions,
                    selected = selectedMode.name,
                    onSelect = { name ->
                        selectedMode = if (name == com.flowlynx.browser.storage.BackupCodec.ImportMode.REPLACE.name) {
                            com.flowlynx.browser.storage.BackupCodec.ImportMode.REPLACE
                        } else {
                            com.flowlynx.browser.storage.BackupCodec.ImportMode.MERGE
                        }
                    },
                    enabled = true,
                    testTagPrefix = "backup-import-mode",
                )
                Text(
                    text = if (selectedMode == com.flowlynx.browser.storage.BackupCodec.ImportMode.REPLACE) {
                        "Replaces current standard workspaces with this backup. Active Private workspaces stay untouched."
                    } else {
                        "Adds workspaces and tabs from this backup alongside your current workspaces."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FilledTonalButton(
                        onClick = onCancelImport,
                        shape = CircleShape,
                        modifier = Modifier.weight(1f).height(46.dp),
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = { onConfirmImport(selectedMode) },
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .testTag("backup-confirm-import-button"),
                    ) {
                        Text("Restore backup")
                    }
                }
            }
        }

        // Privacy exclusion note
        ExpressiveTonalCard(
            modifier = Modifier.testTag("settings-card-backup-privacy-note"),
            cornerRadius = 24.dp,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            verticalSpacing = 6.dp,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = FlowlynxIcons.ShieldLock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.setting_backup_privacy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** Category sub-page: Media & Playback (Background Play, Auto-PiP, Fullscreen orientation, privacy note). */
@Composable
fun MediaPlaybackSettingsPage(
    isPrivate: Boolean,
    prefsAvailable: Boolean,
    backgroundPlayEnabled: Boolean,
    autoPipEnabled: Boolean,
    fullscreenOrientationMode: String = AppPreferences.DEFAULT_FULLSCREEN_ORIENTATION_MODE,
    showActiveMediaChip: Boolean = AppPreferences.DEFAULT_SHOW_ACTIVE_MEDIA_CHIP,
    onBack: () -> Unit,
    onBackgroundPlayChange: (Boolean) -> Unit,
    onAutoPipChange: (Boolean) -> Unit,
    onFullscreenOrientationChange: (String) -> Unit = {},
    onShowActiveMediaChipChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val resolvedOrientation = AppPreferences.resolveFullscreenOrientationMode(fullscreenOrientationMode)
    val orientationOptions = listOf(
        com.flowlynx.browser.toolbar.FullscreenPolicy.ORIENTATION_FOLLOW_SYSTEM to
            stringResource(R.string.setting_fullscreen_orientation_follow),
        com.flowlynx.browser.toolbar.FullscreenPolicy.ORIENTATION_ALWAYS_LANDSCAPE to
            stringResource(R.string.setting_fullscreen_orientation_landscape),
        com.flowlynx.browser.toolbar.FullscreenPolicy.ORIENTATION_STAY_PORTRAIT to
            stringResource(R.string.setting_fullscreen_orientation_portrait),
    )
    val orientationSummary = when (resolvedOrientation) {
        com.flowlynx.browser.toolbar.FullscreenPolicy.ORIENTATION_ALWAYS_LANDSCAPE ->
            stringResource(R.string.setting_fullscreen_orientation_summary_landscape)
        com.flowlynx.browser.toolbar.FullscreenPolicy.ORIENTATION_STAY_PORTRAIT ->
            stringResource(R.string.setting_fullscreen_orientation_summary_portrait)
        else ->
            stringResource(R.string.setting_fullscreen_orientation_summary_follow)
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings-media-playback-page"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ExpressivePanelHeader(
            title = stringResource(R.string.setting_media_playback_section),
            subtitle = stringResource(R.string.setting_hub_media_summary),
            isPrivate = isPrivate,
            onBack = onBack,
            backContentDescription = "Back to Settings",
            backTestTag = "settings-back-button",
        )
        ExpressiveTonalCard(
            modifier = Modifier.testTag("settings-card-media-toggles"),
            cornerRadius = 26.dp,
            verticalSpacing = 6.dp,
        ) {
            ExpressiveSwitchRow(
                title = stringResource(R.string.setting_background_play_title),
                summary = stringResource(R.string.setting_background_play_summary),
                checked = backgroundPlayEnabled,
                enabled = prefsAvailable,
                onCheckedChange = onBackgroundPlayChange,
                badge = if (backgroundPlayEnabled) "ON" else "OFF",
                modifier = Modifier.testTag("settings-background-play-switch"),
            )
            ExpressiveCardDivider()
            ExpressiveSwitchRow(
                title = stringResource(R.string.setting_auto_pip_title),
                summary = stringResource(R.string.setting_auto_pip_summary),
                checked = autoPipEnabled,
                enabled = prefsAvailable,
                onCheckedChange = onAutoPipChange,
                badge = if (autoPipEnabled) "ON" else "OFF",
                modifier = Modifier.testTag("settings-auto-pip-switch"),
            )
            ExpressiveCardDivider()
            ExpressiveSwitchRow(
                title = "Floating media chip",
                summary = "Show a draggable chip when audio plays in another tab",
                checked = showActiveMediaChip,
                enabled = prefsAvailable,
                onCheckedChange = onShowActiveMediaChipChange,
                badge = if (showActiveMediaChip) "ON" else "OFF",
                modifier = Modifier.testTag("settings-active-media-chip-switch"),
            )
            ExpressiveCardDivider()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.setting_fullscreen_orientation_title),
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                ExpressiveSegmentedPills(
                    options = orientationOptions,
                    selected = resolvedOrientation,
                    onSelect = onFullscreenOrientationChange,
                    enabled = prefsAvailable,
                    testTagPrefix = "settings-fullscreen-orientation",
                )
                Text(
                    text = orientationSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        ExpressiveTonalCard(
            modifier = Modifier.testTag("settings-card-media-privacy-note"),
            cornerRadius = 24.dp,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            verticalSpacing = 6.dp,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = FlowlynxIcons.ShieldLock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.setting_media_privacy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** Promoted About Flowlynx sub-page: crest, offline What's new dropdown, and Play-safe Updates. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AboutFlowlynxSettingsPage(
    isPrivate: Boolean,
    appVersion: String,
    initialWhatsNewExpanded: Boolean,
    openedFromUpgradePill: Boolean,
    showNonPlayUpdates: Boolean,
    prefsAvailable: Boolean,
    autoUpdateCheckEnabled: Boolean,
    updateStatus: SettingsUpdateStatus,
    onBack: () -> Unit,
    onOpenMediaAndPlayback: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onAutoUpdateCheckChange: (Boolean) -> Unit,
    onOpenUrl: (String) -> Unit,
    onDownloadDirectUpdate: (String, com.flowlynx.browser.release.UpdateCheckPolicy.DirectUpdatePackage) -> Unit = { _, _ -> },
    onCancelDirectUpdate: () -> Unit = {},
    onInstallReadyUpdate: (String) -> Unit = {},
    directUpdaterEnabled: Boolean = false,
    notificationsEnabled: Boolean = false,
    onEnableNotifications: () -> Unit = {},
    appIconVariant: String = AppIconPolicy.DEFAULT_ICON_VARIANT,
    appIconDark: Boolean = AppIconPolicy.DEFAULT_ICON_DARK,
    modifier: Modifier = Modifier,
) {
    var whatsNewExpanded by remember(initialWhatsNewExpanded) {
        mutableStateOf(initialWhatsNewExpanded)
    }
    val releaseEntries = remember(showNonPlayUpdates) {
        ReleaseNotesPolicy.entries(isPlayStoreInstall = !showNonPlayUpdates)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings-about-page"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ExpressivePanelHeader(
            title = stringResource(R.string.setting_about_flowlynx_title),
            subtitle = "v${appVersion.ifBlank { "1.0" }}",
            isPrivate = isPrivate,
            onBack = onBack,
            backContentDescription = if (openedFromUpgradePill) "Close About" else "Back to Settings",
            backTestTag = "settings-back-button",
        )

        // Hero crest card
        ExpressiveTonalCard(
            modifier = Modifier.testTag("settings-about-hero"),
            cornerRadius = 26.dp,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            verticalSpacing = 12.dp,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                FlowlynxAppIconBadge(
                    size = 58.dp,
                    iconVariant = appIconVariant,
                    iconDark = appIconDark,
                    cornerRadius = 18.dp,
                    modifier = Modifier.testTag("settings-about-hero-crest"),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Flowlynx",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        ExpressiveMonoBadge(
                            text = "v${appVersion.ifBlank { "1.0" }}",
                            highlighted = false,
                        )
                    }
                    Text(
                        text = "Workspace-first Android browser powered by Mozilla GeckoView.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f),
                    )
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ExpressiveMonoBadge(text = "GeckoView", highlighted = false)
                ExpressiveMonoBadge(text = "M3 Expressive", highlighted = false)
                ExpressiveMonoBadge(text = "MIT License", highlighted = false)
            }
        }

        // Expandable offline What's new dropdown
        ExpressiveTonalCard(
            modifier = Modifier.testTag("settings-whats-new-card"),
            cornerRadius = 26.dp,
            verticalSpacing = 10.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { whatsNewExpanded = !whatsNewExpanded }
                    .testTag("settings-whats-new-toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    modifier = Modifier.size(38.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = FlowlynxIcons.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.setting_whats_new_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.setting_whats_new_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = if (whatsNewExpanded) FlowlynxIcons.ExpandLess else FlowlynxIcons.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }

            AnimatedVisibility(visible = whatsNewExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings-whats-new-content"),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    releaseEntries.forEachIndexed { idx, entry ->
                        if (idx > 0) ExpressiveCardDivider()
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ExpressiveMonoBadge(
                                    text = "v${entry.versionName}",
                                    highlighted = idx == 0,
                                )
                                Text(
                                    text = entry.headline,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            entry.highlights.forEach { bullet ->
                                Text(
                                    text = "• $bullet",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (entry.hasNotificationOptInShortcut) {
                                FilledTonalButton(
                                    onClick = onEnableNotifications,
                                    modifier = Modifier
                                        .padding(top = 4.dp)
                                        .testTag("settings-whats-new-notifications-shortcut"),
                                ) {
                                    Icon(
                                        imageVector = if (notificationsEnabled) {
                                            FlowlynxIcons.Check
                                        } else {
                                            FlowlynxIcons.Notifications
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = stringResource(
                                            if (notificationsEnabled) {
                                                R.string.setting_whats_new_notifications_enabled
                                            } else {
                                                R.string.setting_whats_new_notifications_shortcut
                                            },
                                        ),
                                        modifier = Modifier.padding(start = 6.dp),
                                    )
                                }
                            }
                            if (entry.hasMediaSettingsShortcut) {
                                FilledTonalButton(
                                    onClick = onOpenMediaAndPlayback,
                                    modifier = Modifier
                                        .padding(top = 4.dp)
                                        .testTag("settings-whats-new-media-shortcut"),
                                ) {
                                    Text(stringResource(R.string.setting_whats_new_media_shortcut))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Play-safe non-Play Updates card (completely hidden on Google Play Store installs)
        if (showNonPlayUpdates) {
            ExpressiveSectionLabel(stringResource(R.string.setting_updates_section))
            ExpressiveTonalCard(
                modifier = Modifier.testTag("settings-updates-card"),
                cornerRadius = 26.dp,
                verticalSpacing = 6.dp,
            ) {
                val updateSummary = when (updateStatus) {
                    SettingsUpdateStatus.Idle -> stringResource(R.string.setting_check_updates_idle)
                    SettingsUpdateStatus.Checking -> stringResource(R.string.setting_check_updates_checking)
                    is SettingsUpdateStatus.UpToDate ->
                        stringResource(R.string.setting_check_updates_uptodate, "v${appVersion.ifBlank { "1.0" }}")
                    is SettingsUpdateStatus.UpdateAvailable ->
                        if (directUpdaterEnabled && updateStatus.directPackage != null) {
                            "${updateStatus.latestTag} (${updateStatus.directPackage.matchedAbi}) ready for verified in-app install"
                        } else {
                            stringResource(R.string.setting_check_updates_available, updateStatus.latestTag)
                        }
                    is SettingsUpdateStatus.Downloading ->
                        "Downloading ${updateStatus.latestTag}: ${updateStatus.downloadedMb} / ${updateStatus.totalMb} (${updateStatus.progressPercent}%)"
                    is SettingsUpdateStatus.Verifying ->
                        "Verifying SHA-256 checksum for ${updateStatus.latestTag}…"
                    is SettingsUpdateStatus.ReadyToInstall ->
                        if (updateStatus.needsInstallPermission) {
                            "SHA-256 verified. Allow Install unknown apps for Flowlynx to continue."
                        } else {
                            "SHA-256 verified. Tap Install update to upgrade to ${updateStatus.latestTag}."
                        }
                    is SettingsUpdateStatus.InstallError -> updateStatus.message
                    SettingsUpdateStatus.Failed -> stringResource(R.string.setting_check_updates_failed)
                }
                val updateBadge = when (updateStatus) {
                    SettingsUpdateStatus.Idle -> "Check"
                    SettingsUpdateStatus.Checking -> "…"
                    is SettingsUpdateStatus.UpToDate -> "Current"
                    is SettingsUpdateStatus.UpdateAvailable -> updateStatus.latestTag
                    is SettingsUpdateStatus.Downloading -> "${updateStatus.progressPercent}%"
                    is SettingsUpdateStatus.Verifying -> "SHA-256"
                    is SettingsUpdateStatus.ReadyToInstall -> "Verified"
                    is SettingsUpdateStatus.InstallError -> "Retry"
                    SettingsUpdateStatus.Failed -> "Retry"
                }
                ExpressiveActionRow(
                    title = stringResource(R.string.setting_check_updates_title),
                    summary = updateSummary,
                    valueBadge = updateBadge,
                    enabled = updateStatus !is SettingsUpdateStatus.Checking &&
                        updateStatus !is SettingsUpdateStatus.Downloading &&
                        updateStatus !is SettingsUpdateStatus.Verifying,
                    onClick = {
                        when (updateStatus) {
                            is SettingsUpdateStatus.UpdateAvailable -> {
                                val directPkg = updateStatus.directPackage
                                if (directUpdaterEnabled && directPkg != null) {
                                    onDownloadDirectUpdate(updateStatus.latestTag, directPkg)
                                } else {
                                    onOpenUrl(updateStatus.releaseUrl)
                                }
                            }
                            is SettingsUpdateStatus.ReadyToInstall -> onInstallReadyUpdate(updateStatus.apkPath)
                            else -> onCheckForUpdates()
                        }
                    },
                    modifier = Modifier.testTag("settings-check-updates-row"),
                )
                when (updateStatus) {
                    is SettingsUpdateStatus.UpdateAvailable -> {
                        val directPkg = updateStatus.directPackage
                        if (directUpdaterEnabled && directPkg != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp, bottom = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                androidx.compose.material3.Button(
                                    onClick = { onDownloadDirectUpdate(updateStatus.latestTag, directPkg) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("settings-direct-update-download"),
                                ) {
                                    Text("Download & install ${updateStatus.latestTag}")
                                }
                                androidx.compose.material3.FilledTonalButton(
                                    onClick = { onOpenUrl(updateStatus.releaseUrl) },
                                    modifier = Modifier.testTag("settings-direct-update-github"),
                                ) {
                                    Text("GitHub")
                                }
                            }
                        }
                    }
                    is SettingsUpdateStatus.Downloading -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp, bottom = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            androidx.compose.material3.LinearProgressIndicator(
                                progress = { (updateStatus.progressPercent / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings-direct-update-progress"),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                androidx.compose.material3.TextButton(
                                    onClick = onCancelDirectUpdate,
                                    modifier = Modifier.testTag("settings-direct-update-cancel"),
                                ) {
                                    Text("Cancel download")
                                }
                            }
                        }
                    }
                    is SettingsUpdateStatus.Verifying -> {
                        androidx.compose.material3.LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp)
                                .testTag("settings-direct-update-verifying"),
                        )
                    }
                    is SettingsUpdateStatus.ReadyToInstall -> {
                        androidx.compose.material3.Button(
                            onClick = { onInstallReadyUpdate(updateStatus.apkPath) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .testTag("settings-direct-update-install"),
                        ) {
                            Text(
                                if (updateStatus.needsInstallPermission) {
                                    "Allow install unknown apps"
                                } else {
                                    "Install ${updateStatus.latestTag}"
                                },
                            )
                        }
                    }
                    is SettingsUpdateStatus.InstallError -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            androidx.compose.material3.FilledTonalButton(
                                onClick = onCheckForUpdates,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Retry check")
                            }
                            androidx.compose.material3.TextButton(
                                onClick = { onOpenUrl(updateStatus.releaseUrl) },
                            ) {
                                Text("Open GitHub")
                            }
                        }
                    }
                    else -> Unit
                }
                ExpressiveCardDivider()
                ExpressiveSwitchRow(
                    title = stringResource(R.string.setting_auto_update_check_title),
                    summary = stringResource(R.string.setting_auto_update_check_summary),
                    checked = autoUpdateCheckEnabled,
                    enabled = prefsAvailable,
                    onCheckedChange = onAutoUpdateCheckChange,
                    badge = if (autoUpdateCheckEnabled) "ON" else "OFF",
                    modifier = Modifier.testTag("settings-auto-update-switch"),
                )
            }
        }

        // Legal & repo links
        ExpressiveTonalCard(
            modifier = Modifier.testTag("settings-about-links"),
            cornerRadius = 24.dp,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            verticalSpacing = 8.dp,
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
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
    leadingContent: (@Composable () -> Unit)? = null,
) {
    val haptics = rememberFlowlynxHaptics()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clickable(role = Role.Button) {
                haptics.tap()
                onClick()
            }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (leadingContent != null) {
            leadingContent()
        } else {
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

/** Category sub-page: Appearance (Theme mode, Active Workspace 3-Color Palette, Extra-Expressive radii, App icon). */
@OptIn(ExperimentalLayoutApi::class)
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
    activeWorkspaceName: String = "",
    activeWorkspaceIcon: String = "",
    activeWorkspaceTheme: String = com.flowlynx.browser.workspaces.WorkspaceTheme.THEME_SYSTEM,
    onWorkspaceThemeChange: ((String) -> Unit)? = null,
    pageZoomFactor: Float = AppPreferences.DEFAULT_PAGE_ZOOM_FACTOR,
    onPageZoomChange: (Float) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val themeModeOptions = listOf(
        AppPreferences.THEME_MODE_SYSTEM to stringResource(R.string.setting_theme_system),
        AppPreferences.THEME_MODE_LIGHT to stringResource(R.string.setting_theme_light),
        AppPreferences.THEME_MODE_DARK to stringResource(R.string.setting_theme_dark),
    )
    val darkPreview = com.flowlynx.ui.theme.resolveDarkTheme(
        themeMode,
        androidx.compose.foundation.isSystemInDarkTheme(),
    )
    var showHctStudio by remember { mutableStateOf(false) }
    val sanitizedWorkspaceTheme = com.flowlynx.browser.workspaces.WorkspaceTheme.sanitizeTheme(activeWorkspaceTheme)
    val isCustomWorkspaceTheme = com.flowlynx.browser.workspaces.WorkspaceTheme.PRESETS.none {
        it.equals(sanitizedWorkspaceTheme, ignoreCase = true)
    }
    var lastCustomWorkspaceTheme by remember {
        mutableStateOf(if (isCustomWorkspaceTheme) sanitizedWorkspaceTheme else null)
    }
    androidx.compose.runtime.LaunchedEffect(sanitizedWorkspaceTheme, isCustomWorkspaceTheme) {
        if (isCustomWorkspaceTheme) {
            lastCustomWorkspaceTheme = sanitizedWorkspaceTheme
        }
    }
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
        if (!isPrivate && onWorkspaceThemeChange != null) {
            ExpressiveTonalCard(
                modifier = Modifier.testTag("settings-card-workspace-palette"),
                cornerRadius = 26.dp,
                verticalSpacing = 12.dp,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Workspace palette",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = activeWorkspaceName.ifBlank { "Active workspace" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = com.flowlynx.browser.workspaces.WorkspaceTheme.presetLabel(activeWorkspaceTheme)
                            ?: if (com.flowlynx.browser.workspaces.WorkspaceTheme.isTriColor(activeWorkspaceTheme)) "Custom 3-color" else "Custom",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    com.flowlynx.browser.workspaces.WorkspaceTheme.PRESETS.forEachIndexed { index, preset ->
                        val picked = sanitizedWorkspaceTheme == preset
                        val label = com.flowlynx.browser.workspaces.WorkspaceTheme.presetLabel(preset)
                            ?: com.flowlynx.browser.workspaces.WorkspaceTheme.PRESET_LABELS.getOrElse(index) { preset }
                        com.flowlynx.browser.workspaces.TriColorPresetSwatch(
                            preset = preset,
                            label = label,
                            selected = picked,
                            darkTheme = darkPreview,
                            onClick = { onWorkspaceThemeChange(preset) },
                            modifier = Modifier.testTag("settings-palette-$preset"),
                            size = 46.dp,
                        )
                    }
                    com.flowlynx.browser.workspaces.CustomPaletteSwatchSlot(
                        customTheme = if (isCustomWorkspaceTheme) sanitizedWorkspaceTheme else lastCustomWorkspaceTheme,
                        selected = isCustomWorkspaceTheme,
                        darkTheme = darkPreview,
                        onClick = {
                            if (isCustomWorkspaceTheme) {
                                showHctStudio = !showHctStudio
                            } else if (lastCustomWorkspaceTheme != null) {
                                onWorkspaceThemeChange(lastCustomWorkspaceTheme!!)
                            } else {
                                showHctStudio = true
                            }
                        },
                        modifier = Modifier.testTag("settings-palette-custom"),
                        size = 46.dp,
                    )
                }
                if (showHctStudio) {
                    androidx.compose.material3.TextButton(
                        onClick = { showHctStudio = false },
                        modifier = Modifier.testTag("settings-toggle-hct-studio"),
                    ) {
                        Icon(FlowlynxIcons.Palette, contentDescription = null, modifier = Modifier.size(16.dp))
                        androidx.compose.foundation.layout.Spacer(Modifier.size(6.dp))
                        Text("Hide 3-color HCT studio")
                    }
                    com.flowlynx.browser.workspaces.HctTriColorPickerCard(
                        currentTheme = activeWorkspaceTheme,
                        workspaceName = activeWorkspaceName,
                        workspaceIconToken = activeWorkspaceIcon,
                        initialDarkPreview = darkPreview,
                        extraExpressiveRadii = extraExpressiveRadii,
                        onThemeChanged = onWorkspaceThemeChange,
                    )
                }
            }
        }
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
            // Global Text / UI Scale (Zoom) control
            val zoomSanitized = AppPreferences.sanitizePageZoomFactor(pageZoomFactor)
            val zoomLabel = AppPreferences.formatPageZoomPercent(zoomSanitized)
            val canZoomOut = prefsAvailable && zoomSanitized > AppPreferences.MIN_PAGE_ZOOM_FACTOR + 0.001f
            val canZoomIn = prefsAvailable && zoomSanitized < AppPreferences.MAX_PAGE_ZOOM_FACTOR - 0.001f
            val isDefaultZoom = kotlin.math.abs(zoomSanitized - AppPreferences.DEFAULT_PAGE_ZOOM_FACTOR) < 0.001f
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings-card-text-zoom"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Text scale (Zoom)",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Adjust webpage font scale across all tabs (80% to 150%)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    ExpressiveMonoBadge(text = zoomLabel, highlighted = !isDefaultZoom)
                }
                val zoomHaptics = rememberFlowlynxHaptics()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = {
                            zoomHaptics.tick()
                            onPageZoomChange(AppPreferences.stepPageZoomFactor(zoomSanitized, -1))
                        },
                        enabled = canZoomOut,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .testTag("settings-zoom-minus"),
                    ) {
                        Text(
                            text = "− Smaller",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            zoomHaptics.tick()
                            onPageZoomChange(AppPreferences.DEFAULT_PAGE_ZOOM_FACTOR)
                        },
                        enabled = prefsAvailable && !isDefaultZoom,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .testTag("settings-zoom-reset"),
                    ) {
                        Text(
                            text = "100%",
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            zoomHaptics.tick()
                            onPageZoomChange(AppPreferences.stepPageZoomFactor(zoomSanitized, +1))
                        },
                        enabled = canZoomIn,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .testTag("settings-zoom-plus"),
                    ) {
                        Text(
                            text = "+ Larger",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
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
    bubbleAnchored: Boolean = AppPreferences.DEFAULT_BUBBLE_ANCHORED,
    bubbleMagneticSnap: Boolean,
    bubbleScrollUpReveal: Boolean = AppPreferences.DEFAULT_BUBBLE_SCROLL_UP_REVEAL,
    bubbleAlpha: Float = AppPreferences.DEFAULT_BUBBLE_ALPHA,
    hapticFeedbackEnabled: Boolean = AppPreferences.DEFAULT_HAPTIC_FEEDBACK_ENABLED,
    sideRailSummary: String,
    handleSummary: String,
    onBack: () -> Unit,
    onAutoMorphBubbleChange: (Boolean) -> Unit,
    onBubbleAnchoredChange: (Boolean) -> Unit = {},
    onBubbleMagneticSnapChange: (Boolean) -> Unit,
    onBubbleScrollUpRevealChange: (Boolean) -> Unit = {},
    onBubbleAlphaChange: (Float) -> Unit = {},
    onHapticFeedbackChange: (Boolean) -> Unit = {},
    onOpenSideRailPosition: () -> Unit,
    onOpenHandlePosition: () -> Unit,
    showSidebarPosition: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val sanitizedAlpha = AppPreferences.sanitizeBubbleAlpha(bubbleAlpha)
    var sliderAlpha by remember(sanitizedAlpha) { mutableFloatStateOf(sanitizedAlpha) }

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
                title = stringResource(R.string.setting_haptic_feedback_title),
                summary = stringResource(R.string.setting_haptic_feedback_summary),
                checked = hapticFeedbackEnabled,
                enabled = prefsAvailable,
                onCheckedChange = onHapticFeedbackChange,
                badge = if (hapticFeedbackEnabled) "ON" else "OFF",
                modifier = Modifier.testTag("settings-haptic-feedback-row"),
            )
            ExpressiveCardDivider()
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
                title = stringResource(R.string.setting_scroll_up_reveal_title),
                summary = stringResource(R.string.setting_scroll_up_reveal_summary),
                checked = bubbleScrollUpReveal,
                enabled = prefsAvailable,
                onCheckedChange = onBubbleScrollUpRevealChange,
                badge = if (bubbleScrollUpReveal) "ON" else "OFF",
                modifier = Modifier.testTag("settings-scroll-up-reveal-row"),
            )
            ExpressiveCardDivider()
            ExpressiveSwitchRow(
                title = stringResource(R.string.setting_anchor_bubble_title),
                summary = stringResource(R.string.setting_anchor_bubble_summary),
                checked = bubbleAnchored,
                enabled = prefsAvailable,
                onCheckedChange = onBubbleAnchoredChange,
                badge = if (bubbleAnchored) "ON" else "OFF",
                modifier = Modifier.testTag("settings-anchor-bubble-row"),
            )
            if (!bubbleAnchored) {
                ExpressiveCardDivider()
                ExpressiveSwitchRow(
                    title = stringResource(R.string.setting_magnetic_snap_title),
                    summary = stringResource(R.string.setting_magnetic_snap_summary),
                    checked = bubbleMagneticSnap,
                    enabled = prefsAvailable,
                    onCheckedChange = onBubbleMagneticSnapChange,
                    modifier = Modifier.testTag("settings-magnetic-snap-row"),
                )
            }
            ExpressiveCardDivider()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 6.dp)
                    .testTag("settings-bubble-opacity-row"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.setting_bubble_opacity_title),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFamily = OutfitFontFamily,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.setting_bubble_opacity_summary),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // Live dual-contrast bubble opacity preview pill matching MovableExpandBubble
                    val previewFillAlpha = com.flowlynx.browser.toolbar.BubbleGeometry.resolvedBubbleContainerAlpha(sliderAlpha)
                    val previewOuterHaloAlpha = com.flowlynx.browser.toolbar.BubbleGeometry.resolvedBubbleOuterHaloAlpha(sliderAlpha)
                    val previewInnerStrokeAlpha = com.flowlynx.browser.toolbar.BubbleGeometry.resolvedBubbleInnerStrokeAlpha(sliderAlpha)
                    val previewGlyphAlpha = com.flowlynx.browser.toolbar.BubbleGeometry.resolvedBubbleGlyphAlpha(sliderAlpha)
                    val previewShape = RoundedCornerShape(14.dp)
                    Surface(
                        shape = previewShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = previewFillAlpha),
                        border = BorderStroke(1.25.dp, Color.Black.copy(alpha = previewOuterHaloAlpha)),
                        modifier = Modifier.size(34.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(1.25.dp)
                                .border(
                                    width = 1.dp,
                                    color = Color.White.copy(alpha = previewInnerStrokeAlpha),
                                    shape = previewShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            val previewGlyphBase = MaterialTheme.colorScheme.onPrimary
                            val previewHaloColor = if (previewGlyphBase.luminance() > 0.5f) Color.Black else Color.White
                            val previewHaloAlpha = if (previewGlyphBase.luminance() > 0.5f) {
                                previewOuterHaloAlpha * 0.80f
                            } else {
                                previewInnerStrokeAlpha * 0.90f
                            }
                            Icon(
                                imageVector = FlowlynxIcons.ArrowUpward,
                                contentDescription = null,
                                tint = previewHaloColor.copy(alpha = previewHaloAlpha),
                                modifier = Modifier.size(18.dp),
                            )
                            Icon(
                                imageVector = FlowlynxIcons.ArrowUpward,
                                contentDescription = null,
                                tint = previewGlyphBase.copy(alpha = previewGlyphAlpha),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Text(
                            text = AppPreferences.formatBubbleAlphaPercent(sliderAlpha),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
                Slider(
                    value = sliderAlpha,
                    onValueChange = { next ->
                        val safe = AppPreferences.sanitizeBubbleAlpha(next)
                        sliderAlpha = safe
                        onBubbleAlphaChange(safe)
                    },
                    valueRange = AppPreferences.MIN_BUBBLE_ALPHA..AppPreferences.MAX_BUBBLE_ALPHA,
                    enabled = prefsAvailable,
                    modifier = Modifier.testTag("settings-bubble-opacity-slider"),
                )
            }
            if (showSidebarPosition) {
                ExpressiveCardDivider()
                ExpressiveActionRow(
                    title = stringResource(R.string.overflow_sidebar_position),
                    valueBadge = sideRailSummary,
                    enabled = prefsAvailable,
                    onClick = onOpenSideRailPosition,
                    modifier = Modifier.testTag("settings-side-rail-row"),
                )
            }
            if (!bubbleAnchored) {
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
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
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
    val resolvedAppDark = LocalFlowlynxDarkTheme.current ?: isSystemInDarkTheme()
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
                                FlowlynxAppIconBadge(
                                    size = 58.dp,
                                    iconVariant = spec.id,
                                    iconDark = darkMode,
                                    resolvedAppDark = resolvedAppDark,
                                    cornerRadius = 15.dp,
                                    contentDescription = label,
                                )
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
