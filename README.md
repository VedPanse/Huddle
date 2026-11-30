# Huddle

An offline creative space for people nearby, built with Kotlin and Compose Multiplatform.

Choose your name and living Orbital identity, discover nearby people, invite them, and make something together. The canvas uses direct native peer messages. It needs no account, cloud service, room code, internet connection, or common Wi-Fi network.

![Huddle canvas preview](MobileApp/branding/screens/canvas-desktop.png)

## The workspace

The Freeform-inspired workspace has a plain black board, a desktop huddles sidebar, compact insertion controls at the top, and a small drawing toolbar centered at the bottom. Controls use soft backdrop blur, a neutral dark tint and a faint border. There is no grid or optical refraction. Older Android versions retain the tinted fallback when backdrop blur is unavailable. Tap the active drawing tool to open its instrument, width and color settings. Canvas → Add exposes templates, widgets and games; Canvas → Export exposes PNG export on supported platforms.

- Independent pan and zoom, with shared world coordinates.
- Pen, highlighter, whole-stroke eraser, select, hand, undo and redo.
- Text, sticky notes, photos, rectangles, ellipses, lines, arrows and frames.
- Move, resize, rotate, group, duplicate and reorder objects.
- Nondestructive photo cropping, filters, brightness, contrast, saturation and warmth, with matching PNG export.
- Drawing, photo annotation and ideas-board templates.
- Live ink previews, edit reservations, presence, Jump and Follow.
- Votes, timers, dice, stickers and explicit-download file/PDF cards up to 32 MiB, with byte progress, cancellation and admitted reconnect resume.
- Draw & Guess with a Join/Watch lobby, private artist clues, timed turns, scoring and completed-round galleries.
- Connect Four with two explicit seats, validated turns, win/draw detection and rematches.
- Local private drafts, accepted-huddle archives, editable copies, bounded previews and replay of saved changes.
- Durable offline copies with explicit three-way merge review in the original continuing room.
- Consensual hosting transfer to an admitted person while both apps stay open.
- PNG export of the viewport, selection or whole canvas.
- File-action stages, cancellation during preparation and safe explicit retry, without blocking drawing.

Emerald is the default Orbital identity. Profile setup and Edit your profile open a dedicated black page with the living planet, six colors, an optional local photo and a name field. Save updates the existing local identity; Cancel returns from editing without saving. The form scrolls on small screens and above the keyboard. Nearby profiles appear in a plain horizontal rail; selected identities orbit the central planet while choosing a group.

Tapping a nearby person sends their invitation immediately. After accepting, they enter **Shared studio** and wait while you keep inviting people. **Create huddle** opens **Huddles together** for the inviter. Choose **New huddle** or tap a past board; accepted people automatically enter the canvas, and pending invitees join it if they accept later. History matches you and everyone selected, including pending invitees: a larger former group qualifies if it contains every current identity. Opening its board preserves the original archive and does not invite its former extra participants.

During prototype testing, every fresh launch opens Huddle profile setup with saved values prefilled. This is controlled by `AppConfiguration.REPLAY_PROFILE_SETUP_ON_LAUNCH`; it does not erase saved work.

## Platform status

Current application targets are Android, iOS and JVM desktop. The former JS/Wasm web application has been retired.

| Platform | UI and local canvas | Nearby transport | Media import/export |
| --- | --- | --- | --- |
| Android | Implemented | Google Nearby Connections | Implemented |
| macOS desktop | Implemented | Pinned Google Nearby Swift BLE helper | Implemented |
| Other JVM desktops | Shared implementation | Unsupported | JVM implementation |
| iOS | Shared UI and local canvas; physical archive reopening exercised | Pinned Google Nearby Swift BLE adapter; physical iPhone/Mac drawing exercised | Physical profile/photo import, annotation, Files save/cancel/retry/overwrite and PNG export exercised |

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

On Windows or Linux, use JDK 21 for the desktop runtime and run `./gradlew :desktopApp:run` from `MobileApp/` (`gradlew.bat :desktopApp:run` in Windows Command Prompt). Kotlin still compiles against Java 17; FileKit's dependency bytecode requires Java 21 at runtime. The shared local editor, drafts and JVM media code are retained. Native nearby sharing is unsupported on these hosts. On Nearby, choose **Start a private canvas** without needing a peer or account. Package on the destination OS with `:desktopApp:createDistributable` after its local checks.

A radio-free, nonpersistent five-person visual fixture is available through the desktop `HUDDLE_NEARBY_DEMO=1` environment flag. Simulated invitations do not admit fake people to a real session.

For iPhone, open `MobileApp/iosApp/iosApp.xcodeproj` in Xcode, select the `iosApp` scheme and a physical iPhone, and run with your development team. Confirm your profile and allow Bluetooth. Both apps must remain in the foreground; no shared Wi-Fi, hotspot or internet is required. See [iPhone setup and the offline acceptance test](MobileApp/IOS_NEARBY.md).

## Try the core flow

1. On Android/Mac/iPhone, choose a profile, allow nearby permissions, and keep Bluetooth enabled. Install dependencies and make the test photo available locally before disconnecting external internet. Shared Wi-Fi/hotspot is unnecessary.
2. Tap nearby people to invite them immediately. Accepting opens the guest waiting room while the inviter chooses **Create huddle**, then **New huddle** or a compatible past board. Everyone admitted enters that canvas automatically; later acceptances join the open board. Declining grants no canvas access. Use **Start a private canvas** to edit alone when no studio is active.
3. Draw on two devices; pan only one; select/move a note; undo your own accepted change. Add a photo, annotate/crop/filter it, and explicitly export PNG. Fetch a file card only through its **Save file** action; larger downloads show actual bytes and can resume after an admitted same-room reconnect while both apps stay open.
4. From Canvas → Add, create Draw & Guess or Connect Four. Draw & Guess needs two joined players before the host starts; Connect Four uses two explicit seats and host-validated turns.
5. Leave normally to flush saved work. Scroll to Past huddles and reopen a saved result read-only, or edit a copy.

People → **Pass hosting** deliberately transfers a running canvas to an admitted successor who accepts;
games and undo start fresh. Canvas → **Offline copies** keeps a private fork and offers explicit merge
review after rejoining the original continuing room. See [the exact recovery and resource limits](MobileApp/CANVAS.md).

The observed physical media results are in [IOS_NEARBY.md](MobileApp/IOS_NEARBY.md). Physical Android/three-device recovery and Windows/Linux host acceptance remain in [CONTEST_TODO.md](CONTEST_TODO.md).

## Architecture

`MobileApp/shared` contains pure canvas/game models and reducers, repositories, local Room storage, versioned transport DTOs, editor state and Compose UI. Android, macOS and iOS supply native nearby adapters; platform adapters provide image preparation and explicit import/export on Android, JVM and iOS. Screens expose state/event overloads for previews and headless tests; transport and persistence stay outside composables.

The host derives actor identity from admitted endpoints, validates object versions, deduplicates operations and publishes canonical changes. Five-second edit reservations and conditional per-person undo protect concurrent edits. Cursors and live previews are transient. Large snapshots and media use bounded paged transfers so drawing and control messages can run between pages.

Public profile exchange and activity admission are separate. Declining an invitation grants no canvas access. Private drafts are distinct from accepted archives. File cards require a deliberate **Save file** action; imported files are not executed. Current private game clues are excluded from saved-change replay.

The native protocol is versioned `HDL5`; update both applications together. Room version 5 adds durable offline-copy provenance; existing profiles, assets, saved canvases and legacy 4:3 drawing archives migrate without deleting data.

## Validation

From `MobileApp/`:

```sh
./gradlew spotlessApply
./gradlew spotlessCheck :shared:jvmTest :shared:testAndroidHostTest :androidApp:assembleDebug
./gradlew :desktopApp:createDistributable
./gradlew :shared:recordRoborazziAndroidHostTest
```

Additional source-quality audits run with `./scripts/run_detekt.sh` and `./scripts/run_qodana.sh` from `MobileApp/`. They retain local reports and fail when findings remain; they do not assign contest scores. See [the analyzer and manual-review workflow](MobileApp/CODING_CONVENTIONS.md#additional-analyzers-and-requested-manual-review). Requested code reviews run the automated gates first, then a manual source/diff review after they pass. An on-demand [quality audit workflow](.github/workflows/code_quality_audit.yml) retains CI artifacts without Qodana Cloud setup.

Spotless runs the official ktlint profile with naming, explicit imports and a 140-character limit; the only naming configuration exception is for annotated Compose functions. See [the conventions policy and responsibility boundaries](MobileApp/CODING_CONVENTIONS.md). It reports violations, not a numerical quality score. Tests cover host authority, concurrent edits, safe undo, game clue redaction, admission, transfer bounds, SHA-256 validation, real SQLite reopen/migration, drafts and headless UI flows. Preview PNGs are generated locally and are not committed as golden files. Targeted iOS image-codec checks can run with `./gradlew :shared:iosSimulatorArm64Test --tests '*IosCanvas*' --device <simulator-id>`. These exercise image processing, not Bluetooth.

Historical validation before web retirement recorded 248 JVM tests and 140 Android host tests, with 36 Huddle screen/component previews. Both browser suites passed 144 tests; the iOS destination guard passed six selected native tests; ten offline-cache tests and four real-browser application/worker runs passed. Actual iOS source metadata and the signed physical-iPhone app compiled; an earlier parity milestone passed nine selected image/export tests. Common tests overlap across targets. That milestone built Android/Mac/browser distributions, and its Mac package launched and reopened saved work. These are dated results, not fresh validation of later changes. Retired browser results impose no current acceptance requirement. Detailed evidence and remaining native limits are in [CANVAS_QUALITY.md](MobileApp/CANVAS_QUALITY.md).

See [the canvas behavior and architecture](MobileApp/CANVAS.md) and [PROGRESS_FEATURES.md](PROGRESS_FEATURES.md) for implementation evidence and the remaining physical-device acceptance boundary.

## Contest delivery

See [the current checklist](CONTEST_TODO.md), [reproducible shared-source accounting](SHARED_CODE_REPORT.md), [the real-device demo script](CONTEST_DEMO.md), and [the 300-word essay](CONTEST_ESSAY.md). The essay uses the entrant's supplied UCSD and Kotlin background and November 20 project start date. The demo script still needs an actual recording; submission remains a manual entrant action.

## Attribution

Huddle began with the Kotlin Foundation KMP contest starter kit. Its MIT license is preserved in [LICENSE](LICENSE). Third-party dependencies retain their respective licenses. Orbital artwork and platform icon source assets live under `MobileApp/branding/`.

The canvas uses [Liquid 1.1.1](https://github.com/FletchMcKee/liquid), copyright 2025 Colin McKee, under the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0). Freeform and Procreate informed the workspace layout; the interface illustrations are original vectors and no Apple or Procreate artwork is bundled.

See [third-party notices and the remaining artwork provenance review](THIRD_PARTY_NOTICES.md) for bundled fonts, library/native notices and the recorded icon source. [Nearby portability](MobileApp/NEARBY_PORTABILITY.md) explains the remaining desktop adapter boundaries.
