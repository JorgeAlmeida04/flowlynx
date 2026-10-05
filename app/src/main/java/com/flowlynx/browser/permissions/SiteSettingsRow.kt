package com.flowlynx.browser.permissions

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Spec 6.3 Site Settings rows: one row per capability with truthful state
 * (Allowed / Blocked / Ask) plus Allow / Block / Reset actions. The dialog
 * owns persistence via [onDecision]: null resets to Ask. Labels only, never
 * origins or URLs.
 */
@Composable
fun SiteSettingsRow(
    securityLabel: String,
    states: Map<SitePermissions.Capability, SitePermissions.Decision?>,
    onDecision: (SitePermissions.Capability, SitePermissions.Decision?) -> Unit,
    modifier: Modifier = Modifier,
    actionsEnabled: Boolean = true,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp),
    ) {
        Text(
            text = securityLabel,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(modifier = Modifier.height(8.dp))
        for (capability in SitePermissions.Capability.entries) {
            val current = states[capability]
            val status = when (current) {
                SitePermissions.Decision.ALLOW -> "Allowed"
                SitePermissions.Decision.BLOCK -> "Blocked"
                null -> "Ask"
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = SitePermissions.labelFor(capability).replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                TextButton(
                    onClick = { onDecision(capability, SitePermissions.Decision.ALLOW) },
                    enabled = actionsEnabled,
                ) {
                    Text(text = "Allow")
                }
                TextButton(
                    onClick = { onDecision(capability, SitePermissions.Decision.BLOCK) },
                    enabled = actionsEnabled,
                ) {
                    Text(text = "Block")
                }
                TextButton(
                    onClick = { onDecision(capability, null) },
                    enabled = actionsEnabled,
                ) {
                    Text(text = "Reset")
                }
            }
        }
    }
}
