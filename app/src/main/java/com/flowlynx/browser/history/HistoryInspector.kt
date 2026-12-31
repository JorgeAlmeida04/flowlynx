package com.flowlynx.browser.history

import com.flowlynx.browser.recovery.RecoveryJson
import com.flowlynx.browser.recovery.SessionCheckpointSanitizer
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

    /** Ordered Android Back resolution: editor -> sheet -> fullscreen -> page -> system. */
    enum class BackResolution {
        EXIT_FULLSCREEN,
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
        val history = SessionCheckpointSanitizer.engineHistory(root) ?: return null
        val entries = ArrayList<HistoryEntry>(history.entries.size)
        history.entries.forEachIndexed { offset, raw ->
            extractEntry(raw, offset)?.let { entries.add(it) }
        }
        if (entries.isEmpty()) return HistorySnapshot(emptyList(), 0, history.currentOffset)
        val currentEngineOffset = history.currentOffset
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
     * Build a sanitized chronological snapshot directly from GeckoView's live
     * `HistoryDelegate.HistoryList` URIs and 0-based `currentIndex`.
     * Unsafe/internal entries are omitted from display while preserving exact
     * raw engine offsets so `session.gotoHistoryIndex` always targets the right entry.
     */
    fun fromLiveHistory(
        rawUrls: List<String?>,
        rawCurrentIndex: Int,
    ): HistorySnapshot {
        if (rawUrls.isEmpty()) return HistorySnapshot(emptyList(), 0, 0)
        val entries = ArrayList<HistoryEntry>(rawUrls.size)
        rawUrls.forEachIndexed { offset, rawUrl ->
            val safe = SafeNavigationUrl.produce(rawUrl) ?: return@forEachIndexed
            entries.add(HistoryEntry(safe, SafeNavigationUrl.domainLabel(safe), offset))
        }
        val currentEngineOffset = rawCurrentIndex.coerceIn(0, rawUrls.lastIndex)
        if (entries.isEmpty()) return HistorySnapshot(emptyList(), 0, currentEngineOffset)
        val currentIndex = entries.indexOfLast { it.engineIndex <= currentEngineOffset }
            .let { if (it < 0) 0 else it }
        return HistorySnapshot(entries, currentIndex, currentEngineOffset)
    }

    /**
     * Prefer the live `HistoryDelegate` snapshot when available; fall back to
     * the parsed `latestStateCopy` checkpoint or current-URL-only snapshot.
     *
     * When the best available snapshot is behind a newly committed [currentUrl]
     * (e.g. a debounced checkpoint before `onHistoryStateChange` arrives),
     * reconciles the current position so "This Tab" never omits the active page
     * or mislabels the previous page as current.
     */
    fun preferLiveSnapshot(
        live: HistorySnapshot?,
        parsed: HistorySnapshot?,
        currentUrl: String?,
    ): HistorySnapshot {
        val base = when {
            live != null && live.entries.isNotEmpty() -> live
            parsed != null && parsed.entries.isNotEmpty() -> parsed
            else -> return currentUrlSnapshot(currentUrl)
        }
        val safeCurrent = SafeNavigationUrl.produce(currentUrl) ?: return base
        val currentEntry = base.entries.getOrNull(base.currentIndex)
        if (currentEntry?.url == safeCurrent) return base
        // If the live/parsed stack already contains the current URL (e.g. immediately
        // after Back/Forward before index sync), point to the nearest matching entry.
        val matchingIndex = base.entries.indices
            .filter { base.entries[it].url == safeCurrent }
            .minByOrNull { kotlin.math.abs(it - base.currentIndex) }
        if (matchingIndex != null) {
            return base.copy(
                currentIndex = matchingIndex,
                currentEngineOffset = base.entries[matchingIndex].engineIndex,
            )
        }
        // Otherwise the snapshot lagged behind a forward navigation: truncate any
        // stale forward branch past currentIndex and append the newly committed page.
        val prefix = base.entries.take(base.currentIndex + 1)
        val nextEngineOffset = (base.currentEngineOffset + 1).coerceAtLeast(
            (prefix.lastOrNull()?.engineIndex ?: -1) + 1,
        )
        val updated = prefix + HistoryEntry(
            url = safeCurrent,
            domain = SafeNavigationUrl.domainLabel(safeCurrent),
            engineIndex = nextEngineOffset,
        )
        return HistorySnapshot(
            entries = updated,
            currentIndex = updated.lastIndex,
            currentEngineOffset = nextEngineOffset,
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
        isFullscreen: Boolean = false,
    ): BackResolution = when {
        editorExpanded -> BackResolution.CANCEL_EDITOR
        sheetVisible -> BackResolution.DISMISS_SHEET
        isFullscreen -> BackResolution.EXIT_FULLSCREEN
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
