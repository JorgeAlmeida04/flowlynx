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
    const val ERROR_BAD_THEME: String = "Use System or a valid color like #7B2CBF"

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

    /** Null means a valid theme (`system`, `#RRGGBB`, or `tri:#RRGGBB,#RRGGBB,#RRGGBB`). */
    fun validateTheme(raw: String?): String? {
        if (WorkspaceTheme.isValidTheme(raw)) return null
        return ERROR_BAD_THEME
    }

    /** Full editor validation: name + emoji + theme. Nothing saves on error. */
    fun validateWorkspaceInputWithTheme(name: String?, emoji: String?, theme: String?): String? =
        validateWorkspaceInput(name, emoji) ?: validateTheme(theme)

    /** `system` for inherited/blank, uppercase `#RRGGBB` for valid tints. */
    fun sanitizeTheme(raw: String?): String = WorkspaceTheme.sanitizeTheme(raw)

    /**
     * Pure tint status for the editor preview + TalkBack: identity plus
     * measured light/dark ratios with Pass/Fail. State never relies on color
     * alone (ratios and Fail wording are always present).
     */
    fun themeStatusLabel(theme: String?, isDark: Boolean): String {
        val identity = when {
            WorkspaceTheme.isSystemTheme(theme) -> "System theme"
            WorkspaceTheme.isTriColor(theme) -> "Custom 3-color palette"
            WorkspaceTheme.presetLabel(theme) != null ->
                "${WorkspaceTheme.presetLabel(theme)} (${WorkspaceTheme.sanitizeTheme(theme)})"
            else -> "Custom tint ${WorkspaceTheme.sanitizeTheme(theme)}"
        }
        val mode = if (isDark) "dark" else "light"
        return "$identity · $mode · ${WorkspaceTheme.statusLabel(theme, isDark)}"
    }

    /** Pure TalkBack description for the tint editor controls. */
    fun themeEditorDescription(theme: String?, isDark: Boolean): String =
        "Workspace tint. ${themeStatusLabel(theme, isDark)}. " +
            "Failing contrast blocks saving until Auto-Fix passes."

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

    /** Last-standard-workspace guard is standard-scoped: private closes are always allowed. */
    fun shouldBlockStandardDelete(standardCount: Int): Boolean = standardCount <= 1

    /** Private workspaces close explicitly with no durable guard; always allowed. */
    fun canClosePrivateWorkspace(): Boolean = true

    /**
     * In-place standard/private conversion is forbidden: an existing row can
     * never change privacy class. True means the requested conversion must
     * be blocked (caller must create a new workspace instead).
     */
    fun shouldBlockPrivacyConversion(fromIsPrivate: Boolean, toIsPrivate: Boolean): Boolean =
        fromIsPrivate != toIsPrivate

    /** Graphite-purple private identity plus lifetime notice for distinct chrome. */
    const val PRIVATE_BADGE: String = "private"
    const val STANDARD_BADGE: String = "standard"
    const val PRIVATE_LIFETIME_NOTICE: String =
        "Private workspace — tabs exist only in memory and disappear when closed."

    // --- RAM-only snapshot projection (pure-JVM). ---
    //
    // `FlowlynxApp.persistMetadataSnapshot` delegates its privacy filtering
    // here so the mixed-fixture matrix proves private workspaces, tabs, and
    // pointers never reach the durable projection. Pending holds (`hidden`)
    // stay excluded through the same projection.

    data class SnapshotTabInput(
        val stableId: String,
        val safeUrl: String,
        val domainLabel: String,
        val isPrivate: Boolean,
        val hidden: Boolean,
    )

    data class SnapshotWorkspaceInput(
        val id: String,
        val name: String,
        val emoji: String,
        val theme: String = WorkspaceTheme.THEME_SYSTEM,
        val sortOrder: Int,
        val isPrivate: Boolean,
        val tabs: List<SnapshotTabInput>,
        val activeTabStableId: String?,
        val activeTabIsPrivate: Boolean,
    )

    data class SnapshotTabOutput(
        val safeUrl: String,
        val domainLabel: String,
        val stableId: String,
    )

    data class SnapshotWorkspaceOutput(
        val id: String,
        val name: String,
        val emoji: String,
        val theme: String = WorkspaceTheme.THEME_SYSTEM,
        val sortOrder: Int,
        val tabs: List<SnapshotTabOutput>,
        val activeTabStableId: String?,
    )

    /**
     * Durable projection: standard workspaces only, with hidden and private
     * tabs removed. The returned active pointer is null when the active
     * workspace is private, so the last-standard pointer stays unchanged.
     */
    fun projectStandardSnapshot(
        inputs: List<SnapshotWorkspaceInput>,
        activeWorkspaceId: String?,
        activeWorkspaceIsPrivate: Boolean,
    ): Pair<List<SnapshotWorkspaceOutput>, String?> {
        val persisted = inputs.filterNot { it.isPrivate }.map { ws ->
            SnapshotWorkspaceOutput(
                id = ws.id,
                name = ws.name,
                emoji = ws.emoji,
                theme = WorkspaceTheme.sanitizeTheme(ws.theme),
                sortOrder = ws.sortOrder,
                tabs = ws.tabs.filterNot { it.hidden || it.isPrivate }
                    .map { SnapshotTabOutput(it.safeUrl, it.domainLabel, it.stableId) },
                activeTabStableId = ws.activeTabStableId?.takeIf { !ws.activeTabIsPrivate },
            )
        }
        return persisted to activeWorkspaceId?.takeIf { !activeWorkspaceIsPrivate }
    }

    /**
     * Per-workspace selected-tab index with stale-index clamping: an empty
     * list resolves to 0 (zero sessions, URL entry usable); a stale stored
     * index clamps to the nearest valid position so each workspace keeps
     * its own selection without leaking another workspace's pointer.
     */
    fun resolveWorkspaceTabIndex(tabCount: Int, storedIndex: Int): Int {
        if (tabCount <= 0) return 0
        return storedIndex.coerceIn(0, tabCount - 1)
    }

    /**
     * Honest switch-target state for selection surfaces (pure-JVM so sheet
     * labels stay unit-testable): resident targets are Active, empty targets
     * are Empty, suspended targets carry Will-restore/Will-reload treatment,
     * otherwise plain Suspended. Never promises complete load or form/query
     * recovery.
     */
    fun workspaceTargetState(
        hasTab: Boolean,
        hasSession: Boolean,
        quality: com.flowlynx.browser.recovery.RecoveryQuality?,
    ): String = when {
        !hasTab -> "Empty"
        hasSession -> "Active"
        quality == com.flowlynx.browser.recovery.RecoveryQuality.CHECKPOINT -> "Suspended — Will restore"
        quality == com.flowlynx.browser.recovery.RecoveryQuality.RELOAD_ONLY -> "Suspended — Will reload"
        else -> "Suspended"
    }

    /** Data-only snapshot for one sheet row; no Android/Gecko types. */
    data class SheetRowData(
        val name: String,
        val emoji: String,
        val visibleTabCount: Int,
        val isPrivate: Boolean,
        val isSelected: Boolean,
        val hasTab: Boolean,
        val hasSession: Boolean,
        val quality: com.flowlynx.browser.recovery.RecoveryQuality?,
    )

    /**
     * Pure row label: identity + count + privacy + selection + honest target
     * state. The sheet delegates here so labels stay unit-testable.
     */
    fun sheetRowLabel(data: SheetRowData): String {
        val selected = if (data.isSelected) "selected" else "not selected"
        val emoji = data.emoji.ifEmpty { "•" }
        val name = data.name.ifEmpty { "Untitled" }
        val type = if (data.isPrivate) PRIVATE_BADGE else STANDARD_BADGE
        val lock = if (data.isPrivate) "\uD83D\uDD12 " else ""
        val state = workspaceTargetState(data.hasTab, data.hasSession, data.quality)
        return "$lock$emoji $name · ${data.visibleTabCount} tabs · $type · $selected · $state"
    }

    /**
     * Pure TalkBack description for the row select button. The sheet
     * delegates here so descriptions stay unit-testable.
     */
    fun sheetSelectDescription(data: SheetRowData, label: String): String {
        val state = workspaceTargetState(data.hasTab, data.hasSession, data.quality)
        return if (data.isSelected) "Selected workspace $label, $state"
        else "Switch to workspace $label, $state"
    }

    // --- Move eligibility + shared-pin projection (story 2.5, pure-JVM). ---
    //
    // Eligible Move destinations exclude the source workspace and exclude
    // private-to-standard targets. Unsafe URLs (no safe fallback) are blocked
    // with a copy-free readable reason. Shared pins are structural access to
    // the original standard tab, never a duplicate tab/session.

    /** In-sheet account/reset notice shown above the destination list. */
    const val MOVE_RESET_NOTICE: String =
        "This page will reopen using the destination workspace's account. " +
            "History, scroll position and form inputs will reset; the current address is kept."

    const val MOVE_BLOCK_SAME_WORKSPACE: String = "Already in this workspace"
    const val MOVE_BLOCK_PRIVATE_TO_STANDARD: String =
        "Private tabs cannot move to a standard workspace"
    const val MOVE_BLOCK_UNSAFE_URL: String =
        "This page cannot be moved: no safe web address to reopen."

    /** Pre-commit failure text; source remains available. No browsing data. */
    const val MOVE_FAILED_MESSAGE: String = "Tab could not be moved. Try again."

    data class MoveDestinationInput(
        val id: String,
        val name: String,
        val emoji: String,
        val isPrivate: Boolean,
    )

    /**
     * Copy-free block reason for one destination, or null when eligible.
     * Order: same-workspace, private-to-standard, unsafe URL.
     */
    fun moveBlockReason(
        sameWorkspace: Boolean,
        sourceIsPrivate: Boolean,
        destIsPrivate: Boolean,
        hasSafeUrl: Boolean,
    ): String? = when {
        sameWorkspace -> MOVE_BLOCK_SAME_WORKSPACE
        sourceIsPrivate && !destIsPrivate -> MOVE_BLOCK_PRIVATE_TO_STANDARD
        !hasSafeUrl -> MOVE_BLOCK_UNSAFE_URL
        else -> null
    }

    /** Eligible destinations for one source tab. */
    fun eligibleMoveDestinations(
        sourceWorkspaceId: String,
        sourceIsPrivate: Boolean,
        hasSafeUrl: Boolean,
        candidates: List<MoveDestinationInput>,
    ): List<MoveDestinationInput> = candidates.filter {
        moveBlockReason(
            sameWorkspace = it.id == sourceWorkspaceId,
            sourceIsPrivate = sourceIsPrivate,
            destIsPrivate = it.isPrivate,
            hasSafeUrl = hasSafeUrl,
        ) == null
    }

    /** Count-only batch summary; never includes browsing data. */
    fun batchMoveSummary(succeeded: Int, failed: Int): String = when {
        succeeded > 0 && failed == 0 ->
            if (succeeded == 1) "Moved 1 tab" else "Moved $succeeded tabs"
        succeeded == 0 && failed > 0 ->
            if (failed == 1) "1 tab could not be moved" else "$failed tabs could not be moved"
        else -> "Moved $succeeded tabs, $failed could not be moved"
    }

    data class SharedPinTabInput(
        val tabId: String,
        val domainLabel: String,
        val ownerWorkspaceId: String,
        val ownerName: String,
        val isPrivate: Boolean,
        val hidden: Boolean,
        val isSharedPinned: Boolean,
    )

    data class SharedPinEntry(
        val tabId: String,
        val domainLabel: String,
        val ownerWorkspaceId: String,
        val ownerName: String,
    )

    /**
     * Shared Pinned section projection: pinned standard tabs only, hidden and
     * private entries excluded, never shown in private workspaces. Derived
     * from current owner metadata after marker replay; adds no ownership.
     */
    fun projectSharedPins(
        inputs: List<SharedPinTabInput>,
        activeWorkspaceIsPrivate: Boolean,
    ): List<SharedPinEntry> {
        if (activeWorkspaceIsPrivate) return emptyList()
        return inputs
            .filter { it.isSharedPinned && !it.isPrivate && !it.hidden }
            .map {
                SharedPinEntry(
                    tabId = it.tabId,
                    domainLabel = it.domainLabel.ifEmpty { "New Tab" },
                    ownerWorkspaceId = it.ownerWorkspaceId,
                    ownerName = it.ownerName.ifEmpty { "Untitled" },
                )
            }
    }

    /** Shared-pin row label: domain plus owning workspace. No URLs. */
    fun sharedPinLabel(entry: SharedPinEntry): String =
        "${entry.domainLabel} · ${entry.ownerName}"

    /** Private tabs cannot be shared-pinned. */
    fun canSharePin(isPrivate: Boolean): Boolean = !isPrivate
}
