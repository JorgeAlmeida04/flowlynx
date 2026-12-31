package com.flowlynx.browser.menu

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.flowlynx.ui.theme.FlowlynxIcons
import com.flowlynx.ui.theme.LocalFlowlynxRadii
import kotlin.math.roundToInt

/** Stable Compose test tags for PR 3 unified web & sidebar context menus. */
object ContextMenuTestTags {
    const val OVERLAY = "context-menu-overlay"
    const val CARD = "context-menu-card"
    const val HEADER = "context-menu-header"
    fun webAction(id: ContextMenuPolicy.WebContextActionId) = "context-menu-web-${id.name}"
    fun tabAction(id: ContextMenuPolicy.TabContextActionId) = "context-menu-tab-${id.name}"
}

sealed class ActiveContextMenu {
    abstract val anchorXPx: Float?
    abstract val anchorYPx: Float?

    data class Web(
        val model: ContextMenuPolicy.WebContextMenuModel,
        override val anchorXPx: Float?,
        override val anchorYPx: Float?,
    ) : ActiveContextMenu()

    data class Tab(
        val model: ContextMenuPolicy.TabContextMenuModel,
        override val anchorXPx: Float?,
        override val anchorYPx: Float?,
    ) : ActiveContextMenu()
}

/**
 * Unified Material 3 Expressive context menu for both web-page elements
 * (mouse right-click + touch long-press) and Zen Sidebar tabs.
 *
 * - Wide screens (`>= 600dp`) with pointer coordinates render a clamped
 *   floating desktop popover beside the cursor/touch point.
 * - Compact phones (`< 600dp`) render a thumb-friendly bottom-anchored card.
 */
@Composable
fun ContextMenuOverlay(
    menu: ActiveContextMenu?,
    isWide: Boolean,
    onDismiss: () -> Unit,
    onWebAction: (ContextMenuPolicy.WebContextMenuModel, ContextMenuPolicy.WebContextActionId) -> Unit,
    onTabAction: (ContextMenuPolicy.TabContextMenuModel, ContextMenuPolicy.TabContextActionId) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (menu == null) return
    val density = LocalDensity.current
    val radii = LocalFlowlynxRadii.current
    val scrimInteraction = remember { MutableInteractionSource() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (isWide) 0.16f else 0.36f))
            .clickable(
                interactionSource = scrimInteraction,
                indication = null,
                onClick = onDismiss,
            )
            .testTag(ContextMenuTestTags.OVERLAY)
            .semantics { contentDescription = "Context menu. Tap outside to dismiss." },
    ) {
        val viewportWidthPx = with(density) { maxWidth.toPx() }
        val viewportHeightPx = with(density) { maxHeight.toPx() }
        val marginPx = with(density) { 16.dp.toPx() }
        val useDesktopPopover = isWide && menu.anchorXPx != null && menu.anchorYPx != null

        var measuredWidthPx by remember(menu) { mutableIntStateOf(with(density) { 276.dp.roundToPx() }) }
        var measuredHeightPx by remember(menu) { mutableIntStateOf(with(density) { 260.dp.roundToPx() }) }

        val cardModifier = if (useDesktopPopover) {
            val (clampedX, clampedY) = ContextMenuPolicy.clampPopoverPosition(
                anchorXPx = menu.anchorXPx ?: marginPx,
                anchorYPx = menu.anchorYPx ?: marginPx,
                menuWidthPx = measuredWidthPx.toFloat(),
                menuHeightPx = measuredHeightPx.toFloat(),
                viewportWidthPx = viewportWidthPx,
                viewportHeightPx = viewportHeightPx,
                marginPx = marginPx,
            )
            Modifier
                .align(Alignment.TopStart)
                .offset { IntOffset(clampedX.roundToInt(), clampedY.roundToInt()) }
                .width(276.dp)
                .onSizeChanged { size ->
                    measuredWidthPx = size.width
                    measuredHeightPx = size.height
                }
        } else {
            Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
        }

        // Absorb clicks on the card body so tapping spacing doesn't dismiss via scrim.
        val cardInteraction = remember { MutableInteractionSource() }
        Surface(
            modifier = cardModifier
                .clickable(
                    interactionSource = cardInteraction,
                    indication = null,
                    onClick = {},
                )
                .testTag(ContextMenuTestTags.CARD),
            shape = RoundedCornerShape(if (useDesktopPopover) 20.dp else radii.card),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 10.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
            ) {
                when (menu) {
                    is ActiveContextMenu.Web -> {
                        ContextMenuHeader(
                            title = menu.model.headerTitle,
                            subtitle = menu.model.headerDomain,
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 6.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                        )
                        for (action in menu.model.actions) {
                            ContextMenuActionRow(
                                label = action.label,
                                icon = iconForWebAction(action.id),
                                destructive = action.destructive,
                                testTag = ContextMenuTestTags.webAction(action.id),
                                onClick = {
                                    onDismiss()
                                    onWebAction(menu.model, action.id)
                                },
                            )
                        }
                    }
                    is ActiveContextMenu.Tab -> {
                        ContextMenuHeader(
                            title = menu.model.headerTitle,
                            subtitle = menu.model.headerDomain,
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 6.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                        )
                        for (action in menu.model.actions) {
                            ContextMenuActionRow(
                                label = action.label,
                                icon = iconForTabAction(action.id),
                                destructive = action.destructive,
                                testTag = ContextMenuTestTags.tabAction(action.id),
                                onClick = {
                                    onDismiss()
                                    onTabAction(menu.model, action.id)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContextMenuHeader(
    title: String,
    subtitle: String,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag(ContextMenuTestTags.HEADER),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle.isNotBlank() && subtitle != title) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ContextMenuActionRow(
    label: String,
    icon: ImageVector,
    destructive: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val contentColor = if (destructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .testTag(testTag)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = label
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(19.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun iconForWebAction(id: ContextMenuPolicy.WebContextActionId): ImageVector = when (id) {
    ContextMenuPolicy.WebContextActionId.OPEN_LINK_NEW_TAB -> FlowlynxIcons.OpenInNew
    ContextMenuPolicy.WebContextActionId.OPEN_LINK_BACKGROUND_TAB -> FlowlynxIcons.Add
    ContextMenuPolicy.WebContextActionId.OPEN_LINK_SPLIT_VIEW -> FlowlynxIcons.DesktopWindows
    ContextMenuPolicy.WebContextActionId.OPEN_LINK_PRIVATE_TAB -> FlowlynxIcons.ShieldLock
    ContextMenuPolicy.WebContextActionId.COPY_LINK -> FlowlynxIcons.ContentCopy
    ContextMenuPolicy.WebContextActionId.SHARE_LINK -> FlowlynxIcons.Share
    ContextMenuPolicy.WebContextActionId.OPEN_MEDIA_NEW_TAB -> FlowlynxIcons.OpenInNew
    ContextMenuPolicy.WebContextActionId.COPY_MEDIA_LINK -> FlowlynxIcons.ContentCopy
    ContextMenuPolicy.WebContextActionId.SAVE_MEDIA -> FlowlynxIcons.Download
}

private fun iconForTabAction(id: ContextMenuPolicy.TabContextActionId): ImageVector = when (id) {
    ContextMenuPolicy.TabContextActionId.SWITCH_TO_TAB -> FlowlynxIcons.OpenInNew
    ContextMenuPolicy.TabContextActionId.TOGGLE_SPLIT_VIEW -> FlowlynxIcons.DesktopWindows
    ContextMenuPolicy.TabContextActionId.RELOAD_TAB -> FlowlynxIcons.Refresh
    ContextMenuPolicy.TabContextActionId.TOGGLE_PIN -> FlowlynxIcons.PushPin
    ContextMenuPolicy.TabContextActionId.DUPLICATE_TAB -> FlowlynxIcons.Duplicate
    ContextMenuPolicy.TabContextActionId.COPY_TAB_URL -> FlowlynxIcons.ContentCopy
    ContextMenuPolicy.TabContextActionId.MOVE_TO_WORKSPACE -> FlowlynxIcons.DriveFileMove
    ContextMenuPolicy.TabContextActionId.CLOSE_TAB -> FlowlynxIcons.Close
}
