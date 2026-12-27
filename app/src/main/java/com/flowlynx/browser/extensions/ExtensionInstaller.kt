package com.flowlynx.browser.extensions

import java.io.File
import java.io.InputStream
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Spec 5.1 validation, bounded staging, and sanitized-outcome helpers for
 * direct `.xpi` WebExtension installs.
 *
 * Pure JVM logic only: no Android and no GeckoView imports so every rule
 * stays unit-testable. Engine wiring (`WebExtensionController.install` +
 * `PromptDelegate`) lives in `MainActivity`, which reuses the single
 * `FlowlynxApp.runtime` and calls into these helpers.
 *
 * Never persisted: verified URIs, file payloads, and scopes stay in memory
 * for the install at hand; only sanitized outcome codes may be logged.
 */
object ExtensionInstaller {

    /** Bounded staging budget for one picker `.xpi` copy (50 MiB). */
    const val MAX_STAGING_BYTES: Long = 50L * 1024L * 1024L

    /** Cache sub-directory holding the single in-flight staged copy. */
    const val STAGING_DIR_NAME = "xpi-staging"

    /** Fallback staged file name when the picker label is unusable. */
    const val FALLBACK_STAGED_NAME = "extension.xpi"

    /** Maximum scope rows surfaced in the consent dialog. */
    const val MAX_SCOPE_ROWS = 50

    /** Maximum characters kept per scope row. */
    const val MAX_SCOPE_LENGTH = 200

    /** Maximum extension display-name characters in the installed list. */
    const val MAX_INSTALLED_NAME_LENGTH = 80

    /** Asset path of the pinned bundled uBlock Origin XPI inside the APK. */
    const val UBLOCK_ASSET_PATH = "extensions/ublock.xpi"

    /** Staged file name for the bundled uBlock Origin copy. */
    const val UBLOCK_STAGED_NAME = "ublock.xpi"

    /** Official Firefox extension id for uBlock Origin (verified in manifest). */
    const val UBLOCK_EXTENSION_ID = "uBlock0@raymondhill.net"

    // Sanitized outcome codes. Only these leave the installer path.
    const val OUTCOME_INVALID_URL = "invalid_url"
    const val OUTCOME_OVERSIZED = "oversized"
    const val OUTCOME_STAGING_FAILED = "staging_failed"
    const val OUTCOME_INSTALL_STARTED = "install_started"
    const val OUTCOME_INSTALL_SUCCESS = "install_success"
    const val OUTCOME_INSTALL_FAILED = "install_failed"
    const val OUTCOME_DOWNLOAD_FAILED = "download_failed"
    const val OUTCOME_INVALID_XPI = "invalid_xpi"
    const val OUTCOME_UNSUPPORTED = "unsupported"
    const val OUTCOME_DENIED = "denied"
    const val OUTCOME_CANCELLED = "cancelled"
    const val OUTCOME_ALREADY_INSTALLED = "already_installed"
    const val OUTCOME_MISSING_ASSET = "missing_asset"

    // Gecko `WebExtension.InstallException.ErrorCodes` values, mirrored as
    // literals so this object stays free of GeckoView imports. Verified
    // against the GeckoView 147 API (identical in 159 docs).
    private const val CODE_NETWORK_FAILURE = -1
    private const val CODE_INCORRECT_HASH = -2
    private const val CODE_CORRUPT_FILE = -3
    private const val CODE_FILE_ACCESS = -4
    private const val CODE_SIGNEDSTATE_REQUIRED = -5
    private const val CODE_UNEXPECTED_ADDON_TYPE = -6
    private const val CODE_INCORRECT_ID = -7
    private const val CODE_INVALID_DOMAIN = -8
    private const val CODE_UNEXPECTED_ADDON_VERSION = -9
    private const val CODE_BLOCKLISTED = -10
    private const val CODE_INCOMPATIBLE = -11
    private const val CODE_UNSUPPORTED_ADDON_TYPE = -12
    private const val CODE_ADMIN_INSTALL_ONLY = -13
    private const val CODE_SOFT_BLOCKED = -14
    private const val CODE_USER_CANCELED = -100
    private const val CODE_POSTPONED = -101

    /**
     * Verify a direct remote `.xpi` URL.
     *
     * Accepts only `https` URIs whose path ends in `.xpi` and which carry no
     * userinfo, query, or fragment. Returns the trimmed input on success,
     * null on any rejection (HTTP, traversal, diagnostics, or unsupported
     * schemes never start an install).
     */
    fun validateRemoteXpiUrl(raw: String?): String? {
        val input = raw?.trim() ?: return null
        if (input.isEmpty()) return null
        if (input.any { it.isWhitespace() }) return null
        val uri = try {
            URI(input)
        } catch (_: Exception) {
            return null
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.userInfo != null) return null
        val authority = uri.authority ?: return null
        if ("@" in authority) return null
        val host = uri.host ?: return null
        if (host.isEmpty()) return null
        if (uri.query != null) return null
        if (uri.fragment != null) return null
        val port = uri.port
        if (port != -1 && (port <= 0 || port > 65535)) return null
        val path = uri.path ?: return null
        if (!path.endsWith(".xpi", ignoreCase = true)) return null
        if ("/../" in path || path.startsWith("../") || path.endsWith("/..")) return null
        return input
    }

    /**
     * Sanitize a picker display name into a flat staging file name.
     *
     * Strips directories, replaces unsafe characters, and always ends in
     * `.xpi` so no traversal can escape the staging directory.
     */
    fun sanitizeStagingName(displayName: String?): String {
        var base = displayName?.trim()?.substringAfterLast('/')?.substringAfterLast('\\') ?: ""
        base = base.replace(Regex("[^A-Za-z0-9._-]"), "_")
        base = base.trim('.', '_')
        if (base.isEmpty()) return FALLBACK_STAGED_NAME
        if (base.length > 64) base = base.takeLast(64).trimStart('.', '_')
        if (base.isEmpty()) return FALLBACK_STAGED_NAME
        if (!base.endsWith(".xpi", ignoreCase = true)) base += ".xpi"
        if (".." in base) base = base.replace("..", "__")
        return base
    }

    /** Resolve the bounded staging file for one picker copy. */
    fun stagingFile(cacheDir: File, displayName: String?): File =
        File(File(cacheDir, STAGING_DIR_NAME), sanitizeStagingName(displayName))

    /** Resolve the bounded staging file for the bundled uBlock Origin asset. */
    fun bundledStagingFile(cacheDir: File): File =
        File(File(cacheDir, STAGING_DIR_NAME), UBLOCK_STAGED_NAME)

    /**
     * Copy the bundled asset [input] to [dest] under the shared 50 MiB cap.
     * Call off the Main thread. Pure JVM: callers open the asset stream
     * (e.g. `assets.open(UBLOCK_ASSET_PATH)`) and pass it here; oversized,
     * empty, or failed copies leave no file behind via [copyBounded].
     */
    fun copyAssetBounded(input: InputStream, dest: File): CopyResult =
        copyBounded(input, dest, MAX_STAGING_BYTES)

    /** True when [id] is the bundled uBlock Origin extension id. */
    fun isUblockId(id: String?): Boolean =
        id?.trim() == UBLOCK_EXTENSION_ID

    /**
     * True when any engine-listed id matches the bundled uBlock id, so the
     * install is skipped without overwrite. Pure JVM: callers pass ids from
     * `WebExtensionController.list()` with no duplication or persistence.
     */
    fun containsUblockId(ids: Collection<String?>): Boolean =
        ids.any { isUblockId(it) }

    /**
     * Bundled-entry skip-vs-proceed decision: skip staging when the
     * engine-owned id list already contains uBlock, otherwise proceed.
     * Pure JVM so the caller-level duplicate rule stays unit-tested.
     */
    fun shouldSkipBundledInstall(ids: Collection<String?>): Boolean =
        containsUblockId(ids)

    /**
     * Pure-JVM guard for auto-approving the engine install prompt during
     * user-approved Fast Setup: only the pinned bundled uBlock Origin id
     * may ever bypass the secondary modal prompt, and only while the
     * single-use setup install flag is active.
     */
    fun shouldAutoApprovePrompt(bundledAutoApprovePending: Boolean, extensionId: String?): Boolean =
        bundledAutoApprovePending && isUblockId(extensionId)

    /**
     * Pure-JVM guard for granting default Private Browsing access on install:
     * only the user-approved bundled uBlock Origin install opts in; every
     * third-party or manual install remains private-off by default.
     */
    fun shouldAllowPrivateOnInstall(allowPrivateRequested: Boolean, extensionId: String?): Boolean =
        allowPrivateRequested && isUblockId(extensionId)

    /**
     * Sanitized outcome for a bundled asset-copy result. Success returns
     * null (the caller proceeds to install); oversized or failed copies map
     * to the logged outcome code while the caller deletes staging. Pure
     * JVM so the caller-level mapping stays unit-tested.
     */
    fun outcomeForBundledCopy(result: CopyResult): String? = when (result) {
        is CopyResult.Success -> null
        CopyResult.TooLarge -> OUTCOME_OVERSIZED
        CopyResult.IoError -> OUTCOME_INVALID_XPI
    }

    /** Bounded picker copy outcome. Partial output is always deleted. */
    sealed interface CopyResult {
        data class Success(val bytesCopied: Long) : CopyResult
        data object TooLarge : CopyResult
        data object IoError : CopyResult
    }

    /**
     * Copy at most [maxBytes] from [input] to [dest]. Call off the Main
     * thread. Never throws; oversized or failed copies leave no file behind.
     */
    fun copyBounded(input: InputStream, dest: File, maxBytes: Long = MAX_STAGING_BYTES): CopyResult {
        try {
            dest.parentFile?.mkdirs()
        } catch (_: Exception) {
            return CopyResult.IoError
        }
        if (maxBytes <= 0) {
            deleteStaging(dest)
            return CopyResult.TooLarge
        }
        val buffer = ByteArray(8192)
        var total = 0L
        try {
            dest.outputStream().use { out ->
                while (true) {
                    val read = try {
                        input.read(buffer)
                    } catch (_: Exception) {
                        deleteStaging(dest)
                        return CopyResult.IoError
                    }
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) {
                        try {
                            out.close()
                        } catch (_: Exception) {
                        }
                        deleteStaging(dest)
                        return CopyResult.TooLarge
                    }
                    try {
                        out.write(buffer, 0, read)
                    } catch (_: Exception) {
                        deleteStaging(dest)
                        return CopyResult.IoError
                    }
                }
                try {
                    out.flush()
                } catch (_: Exception) {
                    deleteStaging(dest)
                    return CopyResult.IoError
                }
            }
        } catch (_: Exception) {
            deleteStaging(dest)
            return CopyResult.IoError
        }
        if (total == 0L) {
            deleteStaging(dest)
            return CopyResult.IoError
        }
        return CopyResult.Success(total)
    }

    /** Best-effort staging cleanup after success/cancel/failure. Never throws. */
    fun deleteStaging(file: File?) {
        if (file == null) return
        try {
            if (file.isFile || file.exists()) file.delete()
        } catch (_: Exception) {
        }
        try {
            val parent = file.parentFile
            if (parent != null && parent.name == STAGING_DIR_NAME) {
                if (parent.isDirectory && (parent.list()?.isEmpty() != false)) {
                    parent.delete()
                }
            }
        } catch (_: Exception) {
        }
    }

    /** `file:` install URI for a verified staged copy. */
    fun fileInstallUri(file: File): String = file.toURI().toString()

    /**
     * Merge engine permission scopes into capped display rows. Distinct,
     * blank-free, and bounded so the consent dialog stays a single list.
     */
    fun sanitizeScopes(
        permissions: Array<String>?,
        origins: Array<String>?,
        dataCollection: Array<String>?,
    ): List<String> {
        val merged = ArrayList<String>(
            (permissions?.size ?: 0) + (origins?.size ?: 0) + (dataCollection?.size ?: 0),
        )
        permissions?.forEach { merged.add(it) }
        origins?.forEach { merged.add(it) }
        dataCollection?.forEach { merged.add(it) }
        return merged.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { if (it.length > MAX_SCOPE_LENGTH) it.take(MAX_SCOPE_LENGTH) else it }
            .distinct()
            .take(MAX_SCOPE_ROWS)
            .toList()
    }

    /**
     * Format one engine-owned installed row for the restart-state surface.
     *
     * Prefers the trimmed engine name, falls back to the extension id,
     * flattens newline controls to spaces so a hostile name cannot forge
     * extra rows, caps at [MAX_INSTALLED_NAME_LENGTH] characters, and labels
     * the engine-reported enabled flag as active/disabled. Returns null when
     * nothing displayable remains, so callers drop the row. Pure JVM:
     * `MainActivity` passes `metaData.name`, `id`, and `metaData.enabled`
     * straight from `WebExtensionController.list()` with no duplication or
     * persistence of extension state.
     */
    fun formatInstalledRow(name: String?, id: String?, enabled: Boolean): String? {
        val raw = (name?.trim().takeUnless { it.isNullOrEmpty() } ?: id)
            ?.trim()
            ?: return null
        val trimmed = raw.replace('\n', ' ').replace('\r', ' ')
            .take(MAX_INSTALLED_NAME_LENGTH)
        if (trimmed.isEmpty()) return null
        val state = if (enabled) "active" else "disabled"
        return "$trimmed ($state)"
    }

    /**
     * Delete orphaned staged copies, optionally preserving one in-flight
     * file the engine may still be reading. Sweeps only the staging
     * directory; never throws.
     */
    fun sweepStaleStaging(cacheDir: File, keep: File? = null) {
        val dir = try {
            File(cacheDir, STAGING_DIR_NAME)
        } catch (_: Exception) {
            return
        }
        val files = try {
            dir.listFiles()
        } catch (_: Exception) {
            null
        } ?: return
        val keepPath = try {
            keep?.absolutePath
        } catch (_: Exception) {
            null
        }
        for (file in files) {
            try {
                if (keepPath == null || file.absolutePath != keepPath) {
                    deleteStaging(file)
                }
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Exactly-once gate for the pending engine install prompt. The consent
     * dialog resolves its `GeckoResult` through [tryResolve] so Allow,
     * Cancel, dismissal, and error paths can never double-complete it.
     */
    class SinglePromptGuard {
        private val resolved = AtomicBoolean(false)

        /** True only for the first caller; every later call returns false. */
        fun tryResolve(): Boolean = !resolved.getAndSet(true)

        fun isResolved(): Boolean = resolved.get()

        fun reset() {
            resolved.set(false)
        }
    }

    /**
     * Sanitized outcome for an engine install error code. Unknown codes map
     * to [OUTCOME_INSTALL_FAILED]; only the returned token may be logged.
     */
    fun outcomeForInstallCode(code: Int): String = when (code) {
        CODE_NETWORK_FAILURE -> OUTCOME_DOWNLOAD_FAILED
        CODE_INCORRECT_HASH, CODE_CORRUPT_FILE -> OUTCOME_INVALID_XPI
        CODE_INCORRECT_ID, CODE_INVALID_DOMAIN -> OUTCOME_INVALID_XPI
        CODE_SIGNEDSTATE_REQUIRED,
        CODE_UNEXPECTED_ADDON_TYPE,
        CODE_UNEXPECTED_ADDON_VERSION,
        CODE_BLOCKLISTED,
        CODE_INCOMPATIBLE,
        CODE_UNSUPPORTED_ADDON_TYPE,
        CODE_ADMIN_INSTALL_ONLY,
        CODE_SOFT_BLOCKED,
        -> OUTCOME_UNSUPPORTED
        CODE_USER_CANCELED -> OUTCOME_CANCELLED
        CODE_POSTPONED, CODE_FILE_ACCESS -> OUTCOME_INSTALL_FAILED
        else -> OUTCOME_INSTALL_FAILED
    }
}
