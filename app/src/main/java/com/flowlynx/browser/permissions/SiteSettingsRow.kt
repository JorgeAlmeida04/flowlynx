package com.flowlynx.browser.permissions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** A complete capability label and one current-choice control; policy is not device cessation. */
@Composable
fun SiteSettingsRow(
    securityLabel: String,
    states: Map<SitePermissions.Capability, SitePermissions.Decision?>,
    onDecision: (SitePermissions.Capability, SitePermissions.Decision?) -> Unit,
    modifier: Modifier = Modifier,
    actionsEnabled: Boolean = true,
) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(securityLabel, style = MaterialTheme.typography.bodyMedium)
        for (capability in SitePermissions.Capability.entries) {
            var choosing by remember { mutableStateOf(false) }
            val label = SitePermissions.labelFor(capability).replaceFirstChar { it.uppercase() }
            val status = when (states[capability]) {
                SitePermissions.Decision.ALLOW -> "Allow"
                SitePermissions.Decision.BLOCK -> "Block"
                null -> "Ask"
            }
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                FlowRow(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(label, Modifier.fillMaxWidth().padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
                    Box {
                        OutlinedButton(onClick = { choosing = true }, enabled = actionsEnabled,
                            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "$label: $status. Change permission" }) { Text("$status ▾") }
                        DropdownMenu(expanded = choosing && actionsEnabled, onDismissRequest = { choosing = false }) {
                            listOf("Ask" to null, "Allow" to SitePermissions.Decision.ALLOW, "Block" to SitePermissions.Decision.BLOCK).forEach { (choice, decision) ->
                                DropdownMenuItem(text = { Text(choice) }, onClick = { choosing = false; onDecision(capability, decision) })
                            }
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text("Reset permission") }, onClick = { choosing = false; onDecision(capability, null) })
                        }
                    }
                }
            }
        }
    }
}
