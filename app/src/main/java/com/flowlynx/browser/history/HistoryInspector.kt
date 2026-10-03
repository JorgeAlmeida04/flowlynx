package com.flowlynx.browser.history

import com.flowlynx.browser.recovery.RecoveryJson
import com.flowlynx.browser.storage.SafeNavigationUrl

/**
 * Pure-JVM history inspection for spec 3.4 (no Android/Gecko deps).
 *
 * Entries come from a sanitized in-memory parse of the engine
 * `latestStateCopy`: only [SafeNavigationUrl]-allowed safe URLs with domain
 * labels (no query/fragment/userinfo/form data), mirroring the
 * `SessionCheckpointSanitizer` allowlist so the sheet can never show what
 * recovery would not restore. History text stays volatile (never persisted).
 */
object HistoryInspector {

    /**
     * One sanitized chronological history row: safe URL + domain label only.
     * [engineIndex] is the raw engine offset (omitted unsafe entries still
     * count), so step deltas computed from it match the engine's own history.
     */
    data class HistoryEntry(
        val url: String,
        val domain: String,
        val engineIndex: Int,
    )

    /**
     * Sanitized chronological entries plus the current position.
     * [currentIndex] is the displayed-list position (row marking);
     * [currentEngineOffset] is the raw engine offset navigation starts from.
     */
    data class HistorySnapshot(
        val entries: List<HistoryEntry>,
        val currentIndex: Int,
        val currentEngineOffset: Int = 0,
    ) {
        val isEmpty: Boolean get() = entries.isEmpty()
    }

    /** Ordered Android Back resolution: editor -> sheet -> page -> system. */
    enum class BackResolution {
        CANCEL_EDITOR,
        DISMISS_SHEET,
        GO_BACK,
        SYSTEM,
    }

    /**
     * Parse one chronological snapshot from an in-memory engine state copy.
     * Unsafe entries are omitted from display but still count toward raw
     * engine offsets; parse failure yields null so callers fall back via
     * [resolveSnapshot]. The current engine offset is coerced into raw range
     * (missing means the last raw entry); the displayed current position is
     * the last safe entry at or before it.
     */
    fun parseSnapshot(rawState: String?): HistorySnapshot? {
        if (rawState.isNullOrBlank()) return null
        val parsed = try {
            RecoveryJson.parse(rawState)
        } catch (_: Exception) {
            return null
        }
        @Suppress("UNCHECKED_CAST")
        val root = parsed as? Map<String, Any?> ?: return null
        val rawHistory = root["history"] ?: root["entries"] ?: root["items"]
        if (rawHistory !is List<*>) return null
        val entries = ArrayList<HistoryEntry>(rawHistory.size)
        rawHistory.forEachIndexed { engineIndex, raw ->
            extractEntry(raw, engineIndex)?.let { entries.add(it) }
        }
        if (entries.isEmpty()) return HistorySnapshot(emptyList(), 0, 0)
        val rawIndex = root["currentIndex"] ?: root["index"] ?: root["activeIndex"]
        val requested = when (rawIndex) {
            is Number -> rawIndex.toInt()
            is String -> rawIndex.toIntOrNull()
            null -> null
            else -> null
        }
        val currentEngineOffset = requested?.coerceIn(0, rawHistory.lastIndex)
            ?: rawHistory.lastIndex
        val currentIndex = entries.indexOfLast { it.engineIndex <= currentEngineOffset }
            .let { if (it < 0) 0 else it }
        return HistorySnapshot(entries, currentIndex, currentEngineOffset)
    }

    /** Current-URL-only fallback for reload-only tabs (no engine history). */
    fun currentUrlSnapshot(currentUrl: String?): HistorySnapshot {
        val safe = SafeNavigationUrl.produce(currentUrl)
            ?: return HistorySnapshot(emptyList(), 0, 0)
        return HistorySnapshot(
            entries = listOf(HistoryEntry(safe, SafeNavigationUrl.domainLabel(safe), 0)),
            currentIndex = 0,
            currentEngineOffset = 0,
        )
    }

    /**
     * Pure fallback selection for the history sheet: a non-empty parsed
     * snapshot wins; otherwise the current-URL-only sheet (empty when the
     * current URL is unsafe/absent).
     */
    fun resolveSnapshot(parsed: HistorySnapshot?, currentUrl: String?): HistorySnapshot {
        if (parsed != null && parsed.entries.isNotEmpty()) return parsed
        return currentUrlSnapshot(currentUrl)
    }

    /**
     * Signed step count between raw engine offsets (negative = goBack,
     * positive = goForward, zero = no-op). Callers resolve displayed rows to
     * engine offsets first, so omitted unsafe entries still step correctly.
     */
    fun stepsDelta(fromEngineOffset: Int, toEngineOffset: Int): Int =
        toEngineOffset - fromEngineOffset

    /**
     * Single ordered Android Back resolution. Cancelled Predictive Back is
     * never delivered here, so every committed press resolves to exactly one
     * owner; [SYSTEM] leaves Back to Android (leave/background).
     */
    fun resolveBack(
        editorExpanded: Boolean,
        sheetVisible: Boolean,
        canGoBack: Boolean,
    ): BackResolution = when {
        editorExpanded -> BackResolution.CANCEL_EDITOR
        sheetVisible -> BackResolution.DISMISS_SHEET
        canGoBack -> BackResolution.GO_BACK
        else -> BackResolution.SYSTEM
    }

    private fun extractEntry(raw: Any?, engineIndex: Int): HistoryEntry? {
        if (raw !is Map<*, *>) return null
        @Suppress("UNCHECKED_CAST")
        val map = raw as Map<String, Any?>
        val rawUrl = (map["url"] as? String) ?: (map["uri"] as? String)
        val safe = SafeNavigationUrl.produce(rawUrl) ?: return null
        return HistoryEntry(safe, SafeNavigationUrl.domainLabel(safe), engineIndex)
    }
}
