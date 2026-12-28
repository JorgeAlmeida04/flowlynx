package com.flowlynx.browser.release

/**
 * Pure-JVM policy for Play-safe non-Play GitHub Releases update checks.
 *
 * Completely hides and disables update checks on Google Play Store installs
 * (`com.android.vending`). On sideloaded/GitHub/Orion builds, supports manual
 * checks and an optional 12-hour foreground check that links strictly to
 * official GitHub Releases (never downloads APKs or requests install perms).
 */
object UpdateCheckPolicy {

    const val PLAY_STORE_PACKAGE = "com.android.vending"
    const val GITHUB_RELEASES_API_URL = "https://api.github.com/repos/JorgeAlmeida04/flowlynx/releases/latest"
    const val GITHUB_RELEASES_PAGE_URL = "https://github.com/JorgeAlmeida04/flowlynx/releases/latest"
    private const val ALLOWED_RELEASE_URL_PREFIX = "https://github.com/JorgeAlmeida04/flowlynx/releases/"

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

    sealed interface UpdateCheckResult {
        data class UpToDate(val latestTag: String) : UpdateCheckResult
        data class UpdateAvailable(val latestTag: String, val releaseUrl: String) : UpdateCheckResult
        data object Failed : UpdateCheckResult
    }

    fun isPlayStoreInstall(installerPackageName: String?): Boolean =
        installerPackageName?.trim()?.equals(PLAY_STORE_PACKAGE, ignoreCase = true) == true

    fun isUpdateUiVisible(installerPackageName: String?): Boolean =
        !isPlayStoreInstall(installerPackageName)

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
     * Parse GitHub's `/releases/latest` JSON payload on pure JVM without
     * Android `org.json` runtime dependencies.
     */
    fun parseLatestReleaseJson(
        json: String,
        currentVersionName: String,
    ): UpdateCheckResult {
        if (json.isBlank()) return UpdateCheckResult.Failed
        val isDraft = extractJsonBoolean(json, "draft") == true
        val isPrerelease = extractJsonBoolean(json, "prerelease") == true
        val tagName = extractJsonString(json, "tag_name")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return UpdateCheckResult.Failed
        if (isDraft || isPrerelease) {
            return UpdateCheckResult.UpToDate(currentVersionName)
        }
        val htmlUrl = sanitizeReleaseUrl(extractJsonString(json, "html_url"))
        return if (isRemoteVersionNewer(currentVersionName, tagName)) {
            UpdateCheckResult.UpdateAvailable(latestTag = tagName, releaseUrl = htmlUrl)
        } else {
            UpdateCheckResult.UpToDate(latestTag = tagName)
        }
    }

    private fun extractJsonString(json: String, key: String): String? {
        val regex = Regex("\"$key\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
        val raw = regex.find(json)?.groupValues?.getOrNull(1) ?: return null
        return raw.replace("\\/", "/").replace("\\\"", "\"")
    }

    private fun extractJsonBoolean(json: String, key: String): Boolean? {
        val regex = Regex("\"$key\"\\s*:\\s*(true|false)")
        return when (regex.find(json)?.groupValues?.getOrNull(1)) {
            "true" -> true
            "false" -> false
            else -> null
        }
    }
}
