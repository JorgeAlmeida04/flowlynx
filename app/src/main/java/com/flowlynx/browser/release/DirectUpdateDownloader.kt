package com.flowlynx.browser.release

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Verified direct in-app APK downloader for GitHub Releases.
 *
 * Strictly enforces:
 * - HTTPS-only initial URLs under Flowlynx's GitHub Releases download prefix.
 * - Manual HTTPS redirect validation against official GitHub asset hosts.
 * - App-private storage under `cacheDir/updates/`.
 * - Exact SHA-256 verification against the release's `SHA256SUMS.txt` before
 *   allowing installation; deletes any unverified, cancelled, or mismatched
 *   file immediately.
 */
object DirectUpdateDownloader {

    private const val UPDATES_DIR = "updates"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 20_000
    private const val MAX_REDIRECTS = 5
    private const val MAX_CHECKSUM_BYTES = 64 * 1024
    private const val MAX_APK_BYTES = 250L * 1024L * 1024L

    sealed interface DownloadOutcome {
        data class Verified(val apkFile: File, val sha256Hex: String) : DownloadOutcome
        data class Failed(val message: String) : DownloadOutcome
    }

    suspend fun downloadAndVerify(
        context: Context,
        pkg: UpdateCheckPolicy.DirectUpdatePackage,
        onProgress: (bytesDownloaded: Long, totalBytes: Long) -> Unit,
        onVerifying: () -> Unit,
    ): DownloadOutcome = withContext(Dispatchers.IO) {
        val apkUrl = UpdateCheckPolicy.validateReleaseDownloadUrl(pkg.apkAsset.downloadUrl)
            ?: return@withContext DownloadOutcome.Failed("Blocked untrusted APK download URL.")
        val sumsUrl = UpdateCheckPolicy.validateReleaseDownloadUrl(pkg.checksumsAsset.downloadUrl)
            ?: return@withContext DownloadOutcome.Failed("Blocked untrusted checksum URL.")

        val updatesDir = File(context.cacheDir, UPDATES_DIR).apply { mkdirs() }
        DirectUpdateBridge.sweepStaleUpdates(context)

        val safeFileName = pkg.apkAsset.name.filter { it.isLetterOrDigit() || it in ".-_" }
            .ifBlank { "flowlynx-update.apk" }
        val tempFile = File(updatesDir, "$safeFileName.part")
        val finalFile = File(updatesDir, safeFileName)
        runCatching { tempFile.delete() }
        runCatching { finalFile.delete() }

        try {
            // 1. Download SHA256SUMS.txt first so we fail fast if the release checksums are unavailable.
            val sumsText = downloadSmallText(sumsUrl)
                ?: return@withContext DownloadOutcome.Failed("Could not download SHA256SUMS.txt for verification.")
            val expectedSums = UpdateCheckPolicy.parseSha256Sums(sumsText)
            if (pkg.apkAsset.name !in expectedSums) {
                return@withContext DownloadOutcome.Failed("Release checksum file is missing ${pkg.apkAsset.name}.")
            }

            // 2. Stream APK into app-private cache while computing SHA-256 incrementally.
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            val conn = openValidatedConnection(apkUrl)
                ?: return@withContext DownloadOutcome.Failed("Could not connect to GitHub release asset.")
            try {
                val reportedLength = conn.contentLengthLong.takeIf { it > 0L } ?: pkg.apkAsset.sizeBytes
                if (reportedLength > MAX_APK_BYTES) {
                    return@withContext DownloadOutcome.Failed("APK exceeds maximum update size limit.")
                }
                conn.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            downloaded += read
                            if (downloaded > MAX_APK_BYTES) {
                                return@withContext DownloadOutcome.Failed("APK exceeds maximum update size limit.")
                            }
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                            onProgress(downloaded, reportedLength)
                        }
                        output.flush()
                    }
                }
            } finally {
                runCatching { conn.disconnect() }
            }

            // 3. Verify SHA-256 exact match before promoting the APK.
            onVerifying()
            val actualHex = digest.digest().joinToString("") { "%02x".format(it) }
            if (!UpdateCheckPolicy.verifyExpectedSha256(sumsText, pkg.apkAsset.name, actualHex)) {
                runCatching { tempFile.delete() }
                return@withContext DownloadOutcome.Failed("SHA-256 checksum mismatch. File deleted for your safety.")
            }

            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                runCatching { tempFile.delete() }
            }
            DownloadOutcome.Verified(apkFile = finalFile, sha256Hex = actualHex)
        } catch (ce: CancellationException) {
            runCatching { tempFile.delete() }
            runCatching { finalFile.delete() }
            throw ce
        } catch (_: Exception) {
            runCatching { tempFile.delete() }
            runCatching { finalFile.delete() }
            DownloadOutcome.Failed("Update download failed. Check your connection and try again.")
        }
    }

    private fun downloadSmallText(initialUrl: String): String? {
        val conn = openValidatedConnection(initialUrl) ?: return null
        return try {
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                var total = 0
                while (total < MAX_CHECKSUM_BYTES) {
                    val read = input.read(buf, 0, minOf(buf.size, MAX_CHECKSUM_BYTES - total))
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    total += read
                }
                out.toString(Charsets.UTF_8.name())
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    private fun openValidatedConnection(initialUrl: String): HttpURLConnection? {
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS + 1) { hop ->
            if (hop == 0) {
                if (UpdateCheckPolicy.validateReleaseDownloadUrl(currentUrl) == null) return null
            } else {
                if (!UpdateCheckPolicy.isAllowedDownloadRedirectUrl(currentUrl)) return null
            }
            val conn = (URL(currentUrl).openConnection() as? HttpURLConnection) ?: return null
            conn.requestMethod = "GET"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "Flowlynx-Android")
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_OK) {
                return conn
            }
            if (code in listOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                runCatching { conn.disconnect() }
                if (location.isNullOrBlank()) return null
                currentUrl = location
            } else {
                runCatching { conn.disconnect() }
                return null
            }
        }
        return null
    }
}
