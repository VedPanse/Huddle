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
- File-action stages, cancellation during preparation and safe explicit retry, without blocking drawing.

Emerald is the default Orbital identity. Profile setup and Edit your profile open a dedicated black page with the living planet, six colors, an optional local photo and a name field. Save updates the existing local identity; Cancel returns from editing without saving. The form scrolls on small screens and above the keyboard. Nearby profiles appear in a plain horizontal rail; selected invitations orbit the central planet until accepted.

During prototype testing, every fresh launch opens Huddle profile setup with saved values prefilled. This is controlled by `AppConfiguration.REPLAY_PROFILE_SETUP_ON_LAUNCH`; it does not erase saved work.

## Platform status

| Platform | UI and local canvas | Nearby transport | Media import/export |
| --- | --- | --- | --- |
| Android | Implemented | Google Nearby Connections | Implemented |
| macOS desktop | Implemented | Pinned Google Nearby Swift BLE helper | Implemented |
| Other JVM desktops | Shared implementation | Unsupported | JVM implementation |
| iOS | Shared UI and local canvas; physical archive reopening exercised | Pinned Google Nearby Swift BLE adapter; physical iPhone/Mac drawing exercised | Physical profile/photo import, annotation, Files save/cancel/retry/overwrite and PNG export exercised |
| JS / Wasm | Real Chromium offline reload, private drafts and Room v4 persistence exercised; accessibility/repaint acceptance remains open | Unsupported | Real profile/photo import and byte-identical online/offline PNG export exercised |

Physical iPhone-to-Mac discovery, explicit admission and iPhone drawing delivery have been exercised. After fixing a preview backlog, the user reported the Mac was less than one second behind in the requested offline-phone retest. This is a qualitative observation, not a measured latency guarantee. Full recovery/range acceptance checks and the Android-to-Mac hardware test remain open. Emulators and the iOS simulator cannot verify physical Bluetooth discovery; iOS simulator sharing reports unsupported.

## Run

Requirements: JDK 17 or newer, Android SDK, and Xcode command-line tools on macOS for the native nearby helper. Gradle provisions the required test and packaging JDKs. Set `sdk.dir` in the ignored `MobileApp/local.properties`. Cloud keys are unnecessary. Static browser distributions and the standalone web validation scripts also require Node.js 22 or newer on `PATH`.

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

On Windows or Linux, use JDK 21 for the desktop runtime and run `./gradlew :desktopApp:run` from `MobileApp/` (`gradlew.bat :desktopApp:run` in Windows Command Prompt). Kotlin still compiles against Java 17; FileKit's dependency bytecode requires Java 21 at runtime. The shared local editor, drafts and JVM media code are retained. Native nearby sharing is unsupported on these hosts. On Nearby, choose **Start a private canvas** without needing a peer or account. Package on the destination OS with `:desktopApp:createDistributable` after its local checks.

For the browser, choose one development target from `MobileApp/`:

```sh
./gradlew :webApp:wasmJsBrowserDevelopmentRun
./gradlew :webApp:jsBrowserDevelopmentRun
```

Each task starts a long-running local server; use the URL printed by Gradle. Use a modern browser with WebAssembly, workers, and OPFS support. No Android/iPhone nearby adapter is exposed to the browser. **Start a private canvas** opens the local editor; choose profile/media files already available locally, then save a PNG or request a file download. Browser download completion/cancellation is controlled by the browser.

For installable static output, use one target from `MobileApp/` with Node.js 22+ on `PATH`:

```sh
./gradlew :webApp:wasmJsBrowserDistribution
node webApp/scripts/serve.mjs webApp/build/dist/wasmJs/productionExecutable 8080
```

For JS, substitute `:webApp:jsBrowserDistribution` and `webApp/build/dist/js/productionExecutable`. The loopback-only server prints the local URL and supplies the required `Cross-Origin-Opener-Policy: same-origin` and `Cross-Origin-Embedder-Policy: credentialless` headers. Use equivalent headers on a production HTTPS host. Room's SQLite OPFS storage requires cross-origin isolation; `file://` is unsupported.

Production distributions automatically fingerprint and cache their complete static shell, including fonts, graphics/SQLite Wasm and database workers. Wait for **Huddle is ready offline** before disconnecting. An incomplete setup exposes Try again; evicted assets can be repaired while the source is reachable. Updates wait for old tabs to close, protecting open canvases. The cache excludes personal profiles, canvas documents, imported media and download destinations; local work stays in Room/OPFS. Browser install commands are supplied by the browser. Development builds do not register the worker. A new guest still needs a previously available installation or server. Nearby transport remains unsupported in the browser.

A radio-free, nonpersistent five-person visual fixture is available through the desktop `HUDDLE_NEARBY_DEMO=1` environment flag. Simulated invitations do not admit fake people to a real session.

For iPhone, open `MobileApp/iosApp/iosApp.xcodeproj` in Xcode, select the `iosApp` scheme and a physical iPhone, and run with your development team. Confirm your profile and allow Bluetooth. Both apps must remain in the foreground; no shared Wi-Fi, hotspot or internet is required. See [iPhone setup and the offline acceptance test](MobileApp/IOS_NEARBY.md).

## Try the core flow

1. On Android/Mac/iPhone, choose a profile, allow nearby permissions, and keep Bluetooth enabled. Install dependencies and make the test photo available locally before disconnecting external internet. Shared Wi-Fi/hotspot is unnecessary.
2. Select a discovered person, create a huddle, and accept on the recipient. Declining grants no canvas access. Use **Start a private canvas** to edit alone on any retained target.
3. Draw on two devices; pan only one; select/move a note; undo your own accepted change. Add a photo, annotate/crop it, and explicitly export PNG. Fetch a file card only through its **Save file** action.
4. From Canvas → Add, create Draw & Guess. At least two admitted people must choose Join before the host starts. Show both artist and guesser views; finish a round and view the result.
5. Leave normally to flush saved work. Scroll to Past huddles and reopen a saved result read-only, or edit a copy.

The observed physical media results are in [IOS_NEARBY.md](MobileApp/IOS_NEARBY.md); browser setup, test commands and remaining accessibility/repaint limits are in [BROWSER_OFFLINE.md](MobileApp/BROWSER_OFFLINE.md). Physical Android/three-device recovery and Windows/Linux host acceptance remain in [CONTEST_TODO.md](CONTEST_TODO.md).

## Architecture

`MobileApp/shared` contains pure canvas/game models and reducers, repositories, local Room storage, versioned transport DTOs, editor state and Compose UI. Android, macOS and iOS supply native nearby adapters; platform adapters provide image preparation and explicit import/export on Android, JVM, iOS and browser targets. Browser download handoff is a request; it cannot confirm a completed filesystem write. Screens expose state/event overloads for previews and headless tests; transport and persistence stay outside composables.

The host derives actor identity from admitted endpoints, validates object versions, deduplicates operations and publishes canonical changes. Five-second edit reservations and conditional per-person undo protect concurrent edits. Cursors and live previews are transient. Large snapshots and media use bounded paged transfers so drawing and control messages can run between pages.

Public profile exchange and activity admission are separate. Declining an invitation grants no canvas access. Private drafts are distinct from accepted archives. File cards require a deliberate **Save file** action; imported files are not executed. Current private game clues are excluded from saved-change replay.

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

These run real browser image/Blob/canvas operations for both backends. The separate [whole-application browser checks](MobileApp/BROWSER_OFFLINE.md) exercise real Room storage, server-stopped reload, media, PNG downloads, cache repair and worker updates. Physical picker results are documented separately from browser download requests.

The final core checks pass with 248 JVM tests and 140 Android host tests. A separate preview run recorded 36 Huddle screens/components. Both browser suites pass 144 tests, the new iOS destination guard passes six selected native tests, and ten offline-cache tests plus four real-browser application/worker runs pass. Actual iOS source metadata and the signed physical-iPhone app compile; the earlier parity milestone also passed nine selected image/export tests. Common tests overlap across targets. Fresh-source Android/Mac/browser distributions build, and the fresh Mac package launches and reopens saved work. Detailed evidence and the remaining physical/browser limits are in [CANVAS_QUALITY.md](MobileApp/CANVAS_QUALITY.md).

See [the canvas behavior and architecture](MobileApp/CANVAS.md) and [PROGRESS_FEATURES.md](PROGRESS_FEATURES.md) for implementation evidence and the remaining physical-device acceptance boundary.

## Contest delivery

See [the current checklist](CONTEST_TODO.md), [reproducible shared-source accounting](SHARED_CODE_REPORT.md), [the real-device demo script](CONTEST_DEMO.md), and [the 300-word essay](CONTEST_ESSAY.md). The essay uses the entrant's supplied UCSD and Kotlin background and November 20 project start date. The demo script still needs an actual recording; submission remains a manual entrant action.

## Attribution

Huddle began with the Kotlin Foundation KMP contest starter kit. Its MIT license is preserved in [LICENSE](LICENSE). Third-party dependencies retain their respective licenses. Orbital artwork and platform icon source assets live under `MobileApp/branding/`.

The canvas uses [Liquid 1.1.1](https://github.com/FletchMcKee/liquid), copyright 2025 Colin McKee, under the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0). Freeform and Procreate informed the workspace layout; the interface illustrations are original vectors and no Apple or Procreate artwork is bundled.

See [third-party notices and the remaining artwork provenance review](THIRD_PARTY_NOTICES.md) for bundled fonts, library/native notices and the recorded icon source. [Nearby portability](MobileApp/NEARBY_PORTABILITY.md) explains the Windows, Linux and browser implementation boundaries.
