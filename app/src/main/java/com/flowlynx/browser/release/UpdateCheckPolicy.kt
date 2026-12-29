package com.flowlynx.browser.release

import com.flowlynx.browser.recovery.RecoveryJson
import java.net.URI

/**
 * Pure-JVM policy for Play-safe GitHub Releases update checks and direct
 * in-app ABI-matched APK verification.
 *
 * Completely hides and disables update checks and direct installation on
 * Google Play Store installs (`com.android.vending`) or when compiled without
 * `BuildConfig.ENABLE_DIRECT_APK_UPDATER`.
 */
object UpdateCheckPolicy {

    const val PLAY_STORE_PACKAGE = "com.android.vending"
    const val GITHUB_RELEASES_API_URL = "https://api.github.com/repos/JorgeAlmeida04/flowlynx/releases/latest"
    const val GITHUB_RELEASES_PAGE_URL = "https://github.com/JorgeAlmeida04/flowlynx/releases/latest"
    private const val ALLOWED_RELEASE_URL_PREFIX = "https://github.com/JorgeAlmeida04/flowlynx/releases/"
    const val ALLOWED_DOWNLOAD_URL_PREFIX = "https://github.com/JorgeAlmeida04/flowlynx/releases/download/"
    const val CHECKSUMS_ASSET_NAME = "SHA256SUMS.txt"

    private val ALLOWED_REDIRECT_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com",
    )

    private val SUPPORTED_APK_ABIS = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
    private val HEX_SHA256_REGEX = Regex("^[0-9a-fA-F]{64}$")

    /** Maximum frequency for opportunistic foreground update checks (~2x/day). */
    const val AUTO_CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L

    data class SemVer(
        val major: Int,
        val minor: Int,
        val patch: Int,
    ) : Comparable<SemVer> {
        override fun compareTo(other: SemVer): Int {
            if (major != other.major) return major.compareTo(other.major)
            if (minor != other.minor) return minor.compareTo(other.minor)
            return patch.compareTo(other.patch)
        }
    }

    data class ReleaseAsset(
        val name: String,
        val downloadUrl: String,
        val sizeBytes: Long = 0L,
    )

    data class DirectUpdatePackage(
        val apkAsset: ReleaseAsset,
        val checksumsAsset: ReleaseAsset,
        val matchedAbi: String,
    )

    sealed interface UpdateCheckResult {
        data class UpToDate(val latestTag: String) : UpdateCheckResult
        data class UpdateAvailable(
            val latestTag: String,
            val releaseUrl: String,
            val assets: List<ReleaseAsset> = emptyList(),
        ) : UpdateCheckResult
        data object Failed : UpdateCheckResult
    }

    fun isPlayStoreInstall(installerPackageName: String?): Boolean =
        installerPackageName?.trim()?.equals(PLAY_STORE_PACKAGE, ignoreCase = true) == true

    fun isUpdateUiVisible(installerPackageName: String?): Boolean =
        !isPlayStoreInstall(installerPackageName)

    /** True only on direct-distribution builds installed outside Google Play. */
    fun isDirectUpdaterAllowed(
        buildConfigEnabled: Boolean,
        installerPackageName: String?,
    ): Boolean = buildConfigEnabled && !isPlayStoreInstall(installerPackageName)

    fun shouldRunAutoUpdateCheck(
        installerPackageName: String?,
        autoCheckEnabled: Boolean,
        lastCheckEpochMs: Long,
        nowEpochMs: Long,
    ): Boolean {
        if (isPlayStoreInstall(installerPackageName)) return false
        if (!autoCheckEnabled) return false
        if (nowEpochMs <= 0L) return false
        if (lastCheckEpochMs <= 0L) return true
        return (nowEpochMs - lastCheckEpochMs) >= AUTO_CHECK_INTERVAL_MS
    }

    /** Parse strict `vX.Y.Z` or `X.Y.Z` stable versions; rejects drafts/prereleases. */
    fun parseStableVersion(raw: String?): SemVer? {
        val cleaned = raw?.trim()?.removePrefix("v")?.removePrefix("V") ?: return null
        if (cleaned.isEmpty() || '-' in cleaned || '+' in cleaned) return null
        val parts = cleaned.split('.')
        if (parts.size !in 2..3) return null
        val major = parts[0].toIntOrNull()?.takeIf { it >= 0 } ?: return null
        val minor = parts[1].toIntOrNull()?.takeIf { it >= 0 } ?: return null
        val patch = if (parts.size == 3) parts[2].toIntOrNull()?.takeIf { it >= 0 } ?: return null else 0
        return SemVer(major, minor, patch)
    }

    fun isRemoteVersionNewer(currentVersionName: String, remoteTagName: String?): Boolean {
        val current = parseStableVersion(currentVersionName) ?: return false
        val remote = parseStableVersion(remoteTagName) ?: return false
        return remote > current
    }

    /** Restrict opened URLs strictly to official Flowlynx GitHub Releases. */
    fun sanitizeReleaseUrl(rawUrl: String?): String {
        val trimmed = rawUrl?.trim() ?: return GITHUB_RELEASES_PAGE_URL
        return if (trimmed.startsWith(ALLOWED_RELEASE_URL_PREFIX) && !trimmed.any { it.isWhitespace() }) {
            trimmed
        } else {
            GITHUB_RELEASES_PAGE_URL
        }
    }

    /**
     * Strict validation for initial release asset download URLs: must be HTTPS
     * under Flowlynx's official GitHub Releases `/releases/download/` prefix,
     * with no whitespace, userinfo, or traversal segments.
     */
    fun validateReleaseDownloadUrl(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (trimmed.any { it.isWhitespace() }) return null
        if (!trimmed.startsWith(ALLOWED_DOWNLOAD_URL_PREFIX)) return null
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return null
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.userInfo != null || "@" in (uri.authority ?: "")) return null
        if (!uri.host.equals("github.com", ignoreCase = true)) return null
        val path = uri.path ?: return null
        if (".." in path) return null
        return trimmed
    }

    /**
     * Strict validation for HTTPS redirect targets when downloading GitHub
     * Release assets (e.g. `objects.githubusercontent.com`). Rejects HTTP,
     * userinfo, whitespace, and any non-GitHub host.
     */
    fun isAllowedDownloadRedirectUrl(rawUrl: String?): Boolean {
        val trimmed = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        if (trimmed.any { it.isWhitespace() }) return false
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return false
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (uri.userInfo != null || "@" in (uri.authority ?: "")) return false
        val host = uri.host?.lowercase() ?: return false
        return host in ALLOWED_REDIRECT_HOSTS
    }

    /**
     * Select the highest-priority ABI-matched `.apk` asset and its companion
     * `SHA256SUMS.txt` asset from a GitHub Release. Returns null if either is
     * absent (never allows installing an unverified APK).
     */
    fun selectDirectUpdatePackage(
        assets: List<ReleaseAsset>,
        supportedAbis: List<String>,
    ): DirectUpdatePackage? {
        val checksums = assets.firstOrNull {
            it.name.equals(CHECKSUMS_ASSET_NAME, ignoreCase = true) &&
                validateReleaseDownloadUrl(it.downloadUrl) != null
        } ?: return null

        val normalizedAbis = supportedAbis
            .map { it.trim().lowercase() }
            .filter { it in SUPPORTED_APK_ABIS }
        for (abi in normalizedAbis) {
            val match = assets.firstOrNull { asset ->
                val lower = asset.name.lowercase()
                lower.endsWith("-$abi.apk") &&
                    !lower.contains("unsigned") &&
                    validateReleaseDownloadUrl(asset.downloadUrl) != null
            }
            if (match != null) {
                return DirectUpdatePackage(
                    apkAsset = match,
                    checksumsAsset = checksums,
                    matchedAbi = abi,
                )
            }
        }
        return null
    }

    /**
     * Parse standard `sha256sum` output (`<64-hex>  <filename>`) into a map of
     * filename -> lowercase 64-char SHA-256 hex digest. Ignores malformed lines.
     */
    fun parseSha256Sums(content: String?): Map<String, String> {
        if (content.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (rawLine in content.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val parts = line.split(Regex("\\s+"), limit = 2)
            if (parts.size != 2) continue
            val hash = parts[0].trim()
            val fileName = parts[1].trim().removePrefix("*").substringAfterLast('/')
            if (!HEX_SHA256_REGEX.matches(hash) || fileName.isEmpty()) continue
            out[fileName] = hash.lowercase()
        }
        return out
    }

    /**
     * Verify [actualSha256Hex] against the expected digest for [apkFileName]
     * in [sumsContent]. Returns false on missing file, malformed digest, or
     * mismatch.
     */
    fun verifyExpectedSha256(
        sumsContent: String?,
        apkFileName: String,
        actualSha256Hex: String?,
    ): Boolean {
        val cleanActual = actualSha256Hex?.trim()?.lowercase() ?: return false
        if (!HEX_SHA256_REGEX.matches(cleanActual)) return false
        val expected = parseSha256Sums(sumsContent)[apkFileName] ?: return false
        return expected == cleanActual
    }

    /**
     * Parse GitHub's `/releases/latest` JSON payload on pure JVM without
     * Android `org.json` runtime dependencies, including verified release
     * `assets` for direct ABI-matched updates.
     */
    fun parseLatestReleaseJson(
        json: String,
        currentVersionName: String,
    ): UpdateCheckResult {
        if (json.isBlank()) return UpdateCheckResult.Failed
        val root = RecoveryJson.parseObject(json) ?: return UpdateCheckResult.Failed
        val isDraft = root["draft"] as? Boolean == true
        val isPrerelease = root["prerelease"] as? Boolean == true
        val tagName = (root["tag_name"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            ?: return UpdateCheckResult.Failed
        if (isDraft || isPrerelease) {
            return UpdateCheckResult.UpToDate(currentVersionName)
        }
        val htmlUrl = sanitizeReleaseUrl(root["html_url"] as? String)
        val rawAssets = root["assets"] as? List<*> ?: emptyList<Any?>()
        val parsedAssets = rawAssets.mapNotNull { entry ->
            val obj = entry as? Map<*, *> ?: return@mapNotNull null
            val name = (obj["name"] as? String)?.trim()?.takeIf {
                it.isNotEmpty() && !it.contains('/') && !it.contains('\\') && !it.contains("..")
            } ?: return@mapNotNull null
            val downloadUrl = validateReleaseDownloadUrl(obj["browser_download_url"] as? String)
                ?: return@mapNotNull null
            val size = (obj["size"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
            ReleaseAsset(name = name, downloadUrl = downloadUrl, sizeBytes = size)
        }
        return if (isRemoteVersionNewer(currentVersionName, tagName)) {
            UpdateCheckResult.UpdateAvailable(
                latestTag = tagName,
                releaseUrl = htmlUrl,
                assets = parsedAssets,
            )
        } else {
            UpdateCheckResult.UpToDate(latestTag = tagName)
        }
    }
}
