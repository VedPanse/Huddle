# Huddle

An offline creative space for people nearby, built with Kotlin and Compose Multiplatform.

Choose your name and living Orbital identity, discover nearby people, invite them, and make something together. The canvas uses direct native peer messages. It needs no account, cloud service, room code, internet connection, or common Wi-Fi network.

![Huddle canvas preview](MobileApp/branding/screens/canvas-desktop.png)

## The workspace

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
| iOS | Shared UI and local canvas | Pinned Google Nearby Swift BLE adapter; physical test pending | Not implemented |
| JS / Wasm | Source targets retained | Unsupported | Not implemented |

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

A radio-free, nonpersistent five-person visual fixture is available through the desktop `HUDDLE_NEARBY_DEMO=1` environment flag. Simulated invitations do not admit fake people to a real session.

For iPhone, open `MobileApp/iosApp/iosApp.xcodeproj` in Xcode, select the `iosApp` scheme and a physical iPhone, and run with your development team. Confirm your profile and allow Bluetooth. Both apps must remain in the foreground; no shared Wi-Fi, hotspot or internet is required. See [iPhone setup and the offline acceptance test](MobileApp/IOS_NEARBY.md).

## Architecture

`MobileApp/shared` contains pure canvas/game models and reducers, repositories, local Room storage, versioned transport DTOs, editor state and Compose UI. Android, macOS and iOS supply native nearby adapters; media import/export remains Android and desktop only. Screens expose state/event overloads for previews and headless tests; transport and persistence stay outside composables.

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

Spotless runs ktlint with the repository's Compose conventions. It reports violations, not a numerical quality score. Tests cover host authority, concurrent edits, safe undo, game clue redaction, admission, transfer bounds, SHA-256 validation, real SQLite reopen/migration, drafts and headless UI flows. Preview PNGs are generated locally and are not committed as golden files.

Final local checks pass with 201 JVM tests and 133 Android host executions (including 26 Huddle previews), with no failures or skips. The starter cleanup reduced the debug APK by 37%. Detailed evidence is in [CANVAS_QUALITY.md](MobileApp/CANVAS_QUALITY.md).

See [the canvas behavior and architecture](MobileApp/CANVAS.md) and [PROGRESS_FEATURES.md](PROGRESS_FEATURES.md) for implementation evidence and the remaining physical-device acceptance boundary.

## Attribution

Huddle began with the Kotlin Foundation KMP contest starter kit. Its MIT license is preserved in [LICENSE](LICENSE). Third-party dependencies retain their respective licenses. Orbital artwork and platform icon source assets live under `MobileApp/branding/`.
