package com.flowlynx.browser.extensions

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flowlynx.R
import com.flowlynx.browser.panels.ExpressiveDestructivePill
import com.flowlynx.browser.panels.ExpressiveMonoBadge
import com.flowlynx.browser.panels.ExpressivePanelEntry
import com.flowlynx.browser.panels.ExpressivePanelHeader
import com.flowlynx.browser.panels.ExpressiveSectionLabel
import com.flowlynx.browser.panels.ExpressiveSwitchRow
import com.flowlynx.browser.panels.ExpressiveTonalCard

/**
 * CAP-7 Material 3 Expressive Extensions panel.
 *
 * Hosts strictly real GeckoView extensions: installed `22dp` cards with real
 * `WebExtensionController.enable`/`disable(EnableSource.USER)` switches,
 * uninstall confirmation, `Open` popup triggers, direct HTTPS `.xpi` URL
 * install, local `.xpi` file picker, and bundled uBlock Origin offline install.
 * Omits all mockup UI (`Morf Store`, simulated extensions).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExtensionsPanel(
    state: ExtensionsPanelState.Snapshot,
    isPrivate: Boolean,
    installActive: Boolean,
    onBack: () -> Unit,
    onToggleEnabled: (extensionId: String, targetEnabled: Boolean) -> Unit,
    onOpenPopup: (extensionId: String) -> Unit,
    onRequestUninstall: (extensionId: String) -> Unit,
    onCancelUninstall: () -> Unit,
    onConfirmUninstall: (extensionId: String) -> Unit,
    onInstallFromUrl: (verifiedUrl: String) -> Unit,
    onInvalidUrl: () -> Unit,
    onPickFile: () -> Unit,
    onInstallBundledUblock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // RAM-only input draft; retained on validation failure so the user can fix it.
    var urlDraft by remember { mutableStateOf("") }
    var urlError by remember { mutableStateOf<String?>(null) }
    val invalidUrlMessage = stringResource(R.string.extensions_invalid_url)

    fun submitUrl() {
        if (installActive) return
        val verified = ExtensionInstaller.validateRemoteXpiUrl(urlDraft)
        if (verified == null) {
            urlError = invalidUrlMessage
            onInvalidUrl()
            return
        }
        urlError = null
        onInstallFromUrl(verified)
    }

    ExpressivePanelEntry(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("extensions-panel"),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ExpressivePanelHeader(
                title = stringResource(R.string.extensions_title),
                subtitle = if (state.items.isEmpty()) {
                    stringResource(R.string.extensions_no_installed)
                } else {
                    "${state.items.size} installed • ${state.enabledCount} active"
                },
                isPrivate = isPrivate,
                onBack = onBack,
                backContentDescription = "Close extensions",
                backTestTag = "extensions-back-button",
                trailing = if (state.enabledCount > 0) {
                    {
                        ExpressiveMonoBadge(
                            text = "${state.enabledCount} ON",
                            highlighted = true,
                        )
                    }
                } else {
                    null
                },
            )

            if (isPrivate) {
                ExpressiveTonalCard(
                    cornerRadius = 20.dp,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Text(
                        text = stringResource(R.string.extensions_private_notice),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }

            ExpressiveSectionLabel("Installed")

            if (state.items.isEmpty()) {
                ExpressiveTonalCard(cornerRadius = 22.dp) {
                    Text(
                        text = stringResource(R.string.extensions_no_installed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("extensions-empty-state"),
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for (item in state.items) {
                        val isBusy = item.id in state.inFlightIds
                        val confirmingUninstall = state.pendingUninstallId == item.id
                        InstalledExtensionCard(
                            item = item,
                            busy = isBusy,
                            confirmingUninstall = confirmingUninstall,
                            onToggleEnabled = { next -> onToggleEnabled(item.id, next) },
                            onOpenPopup = { onOpenPopup(item.id) },
                            onRequestUninstall = { onRequestUninstall(item.id) },
                            onCancelUninstall = onCancelUninstall,
                            onConfirmUninstall = { onConfirmUninstall(item.id) },
                        )
                    }
                }
            }

            ExpressiveSectionLabel("Install .xpi")

            ExpressiveTonalCard(cornerRadius = 26.dp) {
                Text(
                    text = stringResource(R.string.extensions_intro),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = urlDraft,
                    onValueChange = { next ->
                        urlDraft = next
                        if (urlError != null) urlError = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("extensions-url-input"),
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.extensions_url_hint)) },
                    isError = urlError != null,
                    supportingText = urlError?.let { err -> { Text(err) } },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { if (!installActive) submitUrl() }),
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { submitUrl() },
                        enabled = !installActive,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("extensions-install-url-button"),
                    ) {
                        Text(stringResource(R.string.extensions_install))
                    }
                    FilledTonalButton(
                        onClick = onPickFile,
                        enabled = !installActive,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("extensions-pick-file-button"),
                    ) {
                        Text(stringResource(R.string.extensions_pick_file))
                    }
                }
            }

            ExpressiveSectionLabel("Bundled")

            ExpressiveTonalCard(cornerRadius = 22.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "uBlock Origin",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.extensions_ublock_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (state.ublockInstalled) {
                        ExpressiveMonoBadge(
                            text = stringResource(R.string.extensions_ublock_installed).uppercase(),
                            highlighted = true,
                        )
                    }
                }
                if (!state.ublockInstalled) {
                    FilledTonalButton(
                        onClick = onInstallBundledUblock,
                        enabled = !installActive,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("extensions-install-ublock-button"),
                    ) {
                        Text(stringResource(R.string.extensions_install_ublock))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstalledExtensionCard(
    item: ExtensionsPanelState.InstalledExtensionItem,
    busy: Boolean,
    confirmingUninstall: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onOpenPopup: () -> Unit,
    onRequestUninstall: () -> Unit,
    onCancelUninstall: () -> Unit,
    onConfirmUninstall: () -> Unit,
) {
    val openLabel = stringResource(R.string.extensions_open_popup)
    val openDesc = stringResource(R.string.extensions_popup_open_desc, item.name)
    val uninstallLabel = stringResource(R.string.extensions_uninstall)
    val summaryText = buildString {
        if (item.version.isNotEmpty()) append("v").append(item.version)
        if (item.description.isNotEmpty()) {
            if (isNotEmpty()) append(" • ")
            append(item.description)
        }
    }.ifEmpty { null }

    ExpressiveTonalCard(
        modifier = Modifier.testTag("extension-card-${item.id}"),
        cornerRadius = 22.dp,
        verticalSpacing = 10.dp,
    ) {
        ExpressiveSwitchRow(
            title = item.name,
            summary = summaryText,
            checked = item.enabled,
            enabled = !busy,
            badge = if (item.enabled) "ON" else "OFF",
            onCheckedChange = onToggleEnabled,
            modifier = Modifier.testTag("extension-switch-${item.id}"),
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = onOpenPopup,
                enabled = item.enabled && !busy && item.hasPopupAction,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("extension-open-${item.id}")
                    .semantics { contentDescription = openDesc },
            ) {
                Text(openLabel)
            }
            ExpressiveDestructivePill(
                label = uninstallLabel,
                enabled = !busy,
                onClick = onRequestUninstall,
                contentDescriptionText = "$uninstallLabel ${item.name}",
                modifier = Modifier.testTag("extension-uninstall-${item.id}"),
            )
        }

        if (confirmingUninstall) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("extension-uninstall-confirm-${item.id}"),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.extensions_uninstall_confirm, item.name),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            onClick = onCancelUninstall,
                            enabled = !busy,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = stringResource(android.R.string.cancel),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                        Button(
                            onClick = onConfirmUninstall,
                            enabled = !busy,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("extension-confirm-uninstall-${item.id}"),
                        ) {
                            Text(uninstallLabel)
                        }
                    }
                }
            }
        }
    }
}
