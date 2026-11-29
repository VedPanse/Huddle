# Huddle

An offline creative space for people nearby, built with Kotlin and Compose Multiplatform.

Choose your name and living Orbital identity, discover nearby people, invite them, and make something together. The canvas uses direct native peer messages. It needs no account, cloud service, room code, internet connection, or common Wi-Fi network.

![Huddle canvas preview](MobileApp/branding/screens/canvas-desktop.png)

## The workspace

The Freeform-inspired workspace has a plain black board, a desktop huddles sidebar, compact insertion controls at the top, and a small drawing toolbar centered at the bottom. Controls use soft backdrop blur, a neutral dark tint and a faint border. There is no grid or optical refraction. Older Android versions retain the tinted fallback when backdrop blur is unavailable. Tap the active drawing tool to open its instrument, width and color settings. Canvas → Add exposes templates, widgets and games; Canvas → Export exposes PNG export on supported platforms.

- Independent pan and zoom, with shared world coordinates.
- Pen, highlighter, whole-stroke eraser, select, hand, undo and redo.
- Text, sticky notes, photos, rectangles, ellipses, lines, arrows and frames.
- Move, resize, rotate, group, duplicate and reorder objects; nondestructive photo cropping.
- Drawing, photo annotation and ideas-board templates.
- Live ink previews, edit reservations, presence, Jump and Follow.
- Votes, timers, dice, stickers and explicit-download file/PDF cards.
- Draw & Guess with a Join/Watch lobby, private artist clues, timed turns, scoring and completed-round galleries.
- Local private drafts, accepted-huddle archives, editable copies, bounded previews and replay of saved changes.
- PNG export of the viewport, selection or whole canvas.

Emerald is the default Orbital identity. Six color choices and optional local profile photos are available through Edit your profile. Nearby profiles appear in a plain horizontal rail; selected invitations orbit the central planet until accepted.

During prototype testing, every fresh launch opens Huddle profile setup with saved values prefilled. This is controlled by `AppConfiguration.REPLAY_PROFILE_SETUP_ON_LAUNCH`; it does not erase saved work.

## Platform status

| Platform | UI and local canvas | Nearby transport | Media import/export |
| --- | --- | --- | --- |
| Android | Implemented | Google Nearby Connections | Implemented |
| macOS desktop | Implemented | Pinned Google Nearby Swift BLE helper | Implemented |
| Other JVM desktops | Shared implementation | Unsupported | JVM implementation |
| iOS | Shared UI and local canvas | Pinned Google Nearby Swift BLE adapter; physical iPhone/Mac drawing exercised | Local photo/profile codecs and PNG implemented; picker/save device acceptance pending |
| JS / Wasm | Shared local canvas and private drafts; browser acceptance tracked | Unsupported | Photo/profile preparation, PNG and explicit download requests implemented; browser acceptance tracked |

Physical iPhone-to-Mac discovery, explicit admission and iPhone drawing delivery have been exercised. After fixing a preview backlog, the user reported the Mac was less than one second behind in the requested offline-phone retest. This is a qualitative observation, not a measured latency guarantee. Full recovery/range acceptance checks and the Android-to-Mac hardware test remain open. Emulators and the iOS simulator cannot verify physical Bluetooth discovery; iOS simulator sharing reports unsupported.

## Run

Requirements: JDK 17 or newer, Android SDK, and Xcode command-line tools on macOS for the native nearby helper. Gradle provisions the required test and packaging JDKs. Set `sdk.dir` in the ignored `MobileApp/local.properties`. Cloud keys are unnecessary.

From `MobileApp/`:

```sh
./gradlew :desktopApp:run
./gradlew :androidApp:assembleDebug
```

Open `MobileApp` in Android Studio to run the Android app on a physical device. Accept the system nearby-device permission and enable Bluetooth. For macOS permission attribution, prefer the packaged app:

```sh
./gradlew :desktopApp:createDistributable
open desktopApp/build/compose/binaries/main/app/Huddle.app
```

On Windows or Linux, use JDK 17 or newer and run `./gradlew :desktopApp:run` from `MobileApp/` (`gradlew.bat :desktopApp:run` in Windows Command Prompt). The shared local editor, drafts and JVM media code are retained. Native nearby sharing is unsupported on these hosts; their runtime/package acceptance remains unchecked. On Nearby, choose **Start a private canvas** without needing a peer or account. Package on the destination OS with `:desktopApp:createDistributable` after its local checks.

For the browser, choose one development target from `MobileApp/`:

```sh
./gradlew :webApp:wasmJsBrowserDevelopmentRun
./gradlew :webApp:jsBrowserDevelopmentRun
```

Each task starts a long-running local server; use the URL printed by Gradle. Use a modern browser with WebAssembly, workers, and OPFS support. No Android/iPhone nearby adapter is exposed to the browser. **Start a private canvas** opens the local editor; choose profile/media files already available locally, then save a PNG or request a file download. Browser download completion/cancellation is controlled by the browser.

For static output use `:webApp:wasmJsBrowserDistribution` or `:webApp:jsBrowserDistribution`. The output is under `webApp/build/dist/` for the selected target. Serve over HTTPS or localhost with `Cross-Origin-Opener-Policy: same-origin` and `Cross-Origin-Embedder-Policy: credentialless`; the development server already sets them. Room's SQLite OPFS storage requires cross-origin isolation. Serving a file directly with `file://` is not supported. Offline cache/install support is still an open task: compilation or an already-open local editor does not prove offline browser reload. A new guest cannot load the app without a previously available installation/server.

A radio-free, nonpersistent five-person visual fixture is available through the desktop `HUDDLE_NEARBY_DEMO=1` environment flag. Simulated invitations do not admit fake people to a real session.

For iPhone, open `MobileApp/iosApp/iosApp.xcodeproj` in Xcode, select the `iosApp` scheme and a physical iPhone, and run with your development team. Confirm your profile and allow Bluetooth. Both apps must remain in the foreground; no shared Wi-Fi, hotspot or internet is required. See [iPhone setup and the offline acceptance test](MobileApp/IOS_NEARBY.md).

## Try the core flow

1. On Android/Mac/iPhone, choose a profile, allow nearby permissions, and keep Bluetooth enabled. Install dependencies and make the test photo available locally before disconnecting external internet. Shared Wi-Fi/hotspot is unnecessary.
2. Select a discovered person, create a huddle, and accept on the recipient. Declining grants no canvas access. Use **Start a private canvas** to edit alone on any retained target.
3. Draw on two devices; pan only one; select/move a note; undo your own accepted change. Add a photo, annotate/crop it, and explicitly export PNG. Download a file card only through its Download action.
4. From Canvas → Add, create Draw & Guess. At least two admitted people must choose Join before the host starts. Show both artist and guesser views; finish a round and view the result.
5. Leave normally to flush saved work. Scroll to Past huddles and reopen a saved result read-only, or edit a copy.

Actual multi-device media/recovery acceptance, browser persistence/offline reload and Windows/Linux host verification are tracked in [CONTEST_TODO.md](CONTEST_TODO.md). A private browser canvas does not establish browser nearby support.

## Architecture

`MobileApp/shared` contains pure canvas/game models and reducers, repositories, local Room storage, versioned transport DTOs, editor state and Compose UI. Android, macOS and iOS supply native nearby adapters; platform adapters provide image preparation and explicit import/export on Android, JVM, iOS and browser targets. Browser download handoff is a request; it cannot confirm a completed filesystem write. Screens expose state/event overloads for previews and headless tests; transport and persistence stay outside composables.

The host derives actor identity from admitted endpoints, validates object versions, deduplicates operations and publishes canonical changes. Five-second edit reservations and conditional per-person undo protect concurrent edits. Cursors and live previews are transient. Large snapshots and media use bounded paged transfers so drawing and control messages can run between pages.

Public profile exchange and activity admission are separate. Declining an invitation grants no canvas access. Private drafts are distinct from accepted archives. File cards require a Download action; imported files are not executed. Current private game clues are excluded from saved-change replay.

The native protocol is versioned `HDL3`; update both applications together. Existing profiles and legacy 4:3 drawing archives migrate without deleting data.

## Validation

From `MobileApp/`:

```sh
./gradlew spotlessApply spotlessCheck
./gradlew :shared:jvmTest :shared:testAndroidHostTest
./gradlew :androidApp:assembleDebug
./gradlew :shared:compileKotlinWasmJs :shared:compileKotlinJs
./gradlew :shared:recordRoborazziAndroidHostTest
```

Spotless runs the official ktlint profile with naming, explicit imports and a 140-character limit; the only naming configuration exception is for annotated Compose functions. See [the conventions policy and responsibility boundaries](MobileApp/CODING_CONVENTIONS.md). It reports violations, not a numerical quality score. Tests cover host authority, concurrent edits, safe undo, game clue redaction, admission, transfer bounds, SHA-256 validation, real SQLite reopen/migration, drafts and headless UI flows. Preview PNGs are generated locally and are not committed as golden files. Targeted iOS image-codec checks can run with `./gradlew :shared:iosSimulatorArm64Test --tests '*IosCanvas*' --device <simulator-id>`. These exercise image processing, not Bluetooth.

Browser media tests are opt-in and require Chrome/Chromium:

```sh
CHROME_BIN='/path/to/chrome' ./gradlew -Phuddle.webTests=true :shared:jsBrowserTest --tests '*BrowserCanvasMediaTest*' :shared:wasmJsBrowserTest --tests '*BrowserCanvasMediaTest*'
```

These run real browser image/Blob/canvas operations for both backends. Whole-app browser persistence/offline reload and native-device file-picker acceptance remain separate checks.

The latest conventions checks passed with 231 JVM tests, 160 Android host executions (including 32 Huddle previews) and 133 tests on each browser backend, with no failures or skips. All 32 current previews match the earlier renders byte for byte. Actual iOS source metadata compiles; nine selected iOS codec/export tests passed in the earlier parity milestone. Common tests overlap across suites. The starter cleanup reduced the debug APK by 37%. Detailed evidence is in [CANVAS_QUALITY.md](MobileApp/CANVAS_QUALITY.md).

See [the canvas behavior and architecture](MobileApp/CANVAS.md) and [PROGRESS_FEATURES.md](PROGRESS_FEATURES.md) for implementation evidence and the remaining physical-device acceptance boundary.

## Contest delivery

See [the current checklist](CONTEST_TODO.md), [reproducible shared-source accounting](SHARED_CODE_REPORT.md), [the real-device demo script](CONTEST_DEMO.md), and [the essay working draft](CONTEST_ESSAY_DRAFT.md). The essay still needs the entrant's confirmed background and a final 300-word edit; the script is not a recording or acceptance result.

## Attribution

Huddle began with the Kotlin Foundation KMP contest starter kit. Its MIT license is preserved in [LICENSE](LICENSE). Third-party dependencies retain their respective licenses. Orbital artwork and platform icon source assets live under `MobileApp/branding/`.

The canvas uses [Liquid 1.1.1](https://github.com/FletchMcKee/liquid), copyright 2025 Colin McKee, under the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0). Freeform and Procreate informed the workspace layout; the interface illustrations are original vectors and no Apple or Procreate artwork is bundled.
