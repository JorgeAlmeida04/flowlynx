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
    @Transient var latestStateCopy: String? = null,
) {
    val hasSession: Boolean get() = session != null

    /**
     * Residency signal, separate from [recoveryQuality]: a tab with no live
     * session is SUSPENDED regardless of whether a CHECKPOINT file, a safe
     * reload URL, or nothing backs its recovery.
     */
    val isSuspended: Boolean get() = session == null
}
