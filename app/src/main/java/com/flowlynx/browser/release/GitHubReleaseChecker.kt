package com.flowlynx.browser.release

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Runtime install-source detector and lightweight GitHub Releases checker.
 *
 * Completely silent on Play Store installs (`com.android.vending`). Never
 * downloads APKs or requests `REQUEST_INSTALL_PACKAGES`; only checks the
 * latest release tag and returns a validated GitHub Releases link.
 */
object GitHubReleaseChecker {

    private const val CONNECT_TIMEOUT_MS = 6_000
    private const val READ_TIMEOUT_MS = 6_000
    private const val MAX_RESPONSE_BYTES = 256 * 1024

    fun detectInstallerPackageName(context: Context): String? =
        runCatching {
            val info = context.packageManager.getInstallSourceInfo(context.packageName)
            info.installingPackageName ?: info.initiatingPackageName
        }.getOrNull()

    fun isPlayStoreInstall(context: Context): Boolean =
        UpdateCheckPolicy.isPlayStoreInstall(detectInstallerPackageName(context))

    suspend fun fetchLatestRelease(currentVersionName: String): UpdateCheckPolicy.UpdateCheckResult =
        withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(UpdateCheckPolicy.GITHUB_RELEASES_API_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = true
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "Flowlynx-Android")
                }
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    return@withContext UpdateCheckPolicy.UpdateCheckResult.Failed
                }
                val body = connection.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    var total = 0
                    while (total < MAX_RESPONSE_BYTES) {
                        val read = input.read(buf, 0, minOf(buf.size, MAX_RESPONSE_BYTES - total))
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        total += read
                    }
                    out.toString(Charsets.UTF_8.name())
                }
                UpdateCheckPolicy.parseLatestReleaseJson(body, currentVersionName)
            } catch (_: Exception) {
                UpdateCheckPolicy.UpdateCheckResult.Failed
            } finally {
                try {
                    connection?.disconnect()
                } catch (_: Exception) {
                }
            }
        }
}
