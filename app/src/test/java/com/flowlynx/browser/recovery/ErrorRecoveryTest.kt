package com.flowlynx.browser.recovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Spec 3.6 error-recovery coverage without a device: safe-URL gating of
 * reload/Retry, cached-only-when-available, crash retire preserving identity,
 * cert default-block, and empty/failed card selection. No Android/Gecko
 * types; integer codes mirror WebRequestError.
 */
class ErrorRecoveryTest {

    // --- Safe-URL gating of reload/Retry ---

    @Test
    fun retryUrl_stripsQueryAndFragment() {
        assertEquals(
            "https://example.com/a",
            ErrorRecovery.resolveRetryUrl("https://example.com/a?x=1#frag", null),
        )
    }

    @Test
    fun retryUrl_fallsBackToStoredSafeUrl() {
        assertEquals(
            "https://example.com/b",
            ErrorRecovery.resolveRetryUrl("", "https://example.com/b?y=2"),
        )
    }

    @Test
    fun retryUrl_rejectsUnsafeSchemesAndCredentials() {
        assertNull(ErrorRecovery.resolveRetryUrl("about:config", ""))
        assertNull(ErrorRecovery.resolveRetryUrl(null, null))
        assertNull(ErrorRecovery.resolveRetryUrl("", ""))
        assertNull(ErrorRecovery.resolveRetryUrl("https://user:pass@example.com/", null))
        assertNull(ErrorRecovery.resolveRetryUrl("not a url with spaces", null))
    }

    // --- Cached-only-when-available ---

    @Test
    fun cachedOffer_onlyWhenEngineActuallyHasOne() {
        assertTrue(ErrorRecovery.shouldOfferCachedCopy(true))
        assertFalse(ErrorRecovery.shouldOfferCachedCopy(false))
    }

    @Test
    fun hasCachedCopyForUrl_requiresCheckpointFileAndMatchingHost() {
        assertTrue(
            ErrorRecovery.hasCachedCopyForUrl(
                recoveryQuality = RecoveryQuality.CHECKPOINT,
                hasCheckpointFile = true,
                failedUrl = "https://en.wikipedia.org/wiki/Android",
                cachedStateUrl = "https://en.wikipedia.org/wiki/Main_Page",
            ),
        )
        // Previous site's checkpoint must NOT offer a dead cached button on an invalid/new domain.
        assertFalse(
            ErrorRecovery.hasCachedCopyForUrl(
                recoveryQuality = RecoveryQuality.CHECKPOINT,
                hasCheckpointFile = true,
                failedUrl = "http://thisdomaindoesnotexist12345.invalid/",
                cachedStateUrl = "https://en.wikipedia.org/wiki/Main_Page",
            ),
        )
        assertFalse(
            ErrorRecovery.hasCachedCopyForUrl(
                recoveryQuality = RecoveryQuality.CHECKPOINT,
                hasCheckpointFile = false,
                failedUrl = "https://en.wikipedia.org/wiki/Android",
                cachedStateUrl = "https://en.wikipedia.org/wiki/Android",
            ),
        )
        assertFalse(
            ErrorRecovery.hasCachedCopyForUrl(
                recoveryQuality = RecoveryQuality.RELOAD_ONLY,
                hasCheckpointFile = true,
                failedUrl = "https://en.wikipedia.org/wiki/Android",
                cachedStateUrl = "https://en.wikipedia.org/wiki/Android",
            ),
        )
    }

    @Test
    fun classifyNetworkError_distinguishesOfflineDnsAndConnectionFailed() {
        assertEquals(
            ErrorRecovery.NetworkErrorKind.OFFLINE,
            ErrorRecovery.classifyNetworkError(ErrorRecovery.CODE_OFFLINE, ErrorRecovery.CATEGORY_NETWORK),
        )
        assertEquals(
            ErrorRecovery.NetworkErrorKind.DNS_NOT_FOUND,
            ErrorRecovery.classifyNetworkError(ErrorRecovery.CODE_UNKNOWN_HOST, ErrorRecovery.CATEGORY_NETWORK),
        )
        assertEquals(
            ErrorRecovery.NetworkErrorKind.CONNECTION_FAILED,
            ErrorRecovery.classifyNetworkError(ErrorRecovery.CODE_CONN_REFUSED, ErrorRecovery.CATEGORY_NETWORK),
        )
        assertEquals(
            ErrorRecovery.NetworkErrorKind.CONNECTION_FAILED,
            ErrorRecovery.classifyNetworkError(ErrorRecovery.CODE_NET_TIMEOUT, ErrorRecovery.CATEGORY_NETWORK),
        )
    }

    // --- Error classification ---

    @Test
    fun certErrors_classifyAsBlocking() {
        assertTrue(ErrorRecovery.isCertError(ErrorRecovery.CODE_BAD_CERT, ErrorRecovery.CATEGORY_SECURITY))
        assertTrue(ErrorRecovery.isCertError(ErrorRecovery.CODE_SSL, 99))
        assertTrue(ErrorRecovery.isCertError(ErrorRecovery.CODE_BAD_HSTS_CERT, 99))
        assertFalse(ErrorRecovery.isCertError(ErrorRecovery.CODE_OFFLINE, ErrorRecovery.CATEGORY_NETWORK))
    }

    @Test
    fun offlineErrors_coverOfflineDnsReset() {
        assertTrue(ErrorRecovery.isOfflineError(ErrorRecovery.CODE_OFFLINE, 99))
        assertTrue(ErrorRecovery.isOfflineError(ErrorRecovery.CODE_UNKNOWN_HOST, 99))
        assertTrue(ErrorRecovery.isOfflineError(ErrorRecovery.CODE_NET_RESET, 99))
        assertTrue(ErrorRecovery.isOfflineError(ErrorRecovery.CODE_NET_TIMEOUT, 99))
        assertTrue(ErrorRecovery.isOfflineError(ErrorRecovery.CODE_CONN_REFUSED, 99))
        assertTrue(ErrorRecovery.isOfflineError(ErrorRecovery.CODE_LOCAL_NETWORK_ACCESS_DENIED, 99))
        assertFalse(ErrorRecovery.isCertError(ErrorRecovery.CODE_LOCAL_NETWORK_ACCESS_DENIED, 99))
        assertTrue(
            ErrorRecovery.isOfflineError(9999, ErrorRecovery.CATEGORY_NETWORK),
        )
        assertFalse(ErrorRecovery.isOfflineError(ErrorRecovery.CODE_BAD_CERT, ErrorRecovery.CATEGORY_SECURITY))
    }

    // --- Crash retire preserves identity ---

    @Test
    fun crashRetire_preservesTabIdentityWithGenerationBump() {
        val retired = ErrorRecovery.prepareCrashRetire(
            tabId = "tab-1",
            generation = 7L,
            currentUrl = "https://example.com/page?x=1#frag",
            fallbackUrl = "",
        )
        assertEquals("tab-1", retired.tabId)
        assertEquals(8L, retired.newGeneration)
        assertEquals("https://example.com/page", retired.safeFallbackUrl)
    }

    @Test
    fun crashRetire_withoutSafeUrlKeepsEmptyFallback() {
        val retired = ErrorRecovery.prepareCrashRetire(
            tabId = "tab-2",
            generation = 0L,
            currentUrl = "about:config",
            fallbackUrl = "",
        )
        assertEquals("tab-2", retired.tabId)
        assertEquals(1L, retired.newGeneration)
        assertEquals("", retired.safeFallbackUrl)
    }

    // --- Cert default-block ---

    @Test
    fun certDefault_cancelNeverBypasses() {
        // Cancel/dismiss (not confirmed) never bypasses, even if supported.
        assertTrue(ErrorRecovery.certShouldRemainBlocked(userConfirmedBypass = false, bypassSupported = true))
        assertTrue(ErrorRecovery.certShouldRemainBlocked(userConfirmedBypass = false, bypassSupported = false))
    }

    @Test
    fun certDefault_unsupportedBypassStaysBlocked() {
        // Explicit Proceed with no engine bypass support stays blocked.
        assertTrue(ErrorRecovery.certShouldRemainBlocked(userConfirmedBypass = true, bypassSupported = false))
    }

    @Test
    fun certDefault_confirmedAndSupportedOnlyPathUnblocks() {
        assertFalse(ErrorRecovery.certShouldRemainBlocked(userConfirmedBypass = true, bypassSupported = true))
    }

    // --- Empty/failed card selection ---

    @Test
    fun surface_emptyWorkspaceShowsEmptyCard() {
        assertEquals(
            ErrorRecovery.Surface.EMPTY,
            ErrorRecovery.selectSurface(
                hasTab = false,
                hasSession = false,
                isOffline = false,
                isCrashed = false,
                certBlocked = false,
                restoreFailed = false,
                hasSafeUrl = false,
            ),
        )
    }

    @Test
    fun surface_failedRestoreShowsCouldNotBeRestored() {
        assertEquals(
            ErrorRecovery.Surface.FAILED_RESTORE,
            ErrorRecovery.selectSurface(
                hasTab = true,
                hasSession = false,
                isOffline = false,
                isCrashed = false,
                certBlocked = false,
                restoreFailed = true,
                hasSafeUrl = false,
            ),
        )
    }

    @Test
    fun surface_blockingStatesWinInPriorityOrder() {
        // Cert > crash > offline > failed-restore.
        assertEquals(
            ErrorRecovery.Surface.CERT_BLOCKED,
            ErrorRecovery.selectSurface(true, true, true, true, true, true, true),
        )
        assertEquals(
            ErrorRecovery.Surface.CRASHED,
            ErrorRecovery.selectSurface(true, false, true, true, false, true, false),
        )
        assertEquals(
            ErrorRecovery.Surface.OFFLINE,
            ErrorRecovery.selectSurface(true, false, true, false, false, true, false),
        )
    }

    @Test
    fun surface_liveTabWithSessionIsLive() {
        assertEquals(
            ErrorRecovery.Surface.LIVE,
            ErrorRecovery.selectSurface(true, true, false, false, false, false, true),
        )
    }

    @Test
    fun offlinePage_isBundledLocalAsset() {
        assertEquals("offline.html", ErrorRecovery.OFFLINE_ASSET_PATH)
        assertTrue(ErrorRecovery.OFFLINE_PAGE_URL.startsWith("resource://android/assets/"))
        // The bundled page URL never passes the safe-URL gate, so it is
        // never persisted or reloaded as navigation state.
        assertNull(
            com.flowlynx.browser.storage.SafeNavigationUrl.produce(ErrorRecovery.OFFLINE_PAGE_URL),
        )
    }

    // --- OS Low Memory Killer (ContentDelegate.onKill) recovery ---

    @Test
    fun killRetire_standardTabPreservesCheckpointAndSafeFallback() {
        val retired = ErrorRecovery.prepareKillRetire(
            tabId = "tab-std",
            generation = 4L,
            currentUrl = "https://example.com/article?token=secret#top",
            fallbackUrl = "",
            isPrivate = false,
            hasCheckpoint = true,
        )
        assertEquals("tab-std", retired.tabId)
        assertEquals(5L, retired.newGeneration)
        assertEquals("https://example.com/article", retired.safeFallbackUrl)
        assertTrue(retired.preserveCheckpoint)
        assertEquals(RecoveryQuality.CHECKPOINT, retired.recoveryQuality)
    }

    @Test
    fun killRetire_privateTabNeverPreservesDiskCheckpoint() {
        val retired = ErrorRecovery.prepareKillRetire(
            tabId = "tab-priv",
            generation = 2L,
            currentUrl = "https://example.com/private?q=1",
            fallbackUrl = "",
            isPrivate = true,
            hasCheckpoint = true,
        )
        assertEquals(3L, retired.newGeneration)
        assertEquals("https://example.com/private", retired.safeFallbackUrl)
        assertFalse(retired.preserveCheckpoint)
        assertEquals(RecoveryQuality.RELOAD_ONLY, retired.recoveryQuality)
    }

    @Test
    fun killAutoRecover_reopensForegroundOnlyWhenSafeOrCheckpointed() {
        assertTrue(
            ErrorRecovery.shouldAutoRecoverKilledSession(
                isForeground = true,
                isPendingDeleteOrDismiss = false,
                hasSafeDestination = true,
                preserveCheckpoint = false,
            ),
        )
        assertTrue(
            ErrorRecovery.shouldAutoRecoverKilledSession(
                isForeground = true,
                isPendingDeleteOrDismiss = false,
                hasSafeDestination = false,
                preserveCheckpoint = true,
            ),
        )
        // Background tabs stay suspended (zero wasted RAM) until selected.
        assertFalse(
            ErrorRecovery.shouldAutoRecoverKilledSession(
                isForeground = false,
                isPendingDeleteOrDismiss = false,
                hasSafeDestination = true,
                preserveCheckpoint = true,
            ),
        )
        // Pending-delete tabs never auto-revive.
        assertFalse(
            ErrorRecovery.shouldAutoRecoverKilledSession(
                isForeground = true,
                isPendingDeleteOrDismiss = true,
                hasSafeDestination = true,
                preserveCheckpoint = true,
            ),
        )
    }
}
