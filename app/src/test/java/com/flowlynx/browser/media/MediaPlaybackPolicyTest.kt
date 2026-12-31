package com.flowlynx.browser.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class MediaPlaybackPolicyTest {

    private fun sampleSnapshot(
        isPrivate: Boolean = false,
        state: MediaPlaybackPolicy.PlaybackState = MediaPlaybackPolicy.PlaybackState.PLAYING,
    ) = MediaPlaybackPolicy.MediaSnapshot(
        tabId = UUID.randomUUID(),
        workspaceId = UUID.randomUUID(),
        generation = 1L,
        isPrivate = isPrivate,
        state = state,
        rawTitle = "Secret Video",
        rawArtist = "Channel Name",
        fallbackPageTitle = "Secret Page - YouTube",
    )

    @Test
    fun privateTabMetadata_isStrictlyRedacted() {
        val meta = MediaPlaybackPolicy.resolveNotificationMetadata(
            isPrivate = true,
            rawTitle = "Private Clip",
            rawArtist = "Private Creator",
            fallbackPageTitle = "https://private.example/watch?v=123",
        )
        assertEquals(MediaPlaybackPolicy.PRIVATE_MEDIA_TITLE, meta.title)
        assertEquals("", meta.subtitle)
        assertFalse(meta.allowArtwork)
    }

    @Test
    fun standardTabMetadata_prefersMediaTitleThenFallbackThenDefault() {
        val primary = MediaPlaybackPolicy.resolveNotificationMetadata(
            isPrivate = false,
            rawTitle = "  Lofi\tHip Hop\nRadio  ",
            rawArtist = "Lofi Girl",
            fallbackPageTitle = "YouTube",
        )
        assertEquals("Lofi Hip Hop Radio", primary.title)
        assertEquals("Lofi Girl", primary.subtitle)
        assertTrue(primary.allowArtwork)

        val fallback = MediaPlaybackPolicy.resolveNotificationMetadata(
            isPrivate = false,
            rawTitle = "   ",
            rawArtist = null,
            fallbackPageTitle = "Podcast Episode 42",
        )
        assertEquals("Podcast Episode 42", fallback.title)
        assertEquals("", fallback.subtitle)
        assertTrue(fallback.allowArtwork)

        val defaultOnly = MediaPlaybackPolicy.resolveNotificationMetadata(
            isPrivate = false,
            rawTitle = null,
            rawArtist = null,
            fallbackPageTitle = null,
        )
        assertEquals(MediaPlaybackPolicy.DEFAULT_MEDIA_TITLE, defaultOnly.title)
        assertEquals("", defaultOnly.subtitle)
        assertTrue(defaultOnly.allowArtwork)
    }

    @Test
    fun sanitizeMetadataText_truncatesLongStringsAndStripsControlChars() {
        assertNull(MediaPlaybackPolicy.sanitizeMetadataText("\u0000\n\t "))
        val longText = "A".repeat(200)
        val sanitized = MediaPlaybackPolicy.sanitizeMetadataText(longText)!!
        assertEquals(MediaPlaybackPolicy.MAX_METADATA_TEXT_LENGTH, sanitized.length)
        assertTrue(sanitized.endsWith("\u2026"))
    }

    @Test
    fun internalExtensionFilter_hidesBuiltInPageVisibilityOnly() {
        assertTrue(MediaPlaybackPolicy.isInternalExtensionId(MediaPlaybackPolicy.PAGE_VISIBILITY_EXTENSION_ID))
        assertTrue(MediaPlaybackPolicy.isInternalExtensionId("  FLOWLYNX-PAGE-VISIBILITY@FLOWLYNX.APP "))
        assertFalse(MediaPlaybackPolicy.isInternalExtensionId("uBlock0@raymondhill.net"))
        assertFalse(MediaPlaybackPolicy.isInternalExtensionId(null))

        val filtered = MediaPlaybackPolicy.filterUserExtensionIds(
            listOf("uBlock0@raymondhill.net", MediaPlaybackPolicy.PAGE_VISIBILITY_EXTENSION_ID, null, "  "),
        )
        assertEquals(listOf("uBlock0@raymondhill.net"), filtered)
    }

    @Test
    fun mediaServiceLifecycle_respectsBackgroundPlayAndPauseVsStop() {
        val playing = sampleSnapshot(state = MediaPlaybackPolicy.PlaybackState.PLAYING)
        val paused = sampleSnapshot(state = MediaPlaybackPolicy.PlaybackState.PAUSED)
        val idle = sampleSnapshot(state = MediaPlaybackPolicy.PlaybackState.IDLE)

        assertTrue(MediaPlaybackPolicy.shouldKeepMediaServiceAlive(playing, backgroundPlayEnabled = true))
        assertTrue(MediaPlaybackPolicy.shouldPromoteForeground(playing, backgroundPlayEnabled = true))

        assertTrue(MediaPlaybackPolicy.shouldKeepMediaServiceAlive(paused, backgroundPlayEnabled = true))
        assertFalse(MediaPlaybackPolicy.shouldPromoteForeground(paused, backgroundPlayEnabled = true))

        assertFalse(MediaPlaybackPolicy.shouldKeepMediaServiceAlive(idle, backgroundPlayEnabled = true))
        assertFalse(MediaPlaybackPolicy.shouldKeepMediaServiceAlive(null, backgroundPlayEnabled = true))
        assertFalse(MediaPlaybackPolicy.shouldKeepMediaServiceAlive(playing, backgroundPlayEnabled = false))
        assertFalse(MediaPlaybackPolicy.shouldPromoteForeground(playing, backgroundPlayEnabled = false))

        assertTrue(MediaPlaybackPolicy.shouldRetainSessionOnPause(backgroundPlayEnabled = true))
        assertFalse(MediaPlaybackPolicy.shouldRetainSessionOnPause(backgroundPlayEnabled = false))
        // Pausing inside active PiP must retain the session even when Background Play is OFF
        // so tapping Play in PiP can resume playback.
        assertTrue(
            MediaPlaybackPolicy.shouldRetainSessionOnPause(
                backgroundPlayEnabled = false,
                isInPictureInPicture = true,
            ),
        )
    }

    @Test
    fun backgroundSessionKeepAlive_strictlyGatedOnPlayingTabAndPreference() {
        val playing = sampleSnapshot(state = MediaPlaybackPolicy.PlaybackState.PLAYING)
        val paused = playing.copy(state = MediaPlaybackPolicy.PlaybackState.PAUSED)
        val idle = playing.copy(state = MediaPlaybackPolicy.PlaybackState.IDLE)
        val otherTabId = UUID.randomUUID()

        assertTrue(
            MediaPlaybackPolicy.shouldKeepBackgroundSessionActive(
                tabId = playing.tabId,
                snapshot = playing,
                backgroundPlayEnabled = true,
            ),
        )
        assertFalse(
            MediaPlaybackPolicy.shouldKeepBackgroundSessionActive(
                tabId = playing.tabId,
                snapshot = playing,
                backgroundPlayEnabled = false,
            ),
        )
        assertFalse(
            MediaPlaybackPolicy.shouldKeepBackgroundSessionActive(
                tabId = otherTabId,
                snapshot = playing,
                backgroundPlayEnabled = true,
            ),
        )
        assertFalse(
            MediaPlaybackPolicy.shouldKeepBackgroundSessionActive(
                tabId = paused.tabId,
                snapshot = paused,
                backgroundPlayEnabled = true,
            ),
        )
        assertFalse(
            MediaPlaybackPolicy.shouldKeepBackgroundSessionActive(
                tabId = idle.tabId,
                snapshot = idle,
                backgroundPlayEnabled = true,
            ),
        )
        assertFalse(
            MediaPlaybackPolicy.shouldKeepBackgroundSessionActive(
                tabId = null,
                snapshot = playing,
                backgroundPlayEnabled = true,
            ),
        )
        assertFalse(
            MediaPlaybackPolicy.shouldKeepBackgroundSessionActive(
                tabId = playing.tabId,
                snapshot = null,
                backgroundPlayEnabled = true,
            ),
        )
    }

    @Test
    fun backgroundPauseRule_pausesOnlyWhenBackgroundPlayDisabledOutsidePipAndConfigChange() {
        assertFalse(MediaPlaybackPolicy.shouldPauseOnAppBackgrounded(true, false, false))
        assertTrue(MediaPlaybackPolicy.shouldPauseOnAppBackgrounded(false, false, false))
        assertFalse(MediaPlaybackPolicy.shouldPauseOnAppBackgrounded(false, true, false))
        assertFalse(MediaPlaybackPolicy.shouldPauseOnAppBackgrounded(false, false, true))
    }

    @Test
    fun audioFocusTransitions_pauseAndResumeOnlyWhenTransientlyInterrupted() {
        assertEquals(
            MediaPlaybackPolicy.AudioFocusAction.PAUSE_AND_RETAIN,
            MediaPlaybackPolicy.resolveAudioFocusAction(
                MediaPlaybackPolicy.AudioFocusEvent.BECOMING_NOISY,
                isCurrentlyPlaying = true,
                pausedByTransientFocusLoss = false,
            ),
        )
        assertEquals(
            MediaPlaybackPolicy.AudioFocusAction.PAUSE_AND_RESUME_ON_GAIN,
            MediaPlaybackPolicy.resolveAudioFocusAction(
                MediaPlaybackPolicy.AudioFocusEvent.LOSS_TRANSIENT,
                isCurrentlyPlaying = true,
                pausedByTransientFocusLoss = false,
            ),
        )
        assertEquals(
            MediaPlaybackPolicy.AudioFocusAction.RESUME_AFTER_TRANSIENT,
            MediaPlaybackPolicy.resolveAudioFocusAction(
                MediaPlaybackPolicy.AudioFocusEvent.GAIN,
                isCurrentlyPlaying = false,
                pausedByTransientFocusLoss = true,
            ),
        )
        assertEquals(
            MediaPlaybackPolicy.AudioFocusAction.NONE,
            MediaPlaybackPolicy.resolveAudioFocusAction(
                MediaPlaybackPolicy.AudioFocusEvent.GAIN,
                isCurrentlyPlaying = false,
                pausedByTransientFocusLoss = false,
            ),
        )
    }

    @Test
    fun timeAndRateSanitizers_rejectNaNInfinityAndOutOfRangeValues() {
        assertEquals(0L, MediaPlaybackPolicy.sanitizeTimeSecondsToMs(Double.NaN))
        assertEquals(0L, MediaPlaybackPolicy.sanitizeTimeSecondsToMs(Double.POSITIVE_INFINITY))
        assertEquals(0L, MediaPlaybackPolicy.sanitizeTimeSecondsToMs(-5.0))
        assertEquals(125_500L, MediaPlaybackPolicy.sanitizeTimeSecondsToMs(125.5))

        assertEquals(1f, MediaPlaybackPolicy.sanitizePlaybackRate(Double.NaN))
        assertEquals(1f, MediaPlaybackPolicy.sanitizePlaybackRate(0.0))
        assertEquals(0.25f, MediaPlaybackPolicy.sanitizePlaybackRate(0.1))
        assertEquals(4.0f, MediaPlaybackPolicy.sanitizePlaybackRate(10.0))
        assertEquals(1.5f, MediaPlaybackPolicy.sanitizePlaybackRate(1.5))
    }
}
