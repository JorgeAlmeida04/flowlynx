package com.flowlynx.browser.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/**
 * Spec 6.2 Desktop Site surface: a per-tab toggle plus the global default.
 *
 * The dialog owns persistence: this row only edits pending values and
 * reports them via [onTabDesktopSiteChange]/[onDesktopDefaultChange]. Save
 * writes the global default through `AppPreferences.setDesktopSiteDefault`
 * and applies the per-tab mode (session rebuild + reload); Cancel writes
 * nothing so prior state is preserved. No URLs or UA strings pass through
 * here — Booleans only.
 *
 * @param tabDesktopSite pending per-tab mode (checked reflects the actual
 * tab mode at dialog open).
 * @param desktopDefault pending global default for tabs created henceforth.
 * @param tabAvailable false when no tab is active: the per-tab row hides
 * and only the global default is offered.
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
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp),
    ) {
        Text(
            text = "Desktop site",
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Request the full site layout instead of the mobile one.",
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(modifier = Modifier.height(8.dp))
        if (tabAvailable) {
            DesktopSwitchRow(
                title = "Desktop site for this tab",
                summary = if (tabDesktopSite) {
                    "This tab loads the desktop layout."
                } else {
                    "This tab loads the mobile layout."
                },
                checked = tabDesktopSite,
                onCheckedChange = onTabDesktopSiteChange,
            )
            Spacer(modifier = Modifier.height(4.dp))
        }
        DesktopSwitchRow(
            title = "Desktop site by default",
            summary = "New tabs open in desktop layout. Tabs you already changed stay as they are.",
            checked = desktopDefault,
            onCheckedChange = onDesktopDefaultChange,
        )
    }
}

@Composable
private fun DesktopSwitchRow(
    title: String,
    summary: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    // toggleable (not a plain clickable) exposes Role.Switch semantics so
    // screen readers announce the rows as switches with their on/off state.
    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
        )
    }
}
