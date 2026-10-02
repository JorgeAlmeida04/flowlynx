package com.flowlynx.browser.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.flowlynx.browser.tabs.ResidentPoolPolicy

/**
 * Minimal UX-DR25 surface for the resident session pool.
 *
 * Options are Automatic plus 3..deviceTier (downward-only manual override).
 * The effective-limit note names the resolved bound so the budget stays
 * honest. No split UI, no workspace/tab-switcher changes.
 */
@Composable
fun PoolSettingsRow(
    storedOverride: Int,
    deviceTier: Int,
    pressureLatched: Boolean,
    onOverrideChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tier = ResidentPoolPolicy.normalizeTier(deviceTier)
    val effective = ResidentPoolPolicy.effectiveLimit(storedOverride, tier, pressureLatched)
    val options = listOf(0) + (ResidentPoolPolicy.TIER_SMALL..tier).toList()
    // Stored values outside the offered options (legacy 1-2, above-tier, or
    // tier-shrink leftovers) still resolve through the policy; the radio
    // shows the nearest offered option while writes pass raw values through.
    val displayed = if (storedOverride in options) {
        storedOverride
    } else if (storedOverride <= 0) {
        0
    } else {
        storedOverride.coerceIn(ResidentPoolPolicy.TIER_SMALL, tier)
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp),
    ) {
        Text(
            text = "Resident sessions",
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (pressureLatched) {
                "Memory pressure latched: limit 3 for this session."
            } else {
                "Effective limit: $effective session(s)."
            },
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Column(Modifier.selectableGroup()) {
            for (option in options) {
                val label = if (option == 0) "Automatic ($tier)" else "$option sessions"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .selectable(
                            selected = displayed == option,
                            onClick = { onOverrideChange(option) },
                            role = Role.RadioButton,
                        )
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = displayed == option,
                        onClick = null,
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}
