package com.flowlynx.browser.release

/**
 * Offline bundled release notes catalog powering Settings -> About -> What's new.
 * Zero network delay, works fully offline, and adapts copy cleanly between
 * Google Play Store and non-Play (GitHub / Orion / sideload) installs.
 */
object ReleaseNotesPolicy {

    const val LATEST_VERSION_NAME = "1.3.0"
    const val LATEST_VERSION_CODE = 4

    data class ReleaseEntry(
        val versionName: String,
        val versionCode: Int,
        val headline: String,
        val highlights: List<String>,
        val hasMediaSettingsShortcut: Boolean = false,
    )

    fun entries(isPlayStoreInstall: Boolean): List<ReleaseEntry> = listOf(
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
