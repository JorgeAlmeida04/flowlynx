package com.flowlynx.browser.privacy

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.flowlynx.R

/**
 * Posts and cancels the silent, lock-screen-redacted OS notification for
 * closing all open private workspaces in one tap (v1.5.1).
 *
 * Never includes URLs, page titles, or workspace names. Never binds destructive
 * actions to swipe-dismiss (tap-only).
 */
object PrivateWorkspaceNotificationManager {

    fun hasNotificationPermission(context: Context): Boolean {
        val runtimeGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        if (!runtimeGranted) return false
        return runCatching {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }.getOrDefault(true)
    }

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(PrivateWorkspaceNotificationPolicy.CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            PrivateWorkspaceNotificationPolicy.CHANNEL_ID,
            PrivateWorkspaceNotificationPolicy.CHANNEL_NAME,
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = PrivateWorkspaceNotificationPolicy.CHANNEL_DESCRIPTION
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }
        nm.createNotificationChannel(channel)
    }

    fun syncNotification(context: Context, privateWorkspaceCount: Int) {
        val allowed = hasNotificationPermission(context)
        if (!PrivateWorkspaceNotificationPolicy.shouldShowNotification(privateWorkspaceCount, allowed)) {
            cancelNotification(context)
            return
        }
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(context)

        val intent = Intent(context, PrivateWorkspaceNotificationReceiver::class.java).apply {
            action = PrivateWorkspaceNotificationPolicy.ACTION_CLOSE_ALL_PRIVATE_WORKSPACES
            `package` = context.packageName
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            PrivateWorkspaceNotificationPolicy.NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(
            context,
            PrivateWorkspaceNotificationPolicy.CHANNEL_ID,
        )
            .setSmallIcon(R.drawable.ic_private_notification)
            .setContentTitle(PrivateWorkspaceNotificationPolicy.NOTIFICATION_TITLE)
            .setContentText(PrivateWorkspaceNotificationPolicy.NOTIFICATION_BODY)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .build()

        runCatching {
            nm.notify(PrivateWorkspaceNotificationPolicy.NOTIFICATION_ID, notification)
        }
    }

    fun cancelNotification(context: Context) {
        runCatching {
            context.getSystemService(NotificationManager::class.java)
                ?.cancel(PrivateWorkspaceNotificationPolicy.NOTIFICATION_ID)
        }
    }
}
