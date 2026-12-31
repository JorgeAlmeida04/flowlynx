package com.flowlynx.browser.recovery

import com.flowlynx.browser.storage.SafeNavigationUrl

/**
 * Spec 3.6 pure-JVM error-recovery decisions (no Android/Gecko types).
 *
 * Production [com.flowlynx.FlowlynxApp] classifies engine callbacks here and
 * performs the Main-thread session ops itself; `MainActivity` renders the
 * selected surface. Integer codes mirror `WebRequestError` so the mapping is
 * unit-testable without a device:
 * - categories: UNKNOWN=1, SECURITY=2, NETWORK=3, CONTENT=4, URI=5, PROXY=6,
 *   SAFEBROWSING=7
 * - codes: SSL=34, BAD_CERT=50, HSTS=179, OFFLINE=115, UNKNOWN_HOST=37,
 *   NET_RESET=147, NET_TIMEOUT=51, CONN_REFUSED=67, NET_INTERRUPT=35,
 *   CONTENT_CRASHED=68
 */
object ErrorRecovery {

    /** Bundled local offline page (no network dependency). */
    const val OFFLINE_PAGE_URL = "resource://android/assets/offline.html"

    /** Asset path under `app/src/main/assets/`. */
    const val OFFLINE_ASSET_PATH = "offline.html"

    const val CATEGORY_SECURITY = 2
    const val CATEGORY_NETWORK = 3

    const val CODE_SSL = 34
    const val CODE_BAD_CERT = 50
    const val CODE_BAD_HSTS_CERT = 179
    const val CODE_OFFLINE = 115
    const val CODE_UNKNOWN_HOST = 37
    const val CODE_NET_RESET = 147
    const val CODE_NET_TIMEOUT = 51
    const val CODE_CONN_REFUSED = 67
    const val CODE_NET_INTERRUPT = 35
    /** GeckoView 155+: Android 17 local-network-access denial. */
    const val CODE_LOCAL_NETWORK_ACCESS_DENIED = 195
    /**
     * Content-crash code: listed for reference only. Crashes arrive via
     * `ContentDelegate.onCrash`, not `onLoadError`, so neither classifier
     * matches it; [handleContentCrash] owns the crash path.
     */
    const val CODE_CONTENT_CRASHED = 68

    /** Offline-class codes: offline/DNS/reset/timeout/refused/interrupt. */
    private val OFFLINE_CODES = setOf(
        CODE_OFFLINE,
        CODE_UNKNOWN_HOST,
        CODE_NET_RESET,
        CODE_NET_TIMEOUT,
        CODE_CONN_REFUSED,
        CODE_NET_INTERRUPT,
        CODE_LOCAL_NETWORK_ACCESS_DENIED,
    )

    private val CERT_CODES = setOf(CODE_SSL, CODE_BAD_CERT, CODE_BAD_HSTS_CERT)

    /** Distinct recovery surfaces reusing existing card/retry/sheet contracts. */
    enum class Surface {
        EMPTY,
        FAILED_RESTORE,
        OFFLINE,
        CRASHED,
        CERT_BLOCKED,
        LIVE,
    }

    /** Specific non-TLS network failure kind so copy never falsely claims offline on DNS typos. */
    enum class NetworkErrorKind {
        OFFLINE,
        DNS_NOT_FOUND,
        CONNECTION_FAILED,
    }

    /** Classify non-TLS load failures into offline vs DNS NXDOMAIN vs generic connection failure. */
    fun classifyNetworkError(code: Int, category: Int): NetworkErrorKind = when (code) {
        CODE_OFFLINE -> NetworkErrorKind.OFFLINE
        CODE_UNKNOWN_HOST -> NetworkErrorKind.DNS_NOT_FOUND
        CODE_NET_RESET,
        CODE_NET_TIMEOUT,
        CODE_CONN_REFUSED,
        CODE_NET_INTERRUPT,
        CODE_LOCAL_NETWORK_ACCESS_DENIED,
        -> NetworkErrorKind.CONNECTION_FAILED
        else -> if (category == CATEGORY_NETWORK) NetworkErrorKind.CONNECTION_FAILED else NetworkErrorKind.CONNECTION_FAILED
    }

    /** True when the engine error is an unverified-certificate failure. */
    fun isCertError(code: Int, category: Int): Boolean =
        category == CATEGORY_SECURITY || code in CERT_CODES

    /** True when the engine error is an offline/DNS/reset-class failure. */
    fun isOfflineError(code: Int, category: Int): Boolean =
        code in OFFLINE_CODES || category == CATEGORY_NETWORK

    /**
     * Priority-ordered surface selection. Blocking states win:
     * cert > crash > offline > failed-restore > empty > live. Failed restore
     * (restore attempted, no safe URL) reads "This page could not be
     * restored"; a fresh tab with no safe URL reads the empty emoji/title
     * copy. Never fabricates preserved state.
     */
    fun selectSurface(
        hasTab: Boolean,
        hasSession: Boolean,
        isOffline: Boolean,
        isCrashed: Boolean,
        certBlocked: Boolean,
        restoreFailed: Boolean,
        hasSafeUrl: Boolean,
    ): Surface {
        if (certBlocked) return Surface.CERT_BLOCKED
        if (isCrashed) return Surface.CRASHED
        if (isOffline) return Surface.OFFLINE
        if (!hasTab) return Surface.EMPTY
        if (hasSession) return Surface.LIVE
        if (restoreFailed && !hasSafeUrl) return Surface.FAILED_RESTORE
        if (!hasSafeUrl) return Surface.EMPTY
        return Surface.LIVE
    }

    /**
     * Sole gate for every reload/Retry URL: revalidates current then fallback
     * through [SafeNavigationUrl]. Null means no safe destination, so callers
     * show the failed-restore/empty card instead of navigating.
     */
    fun resolveRetryUrl(currentUrl: String?, fallbackUrl: String?): String? =
        SafeNavigationUrl.revalidate(currentUrl?.ifEmpty { null })
            ?: SafeNavigationUrl.revalidate(fallbackUrl?.ifEmpty { null })

    /**
     * Cached-version button renders only when the engine actually holds one.
     * Never fabricates a cached option.
     */
    fun shouldOfferCachedCopy(hasCachedCopy: Boolean): Boolean = hasCachedCopy

    /**
     * Strict cached-copy eligibility: requires a real persisted checkpoint file
     * AND a host match between the failed URL and the cached checkpoint URL so
     * a previous site's checkpoint never offers a dead button for a never-visited domain.
     */
    fun hasCachedCopyForUrl(
        recoveryQuality: RecoveryQuality,
        hasCheckpointFile: Boolean,
        failedUrl: String?,
        cachedStateUrl: String?,
    ): Boolean {
        if (recoveryQuality != RecoveryQuality.CHECKPOINT || !hasCheckpointFile) return false
        val failedSafe = SafeNavigationUrl.produce(failedUrl) ?: return false
        val cachedSafe = SafeNavigationUrl.produce(cachedStateUrl) ?: return false
        val failedHost = SafeNavigationUrl.domainLabel(failedSafe)
        val cachedHost = SafeNavigationUrl.domainLabel(cachedSafe)
        return failedHost.isNotEmpty() && failedHost.equals(cachedHost, ignoreCase = true)
    }

    /**
     * Default-block TLS: loading stays blocked unless the user explicitly
     * confirmed AND the engine supports a bypass. Cancel/dismiss (confirmed
     * false) never bypasses; unsupported bypass stays blocked with an
     * explanation.
     */
    fun certShouldRemainBlocked(userConfirmedBypass: Boolean, bypassSupported: Boolean): Boolean =
        !(userConfirmedBypass && bypassSupported)

    /**
     * Crash retire outcome preserving workspace/tab identity: the tab id is
     * never replaced, the generation bumps to fence stale callbacks, and
     * quality drops to RELOAD_ONLY with only a safe fallback URL.
     */
    data class CrashRetire(
        val tabId: String,
        val newGeneration: Long,
        val safeFallbackUrl: String,
    )

    fun prepareCrashRetire(
        tabId: String,
        generation: Long,
        currentUrl: String?,
        fallbackUrl: String?,
    ): CrashRetire = CrashRetire(
        tabId = tabId,
        newGeneration = generation + 1,
        safeFallbackUrl = resolveRetryUrl(currentUrl, fallbackUrl) ?: "",
    )

    /**
     * Non-fatal OS background kill (LMK / `ContentDelegate.onKill`) retire outcome.
     * Preserves tab identity and safe URL/title, bumps generation to fence stale
     * callbacks from the dead session, and preserves encrypted checkpoint eligibility
     * for standard tabs only (private tabs stay RAM/reload-only).
     */
    data class KillRetire(
        val tabId: String,
        val newGeneration: Long,
        val safeFallbackUrl: String,
        val preserveCheckpoint: Boolean,
        val recoveryQuality: RecoveryQuality,
    )

    fun prepareKillRetire(
        tabId: String,
        generation: Long,
        currentUrl: String?,
        fallbackUrl: String?,
        isPrivate: Boolean,
        hasCheckpoint: Boolean,
    ): KillRetire {
        val safe = resolveRetryUrl(currentUrl, fallbackUrl) ?: ""
        val keepCheckpoint = !isPrivate && hasCheckpoint
        val quality = when {
            keepCheckpoint -> RecoveryQuality.CHECKPOINT
            safe.isNotEmpty() -> RecoveryQuality.RELOAD_ONLY
            else -> RecoveryQuality.NONE
        }
        return KillRetire(
            tabId = tabId,
            newGeneration = generation + 1,
            safeFallbackUrl = safe,
            preserveCheckpoint = keepCheckpoint,
            recoveryQuality = quality,
        )
    }

    /**
     * True when a killed or closed (`!session.isOpen`) foreground session should
     * transparently reopen right away instead of showing a dead black surface.
     */
    fun shouldAutoRecoverKilledSession(
        isForeground: Boolean,
        isPendingDeleteOrDismiss: Boolean,
        hasSafeDestination: Boolean,
        preserveCheckpoint: Boolean,
    ): Boolean = isForeground && !isPendingDeleteOrDismiss && (hasSafeDestination || preserveCheckpoint)
}
