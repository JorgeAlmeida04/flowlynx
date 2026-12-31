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
     * True when [rawUrl] is a search-engine results page (SERP) whose visit
     * carries a search query and must be skipped from Global History so search
     * terms never leak via page titles or clutter history with bare engine rows.
     */
    fun isSearchEngineResultsUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val uri = try {
            java.net.URI(rawUrl.trim())
        } catch (_: Exception) {
            return false
        }
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
        if (scheme != "http" && scheme != "https") return false
        val host = uri.host?.lowercase(Locale.US)?.removePrefix("www.") ?: return false
        val path = uri.rawPath.orEmpty().lowercase(Locale.US)
        val rawQuery = uri.rawQuery.orEmpty()
        val queryKeys = if (rawQuery.isEmpty()) {
            emptySet()
        } else {
            rawQuery.split('&').mapNotNull { part ->
                val eq = part.indexOf('=')
                if (eq <= 0) return@mapNotNull null
                val key = part.substring(0, eq).lowercase(Locale.US)
                val value = part.substring(eq + 1)
                if (value.isNotEmpty()) key else null
            }.toSet()
        }
        return when {
            host == "duckduckgo.com" || host.endsWith(".duckduckgo.com") ->
                "q" in queryKeys || path == "/html" || path == "/html/" || path == "/lite" || path == "/lite/"
            host == "google.com" || host.startsWith("google.") || host.contains(".google.") ->
                path == "/search" || path.startsWith("/search/") || (path == "/m" && "q" in queryKeys) || "q" in queryKeys
            host == "bing.com" || host.endsWith(".bing.com") ->
                path == "/search" || path.endsWith("/search") || "q" in queryKeys
            host == "search.brave.com" ->
                path == "/search" || path.startsWith("/search/") || "q" in queryKeys
            host == "startpage.com" || host.endsWith(".startpage.com") ->
                path.contains("/search") || path.contains("/dsearch") || "q" in queryKeys || "query" in queryKeys
            host == "ecosia.org" || host.endsWith(".ecosia.org") ->
                path == "/search" || path.startsWith("/search/") || "q" in queryKeys
            host == "kagi.com" || host.endsWith(".kagi.com") ->
                path == "/search" || path.startsWith("/search/") || "q" in queryKeys
            host == "qwant.com" || host.endsWith(".qwant.com") ->
                "q" in queryKeys
            host == "search.yahoo.com" || host.endsWith(".search.yahoo.com") ->
                path == "/search" || path.startsWith("/search;") || "p" in queryKeys
            host == "yandex.com" || host.startsWith("yandex.") || host.contains(".yandex.") ->
                path == "/search" || path.startsWith("/search/") || "text" in queryKeys
            host == "mojeek.com" || host.endsWith(".mojeek.com") ->
                path == "/search" || "q" in queryKeys
            host == "perplexity.ai" || host.endsWith(".perplexity.ai") ->
                path == "/search" || path.startsWith("/search/") || "q" in queryKeys
            else -> false
        }
    }

    /**
     * Defense-in-depth check for POST-based or redirected search-engine pages
     * whose titles embed the user's raw search query (e.g. `"foo at DuckDuckGo"`,
     * `"foo - Google Search"`).
     */
    fun isSearchEngineResultsTitle(rawTitle: String?, host: String): Boolean {
        val title = rawTitle?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val normalizedHost = host.lowercase(Locale.US).removePrefix("www.")
        val loweredTitle = title.lowercase(Locale.US)
        return when {
            normalizedHost == "duckduckgo.com" || normalizedHost.endsWith(".duckduckgo.com") ->
                loweredTitle.endsWith(" at duckduckgo")
            normalizedHost == "google.com" || normalizedHost.startsWith("google.") || normalizedHost.contains(".google.") ->
                loweredTitle.endsWith(" - google search") || loweredTitle.endsWith(" - pesquisa google")
            normalizedHost == "bing.com" || normalizedHost.endsWith(".bing.com") ->
                loweredTitle.endsWith(" - search") || loweredTitle.endsWith(" - bing")
            normalizedHost == "search.brave.com" ->
                loweredTitle.endsWith(" - brave search")
            normalizedHost == "startpage.com" || normalizedHost.endsWith(".startpage.com") ->
                loweredTitle.endsWith(" - startpage") || loweredTitle.endsWith(" - startpage.com")
            normalizedHost == "ecosia.org" || normalizedHost.endsWith(".ecosia.org") ->
                loweredTitle.endsWith(" - ecosia")
            normalizedHost == "kagi.com" || normalizedHost.endsWith(".kagi.com") ->
                loweredTitle.endsWith(" - kagi search") || loweredTitle.endsWith(" | kagi search")
            normalizedHost == "qwant.com" || normalizedHost.endsWith(".qwant.com") ->
                loweredTitle.endsWith(" - qwant")
            else -> false
        }
    }

    /**
     * Prepare a sanitized history visit for durable recording, or null when
     * the visit must NOT be recorded (Private Mode, unsafe/internal URL,
     * credential-bearing URL, or search-engine results page).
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
        if (isSearchEngineResultsUrl(rawUrl)) return null
        val sanitizedUrl = SafeNavigationUrl.produce(rawUrl) ?: return null
        val host = SafeNavigationUrl.domainLabel(sanitizedUrl)
        if (host.isBlank()) return null
        if (isSearchEngineResultsTitle(rawTitle, host)) return null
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
     * Sanitize a page title so raw query strings, search-engine query echoes,
     * control characters, or oversized strings never enter Room.
     */
    fun sanitizeTitle(rawTitle: String?, fallbackHost: String): String {
        val cleaned = rawTitle
            ?.replace(Regex("[\\r\\n\\t\\p{Cntrl}]+"), " ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return fallbackHost
        if (isSearchEngineResultsTitle(cleaned, fallbackHost)) {
            return fallbackHost
        }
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
