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

    private fun validatedUri(raw: String?): URI? {
        val input = raw?.trim() ?: return null
        if (input.isEmpty() || input.any { it.isWhitespace() }) return null
        val uri = try { URI(input) } catch (_: Exception) { return null }
        if (uri.scheme?.lowercase() !in setOf("http", "https")) return null
        if (uri.rawUserInfo != null || uri.authority?.contains("@") != false) return null
        if (uri.host.isNullOrEmpty()) return null
        return uri
    }

    private fun origin(uri: URI): String {
        val host = uri.host.lowercase()
        val hostPart = if (':' in host && !host.startsWith("[")) "[$host]" else host
        val portPart = if (uri.port == -1) "" else ":${uri.port}"
        return "${uri.scheme.lowercase()}://$hostPart$portPart"
    }

    fun produce(raw: String?): String? {
        val uri = validatedUri(raw) ?: return null
        // URI.path decodes reserved delimiters and changes the destination.
        // Keep every encoded byte (including its spelling) verbatim.
        val path = uri.rawPath.orEmpty().takeUnless { it == "/" }.orEmpty()
        val result = origin(uri) + path
        val reduced = validatedUri(result) ?: return null
        if (reduced.rawQuery != null || reduced.rawFragment != null ||
            reduced.rawPath.orEmpty() != path) return null
        return result
    }

    fun revalidate(stored: String?): String? = produce(stored)

    /** Safe scheme/host/explicit port identity, using the same URL validation. */
    fun originOf(raw: String?): String? = validatedUri(raw)?.let(::origin)

    fun domainLabel(safeUrl: String?): String {
        if (safeUrl.isNullOrBlank()) return ""
        return try {
            val host = validatedUri(safeUrl)?.host ?: return ""
            host.removeSuffix(".").lowercase()
        } catch (_: Exception) {
            ""
        }
    }
}
