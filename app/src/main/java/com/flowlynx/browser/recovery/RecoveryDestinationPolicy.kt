package com.flowlynx.browser.recovery

import com.flowlynx.browser.storage.SafeNavigationUrl
import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Encrypted recovery only. Metadata continues to use SafeNavigationUrl v1.
 * Ordinary text can conceal secrets these recognizable-pattern filters cannot identify.
 * False positives deliberately degrade to the query-free fallback; never rewrite a rejected search.
 */
object RecoveryDestinationPolicy {
    const val POLICY_VERSION = 2

    fun produce(raw: String?): String? = eligibleSearch(raw) ?: SafeNavigationUrl.produce(raw)

    fun eligibleSearch(raw: String?): String? {
        val input = raw ?: return null
        val uri = runCatching { URI(input) }.getOrNull() ?: return null
        if (uri.rawFragment != null) return null
        val key = searchKey(uri) ?: return null
        val host = uri.host.lowercase()
        val path = uri.rawPath.orEmpty()
        val query = uri.rawQuery ?: return null
        if (query.toByteArray(Charsets.UTF_8).size > 2048 || ';' in query) return null
        val allowedExtras = allowedExtraParams(host)
        var rawTerm: String? = null
        for (part in query.split('&')) {
            if (part.isEmpty()) return null
            val eq = part.indexOf('=')
            if (eq <= 0 || part.indexOf('=', eq + 1) != -1) return null
            val paramName = part.substring(0, eq)
            val paramValue = part.substring(eq + 1)
            when {
                paramName == key -> {
                    if (rawTerm != null) return null // duplicate search key rejected
                    rawTerm = paramValue
                }
                paramName in allowedExtras -> {
                    // Benign engine presentation/UI flag (e.g. DuckDuckGo t=h_, ia=web);
                    // validated and stripped during canonicalization so only the search term persists.
                    if (paramValue.length > 256) return null
                }
                else -> return null
            }
        }
        val term = decode(rawTerm ?: return null) ?: return null
        // Check controls before trimming: a leading newline is still prohibited input.
        if (term.codePoints().anyMatch { Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt() }) return null
        val trimmed = term.trim()
        if (trimmed.codePointCount(0, trimmed.length) !in 1..256 || recognizableSecret(trimmed)) return null
        val canonicalQuery = "$key=${encode(trimmed)}"
        // The stored canonical address must pass the identical bounded read policy.
        if (canonicalQuery.toByteArray(Charsets.UTF_8).size > 2048) return null
        val canonicalPath = if (host == "duckduckgo.com") "/" else path
        return "https://$host$canonicalPath?$canonicalQuery"
    }

    /** A live excluded query/fragment must reload its RAM address rather than a reduced checkpoint. */
    fun requiresLiveReload(raw: String): Boolean =
        ('?' in raw || '#' in raw) && eligibleSearch(raw) == null

    /** The raw current document is RAM-only, so even excluded query/fragment changes fence snapshots. */
    fun sameLiveDocument(left: String?, right: String?): Boolean = left != null && left == right

    /** Metadata cannot distinguish same-path documents. Entering/leaving a catalog path
     * also retires authority, so an intervening path cannot make an older search current again.
     */
    fun requiresAuthorityInvalidation(previous: String, current: String): Boolean {
        if (previous == current) return false
        // Restoring a canonical spelling of the same approved search must
        // not retire the checkpoint that is currently being restored.
        val previousSearch = eligibleSearch(previous)
        if (previousSearch != null && previousSearch == eligibleSearch(current)) return false
        // Catalog authority must also retire through committed about:/data:
        // intermediates, which deliberately have no durable safe URL.
        if (listOf(previous, current).any {
            runCatching { URI(it) }.getOrNull()?.let(::searchKey) != null
        }) return true
        val before = SafeNavigationUrl.produce(previous) ?: return false
        val after = SafeNavigationUrl.produce(current) ?: return false
        val samePathStateChange = before == after &&
            ('?' in previous || '#' in previous || '?' in current || '#' in current)
        return samePathStateChange
    }

    private fun allowedExtraParams(host: String): Set<String> = when (host) {
        "duckduckgo.com" -> setOf("t", "ia", "iax", "iai", "atb", "va", "kl", "kp", "df")
        "www.google.com" -> setOf("ie", "oe", "hl", "gl", "source", "sourceid", "client", "oq", "gs_lcrp", "sclient", "sca_esv", "ei", "udm", "tbm")
        "www.startpage.com" -> setOf("pl", "t", "lui", "language", "cat", "sc")
        else -> emptySet()
    }

    private fun searchKey(uri: URI): String? {
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.rawUserInfo != null ||
            uri.port !in setOf(-1, 443)) return null
        return when {
            uri.host.equals("duckduckgo.com", ignoreCase = true) && uri.rawPath.orEmpty() in setOf("", "/") -> "q"
            uri.host.equals("www.google.com", ignoreCase = true) && uri.rawPath == "/search" -> "q"
            uri.host.equals("www.startpage.com", ignoreCase = true) && uri.rawPath == "/sp/search" -> "query"
            else -> null
        }
    }

    /** Cold metadata has no query; a warm full address must match its encrypted destination. */
    fun matchesCheckpoint(currentUrl: String, recoveryUrl: String): Boolean =
        if ('?' in currentUrl || '#' in currentUrl) produce(currentUrl) == recoveryUrl
        else normalizedSafeAddress(currentUrl) == normalizedSafeAddress(recoveryUrl)

    private fun normalizedSafeAddress(raw: String): String? {
        val safe = SafeNavigationUrl.produce(raw) ?: return null
        val uri = URI(safe)
        return if (uri.scheme == "https" && uri.port == 443)
            "https://${uri.host}${uri.rawPath.orEmpty()}" else safe
    }

    private fun recognizableSecret(term: String): Boolean {
        // Android ICU does not support Java's inline Unicode-class flag. Normalize
        // whitespace only in this RAM-only classification view, never in the retained term.
        val classification = term.map { if (it.isWhitespace()) ' ' else it }.joinToString("")
        return secretPatterns.any { it.containsMatchIn(classification) }
    }

    private val secretPatterns = listOf(
        // URLs (including obfuscated whitespace around a scheme), email/userinfo and host-like text.
        Regex("(?i)(?:[a-z][a-z0-9+.-]*\\s*:|www\\.|(?:[\\p{L}\\p{N}-]+\\.)+[\\p{L}]{2,}(?:[/?:#]|(?![\\p{L}\\p{N}_-]))|\\S+\\s*@\\s*\\S+)"),
        Regex("(?i)-----\\s*(?:BEGIN|END)\\b|\\b(?:bearer|basic)\\s+\\S+"),
        Regex("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+"),
        Regex("(?i)\\b(?:[a-z0-9]+[\\s_-]+)*(?:password|passwd|token|secret|api[\\s_-]*key)[\"']?\\s*[:=]"),
        Regex("[A-Za-z0-9_-]{32,}"),
    )

    private fun decode(raw: String): String? = runCatching {
        val bytes = ByteArrayOutputStream()
        var i = 0
        while (i < raw.length) {
            when (val c = raw[i]) {
                '%' -> {
                    require(i + 2 < raw.length)
                    val high = raw[i + 1].digitToIntOrNull(16) ?: error("escape")
                    val low = raw[i + 2].digitToIntOrNull(16) ?: error("escape")
                    bytes.write(high * 16 + low)
                    i += 3
                }
                '+' -> { bytes.write(32); i++ }
                else -> {
                    val point = raw.codePointAt(i)
                    require(!Character.isSurrogate(c) || Character.isSupplementaryCodePoint(point))
                    bytes.write(String(Character.toChars(point)).toByteArray(Charsets.UTF_8))
                    i += Character.charCount(point)
                }
            }
        }
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
    }.getOrNull()

    private fun encode(term: String): String = buildString {
        val hex = "0123456789ABCDEF"
        for (byte in term.toByteArray(Charsets.UTF_8)) {
            val value = byte.toInt() and 255
            if (value in 65..90 || value in 97..122 || value in 48..57 || value in listOf(45, 46, 95, 126)) append(value.toChar())
            else { append('%'); append(hex[value ushr 4]); append(hex[value and 15]) }
        }
    }
}
