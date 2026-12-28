package com.flowlynx.browser.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.flowlynx.FlowlynxApp
import com.flowlynx.MainActivity
import com.flowlynx.R

/**
 * Android Media Foreground Service (`mediaPlayback`) powering lock-screen,
 * notification shade, and Bluetooth/headset playback controls for Flowlynx.
 *
 * Uses zero-dependency native platform [MediaSession] and [Notification.MediaStyle]
 * (`minSdk = 30`). Never receives titles, URLs, or tab UUIDs via Intent extras;
 * reads live RAM-only state directly from [FlowlynxApp] and strictly redacts
 * Private Tab metadata before touching [MediaMetadata] or [Notification].
 */
class FlowlynxMediaService : Service() {

    companion object {
        const val CHANNEL_ID = "flowlynx_media_playback"
        const val NOTIFICATION_ID = 1301

        const val ACTION_SYNC = "com.flowlynx.media.ACTION_SYNC"
        const val ACTION_PLAY = "com.flowlynx.media.ACTION_PLAY"
        const val ACTION_PAUSE = "com.flowlynx.media.ACTION_PAUSE"
        const val ACTION_STOP = "com.flowlynx.media.ACTION_STOP"
        const val ACTION_NEXT = "com.flowlynx.media.ACTION_NEXT"
        const val ACTION_PREVIOUS = "com.flowlynx.media.ACTION_PREVIOUS"

        const val EXTRA_FOCUS_ACTIVE_MEDIA = "com.flowlynx.media.EXTRA_FOCUS_ACTIVE_MEDIA"

        private const val REQUEST_CONTENT = 1300
        private const val REQUEST_PLAY = 1301
        private const val REQUEST_PAUSE = 1302
        private const val REQUEST_STOP = 1303
        private const val REQUEST_NEXT = 1304
        private const val REQUEST_PREV = 1305

        // Mirrors org.mozilla.geckoview.MediaSession.Feature bitmasks.
        private const val GECKO_FEATURE_SEEK_TO = 1L shl 3
        private const val GECKO_FEATURE_SEEK_FORWARD = 1L shl 4
        private const val GECKO_FEATURE_SEEK_BACKWARD = 1L shl 5
        private const val GECKO_FEATURE_NEXT_TRACK = 1L shl 7
        private const val GECKO_FEATURE_PREVIOUS_TRACK = 1L shl 8

        /** Start or refresh the media service safely (Android 14+ FGS safe). */
        fun sync(context: Context, promoteForeground: Boolean) {
            val intent = Intent(context, FlowlynxMediaService::class.java).setAction(ACTION_SYNC)
            try {
                if (promoteForeground) {
                    ContextCompat.startForegroundService(context, intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
                // Swallow ForegroundServiceStartNotAllowedException / IllegalStateException
                // gracefully if background restrictions block startup.
            }
        }

        /** Request clean service teardown without throwing if already stopped. */
        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, FlowlynxMediaService::class.java))
            } catch (_: Exception) {
            }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var notificationManager: NotificationManager
    private lateinit var audioManager: AudioManager
    private lateinit var mediaSession: MediaSession
    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false
    private var noisyReceiverRegistered = false
    private var isInForeground = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                flowlynxApp()?.handleAudioFocusEvent(MediaPlaybackPolicy.AudioFocusEvent.BECOMING_NOISY)
            }
        }
    }

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        val event = when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> MediaPlaybackPolicy.AudioFocusEvent.GAIN
            AudioManager.AUDIOFOCUS_LOSS -> MediaPlaybackPolicy.AudioFocusEvent.LOSS_PERMANENT
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> MediaPlaybackPolicy.AudioFocusEvent.LOSS_TRANSIENT
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
                MediaPlaybackPolicy.AudioFocusEvent.LOSS_TRANSIENT_CAN_DUCK
            else -> return@OnAudioFocusChangeListener
        }
        mainHandler.post {
            flowlynxApp()?.handleAudioFocusEvent(event)
        }
    }

    private val sessionCallback = object : MediaSession.Callback() {
        override fun onPlay() {
            flowlynxApp()?.handleMediaControlCommand(FlowlynxApp.MediaControlCommand.Play)
        }

        override fun onPause() {
            flowlynxApp()?.handleMediaControlCommand(FlowlynxApp.MediaControlCommand.Pause)
        }

        override fun onStop() {
            flowlynxApp()?.handleMediaControlCommand(FlowlynxApp.MediaControlCommand.Stop)
        }

        override fun onSkipToNext() {
            flowlynxApp()?.handleMediaControlCommand(FlowlynxApp.MediaControlCommand.NextTrack)
        }

        override fun onSkipToPrevious() {
            flowlynxApp()?.handleMediaControlCommand(FlowlynxApp.MediaControlCommand.PreviousTrack)
        }

        override fun onFastForward() {
            flowlynxApp()?.handleMediaControlCommand(FlowlynxApp.MediaControlCommand.SeekForward)
        }

        override fun onRewind() {
            flowlynxApp()?.handleMediaControlCommand(FlowlynxApp.MediaControlCommand.SeekBackward)
        }

        override fun onSeekTo(pos: Long) {
            flowlynxApp()?.handleMediaControlCommand(FlowlynxApp.MediaControlCommand.SeekTo(pos))
        }
    }

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(NotificationManager::class.java)
        audioManager = getSystemService(AudioManager::class.java)
        ensureNotificationChannel()
        mediaSession = MediaSession(this, "FlowlynxMediaSession").apply {
            setCallback(sessionCallback, mainHandler)
            isActive = false
        }
        flowlynxApp()?.attachMediaService(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> flowlynxApp()?.handleMediaControlCommand(FlowlynxApp.MediaControlCommand.Play)
            ACTION_PAUSE -> flowlynxApp()?.handleMediaControlCommand(FlowlynxApp.MediaControlCommand.Pause)
            ACTION_STOP -> flowlynxApp()?.handleMediaControlCommand(FlowlynxApp.MediaControlCommand.Stop)
            ACTION_NEXT -> flowlynxApp()?.handleMediaControlCommand(FlowlynxApp.MediaControlCommand.NextTrack)
            ACTION_PREVIOUS -> flowlynxApp()?.handleMediaControlCommand(FlowlynxApp.MediaControlCommand.PreviousTrack)
            else -> syncFromApp()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep background playback alive if actively playing when swiped from Recents?
        // If playback is paused or background play is disabled, shut down cleanly.
        val app = flowlynxApp()
        val state = app?.currentMediaServiceState()
        if (state == null || !MediaPlaybackPolicy.shouldPromoteForeground(state.snapshot, state.backgroundPlayEnabled)) {
            tearDownAndStop()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        flowlynxApp()?.detachMediaService(this)
        unregisterNoisyReceiverIfNeeded()
        abandonAudioFocusIfNeeded()
        try {
            mediaSession.isActive = false
            mediaSession.release()
        } catch (_: Exception) {
        }
        isInForeground = false
        super.onDestroy()
    }

    /** Push the latest RAM-only snapshot from [FlowlynxApp] into MediaSession & Notification. */
    fun syncFromApp() {
        val state = flowlynxApp()?.currentMediaServiceState()
        val snapshot = state?.snapshot
        val enabled = state?.backgroundPlayEnabled == true
        if (!MediaPlaybackPolicy.shouldKeepMediaServiceAlive(snapshot, enabled) || snapshot == null) {
            tearDownAndStop()
            return
        }

        val isPlaying = snapshot.state == MediaPlaybackPolicy.PlaybackState.PLAYING
        if (isPlaying) {
            requestAudioFocusIfNeeded()
            registerNoisyReceiverIfNeeded()
        } else {
            unregisterNoisyReceiverIfNeeded()
        }

        updatePlatformMediaSession(snapshot, state.artwork)
        val notification = buildNotification(snapshot, state.artwork, isPlaying)

        if (MediaPlaybackPolicy.shouldPromoteForeground(snapshot, enabled)) {
            try {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
                isInForeground = true
            } catch (_: Exception) {
                try {
                    notificationManager.notify(NOTIFICATION_ID, notification)
                } catch (_: Exception) {
                }
            }
        } else {
            if (isInForeground) {
                try {
                    stopForeground(STOP_FOREGROUND_DETACH)
                } catch (_: Exception) {
                }
                isInForeground = false
            }
            try {
                notificationManager.notify(NOTIFICATION_ID, notification)
            } catch (_: Exception) {
            }
        }
    }

    private fun tearDownAndStop() {
        unregisterNoisyReceiverIfNeeded()
        abandonAudioFocusIfNeeded()
        try {
            mediaSession.isActive = false
        } catch (_: Exception) {
        }
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        try {
            notificationManager.cancel(NOTIFICATION_ID)
        } catch (_: Exception) {
        }
        isInForeground = false
        stopSelf()
    }

    private fun updatePlatformMediaSession(
        snapshot: MediaPlaybackPolicy.MediaSnapshot,
        artwork: Bitmap?,
    ) {
        val meta = MediaPlaybackPolicy.resolveNotificationMetadata(
            isPrivate = snapshot.isPrivate,
            rawTitle = snapshot.rawTitle,
            rawArtist = snapshot.rawArtist,
            fallbackPageTitle = snapshot.fallbackPageTitle,
        )
        val metadataBuilder = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, meta.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, meta.subtitle)
        if (!snapshot.isPrivate && snapshot.durationMs > 0L) {
            metadataBuilder.putLong(MediaMetadata.METADATA_KEY_DURATION, snapshot.durationMs)
        }
        if (meta.allowArtwork && artwork != null && !artwork.isRecycled) {
            metadataBuilder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, artwork)
        }
        mediaSession.setMetadata(metadataBuilder.build())

        var actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_STOP
        if ((snapshot.supportedFeatures and GECKO_FEATURE_NEXT_TRACK) != 0L) {
            actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        }
        if ((snapshot.supportedFeatures and GECKO_FEATURE_PREVIOUS_TRACK) != 0L) {
            actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        }
        if (!snapshot.isPrivate && (snapshot.supportedFeatures and GECKO_FEATURE_SEEK_TO) != 0L) {
            actions = actions or PlaybackState.ACTION_SEEK_TO
        }
        if ((snapshot.supportedFeatures and GECKO_FEATURE_SEEK_FORWARD) != 0L) {
            actions = actions or PlaybackState.ACTION_FAST_FORWARD
        }
        if ((snapshot.supportedFeatures and GECKO_FEATURE_SEEK_BACKWARD) != 0L) {
            actions = actions or PlaybackState.ACTION_REWIND
        }

        val platformState = if (snapshot.state == MediaPlaybackPolicy.PlaybackState.PLAYING) {
            PlaybackState.STATE_PLAYING
        } else {
            PlaybackState.STATE_PAUSED
        }
        val positionMs = if (snapshot.isPrivate) PlaybackState.PLAYBACK_POSITION_UNKNOWN else snapshot.positionMs
        val playbackSpeed = if (platformState == PlaybackState.STATE_PLAYING) snapshot.playbackRate else 0f

        val stateBuilder = PlaybackState.Builder()
            .setActions(actions)
            .setState(platformState, positionMs, playbackSpeed, SystemClock.elapsedRealtime())
        mediaSession.setPlaybackState(stateBuilder.build())
        if (!mediaSession.isActive) {
            mediaSession.isActive = true
        }
    }

    private fun buildNotification(
        snapshot: MediaPlaybackPolicy.MediaSnapshot,
        artwork: Bitmap?,
        isPlaying: Boolean,
    ): Notification {
        val meta = MediaPlaybackPolicy.resolveNotificationMetadata(
            isPrivate = snapshot.isPrivate,
            rawTitle = snapshot.rawTitle,
            rawArtist = snapshot.rawArtist,
            fallbackPageTitle = snapshot.fallbackPageTitle,
        )

        val contentIntent = PendingIntent.getActivity(
            this,
            REQUEST_CONTENT,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_FOCUS_ACTIVE_MEDIA, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = servicePendingIntent(ACTION_STOP, REQUEST_STOP)
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_media_notification)
            .setContentTitle(meta.title)
            .setContentIntent(contentIntent)
            .setDeleteIntent(stopIntent)
            .setOngoing(isPlaying)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)

        if (meta.subtitle.isNotEmpty()) {
            builder.setContentText(meta.subtitle)
        }
        if (meta.allowArtwork && artwork != null && !artwork.isRecycled) {
            builder.setLargeIcon(artwork)
        }

        val compactIndices = mutableListOf<Int>()
        var actionIndex = 0

        if ((snapshot.supportedFeatures and GECKO_FEATURE_PREVIOUS_TRACK) != 0L) {
            builder.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_media_prev),
                    getString(R.string.media_action_previous),
                    servicePendingIntent(ACTION_PREVIOUS, REQUEST_PREV),
                ).build(),
            )
            compactIndices.add(actionIndex++)
        }

        if (isPlaying) {
            builder.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_media_pause),
                    getString(R.string.media_action_pause),
                    servicePendingIntent(ACTION_PAUSE, REQUEST_PAUSE),
                ).build(),
            )
        } else {
            builder.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_media_play),
                    getString(R.string.media_action_play),
                    servicePendingIntent(ACTION_PLAY, REQUEST_PLAY),
                ).build(),
            )
        }
        compactIndices.add(actionIndex++)

        if ((snapshot.supportedFeatures and GECKO_FEATURE_NEXT_TRACK) != 0L) {
            builder.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_media_next),
                    getString(R.string.media_action_next),
                    servicePendingIntent(ACTION_NEXT, REQUEST_NEXT),
                ).build(),
            )
            compactIndices.add(actionIndex++)
        }

        builder.addAction(
            Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_media_close),
                getString(R.string.media_action_stop),
                stopIntent,
            ).build(),
        )
        if (compactIndices.size < 3) {
            compactIndices.add(actionIndex)
        }

        val mediaStyle = Notification.MediaStyle()
            .setMediaSession(mediaSession.sessionToken)
            .setShowActionsInCompactView(*compactIndices.take(3).toIntArray())
        builder.style = mediaStyle

        return builder.build()
    }

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this,
            requestCode,
            Intent(this, FlowlynxMediaService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun ensureNotificationChannel() {
        if (notificationManager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.media_notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.media_notification_channel_description)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun requestAudioFocusIfNeeded() {
        if (hasAudioFocus) return
        try {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(audioFocusListener, mainHandler)
                .build()
            val result = audioManager.requestAudioFocus(request)
            if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                audioFocusRequest = request
                hasAudioFocus = true
            }
        } catch (_: Exception) {
        }
    }

    private fun abandonAudioFocusIfNeeded() {
        val request = audioFocusRequest ?: return
        try {
            audioManager.abandonAudioFocusRequest(request)
        } catch (_: Exception) {
        } finally {
            audioFocusRequest = null
            hasAudioFocus = false
        }
    }

    private fun registerNoisyReceiverIfNeeded() {
        if (noisyReceiverRegistered) return
        try {
            ContextCompat.registerReceiver(
                this,
                noisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            noisyReceiverRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterNoisyReceiverIfNeeded() {
        if (!noisyReceiverRegistered) return
        try {
            unregisterReceiver(noisyReceiver)
        } catch (_: Exception) {
        } finally {
            noisyReceiverRegistered = false
        }
    }

    private fun flowlynxApp(): FlowlynxApp? = application as? FlowlynxApp
}
