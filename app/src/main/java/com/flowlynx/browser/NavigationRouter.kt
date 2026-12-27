package com.flowlynx.browser

import java.net.URI
import java.net.URLEncoder

object NavigationRouter {
    private val SCHEME_PATTERN = Regex("^[a-zA-Z][a-zA-Z0-9+\\-]*:.*")
    private val IPV4_PATTERN = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    /** Explicit omnibox entry that opens engine flag inspection (story 5.4). */
    const val ABOUT_CONFIG_INPUT = "about:config"

    /** Pinned-engine config page loaded in the current tab context. */
    const val ENGINE_CONFIG_URL = "chrome://geckoview/content/config.xhtml"

    private fun isValidIpv4(host: String): Boolean {
        if (!IPV4_PATTERN.matches(host)) return false
        return host.split(".").all { octet ->
            val value = octet.toIntOrNull() ?: return false
            value in 0..255
        }
    }

    /** Default search template (DuckDuckGo); canonical constant for prefs. */
    const val DEFAULT_SEARCH_TEMPLATE = "https://duckduckgo.com/?q=%s"

    /**
     * Query parameter names treated as credential-bearing: a template
     * carrying any of these (exact, case-insensitive) is rejected so API
     * keys and tokens can never be baked into the stored search URL.
     */
    private val CREDENTIAL_QUERY_PARAMS = setOf(
        "api_key", "apikey", "access_token", "auth_token", "token",
        "secret", "password", "passwd", "auth",
    )

    @JvmStatic
    fun toSearchUrl(query: String): String? = toSearchUrl(query, DEFAULT_SEARCH_TEMPLATE)

    /**
     * Spec 6.1 template-driven search: the query is percent-encoded exactly
     * once into [template]. An invalid template falls back to the default so
     * navigation never breaks on a stale stored value.
     */
    @JvmStatic
    fun toSearchUrl(query: String, template: String): String? {
        if (isCredentialAddress(query.trim())) return null
        val trimmed = template.trim()
        val effective = if (isValidSearchTemplate(trimmed)) trimmed else DEFAULT_SEARCH_TEMPLATE
        val encoded = URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20")
        return effective.replace("%s", encoded)
    }

    /**
     * Extract a credential-free `scheme://host[:port]` origin from the active
     * search template so GeckoView can speculatively warm DNS + TCP + TLS while
     * the user types in the omnibox. Never exposes paths or queries.
     */
    @JvmStatic
    fun searchPreconnectOrigin(template: String?): String? {
        val trimmed = template?.trim().orEmpty()
        val effective = if (isValidSearchTemplate(trimmed)) trimmed else DEFAULT_SEARCH_TEMPLATE
        return try {
            val uri = URI(effective.replace("%s", "q"))
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme != "https" && scheme != "http") return null
            if (uri.userInfo != null) return null
            val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
            val portPart = if (uri.port > 0) ":${uri.port}" else ""
            "$scheme://$host$portPart"
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Pure-JVM throttle + privacy gate for speculative search preconnect:
     * never preconnects in Private Mode and cools down per origin so rapid
     * focus toggles never spam sockets.
     */
    @JvmStatic
    fun shouldSpeculativePreconnect(
        isPrivate: Boolean,
        origin: String?,
        lastOrigin: String?,
        lastPreconnectUptimeMs: Long,
        nowUptimeMs: Long,
        cooldownMs: Long = 30_000L,
    ): Boolean {
        if (isPrivate || origin.isNullOrBlank()) return false
        if (lastOrigin == origin && lastPreconnectUptimeMs >= 0L && (nowUptimeMs - lastPreconnectUptimeMs) < cooldownMs) {
            return false
        }
        return true
    }

    /**
     * Single shared search-template validator (also used by AppPreferences):
     * HTTP(S) only, exactly one `%s` placed strictly after the URI authority
     * (never in the host), no whitespace, no fragment, no userinfo, and no
     * credential-like query parameter names.
     */
    @JvmStatic
    fun isValidSearchTemplate(template: String): Boolean {
        val input = template.trim()
        if (input.isEmpty() || input.any { it.isWhitespace() }) return false
        if ('#' in input) return false
        var count = 0
        var index = input.indexOf("%s")
        while (index != -1) {
            count++
            index = input.indexOf("%s", index + 1)
        }
        if (count != 1) return false
        // The placeholder must sit strictly after the authority: anything at
        // or before the end of `scheme://authority` is a host/scheme smuggle.
        val schemeEnd = input.indexOf("://")
        if (schemeEnd == -1) return false
        var authorityEnd = input.length
        for (i in schemeEnd + 3 until input.length) {
            val c = input[i]
            if (c == '/' || c == '?') {
                authorityEnd = i
                break
            }
        }
        if (input.indexOf("%s") <= authorityEnd) return false
        return try {
            val probed = URI(input.replace("%s", "probe"))
            val scheme = probed.scheme?.lowercase() ?: return false
            if (scheme != "http" && scheme != "https") return false
            if (probed.userInfo != null) return false
            val authority = probed.authority ?: return false
            if ("@" in authority) return false
            val host = probed.host ?: return false
            if (host.isEmpty()) return false
            val query = probed.query ?: return true
            for (param in query.split("&")) {
                if (param.substringBefore("=").lowercase() in CREDENTIAL_QUERY_PARAMS) return false
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Runs before parsing and before every search entry. Parsing cannot protect
     * malformed pasted addresses: they must never become provider queries.
     * Inspect only the apparent authority, leaving email searches and @ in
     * credential-free paths alone. This probe is RAM-only and never returned.
     */
    private fun isCredentialAddress(input: String): Boolean {
        val probe = input.filterNot { it.isWhitespace() }
            .replace(Regex("%40", RegexOption.IGNORE_CASE), "@")
            .replace(Regex("%3a", RegexOption.IGNORE_CASE), ":")
        val scheme = Regex("""^(?:[A-Za-z][A-Za-z0-9+.-]*:+[/\\]+|https?[/\\]+|[/\\]{2,})""",
            RegexOption.IGNORE_CASE).find(probe)
        val httpPrefix = Regex("^https?:", RegexOption.IGNORE_CASE).find(probe)
        val prefixEnd = scheme?.range?.last?.plus(1) ?: httpPrefix?.range?.last?.plus(1)
        val authority = (if (prefixEnd == null) probe else probe.substring(prefixEnd))
            .substringBefore('/').substringBefore('\\').substringBefore('?').substringBefore('#')
        val at = authority.indexOf('@')
        if (at < 0) return false
        // Explicit authorities reject even username-only userinfo. A bare
        // email remains a search; a username:password pair does not.
        return prefixEnd != null || ':' in authority.substring(0, at)
    }

    @JvmStatic
    fun resolveNavigationUrl(rawInput: String): String? =
        resolveNavigationUrl(rawInput, DEFAULT_SEARCH_TEMPLATE)

    /**
     * Spec 6.1 template-threaded routing: explicit URLs (and `about:config`)
     * navigate directly; everything else searches via [template].
     */
    @JvmStatic
    fun resolveNavigationUrl(rawInput: String, template: String): String? {
        val input = rawInput.trim()
        if (input.isEmpty() || isCredentialAddress(input)) return null
        if (input.equals(ABOUT_CONFIG_INPUT, ignoreCase = true)) return ENGINE_CONFIG_URL
        if (input.any { it.isWhitespace() }) return toSearchUrl(input, template)
        val lower = input.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            try {
                val uri = URI(input)
                val scheme = uri.scheme?.lowercase() ?: return toSearchUrl(input, template)
                if (scheme != "http" && scheme != "https") return toSearchUrl(input, template)
                val host = uri.host ?: return toSearchUrl(input, template)
                if (host.isEmpty()) return toSearchUrl(input, template)
                if (uri.userInfo != null || uri.authority?.contains("@") == true) return null
                return input
            } catch (_: Exception) {
                return toSearchUrl(input, template)
            }
        }
        if (input.contains("://")) return toSearchUrl(input, template)
        val hostPart = input.substringBefore("/").substringBefore("?").substringBefore("#")
        if (hostPart.substringBefore(":").equals("localhost", ignoreCase = true)) {
            try {
                val candidate = "https://$input"
                val uri = URI(candidate)
                if (uri.host?.equals("localhost", ignoreCase = true) == true) return candidate
                return toSearchUrl(input, template)
            } catch (_: Exception) {
                return toSearchUrl(input, template)
            }
        }
        if (SCHEME_PATTERN.matches(input)) return toSearchUrl(input, template)
        if ("@" in hostPart) return toSearchUrl(input, template)
        try {
            val candidate = "https://$input"
            val uri = URI(candidate)
            val host = uri.host ?: return toSearchUrl(input, template)
            val effective = host.removeSuffix(".")
            if (effective.isEmpty()) return toSearchUrl(input, template)
            if (effective.equals("localhost", ignoreCase = true)) return candidate
            if (isValidIpv4(effective)) return candidate
            if (IPV4_PATTERN.matches(effective)) return toSearchUrl(input, template)
            if (!effective.contains(".")) return toSearchUrl(input, template)
            if (!effective.matches(Regex("^[A-Za-z0-9.\\-]+$"))) return toSearchUrl(input, template)
            for (label in effective.split(".")) {
                if (label.isEmpty()) return toSearchUrl(input, template)
                if (label.startsWith("-") || label.endsWith("-")) return toSearchUrl(input, template)
                if (label.length > 63) return toSearchUrl(input, template)
            }
            return candidate
        } catch (_: Exception) {
            return toSearchUrl(input, template)
        }
    }
}
