package com.flowlynx.browser.privacy

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.flowlynx.FlowlynxApp

/**
 * Handles one-tap OS notification wipes for all open private workspaces.
 *
 * - Always cancels the notification immediately.
 * - If Flowlynx was cold-killed in the background and has zero live private
 *   workspaces, returns immediately without booting GeckoView.
 * - If Flowlynx is in the background with active private workspaces, silently
 *   wipes all private workspaces without bringing the Activity to foreground.
 * - If Flowlynx is in the foreground, wipes all private workspaces and snaps
 *   back to the previously active standard workspace and tab.
 */
class PrivateWorkspaceNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != PrivateWorkspaceNotificationPolicy.ACTION_CLOSE_ALL_PRIVATE_WORKSPACES) {
            return
        }
        PrivateWorkspaceNotificationManager.cancelNotification(context)
        val app = context.applicationContext as? FlowlynxApp ?: return
        app.handleCloseAllPrivateWorkspacesFromNotification()
    }
}
