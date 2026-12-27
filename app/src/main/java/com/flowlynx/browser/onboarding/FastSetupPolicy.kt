package com.flowlynx.browser.onboarding

import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.toolbar.ZenSidebarPolicy
import com.flowlynx.browser.workspaces.WorkspaceTheme

/**
 * Pure-JVM policy and state transitions for v1.1.0 Fast Setup onboarding.
 *
 * Kept strictly free of Android, Compose, and GeckoView imports so every
 * fresh-install vs. v1.0-upgrader rule, slab-phone skip rule, and default
 * selection rule stays deterministically unit-tested.
 */
object FastSetupPolicy {

    enum class Step {
        WELCOME,
        QUICK_SETUP,
        TAB_MANAGER,
    }

    enum class StartupDecision {
        /** Brand-new install: persist `onboarding_completed = false` and show Fast Setup. */
        SHOW_FRESH_INSTALL,
        /** User closed the app mid-setup: resume Fast Setup cleanly. */
        RESUME_INCOMPLETE,
        /** Existing v1.0.x user upgrading: silently mark completed and never ambush with onboarding. */
        MIGRATE_EXISTING_USER,
        /** Onboarding already completed previously. */
        ALREADY_COMPLETED,
    }

    data class SetupSelections(
        val workspaceTheme: String = WorkspaceTheme.INDIGO_BLOOM.key,
        val searchEngineUrl: String = AppPreferences.DEFAULT_SEARCH_ENGINE_URL_VALUE,
        val enableUblock: Boolean = true,
        val wideTabLayoutMode: String = AppPreferences.DEFAULT_WIDE_TAB_LAYOUT_MODE,
    )

    /** Default selections applied when the user accepts defaults or taps Skip. */
    fun defaultSelections(): SetupSelections = SetupSelections()

    /**
     * Decide whether to display Fast Setup on startup.
     *
     * Must be evaluated BEFORE startup seeds `ACTIVE_WORKSPACE_ID` into DataStore
     * so brand-new installs (`ACTIVE_WORKSPACE_ID` absent) remain cleanly
     * distinguishable from existing v1.0.x upgraders (`ACTIVE_WORKSPACE_ID` present).
     */
    fun resolveStartupDecision(
        onboardingCompleted: Boolean?,
        hasExistingWorkspacePointer: Boolean,
    ): StartupDecision = when (onboardingCompleted) {
        true -> StartupDecision.ALREADY_COMPLETED
        false -> StartupDecision.RESUME_INCOMPLETE
        null -> if (hasExistingWorkspacePointer) {
            StartupDecision.MIGRATE_EXISTING_USER
        } else {
            StartupDecision.SHOW_FRESH_INSTALL
        }
    }

    /** True when Fast Setup should be presented to the user. */
    fun shouldShowOnboarding(decision: StartupDecision): Boolean =
        decision == StartupDecision.SHOW_FRESH_INSTALL ||
            decision == StartupDecision.RESUME_INCOMPLETE

    /**
     * Ordered steps for the active device class:
     * - Slab phones automatically skip Tab Manager (`WELCOME -> QUICK_SETUP`).
     * - Tablets and foldables include Tab Manager (`WELCOME -> QUICK_SETUP -> TAB_MANAGER`).
     */
    fun stepsForDevice(
        wideTabSettingState: ZenSidebarPolicy.WideTabSettingState,
    ): List<Step> = when (wideTabSettingState) {
        ZenSidebarPolicy.WideTabSettingState.DISABLED_SLAB_PHONE ->
            listOf(Step.WELCOME, Step.QUICK_SETUP)
        ZenSidebarPolicy.WideTabSettingState.ACTIVE_LARGE_SCREEN,
        ZenSidebarPolicy.WideTabSettingState.CLOSED_FOLDABLE_HINT,
        -> listOf(Step.WELCOME, Step.QUICK_SETUP, Step.TAB_MANAGER)
    }

    fun nextStep(steps: List<Step>, current: Step): Step? {
        val idx = steps.indexOf(current)
        if (idx < 0 || idx >= steps.lastIndex) return null
        return steps[idx + 1]
    }

    fun previousStep(steps: List<Step>, current: Step): Step? {
        val idx = steps.indexOf(current)
        if (idx <= 0) return null
        return steps[idx - 1]
    }

    fun isLastStep(steps: List<Step>, current: Step): Boolean =
        steps.lastOrNull() == current

    /**
     * True when finishing or skipping should show the brief "Setting up Flowlynx..."
     * transition while bundled uBlock Origin installs. Disabled users skip it completely.
     */
    fun shouldShowSettingUpTransition(selections: SetupSelections): Boolean =
        selections.enableUblock
}
