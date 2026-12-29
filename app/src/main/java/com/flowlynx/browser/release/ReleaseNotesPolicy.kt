package com.flowlynx.browser.release

/**
 * Offline bundled release notes catalog powering Settings -> About -> What's new.
 * Zero network delay, works fully offline, and adapts copy cleanly between
 * Google Play Store and non-Play (GitHub / Orion / sideload) installs.
 */
object ReleaseNotesPolicy {

    const val LATEST_VERSION_NAME = "1.4.0"
    const val LATEST_VERSION_CODE = 5

    data class ReleaseEntry(
        val versionName: String,
        val versionCode: Int,
        val headline: String,
        val highlights: List<String>,
        val hasMediaSettingsShortcut: Boolean = false,
    )

    fun entries(isPlayStoreInstall: Boolean): List<ReleaseEntry> = listOf(
        ReleaseEntry(
            versionName = "1.4.0",
            versionCode = 5,
            headline = "Material 3 Expressive Personalization & JSON Backup",
            highlights = buildList {
                add("Pixel-style 3-slice Material 3 palettes with independent Primary, Secondary, and Tertiary customization")
                add("Interactive 3-Color HCT Studio with perceptual Hue and Chroma sliders, Auto-harmonize, and live Light/Dark mini-browser preview")
                add("Expanded 22 categorized Material vector workspace icons plus lightweight custom emoji workspace icons")
                add("Privacy-safe versioned JSON Backup & Restore in Settings with Import Preview and Merge vs. Replace (zero private data or history exported)")
                add("New 3-option Fullscreen orientation control (Follow device rotation for Brave-style vertical fullscreen, Always landscape, or Stay portrait)")
                add("Fixed PiP play/pause and post-PiP playback controls, kept webpage popups like YouTube quality sheets open behind the 3-dot menu, and fixed tab previews and suspended tab recovery")
                if (!isPlayStoreInstall) {
                    add("Automatic GitHub update checks stay optional in About (toggle off anytime)")
                }
            },
            hasMediaSettingsShortcut = true,
        ),
        ReleaseEntry(
            versionName = "1.3.0",
            versionCode = 4,
            headline = "Media & YouTube Powerhouse",
            highlights = buildList {
                add("Background video & audio playback with lock-screen and Bluetooth controls (ON by default)")
                add("Strict Private Tab redaction on lock screen, notifications, and the media chip")
                add("Fullscreen Auto-PiP on home swipe plus a pulsing Active-Media jump & pause chip (ON by default)")
                add("Fixed Settings sub-menus returning cleanly from Default Browser and Manage Workspaces")
                add("New Media & Playback and About Flowlynx pages in Settings")
                if (!isPlayStoreInstall) {
                    add("Automatic GitHub update checks are ON (~12h while using Flowlynx) — toggle off anytime in About")
                }
            },
            hasMediaSettingsShortcut = true,
        ),
        ReleaseEntry(
            versionName = "1.2.0",
            versionCode = 3,
            headline = "Daily-Driver Reliability & Speed",
            highlights = listOf(
                "Set Flowlynx as your default Android browser right from Settings",
                "Drag-down-to-reload and pill-integrated page loading animation",
                "Faster search startup with speculative preconnect and foreground priority hints",
                "Media-aware tab memory protection and smoother swipe gestures",
            ),
        ),
        ReleaseEntry(
            versionName = "1.1.0",
            versionCode = 2,
            headline = "Fast Setup & M3 Expressive Settings",
            highlights = listOf(
                "10-second Fast Setup with live workspace color previews and bundled uBlock Origin",
                "uBlock Origin enabled by default in Private Tabs too",
                "Streamlined Material 3 Expressive Settings hub",
            ),
        ),
    )
}
