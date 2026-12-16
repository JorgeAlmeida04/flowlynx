package com.flowlynx.browser.extensions

import java.net.URI
import java.net.URLEncoder
import java.util.Locale

/**
 * Pure-JVM Mozilla Add-ons (AMO v5) store client helpers & parser.
 *
 * Strictly RAM-only, no Android or GeckoView imports so every rule stays unit-testable.
 * Every remote `.xpi` URL is verified through [ExtensionInstaller.validateRemoteXpiUrl]
 * and every icon URL is validated as strict HTTPS before entering the UI.
 */
object AmoExtensionStore {

    const val AMO_API_BASE = "https://addons.mozilla.org/api/v5/addons/search/"
    const val DEFAULT_PAGE_SIZE = 20
    const val MAX_SUMMARY_LENGTH = 160
    const val MAX_QUERY_LENGTH = 100

    data class StoreExtensionItem(
        val id: String,
        val slug: String,
        val name: String,
        val summary: String,
        val version: String,
        val iconUrl: String?,
        val xpiUrl: String,
        val averageRating: Double = 0.0,
        val dailyUsers: Long = 0L,
        val isBundledUblock: Boolean = false,
    )

    /**
     * Curated Android-compatible starter extensions backed by real official
     * Mozilla Add-ons `.xpi` download URLs (plus Flowlynx's bundled offline
     * uBlock Origin). Used immediately while live AMO search loads or when offline.
     */
    val curatedFallback: List<StoreExtensionItem> = listOf(
        StoreExtensionItem(
            id = ExtensionInstaller.UBLOCK_EXTENSION_ID,
            slug = "ublock-origin",
            name = "uBlock Origin",
            summary = "Fast, lightweight wide-spectrum content and tracker blocker. Bundled for instant offline install.",
            version = "Bundled",
            iconUrl = "https://addons.mozilla.org/user-media/addon_icons/607/607454-64.png",
            xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi",
            averageRating = 4.9,
            dailyUsers = 9_500_000L,
            isBundledUblock = true,
        ),
        StoreExtensionItem(
            id = "addon@darkreader.org",
            slug = "darkreader",
            name = "Dark Reader",
            summary = "Dark mode for every website. Inverts bright colors to high contrast for comfortable night reading.",
            version = "Latest",
            iconUrl = "https://addons.mozilla.org/user-media/addon_icons/855/855413-64.png",
            xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/darkreader/latest.xpi",
            averageRating = 4.7,
            dailyUsers = 1_800_000L,
        ),
        StoreExtensionItem(
            id = "jid1-MnnxcxisBPnSXQ@jetpack",
            slug = "privacy-badger17",
            name = "Privacy Badger",
            summary = "Automatically learns to block invisible trackers from EFF as you browse.",
            version = "Latest",
            iconUrl = "https://addons.mozilla.org/user-media/addon_icons/506/506646-64.png",
            xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/privacy-badger17/latest.xpi",
            averageRating = 4.7,
            dailyUsers = 950_000L,
        ),
        StoreExtensionItem(
            id = "{446900e4-71c2-419f-a6a7-df9c091e268b}",
            slug = "bitwarden-password-manager",
            name = "Bitwarden Password Manager",
            summary = "Open-source password manager for storing and autofilling logins across devices.",
            version = "Latest",
            iconUrl = "https://addons.mozilla.org/user-media/addon_icons/735/735894-64.png",
            xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/bitwarden-password-manager/latest.xpi",
            averageRating = 4.8,
            dailyUsers = 1_200_000L,
        ),
        StoreExtensionItem(
            id = "sponsorBlocker@ajay.app",
            slug = "sponsorblock",
            name = "SponsorBlock for YouTube",
            summary = "Skip sponsorships, intros, outros, and subscription reminders on YouTube videos.",
            version = "Latest",
            iconUrl = "https://addons.mozilla.org/user-media/addon_icons/2590/2590937-64.png",
            xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/sponsorblock/latest.xpi",
            averageRating = 4.9,
            dailyUsers = 780_000L,
        ),
        StoreExtensionItem(
            id = "{74145f27-f039-47ce-a470-a662b129930a}",
            slug = "clearurls",
            name = "ClearURLs",
            summary = "Automatically removes tracking parameters from web links to protect your privacy.",
            version = "Latest",
            iconUrl = "https://addons.mozilla.org/user-media/addon_icons/818/818661-64.png",
            xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/clearurls/latest.xpi",
            averageRating = 4.8,
            dailyUsers = 420_000L,
        ),
        StoreExtensionItem(
            id = "jid1-BoFifL9Vbdl2zQ@jetpack",
            slug = "decentraleyes",
            name = "Decentraleyes",
            summary = "Protects you against tracking through centralized CDN delivery by serving common libraries locally.",
            version = "Latest",
            iconUrl = "https://addons.mozilla.org/user-media/addon_icons/668/668652-64.png",
            xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/decentraleyes/latest.xpi",
            averageRating = 4.8,
            dailyUsers = 390_000L,
        ),
        StoreExtensionItem(
            id = "{aecec67f-0d10-4fa7-b7c7-609a2db280cf}",
            slug = "violentmonkey",
            name = "Violentmonkey",
            summary = "Open-source userscript manager supporting Greasemonkey and Tampermonkey scripts.",
            version = "Latest",
            iconUrl = "https://addons.mozilla.org/user-media/addon_icons/807/807474-64.png",
            xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/violentmonkey/latest.xpi",
            averageRating = 4.7,
            dailyUsers = 320_000L,
        ),
    )

    /** Build the Mozilla Add-ons v5 API URL for Android-compatible extensions. */
    fun buildSearchUrl(query: String?, pageSize: Int = DEFAULT_PAGE_SIZE): String {
        val safeSize = pageSize.coerceIn(1, 50)
        val trimmed = query?.trim()?.take(MAX_QUERY_LENGTH).orEmpty()
        return if (trimmed.isEmpty()) {
            "$AMO_API_BASE?app=android&type=extension&sort=users&lang=en-US&page_size=$safeSize"
        } else {
            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            "$AMO_API_BASE?app=android&type=extension&q=$encoded&sort=relevance&lang=en-US&page_size=$safeSize"
        }
    }

    /** Filter [curatedFallback] locally for offline or instant query filtering. */
    fun filterLocal(items: List<StoreExtensionItem>, query: String?): List<StoreExtensionItem> {
        val q = query?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (q.isEmpty()) return items
        return items.filter { item ->
            item.name.lowercase(Locale.ROOT).contains(q) ||
                item.summary.lowercase(Locale.ROOT).contains(q) ||
                item.slug.lowercase(Locale.ROOT).contains(q)
        }
    }

    /** Strict HTTPS validation for extension icon URLs (no userinfo, no whitespace). */
    fun validateHttpsIconUrl(raw: String?): String? {
        val input = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (input.any { it.isWhitespace() }) return null
        val uri = try {
            URI(input)
        } catch (_: Exception) {
            return null
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.userInfo != null) return null
        val host = uri.host?.takeIf { it.isNotEmpty() } ?: return null
        if ("@" in (uri.authority ?: "")) return null
        return input
    }

    /** Strip HTML tags/entities and flatten whitespace for clean store cards. */
    fun sanitizeSummary(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val noTags = raw.replace(Regex("<[^>]*>"), " ")
        val decoded = noTags
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
        return decoded
            .replace('\n', ' ')
            .replace('\r', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_SUMMARY_LENGTH)
    }

    /** Compact human-readable user count label (e.g. `8.2M`, `420K`, `1.2K`). */
    fun formatUsersCount(users: Long): String = when {
        users >= 1_000_000L -> String.format(Locale.US, "%.1fM", users / 1_000_000.0).removeSuffix(".0M").let {
            if (it.endsWith("M")) it else "${it}M"
        }
        users >= 1_000L -> String.format(Locale.US, "%.1fK", users / 1_000.0).removeSuffix(".0K").let {
            if (it.endsWith("K")) it else "${it}K"
        }
        users > 0L -> users.toString()
        else -> ""
    }

    /**
     * Parse an AMO v5 `/addons/search/` JSON payload into verified [StoreExtensionItem]s.
     * Drops any entry whose `.xpi` URL fails [ExtensionInstaller.validateRemoteXpiUrl].
     */
    fun parseAmoSearchResponse(json: String): List<StoreExtensionItem> {
        val root = try {
            MiniJson.parse(json) as? Map<*, *>
        } catch (_: Exception) {
            null
        } ?: return emptyList()
        val results = root["results"] as? List<*> ?: return emptyList()
        val out = ArrayList<StoreExtensionItem>(results.size)
        val seenIds = HashSet<String>(results.size)
        for (entry in results) {
            val obj = entry as? Map<*, *> ?: continue
            val guid = (obj["guid"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            if (!seenIds.add(guid)) continue
            val slug = (obj["slug"] as? String)?.trim().orEmpty()
            val name = extractLocalizedString(obj["name"])
                .replace('\n', ' ')
                .replace('\r', ' ')
                .trim()
                .take(ExtensionInstaller.MAX_INSTALLED_NAME_LENGTH)
            if (name.isEmpty()) continue
            val summary = sanitizeSummary(extractLocalizedString(obj["summary"]))
            val currentVersion = obj["current_version"] as? Map<*, *>
            val version = (currentVersion?.get("version") as? String)?.trim().orEmpty()
                .replace('\n', ' ')
                .replace('\r', ' ')
                .take(ExtensionsPanelState.MAX_VERSION_LENGTH)
            val fileObj = currentVersion?.get("file") as? Map<*, *>
            val rawXpiUrl = (fileObj?.get("url") as? String)?.trim()
                ?: slug.takeIf { it.isNotEmpty() }?.let {
                    "https://addons.mozilla.org/firefox/downloads/latest/$it/latest.xpi"
                }
            // Strip any query parameters from AMO CDN file URLs before strict validation.
            val cleanXpiCandidate = rawXpiUrl?.substringBefore('?')?.substringBefore('#')
            val verifiedXpi = ExtensionInstaller.validateRemoteXpiUrl(cleanXpiCandidate) ?: continue
            val rawIconUrl = pickIconUrl(obj)
            val iconUrl = validateHttpsIconUrl(rawIconUrl)
            val ratings = obj["ratings"] as? Map<*, *>
            val averageRating = (ratings?.get("average") as? Number)?.toDouble()?.coerceIn(0.0, 5.0) ?: 0.0
            val dailyUsers = (obj["average_daily_users"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
            out.add(
                StoreExtensionItem(
                    id = guid,
                    slug = slug,
                    name = name,
                    summary = summary,
                    version = version,
                    iconUrl = iconUrl,
                    xpiUrl = verifiedXpi,
                    averageRating = averageRating,
                    dailyUsers = dailyUsers,
                    isBundledUblock = ExtensionInstaller.isUblockId(guid),
                ),
            )
        }
        return out
    }

    private fun pickIconUrl(obj: Map<*, *>): String? {
        val icons = obj["icons"] as? Map<*, *>
        if (icons != null) {
            for (preferred in listOf("64", "128", "32")) {
                val url = icons[preferred] as? String
                if (!url.isNullOrBlank()) return url
            }
        }
        return obj["icon_url"] as? String
    }

    private fun extractLocalizedString(raw: Any?): String = when (raw) {
        is String -> raw
        is Map<*, *> -> {
            val preferred = raw["en-US"] as? String
                ?: raw["en"] as? String
                ?: raw.values.firstOrNull { it is String && it.isNotBlank() } as? String
            preferred.orEmpty()
        }
        else -> ""
    }

    /**
     * Minimal zero-dependency pure-Kotlin JSON parser so AMO JSON parsing stays
     * 100% unit-testable on the JVM without Android's `org.json` stub.
     */
    private class MiniJson(private val src: String) {
        private var pos = 0

        companion object {
            fun parse(input: String): Any? = MiniJson(input).readValue()
        }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun readValue(): Any? {
            skipWs()
            if (pos >= src.length) return null
            return when (src[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> readLiteral("true", true)
                'f' -> readLiteral("false", false)
                'n' -> readLiteral("null", null)
                '-', in '0'..'9' -> readNumber()
                else -> throw IllegalArgumentException("Unexpected char at $pos")
            }
        }

        private fun readObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (pos < src.length) {
                skipWs()
                val key = readString()
                skipWs()
                if (pos >= src.length || src[pos] != ':') throw IllegalArgumentException("Expected ':'")
                pos++
                val value = readValue()
                map[key] = value
                skipWs()
                if (pos < src.length && src[pos] == ',') {
                    pos++
                    continue
                }
                if (pos < src.length && src[pos] == '}') {
                    pos++
                    return map
                }
                throw IllegalArgumentException("Expected ',' or '}'")
            }
            return map
        }

        private fun readArray(): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (pos < src.length) {
                list.add(readValue())
                skipWs()
                if (pos < src.length && src[pos] == ',') {
                    pos++
                    continue
                }
                if (pos < src.length && src[pos] == ']') {
                    pos++
                    return list
                }
                throw IllegalArgumentException("Expected ',' or ']'")
            }
            return list
        }

        private fun readString(): String {
            if (pos >= src.length || src[pos] != '"') throw IllegalArgumentException("Expected '\"'")
            pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = src[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) throw IllegalArgumentException("Invalid unicode escape")
                                val hex = src.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun readLiteral(token: String, value: Any?): Any? {
            if (!src.startsWith(token, pos)) throw IllegalArgumentException("Invalid literal")
            pos += token.length
            return value
        }

        private fun readNumber(): Number {
            val start = pos
            if (pos < src.length && src[pos] == '-') pos++
            while (pos < src.length && src[pos] in '0'..'9') pos++
            var isFloat = false
            if (pos < src.length && src[pos] == '.') {
                isFloat = true
                pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            val raw = src.substring(start, pos)
            return if (isFloat) raw.toDouble() else raw.toLongOrNull() ?: raw.toDouble()
        }
    }
}
