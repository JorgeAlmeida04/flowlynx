package com.flowlynx.browser.media

import java.util.UUID
import kotlin.math.roundToLong

/**
 * Pure-JVM policy for v1.3.0 Background Video & Audio Playback.
 *
 * Kept strictly free of Android and GeckoView imports so every privacy redaction
 * rule, Foreground Service eligibility check, pause-vs-stop retention decision,
 * internal extension filter, and audio-focus transition stays deterministically
 * unit-tested on the JVM.
 */
object MediaPlaybackPolicy {

    /** Internal built-in Page Visibility WebExtension ID (hidden from user Extensions UI). */
    const val PAGE_VISIBILITY_EXTENSION_ID = "flowlynx-page-visibility@flowlynx.app"

    /** Bundled APK asset URI passed to GeckoView's `WebExtensionController.ensureBuiltIn`. */
    const val PAGE_VISIBILITY_EXTENSION_URI = "resource://android/assets/extensions/page-visibility/"

    /** Redacted notification title shown whenever media plays from a Private Tab. */
    const val PRIVATE_MEDIA_TITLE = "Private media playing"

    /** Generic fallback title when standard-tab media reports no title or page title. */
    const val DEFAULT_MEDIA_TITLE = "Media playing"

    /** Maximum character length kept for notification title or artist fields. */
    const val MAX_METADATA_TEXT_LENGTH = 120

    /** Maximum square artwork edge (px) requested for standard-tab notifications. */
    const val MAX_ARTWORK_SIZE_PX = 256

    enum class PlaybackState {
        IDLE,
        PLAYING,
        PAUSED,
    }

    enum class AudioFocusEvent {
        GAIN,
        LOSS_PERMANENT,
        LOSS_TRANSIENT,
        LOSS_TRANSIENT_CAN_DUCK,
        BECOMING_NOISY,
    }

    enum class AudioFocusAction {
        NONE,
        PAUSE_AND_RETAIN,
        PAUSE_AND_RESUME_ON_GAIN,
        RESUME_AFTER_TRANSIENT,
    }

    /**
     * Immutable RAM-only snapshot of the currently active or paused media tab.
     * Never serialized to disk, Room, DataStore, or SavedInstanceState.
     */
    data class MediaSnapshot(
        val tabId: UUID,
        val workspaceId: UUID,
        val generation: Long,
        val isPrivate: Boolean,
        val state: PlaybackState,
        val rawTitle: String? = null,
        val rawArtist: String? = null,
        val rawAlbum: String? = null,
        val fallbackPageTitle: String? = null,
        val durationMs: Long = 0L,
        val positionMs: Long = 0L,
        val playbackRate: Float = 1f,
        val supportedFeatures: Long = 0L,
        val isFullscreen: Boolean = false,
        val videoWidth: Int = 0,
        val videoHeight: Int = 0,
    )

    data class NotificationMetadata(
        val title: String,
        val subtitle: String,
        val allowArtwork: Boolean,
    )

    /** True when [extensionId] belongs to an internal Flowlynx helper hidden from user UI. */
    fun isInternalExtensionId(extensionId: String?): Boolean =
        extensionId?.trim()?.equals(PAGE_VISIBILITY_EXTENSION_ID, ignoreCase = true) == true

    /** Filter out internal built-in extension IDs from user-facing lists and badges. */
    fun filterUserExtensionIds(ids: Collection<String?>): List<String> =
        ids.mapNotNull { raw ->
            val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            if (isInternalExtensionId(trimmed)) null else trimmed
        }

    /**
     * Sanitize and redact notification / MediaSession metadata.
     *
     * Private Tabs NEVER expose title, artist, album, page title, URL, or artwork
     * to Android's MediaSession, lock screen, Bluetooth AVRCP, or notification shade.
     */
    fun resolveNotificationMetadata(
        isPrivate: Boolean,
        rawTitle: String?,
        rawArtist: String?,
        fallbackPageTitle: String?,
    ): NotificationMetadata {
        if (isPrivate) {
            return NotificationMetadata(
                title = PRIVATE_MEDIA_TITLE,
                subtitle = "",
                allowArtwork = false,
            )
        }
        val title = sanitizeMetadataText(rawTitle)
            ?: sanitizeMetadataText(fallbackPageTitle)
            ?: DEFAULT_MEDIA_TITLE
        val subtitle = sanitizeMetadataText(rawArtist).orEmpty()
        return NotificationMetadata(
            title = title,
            subtitle = subtitle,
            allowArtwork = true,
        )
    }

    /** Strip control characters, collapse whitespace, and cap display text length. */
    fun sanitizeMetadataText(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = buildString(raw.length) {
            var lastWasSpace = false
            for (ch in raw) {
                if (ch.isISOControl() || ch.isWhitespace()) {
                    if (!lastWasSpace && isNotEmpty()) {
                        append(' ')
                        lastWasSpace = true
                    }
                } else {
                    append(ch)
                    lastWasSpace = false
                }
            }
        }.trim()
        if (cleaned.isEmpty()) return null
        return if (cleaned.length <= MAX_METADATA_TEXT_LENGTH) {
            cleaned
        } else {
            cleaned.take(MAX_METADATA_TEXT_LENGTH - 1).trimEnd() + "\u2026"
        }
    }

    /**
     * True when the Media Foreground Service should be active for [snapshot].
     *
     * Requires Background Play enabled and an active PLAYING or PAUSED snapshot
     * (started while the app is still in the foreground on `onPlay` for Android 14+
     * `FOREGROUND_SERVICE_MEDIA_PLAYBACK` compliance).
     */
    fun shouldKeepMediaServiceAlive(
        snapshot: MediaSnapshot?,
        backgroundPlayEnabled: Boolean,
    ): Boolean = backgroundPlayEnabled &&
        snapshot != null &&
        (snapshot.state == PlaybackState.PLAYING || snapshot.state == PlaybackState.PAUSED)

    /**
     * True when the service must be actively promoted via `startForeground(...)`.
     * While paused, the service detaches foreground priority so the notification
     * remains swipe-dismissible while still resumable via Play.
     */
    fun shouldPromoteForeground(
        snapshot: MediaSnapshot?,
        backgroundPlayEnabled: Boolean,
    ): Boolean = backgroundPlayEnabled && snapshot?.state == PlaybackState.PLAYING

    /**
     * True when `onPause` should keep the verified MediaSession handle in memory
     * so lock-screen, notification, Bluetooth, and floating PiP Play controls
     * can resume playback cleanly (even when Background Play is disabled).
     */
    fun shouldRetainSessionOnPause(
        backgroundPlayEnabled: Boolean,
        isInPictureInPicture: Boolean = false,
    ): Boolean = backgroundPlayEnabled || isInPictureInPicture

    /**
     * True when moving the Activity to background (`onStop`) must pause active media.
     * When Background Play is disabled, leaving the app pauses media cleanly (except
     * during configuration changes or active PiP).
     */
    fun shouldPauseOnAppBackgrounded(
        backgroundPlayEnabled: Boolean,
        isInPictureInPicture: Boolean,
        isChangingConfigurations: Boolean,
    ): Boolean = !backgroundPlayEnabled && !isInPictureInPicture && !isChangingConfigurations

    /**
     * Resolve audio focus / noisy-disconnect transitions cleanly.
     * Never resumes automatically if the user manually paused before focus gain.
     */
    fun resolveAudioFocusAction(
        event: AudioFocusEvent,
        isCurrentlyPlaying: Boolean,
        pausedByTransientFocusLoss: Boolean,
    ): AudioFocusAction = when (event) {
        AudioFocusEvent.BECOMING_NOISY,
        AudioFocusEvent.LOSS_PERMANENT,
        -> if (isCurrentlyPlaying) AudioFocusAction.PAUSE_AND_RETAIN else AudioFocusAction.NONE

        AudioFocusEvent.LOSS_TRANSIENT,
        AudioFocusEvent.LOSS_TRANSIENT_CAN_DUCK,
        -> if (isCurrentlyPlaying) AudioFocusAction.PAUSE_AND_RESUME_ON_GAIN else AudioFocusAction.NONE

        AudioFocusEvent.GAIN -> if (!isCurrentlyPlaying && pausedByTransientFocusLoss) {
            AudioFocusAction.RESUME_AFTER_TRANSIENT
        } else {
            AudioFocusAction.NONE
        }
    }

    /** Convert GeckoView seconds (which may be NaN/Infinity/negative) to safe milliseconds. */
    fun sanitizeTimeSecondsToMs(seconds: Double): Long {
        if (!seconds.isFinite() || seconds <= 0.0) return 0L
        val ms = seconds * 1000.0
        return if (ms >= Long.MAX_VALUE.toDouble()) Long.MAX_VALUE else ms.roundToLong()
    }

    /** Convert GeckoView playback rate to a positive bounded float (`0.25f..4.0f`). */
    fun sanitizePlaybackRate(rate: Double): Float {
        if (!rate.isFinite() || rate <= 0.0) return 1f
        return rate.toFloat().coerceIn(0.25f, 4.0f)
    }

    /**
     * True when a backgrounded tab's GeckoSession must remain `setActive(true)`
     * so GeckoView does not suspend HTML5 audio/video playback when the user
     * switches tabs or workspaces.
     *
     * Strictly gated on [backgroundPlayEnabled] and verified active `PLAYING`
     * state for that exact [tabId]. The moment playback pauses, stops, or ends,
     * or Background Play is turned off, this returns false so the session drops
     * immediately back to `setActive(false)`.
     */
    fun shouldKeepBackgroundSessionActive(
        tabId: UUID?,
        snapshot: MediaSnapshot?,
        backgroundPlayEnabled: Boolean,
    ): Boolean = backgroundPlayEnabled &&
        tabId != null &&
        snapshot != null &&
        snapshot.tabId == tabId &&
        snapshot.state == PlaybackState.PLAYING

    /** True when the built-in Page Visibility extension should be active. */
    fun shouldEnablePageVisibilityExtension(backgroundPlayEnabled: Boolean): Boolean =
        backgroundPlayEnabled
}
