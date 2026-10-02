package com.flowlynx.browser.recovery

/**
 * Recovery quality for one tab, independent of session residency.
 *
 * Residency (whether [com.flowlynx.browser.tabs.Tab.session] is live) never
 * doubles as recovery quality: a resident tab may still be RELOAD_ONLY, and
 * a nonresident tab may hold a CHECKPOINT file.
 */
enum class RecoveryQuality {
    /** Sanitized encrypted checkpoint committed; restore may be attempted. */
    CHECKPOINT,

    /** No opaque state; reload the revalidated safe URL or show empty card. */
    RELOAD_ONLY,

    /** No recovery information yet (fresh/empty tab). */
    NONE,
}
