package com.flowlynx.browser.media

import java.util.UUID

/**
 * Pure-JVM policy for the compact pulsing Active-Media Jump/Mute Chip.
 *
 * Surfaces only when audio/video is actively playing in a background tab
 * (same or different workspace — never the currently visible foreground tab),
 * and strictly redacts Private Tab labels so private titles never bleed into
 * Standard workspaces.
 */
object ActiveMediaChipPolicy {

    const val PRIVATE_CHIP_LABEL = "Private media"
    const val DEFAULT_CHIP_LABEL = "Playing"
    const val MAX_CHIP_LABEL_LENGTH = 26
    const val MAX_WORKSPACE_LABEL_LENGTH = 14

    data class ChipModel(
        val tabId: UUID,
        val workspaceId: UUID,
        val label: String,
        val workspaceLabel: String?,
        val isPrivate: Boolean,
    )

    fun resolveChip(
        snapshot: MediaPlaybackPolicy.MediaSnapshot?,
        visibleTabIds: Set<UUID>,
        activeWorkspaceId: UUID?,
        mediaWorkspaceName: String?,
        isSuppressed: Boolean,
        enabled: Boolean = true,
        dismissedForTabId: UUID? = null,
    ): ChipModel? {
        if (!enabled || isSuppressed || snapshot == null) return null
        if (snapshot.state != MediaPlaybackPolicy.PlaybackState.PLAYING) return null
        if (snapshot.tabId in visibleTabIds) return null
        if (dismissedForTabId != null && dismissedForTabId == snapshot.tabId) return null

        if (snapshot.isPrivate) {
            return ChipModel(
                tabId = snapshot.tabId,
                workspaceId = snapshot.workspaceId,
                label = PRIVATE_CHIP_LABEL,
                workspaceLabel = null,
                isPrivate = true,
            )
        }

        val rawLabel = MediaPlaybackPolicy.sanitizeMetadataText(snapshot.rawTitle)
            ?: MediaPlaybackPolicy.sanitizeMetadataText(snapshot.fallbackPageTitle)
            ?: DEFAULT_CHIP_LABEL
        val label = truncate(rawLabel, MAX_CHIP_LABEL_LENGTH)

        val wsLabel = if (activeWorkspaceId != null && snapshot.workspaceId != activeWorkspaceId) {
            MediaPlaybackPolicy.sanitizeMetadataText(mediaWorkspaceName)
                ?.let { truncate(it, MAX_WORKSPACE_LABEL_LENGTH) }
        } else {
            null
        }

        return ChipModel(
            tabId = snapshot.tabId,
            workspaceId = snapshot.workspaceId,
            label = label,
            workspaceLabel = wsLabel,
            isPrivate = false,
        )
    }

    /** True when the dragged chip center is on the right half of the pane. */
    fun snapToRightEdge(centerXPx: Float, paneWidthPx: Float): Boolean {
        val safeW = paneWidthPx.coerceAtLeast(1f)
        return centerXPx >= safeW / 2f
    }

    /** Clamp chip vertical offset safely within top/bottom margins. */
    fun clampVerticalOffsetPx(
        yPx: Float,
        chipHeightPx: Float,
        paneHeightPx: Float,
        topMarginPx: Float,
        bottomMarginPx: Float,
    ): Float {
        val maxY = (paneHeightPx - chipHeightPx - bottomMarginPx).coerceAtLeast(topMarginPx)
        return yPx.coerceIn(topMarginPx, maxY)
    }

    private fun truncate(text: String, maxLen: Int): String =
        if (text.length <= maxLen) text else text.take(maxLen - 1).trimEnd() + "\u2026"
}
