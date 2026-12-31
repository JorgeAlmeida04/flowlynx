package com.flowlynx.browser.history

import com.flowlynx.browser.storage.SafeNavigationUrl
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Pure-JVM privacy-safe Global Browsing History policy (v1.5.1).
 *
 * - Strictly allows `http`/`https` via [SafeNavigationUrl.produce] (strips
 *   query strings `?…`, fragments `#…`, and rejects credentials/userinfo and
 *   internal schemes like `about:`, `blob:`, `data:`, `javascript:`, `file:`,
 *   `moz-extension:`).
 * - Strictly rejects Private Mode (`isPrivateWorkspace || isPrivateTab`).
 * - Deduplicates rapid consecutive visits to the same sanitized URL within
 *   [DEDUPE_WINDOW_MS].
 * - Enforces bounded retention ([MAX_ENTRIES] = 2,000) so low-RAM devices stay
 *   lean.
 * - Provides RAM-only live filtering and Today / Yesterday / Earlier bucketing.
 */
object GlobalHistoryPolicy {

    const val MAX_ENTRIES: Int = 2_000
    const val MAX_TITLE_LENGTH: Int = 160
    const val MAX_QUERY_LENGTH: Int = 128
    const val DEDUPE_WINDOW_MS: Long = 5 * 60 * 1_000L // 5 minutes

    data class SanitizedVisit(
        val sanitizedUrl: String,
        val host: String,
        val title: String,
        val visitedAtEpochMs: Long,
        val workspaceId: String?,
    )

    data class GlobalHistoryItem(
        val id: String,
        val sanitizedUrl: String,
        val host: String,
        val title: String,
        val visitedAtEpochMs: Long,
        val workspaceId: String?,
    ) {
        val displayTitle: String
            get() = title.ifBlank { host.ifBlank { sanitizedUrl } }
    }

    enum class DateBucket(val label: String) {
        TODAY("Today"),
        YESTERDAY("Yesterday"),
        EARLIER("Earlier"),
    }

    data class HistorySection(
        val bucket: DateBucket,
        val items: List<GlobalHistoryItem>,
    )

    /**
     * Prepare a sanitized history visit for durable recording, or null when
     * the visit must NOT be recorded (Private Mode, unsafe/internal URL, or
     * credential-bearing URL).
     */
    fun prepareVisit(
        rawUrl: String?,
        rawTitle: String?,
        isPrivateWorkspace: Boolean,
        isPrivateTab: Boolean,
        workspaceId: String?,
        nowEpochMs: Long,
    ): SanitizedVisit? {
        if (isPrivateWorkspace || isPrivateTab) return null
        val sanitizedUrl = SafeNavigationUrl.produce(rawUrl) ?: return null
        val host = SafeNavigationUrl.domainLabel(sanitizedUrl)
        if (host.isBlank()) return null
        val title = sanitizeTitle(rawTitle, fallbackHost = host)
        return SanitizedVisit(
            sanitizedUrl = sanitizedUrl,
            host = host,
            title = title,
            visitedAtEpochMs = nowEpochMs.coerceAtLeast(0L),
            workspaceId = workspaceId?.takeIf { it.isNotBlank() },
        )
    }

    /**
     * Sanitize a page title so raw query strings, control characters, or
     * oversized strings never enter Room.
     */
    fun sanitizeTitle(rawTitle: String?, fallbackHost: String): String {
        val cleaned = rawTitle
            ?.replace(Regex("[\\r\\n\\t\\p{Cntrl}]+"), " ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return fallbackHost
        // If Gecko echoes a raw URL with query/fragment as the title before
        // document title loads, strip it through SafeNavigationUrl.
        val lowered = cleaned.lowercase(Locale.US)
        if (lowered.startsWith("http://") || lowered.startsWith("https://")) {
            val safe = SafeNavigationUrl.produce(cleaned)
            if (safe != null) {
                return SafeNavigationUrl.domainLabel(safe).ifBlank { fallbackHost }
            }
            return fallbackHost
        }
        return if (cleaned.length <= MAX_TITLE_LENGTH) cleaned else cleaned.substring(0, MAX_TITLE_LENGTH).trimEnd()
    }

    /**
     * True when [latestExisting] is the same sanitized URL within the rapid
     * deduplication window so the existing row should be updated in place
     * instead of inserting a duplicate row.
     */
    fun shouldDeduplicate(
        latestExisting: GlobalHistoryItem?,
        incomingSanitizedUrl: String,
        incomingEpochMs: Long,
    ): Boolean {
        if (latestExisting == null) return false
        if (latestExisting.sanitizedUrl != incomingSanitizedUrl) return false
        val delta = incomingEpochMs - latestExisting.visitedAtEpochMs
        return delta in 0L..DEDUPE_WINDOW_MS
    }

    /**
     * Compute how many oldest rows must be pruned to keep the table within
     * [maxEntries].
     */
    fun overflowCount(currentCount: Int, maxEntries: Int = MAX_ENTRIES): Int =
        (currentCount - maxEntries.coerceAtLeast(1)).coerceAtLeast(0)

    /** RAM-only case-insensitive filter matching title, host, or sanitized path. */
    fun filter(items: List<GlobalHistoryItem>, query: String): List<GlobalHistoryItem> {
        val needle = query.trim().take(MAX_QUERY_LENGTH).lowercase(Locale.US)
        if (needle.isEmpty()) return items
        return items.filter { item ->
            item.title.lowercase(Locale.US).contains(needle) ||
                item.host.lowercase(Locale.US).contains(needle) ||
                item.sanitizedUrl.lowercase(Locale.US).contains(needle)
        }
    }

    /** Group history items (assumed newest-first) into Today / Yesterday / Earlier. */
    fun groupByDate(
        items: List<GlobalHistoryItem>,
        nowEpochMs: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): List<HistorySection> {
        if (items.isEmpty()) return emptyList()
        val startOfToday = startOfDayEpochMs(nowEpochMs, timeZone)
        val startOfYesterday = startOfDayOffsetEpochMs(nowEpochMs, -1, timeZone)
        val today = mutableListOf<GlobalHistoryItem>()
        val yesterday = mutableListOf<GlobalHistoryItem>()
        val earlier = mutableListOf<GlobalHistoryItem>()
        for (item in items) {
            when {
                item.visitedAtEpochMs >= startOfToday -> today.add(item)
                item.visitedAtEpochMs >= startOfYesterday -> yesterday.add(item)
                else -> earlier.add(item)
            }
        }
        return buildList {
            if (today.isNotEmpty()) add(HistorySection(DateBucket.TODAY, today))
            if (yesterday.isNotEmpty()) add(HistorySection(DateBucket.YESTERDAY, yesterday))
            if (earlier.isNotEmpty()) add(HistorySection(DateBucket.EARLIER, earlier))
        }
    }

    /** Common multi-part public suffixes whose registrable domain sits at `labels.size - 3`. */
    private val MULTI_PART_PUBLIC_SUFFIXES = setOf(
        "co.uk", "org.uk", "ac.uk", "gov.uk",
        "com.br", "org.br", "com.au", "net.au", "org.au",
        "co.jp", "ne.jp", "or.jp", "co.kr", "co.nz", "co.in",
        "com.mx", "com.ar", "com.cn", "com.tw", "com.hk", "com.sg",
        "co.za", "com.tr", "com.es", "com.pt",
    )

    /**
     * Extract a meaningful uppercase initial letter for a hostname avatar,
     * preferring the registrable brand label over subdomains (e.g.
     * `en.wikipedia.org` -> `W`, `news.ycombinator.com` -> `Y`,
     * `www.iana.org` -> `I`, `news.bbc.co.uk` -> `B`).
     */
    fun avatarLetterForHost(rawHost: String?): String? {
        val cleaned = rawHost
            ?.trim()
            ?.substringBefore(':')
            ?.trim('.')
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        val firstChar = cleaned.firstOrNull() ?: return null
        if (!firstChar.isLetterOrDigit()) return null
        val labels = cleaned.split('.').filter { it.isNotEmpty() }
        if (labels.isEmpty()) return null
        // IPv4 addresses or single-label hosts use the first character directly.
        if (labels.size == 1 || labels.all { part -> part.all(Char::isDigit) }) {
            return firstChar.uppercaseChar().toString()
        }
        val brandLabel = when {
            labels.size >= 3 -> {
                val tailTwo = "${labels[labels.size - 2].lowercase(Locale.US)}.${labels[labels.size - 1].lowercase(Locale.US)}"
                if (tailTwo in MULTI_PART_PUBLIC_SUFFIXES) {
                    labels[labels.size - 3]
                } else {
                    labels[labels.size - 2]
                }
            }
            else -> labels[0]
        }
        val letter = brandLabel.firstOrNull { it.isLetterOrDigit() } ?: firstChar
        return letter.uppercaseChar().toString()
    }

    /** Compact relative timestamp label for a history row. */
    fun relativeTimeLabel(visitedAtEpochMs: Long, nowEpochMs: Long): String {
        val deltaMs = (nowEpochMs - visitedAtEpochMs).coerceAtLeast(0L)
        val minutes = deltaMs / 60_000L
        val hours = minutes / 60L
        val days = hours / 24L
        return when {
            minutes < 1L -> "Just now"
            minutes < 60L -> "${minutes}m ago"
            hours < 24L -> "${hours}h ago"
            days == 1L -> "Yesterday"
            days < 30L -> "${days}d ago"
            else -> "${days / 30L}mo ago"
        }
    }

    private fun startOfDayEpochMs(epochMs: Long, timeZone: TimeZone): Long {
        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = epochMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    private fun startOfDayOffsetEpochMs(epochMs: Long, dayOffset: Int, timeZone: TimeZone): Long {
        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = epochMs
            add(Calendar.DAY_OF_YEAR, dayOffset)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }
}
