package com.flowlynx.browser.privacy

/**
 * Pure-JVM policy for the OS-level "Close all private workspaces" notification,
 * previous-standard-workspace return pointer, and unified notification opt-in
 * decisions (v1.5.1).
 *
 * Strict privacy guarantees:
 * - Notification copy NEVER contains URLs, page titles, or workspace names.
 * - Swiping the notification away NEVER closes private workspaces (tap-only).
 * - Tapping when the process was cold-killed cancels the stale notification
 *   without booting GeckoView.
 * - Tapping while Flowlynx is in the background performs a silent background
 *   wipe without launching the Activity.
 * - Tapping while Flowlynx is in the foreground on a Private Workspace wipes
 *   all private workspaces and snaps back to the previously active standard
 *   workspace and tab.
 */
object PrivateWorkspaceNotificationPolicy {

    const val CHANNEL_ID = "flowlynx_private_workspaces"
    const val CHANNEL_NAME = "Private workspaces"
    const val CHANNEL_DESCRIPTION = "Quick action to close all open private workspaces"
    const val NOTIFICATION_ID = 4102

    const val ACTION_CLOSE_ALL_PRIVATE_WORKSPACES =
        "com.flowlynx.action.CLOSE_ALL_PRIVATE_WORKSPACES"

    const val NOTIFICATION_TITLE = "Close all private workspaces"
    const val NOTIFICATION_BODY = "Tap to close all open private workspaces"

    /** Notification is active whenever at least one private workspace exists in RAM. */
    fun shouldShowNotification(
        privateWorkspaceCount: Int,
        notificationsAllowed: Boolean,
    ): Boolean = privateWorkspaceCount > 0 && notificationsAllowed

    /** Swiping the notification away (or Android Clear All) never wipes private state. */
    fun shouldCloseOnSwipeDismiss(): Boolean = false

    enum class NotificationTapResolution {
        /** Process was dead / zero private workspaces exist -> cancel notification silently without booting GeckoView. */
        CANCEL_STALE_ONLY,
        /** App is in background -> silently wipe all private workspaces without bringing Activity to foreground. */
        BACKGROUND_SILENT_WIPE,
        /** App is in foreground -> wipe all private workspaces and restore prior standard workspace/tab if currently in private mode. */
        FOREGROUND_WIPE_AND_RETURN,
    }

    fun resolveTapAction(
        hasLivePrivateWorkspaces: Boolean,
        isAppInForeground: Boolean,
    ): NotificationTapResolution = when {
        !hasLivePrivateWorkspaces -> NotificationTapResolution.CANCEL_STALE_ONLY
        isAppInForeground -> NotificationTapResolution.FOREGROUND_WIPE_AND_RETURN
        else -> NotificationTapResolution.BACKGROUND_SILENT_WIPE
    }

    /**
     * Resolve which standard workspace to return to after closing private
     * workspace(s): prefer [lastStandardWorkspaceId] if it still exists among
     * remaining standard workspaces; otherwise fall back to the first standard
     * workspace in order (or null if none exist).
     */
    fun resolveReturnStandardWorkspaceId(
        remainingStandardIds: List<String>,
        lastStandardWorkspaceId: String?,
    ): String? {
        if (remainingStandardIds.isEmpty()) return null
        if (lastStandardWorkspaceId != null && lastStandardWorkspaceId in remainingStandardIds) {
            return lastStandardWorkspaceId
        }
        return remainingStandardIds.first()
    }

    enum class PermissionButtonAction {
        /** Permission is already granted (or API < 33) -> show bottom Toast "Notifications are already enabled". */
        SHOW_ALREADY_GRANTED_TOAST,
        /** Request runtime POST_NOTIFICATIONS permission via OS dialog. */
        REQUEST_RUNTIME_PERMISSION,
        /** Permanently denied at OS level -> open Android App Notification Settings. */
        OPEN_APP_NOTIFICATION_SETTINGS,
    }

    fun resolvePermissionButtonAction(
        sdkInt: Int,
        isGranted: Boolean,
        hasRequestedBefore: Boolean,
        shouldShowRationale: Boolean,
    ): PermissionButtonAction = when {
        sdkInt < 33 || isGranted -> PermissionButtonAction.SHOW_ALREADY_GRANTED_TOAST
        hasRequestedBefore && !shouldShowRationale -> PermissionButtonAction.OPEN_APP_NOTIFICATION_SETTINGS
        else -> PermissionButtonAction.REQUEST_RUNTIME_PERMISSION
    }
}
