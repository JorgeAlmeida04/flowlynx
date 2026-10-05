package com.flowlynx.browser.storage

import java.net.URI

/**
 * Sole versioned producer/validator for safe reopen URLs.
 *
 * Used by workspace/tab metadata, recovery, and future transfers so every
 * stored fallback follows one policy:
 * - HTTP(S) only; every other scheme yields null.
 * - userinfo, query, and fragment are never stored; any credential-bearing
 *   (userinfo) URL yields null.
 * - stored values must pass [revalidate] before navigation; invalid values
 *   yield null so callers show an empty recovery card with URL input instead
 *   of navigating.
 */
object SafeNavigationUrl {

    const val POLICY_VERSION = 1

    fun produce(raw: String?): String? {
        val input = raw?.trim() ?: return null
        if (input.isEmpty()) return null
        if (input.any { it.isWhitespace() }) return null
        val uri = try {
            URI(input)
        } catch (_: Exception) {
            return null
        }
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.userInfo != null) return null
        val authority = uri.authority ?: return null
        if ("@" in authority) return null
        val host = uri.host ?: return null
        if (host.isEmpty()) return null
        val normalizedHost = host.lowercase()
        val hostPart =
            if (':' in normalizedHost && !normalizedHost.startsWith("[")) {
                "[$normalizedHost]"
            } else {
                normalizedHost
            }
        val result = StringBuilder()
            .append(scheme)
            .append("://")
            .append(hostPart)
        val port = uri.port
        if (port != -1) result.append(':').append(port)
        val path = uri.path ?: ""
        if (path.isNotEmpty() && path != "/") result.append(path)
        return result.toString()
    }

    fun revalidate(stored: String?): String? = produce(stored)

    /**
     * Spec 6.3 workspace-scoped permission identity: the safe origin
     * (`scheme://host[:port]`) for [raw], or null when unsafe. Reuses the
     * [produce] allowlist (HTTP(S) only, no userinfo/credentials) and drops
     * path/query/fragment so stored overrides never carry browsing data.
     * Host is lowercased; explicit ports are preserved (default ports are
     * kept verbatim so identity stays a pure string function, never a
     * network normalization).
     */
    fun originOf(raw: String?): String? {
        val input = raw?.trim() ?: return null
        if (input.isEmpty()) return null
        if (input.any { it.isWhitespace() }) return null
        val uri = try {
            URI(input)
        } catch (_: Exception) {
            return null
        }
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.userInfo != null) return null
        val authority = uri.authority ?: return null
        if ("@" in authority) return null
        val host = uri.host ?: return null
        if (host.isEmpty()) return null
        val normalizedHost = host.lowercase()
        val hostPart =
            if (':' in normalizedHost && !normalizedHost.startsWith("[")) {
                "[$normalizedHost]"
            } else {
                normalizedHost
            }
        val result = StringBuilder()
            .append(scheme)
            .append("://")
            .append(hostPart)
        val port = uri.port
        if (port != -1) result.append(':').append(port)
        return result.toString()
    }

    fun domainLabel(safeUrl: String?): String {
        if (safeUrl.isNullOrBlank()) return ""
        return try {
            val host = URI(safeUrl.trim()).host ?: return ""
            host.removeSuffix(".").lowercase()
        } catch (_: Exception) {
            ""
        }
    }
}
