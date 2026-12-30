package com.flowlynx.browser.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateWorkspaceNotificationPolicyTest {

    @Test
    fun notificationVisibilityAndSwipeNonDestructiveGuarantee() {
        assertFalse(PrivateWorkspaceNotificationPolicy.shouldCloseOnSwipeDismiss())
        assertFalse(PrivateWorkspaceNotificationPolicy.shouldShowNotification(0, notificationsAllowed = true))
        assertFalse(PrivateWorkspaceNotificationPolicy.shouldShowNotification(2, notificationsAllowed = false))
        assertTrue(PrivateWorkspaceNotificationPolicy.shouldShowNotification(1, notificationsAllowed = true))
        assertTrue(PrivateWorkspaceNotificationPolicy.shouldShowNotification(3, notificationsAllowed = true))
        assertEquals("Close all private workspaces", PrivateWorkspaceNotificationPolicy.NOTIFICATION_TITLE)
    }

    @Test
    fun resolveTapAction_distinguishesColdDeadBackgroundAndForeground() {
        assertEquals(
            PrivateWorkspaceNotificationPolicy.NotificationTapResolution.CANCEL_STALE_ONLY,
            PrivateWorkspaceNotificationPolicy.resolveTapAction(
                hasLivePrivateWorkspaces = false,
                isAppInForeground = false,
            ),
        )
        assertEquals(
            PrivateWorkspaceNotificationPolicy.NotificationTapResolution.CANCEL_STALE_ONLY,
            PrivateWorkspaceNotificationPolicy.resolveTapAction(
                hasLivePrivateWorkspaces = false,
                isAppInForeground = true,
            ),
        )
        assertEquals(
            PrivateWorkspaceNotificationPolicy.NotificationTapResolution.BACKGROUND_SILENT_WIPE,
            PrivateWorkspaceNotificationPolicy.resolveTapAction(
                hasLivePrivateWorkspaces = true,
                isAppInForeground = false,
            ),
        )
        assertEquals(
            PrivateWorkspaceNotificationPolicy.NotificationTapResolution.FOREGROUND_WIPE_AND_RETURN,
            PrivateWorkspaceNotificationPolicy.resolveTapAction(
                hasLivePrivateWorkspaces = true,
                isAppInForeground = true,
            ),
        )
    }

    @Test
    fun resolveReturnStandardWorkspaceId_prefersPreviouslyActiveStandardWorkspace() {
        val standard = listOf("ws-personal", "ws-work", "ws-research")
        assertEquals(
            "ws-work",
            PrivateWorkspaceNotificationPolicy.resolveReturnStandardWorkspaceId(
                remainingStandardIds = standard,
                lastStandardWorkspaceId = "ws-work",
            ),
        )
        // Deleted previous workspace falls back cleanly to first remaining standard workspace.
        assertEquals(
            "ws-personal",
            PrivateWorkspaceNotificationPolicy.resolveReturnStandardWorkspaceId(
                remainingStandardIds = standard,
                lastStandardWorkspaceId = "ws-deleted",
            ),
        )
        assertNull(
            PrivateWorkspaceNotificationPolicy.resolveReturnStandardWorkspaceId(
                remainingStandardIds = emptyList(),
                lastStandardWorkspaceId = "ws-work",
            ),
        )
    }

    @Test
    fun resolvePermissionButtonAction_handlesAlreadyGrantedRuntimeAndPermanentlyDenied() {
        assertEquals(
            PrivateWorkspaceNotificationPolicy.PermissionButtonAction.SHOW_ALREADY_GRANTED_TOAST,
            PrivateWorkspaceNotificationPolicy.resolvePermissionButtonAction(
                sdkInt = 32,
                isGranted = false,
                hasRequestedBefore = false,
                shouldShowRationale = false,
            ),
        )
        assertEquals(
            PrivateWorkspaceNotificationPolicy.PermissionButtonAction.SHOW_ALREADY_GRANTED_TOAST,
            PrivateWorkspaceNotificationPolicy.resolvePermissionButtonAction(
                sdkInt = 35,
                isGranted = true,
                hasRequestedBefore = true,
                shouldShowRationale = false,
            ),
        )
        assertEquals(
            PrivateWorkspaceNotificationPolicy.PermissionButtonAction.REQUEST_RUNTIME_PERMISSION,
            PrivateWorkspaceNotificationPolicy.resolvePermissionButtonAction(
                sdkInt = 35,
                isGranted = false,
                hasRequestedBefore = false,
                shouldShowRationale = false,
            ),
        )
        assertEquals(
            PrivateWorkspaceNotificationPolicy.PermissionButtonAction.OPEN_APP_NOTIFICATION_SETTINGS,
            PrivateWorkspaceNotificationPolicy.resolvePermissionButtonAction(
                sdkInt = 35,
                isGranted = false,
                hasRequestedBefore = true,
                shouldShowRationale = false,
            ),
        )
    }
}
