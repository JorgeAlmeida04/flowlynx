package com.flowlynx.browser.menu

import com.flowlynx.browser.storage.ExternalIntentRouting
import com.flowlynx.browser.storage.SafeNavigationUrl

/**
 * Pure-JVM unified context menu policy for both web-page elements
 * (mouse right-click + touch long-press via GeckoView `onContextMenu`)
 * and Zen Sidebar tab rows (mouse right-click + touch long-press).
 *
 * Kept strictly free of Android/Gecko dependencies so URL safety,
 * private-workspace isolation, and menu composition are unit-tested.
 */
object ContextMenuPolicy {

    enum class MediaKind {
        NONE,
        IMAGE,
        VIDEO,
        AUDIO,
    }

    enum class WebContextActionId {
        OPEN_LINK_NEW_TAB,
        OPEN_LINK_BACKGROUND_TAB,
        OPEN_LINK_SPLIT_VIEW,
        OPEN_LINK_PRIVATE_TAB,
        COPY_LINK,
        SHARE_LINK,
        OPEN_MEDIA_NEW_TAB,
        COPY_MEDIA_LINK,
        SAVE_MEDIA,
    }

    enum class TabContextActionId {
        SWITCH_TO_TAB,
        TOGGLE_SPLIT_VIEW,
        RELOAD_TAB,
        TOGGLE_PIN,
        DUPLICATE_TAB,
        COPY_TAB_URL,
        MOVE_TO_WORKSPACE,
        CLOSE_TAB,
    }

    data class WebContextTarget(
        val linkUrl: String?,
        val mediaUrl: String?,
        val mediaKind: MediaKind = MediaKind.NONE,
        val title: String? = null,
        val isPrivateWorkspace: Boolean = false,
        val canOpenInSplit: Boolean = false,
    )

    data class ContextAction<T>(
        val id: T,
        val label: String,
        val destructive: Boolean = false,
    )

    data class WebContextMenuModel(
        val headerTitle: String,
        val headerDomain: String,
        val validatedLinkUrl: String?,
        val validatedMediaUrl: String?,
        val mediaKind: MediaKind,
        val actions: List<ContextAction<WebContextActionId>>,
    )

    data class TabContextTarget(
        val tabId: String,
        val fullIndex: Int,
        val title: String,
        val domain: String,
        val isSelected: Boolean,
        val isPinned: Boolean,
        val isPrivateWorkspace: Boolean,
        val hasSafeUrl: Boolean,
        val canReload: Boolean,
        val canOpenInSplit: Boolean = false,
        val isInSplitView: Boolean = false,
    )

    data class TabContextMenuModel(
        val tabId: String,
        val fullIndex: Int,
        val headerTitle: String,
        val headerDomain: String,
        val actions: List<ContextAction<TabContextActionId>>,
    )

    /**
     * Build a safe web-page context menu model.
     *
     * Rejects unsafe schemes (`javascript:`, `file:`, `data:`, etc.). Returns null
     * when neither link nor media resolves to a valid HTTP(S) destination.
     * Header labels expose domain-only (never raw query strings or credentials).
     * Private workspaces omit OS-level Save/Download actions to avoid leaking URLs
     * to Android DownloadManager history.
     */
    fun buildWebMenu(target: WebContextTarget): WebContextMenuModel? {
        val validLink = target.linkUrl?.let { ExternalIntentRouting.validateExternalUrl(it) }
        val validMedia = if (target.mediaKind != MediaKind.NONE) {
            target.mediaUrl?.let { ExternalIntentRouting.validateExternalUrl(it) }
        } else {
            null
        }
        if (validLink == null && validMedia == null) return null

        val primaryUrl = validLink ?: validMedia!!
        val safePrimary = SafeNavigationUrl.produce(primaryUrl)
        val domain = safePrimary?.let { SafeNavigationUrl.domainLabel(it) }.orEmpty()
        val mediaNoun = when (target.mediaKind) {
            MediaKind.IMAGE -> "image"
            MediaKind.VIDEO -> "video"
            MediaKind.AUDIO -> "audio"
            MediaKind.NONE -> "media"
        }
        val cleanTitle = target.title?.trim()?.takeIf { it.isNotBlank() && !it.startsWith("http", ignoreCase = true) }
        val headerTitle = cleanTitle
            ?: domain.ifBlank { if (validLink != null) "Link" else mediaNoun.replaceFirstChar { it.uppercase() } }

        val actions = buildList {
            if (validLink != null) {
                add(ContextAction(WebContextActionId.OPEN_LINK_NEW_TAB, "Open link in new tab"))
                add(ContextAction(WebContextActionId.OPEN_LINK_BACKGROUND_TAB, "Open in background tab"))
                if (target.canOpenInSplit) {
                    add(ContextAction(WebContextActionId.OPEN_LINK_SPLIT_VIEW, "Open link in split view"))
                }
                if (!target.isPrivateWorkspace) {
                    add(ContextAction(WebContextActionId.OPEN_LINK_PRIVATE_TAB, "Open in private tab"))
                }
                add(ContextAction(WebContextActionId.COPY_LINK, "Copy link address"))
                if (!target.isPrivateWorkspace) {
                    add(ContextAction(WebContextActionId.SHARE_LINK, "Share link"))
                }
            }
            if (validMedia != null) {
                add(ContextAction(WebContextActionId.OPEN_MEDIA_NEW_TAB, "Open $mediaNoun in new tab"))
                add(ContextAction(WebContextActionId.COPY_MEDIA_LINK, "Copy $mediaNoun address"))
                if (!target.isPrivateWorkspace) {
                    add(ContextAction(WebContextActionId.SAVE_MEDIA, "Save $mediaNoun"))
                }
            }
        }

        return WebContextMenuModel(
            headerTitle = headerTitle,
            headerDomain = domain,
            validatedLinkUrl = validLink,
            validatedMediaUrl = validMedia,
            mediaKind = target.mediaKind,
            actions = actions,
        )
    }

    /**
     * Build a Zen Sidebar tab context menu model.
     *
     * Private workspaces omit Shared Pin and Move-to-Workspace actions to
     * preserve strict workspace/privacy isolation.
     */
    fun buildTabMenu(target: TabContextTarget): TabContextMenuModel {
        val headerTitle = target.title.trim().ifBlank {
            target.domain.ifBlank { "New Tab" }
        }
        val actions = buildList {
            if (!target.isSelected) {
                add(ContextAction(TabContextActionId.SWITCH_TO_TAB, "Switch to tab"))
            }
            if (target.isInSplitView) {
                add(ContextAction(TabContextActionId.TOGGLE_SPLIT_VIEW, "Remove from split view"))
            } else if (target.canOpenInSplit && !target.isSelected) {
                add(ContextAction(TabContextActionId.TOGGLE_SPLIT_VIEW, "Open in split view"))
            }
            if (target.canReload) {
                add(ContextAction(TabContextActionId.RELOAD_TAB, "Reload tab"))
            }
            if (!target.isPrivateWorkspace) {
                add(
                    ContextAction(
                        id = TabContextActionId.TOGGLE_PIN,
                        label = if (target.isPinned) "Unpin tab" else "Pin tab",
                    ),
                )
            }
            if (target.hasSafeUrl) {
                add(ContextAction(TabContextActionId.DUPLICATE_TAB, "Duplicate tab"))
                add(ContextAction(TabContextActionId.COPY_TAB_URL, "Copy page URL"))
            }
            if (!target.isPrivateWorkspace && target.hasSafeUrl) {
                add(ContextAction(TabContextActionId.MOVE_TO_WORKSPACE, "Move to workspace…"))
            }
            add(ContextAction(TabContextActionId.CLOSE_TAB, "Close tab", destructive = true))
        }
        return TabContextMenuModel(
            tabId = target.tabId,
            fullIndex = target.fullIndex,
            headerTitle = headerTitle,
            headerDomain = target.domain,
            actions = actions,
        )
    }

    /**
     * Clamp an anchored desktop popover top-left inside the window bounds with [marginPx].
     */
    fun clampPopoverPosition(
        anchorXPx: Float,
        anchorYPx: Float,
        menuWidthPx: Float,
        menuHeightPx: Float,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        marginPx: Float,
    ): Pair<Float, Float> {
        val safeW = viewportWidthPx.coerceAtLeast(1f)
        val safeH = viewportHeightPx.coerceAtLeast(1f)
        val safeMargin = marginPx.coerceAtLeast(0f)
        val maxX = (safeW - menuWidthPx - safeMargin).coerceAtLeast(safeMargin)
        val maxY = (safeH - menuHeightPx - safeMargin).coerceAtLeast(safeMargin)
        val x = if (anchorXPx.isFinite()) anchorXPx.coerceIn(safeMargin, maxX) else safeMargin
        val y = if (anchorYPx.isFinite()) anchorYPx.coerceIn(safeMargin, maxY) else safeMargin
        return x to y
    }
}
