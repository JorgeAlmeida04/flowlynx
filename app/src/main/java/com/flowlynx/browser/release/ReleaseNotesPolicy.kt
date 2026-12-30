package com.flowlynx.browser.release

/**
 * Offline bundled release notes catalog powering Settings -> About -> What's new.
 * Zero network delay, works fully offline, and adapts copy cleanly between
 * Google Play Store and non-Play (GitHub / Orion / sideload) installs.
 */
object ReleaseNotesPolicy {

    const val LATEST_VERSION_NAME = "1.5.2"
    const val LATEST_VERSION_CODE = 8

    data class ReleaseEntry(
        val versionName: String,
        val versionCode: Int,
        val headline: String,
        val highlights: List<String>,
        val hasMediaSettingsShortcut: Boolean = false,
        val hasNotificationOptInShortcut: Boolean = false,
    )

    fun entries(isPlayStoreInstall: Boolean): List<ReleaseEntry> = listOf(
        ReleaseEntry(
            versionName = "1.5.2",
            versionCode = 8,
            headline = "Big-Screen Side-Anchored Page Menu & 1-Tap Zen-to-Bubble",
            highlights = buildList {
                add("Redesigned the 3-dot Page Menu on tablets, foldables, and landscape wide screens as a coherent single-column floating popover anchored right beside the Wide Rail or Zen Sidebar in both portrait and landscape")
                add("Context-aware pruning removes duplicate actions already on screen (Extensions on Wide Rail; New tab, Reload, Copy URL, and Extensions on Zen Sidebar) while keeping Flowlynx's familiar icons and stacked Desktop site and Text zoom rows")
                add("Fixed the Bubble action in Zen Sidebar so tapping it closes the docked sidebar and collapses straight into the floating Bubble in one tap")
                add("Keeps active webpage popups open behind the menu, clamps cleanly against system bars and wide portrait sidebars, and scrolls smoothly inside the card on short sideways phone screens")
                if (!isPlayStoreInstall) {
                    add("Automatic GitHub update checks stay optional in About (toggle off anytime)")
                }
            },
            hasMediaSettingsShortcut = false,
            hasNotificationOptInShortcut = false,
        ),
        ReleaseEntry(
            versionName = "1.5.1",
            versionCode = 7,
            headline = "Privacy-Safe Global History, M3 Download Manager & Quick-Close Private Workspaces",
            highlights = buildList {
                add("New privacy-safe Global Browsing History panel with All History and This Tab views, Today/Yesterday/Earlier grouping, live search, and single-item delete (query parameters, fragments, credentials, and Private Workspaces are never saved)")
                add("New Material 3 Expressive In-App Download Manager in the 3-dot Page Menu with live active progress, Cancel, Open, Share, Retry, Clear Completed, and RAM-only isolation for Private downloads")
                add("New OS notification to close all open private workspaces in one tap: wipes silently in the background when outside Flowlynx, or returns directly to your previously opened standard workspace and tab when inside Private Mode")
                add("One-tap notification opt-in right here in What's New and in Quick Setup for Download Manager progress and closing private workspaces")
                if (!isPlayStoreInstall) {
                    add("Automatic GitHub update checks stay optional in About (toggle off anytime)")
                }
            },
            hasMediaSettingsShortcut = false,
            hasNotificationOptInShortcut = true,
        ),
        ReleaseEntry(
            versionName = "1.5.0",
            versionCode = 6,
            headline = "Low-RAM Stability, Extensions Overhaul, Tactile UX & Global Zoom",
            highlights = buildList {
                add("Automatic recovery from OS low-memory kills so foreground tabs never get stuck on a black screen on lower-RAM devices")
                add("Fixed Settings -> Tabs & Workspaces -> Workspaces opening cleanly on the first tap without bouncing back")
                add("Clear History now wipes browsing history and back-forward stacks while keeping live open tabs intact, plus a new unchecked-by-default Close open tabs option")
                add("Extensions overhaul: working Open button with active-tab sync, extension tab creation, private popup isolation, options-page fallback, cleaner popup drawer, and a new in-sheet Store detail drawer")
                add("Polished Tab Manager with a cleaner header and pointer-anchored drag-to-workspace pill, movable and dismissible floating media chip, and auto-shrinking nav bubble on YouTube Shorts")
                add("Global Text scale (Zoom) from 80% to 150% in both the 3-dot Page Menu and Settings -> Appearance")
                add("Tactile haptic feedback across browser buttons, switches, menus, tabs, and gestures with a toggle in Settings -> Navigation & Controls")
                add("Full drag-down-to-dismiss on the 3-dot Page Menu and smoother scroll-up without Pull-to-Refresh hijacking extension pages or nested web views")
                if (!isPlayStoreInstall) {
                    add("Direct in-app ABI-matched APK updater with live progress and SHA-256 verification in About (automatic GitHub update checks stay optional)")
                }
            },
            hasMediaSettingsShortcut = false,
        ),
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
            hasMediaSettingsShortcut = false,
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
