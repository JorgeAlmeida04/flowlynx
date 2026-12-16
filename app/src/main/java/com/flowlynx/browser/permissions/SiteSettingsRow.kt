package com.flowlynx.browser.permissions

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.flowlynx.browser.panels.ExpressiveTonalCard

/**
 * Spec 6.3 / CAP-7 Site Settings permission rows in V4 opaque tonal cards.
 * Each capability exposes one `>=48dp` current-choice control preserving
 * Allow/Block/Ask/Reset semantics; policy is not device cessation.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SiteSettingsRow(
    securityLabel: String,
    states: Map<SitePermissions.Capability, SitePermissions.Decision?>,
    onDecision: (SitePermissions.Capability, SitePermissions.Decision?) -> Unit,
    modifier: Modifier = Modifier,
    actionsEnabled: Boolean = true,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ExpressiveTonalCard(
            cornerRadius = 20.dp,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Text(
                text = securityLabel,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }

        for (capability in SitePermissions.Capability.entries) {
            var choosing by remember { mutableStateOf(false) }
            val label = SitePermissions.labelFor(capability).replaceFirstChar { it.uppercase() }
            val decision = states[capability]
            val status = when (decision) {
                SitePermissions.Decision.ALLOW -> "Allow"
                SitePermissions.Decision.BLOCK -> "Block"
                null -> "Ask"
            }
            val rowColor = when (decision) {
                SitePermissions.Decision.ALLOW -> MaterialTheme.colorScheme.primaryContainer
                SitePermissions.Decision.BLOCK -> MaterialTheme.colorScheme.errorContainer
                null -> MaterialTheme.colorScheme.surfaceContainerLow
            }
            val rowContentColor = when (decision) {
                SitePermissions.Decision.ALLOW -> MaterialTheme.colorScheme.onPrimaryContainer
                SitePermissions.Decision.BLOCK -> MaterialTheme.colorScheme.onErrorContainer
                null -> MaterialTheme.colorScheme.onSurface
            }
            val rowBorder = when (decision) {
                SitePermissions.Decision.ALLOW -> MaterialTheme.colorScheme.primary
                SitePermissions.Decision.BLOCK -> MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                null -> MaterialTheme.colorScheme.outlineVariant
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = rowColor,
                contentColor = rowContentColor,
                border = BorderStroke(1.dp, rowBorder),
            ) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 2.dp),
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = rowContentColor,
                    )
                    Box {
                        OutlinedButton(
                            onClick = { choosing = true },
                            enabled = actionsEnabled,
                            shape = CircleShape,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .semantics { contentDescription = "$label: $status. Change permission" },
                        ) {
                            Text("$status ▾")
                        }
                        DropdownMenu(
                            expanded = choosing && actionsEnabled,
                            onDismissRequest = { choosing = false },
                        ) {
                            listOf(
                                "Ask" to null,
                                "Allow" to SitePermissions.Decision.ALLOW,
                                "Block" to SitePermissions.Decision.BLOCK,
                            ).forEach { (choice, choiceDecision) ->
                                DropdownMenuItem(
                                    text = { Text(choice) },
                                    onClick = {
                                        choosing = false
                                        onDecision(capability, choiceDecision)
                                    },
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Reset permission") },
                                onClick = {
                                    choosing = false
                                    onDecision(capability, null)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
