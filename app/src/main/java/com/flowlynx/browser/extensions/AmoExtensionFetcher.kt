package com.flowlynx.browser.extensions

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.WebExtension
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume

/**
 * RAM-only network & GeckoView icon helper for [ExtensionsPanel].
 *
 * - Strictly HTTPS-only, zero cookies, zero disk caching, bounded payload sizes.
 * - Never persists extension catalogs, search queries, or icon bitmaps to disk.
 */
object AmoExtensionFetcher {

    private const val CONNECT_TIMEOUT_MS = 7_000
    private const val READ_TIMEOUT_MS = 8_000
    private const val MAX_JSON_BYTES = 2 * 1024 * 1024 // 2 MiB
    private const val MAX_ICON_BYTES = 512 * 1024 // 512 KiB
    private const val INSTALLED_ICON_PX = 96

    /** RAM-only bounded icon cache (never persisted). */
    private val iconCache = object : LruCache<String, Bitmap>(64) {}

    data class SearchResult(
        val items: List<AmoExtensionStore.StoreExtensionItem>,
        val fromNetwork: Boolean,
    )

    /** Fetch live Android-compatible extensions from AMO v5; falls back cleanly if offline. */
    suspend fun fetchStoreExtensions(query: String?): SearchResult = withContext(Dispatchers.IO) {
        val url = AmoExtensionStore.buildSearchUrl(query)
        val body = downloadBoundedText(url)
        if (body != null) {
            val parsed = AmoExtensionStore.parseAmoSearchResponse(body)
            if (parsed.isNotEmpty() || !query.isNullOrBlank()) {
                return@withContext SearchResult(items = parsed, fromNetwork = true)
            }
        }
        SearchResult(
            items = AmoExtensionStore.filterLocal(AmoExtensionStore.curatedFallback, query),
            fromNetwork = false,
        )
    }

    /** Load one HTTPS store extension icon into RAM cache (never written to disk). */
    suspend fun loadRemoteIcon(iconUrl: String?): Bitmap? {
        val safeUrl = AmoExtensionStore.validateHttpsIconUrl(iconUrl) ?: return null
        iconCache.get(safeUrl)?.takeUnless { it.isRecycled }?.let { return it }
        return withContext(Dispatchers.IO) {
            val bytes = downloadBoundedBytes(safeUrl, MAX_ICON_BYTES) ?: return@withContext null
            val decoded = try {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            } catch (_: Exception) {
                null
            } ?: return@withContext null
            iconCache.put(safeUrl, decoded)
            decoded
        }
    }

    /** Load the real icon bitmap for an installed GeckoView [WebExtension] in RAM. */
    suspend fun loadInstalledIcon(extension: WebExtension, sizePx: Int = INSTALLED_ICON_PX): Bitmap? {
        val id = runCatching { extension.id }.getOrNull()
        val cacheKey = id?.let { "installed:$it" }
        if (cacheKey != null) {
            iconCache.get(cacheKey)?.takeUnless { it.isRecycled }?.let { return it }
        }
        val bitmap = suspendCancellableCoroutine<Bitmap?> { cont ->
            try {
                val icon = extension.metaData.icon
                icon.getBitmap(sizePx).accept(
                    { bmp -> if (!cont.isCompleted) cont.resume(bmp) },
                    { _ -> if (!cont.isCompleted) cont.resume(null) },
                )
            } catch (_: Exception) {
                if (!cont.isCompleted) cont.resume(null)
            }
        }
        if (bitmap != null && !bitmap.isRecycled && cacheKey != null) {
            iconCache.put(cacheKey, bitmap)
        }
        return bitmap
    }

    private fun downloadBoundedText(urlString: String): String? {
        val bytes = downloadBoundedBytes(urlString, MAX_JSON_BYTES) ?: return null
        return try {
            String(bytes, Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    private fun downloadBoundedBytes(urlString: String, maxBytes: Int): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(urlString)
            if (!url.protocol.equals("https", ignoreCase = true)) return null
            conn = (url.openConnection() as? HttpURLConnection) ?: return null
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.instanceFollowRedirects = true
            conn.useCaches = false
            conn.setRequestProperty("Accept", "application/json, image/*")
            conn.setRequestProperty("User-Agent", "Flowlynx-Android/1.0")
            val code = conn.responseCode
            if (code !in 200..299) return null
            // Ensure redirects never downgraded off HTTPS.
            if (!conn.url.protocol.equals("https", ignoreCase = true)) return null
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) return null
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
        } catch (_: Exception) {
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }
}
