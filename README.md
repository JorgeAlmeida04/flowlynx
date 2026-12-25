<p align="center">
  <img src="app/src/main/res/drawable-nodpi/ic_launcher_default_foreground.png" alt="Flowlynx logo" width="128" />
</p>

<h1 align="center">Flowlynx</h1>

<p align="center">
  <strong>Workspaces, multi-pane split view, and Firefox extensions on Android.</strong><br>
  An independent Android browser powered by Mozilla GeckoView and Jetpack Compose (Material 3), built for phones, foldables, tablets, and Android laptops.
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

Flowlynx is a fast, privacy-focused Android browser that adapts cleanly to whatever screen you hold. On phones, a floating bottom pill morphs out of your way into a movable bubble while you read. On tablets, foldables, and Android laptops, Flowlynx unlocks a docked resizable Zen Sidebar, 2-pane horizontal split screen in portrait, 2-pane and 3-pane side-by-side split screen in landscape, right-click context menus, and desktop hardware keyboard shortcuts.

Under the hood, Flowlynx runs on **Mozilla GeckoView** with support for Firefox WebExtensions (`.xpi`), encrypted session recovery, workspace-scoped permissions, RAM-only private workspaces with `FLAG_SECURE`, and a sub-200ms cold-start architecture.

<p align="center">
  <img src="docs/screenshots/flowlynx-app-icons.png" alt="Flowlynx Settings with 6 selectable adaptive dark app icons" height="320" />
  &nbsp;
  <img src="docs/screenshots/flowlynx-start-page.png" alt="Flowlynx Start Page on portrait tablet with floating vertical rail" height="320" />
  &nbsp;
  <img src="docs/screenshots/flowlynx-split-portrait.png" alt="Flowlynx 2-pane horizontal top and bottom split view on portrait tablet" height="320" />
</p>

<p align="center">
  <img src="docs/screenshots/flowlynx-split-landscape.png" alt="Flowlynx side-by-side split view on landscape tablet" width="760" />
</p>

## An independent browser

Flowlynx is an independent, open-source project built from scratch around Mozilla's GeckoView engine. It is not a Firefox product, and it is not affiliated with, endorsed by, or supported by Mozilla or the Zen Browser team.

## Download

Flowlynx is being prepared for broad multi-store availability so you can always install and update it on your own terms, regardless of platform store restrictions.

- <a href="https://github.com/JorgeAlmeida04/flowlynx/releases/latest"><img alt="GitHub Releases" src="https://img.shields.io/badge/GitHub%20Releases-Download%20APK-181717?style=for-the-badge&amp;logo=github&amp;logoColor=white" height="36" align="middle"></a> Download the APK matching your device (`arm64-v8a` for most modern Android phones and tablets, `armeabi-v7a`, or `x86_64`).
- <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/JorgeAlmeida04/flowlynx"><img alt="Add to Obtainium" src="https://img.shields.io/badge/Obtainium-Track%20Releases-6750A4?style=for-the-badge&amp;logo=android&amp;logoColor=white" height="36" align="middle"></a> Track and auto-update directly from GitHub Releases.
- <img alt="Google Play Coming Soon" src="https://img.shields.io/badge/Google%20Play-Coming%20Soon-414141?style=for-the-badge&amp;logo=googleplay&amp;logoColor=3DDC84" height="36" align="middle"> Planned distribution on Google Play.
- <img alt="F-Droid Coming Soon" src="https://img.shields.io/badge/F--Droid-Coming%20Soon-1976D2?style=for-the-badge&amp;logo=fdroid&amp;logoColor=white" height="36" align="middle"> Planned distribution on F-Droid.
- <img alt="IzzyOnDroid Coming Soon" src="https://img.shields.io/badge/IzzyOnDroid-Coming%20Soon-37474F?style=for-the-badge&amp;logo=android&amp;logoColor=white" height="36" align="middle"> Planned distribution on IzzyOnDroid.

## Highlights

### Firefox extensions on Android
Flowlynx runs on **GeckoView 162** and supports Mozilla-signed Firefox extensions (`.xpi`) directly on Android. Install add-ons from the built-in Mozilla Add-ons (AMO) store view, direct HTTPS `.xpi` URLs, or local files with explicit consent prompts, extension badges, and in-chrome extension popups.

### Built for phones, foldables, tablets, and Android laptops
- **Phones (`< 600dp`)**: Floating bottom address bar that auto-morphs into a draggable bubble on scroll, paired with a full-screen Card View tab switcher with swipe gestures and undo.
- **Large screens (`>= 600dp`)**: Choose in Settings between **Card View** (floating left/right vertical rail) and a docked, resizable **Zen Sidebar** with Shared Pins and drag-to-collapse.
- **Desktop input ready**: Mouse right-click and touch long-press context menus (anchored popover on wide screens, thumb-friendly card on phones) plus a full hardware keyboard shortcut suite.

### Orientation-aware multi-pane split screen
- **Portrait tablets (`>= 600dp`, portrait)**: Horizontal top/bottom split capped at **2 live tabs**, with a vertical drag divider and unobstructed focus bars.
- **Landscape tablets, foldables, and tri-folds**: Side-by-side **2-pane** (`600-959dp`) and **3-pane** (`>= 960dp`) live split view with zero-reflow ghost-guide dividers, double-tap equal sizing, drag-past-floor pane dismiss, and automatic 3-to-2 rotation step-down that restores pane 3 when rotated back.

### Explore all features

<details>
<summary><strong>Workspaces, Shared Pins, and Privacy</strong></summary>

- **Named Workspaces**: Group tabs into separate workspaces with custom palettes, icons, workspace ordering, and cross-workspace Shared Pins.
- **RAM-Only Private Workspaces**: Isolated obsidian sessions with `FLAG_SECURE` enforced to prevent screenshots and recents leakage.
- **Workspace-Scoped Permissions**: Manage camera, microphone, location, and notification permissions per origin inside each workspace.
- **External Link Routing**: Send incoming `http`/`https` links to the active workspace, a dedicated Inbox workspace, or an interactive chooser.
- **Clean Engine Packaging**: Custom ASM bytecode instrumentation (`buildSrc`) strips verbose/debug Gecko dependency logs at build time, verified by `verifyPackagedGeckoLogs`.

</details>

<details>
<summary><strong>Media Immersion and Personalization</strong></summary>

- **Fullscreen HTML5 Media**: Edge-to-edge fullscreen video playback that keeps browser chrome and pills suppressed across portrait/landscape rotation.
- **6 Selectable Adaptive App Icons**: Pick `Default`, `Crimson`, `Emerald`, `Violet`, `Amber`, or `Classic` in **Settings -> Appearance -> App icon**, with `Auto` (adapts to system dark mode), explicit `Dark` OLED glass, and Material You monochrome theming.
- **Material 3 Expressive Themes**: Dynamic workspace palettes, System/Light/Dark modes, and Extra-Expressive corner radii toggle.

</details>

<details>
<summary><strong>Performance and Session Recovery</strong></summary>

- **Sub-200ms Cold Start**: Zero-Compose Frame-0 launch shell, vendored Material Rounded icon vectors, R8 minification, install-time ART Baseline Profile, Gecko child-process startup guards, and parallel Room + DataStore recovery.
- **Bounded Resident Session Pool**: Configurable active `GeckoSession` pool ceiling with split-pane pinning so visible panes are never evicted.
- **Honest Error Recovery**: Dedicated offline, crash, failed-restore, and certificate-blocking recovery surfaces with encrypted checkpoint persistence.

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

---

## Tech Stack

- **Language**: Kotlin `2.5.0` (target JVM bytecode Java 17, Gradle daemon Java 21)
- **Browser Engine**: Mozilla GeckoView `162` (Mozilla Maven repository)
- **UI**: Jetpack Compose (BOM `2026.12.00`), Material 3, Jetpack WindowManager `1.5.1`
- **Persistence**: Room `2.8.5` (with KSP), AndroidX DataStore Preferences `1.3.0`
- **Android SDK**: `minSdk 30` (Android 11), `targetSdk 36`, `compileSdk 37`
- **ABI Splits**: `arm64-v8a`, `armeabi-v7a`, `x86_64`

## Project Structure

```text
app/src/main/java/com/flowlynx/
├── FlowlynxApp.kt              # Application entry point, shared GeckoRuntime, workspace/tab coordinator
├── MainActivity.kt             # Host Activity, Frame-0 shell, adaptive chrome, split-screen host, shortcuts
├── ui/theme/                   # Material 3 expressive theme tokens, typography, vendored icon vectors
└── browser/
    ├── downloads/              # Download handling
    ├── extensions/             # GeckoView WebExtension manager, AMO store, consent & popup sheets
    ├── history/                # Tab and browsing history UI
    ├── ime/                    # Soft keyboard coordination
    ├── input/                  # Hardware keyboard shortcut resolver
    ├── menu/                   # Context menu policy, anchored/bottom overlay, page menu sheets
    ├── panels/                 # Shared Material 3 expressive sheet & card components
    ├── permissions/            # Workspace-scoped site permission prompts and settings
    ├── recovery/               # Cold-start recovery, crash/offline/cert surfaces, URL sanitization
    ├── settings/               # In-sheet Settings navigation, App Icon catalog & switcher, search providers
    ├── split/                  # Multi-pane split policy (2/3-pane landscape, 2-pane portrait) & chrome
    ├── storage/                # Room database, DataStore preferences, encrypted checkpoint storage
    ├── tabs/                   # Tab models, Card View overview, resident session pool, preview cache
    ├── toolbar/                # Adaptive phone pill, wide vertical rail, Zen Sidebar, fullscreen policy
    └── workspaces/             # Workspace manager, themes, icons, Shared Pins, move/switch sheets
```

## Building and Testing

### Prerequisites
- Android SDK installed with `ANDROID_HOME` exported or `sdk.dir` configured in `local.properties`.
- Java 21 runtime for the Gradle daemon.
- Python 3 (used by the `verifyPackagedGeckoLogs` verification task).

### Commands

```bash
# Build debug APKs
./gradlew :app:assembleDebug

# Build R8-minified + ART Baseline Profile APKs (signed with debug keystore for local benchmarking)
./gradlew :app:assembleBenchmark

# Build release APKs
./gradlew :app:assembleRelease

# Run JVM unit tests
./gradlew :app:testDebugUnitTest

# Run Android Lint
./gradlew :app:lintDebug

# Verify packaged APKs emit zero stripped Gecko debug/verbose logs
./gradlew :app:verifyPackagedGeckoLogs
```

## License

Flowlynx is licensed under the [MIT License](LICENSE). Copyright (c) 2026 Jorge Almeida.
