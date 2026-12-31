package com.flowlynx.browser.tabs

import com.flowlynx.browser.recovery.RecoveryQuality
import org.mozilla.geckoview.GeckoSession
import java.util.UUID

/**
 * Single browser tab with a stable identity.
 *
 * - [id] is stable across reorder/persistence and is the only identifier
 *   ever written to storage (never positional row IDs).
 * - [session] is null until first navigation: empty/new tabs allocate no
 *   engine session. Closing releases via `close()` and nulls the reference.
 * - [generation] invalidates async engine callbacks: every permanent close
 *   bumps it and marks [pendingDelete]; stale location/title callbacks whose
 *   generation mismatches are rejected without UI mutation.
 * - Only safe reopen identifiers derived via SafeNavigationUrl are persisted;
 *   [currentUrl]/[title] (full URLs, titles) are never stored.
 * - [recoveryQuality] is independent of residency ([session] nullability):
 *   it records whether an encrypted sanitized checkpoint (CHECKPOINT), a
 *   safe-URL reload (RELOAD_ONLY), or nothing (NONE) backs recovery.
 *   [recoveryFallbackUrl] holds only a revalidated safe URL or empty.
 * - [isPrivate] marks the private privacy class: private snapshots are
 *   rejected before serialization and never reach file/cache/backup/log.
 * - [latestStateCopy] is a transient in-memory engine snapshot copy taken on
 *   Main; it is never persisted, logged, or used as a residency signal.
 */
data class Tab(
    val id: UUID = UUID.randomUUID(),
    var session: GeckoSession? = null,
    var currentUrl: String = "",
    var title: String = "",
    var generation: Long = 0L,
    /** Durable authenticated authority; independent of RAM callback generation. */
    var checkpointRevision: Long = 0L,
    /** RAM-only document identity; session lifetime/generation can span many documents. */
    var previewDocumentRevision: Long = 0L,
    var previewDocumentReady: Boolean = true,
    var pendingDelete: Boolean = false,
    /**
     * Rolling-batch dismiss hold separate from [pendingDelete]: the entry is
     * hidden from visible lists but the object + live session are retained
     * for Undo. Cleared on undo-restore; converted to [pendingDelete] with a
     * generation bump only on commit/expiry. Never persisted; `currentUrl`,
     * `title`, and `latestStateCopy` are never written to storage.
     */
    var pendingDismiss: Boolean = false,
    var lastActiveSeq: Long = 0L,
    var isPrivate: Boolean = false,
    var recoveryQuality: RecoveryQuality = RecoveryQuality.NONE,
    var recoveryFallbackUrl: String = "",
    /**
     * Shared-pin flag (story 2.5): structural metadata on the standard tab,
     * distinct from the background-audio residency pin. When true, a shared
     * entry referencing this tab's stable UUID appears in every standard
     * workspace; opening it switches to the owning workspace/account.
     * Never set on private tabs; never grants residency exemption; never
     * inherited by same-workspace Duplicate. Persisted for standard tabs only.
     */
    var isSharedPinned: Boolean = false,
    /**
     * Inline destination recovery (story 2.5, RAM-only): true when the last
     * committed navigation failed and inline `Retry` is available on the
     * destination row. Never persisted; never carries URLs/titles.
     */
    var loadFailed: Boolean = false,
    /** RAM-only: true while destination navigation/retry is actively loading. */
    var isReloading: Boolean = false,
    /**
     * Spec 6.2 per-tab Desktop Site mode. RAM source of truth; the durable
     * counterpart lives on [com.flowlynx.browser.storage.TabEntity.desktopSite]
     * for standard tabs only (written via
     * `MetadataRepository.setTabDesktopSite`, hydrated at cold start).
     * Private tabs keep this RAM-only and never persist it. Sessions are
     * built with this mode before `open(runtime)`; toggling rebuilds the
     * session (live settings are never mutated) and reloads the page.
     */
    var desktopSite: Boolean = false,
    /**
     * Spec 6.3 engine-truthful security state (RAM-only, never persisted or
     * logged): the last `onSecurityChange.isSecure` signal for the tab's
     * current document, or null when no signal arrived yet (fresh/suspended
     * tab). Reset to null on committed cross-document navigation so the
     * lock icon falls back to the scheme-derived state instead of showing a
     * stale value.
     */
    var isSecure: Boolean? = null,
    /** RAM-only: true while a retry is queued/in flight (single-flight gate). */
    var retryInFlight: Boolean = false,
    /**
     * Spec 3.6 transient error flags (RAM-only, never persisted/logged).
     * Reuse the [loadFailed] pattern: each distinguishes card copy without
     * durable state. Cleared on the next committed location or explicit
     * retry/reload; never carry URLs/titles.
     */
    /** RAM-only: true when the last navigation failed offline/DNS/reset. */
    var isOffline: Boolean = false,
    /** RAM-only: specific network error classification (offline vs DNS NXDOMAIN vs connection failed). */
    @Transient var networkErrorKind: com.flowlynx.browser.recovery.ErrorRecovery.NetworkErrorKind =
        com.flowlynx.browser.recovery.ErrorRecovery.NetworkErrorKind.OFFLINE,
    /** RAM-only: true after a content crash retired the session. */
    var isCrashed: Boolean = false,
    /** RAM-only: true while a TLS failure blocks loading. Default-block. */
    var certBlocked: Boolean = false,
    /**
     * RAM-only: true when the engine actually holds a cached copy worth
     * offering. The offline cached-version button renders only when true.
     */
    var hasCachedCopy: Boolean = false,
    /**
     * RAM-only: true when a restore was attempted but no safe URL exists,
     * so the card reads "This page could not be restored" instead of the
     * fresh-workspace empty copy. Never claims preserved state.
     */
    var restoreFailed: Boolean = false,
    @Transient var latestStateCopy: String? = null,
    /**
     * RAM-only HTML5 fullscreen state reported by `GeckoSession.ContentDelegate.onFullScreen`.
     * Lives on the Application-scoped [Tab] so rotation and Activity recreation keep
     * immersive mode locked; never persisted.
     */
    @Transient var isFullscreen: Boolean = false,
    /** RAM-only page load status for pill-integrated loading animation and pull-to-refresh. */
    @Transient var isLoading: Boolean = false,
    @Transient var loadProgress: Int = 0,
    /** RAM-only flag set once the current document paints or activates media (used to settle stalled streams). */
    @Transient var hasPaintedCurrentDocument: Boolean = false,
    /** RAM-only pre-navigation state restored if GeckoView resolves the request as an external download. */
    @Transient var pendingNavigationSnapshot: com.flowlynx.browser.downloads.PendingNavigationSnapshot? = null,
    /** RAM-only live session history stack synchronized from `GeckoSession.HistoryDelegate.onHistoryStateChange`. */
    @Transient var liveHistorySnapshot: com.flowlynx.browser.history.HistoryInspector.HistorySnapshot? = null,
) {
    val hasSession: Boolean get() = session != null

    /**
     * Residency signal, separate from [recoveryQuality]: a tab with no live
     * session is SUSPENDED regardless of whether a CHECKPOINT file, a safe
     * reload URL, or nothing backs its recovery.
     */
    val isSuspended: Boolean get() = session == null
}
