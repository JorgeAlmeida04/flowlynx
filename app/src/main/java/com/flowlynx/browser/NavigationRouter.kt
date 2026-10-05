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

    @JvmStatic
    fun toSearchUrl(query: String): String {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20")
        return "https://duckduckgo.com/?q=$encoded"
    }

    @JvmStatic
    fun resolveNavigationUrl(rawInput: String): String? {
        val input = rawInput.trim()
        if (input.isEmpty()) return null
        if (input.equals(ABOUT_CONFIG_INPUT, ignoreCase = true)) return ENGINE_CONFIG_URL
        if (input.any { it.isWhitespace() }) return toSearchUrl(input)
        val lower = input.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            try {
                val uri = URI(input)
                val scheme = uri.scheme?.lowercase() ?: return toSearchUrl(input)
                if (scheme != "http" && scheme != "https") return toSearchUrl(input)
                val host = uri.host ?: return toSearchUrl(input)
                if (host.isEmpty()) return toSearchUrl(input)
                if (uri.userInfo != null) return toSearchUrl(input)
                return input
            } catch (_: Exception) {
                return toSearchUrl(input)
            }
        }
        if (input.contains("://")) return toSearchUrl(input)
        val hostPart = input.substringBefore("/").substringBefore("?").substringBefore("#")
        if (hostPart.substringBefore(":").equals("localhost", ignoreCase = true)) {
            try {
                val candidate = "https://$input"
                val uri = URI(candidate)
                if (uri.host?.equals("localhost", ignoreCase = true) == true) return candidate
                return toSearchUrl(input)
            } catch (_: Exception) {
                return toSearchUrl(input)
            }
        }
        if (SCHEME_PATTERN.matches(input)) return toSearchUrl(input)
        if ("@" in input.substringBefore("/")) return toSearchUrl(input)
        try {
            val candidate = "https://$input"
            val uri = URI(candidate)
            val host = uri.host ?: return toSearchUrl(input)
            val effective = host.removeSuffix(".")
            if (effective.isEmpty()) return toSearchUrl(input)
            if (effective.equals("localhost", ignoreCase = true)) return candidate
            if (isValidIpv4(effective)) return candidate
            if (IPV4_PATTERN.matches(effective)) return toSearchUrl(input)
            if (!effective.contains(".")) return toSearchUrl(input)
            if (!effective.matches(Regex("^[A-Za-z0-9.\\-]+$"))) return toSearchUrl(input)
            for (label in effective.split(".")) {
                if (label.isEmpty()) return toSearchUrl(input)
                if (label.startsWith("-") || label.endsWith("-")) return toSearchUrl(input)
                if (label.length > 63) return toSearchUrl(input)
            }
            return candidate
        } catch (_: Exception) {
            return toSearchUrl(input)
        }
    }
}
