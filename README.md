<p align="center">
  <img src="app/src/main/res/drawable-nodpi/ic_launcher_default_foreground.png" alt="Flowlynx logo" width="120" />
</p>

<h1 align="center">Flowlynx</h1>

<p align="center">
  A fast, privacy-focused Android web browser built with Mozilla GeckoView, Kotlin, and Jetpack Compose (Material 3). Designed for phones, foldables, tablets, and Android laptops with external keyboards and mice.
</p>

---

## Features

### Adaptive Navigation Across Form Factors
- **Phones (`< 600dp`)**: Floating bottom address pill that auto-morphs into a draggable magnetic bubble while scrolling, paired with a full-screen Card View tab switcher.
- **Tablets, Foldables, and Laptops (`>= 600dp`)**: Switch in Settings between **Card View** (floating left/right vertical rail) and a docked, resizable **Zen Sidebar** with shared pins, drag-to-resize width, and drag-to-collapse back into the floating pill.

### Multi-Pane Split Screen
- **Portrait Tablets (`>= 600dp`, portrait)**: Horizontal top/bottom split capped at **2 live tabs**, giving both pages full portrait width with a vertical drag divider and top/bottom swap controls.
- **Landscape Tablets, Foldables, and Tri-Folds**: Side-by-side **2-pane** (`600-959dp`) and **3-pane** (`>= 960dp`) live split screen.
- **Zero-Reflow Ghost-Guide Dividers**: Drag dividers with a translucent guide overlay that commits layout changes on release, double-tap to reset to equal halves/thirds, or drag past the minimum pane floor to dismiss a pane back to background tabs.
- **Graceful Rotation Handling**: Rotating a 3-pane landscape split to portrait steps down to 2 top/bottom panes while keeping the focused tab visible, and restores pane 3 automatically when rotated back to landscape.

### Workspaces and Privacy
- **Named Workspaces**: Organize tabs into separate workspaces with custom themes, icons, workspace ordering, and cross-workspace Shared Pins.
- **Private Workspaces**: RAM-only obsidian sessions isolated from standard workspaces, protected with Android `FLAG_SECURE` to prevent screenshots and recents leakage.
- **Workspace-Scoped Permissions**: Manage camera, microphone, location, and notification permissions per origin inside each workspace.
- **External Link Routing**: Route incoming `http`/`https` links to the active workspace, a dedicated Inbox workspace, or an interactive picker.

### Desktop-Ready Input and Context Menus
- **Unified Context Menus**: Triggered by mouse right-click or touch long-press on web links, images, media, and Zen Sidebar tab rows. Renders as an anchored popover beside the pointer on wide screens (`>= 600dp`) and a thumb-friendly bottom card on compact phones.
- **Hardware Keyboard Support**: Full desktop shortcut map supporting both `Ctrl` and `Meta` (`Cmd`) modifiers.

### Extensions, Media, and Personalization
- **WebExtensions (`.xpi`)**: Install extensions directly from Mozilla Add-ons (AMO), direct HTTPS `.xpi` links, or local files with explicit consent prompts and extension popup support.
- **Fullscreen Media Immersion**: Edge-to-edge HTML5 fullscreen video playback that keeps browser chrome and pills suppressed across portrait/landscape rotation.
- **Selectable Adaptive App Icons**: Choose from 6 icon designs (`Default`, `Crimson`, `Emerald`, `Violet`, `Amber`, `Classic`) in **Settings -> Appearance -> App icon**, with `Auto` (adapts to system dark mode), explicit `Dark` OLED glass, and Material You monochrome theming.

### Performance and Engine Hygiene
- **Fast Cold Start**: Built with a zero-Compose Frame-0 launch path, vendored Material Rounded icon vectors, R8 minification, an install-time ART Baseline Profile, Gecko child-process startup guards, and parallelized Room + DataStore recovery.
- **Bounded Session Pool**: Configurable active `GeckoSession` pool ceiling with split-pane pinning so visible panes are never evicted.
- **Verified Clean Packaging**: Custom ASM bytecode instrumentation (`buildSrc`) strips verbose/debug Gecko dependency logs at build time, enforced by the `verifyPackagedGeckoLogs` Gradle verification task.

---

## Keyboard Shortcuts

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

---

## Tech Stack

- **Language**: Kotlin `2.5.0` (target JVM bytecode Java 17, Gradle daemon Java 21)
- **Browser Engine**: Mozilla GeckoView `162` (via Mozilla Maven repository)
- **UI**: Jetpack Compose (BOM `2026.12.00`), Material 3, Jetpack WindowManager `1.5.1`
- **Persistence**: Room `2.8.5` (with KSP), AndroidX DataStore Preferences `1.3.0`
- **Android SDK**: `minSdk 30` (Android 11), `targetSdk 36`, `compileSdk 37`
- **ABI Splits**: `arm64-v8a`, `armeabi-v7a`, `x86_64`

---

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

---

## Building and Testing

### Prerequisites
- Android SDK installed with `ANDROID_HOME` exported in your environment or `sdk.dir` configured in `local.properties`.
- Java 21 runtime for the Gradle daemon (automatically provisioned if Foojay toolchain resolution is enabled).
- Python 3 (required for the `verifyPackagedGeckoLogs` check task).

### Common Commands

Build debug APKs:
```bash
./gradlew :app:assembleDebug
```

Build R8-minified + ART Baseline Profile APKs (signed with debug keystore for local device testing and startup benchmarking):
```bash
./gradlew :app:assembleBenchmark
```

Build release APKs:
```bash
./gradlew :app:assembleRelease
```

Run JVM unit tests:
```bash
./gradlew :app:testDebugUnitTest
```

Run Android Lint:
```bash
./gradlew :app:lintDebug
```

Verify packaged APKs contain zero stripped Gecko debug/verbose log calls:
```bash
./gradlew :app:verifyPackagedGeckoLogs
```

Install the `arm64-v8a` benchmark build onto a connected Android device:
```bash
adb install -r app/build/outputs/apk/benchmark/app-arm64-v8a-benchmark.apk
```

---

## License

Flowlynx is licensed under the [MIT License](LICENSE). Copyright (c) 2026 Jorge Almeida.
