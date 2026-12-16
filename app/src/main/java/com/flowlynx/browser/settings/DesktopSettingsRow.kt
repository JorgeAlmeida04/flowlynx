package com.flowlynx.browser.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.flowlynx.browser.panels.ExpressiveCardDivider
import com.flowlynx.browser.panels.ExpressiveSwitchRow
import com.flowlynx.browser.panels.ExpressiveTonalCard

/**
 * Spec 6.2 Desktop Site surface: a per-tab toggle plus the global default.
 *
 * The host sheet owns persistence: this row only edits pending values and
 * reports them via [onTabDesktopSiteChange]/[onDesktopDefaultChange]. Save
 * writes the global default through `AppPreferences.setDesktopSiteDefault`
 * and applies the per-tab mode (session rebuild + reload); Cancel writes
 * nothing so prior state is preserved. No URLs or UA strings pass through
 * here — Booleans only.
 */
@Composable
fun DesktopSettingsRow(
    tabDesktopSite: Boolean,
    onTabDesktopSiteChange: (Boolean) -> Unit,
    desktopDefault: Boolean,
    onDesktopDefaultChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    tabAvailable: Boolean = true,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "Request the full site layout instead of the mobile one.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ExpressiveTonalCard(cornerRadius = 22.dp) {
            if (tabAvailable) {
                ExpressiveSwitchRow(
                    title = "Desktop site for this tab",
                    summary = if (tabDesktopSite) {
                        "This tab loads the desktop layout."
                    } else {
                        "This tab loads the mobile layout."
                    },
                    checked = tabDesktopSite,
                    onCheckedChange = onTabDesktopSiteChange,
                )
                ExpressiveCardDivider()
            }
            ExpressiveSwitchRow(
                title = "Desktop site by default",
                summary = "New tabs open in desktop layout. Tabs you already changed stay as they are.",
                checked = desktopDefault,
                onCheckedChange = onDesktopDefaultChange,
            )
        }
    }
}
