package com.flowlynx.browser.release

/**
 * Offline bundled release notes catalog powering Settings -> About -> What's new.
 * Zero network delay, works fully offline, and adapts copy cleanly between
 * Google Play Store and non-Play (GitHub / Orion / sideload) installs.
 */
object ReleaseNotesPolicy {

    const val LATEST_VERSION_NAME = "1.5.5"
    const val LATEST_VERSION_CODE = 11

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
            versionName = "1.5.5",
            versionCode = 11,
            headline = "Dual-Contrast Anchored Bubble, Zen Centered Search & Start Page Parity",
            highlights = buildList {
                add("Shrank the navigation bubble to a sleeker 46dp visual footprint (keeping a full 48dp touch target) with a dual-contrast outer dark hairline, light inner rim, and opposing-luminance arrow halo so it stays legible over solid white and black pages down to 20% glass opacity")
                add("Added an opt-in Anchor bubble switch in Navigation & Controls that locks the bubble to its default starting spot without dragging, hides drag-only settings while anchored, and preserves vertical-video edge tuck on Shorts, Reels, and TikTok")
                add("Upgraded docked Zen Sidebar search on tablets and foldables into a centered writable command bar across both the Start Page and live webpages, while removing the duplicate Start Page search capsule when Zen Sidebar is docked")
                add("Cleaned up the Private Spaces Start Page to mirror the frameless standard Start Page across phones and big screens")
                if (!isPlayStoreInstall) {
                    add("Automatic GitHub update checks stay optional in About (toggle off anytime)")
                }
            },
            hasMediaSettingsShortcut = false,
            hasNotificationOptInShortcut = false,
        ),
        ReleaseEntry(
            versionName = "1.5.4",
            versionCode = 10,
            headline = "Web Share, 4GB RAM Tuning, Adaptive Icons & Motion Polish",
            highlights = buildList {
                add("Wired GeckoView web prompts so YouTube Share and native navigator.share buttons open the Android Share Sheet alongside web alerts, confirms, and select pickers")
                add("Improved 4GB RAM stability by demoting background tabs from high process priority, trimming preview caches early under memory pressure, and evicting inactive-workspace tabs first")
                add("Added mid-video vertical swipe (up or down) to exit fullscreen video on YouTube and HTML5 players without affecting horizontal scrubbing or fullscreen web games")
                add("Redesigned Tab-to-Workspace drag with a miniature live tab card and a spring-expanded wrapped workspace drop tray so every workspace is reachable one-handed")
                add("Replaced the bare restoring text screen with a blurred preview, breathing Flowlynx crest, and tap-reactive lynx Easter egg")
                add("Synced your chosen custom Flowlynx app icon live across About Flowlynx, Settings, Start Page, Fast Setup, and the restoring overlay, adapting automatically to Light, Dark, and Private modes")
                add("Removed the phone navigation bar drag handle while keeping swipe-up-for-tabs, added a Bubble Opacity slider and opt-in Scroll up to reveal bar toggle, removed the duplicate Start Page search bar on phones, made the address bar X clear text before closing, and parked the 3-dot menu behind sub-panels for zero-flash Back navigation")
                if (!isPlayStoreInstall) {
                    add("Automatic GitHub update checks stay optional in About (toggle off anytime)")
                }
            },
            hasMediaSettingsShortcut = false,
            hasNotificationOptInShortcut = false,
        ),
        ReleaseEntry(
            versionName = "1.5.3",
            versionCode = 9,
            headline = "Background Media, Hinge-Aware Foldable Split & 19 QA Fixes",
            highlights = buildList {
                add("Fixed background HTML5 audio and video playback so media keeps playing smoothly when switching tabs with the floating Active Media Chip, and cleanly releases when paused or finished")
                add("Prevented external file downloads from overwriting the active tab URL or security icon, and cleared stalled page loading indicators after network errors or media loads")
                add("Added hinge-aware Split-Screen orientation on foldables (side-by-side on vertical folds), preserved left-docked Navigation Rail and Zen Sidebar bubble edges, and auto-opened Zen Sidebar when picked in Quick Setup")
                add("Ported the network error recovery card to Material 3 Expressive Compose with workspace colors, clearer DNS vs offline messaging, and gated cached-copy actions")
                add("Fixed live This Tab history updates, stopped search-engine result pages from cluttering Global History, and kept Personal Tab Overview visible even when Private tabs are open in the background")
                add("Fixed Light Mode status bar icon contrast across bottom sheets, isolated onboarding and modal overlays for screen readers, pinned the New Workspace action footer, and preserved Tab Manager state during live system font-size changes")
                add("Polished Tab Manager undo banner clearance above workspace pills, empty-state search bar focus, Share link iconography, subdomain-aware tab/history avatars, and compact phone settings copy")
                if (!isPlayStoreInstall) {
                    add("Automatic GitHub update checks stay optional in About (toggle off anytime)")
                }
            },
            hasMediaSettingsShortcut = false,
            hasNotificationOptInShortcut = false,
        ),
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
    )
}
