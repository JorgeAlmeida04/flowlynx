package com.flowlynx.browser.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flowlynx.R
import com.flowlynx.browser.history.GlobalHistoryPolicy
import com.flowlynx.browser.input.rememberFlowlynxHaptics
import com.flowlynx.browser.panels.ExpressiveDestructivePill
import com.flowlynx.browser.panels.ExpressiveMonoBadge
import com.flowlynx.browser.panels.ExpressivePanelHeader
import com.flowlynx.browser.panels.ExpressiveSectionLabel
import com.flowlynx.browser.panels.ExpressiveTonalCard
import com.flowlynx.ui.theme.FlowlynxIcons

/**
 * M3 Expressive In-App Download Manager panel (v1.5.1).
 *
 * Renders inside Flowlynx's single `BrowserSurfaceSheet` (`showSingleSheet`)
 * with `FLAG_SECURE` + Obsidian-Violet tokens when opened from a Private
 * Workspace. Standard downloads persist in Room; Private downloads stay
 * strictly in volatile RAM and disappear when private workspaces close.
 */
@Composable
fun DownloadsPanelContent(
    state: DownloadManagerPolicy.DownloadsPanelState,
    isPrivate: Boolean,
    onBack: () -> Unit,
    onOpen: (DownloadManagerPolicy.DownloadItem) -> Unit,
    onShare: (DownloadManagerPolicy.DownloadItem) -> Unit,
    onCancel: (DownloadManagerPolicy.DownloadItem) -> Unit,
    onRetry: (DownloadManagerPolicy.DownloadItem) -> Unit,
    onRemove: (DownloadManagerPolicy.DownloadItem) -> Unit,
    onClearCompleted: () -> Unit,
) {
    val haptics = rememberFlowlynxHaptics()
    val nowEpochMs = remember(state) { System.currentTimeMillis() }
    val totalCount = state.active.size + state.finished.size

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("downloads-panel"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ExpressivePanelHeader(
            title = stringResource(R.string.downloads_sheet_title),
            subtitle = when {
                state.activeCount > 0 -> stringResource(R.string.downloads_active_count, state.activeCount)
                totalCount > 0 -> if (totalCount == 1) "1 file" else "$totalCount files"
                else -> null
            },
            isPrivate = isPrivate,
            onBack = onBack,
            backContentDescription = "Close downloads",
            backTestTag = "downloads-back-button",
            trailing = if (state.hasCompletedToClear) {
                {
                    ExpressiveDestructivePill(
                        label = stringResource(R.string.downloads_clear_completed),
                        onClick = {
                            haptics.tap()
                            onClearCompleted()
                        },
                        modifier = Modifier.testTag("downloads-clear-completed"),
                    )
                }
            } else {
                null
            },
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (isPrivate) {
                item(key = "downloads-private-notice") {
                    ExpressiveTonalCard(cornerRadius = 20.dp) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = FlowlynxIcons.ShieldLock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = stringResource(R.string.downloads_private_notice),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("downloads-private-notice"),
                            )
                        }
                    }
                }
            }

            if (state.isEmpty) {
                item(key = "downloads-empty") {
                    ExpressiveTonalCard(
                        modifier = Modifier.testTag("downloads-empty-state"),
                        cornerRadius = 22.dp,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Surface(
                                modifier = Modifier.size(42.dp),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = FlowlynxIcons.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = stringResource(R.string.downloads_empty_title),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = stringResource(R.string.downloads_empty_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            if (state.active.isNotEmpty()) {
                item(key = "section-active") {
                    ExpressiveSectionLabel(stringResource(R.string.downloads_section_active))
                }
                items(
                    items = state.active,
                    key = { "active-${it.id}" },
                ) { item ->
                    ActiveDownloadCard(
                        item = item,
                        onCancel = {
                            haptics.reject()
                            onCancel(item)
                        },
                    )
                }
            }

            if (state.finished.isNotEmpty()) {
                item(key = "section-completed") {
                    ExpressiveSectionLabel(stringResource(R.string.downloads_section_completed))
                }
                items(
                    items = state.finished,
                    key = { "done-${it.id}" },
                ) { item ->
                    FinishedDownloadCard(
                        item = item,
                        relativeTime = GlobalHistoryPolicy.relativeTimeLabel(item.createdAtEpochMs, nowEpochMs),
                        onOpen = {
                            haptics.tap()
                            onOpen(item)
                        },
                        onShare = {
                            haptics.tap()
                            onShare(item)
                        },
                        onRetry = {
                            haptics.confirm()
                            onRetry(item)
                        },
                        onRemove = {
                            haptics.tap()
                            onRemove(item)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveDownloadCard(
    item: DownloadManagerPolicy.DownloadItem,
    onCancel: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("download-active-${item.id}"),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DownloadCategoryIconBadge(category = item.category, active = true)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = item.fileName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            if (item.originHost.isNotBlank()) {
                                append(item.originHost)
                                append(" · ")
                            }
                            append(DownloadManagerPolicy.statusSummary(item))
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    onClick = onCancel,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("download-cancel-${item.id}")
                        .semantics { contentDescription = "Cancel ${item.fileName}" },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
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
            val fraction = item.progressFraction
            if (fraction != null) {
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                )
            }
        }
    }
}

@Composable
private fun FinishedDownloadCard(
    item: DownloadManagerPolicy.DownloadItem,
    relativeTime: String,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
) {
    val canOpenOrShare = item.status == DownloadManagerPolicy.DownloadStatus.SUCCESSFUL &&
        !item.fileMissing &&
        !item.localUri.isNullOrBlank()
    val statusText = DownloadManagerPolicy.statusSummary(item)
    val isErrorState = item.status == DownloadManagerPolicy.DownloadStatus.FAILED || item.fileMissing

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("download-item-${item.id}"),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DownloadCategoryIconBadge(category = item.category, active = false)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = item.fileName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            if (item.originHost.isNotBlank()) {
                                append(item.originHost)
                                append(" · ")
                            }
                            append(statusText)
                            append(" · ")
                            append(relativeTime)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isErrorState) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (item.status == DownloadManagerPolicy.DownloadStatus.FAILED) {
                    ExpressiveMonoBadge(text = "FAILED", highlighted = false)
                } else if (item.fileMissing) {
                    ExpressiveMonoBadge(text = "MISSING", highlighted = false)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (canOpenOrShare) {
                    FilledTonalButton(
                        onClick = onOpen,
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .testTag("download-open-${item.id}"),
                    ) {
                        Icon(
                            imageVector = FlowlynxIcons.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Open",
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                    OutlinedButton(
                        onClick = onShare,
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .testTag("download-share-${item.id}"),
                    ) {
                        Icon(
                            imageVector = FlowlynxIcons.Share,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Share",
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                } else if (item.status == DownloadManagerPolicy.DownloadStatus.FAILED && item.canRetry) {
                    FilledTonalButton(
                        onClick = onRetry,
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .testTag("download-retry-${item.id}"),
                    ) {
                        Icon(
                            imageVector = FlowlynxIcons.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Retry",
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
                Box(modifier = Modifier.weight(1f))
                Surface(
                    onClick = onRemove,
                    modifier = Modifier
                        .size(38.dp)
                        .testTag("download-remove-${item.id}")
                        .semantics { contentDescription = "Remove ${item.fileName} from list" },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = FlowlynxIcons.Delete,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadCategoryIconBadge(
    category: DownloadManagerPolicy.FileCategory,
    active: Boolean,
) {
    val icon: ImageVector = when (category) {
        DownloadManagerPolicy.FileCategory.PDF -> FlowlynxIcons.Description
        DownloadManagerPolicy.FileCategory.APK -> FlowlynxIcons.Extension
        DownloadManagerPolicy.FileCategory.IMAGE -> FlowlynxIcons.Image
        DownloadManagerPolicy.FileCategory.ARCHIVE -> FlowlynxIcons.FolderOpen
        DownloadManagerPolicy.FileCategory.AUDIO -> FlowlynxIcons.MusicNote
        DownloadManagerPolicy.FileCategory.VIDEO -> FlowlynxIcons.Movie
        DownloadManagerPolicy.FileCategory.DOCUMENT -> FlowlynxIcons.Description
        DownloadManagerPolicy.FileCategory.GENERIC -> FlowlynxIcons.Download
    }
    Surface(
        modifier = Modifier.size(40.dp),
        shape = RoundedCornerShape(14.dp),
        color = if (active) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
        contentColor = if (active) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSecondaryContainer
        },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
