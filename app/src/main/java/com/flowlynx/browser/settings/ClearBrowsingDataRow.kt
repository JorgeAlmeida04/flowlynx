package com.flowlynx.browser.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.flowlynx.R
import com.flowlynx.browser.panels.ExpressiveSectionLabel
import com.flowlynx.browser.panels.ExpressiveTonalCard
import com.flowlynx.browser.storage.BrowsingDataPurge

/**
 * Spec 6.4 / CAP-7 Clear Browsing Data surface: History, Cookies & Site Data,
 * and Cache checkboxes plus Active-Workspace/All-Workspaces scope in opaque
 * V4 tonal cards.
 *
 * The host sheet owns the purge: this row only edits a pending selection and
 * reports it via [onSelectionChange]. Nothing writes until the host's Confirm
 * path runs (Cancel preserves prior state). The host and this row use the same
 * live capability state to explain and block unsupported selections. No URLs,
 * queries, or browsing data pass through here — category/scope tokens only.
 */
@Composable
fun ClearBrowsingDataRow(
    selected: Set<BrowsingDataPurge.Category>,
    scope: BrowsingDataPurge.Scope,
    activeWorkspaceName: String?,
    onSelectionChange: (Set<BrowsingDataPurge.Category>, BrowsingDataPurge.Scope) -> Unit,
    modifier: Modifier = Modifier,
    capability: BrowsingDataPurge.CapabilityState = BrowsingDataPurge.CapabilityState(false, false),
    closeOpenTabs: Boolean = false,
    onCloseOpenTabsChange: (Boolean) -> Unit = {},
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "Choose what to remove. Workspace names and order are kept.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (category in BrowsingDataPurge.Category.entries) {
                val checked = category in selected
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .toggleable(
                            value = checked,
                            role = Role.Checkbox,
                            onValueChange = { next ->
                                val updated = if (next) selected + category else selected - category
                                onSelectionChange(updated, scope)
                            },
                        ),
                    shape = RoundedCornerShape(20.dp),
                    color = if (checked) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    contentColor = if (checked) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    border = BorderStroke(
                        1.dp,
                        if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Checkbox(checked = checked, onCheckedChange = null)
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = categoryLabel(category),
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                            )
                            Text(
                                text = categorySummary(category, scope),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (checked) {
                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .toggleable(
                        value = closeOpenTabs,
                        role = Role.Checkbox,
                        onValueChange = onCloseOpenTabsChange,
                    ),
                shape = RoundedCornerShape(20.dp),
                color = if (closeOpenTabs) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                contentColor = if (closeOpenTabs) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                border = BorderStroke(
                    1.dp,
                    if (closeOpenTabs) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Checkbox(checked = closeOpenTabs, onCheckedChange = null)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Close open tabs",
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = if (closeOpenTabs) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                        )
                        Text(
                            text = "Also close all currently open tabs",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (closeOpenTabs) {
                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }

        ExpressiveSectionLabel("Scope")

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (option in BrowsingDataPurge.Scope.entries) {
                val isSelected = scope == option
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .selectable(
                            selected = isSelected,
                            onClick = { onSelectionChange(selected, option) },
                            role = Role.RadioButton,
                        ),
                    shape = RoundedCornerShape(18.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    contentColor = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        RadioButton(selected = isSelected, onClick = null)
                        Text(
                            text = scopeLabel(option, activeWorkspaceName),
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                        )
                    }
                }
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .toggleable(
                        value = closeOpenTabs,
                        role = Role.Checkbox,
                        onValueChange = onCloseOpenTabsChange,
                    ),
                shape = RoundedCornerShape(20.dp),
                color = if (closeOpenTabs) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                contentColor = if (closeOpenTabs) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                border = BorderStroke(
                    1.dp,
                    if (closeOpenTabs) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Checkbox(checked = closeOpenTabs, onCheckedChange = null)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Close open tabs",
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = if (closeOpenTabs) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                        )
                        Text(
                            text = "Also close all currently open tabs",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (closeOpenTabs) {
                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }

        val support = BrowsingDataPurge.supportFor(
            BrowsingDataPurge.Selection(selected, scope, closeOpenTabs),
            capability.privateWorkspaceOpen,
            capability.privateGlobalVerified,
        )
        if (support is BrowsingDataPurge.Support.Blocked) {
            ExpressiveTonalCard(
                cornerRadius = 20.dp,
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.6f),
            ) {
                Text(
                    text = stringResource(blockedReasonResource(support.reasonCode)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }

        val effects = BrowsingDataPurge.confirmationEffects(
            BrowsingDataPurge.Selection(selected, scope, closeOpenTabs),
            activeWorkspaceName,
        )
        ExpressiveTonalCard(cornerRadius = 20.dp) {
            Text(
                text = effects.joinToString(separator = "\n• ", prefix = "• "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Display label for one purge category (no browsing data). */
fun categoryLabel(category: BrowsingDataPurge.Category): String = when (category) {
    BrowsingDataPurge.Category.HISTORY -> "History"
    BrowsingDataPurge.Category.COOKIES_SITE_DATA -> "Cookies & site data"
    BrowsingDataPurge.Category.CACHE -> "Cache"
}

/** One-line scope note per category (mirrors the engine capability matrix). */
fun categorySummary(category: BrowsingDataPurge.Category, scope: BrowsingDataPurge.Scope): String =
    when (category) {
        BrowsingDataPurge.Category.HISTORY -> "Page history and back-forward stacks (keeps open tabs)"
        BrowsingDataPurge.Category.COOKIES_SITE_DATA -> if (scope == BrowsingDataPurge.Scope.ACTIVE_WORKSPACE) {
            "Workspace clearing is unavailable on this engine"
        } else {
            "Cookies, site storage and permissions"
        }
        BrowsingDataPurge.Category.CACHE -> "Cached files and tab previews"
    }

/** Display label for one purge scope (workspace display name only, never URLs). */
fun scopeLabel(scope: BrowsingDataPurge.Scope, activeWorkspaceName: String?): String = when (scope) {
    BrowsingDataPurge.Scope.ACTIVE_WORKSPACE -> {
        val name = activeWorkspaceName?.takeIf { it.isNotBlank() } ?: "This workspace"
        "Active workspace ($name)"
    }
    BrowsingDataPurge.Scope.ALL_WORKSPACES -> "All workspaces"
}

/** Both the inline and failure surfaces use the same capability explanations. */
fun blockedReasonResource(reason: String): Int = when (reason) {
    BrowsingDataPurge.BLOCKED_NO_CATEGORY -> R.string.clear_browsing_data_no_category
    BrowsingDataPurge.BLOCKED_WORKSPACE_COOKIES -> R.string.clear_browsing_data_workspace_cookies_blocked
    BrowsingDataPurge.BLOCKED_WORKSPACE_CACHE -> R.string.clear_browsing_data_workspace_cache_blocked
    BrowsingDataPurge.BLOCKED_PRIVATE_GLOBAL -> R.string.clear_browsing_data_private_global_blocked
    BrowsingDataPurge.TARGET_MISSING -> R.string.clear_browsing_data_target_missing
    else -> R.string.clear_browsing_data_failed_body
}
