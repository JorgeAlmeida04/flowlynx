package com.flowlynx.browser.extensions

/**
 * Spec 5.3 pure-JVM guard for the single bounded extension action popup.
 *
 * Pure JVM logic only: no Android and no GeckoView imports so every rule
 * stays unit-testable. Engine wiring (`WebExtension.setActionDelegate` +
 * `Action.click()` + popup `GeckoSession` lifecycle) lives in `MainActivity`,
 * which reuses the single `FlowlynxApp.runtime` and calls into these helpers.
 *
 * Never persisted: popup extension ids, popup URLs, and popup DOM state stay
 * in memory for the open popup at hand; only sanitized outcome codes may be
 * logged.
 */
object ExtensionPopupGuard {

    // Sanitized outcome codes. Only these leave the popup path.
    const val OUTCOME_POPUP_OPENED = "popup_opened"
    const val OUTCOME_POPUP_REPLACED = "popup_replaced"
    const val OUTCOME_POPUP_CLOSED = "popup_closed"
    const val OUTCOME_POPUP_DENIED_PRIVATE = "popup_denied_private"
    const val OUTCOME_POPUP_UNSUPPORTED = "popup_unsupported"
    const val OUTCOME_POPUP_FAILED = "popup_failed"

    /** Fraction of the viewport height bounding the popup container. */
    const val POPUP_MAX_HEIGHT_FRACTION = 0.6f

    /** Delayed fallback after `Action.click()` with no engine popup callback. */
    const val OPEN_FALLBACK_DELAY_MILLIS = 2000L

    /**
     * Exactly-one auxiliary popup slot, independent of the browser-tab
     * resident pool. Replacing the open popup requires the caller to close
     * the prior session before opening another; every mutating call is
     * idempotent so double-teardown is a no-op.
     */
    class PopupSlot {
        private var openId: String? = null

        /** Currently bound popup extension id, or null when empty. */
        fun current(): String? = openId

        fun isOpen(): Boolean = openId != null

        /**
         * Acquire the empty slot for [id]. True only for a fresh open on an
         * empty slot; false when the slot is held or [id] is blank.
         */
        fun tryAcquire(id: String): Boolean {
            if (id.isBlank()) return false
            if (openId != null) return false
            openId = id
            return true
        }

        /**
         * Acquire-or-replace decision for [id]. Blank ids never acquire.
         * The caller closes [AcquireResult.Replaced.priorId] before opening
         * [id]; [AcquireResult.AlreadyOpen] is a no-op re-request.
         */
        fun acquireOrReplace(id: String): AcquireResult {
            if (id.isBlank()) return AcquireResult.Rejected
            val current = openId
            if (current == null) {
                openId = id
                return AcquireResult.Opened
            }
            if (current == id) return AcquireResult.AlreadyOpen
            openId = id
            return AcquireResult.Replaced(current)
        }

        /**
         * Release the slot held by [id]. True only when this call actually
         * closed the slot; wrong ids, null, and double-release return false.
         */
        fun release(id: String?): Boolean {
            if (id.isNullOrBlank()) return false
            if (openId == null || openId != id) return false
            openId = null
            return true
        }

        /** Release whoever holds the slot; false when already empty. */
        fun releaseAny(): Boolean {
            if (openId == null) return false
            openId = null
            return true
        }
    }

    /** Outcome of [PopupSlot.acquireOrReplace]. */
    sealed interface AcquireResult {
        data object Opened : AcquireResult
        data class Replaced(val priorId: String) : AcquireResult
        data object AlreadyOpen : AcquireResult
        data object Rejected : AcquireResult
    }

    /**
     * Derive the private render context from workspace/tab privacy flags.
     * Pure JVM (boolean params, no Android imports) so the caller's
     * workspace-to-context mapping stays unit-tested beside [canRenderPopup].
     * Private when the workspace or its active tab is private.
     */
    fun isPrivateContext(workspaceIsPrivate: Boolean, activeTabIsPrivate: Boolean): Boolean =
        workspaceIsPrivate || activeTabIsPrivate

    /**
     * Private-context render gate. A standard popup never exposes private
     * content: private contexts render only when the extension is explicitly
     * authorized for private browsing (default-deny, mirroring the install
     * path `setAllowedInPrivateBrowsing(ext, false)`).
     */
    fun canRenderPopup(isPrivateContext: Boolean, allowedInPrivate: Boolean): Boolean =
        !isPrivateContext || allowedInPrivate

    /**
     * Sanitized outcome for an acquire decision. Null means the caller shows
     * no notice (already-open re-request); only the returned token may be
     * logged.
     */
    fun outcomeForAcquire(result: AcquireResult): String? = when (result) {
        AcquireResult.Opened -> OUTCOME_POPUP_OPENED
        is AcquireResult.Replaced -> OUTCOME_POPUP_REPLACED
        AcquireResult.AlreadyOpen -> null
        AcquireResult.Rejected -> OUTCOME_POPUP_FAILED
    }

    /**
     * Bounded popup container height in pixels: at most 60% of the viewport
     * height, never negative. Viewport height comes from the caller; the math
     * stays pure-JVM and unit-tested.
     */
    fun popupMaxHeightPx(viewportHeightPx: Int): Int {
        if (viewportHeightPx <= 0) return 0
        return (viewportHeightPx * POPUP_MAX_HEIGHT_FRACTION).toInt().coerceAtLeast(0)
    }
}
