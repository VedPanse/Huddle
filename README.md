<div align="center">
  <img src="MobileApp/branding/icons/huddle-macos.png" width="112" alt="Huddle app icon: a cream cursive h with coral and mint strokes">
  <h1>Huddle</h1>
  <p><strong>One shared canvas. Bluetooth only. No Wi-Fi needed.</strong></p>

  <a href="https://github.com/VedPanse/Huddle/actions/workflows/pr_checks.yml"><img src="https://github.com/VedPanse/Huddle/actions/workflows/pr_checks.yml/badge.svg" alt="Huddle checks on GitHub"></a>
  <a href="MobileApp/gradle/libs.versions.toml"><img src="https://img.shields.io/badge/Kotlin-2.4.10-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.4.10"></a>
  <a href="MobileApp/gradle/libs.versions.toml"><img src="https://img.shields.io/badge/Compose_Multiplatform-1.11.1-4285F4?logo=jetpackcompose&logoColor=white" alt="Compose Multiplatform 1.11.1"></a>
  <a href="#platform-support"><img src="https://img.shields.io/badge/Platforms-Android_%7C_iOS_%7C_Desktop-222222" alt="Android, iOS and JVM desktop"></a>
  <a href="#contest-materials"><img src="https://img.shields.io/badge/KotlinConf_2027-Student_contest-6844AE" alt="KotlinConf 2027 student contest materials"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-A9F4C5" alt="MIT license"></a>
</div>

Huddle is a cross-platform collaborative whiteboard that works with Wi-Fi and mobile data turned off. Think of choosing someone nearby in AirDrop. In Huddle, tap their profile to invite them to a canvas you can both edit. Sketch on a tablet and a friend can add a note from their phone.

Bluetooth, the wireless technology you know from AirPods, carries the whole session, including discovery, invitations, pen strokes, photos, files and game moves. You can play Draw & Guess with the person in the next seat on a flight. All you need is Huddle installed on both devices and Bluetooth turned on.

Built with **Kotlin Multiplatform** and **Compose Multiplatform** for Android, iPhone, iPad, macOS, Windows and Linux. See [platform support](#platform-support) for Bluetooth hardware requirements and device testing.

[Watch the demos](#watch-huddle) · [Build and run](#build-and-run) · [Try a huddle](#try-a-huddle) · [Screenshots](#screenshots) · [Shared code](#how-it-is-built) · [Contest materials](#contest-materials)

## Watch Huddle

[![Huddle launch film featuring a paper airplane sketched on the offline canvas](MobileApp/branding/videos/huddle-bluetooth-film.jpg)](https://cdn.jsdelivr.net/gh/VedPanse/Huddle@bfef2e103477df67a4fb215f920439842334df22/MobileApp/branding/videos/huddle-bluetooth-film.mp4)

**[Watch the launch film · 0:30](https://cdn.jsdelivr.net/gh/VedPanse/Huddle@bfef2e103477df67a4fb215f920439842334df22/MobileApp/branding/videos/huddle-bluetooth-film.mp4)**

How do you share a sketchbook with the person in the next seat when neither of you has Wi-Fi?

[![Mac, iPad and iPhone displaying the same annotated drawing in a live Huddle session](MobileApp/branding/videos/huddle-live-demo.jpg)](https://cdn.jsdelivr.net/gh/VedPanse/Huddle@bfef2e103477df67a4fb215f920439842334df22/MobileApp/branding/videos/huddle-live-demo.mp4)

**[Watch the three-device walkthrough · 1:07](https://cdn.jsdelivr.net/gh/VedPanse/Huddle@bfef2e103477df67a4fb215f920439842334df22/MobileApp/branding/videos/huddle-live-demo.mp4)**

Follow a real session from nearby discovery and invitations through drawing, changing pen width, rotating a shape and pinning a file. The Mac, iPad and iPhone are shown side by side at 2.5× speed, with English narration and matching on-screen captions.

## Start here

| What you have | What to try |
| --- | --- |
| **Two physical devices (recommended)** | Follow the [setup instructions](#build-and-run), then [start a huddle together](#try-a-huddle). Try a Mac with an iPhone or iPad, or a Mac with an Android phone. |
| **One device** | Follow the [setup instructions](#build-and-run), choose **Start a private canvas**, add a note and a photo, then export a PNG. Leave and reopen the draft from **Past huddles**. |
| **Reviewing the code** | Start with the [shared-code map](#how-it-is-built), then the [validation records](#validation). |

## Screenshots


<table>
  <tr>
    <th>Nearby people</th>
    <th>Your canvas</th>
    <th>Draw &amp; Guess</th>
  </tr>
  <tr>
    <td align="center"><img src="MobileApp/branding/screens/nearby-phone.png" width="250" alt="Nearby screen with Orbital identities and the private-canvas action"></td>
    <td align="center"><img src="MobileApp/branding/screens/canvas-phone.png" width="250" alt="Phone canvas with notes, ink, shapes and drawing controls"></td>
    <td align="center"><img src="MobileApp/branding/screens/canvas-game.png" width="250" alt="Artist view in Draw and Guess with a private clue and drawing board"></td>
  </tr>
</table>

<table>
  <tr>
    <th>Photo adjustments</th>
    <th>Connect Four</th>
  </tr>
  <tr>
    <td><img src="MobileApp/branding/screens/canvas-photo.png" width="480" alt="Photo inspector with filters, brightness, contrast, saturation and warmth"></td>
    <td><img src="MobileApp/branding/screens/canvas-connect-four.png" width="480" alt="Connect Four board with two players and host-validated turns"></td>
  </tr>
</table>

These are Compose UI previews rendered with sample content. [Preview sources, dimensions and hashes](MobileApp/branding/screens/README.md).

## What you can do

| Feature | Details |
| --- | --- |
| **Profiles and invitations** | Pick a name, optional local photo and one of six animated Orbital colors. Find nearby people on supported devices. They must accept an invitation before they get canvas access. |
| **Drawing and objects** | Pen, highlighter, whole-stroke eraser, Select and Hand. Add text, notes, photos, shapes, arrows and frames. Move, resize, rotate, duplicate, group and reorder objects. |
| **Independent views and undo** | Pan and zoom without moving anyone else's view. Jump to a person or Follow their camera until you navigate yourself. Undo applies to your accepted changes and protects later edits by others. |
| **Photo editing** | Annotate, crop and rotate while keeping the prepared source image. Filters, brightness, contrast, saturation and warmth are saved with the document and included in PNG export. |
| **Templates and widgets** | Drawing, annotation and ideas-board templates; stickers, votes, timers and dice. Templates create ordinary editable objects. |
| **Messages** | Open **People → Messages** on a shared canvas to send text to people in the huddle. The latest 64 messages are kept in memory. Archives and PNG exports contain only the canvas. |
| **Games** | Draw & Guess has Join/Watch choices, private artist clues, timed turns, scoring and round results. Connect Four has two seats, validated turns, wins, draws and rematches. |
| **Files** | PDF and file cards up to 32 MiB. Recipients choose **Save file**. Downloads show byte progress, support cancellation and check SHA-256 before completion. |
| **Saved work** | Editable private drafts, read-only archives of accepted huddles, bounded previews and saved-change replay. Export the viewport, selection or whole canvas as PNG. |
| **Past groups** | Choose a past board when creating a huddle. It opens in a fresh session with new admission; the original archive stays saved. |
| **Recovery and offline copies** | Hosting transfer with approval, recovery by a fixed majority, saved partial downloads and explicit review when merging an offline copy. Physical acceptance for these flows is still pending. |

A canvas supports up to eight admitted participants. [CANVAS.md](MobileApp/CANVAS.md) describes the rules and resource limits in detail.

## Platform support

| Platform | Local editor, storage and media | Nearby sharing |
| --- | --- | --- |
| **Android** | Implemented; Android 7.0 / API 24 or newer | Google Play services Nearby Connections. Requires physical Bluetooth hardware and permissions. |
| **iPhone / iPad** | Implemented; iOS 18 or newer | Pinned Google Nearby Swift BLE adapter on physical devices. |
| **macOS** | Implemented; JVM desktop app | Pinned Google Nearby Swift BLE helper bundled with the app. |
| **Windows / Linux** | Shared JVM editor, storage and media implementation | WinRT / BlueZ BLE helper implemented. Physical cross-platform sessions still need validation. |
| **iOS simulator** | Shared UI and local editor on the retained Apple silicon simulator target | **Unsupported.** Use a physical device for Bluetooth testing. |

The web app and JS/Wasm targets were removed. Windows/Linux do not use LAN discovery as a fallback. Remaining adapter work is documented in [NEARBY_PORTABILITY.md](MobileApp/NEARBY_PORTABILITY.md).

### Current status and limits

In the December 3 three-device recording, the Mac, iPad and iPhone reached the same finished board. Some edits took longer to appear on the iPhone. Sustained drawing latency, recovery and physical Windows/Linux Bluetooth sessions remain under test.

You can try the local editor without another device. For shared sessions, install the same revision on every device and keep the apps in the foreground. Bluetooth range, speed, permissions, discovery and recovery timing need physical testing; automated tests do not measure them.

Current results and remaining checks are in [CONTEST_TODO.md](CONTEST_TODO.md), [IOS_NEARBY.md](MobileApp/IOS_NEARBY.md), [CONTEST_ACCEPTANCE.md](CONTEST_ACCEPTANCE.md) and [PROGRESS_FEATURES.md](PROGRESS_FEATURES.md). Use the latest dated observation if it is newer than this README.

## Build and run

### 1. Get the source and tools

```sh
git clone https://github.com/VedPanse/Huddle.git
cd Huddle/MobileApp
```

**Run every Gradle command below from `MobileApp/`.** Use the wrapper included in the repository. On Windows Command Prompt, replace `./gradlew` with `gradlew.bat`.

| Tool | What you need it for |
| --- | --- |
| **JDK 21** | Development, tests and desktop run/package commands. Kotlin/Java source targets Java 17; tests and FileKit's desktop runtime need Java 21. |
| **Android SDK** | This checkout needs an SDK path even for desktop development. Install **SDK Platform 37** and platform tools through Android Studio. |
| **Android Studio** | Running and debugging Android. The Kotlin Multiplatform plugin helps with shared and platform code. |
| **Full Xcode, command-line tools, Swift and Python 3** | iOS and the macOS nearby helper. The helper requires Swift tools 5.7 or newer; use a compatible full Xcode installation. |
| **Physical devices with Bluetooth** | Test nearby sharing on Android, iOS, macOS, Windows or Linux. Windows and Linux need BLE central and peripheral support. The iOS simulator supports the local editor. |

Set `JAVA_HOME` to JDK 21 and check `java -version`. Gradle compiles source against Java 17 and uses Foojay to resolve the required test toolchains. Keep the pinned Kotlin, Compose, AGP and Gradle versions.

If you do not already have `local.properties`, copy the template:

```sh
cp local.properties.example local.properties
```

Set the SDK path for your machine:

```properties
sdk.dir=/absolute/path/to/Android/sdk
```

Typical paths are `/Users/you/Library/Android/sdk` on macOS and `C:/Users/you/AppData/Local/Android/Sdk` on Windows. Forward slashes work in Windows paths. You can also set `ANDROID_HOME`. Keep `local.properties` ignored and preserve it if it already exists.

On macOS/Linux, or Git Bash on Windows, check the environment:

```sh
./scripts/check_env.sh --phase getting-started
```

There are no API keys, Firebase files, billing accounts or servers to configure. The first build needs internet to download dependencies and toolchains. Install the apps and make test media available locally before testing offline.

### 2. Android

Build the debug APK:

```sh
./gradlew :androidApp:assembleDebug
```

Output: `androidApp/build/outputs/apk/debug/androidApp-debug.apk`.

To run it on a device:

1. Open `MobileApp/` in Android Studio and let Gradle sync.
2. Connect a physical Android device with Google Play services. Enable USB debugging and accept the computer-trust prompt.
3. Select the `androidApp` run configuration and your device, then choose Run.
4. Save a local profile on first use. Turn Bluetooth on and follow the permission prompts.

An emulator can run the private editor, but it does not prove Bluetooth interoperability. Depending on the Android version, permission prompts may mention Bluetooth/nearby devices, nearby Wi-Fi devices or location. A shared Wi-Fi network is still not required.

### 3. iPhone / iPad

On macOS, open the Xcode project:

```sh
open iosApp/iosApp.xcodeproj
```

1. Select the **`iosApp`** scheme.
2. Under the app target's **Signing & Capabilities**, select your own Development Team and let Xcode manage provisioning.
3. Connect an iPhone or iPad running **iOS 18 or newer**. Unlock it, trust the Mac and enable Developer Mode if requested.
4. Select the device as the destination and choose Run.
5. Save a profile on first use, follow the Bluetooth permission prompt and keep the app in the foreground.

The Xcode scheme prepares the pinned Nearby SDK overlay, and the build phase builds the shared Kotlin framework. No separate framework build or copy is needed. The app is called Huddle; its Xcode build product still has the starter name `Koko.app`.

The retained simulator target is `iosSimulatorArm64` for Apple silicon. It supports the local editor and reports nearby sharing as unsupported. When updating an existing installation, keep the `com.kotlinfoundation.koko` bundle identifier and its app data. See [IOS_NEARBY.md](MobileApp/IOS_NEARBY.md) for permission recovery and device-test results.

### 4. macOS desktop

Use JDK 21 and full Xcode with its command-line tools selected. Check the Apple tools with `xcode-select --print-path` and `xcrun swift --version`.

For nearby testing, build and open the app bundle:

```sh
./gradlew :desktopApp:createDistributable
open desktopApp/build/compose/binaries/main/app/Huddle.app
```

Packaging builds and bundles the Swift BLE helper and its Bluetooth purpose string. Save a profile if needed and allow Bluetooth through the app/OS prompts. The helper is built for the current Mac architecture; the bundle is not universal.

For development, you can run:

```sh
./gradlew :desktopApp:run
```

The Gradle task stays running while the window is open. Start it once. Use the packaged app when testing Bluetooth permissions so access is attributed to the app consistently.

<details>
<summary>Optional Mac development signing</summary>

The helper uses ad-hoc signing by default. If you have a suitable certificate in your Keychain, set the `HUDDLE_MAC_SIGNING_IDENTITY` environment variable or `huddle.macSigningIdentity` in ignored `local.properties` before packaging. The existing script signs the helper and parent app.

Using the same certificate can help keep Bluetooth permission identity across rebuilds. Physical permission-retention checks are still pending. This process does not notarize or upload the app. See [the macOS helper guide](MobileApp/nearby-macos/README.md).

</details>

### 5. Windows / Linux desktop

Use JDK 21, Maven and Python 3.12 with pip and venv. Set `JAVA_HOME` and the Android SDK path as above. On Linux, enable the BlueZ system Bluetooth service and run on a graphical desktop with EGL. The [desktop helper guide](MobileApp/nearby-gatt/README.md) lists the build dependencies for minimal Linux installs.

Windows Command Prompt:

```bat
gradlew.bat :desktopApp:run
```

Linux:

```sh
./gradlew :desktopApp:run
```

Choose **Start a private canvas** for local editing. For nearby sharing, enable Bluetooth and use an adapter with BLE central and peripheral support. The build packages the nearby helper and its runtimes on the destination OS. Physical Windows/Linux sessions are still under test.

Run `:desktopApp:createDistributable` with the appropriate wrapper to create an app image on the destination OS. On Debian or Ubuntu, `./gradlew :desktopApp:packageDeb` builds an installer under `desktopApp/build/compose/binaries/main/deb/`. The executable paths are:

- Windows: `desktopApp/build/compose/binaries/main/app/Huddle/Huddle.exe`
- Linux: `desktopApp/build/compose/binaries/main/app/Huddle/bin/Huddle`

On Ubuntu 24.04 ARM64, two production app instances exchanged drawings with IP networking disabled and exported the shared canvas through the native file chooser. The test used virtual Bluetooth controllers. Physical pairings and Windows acceptance are tracked in [CONTEST_TODO.md](CONTEST_TODO.md).

## Try a huddle

Install the same version of Huddle on two physical devices and put them next to each other. The [demo](#watch-huddle) shows a Mac, iPad and iPhone together. Two devices are enough to draw on the same board without internet or shared Wi-Fi.

### Invite people and choose a board

1. Turn Bluetooth on and open Huddle on both devices. Allow nearby permissions when prompted and keep both apps in the foreground. Wi-Fi can stay on. Huddle uses Bluetooth for nearby sharing even when both devices are on the same Wi-Fi network.
2. Choose distinct names and Orbital colors. Public profiles appear in the nearby rail; optional profile photos can arrive separately.
3. Tap a person to invite them. Declining gives them no canvas access. Accepting opens **Waiting room**, where they wait while you choose the group and board.
4. As inviter, choose **Create huddle** to open **Huddles together**. Select **New huddle** or a compatible past board. Accepted guests enter the canvas automatically. Pending invitees enter after accepting.

A compatible past board includes you and the selected people. It can come from a larger former group without inviting everyone from that group. The old archive stays saved; the new session requires fresh admission.

### Draw and organize

The bottom tray holds the pencil, pen, fountain pen, highlighter, brush, ruler, region selector and eraser. Double-tap the eraser to choose its mode. The tray’s More menu includes Hand, Select and stroke settings. Top controls add notes, shapes, text and photos. **Canvas → Add** contains templates, widgets and games. Narrow phones put additional actions in the Canvas menu.

To check collaboration, draw on both devices and move a note. Pan one device; the other view should stay where it was. Undo your own accepted change. If someone else's later edit makes that undo unsafe, Huddle leaves their work in place. Open **People** to Jump to another person's view or Follow their camera. Navigating or drawing yourself ends Follow.

### Annotate a photo or share a file

Import a local photo, draw over it and use the inspector to crop or adjust it. The prepared source image stays unchanged. Choose **Canvas → Export**, select the viewport, selected objects or whole canvas, then use the platform save picker. The PNG should include the photo adjustments. Export reads durable assets, so it does not depend on what is still in the display cache. Output is limited to 4096 pixels per side and 16 MiB.

Add a PDF or file card of up to 32 MiB. On the receiving device, choose **Save file**. The card alone does not download or open the file. Downloads show byte progress and can be cancelled or retried. Partial bytes survive normal shutdown, but resuming needs fresh explicit admission and matching resource hashes. Resuming does not automatically open the save picker.

### Play a game

- **Draw & Guess:** add a table and have at least two admitted people choose **Join**. Start as host; others can **Watch**. Each player gets a 90-second drawing turn. Only the artist sees the current clue. A correct guess earns 100 points and gives the artist 25 points. Completed rounds reveal the word and show the gallery result.
- **Connect Four:** add a board, fill the red and gold seats and alternate dropping discs. The host validates each move. Four in a line wins; a full board draws. Choose **New game** for a rematch.

### Save, reopen and recover

Leave normally so pending edits and checkpoints finish saving. Private drafts reopen for editing. Accepted huddles open as read-only archives; choose **Edit a copy** to work privately. Replay shows saved changes and excludes transient pointer movements and private current game clues.

Use **People → Pass hosting** to ask an admitted person to take over while both apps stay open. They must accept. **Canvas → Offline copies** saves a private branch. After rejoining a compatible source room or an authenticated descendant, you can review changes for merging. The source copy stays saved, and a merge is complete only after the host acknowledges it.

Crash recovery needs a majority of the fixed admitted voting group. Two of three can recover; one of two cannot take over automatically. Restarting an app does not restore admission or voting authority from its public identity. These flows still need physical recovery and partition checks in [CONTEST_ACCEPTANCE.md](CONTEST_ACCEPTANCE.md).

### Check the offline requirement

This check is optional. To demonstrate Bluetooth-only sharing, install Huddle on both devices first and save any photos you want to try locally. Disconnect external internet and shared Wi-Fi/hotspot paths, leaving Bluetooth on. On iPhone/iPad, use Settings rather than only Control Center. Record the actual radio settings, then check discovery, invitation acceptance, drawing in both directions and reopening saved work. Record the result in [the acceptance worksheet](CONTEST_ACCEPTANCE.md). Local editor tests do not complete this device check.

## How it is built

Moving a note, undoing it and saving it should follow the same rules on Android, iOS and desktop. Those rules live in `shared/src/commonMain`, along with the Compose UI. Platform code supplies Bluetooth, file access, image processing and lifecycle integration.

| Responsibility | Shared code |
| --- | --- |
| **Canvas rules** | [CanvasHost](MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/domain/canvas/CanvasHost.kt) validates edits; [CanvasUndoHistory](MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/domain/canvas/CanvasUndoHistory.kt) tracks conditional undo. |
| **Input and UI** | [CanvasEditorController](MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/presentation/components/canvas/CanvasEditorController.kt) maps input to deterministic intents. [HuddleViewModel](MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/presentation/screens/huddle/HuddleViewModel.kt) handles lifecycle/navigation; [HuddleCanvasRuntime](MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/presentation/canvas/HuddleCanvasRuntime.kt) handles editor effects. Screens render immutable state and emit typed events. |
| **Collaboration** | [NearbyRoomRepository](MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/data/repository/NearbyRoomRepository.kt) owns session/admission state; [CanvasRoomBridge](MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/data/source/nearby/CanvasRoomBridge.kt) connects document sync to transport. |
| **Messages** | [CanvasTextMessages](MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/data/source/nearby/CanvasTextMessages.kt) checks admission, binds each sender to their endpoint and relays messages to the other admitted participants. |
| **Games** | Models and reducers live in [domain/model/canvas](MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/domain/model/canvas) and [domain/canvas](MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/domain/canvas), including turn and private-clue rules. |
| **Storage** | [CanvasStorageRepository](MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/data/repository/CanvasStorageRepository.kt) and [AppDatabase](MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/data/source/local/AppDatabase.kt) keep profiles, drafts, archives and assets locally. |

```text
MobileApp/
├── shared/         Models, reducers, protocol, persistence, editor and Compose UI
├── androidApp/     Android entry point and application packaging
├── iosApp/         Xcode project, Swift wrapper and in-process Nearby BLE driver
├── desktopApp/     JVM entry point and host-specific packaging
├── nearby-macos/   Pinned Google Nearby Swift BLE helper process
├── nearby-gatt/    Windows/Linux Bluetooth discovery, GATT and encrypted Nearby sessions
├── designsystem/   Shared theme and retained icons
├── build-logic/    Gradle conventions
└── scripts/        Environment, scaffolding, native preparation and validation
```

### How sharing works

Finding a public profile does not give that person document access. After an invitation is accepted, the host binds the person to their admitted connection, checks the document generation, edit versions and resource limits, then publishes accepted changes in a canonical order. Five-second edit reservations and per-person undo protect later changes by others.

Native send completion waits for delivery. Ink previews and display caches have size limits; snapshots and larger transfers are paged. Transient presence and ink do not become saved document content. Only the current artist receives the current Draw & Guess clue.

Room 3 is at schema version 6, with migrations **1→2→3→4→5→6**. Old profiles, drafts, archives, assets and compatibility tables are preserved. Export resolves durable media separately from the display cache.

The [shared-source report](SHARED_CODE_REPORT.md) explains how to reproduce the code-sharing measurement, including authored Swift adapters in a separate denominator. [CODING_CONVENTIONS.md](MobileApp/CODING_CONVENTIONS.md) covers Kotlin style and responsibility boundaries.

## Validation

Run these from `MobileApp/`, one Gradle invocation at a time. Functional checks can run during coding. The final formatting, analyzer and manual-review pass waits until remaining feature work is complete.

```sh
./scripts/check_env.sh --phase getting-started
./gradlew spotlessApply
./gradlew spotlessCheck :shared:jvmTest :shared:testAndroidHostTest :androidApp:assembleDebug
./gradlew :desktopApp:createDistributable
```

For UI changes, record previews and inspect the phone and desktop PNGs:

```sh
./gradlew :shared:recordRoborazziAndroidHostTest
```

Run the final analyzer gates separately, after Gradle work:

```sh
./scripts/run_detekt.sh
./scripts/run_qodana.sh
```

Use the scoped tasks above, not aggregate `check`, `build` or `clean build`. Routine iOS builds/tests are not required. Use the narrow native checks appropriate to an iOS-specific change. Tests run on JDK 21; product source targets Java 17.

Tests cover admission and actor identity, edit order, reservations, undo, private game state, transfer limits and hashes, SQLite migrations/reopening, replay, offline copies and durable majority recovery. Dated results are in [CANVAS_QUALITY.md](MobileApp/CANVAS_QUALITY.md) and [PROGRESS_FEATURES.md](PROGRESS_FEATURES.md). The GitHub badge shows remote CI status, not validation of every local change. Preview data does not add fake peers to production discovery.

## Troubleshooting

| Problem | What to check |
| --- | --- |
| `SDK location not found` | Set `sdk.dir` in ignored `MobileApp/local.properties` or set `ANDROID_HOME`. Install SDK Platform 37. |
| `UnsupportedClassVersionError` or a FileKit desktop failure | Run with JDK 21. Source still targets Java 17. |
| Mac helper build fails | Check full Xcode selection, Swift and Python 3. The first build needs SwiftPM dependency downloads. See [the helper guide](MobileApp/nearby-macos/README.md). |
| Bluetooth denied or turned off | Follow the approval/recovery action, grant OS access, turn Bluetooth on and return to the app. On macOS, check Privacy & Security → Bluetooth. |
| Mac asks for Bluetooth again after rebuilding | Use the packaged app. Consistent certificate signing may help; permission-retention testing is still pending. |
| No nearby people, slow drawing or a disconnected canvas | Keep supported devices in the foreground and use matching builds. Follow the recovery action and check [active transport issues](CONTEST_TODO.md). |
| Nearby unavailable on Windows/Linux | Check that the helper is packaged, Bluetooth is enabled and the adapter supports BLE advertising. The private canvas works without a radio. |
| File save cancelled or incomplete | Use **Save file** or the explicit retry action. Receiving a card does not download the bytes. Resuming does not choose an external save destination. |
| Desktop Gradle task does not exit | It stays running with the app. Do not start another copy. |

## Contest materials

- [300-word essay](CONTEST_ESSAY.md)
- [Launch film and narrated device demo](#watch-huddle)
- [Device demo script and reproduction steps](CONTEST_DEMO.md)
- [Remaining work](CONTEST_TODO.md)
- [Physical acceptance worksheet](CONTEST_ACCEPTANCE.md)
- [Shared-source report](SHARED_CODE_REPORT.md)
- [Implementation and validation history](PROGRESS_FEATURES.md)

This is my individual entry for the [Kotlin Multiplatform Contest](https://kotlinconf.com/contest/). I’m [Ved Panse](https://vedpanse.com/), a UCSD senior studying Maths-Computer Science and Data Science. I started with the contest starter kit and used AI assistance for implementation and review. Final submission is manual.

## License and acknowledgements

The starter kit's [MIT license](LICENSE) and original notices are retained. Third-party licenses and artwork records are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

- **Kotlin Foundation KMP contest starter kit:** the starting point for this project.
- **Google Nearby Connections:** Android SDK and the pinned Apple BLE SDK at `a2ba4a485152f4ea648e56ab09d4a1a27311487b`. The repository includes Apple SDK preparation patches. Nearby supplies device transport; it does not add an application cloud service.
- **Liquid 1.1.1**, copyright 2025 Colin McKee, [Apache 2.0](MobileApp/shared/src/commonMain/composeResources/files/licenses/Liquid-Apache-2.0.txt): frosted controls. Its sample photographs are not bundled.
- **Fonts and icons:** Android bundles Inter. Font and Lucide icon attributions are recorded in the third-party notices. The [launcher generation/export record](MobileApp/branding/icons/README.md) and earlier Orbital artwork review are recorded separately.
- **Layout references:** Freeform and Procreate informed the workspace layout. Their screenshots and artwork are not bundled.
