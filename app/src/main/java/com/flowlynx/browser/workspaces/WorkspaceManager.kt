package com.flowlynx.browser.workspaces

/**
 * Pure-JVM workspace management decisions: validation, reorder math,
 * delete guards, pointer fallback, and fencing. No Android/Gecko types so
 * the management matrix stays unit-testable; `FlowlynxApp` performs the
 * Main-thread session work plus IO cleanup itself.
 *
 * - Names: nonempty trimmed label, at most [MAX_NAME_LENGTH] chars.
 * - Emoji: optional; when present exactly one emoji (no whitespace,
 *   at most two code points to cover a base plus variation selector).
 * - Deletes: the last standard workspace is always blocked, including
 *   under concurrent commands serialized through the coordinator gate.
 * - Private state is never durably written ([allowsPrivateDurableWrite]).
 */
object WorkspaceManager {

    const val MAX_NAME_LENGTH: Int = 50

    const val ERROR_BLANK_NAME: String = "Enter a workspace name"
    const val ERROR_NAME_TOO_LONG: String = "Keep the name under 50 characters"
    const val ERROR_BAD_EMOJI: String = "Use a single emoji or leave it empty"

    /** Null means valid; otherwise an accessible error string. Nothing is saved on error. */
    fun validateName(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ERROR_BLANK_NAME
        if (trimmed.length > MAX_NAME_LENGTH) return ERROR_NAME_TOO_LONG
        return null
    }

    /** Null means valid (empty is allowed: no emoji). Otherwise an accessible error. */
    fun validateEmoji(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed.any { it.isWhitespace() }) return ERROR_BAD_EMOJI
        if (trimmed.length > 8) return ERROR_BAD_EMOJI
        // Exactly one emoji: drop variation selectors and skin-tone
        // modifiers (so the built-in ☠️ default validates), then require a
        // single remaining code point. ZWJ sequences count as more than one.
        val kept = ArrayList<Int>()
        var i = 0
        while (i < trimmed.length) {
            val codePoint = Character.codePointAt(trimmed, i)
            if (codePoint != 0xFE0E && codePoint != 0xFE0F &&
                codePoint !in 0x1F3FB..0x1F3FF
            ) {
                kept.add(codePoint)
            }
            i += Character.charCount(codePoint)
        }
        if (kept.size != 1) return ERROR_BAD_EMOJI
        // A lone ASCII letter/digit is a label, not an emoji.
        val only = kept[0]
        if (only < 0x80 && only.toChar().isLetterOrDigit()) return ERROR_BAD_EMOJI
        return null
    }

    /** First error for the pair, or null when both validate. */
    fun validateWorkspaceInput(name: String?, emoji: String?): String? =
        validateName(name) ?: validateEmoji(emoji)

    fun sanitizedName(raw: String?): String = raw?.trim().orEmpty()

    fun sanitizedEmoji(raw: String?): String = raw?.trim().orEmpty()

    /** Deleting the last standard workspace is always blocked. */
    fun shouldBlockDelete(workspaceCount: Int): Boolean = workspaceCount <= 1

    /** Stable move of workspace order; out-of-range input returns the original order. */
    fun reorderStable(ids: List<String>, fromIndex: Int, toIndex: Int): List<String> {
        if (fromIndex !in ids.indices || toIndex !in ids.indices) return ids
        if (fromIndex == toIndex) return ids
        val mutable = ids.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        return mutable
    }

    /**
     * First-by-order fallback after a confirmed delete: the first remaining
     * id in order, or null when nothing remains (empty state).
     */
    fun nextSelectionAfterDelete(orderedIds: List<String>, deletedId: String): String? =
        orderedIds.firstOrNull { it != deletedId }

    /** Workspace tombstones hide ids before exposure; failures stay hidden for retry. */
    fun applyWorkspaceMarkerReplay(orderedIds: List<String>, markerIds: Set<String>): List<String> =
        orderedIds.filterNot { it in markerIds }

    /** Private state is never written to durable storage. */
    fun allowsPrivateDurableWrite(isPrivate: Boolean): Boolean = !isPrivate
}
