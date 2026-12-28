package com.flowlynx.browser.onboarding

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.toolbar.ZenSidebarPolicy
import com.flowlynx.browser.workspaces.WorkspaceTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FastSetupPolicyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun startupDecision_separatesFreshInstallFromUpgraderAndIncomplete() {
        val fresh = FastSetupPolicy.resolveStartupDecision(
            onboardingCompleted = null,
            hasExistingWorkspacePointer = false,
        )
        assertEquals(FastSetupPolicy.StartupDecision.SHOW_FRESH_INSTALL, fresh)
        assertTrue(FastSetupPolicy.shouldShowOnboarding(fresh))

        val incomplete = FastSetupPolicy.resolveStartupDecision(
            onboardingCompleted = false,
            hasExistingWorkspacePointer = true,
        )
        assertEquals(FastSetupPolicy.StartupDecision.RESUME_INCOMPLETE, incomplete)
        assertTrue(FastSetupPolicy.shouldShowOnboarding(incomplete))

        val upgrader = FastSetupPolicy.resolveStartupDecision(
            onboardingCompleted = null,
            hasExistingWorkspacePointer = true,
        )
        assertEquals(FastSetupPolicy.StartupDecision.MIGRATE_EXISTING_USER, upgrader)
        assertFalse(FastSetupPolicy.shouldShowOnboarding(upgrader))

        val done = FastSetupPolicy.resolveStartupDecision(
            onboardingCompleted = true,
            hasExistingWorkspacePointer = true,
        )
        assertEquals(FastSetupPolicy.StartupDecision.ALREADY_COMPLETED, done)
        assertFalse(FastSetupPolicy.shouldShowOnboarding(done))
    }

    @Test
    fun stepsForDevice_usesReorganizedThreeAndFourStepFlow() {
        val phoneSteps = FastSetupPolicy.stepsForDevice(
            ZenSidebarPolicy.WideTabSettingState.DISABLED_SLAB_PHONE,
        )
        assertEquals(
            listOf(
                FastSetupPolicy.Step.WELCOME,
                FastSetupPolicy.Step.SEARCH_AND_UPDATES,
                FastSetupPolicy.Step.MEDIA_YOUTUBE,
            ),
            phoneSteps,
        )
        assertNull(FastSetupPolicy.previousStep(phoneSteps, FastSetupPolicy.Step.WELCOME))
        assertEquals(
            FastSetupPolicy.Step.SEARCH_AND_UPDATES,
            FastSetupPolicy.nextStep(phoneSteps, FastSetupPolicy.Step.WELCOME),
        )
        assertEquals(
            FastSetupPolicy.Step.MEDIA_YOUTUBE,
            FastSetupPolicy.nextStep(phoneSteps, FastSetupPolicy.Step.SEARCH_AND_UPDATES),
        )
        assertTrue(FastSetupPolicy.isLastStep(phoneSteps, FastSetupPolicy.Step.MEDIA_YOUTUBE))
        assertNull(FastSetupPolicy.nextStep(phoneSteps, FastSetupPolicy.Step.MEDIA_YOUTUBE))

        val tabletSteps = FastSetupPolicy.stepsForDevice(
            ZenSidebarPolicy.WideTabSettingState.ACTIVE_LARGE_SCREEN,
        )
        val foldableSteps = FastSetupPolicy.stepsForDevice(
            ZenSidebarPolicy.WideTabSettingState.CLOSED_FOLDABLE_HINT,
        )
        val expectedWide = listOf(
            FastSetupPolicy.Step.WELCOME,
            FastSetupPolicy.Step.SEARCH_AND_UPDATES,
            FastSetupPolicy.Step.MEDIA_YOUTUBE,
            FastSetupPolicy.Step.TAB_MANAGER,
        )
        assertEquals(expectedWide, tabletSteps)
        assertEquals(expectedWide, foldableSteps)
        assertEquals(
            FastSetupPolicy.Step.TAB_MANAGER,
            FastSetupPolicy.nextStep(tabletSteps, FastSetupPolicy.Step.MEDIA_YOUTUBE),
        )
        assertEquals(
            FastSetupPolicy.Step.MEDIA_YOUTUBE,
            FastSetupPolicy.previousStep(tabletSteps, FastSetupPolicy.Step.TAB_MANAGER),
        )
        assertTrue(FastSetupPolicy.isLastStep(tabletSteps, FastSetupPolicy.Step.TAB_MANAGER))
    }

    @Test
    fun defaultSelectionsAndSettingUpTransition_enableMediaYouTubeTrioAndAutoUpdate() {
        val defaults = FastSetupPolicy.defaultSelections()
        assertEquals(WorkspaceTheme.INDIGO_BLOOM.key, defaults.workspaceTheme)
        assertEquals(AppPreferences.DEFAULT_SEARCH_ENGINE_URL_VALUE, defaults.searchEngineUrl)
        assertTrue(defaults.enableUblock)
        assertTrue(defaults.backgroundPlayEnabled)
        assertTrue(defaults.autoPipEnabled)
        assertTrue(defaults.autoUpdateCheckEnabled)
        assertEquals(AppPreferences.DEFAULT_WIDE_TAB_LAYOUT_MODE, defaults.wideTabLayoutMode)
        assertTrue(FastSetupPolicy.shouldShowSettingUpTransition(defaults))

        val withoutUblock = defaults.copy(enableUblock = false)
        assertFalse(FastSetupPolicy.shouldShowSettingUpTransition(withoutUblock))
    }

    @Test
    fun dataStore_persistsOnboardingCompletedDistinctFromUnset() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val file = File(tempFolder.root, "onboarding.preferences_pb")
            val store = PreferenceDataStoreFactory.create(scope = scope) { file }
            val prefs = AppPreferences(store)

            assertNull(prefs.onboardingCompleted.first())
            val rawInitial = prefs.readRawPreferencesSnapshot()
            assertNull(prefs.onboardingCompletedFrom(rawInitial))

            prefs.setOnboardingCompleted(false)
            assertEquals(false, prefs.onboardingCompleted.first())

            prefs.setOnboardingCompleted(true)
            assertEquals(true, prefs.onboardingCompleted.first())
        } finally {
            scope.cancel()
        }
    }
}
