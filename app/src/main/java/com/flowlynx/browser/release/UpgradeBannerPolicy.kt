package com.flowlynx.browser.release

import com.flowlynx.browser.onboarding.FastSetupPolicy

/**
 * Pure-JVM policy governing the dismissible floating "What's new" upgrade pill
 * and shared non-Play "Update available" Start Page pill.
 *
 * Guarantees fresh installs (where Fast Setup runs) NEVER see the upgrade pill,
 * while returning v1.2.0 upgraders (who lack `LAST_SEEN_VERSION_CODE`) see it
 * once until tapped or swiped away. On non-Play installs, copy explicitly
 * discloses that automatic update checks are enabled alongside Background Play
 * and Auto-PiP.
 */
object UpgradeBannerPolicy {

    sealed interface BubblePillModel {
        data class UpgradeWhatsNew(
            val versionName: String,
            val title: String,
            val subtitle: String,
        ) : BubblePillModel

        data class EnableNotifications(
            val title: String,
            val subtitle: String,
        ) : BubblePillModel

        data class UpdateAvailable(
            val latestTag: String,
            val releaseUrl: String,
            val title: String,
            val subtitle: String,
        ) : BubblePillModel
    }

    /**
     * Decide on cold startup (pre-seed) whether the returning-user upgrade pill
     * should be surfaced for [currentVersionCode].
     */
    fun shouldShowUpgradePill(
        onboardingDecision: FastSetupPolicy.StartupDecision,
        lastSeenVersionCode: Int?,
        currentVersionCode: Int,
    ): Boolean {
        if (currentVersionCode <= 0) return false
        // Fresh installs and incomplete onboarding see Fast Setup, never the upgrade pill.
        if (FastSetupPolicy.shouldShowOnboarding(onboardingDecision)) return false
        // v1.2.0 and earlier upgraders have lastSeenVersionCode == null; future upgraders have < current.
        return lastSeenVersionCode == null || lastSeenVersionCode < currentVersionCode
    }

    /** Build Play-store-safe or non-Play-disclosing copy for the upgrade pill. */
    fun buildUpgradePill(
        versionName: String,
        isPlayStoreInstall: Boolean,
    ): BubblePillModel.UpgradeWhatsNew {
        val cleanVersion = versionName.trim().ifEmpty { ReleaseNotesPolicy.LATEST_VERSION_NAME }
        val subtitle = if (isPlayStoreInstall) {
            "Global History, M3 Download Manager & quick-close Private Workspaces. Tap for What's new"
        } else {
            "Global History, M3 Download Manager, quick-close Private Workspaces & auto update checks on. Tap for details"
        }
        return BubblePillModel.UpgradeWhatsNew(
            versionName = cleanVersion,
            title = "Flowlynx v$cleanVersion is live",
            subtitle = subtitle,
        )
    }

    /**
     * Build the conditional second floating pill shown only if an upgrader
     * swiped away the What's New pill without granting notifications yet.
     */
    fun buildNotificationOptInPill(): BubblePillModel.EnableNotifications =
        BubblePillModel.EnableNotifications(
            title = "Enable notifications",
            subtitle = "Tap to allow Download Manager & Close Private Workspaces",
        )

    /**
     * Decide whether dismissing (swiping) the What's New pill should surface
     * the fallback notification opt-in pill.
     */
    fun shouldShowNotificationOptInAfterUpgradeSwipe(
        sdkInt: Int,
        notificationsAlreadyGranted: Boolean,
        alreadyDismissed: Boolean,
    ): Boolean = sdkInt >= 33 && !notificationsAlreadyGranted && !alreadyDismissed

    /**
     * Resolve which floating bubble pill (if any) should be shown right now.
     * Upgrade pill takes priority globally (except when suppressed by overlays);
     * conditional notification opt-in pill follows if armed; non-Play Update
     * Available pill surfaces only on the Start Page.
     */
    fun resolveVisiblePill(
        showUpgradePill: Boolean,
        currentVersionName: String,
        isPlayStoreInstall: Boolean,
        isOnStartPage: Boolean,
        availableUpdateTag: String?,
        availableUpdateUrl: String?,
        dismissedUpdateTag: String?,
        isSuppressed: Boolean,
        showNotificationOptInPill: Boolean = false,
    ): BubblePillModel? {
        if (isSuppressed) return null
        if (showUpgradePill) {
            return buildUpgradePill(currentVersionName, isPlayStoreInstall)
        }
        if (showNotificationOptInPill) {
            return buildNotificationOptInPill()
        }
        if (!isPlayStoreInstall &&
            isOnStartPage &&
            !availableUpdateTag.isNullOrBlank() &&
            availableUpdateTag != dismissedUpdateTag
        ) {
            return BubblePillModel.UpdateAvailable(
                latestTag = availableUpdateTag,
                releaseUrl = UpdateCheckPolicy.sanitizeReleaseUrl(availableUpdateUrl),
                title = "Update $availableUpdateTag available",
                subtitle = "Tap to open GitHub Releases",
            )
        }
        return null
    }
}
