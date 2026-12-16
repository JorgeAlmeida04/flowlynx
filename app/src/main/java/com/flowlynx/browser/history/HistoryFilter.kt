package com.flowlynx.browser.history

/**
 * Pure-JVM RAM-only domain filter for [HistorySheet].
 *
 * Matches exclusively against sanitized [HistoryInspector.HistoryEntry.domain]
 * labels (never full URLs or query parameters) and preserves each row's
 * [originalIndex] so selection maps back to the exact snapshot position passed
 * to `goToHistoryIndex`.
 */
object HistoryFilter {

    const val MAX_QUERY_LENGTH = 120

    data class FilteredEntry(
        val originalIndex: Int,
        val entry: HistoryInspector.HistoryEntry,
        val displayDomain: String,
        val isCurrent: Boolean,
    )

    /** Trim and cap filter text; kept in RAM only, never logged or persisted. */
    fun sanitizeQuery(raw: String?): String =
        raw?.trim()?.take(MAX_QUERY_LENGTH).orEmpty()

    /**
     * Filter [snapshot] entries by case-insensitive substring match against the
     * sanitized domain label only. Empty query returns all entries in order.
     */
    fun filter(
        snapshot: HistoryInspector.HistorySnapshot,
        rawQuery: String?,
        fallbackDomain: String = "New Tab",
    ): List<FilteredEntry> {
        val query = sanitizeQuery(rawQuery)
        val fallback = fallbackDomain.ifBlank { "New Tab" }
        return snapshot.entries.mapIndexedNotNull { index, entry ->
            val domain = entry.domain.ifBlank { fallback }
            if (query.isNotEmpty() && !domain.contains(query, ignoreCase = true)) {
                null
            } else {
                FilteredEntry(
                    originalIndex = index,
                    entry = entry,
                    displayDomain = domain,
                    isCurrent = index == snapshot.currentIndex,
                )
            }
        }
    }
}
