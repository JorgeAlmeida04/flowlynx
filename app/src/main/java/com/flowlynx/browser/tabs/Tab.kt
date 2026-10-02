package com.flowlynx.browser.tabs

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
 */
data class Tab(
    val id: UUID = UUID.randomUUID(),
    var session: GeckoSession? = null,
    var currentUrl: String = "",
    var title: String = "",
    var generation: Long = 0L,
    var pendingDelete: Boolean = false,
    var lastActiveSeq: Long = 0L,
) {
    val hasSession: Boolean get() = session != null
}
