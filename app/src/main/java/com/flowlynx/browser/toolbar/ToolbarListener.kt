package com.flowlynx.browser.toolbar

interface ToolbarListener {
    fun onGoCLicked(url: String)
    fun onBackClicked()
    fun onForwardClicked()

    /** Back long-press: open the chronological history sheet. */
    fun onBackLongPress() {}

    /** Forward long-press: open the chronological history sheet. */
    fun onForwardLongPress() {}
    fun onMenuClick()
    fun onTabsClick()
    fun onWorkspaceClick()

    /** Workspace pill long-press: fast switcher (tap opens the manager). */
    fun onWorkspaceLongPress() {}

    /** Tab badge long-press: New Tab / New Private Workspace / Close All Tabs. */
    fun onTabsLongPress() {}

    /** Lock/info target: open the basic origin dialog (no permission toggles). */
    fun onSecurityInfoClicked() {}

    /**
     * Spec 3.3 region-locked gestures. All default to no-ops so existing
     * implementers keep their tap/long-press routing unchanged.
     */

    /** Volatile preview label for a pill-scrub offset from the active tab. */
    fun scrubPreviewLabel(stepsFromStart: Int): String? = null

    /** Pill scrub release: activate the previewed tab exactly once. */
    fun onPillScrubCommit(stepsFromStart: Int) {}

    /** Pill scrub cancelled or returned to start: restore, no activation. */
    fun onPillScrubCancel() {}

    /**
     * Outer-dock horizontal release: switch one adjacent workspace in order
     * (positive = next, negative = previous); ends/cancel perform no switch.
     */
    fun onWorkspaceSwipe(direction: Int) {}

    /** Dock/badge upward swipe: open the existing tab-selection surface. */
    fun onDockSwipeUp() {}

    /**
     * Phone upward dock scrub (CAP-3): lock starts bounded capture; progress is
     * the clamped 0..1 hero value; end carries upward velocity in dp/ms and
     * cancellation so the host can spring commit or return to the page.
     * Returning false from start falls back to release-only [onDockSwipeUp].
     */
    fun onDockScrubStart(): Boolean = false
    fun onDockScrubProgress(progress: Float) {}
    fun onDockScrubEnd(progress: Float, upwardVelocityDpPerMs: Float, cancelled: Boolean) {}

    /** TalkBack/keyboard single-action equivalents of the drags. */
    fun onPreviousTab() {}
    fun onNextTab() {}
    fun onPreviousWorkspace() {}
    fun onNextWorkspace() {}

    /** Wide rail docking change (drag-to-dock, L/R toggle, or bubble expand). */
    fun onRailSideChanged(position: String) {}

    /** Wide rail Extensions shortcut tap. */
    fun onExtensionsClick() {}
}
