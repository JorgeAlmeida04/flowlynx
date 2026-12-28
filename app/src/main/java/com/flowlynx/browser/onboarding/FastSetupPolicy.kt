package com.flowlynx.browser.onboarding

import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.toolbar.ZenSidebarPolicy
import com.flowlynx.browser.workspaces.WorkspaceTheme

/**
 * Pure-JVM policy and state transitions for Fast Setup onboarding (updated in v1.3.0).
 *
 * Kept strictly free of Android, Compose, and GeckoView imports so every
 * fresh-install vs. upgrader rule, reorganized 3/4-step flow, and default
 * selection rule stays deterministically unit-tested.
 */
object FastSetupPolicy {

    enum class Step {
        WELCOME,
        SEARCH_AND_UPDATES,
        MEDIA_YOUTUBE,
        TAB_MANAGER,
    }

    enum class StartupDecision {
        /** Brand-new install: persist `onboarding_completed = false` and show Fast Setup. */
        SHOW_FRESH_INSTALL,
        /** User closed the app mid-setup: resume Fast Setup cleanly. */
        RESUME_INCOMPLETE,
        /** Existing user upgrading: silently mark completed and never ambush with onboarding. */
        MIGRATE_EXISTING_USER,
        /** Onboarding already completed previously. */
        ALREADY_COMPLETED,
    }

    data class SetupSelections(
        val workspaceTheme: String = WorkspaceTheme.INDIGO_BLOOM.key,
        val searchEngineUrl: String = AppPreferences.DEFAULT_SEARCH_ENGINE_URL_VALUE,
        val enableUblock: Boolean = true,
        val backgroundPlayEnabled: Boolean = AppPreferences.DEFAULT_BACKGROUND_PLAY_ENABLED,
        val autoPipEnabled: Boolean = AppPreferences.DEFAULT_AUTO_PIP_ENABLED,
        val autoUpdateCheckEnabled: Boolean = AppPreferences.DEFAULT_AUTO_UPDATE_CHECK_ENABLED,
        val wideTabLayoutMode: String = AppPreferences.DEFAULT_WIDE_TAB_LAYOUT_MODE,
    )

    /** Default selections applied when the user accepts defaults or taps Skip. */
    fun defaultSelections(): SetupSelections = SetupSelections()

    /**
     * Decide whether to display Fast Setup on startup.
     *
     * Must be evaluated BEFORE startup seeds `ACTIVE_WORKSPACE_ID` into DataStore
     * so brand-new installs (`ACTIVE_WORKSPACE_ID` absent) remain cleanly
     * distinguishable from existing upgraders (`ACTIVE_WORKSPACE_ID` present).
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
     * Ordered steps for the active device class (v1.3.0 reorganized flow):
     * - Slab phones: `WELCOME -> SEARCH_AND_UPDATES -> MEDIA_YOUTUBE` (3 steps).
     * - Tablets & foldables: adds `TAB_MANAGER` (4 steps).
     */
    fun stepsForDevice(
        wideTabSettingState: ZenSidebarPolicy.WideTabSettingState,
    ): List<Step> = when (wideTabSettingState) {
        ZenSidebarPolicy.WideTabSettingState.DISABLED_SLAB_PHONE ->
            listOf(Step.WELCOME, Step.SEARCH_AND_UPDATES, Step.MEDIA_YOUTUBE)
        ZenSidebarPolicy.WideTabSettingState.ACTIVE_LARGE_SCREEN,
        ZenSidebarPolicy.WideTabSettingState.CLOSED_FOLDABLE_HINT,
        -> listOf(Step.WELCOME, Step.SEARCH_AND_UPDATES, Step.MEDIA_YOUTUBE, Step.TAB_MANAGER)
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
     * True when finishing or skipping should show the brief animated crest
     * "Setting up Flowlynx..." transition while bundled uBlock Origin installs.
     */
    fun shouldShowSettingUpTransition(selections: SetupSelections): Boolean =
        selections.enableUblock
}
