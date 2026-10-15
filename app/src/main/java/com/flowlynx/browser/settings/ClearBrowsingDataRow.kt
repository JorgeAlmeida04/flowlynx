package com.flowlynx.browser.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import com.flowlynx.R
import androidx.compose.ui.unit.dp
import com.flowlynx.browser.storage.BrowsingDataPurge

/**
 * Spec 6.4 Clear Browsing Data surface: History, Cookies & Site Data, and
 * Cache checkboxes plus Active-Workspace/All-Workspaces scope.
 *
 * The host dialog owns the purge: this row only edits a pending selection
 * and reports it via [onSelectionChange]. Nothing writes until the host's
 * Confirm path runs (Cancel preserves prior state). The host and this row use
 * the same live capability state to explain and block unsupported selections. The live effects preview
 * comes from [BrowsingDataPurge.confirmationEffects] so the confirmation
 * always explains the chosen effects. No URLs, queries, or browsing data
 * pass through here — category/scope tokens only.
 */
@Composable
fun ClearBrowsingDataRow(
    selected: Set<BrowsingDataPurge.Category>,
    scope: BrowsingDataPurge.Scope,
    activeWorkspaceName: String?,
    onSelectionChange: (Set<BrowsingDataPurge.Category>, BrowsingDataPurge.Scope) -> Unit,
    modifier: Modifier = Modifier,
    capability: BrowsingDataPurge.CapabilityState = BrowsingDataPurge.CapabilityState(false, false),
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp),
    ) {
        Text(
            text = "Clear browsing data",
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Choose what to remove. Workspace names and order are kept.",
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(modifier = Modifier.height(8.dp))
        for (category in BrowsingDataPurge.Category.entries) {
            val checked = category in selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = checked,
                        role = Role.Checkbox,
                        onValueChange = { next ->
                            val updated = if (next) {
                                selected + category
                            } else {
                                selected - category
                            }
                            onSelectionChange(updated, scope)
                        },
                    )
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = checked, onCheckedChange = null)
                Column(modifier = Modifier.padding(start = 8.dp)) {
                    Text(
                        text = categoryLabel(category),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = categorySummary(category, scope),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Scope",
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Column(Modifier.selectableGroup()) {
            for (option in BrowsingDataPurge.Scope.entries) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .selectable(
                            selected = scope == option,
                            onClick = {
                                onSelectionChange(selected, option)
                            },
                            role = Role.RadioButton,
                        )
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = scope == option, onClick = null)
                    Text(
                        text = scopeLabel(option, activeWorkspaceName),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        val support = BrowsingDataPurge.supportFor(BrowsingDataPurge.Selection(selected, scope),
            capability.privateWorkspaceOpen, capability.privateGlobalVerified)
        if (support is BrowsingDataPurge.Support.Blocked) {
            Text(text = stringResource(blockedReasonResource(support.reasonCode)),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Spacer(modifier = Modifier.height(8.dp))
        }
        val effects = BrowsingDataPurge.confirmationEffects(
            BrowsingDataPurge.Selection(selected, scope),
            activeWorkspaceName,
        )
        Text(
            text = effects.joinToString(separator = "\n• ", prefix = "• "),
            style = MaterialTheme.typography.bodySmall,
        )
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
        BrowsingDataPurge.Category.HISTORY -> "Page history and saved restore state"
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
