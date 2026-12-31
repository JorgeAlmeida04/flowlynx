package com.flowlynx.browser.downloads

import com.flowlynx.browser.storage.ExternalIntentRouting
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Validated, sanitized web download request handed from GeckoView's
 * `onExternalResponse` callback to the Android DownloadManager layer.
 */
data class WebDownloadRequest(
    val url: String,
    val fileName: String,
    val mimeType: String?,
    val isPrivate: Boolean,
)

/**
 * Pure-JVM validation and filename/MIME extraction for web file downloads.
 *
 * Strictly allows `http`/`https` URLs only, neutralizes path traversal and
 * control characters in filenames, and never logs raw URLs or query strings.
 */
object DownloadPolicy {

    private const val MAX_FILENAME_LENGTH = 120
    private val MIME_PATTERN = Regex("^[a-z0-9][a-z0-9!#$&^_.+-]*/[a-z0-9][a-z0-9!#$&^_.+-]*$")
    private val UNSAFE_FILENAME_CHARS = Regex("[^A-Za-z0-9._ -]")

    private val MIME_EXTENSIONS: Map<String, String> = mapOf(
        "application/pdf" to "pdf",
        "application/zip" to "zip",
        "application/x-zip-compressed" to "zip",
        "application/gzip" to "gz",
        "application/vnd.android.package-archive" to "apk",
        "application/x-xpinstall" to "xpi",
        "application/json" to "json",
        "text/plain" to "txt",
        "text/csv" to "csv",
        "text/html" to "html",
        "image/png" to "png",
        "image/jpeg" to "jpg",
        "image/webp" to "webp",
        "image/gif" to "gif",
        "image/svg+xml" to "svg",
        "audio/mpeg" to "mp3",
        "video/mp4" to "mp4",
        "video/webm" to "webm",
    )

    fun resolve(
        url: String?,
        contentDisposition: String?,
        contentType: String?,
        isPrivate: Boolean,
        fallbackEpochMs: Long = System.currentTimeMillis(),
    ): WebDownloadRequest? {
        val validatedUrl = ExternalIntentRouting.validateExternalUrl(url) ?: return null
        val mime = sanitizeMimeType(contentType)
        val rawCandidate = extractFilenameFromContentDisposition(contentDisposition)
            ?: extractFilenameFromUrl(validatedUrl)
        val sanitized = sanitizeFileName(rawCandidate)
            ?: buildFallbackFileName(mime, fallbackEpochMs)
        return WebDownloadRequest(
            url = validatedUrl,
            fileName = sanitized,
            mimeType = mime,
            isPrivate = isPrivate,
        )
    }

    internal fun sanitizeMimeType(rawContentType: String?): String? {
        val base = rawContentType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.US)
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        if (base == "application/octet-stream" || base == "binary/octet-stream") return null
        return base.takeIf { MIME_PATTERN.matches(it) }
    }

    internal fun extractFilenameFromContentDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null

        // 1. Prefer RFC 5987 filename*=UTF-8''...
        val extRegex = Regex("""filename\*\s*=\s*(?:[^']*)'[^']*'([^;\r\n]+)""", RegexOption.IGNORE_CASE)
        extRegex.find(header)?.groupValues?.getOrNull(1)?.trim()?.trim('"')?.let { encoded ->
            val decoded = runCatching { URLDecoder.decode(encoded, StandardCharsets.UTF_8.name()) }
                .getOrDefault(encoded)
            if (decoded.isNotBlank()) return decoded
        }

        // 2. Standard filename="report.pdf" or filename=report.pdf
        val quotedRegex = Regex("""filename\s*=\s*"([^"\r\n]+)"""", RegexOption.IGNORE_CASE)
        quotedRegex.find(header)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }?.let {
            return it
        }
        val bareRegex = Regex("""filename\s*=\s*([^;\r\n]+)""", RegexOption.IGNORE_CASE)
        return bareRegex.find(header)?.groupValues?.getOrNull(1)?.trim()?.trim('"')?.takeIf { it.isNotBlank() }
    }

    internal fun extractFilenameFromUrl(url: String): String? {
        val path = runCatching { URI(url).rawPath }.getOrNull().orEmpty()
        val lastSegment = path.substringAfterLast('/').trim()
        if (lastSegment.isEmpty()) return null
        return runCatching { URLDecoder.decode(lastSegment, StandardCharsets.UTF_8.name()) }
            .getOrDefault(lastSegment)
            .takeIf { it.isNotBlank() }
    }

    internal fun sanitizeFileName(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        // Drop any directory prefixes (both Unix and Windows separators)
        val leaf = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        if (leaf.isEmpty()) return null
        val cleaned = UNSAFE_FILENAME_CHARS.replace(leaf, "_")
            .trim()
            .trimStart('.')
            .trim()
        if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") return null
        if (cleaned.length <= MAX_FILENAME_LENGTH) return cleaned
        val dot = cleaned.lastIndexOf('.')
        if (dot in 1 until cleaned.length - 1) {
            val ext = cleaned.substring(dot)
            if (ext.length <= 12) {
                val stemMax = (MAX_FILENAME_LENGTH - ext.length).coerceAtLeast(1)
                return cleaned.substring(0, stemMax) + ext
            }
        }
        return cleaned.substring(0, MAX_FILENAME_LENGTH)
    }

    private fun buildFallbackFileName(mimeType: String?, epochMs: Long): String {
        val ext = mimeType?.let { MIME_EXTENSIONS[it] }
        return if (ext != null) {
            "flowlynx_download_${epochMs}.$ext"
        } else {
            "flowlynx_download_$epochMs"
        }
    }
}

/**
 * RAM-only snapshot of a tab's visible document state captured right before an
 * explicit address-bar navigation dispatches.
 *
 * When GeckoView resolves that navigation as an external file download
 * (`onExternalResponse`) without committing a new document, restoring this
 * snapshot keeps the address bar, security lock icon, and error surface
 * truthful to the page still rendered in GeckoView.
 */
data class PendingNavigationSnapshot(
    val pendingTargetUrl: String,
    val previousUrl: String,
    val previousTitle: String,
    val previousIsSecure: Boolean?,
    val previousIsOffline: Boolean,
    val previousIsCrashed: Boolean,
    val previousCertBlocked: Boolean,
    val previousRestoreFailed: Boolean,
    val previousLoadFailed: Boolean,
)

/**
 * Pure-JVM state transition helper for rolling back optimistic address-bar
 * mutations when a navigation turns out to be an external download.
 */
object ExternalResponseRollbackPolicy {

    fun capture(
        pendingTargetUrl: String,
        currentUrl: String,
        title: String,
        isSecure: Boolean?,
        isOffline: Boolean,
        isCrashed: Boolean,
        certBlocked: Boolean,
        restoreFailed: Boolean,
        loadFailed: Boolean,
    ): PendingNavigationSnapshot = PendingNavigationSnapshot(
        pendingTargetUrl = pendingTargetUrl,
        previousUrl = currentUrl,
        previousTitle = title,
        previousIsSecure = isSecure,
        previousIsOffline = isOffline,
        previousIsCrashed = isCrashed,
        previousCertBlocked = certBlocked,
        previousRestoreFailed = restoreFailed,
        previousLoadFailed = loadFailed,
    )

    /**
     * Returns the snapshot to restore when an external download fires for an
     * uncommitted navigation, or null if no address-bar navigation was pending
     * (e.g. a link click inside an already-loaded document).
     */
    fun resolveRollback(snapshot: PendingNavigationSnapshot?): PendingNavigationSnapshot? = snapshot
}
