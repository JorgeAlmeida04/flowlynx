package com.flowlynx.browser.release

import com.flowlynx.browser.onboarding.FastSetupPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpgradeBannerPolicyTest {

    @Test
    fun upgradePill_neverShowsOnFreshInstallAndShowsOnceForUpgraders() {
        assertFalse(
            UpgradeBannerPolicy.shouldShowUpgradePill(
                onboardingDecision = FastSetupPolicy.StartupDecision.SHOW_FRESH_INSTALL,
                lastSeenVersionCode = null,
                currentVersionCode = 4,
            ),
        )
        assertFalse(
            UpgradeBannerPolicy.shouldShowUpgradePill(
                onboardingDecision = FastSetupPolicy.StartupDecision.RESUME_INCOMPLETE,
                lastSeenVersionCode = null,
                currentVersionCode = 4,
            ),
        )
        // v1.2.0 user has ONBOARDING_COMPLETED=true and no LAST_SEEN_VERSION_CODE yet.
        assertTrue(
            UpgradeBannerPolicy.shouldShowUpgradePill(
                onboardingDecision = FastSetupPolicy.StartupDecision.ALREADY_COMPLETED,
                lastSeenVersionCode = null,
                currentVersionCode = 4,
            ),
        )
        // Older v1.0.x migrator.
        assertTrue(
            UpgradeBannerPolicy.shouldShowUpgradePill(
                onboardingDecision = FastSetupPolicy.StartupDecision.MIGRATE_EXISTING_USER,
                lastSeenVersionCode = null,
                currentVersionCode = 4,
            ),
        )
        // Already seen v1.3.0 (versionCode = 4) -> never shown again.
        assertFalse(
            UpgradeBannerPolicy.shouldShowUpgradePill(
                onboardingDecision = FastSetupPolicy.StartupDecision.ALREADY_COMPLETED,
                lastSeenVersionCode = 4,
                currentVersionCode = 4,
            ),
        )
        // Future jump to v1.4.0 (versionCode = 5) -> shows again!
        assertTrue(
            UpgradeBannerPolicy.shouldShowUpgradePill(
                onboardingDecision = FastSetupPolicy.StartupDecision.ALREADY_COMPLETED,
                lastSeenVersionCode = 4,
                currentVersionCode = 5,
            ),
        )
    }

    @Test
    fun upgradePillCopy_disclosesAutoUpdateCheckOnlyOnNonPlayInstalls() {
        val play = UpgradeBannerPolicy.buildUpgradePill("1.5.3", isPlayStoreInstall = true)
        val sideload = UpgradeBannerPolicy.buildUpgradePill("1.5.3", isPlayStoreInstall = false)

        assertTrue(play.subtitle.contains("Background playback", ignoreCase = true))
        assertTrue(play.subtitle.contains("19 QA fixes", ignoreCase = true))
        assertFalse(play.subtitle.contains("update checks", ignoreCase = true))
        assertFalse(play.subtitle.contains("—"))

        assertTrue(sideload.subtitle.contains("Background playback", ignoreCase = true))
        assertTrue(sideload.subtitle.contains("auto update checks", ignoreCase = true))
        assertFalse(sideload.subtitle.contains("—"))
    }

    @Test
    fun notificationOptInPill_triggersOnlyAfterUpgradeSwipeWhenNotGrantedAndNotDismissed() {
        assertTrue(
            UpgradeBannerPolicy.shouldShowNotificationOptInAfterUpgradeSwipe(
                sdkInt = 34,
                notificationsAlreadyGranted = false,
                alreadyDismissed = false,
            ),
        )
        assertFalse(
            UpgradeBannerPolicy.shouldShowNotificationOptInAfterUpgradeSwipe(
                sdkInt = 32,
                notificationsAlreadyGranted = false,
                alreadyDismissed = false,
            ),
        )
        assertFalse(
            UpgradeBannerPolicy.shouldShowNotificationOptInAfterUpgradeSwipe(
                sdkInt = 34,
                notificationsAlreadyGranted = true,
                alreadyDismissed = false,
            ),
        )
        assertFalse(
            UpgradeBannerPolicy.shouldShowNotificationOptInAfterUpgradeSwipe(
                sdkInt = 34,
                notificationsAlreadyGranted = false,
                alreadyDismissed = true,
            ),
        )
        val pill = UpgradeBannerPolicy.resolveVisiblePill(
            showUpgradePill = false,
            currentVersionName = "1.5.1",
            isPlayStoreInstall = false,
            isOnStartPage = false,
            availableUpdateTag = null,
            availableUpdateUrl = null,
            dismissedUpdateTag = null,
            isSuppressed = false,
            showNotificationOptInPill = true,
        )
        assertTrue(pill is UpgradeBannerPolicy.BubblePillModel.EnableNotifications)
    }

    @Test
    fun resolveVisiblePill_handlesPrioritySuppressionAndStartPageUpdateNudge() {
        assertNull(
            UpgradeBannerPolicy.resolveVisiblePill(
                showUpgradePill = true,
                currentVersionName = "1.3.0",
                isPlayStoreInstall = false,
                isOnStartPage = true,
                availableUpdateTag = "v1.3.1",
                availableUpdateUrl = "https://github.com/JorgeAlmeida04/flowlynx/releases/tag/v1.3.1",
                dismissedUpdateTag = null,
                isSuppressed = true,
            ),
        )

        val updateOnStart = UpgradeBannerPolicy.resolveVisiblePill(
            showUpgradePill = false,
            currentVersionName = "1.3.0",
            isPlayStoreInstall = false,
            isOnStartPage = true,
            availableUpdateTag = "v1.3.1",
            availableUpdateUrl = "https://github.com/JorgeAlmeida04/flowlynx/releases/tag/v1.3.1",
            dismissedUpdateTag = null,
            isSuppressed = false,
        )
        assertNotNull(updateOnStart)
        assertTrue(updateOnStart is UpgradeBannerPolicy.BubblePillModel.UpdateAvailable)
        assertEquals("v1.3.1", (updateOnStart as UpgradeBannerPolicy.BubblePillModel.UpdateAvailable).latestTag)

        // Update nudge never shows on Play Store or off the Start Page or after dismiss.
        assertNull(
            UpgradeBannerPolicy.resolveVisiblePill(
                showUpgradePill = false,
                currentVersionName = "1.3.0",
                isPlayStoreInstall = true,
                isOnStartPage = true,
                availableUpdateTag = "v1.3.1",
                availableUpdateUrl = null,
                dismissedUpdateTag = null,
                isSuppressed = false,
            ),
        )
        assertNull(
            UpgradeBannerPolicy.resolveVisiblePill(
                showUpgradePill = false,
                currentVersionName = "1.3.0",
                isPlayStoreInstall = false,
                isOnStartPage = false,
                availableUpdateTag = "v1.3.1",
                availableUpdateUrl = null,
                dismissedUpdateTag = null,
                isSuppressed = false,
            ),
        )
        assertNull(
            UpgradeBannerPolicy.resolveVisiblePill(
                showUpgradePill = false,
                currentVersionName = "1.3.0",
                isPlayStoreInstall = false,
                isOnStartPage = true,
                availableUpdateTag = "v1.3.1",
                availableUpdateUrl = null,
                dismissedUpdateTag = "v1.3.1",
                isSuppressed = false,
            ),
        )
    }
}
