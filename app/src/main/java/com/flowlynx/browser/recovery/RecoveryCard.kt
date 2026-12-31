package com.flowlynx.browser.recovery

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.flowlynx.R
import com.flowlynx.ui.theme.FlowlynxIcons
import com.flowlynx.ui.theme.LocalFlowlynxRadii

/**
 * Pure UI model for the Material 3 Expressive inline error-recovery card.
 * Replaces the legacy XML recovery card so every button and surface honors the
 * active workspace HCT palette cleanly in both Light and Dark mode.
 */
data class RecoveryCardUiState(
    val title: String,
    val body: String,
    val primaryLabel: String? = null,
    val secondaryLabel: String? = null,
    val onPrimaryClick: () -> Unit = {},
    val onSecondaryClick: () -> Unit = {},
    val onCloseClick: () -> Unit = {},
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpressiveRecoveryCard(
    state: RecoveryCardUiState,
    modifier: Modifier = Modifier,
) {
    val radii = LocalFlowlynxRadii.current
    val closeDesc = stringResource(R.string.recovery_close)
    Surface(
        shape = RoundedCornerShape(radii.card),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 6.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("recovery-card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = state.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (state.body.isNotBlank()) {
                        Text(
                            text = state.body,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Surface(
                    onClick = state.onCloseClick,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("recovery-card-close")
                        .semantics {
                            contentDescription = closeDesc
                            role = Role.Button
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = FlowlynxIcons.Close,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            if (state.primaryLabel != null || state.secondaryLabel != null) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.primaryLabel?.let { label ->
                        Button(
                            onClick = state.onPrimaryClick,
                            shape = CircleShape,
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .testTag("recovery-card-primary"),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            )
                        }
                    }
                    state.secondaryLabel?.let { label ->
                        FilledTonalButton(
                            onClick = state.onSecondaryClick,
                            shape = CircleShape,
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .testTag("recovery-card-secondary"),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                            )
                        }
                    }
                }
            }
        }
    }
}
