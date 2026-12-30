package com.flowlynx.browser.privacy

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.flowlynx.FlowlynxApp

/**
 * Lightweight non-foreground Service (Play-Store-safe) that listens for
 * Recents swipe-to-dismiss (`onTaskRemoved`) while private workspaces are open
 * so private workspaces are wiped and the OS notification drops automatically
 * when the user closes Flowlynx from Recents.
 */
class PrivateWorkspaceTaskService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        PrivateWorkspaceNotificationManager.cancelNotification(this)
        val app = applicationContext as? FlowlynxApp
        runCatching { app?.handleTaskRemovedPrivateCleanup() }
        stopSelf()
    }
}
