<p align="center">
  <img src="app/src/main/res/drawable-nodpi/ic_launcher_default_foreground.png" alt="Flowlynx logo" width="128" />
</p>

<h1 align="center">Flowlynx</h1>

<p align="center">
  <strong>One browser that adapts from a one-handed phone to a multi-pane Android workstation.</strong><br>
  Workspaces with Pixel-style 3-color Material 3 palettes, privacy-safe Global History &amp; Download Manager, background media &amp; Auto-PiP, Firefox extensions, a docked Zen Sidebar with a side-anchored big-screen menu, and orientation-aware split view, powered by Mozilla GeckoView and Jetpack Compose.
</p>

<p align="center">
  <a href="https://keepandroidopen.org/">
    <img src="https://img.shields.io/badge/dynamic/xml?url=https%3A%2F%2Fkeepandroidopen.org%2F&amp;query=%2F%2Fspan%5B%40class%3D%22countdown-number%22%5D&amp;label=Keep%20Android%20Open&amp;prefix=Days%20left%20%C2%B7%20&amp;style=for-the-badge&amp;logo=android&amp;logoColor=3DDC84&amp;labelColor=152421&amp;color=076341" alt="Keep Android Open campaign countdown" width="420">
  </a>
</p>

<p align="center">
  <a href="https://github.com/JorgeAlmeida04/flowlynx/releases"><img alt="GitHub Release" src="https://img.shields.io/github/v/release/JorgeAlmeida04/flowlynx?display_name=tag&amp;sort=semver&amp;color=5B6CE2"></a>
  <img alt="Android 11+" src="https://img.shields.io/badge/Android-11%2B-3DDC84?logo=android&amp;logoColor=white">
  <img alt="GeckoView 162" src="https://img.shields.io/badge/Engine-GeckoView%20162-FF7139?logo=firefox&amp;logoColor=white">
  <img alt="Kotlin 2.5" src="https://img.shields.io/badge/Kotlin-2.5-7F52FF?logo=kotlin&amp;logoColor=white">
  <img alt="Jetpack Compose" src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&amp;logoColor=white">
  <a href="LICENSE"><img alt="License: MIT" src="https://img.shields.io/badge/License-MIT-4F5D95"></a>
  <a href="https://github.com/JorgeAlmeida04/flowlynx/stargazers"><img alt="GitHub stars" src="https://img.shields.io/github/stars/JorgeAlmeida04/flowlynx?color=F2B84B"></a>
</p>

<p align="center">
  <a href="https://github.com/JorgeAlmeida04/flowlynx/releases"><strong>Releases</strong></a>
  ·
  <a href="PRIVACY.md">Privacy</a>
  ·
  <a href="THIRD_PARTY_NOTICES.md">Third-Party Notices</a>
  ·
  <a href="docs/RELEASE.md">Release &amp; Signing Guide</a>
  ·
  <a href="https://github.com/JorgeAlmeida04/flowlynx/issues">Report a Bug</a>
</p>

Flowlynx keeps your tabs organized without getting in your way, no matter what screen you hold. On a phone, the floating bottom address bar stays within thumb reach, tucks into a movable magnetically snapped bubble while you read (auto-shrinking on vertical short-form video), and supports drag-to-reload, drag-to-dismiss menus, global Text Zoom, and tactile haptics. Open Flowlynx on a tablet, foldable, or Android laptop and it transforms into a desktop-class workstation with a docked resizable Zen Sidebar, a context-pruned side-anchored 3-dot popover across both portrait and landscape, 1-tap Zen-to-Bubble reading mode, 2-pane portrait and 2-to-3-pane landscape split view, right-click menus, and hardware keyboard shortcuts.

Everything runs locally on **Mozilla GeckoView 162** with a 10-second Fast Setup, pre-installed auto-updating **uBlock Origin** (enabled in Private Tabs by default), privacy-safe Global History, an in-app Material 3 Download Manager, one-tap OS notifications to wipe all open Private Workspaces, background media &amp; fullscreen Auto-PiP, Pixel-style 3-color Material 3 workspace personalization, privacy-safe JSON backup &amp; restore, low-RAM `onKill` automatic recovery, and zero telemetry.

<p align="center">
  <img src="docs/screenshots/flowlynx-phone-pill.png" alt="Flowlynx on phone with floating bottom address pill" height="340" />
  &nbsp;
  <img src="docs/screenshots/flowlynx-phone-tabs.png" alt="Flowlynx phone Card View tab switcher with workspaces and swipe gestures" height="340" />
  &nbsp;
  <img src="docs/screenshots/flowlynx-extensions-installed.png" alt="Flowlynx Extensions menu with pre-installed uBlock Origin and Allow in Private Tabs toggle" height="340" />
</p>
<p align="center">
  <em>On phones: floating bottom address bar, Card View tab switcher with live previews and workspaces, and pre-installed uBlock Origin with per-extension Private Tabs control.</em>
</p>

<p align="center">
  <img src="docs/screenshots/flowlynx-tablet-menu-portrait.png" alt="Flowlynx side-anchored Wide Rail page menu in tablet portrait" height="320" />
  &nbsp;
  <img src="docs/screenshots/flowlynx-split-portrait.png" alt="Flowlynx 2-pane top and bottom split view on portrait tablet" height="320" />
  &nbsp;
  <img src="docs/screenshots/flowlynx-settings-hub.png" alt="Flowlynx Material 3 Expressive Settings hub" height="320" />
</p>
<p align="center">
  <em>Side-anchored portrait Wide Rail menu, 2-pane portrait top/bottom split view, and the Material 3 Expressive Settings hub.</em>
</p>

<p align="center">
  <img src="docs/screenshots/flowlynx-tablet-menu-landscape.png" alt="Flowlynx docked Zen Sidebar with side-anchored page menu in tablet landscape" width="440" />
  &nbsp;
  <img src="docs/screenshots/flowlynx-split-landscape.png" alt="Flowlynx side-by-side split view on landscape tablet" width="440" />
</p>
<p align="center">
  <em>Docked resizable Zen Sidebar with the context-pruned side-anchored menu and multi-pane landscape split view.</em>
</p>

## An independent browser

Flowlynx is an independent, open-source project built from scratch around Mozilla's GeckoView engine. It is not a Firefox product, and it is not affiliated with, endorsed by, or supported by Mozilla or the Zen Browser team.

## Download

- <a href="https://github.com/JorgeAlmeida04/flowlynx/releases/latest"><img alt="GitHub Releases" src="https://img.shields.io/badge/GitHub%20Releases-Download%20APK-181717?style=for-the-badge&amp;logo=github&amp;logoColor=white" height="36" align="middle"></a> Download the APK matching your device (`arm64-v8a` for almost all modern Android phones, foldables, and tablets; `armeabi-v7a` for older 32-bit ARM devices; `x86_64` for emulators and x86 laptops).
- <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/JorgeAlmeida04/flowlynx"><img alt="Add to Obtainium" src="https://img.shields.io/badge/Obtainium-Track%20Releases-6750A4?style=for-the-badge&amp;logo=android&amp;logoColor=white" height="36" align="middle"></a> Track and auto-update directly from GitHub Releases.
- <a href="https://github.com/RookieEnough/Orion-Store"><img alt="Available on Orion Store" src="https://img.shields.io/badge/Orion%20Store-Available%20Now-1E3A8A?style=for-the-badge&amp;logo=android&amp;logoColor=white" height="36" align="middle"></a> Install and update Flowlynx directly from **Orion Store**.

Verify the SHA-256 signing certificate fingerprint of GitHub Release APKs with [AppVerifier](https://github.com/soupslurpr/AppVerifier):

```text
A9:15:93:E0:54:84:5C:D5:8D:FC:C6:7C:59:5D:47:49:8C:B2:B9:BB:5F:83:95:CC:F8:0E:54:EF:15:5E:AB:A9
```

*Note on store channels:* Google Play Store (`.aab` Play App Signing) is coming soon, alongside IzzyOnDroid and a dedicated FOSS / F-Droid track. Direct GitHub Release, Obtainium, and Orion Store APKs are always signed with the fingerprint above and include an optional in-app ABI-matched SHA-256-verified APK updater (automatically disabled on Play Store builds).

## Highlights

### Adaptive Chrome for Phones, Tablets, Foldables & Laptops
- **Phones (`< 600dp`):** Floating bottom address pill with drag-down-to-reload, pill-integrated loading motion, auto-morphing magnetic bubble (which auto-tucks out of the way on YouTube Shorts, Reels, and TikTok), a drag-to-dismiss in-window bottom-sheet 3-dot page menu that preserves active webpage popups, and a Card View tab switcher with live previews and pointer-anchored drag-to-workspace movement.
- **Big-Screen Side-Anchored Page Menu (Portrait & Landscape):** On tablets, foldables, and wide landscape windows (`>= 600dp`), tapping `⋮` opens a coherent single-column floating popover anchored right beside the left/right Wide Rail or canvas-side next to Zen Sidebar, edge-clamped cleanly against system bars and wide portrait sidebars, and scrolling smoothly inside the card on short sideways phone screens.
- **Context-Pruned Actions & 1-Tap Zen-to-Bubble:** Automatically removes buttons already visible on screen (`Extensions` on Wide Rail; `New tab`, `Reload`, `Copy URL`, and `Extensions` on Zen Sidebar) while keeping Flowlynx's familiar icons and stacked `Desktop site` and `Text zoom` controls. Tapping **Bubble** inside Zen Sidebar closes the sidebar and drops straight into the floating Bubble in one tap.
- **Workstation Multitasking:** Switch between **Card View** (floating vertical rail) and a docked, resizable **Zen Sidebar** with Shared Pins, 2-pane top-and-bottom portrait split view, 2-pane and 3-pane side-by-side landscape split view, right-click menus, and hardware keyboard shortcuts.

### Privacy-Safe Global History, Download Manager & Private Workspaces
- **Global Browsing History:** Switch between **All History** and **This Tab** with Today / Yesterday / Earlier grouping, live search, and single-item delete. Query parameters, URL fragments, credentials, and Private Workspaces are never persisted. Clearing history wipes history and back/forward stacks while keeping live open tabs intact (with an optional unchecked **Close open tabs** toggle).
- **Material 3 In-App Download Manager:** Access downloads right from the 3-dot Page Menu with live active progress, Cancel, Open, Share, Retry, and Clear Completed. Downloads started inside Private Workspaces stay strictly isolated in RAM.
- **One-Tap Close Private Workspaces Notification:** An optional Android notification lets you wipe all open Private Workspaces in one tap, silently in the background when outside Flowlynx or returning directly to your previous standard workspace and tab when inside Private Mode.
- **RAM-Only Private Isolation:** Private workspaces use obsidian-violet theming, `FLAG_SECURE` screenshot/Recents blocking, private IME keyboard flags (`IME_FLAG_NO_PERSONALIZED_LEARNING`), and zero disk persistence.

### Material 3 Expressive Personalization, Zoom & Haptics
- **Pixel-Style 3-Slice Material 3 Palettes:** Every workspace uses authentic Primary, Secondary, and Tertiary Material 3 color layers across Fast Setup, Settings, and the Workspace Editor, plus Android 12+ System Wallpaper dynamic color.
- **Interactive 3-Color HCT Studio:** Tune perceptual **Hue** and **Chroma** per slice, tap **Match** for instant tonal harmony, or enter exact `#RRGGBB` hex values with a live Light/Dark preview and automatic WCAG contrast guardrails.
- **Workspace Icons & App Icons:** Pick from 22 categorized Material Rounded vectors or any UTF-8 emoji (always paired with full workspace names), plus 6 adaptive app icons (`Default`, `Crimson`, `Emerald`, `Violet`, `Amber`, `Classic`), `Auto` / OLED `Dark` theme modes, and an Extra-Expressive corner radii toggle.
- **Global Text Zoom & Tactile Haptics:** Scale page text globally from **80% to 150%** in both the 3-dot Page Menu and **Settings -> Appearance**, paired with tactile haptic feedback across buttons, switches, menus, tabs, and gestures (toggleable in **Settings -> Navigation & Controls**).

### Media & YouTube Powerhouse
- **Background Video & Audio Playback:** Keep videos and audio playing when switching apps or locking your screen with native lock-screen, notification, and Bluetooth transport controls (ON by default in **Settings -> Media & Playback**).
- **Fullscreen Auto-PiP & Orientation Control:** Automatically enter Picture-in-Picture when swiping home from a playing fullscreen video, with responsive play/pause controls inside PiP and after returning. Choose **Follow device** (vertical fullscreen when Auto-Rotate is off), **Landscape**, or **Portrait**.
- **Movable Active-Media Chip & Private Redaction:** Drag or dismiss the floating Active-Media chip to jump back to or pause a background-playing tab. Private Tabs never expose titles, channels, or thumbnails to notifications, lock screens, or the media chip.

### Fast Setup, uBlock Origin, Firefox Extensions & JSON Backup
- **10-Second Fast Setup:** Configure your workspace color, search provider, uBlock Origin, Background Play, Auto-PiP, optional notification permissions, and (on large screens) Card View vs. Zen Sidebar in seconds, with a persistent **Skip** button.
- **GeckoView 162 + Firefox Extensions:** Pre-installed auto-updating **uBlock Origin** (enabled in Private Tabs by default), per-extension **Allow in Private Tabs** toggles, built-in Mozilla Add-ons (AMO) catalog with an in-sheet Store detail drawer, active-tab-synced extension popups, direct HTTPS `.xpi` installs, and local `.xpi` file installs.
- **Privacy-Safe JSON Backup & Restore:** Export and restore workspaces, custom 3-color palettes, emoji icons, clean open tabs, and browser settings via Android's Storage Access Framework in **Settings -> Backup & Restore** with a full Import Preview (**Merge** vs. **Replace**). Never exports Private Workspaces, cookies, credentials, query strings, or browsing history.
- **Direct In-App Updates & Offline What's New:** Check offline release highlights in **Settings -> About Flowlynx**, plus optional non-Play GitHub update checks and ABI-matched SHA-256-verified in-app APK updates (isolated in `:direct-updater`).

## Explore the details

<details>
<summary><strong>Workspaces, Site Permissions, and External Links</strong></summary>

- **Workspace-Scoped Site Permissions:** Allow, block, or reset camera, microphone, location, and notification permissions per site inside each individual workspace.
- **External Link Routing & Default Browser:** Set Flowlynx as your default Android browser right from Settings, and route links tapped in other apps to your active workspace, a dedicated Inbox workspace, or an interactive workspace chooser.
- **Selective Clear Browsing Data:** Wipe history, cookies, site data, or cached tab previews independently while keeping your workspace names, order, and live open tabs intact unless you explicitly check **Close open tabs**.

</details>

<details>
<summary><strong>Hardware Keyboard Shortcuts</strong></summary>

| Shortcut | Action |
| --- | --- |
| `Ctrl/Cmd + T` | Open new tab |
| `Ctrl/Cmd + Shift + N` or `P` | Open new private tab |
| `Ctrl/Cmd + W` | Close current tab |
| `Ctrl/Cmd + L`, `Alt + D`, or `F6` | Focus address bar |
| `Ctrl/Cmd + R`, `Ctrl/Cmd + Shift + R`, or `F5` | Reload current tab |
| `Alt + Left` or `Ctrl/Cmd + [` | Go back |
| `Alt + Right` or `Ctrl/Cmd + ]` | Go forward |
| `Ctrl/Cmd + Tab` or `Ctrl/Cmd + Page Down` | Next tab |
| `Ctrl/Cmd + Shift + Tab` or `Ctrl/Cmd + Page Up` | Previous tab |
| `Ctrl/Cmd + 1` to `8` | Jump to tab 1 through 8 |
| `Ctrl/Cmd + 9` | Jump to last tab |
| `Ctrl/Cmd + B` or `Ctrl/Cmd + Shift + S` | Toggle Zen Sidebar |
| `Ctrl/Cmd + Shift + V` | Open or expand Split View |
| `Ctrl/Cmd + H` | Open history |
| `Escape` | Dismiss context menu, close editor/sheet, or exit fullscreen |

</details>

<details>
<summary><strong>Under the Hood (Performance, Low-RAM Recovery, and Engine Hygiene)</strong></summary>

- **Sub-200ms Cold Start:** Zero-Compose Frame-0 launch shell, vendored Material Rounded icon vectors, R8 minification, install-time ART Baseline Profile, Gecko child-process startup guards, speculative search preconnect, `LazyColumn`-virtualized History and Downloads panels, and parallel Room + DataStore recovery.
- **Low-RAM `onKill` Recovery & Bounded Session Pool:** Automatic recovery from OS low-memory kills so foreground tabs never get stuck on a black screen on 4GB devices, paired with a configurable resident `GeckoSession` ceiling, split-pane and media-aware pinning, capture-before-release RAM tab previews, and instant suspended-tab recovery.
- **Honest Error Recovery:** Dedicated offline, crash, failed-restore, and certificate-blocking recovery surfaces backed by Android Keystore-encrypted session checkpoints.
- **Verified Quiet Engine Packaging:** Build-time ASM bytecode instrumentation (`buildSrc`) strips verbose and debug logs from packaged Gecko dependency classes, verified on both debug and release APKs by `verifyPackagedGeckoLogs`.

</details>

## Architecture

Flowlynx separates fast startup and adaptive multi-screen ergonomics from engine weight. A lightweight native Frame-0 launch shell paints immediately while workspace metadata recovers in parallel from Room and DataStore; once ready, the adaptive Jetpack Compose chrome mounts over a single shared `GeckoRuntime` whose live sessions are managed by a bounded pool that pins visible split panes, active media sessions, and recovers gracefully from OS `onKill` evictions.

```mermaid
flowchart TD
    subgraph UI["Adaptive Chrome (Jetpack Compose & Material 3)"]
        Shell["Fast Frame-0 Launch Shell"]
        Compact["Phone Bottom Pill, Magnetic Bubble & Bottom Menu"]
        Wide["Vertical Rail, Zen Sidebar & Side-Anchored Popover"]
        Split["2-Pane Portrait / 2-3 Pane Landscape Split"]
        Panels["Global History, M3 Downloads & 3-Color HCT Studio"]
    end

    subgraph Core["Browser Coordinator (FlowlynxApp)"]
        Workspaces["Workspaces, Shared Pins & Private Isolation"]
        Media["Background Play Service, Auto-PiP & Fullscreen"]
        Pool["Bounded Session Pool & onKill Recovery"]
        Updater["Isolated :direct-updater (Non-Play SHA-256)"]
    end

    subgraph Storage["Local Persistence & Portability"]
        Room["Room DB (Workspaces, History & Downloads)"]
        Prefs["DataStore Preferences"]
        Backup["Versioned Privacy-Safe JSON Codec (SAF)"]
        Crypto["Keystore Encrypted Checkpoints"]
        RamOnly["RAM-Only Private State (FLAG_SECURE + OS Wipe)"]
    end

    subgraph Engine["Mozilla GeckoView 162"]
        Runtime["Single Shared GeckoRuntime"]
        Sessions["Live GeckoSessions (1 to 3 Visible Panes)"]
        Addons["WebExtensions (.xpi & AMO Store Drawer)"]
    end

    Shell --> Compact
    Shell --> Wide
    Compact --> Workspaces
    Wide --> Workspaces
    Split --> Pool
    Panels --> Workspaces

    Workspaces --> Room
    Workspaces --> Prefs
    Workspaces --> Backup
    Workspaces --> RamOnly
    Media --> Sessions
    Pool --> Sessions
    Updater --> Prefs

    Sessions --> Runtime
    Addons --> Runtime
```

## Privacy and limitations

Flowlynx collects **no telemetry, analytics, crash reports, or remote browsing history**. Your workspaces, preferences, sanitized local history, downloads index, session checkpoints, and Gecko profile stay inside private local storage and are excluded from Android Auto Backup and device-to-device transfer. Read the full [Privacy Policy](PRIVACY.md) for details.

A few honest boundaries worth knowing upfront:

- **Firefox extension compatibility:** Add-ons run against GeckoView's public Android embedder surface. Desktop Firefox support does not guarantee that every extension works identically on Android.
- **WebAuthn / Passkeys (`play-services-fido`):** Mozilla GeckoView transitively includes Google's `play-services-fido` library to support Android FIDO2 passkeys when a site requests them. Flowlynx ships zero analytics, Firebase, Crashlytics, or ad SDKs; a dedicated FOSS / GMS-free build track is planned for F-Droid / IzzyOnDroid distribution.
- **Local-only today:** Cross-device cloud sync is not included yet. Use **Settings -> Backup & Restore** for portable, privacy-safe JSON transfers between devices.

## Report a bug or request a feature

| Channel | Link |
| --- | --- |
| Bug reports & feature requests | [Open an issue on GitHub](https://github.com/JorgeAlmeida04/flowlynx/issues) |
| Privacy & security questions | [Privacy Policy](PRIVACY.md) · [GitHub Issues](https://github.com/JorgeAlmeida04/flowlynx/issues) |

<details>
<summary><strong>Building from Source</strong></summary>

Requires the Android SDK (`ANDROID_HOME` or `sdk.dir` in `local.properties`), Java 21 for the Gradle daemon, and Python 3 for `verifyPackagedGeckoLogs`.

```bash
# Build debug, R8 benchmark, or release APKs
./gradlew :app:assembleDebug
./gradlew :app:assembleBenchmark
./gradlew :app:assembleRelease

# Run unit tests, Android Lint, and Gecko log stripping verification
./gradlew :app:testDebugUnitTest :app:lintDebug :app:verifyPackagedGeckoLogs
```

For release keystore setup, signing verification, and cutting a GitHub Release tag, see [docs/RELEASE.md](docs/RELEASE.md).

</details>

## License & attributions

Flowlynx is licensed under the [MIT License](LICENSE). Copyright (c) 2026 Jorge Almeida.

Third-party components, including Mozilla GeckoView (MPL-2.0) and vendored Material Symbols Rounded icons (Apache-2.0), retain their respective licenses; see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Firefox and Mozilla are trademarks of the Mozilla Foundation, and this repository grants no rights to Mozilla's trademarks.
