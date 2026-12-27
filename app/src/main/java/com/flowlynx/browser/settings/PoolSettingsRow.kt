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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.flowlynx.browser.panels.ExpressiveMonoBadge
import com.flowlynx.browser.panels.ExpressiveTonalCard
import com.flowlynx.browser.tabs.ResidentPoolPolicy

/**
 * Minimal UX-DR25 / CAP-7 tonal surface for the resident session pool.
 *
 * Options are Automatic plus 3..deviceTier (downward-only manual override).
 * The effective-limit note names the resolved bound so the budget stays
 * honest.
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
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ExpressiveTonalCard(
            cornerRadius = 20.dp,
            containerColor = if (pressureLatched) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
            contentColor = if (pressureLatched) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = if (pressureLatched) {
                        "Low memory mode: keeping 3 active tabs awake until memory recovers."
                    } else {
                        "Up to $effective active tab(s) stay awake in memory at once. Older tabs sleep automatically and reload when tapped."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                ExpressiveMonoBadge(
                    text = "$effective AWAKE",
                    highlighted = !pressureLatched,
                )
            }
            Text(
                text = "You can open unlimited tabs. Tabs playing media stay protected from sleeping.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (option in options) {
                val isSelected = displayed == option
                val label = if (option == 0) "Automatic ($tier active tabs)" else "$option active tabs"
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .selectable(
                            selected = isSelected,
                            onClick = { onOverrideChange(option) },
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
                        RadioButton(
                            selected = isSelected,
                            onClick = null,
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                        )
                    }
                }
            }
        }
    }
}
