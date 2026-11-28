# Huddle Nearby Drawing Prototype

Open Huddle, see real nearby people by their chosen name and Orbital identity, invite someone, and draw after they accept. The authorized extension adds a visibly flowing Orbital identity, six profile colors, and local past huddles with saved canvases. The updated Nearby design always keeps the central hero, places people in a compact top rail, and lets pending/admitted people appear as live orbiting planets. Internet and a shared Wi-Fi network/hotspot are not required; Bluetooth and applicable permissions are required.

**Transparent rail refinement passed automated/preview checks and repeated interactive-demo observation.** The latest 42-second run reported zero configured lint issues; 168 JVM tests and 156 Android host executions including 72 previews passed with no failures/errors/skips. Android assembly and desktop packaging passed. Shared JS/Wasm was not rerun for this style pass; its preceding checks passed. The reopened demo retained the central hero and three named pending orbiters beneath five plain planet/name columns. Physical Mac↔Android radio and actual packaged Bluetooth permission behavior remain unverified.

## Production flow

1. Choose a public name, optional profile photo, and Orbital color. The choices are **Emerald** (default), **Lava, Amber, Rose, Glacier, Violet**. Edit profile changes them later without recreating an accepted activity.
2. A selected photo is locally prepared as a 128 × 128 JPEG thumbnail of at most 16 KiB. Received JPEG dimensions are checked before bitmap decoding; thumbnails over 192 × 192 are rejected. Keep the photograph when one is chosen. Color identifies the main hero and gradient person icons, without tinting the photo wherever it is displayed.
3. Allow nearby-device/Bluetooth permissions. On later foreground launches, load the saved profile and automatically start discovery/advertising once permission is available.
4. Show only actual discovered Huddle profiles left to right in a transparent top rail, while keeping the central hero visible. Each 56 × 84dp column places a 56dp live icon above its centered name, separated by 8dp, with 12dp between people and no background, card, or pill. A tiny announcement identifies the protocol/profile; the chosen name, bounded thumbnail, and color follow on a native data channel.
5. Select a person to invite them. A pending person may immediately appear as a live gradient planet orbiting the hero, with a pending indication; admitted people may appear there too. Orbital placement does not imply acceptance. Public-profile exchange does not admit anyone to a board; the recipient separately accepts or declines.
6. Only accepted participants receive the activity snapshot, then draw using shared colors, bounded pen widths, and normalized 4:3 geometry. The host can clear after confirmation; participants leave, and the host ends the activity.
7. Scroll below nearby people to **Past huddles**. Cards show local dates, participant names, and small canvas previews. Load 20 initially and request more pages; saved records are retained.
8. Tap a saved huddle to open the full accepted canvas read-only. Return to home/history without contacting the former host, sending edits, or rejoining an ended activity.

No production room-code entry, pasted address, manual network selection, or routine connectivity strip is needed. Use meaningful decisions, empty states, and actionable errors instead.

## Orbital motion and identity

After selecting a nearby person, **Create huddle** replaces the home title and opens a working host canvas. Invitations remain pending until accepted; the host can draw before acceptance and later guests receive the board snapshot. Pending-only sessions are excluded from history. Enabled clickable controls use a hand pointer. The explicit demo implements local drawing, brush settings, clearing, navigation, and leaving entirely in memory; simulated people are never admitted.

Validation: `/tmp/huddle-create-huddle-final.log` passed configured lint, 176 JVM tests, 159 Android host executions including 72 previews, Android assembly, shared JS/Wasm compilation, and desktop packaging, with zero failures/errors/skips. The complete create/draw/tools/clear/leave UI journey and native-repository consent/history tests pass. Selected-state phone/desktop previews were inspected. The refreshed native demo showed Create huddle after selection; the Mac locked before its final click, so native canvas opening was not observed in this pass. Android was built only.

PlanetFlow visibly deforms the original texture inside a steady sphere, with broad moving fluid-like light and shadow masses. Its nominal circulation is 12 seconds, with display-paced draw updates at approximately 60 fps (a 16 ms minimum update interval). The original outer silhouette and specular rim remain still. Lifecycle pause/resume, reduced-motion/duration-scale behavior, and fixed inspection phases are preserved. Small avatars remain still by default, but the Nearby rail and orbiting gradient icons explicitly opt into live fluid motion with `animateSmall = true`. Their 16 × 16 mesh uses 289 vertices and 512 triangles; the normal-size hero keeps its 32 × 32 mesh with 1,089 vertices and 2,048 triangles. Artwork below 64dp or at most 128 physical pixels uses the small mesh. Motion must remain responsive alongside drawing.

The saved color belongs to this device's public profile and travels with the nearby profile. It identifies the hero and each live gradient planet; existing chosen photos remain saved and are not recolored where the profile UI displays them. Bundled fonts/artwork and local rendering have no runtime asset-download requirement.

## Saved canvases and privacy

Only accepted activities are archived. Public-profile channels, pending invitations, and declines create no history. Local records keep activity identity, the accepted canonical board, participant names seen during the activity (bounded to 48), and start/update dates. They exclude transport endpoint identifiers, profile photos, and admission/resume credentials.

Each list preview samples at most **24 strokes with 64 points each**, retaining endpoints. The canonical board remains separate and unchanged, subject to its 256 KiB serialized bound, and loads only when opened. Paging avoids loading every full board for the home list. A saved canvas is a local artifact, not a running room, cloud backup, or invitation to rejoin.

Accepted updates are coalesced over a nominal **500 ms** checkpoint window. Explicit Leave flushes accepted work before activity teardown; host-end/disconnect paths also attempt to preserve the latest accepted state. A best-effort close flush runs before the repository cancels its own work, but an immediate process exit can still interrupt it. Abrupt termination can lose the most recent checkpoint window plus outstanding storage I/O. Unaccepted drafts and edits made while disconnected are not presented as accepted saved work.

Recording begins with this archive implementation. Old in-memory sessions cannot be reconstructed. Database v1/v2 upgrades migrate to **v3**, preserving existing profiles and older app data while adding color/history storage. Migrations do not manufacture previous session records.

## Transport and version scope

Nearby profile announcements now use **HDL2:** and service ID **com.kotlinfoundation.koko.huddle.nearby.v2**. Install matching new builds on both devices; older protocol builds are deliberately excluded from discovery/profile exchange.

| Target | Current adapter | Boundary |
| --- | --- | --- |
| macOS JVM Desktop | Bundled Swift helper with the official Google Nearby Connections Swift SDK pinned to `a2ba4a485152f4ea648e56ab09d4a1a27311487b`, explicitly using BLE. | Helper and Bluetooth access required. Compilation/package/signature/linkage checks passed; physical interoperability and actual permission attribution remain unverified. |
| Android | Google Play services Nearby Connections with cluster/low-power, non-disruptive options. | Compatible Google Play services, Bluetooth LE, and Android-version permissions required. Mac interoperability is unverified. |
| Windows, Linux, iOS, web | Explicit unsupported nearby adapter. | Source targets remain; no silent LAN fallback or nearby capability claim. |

The Mac's path is BLE. Do not promise AirDrop's Wi-Fi throughput, large-file speeds, range, latency, or battery behavior without hardware measurement. Both apps must remain foregrounded for visibility; backgrounding stops discovery/advertising, while accepted activity-channel retention is handled separately. Unrestricted background broadcasting/hosting is not promised.

The older Ktor/WebSocket LAN host and loopback tests remain internal/legacy infrastructure. They cannot prove radio behavior without a shared network.

## Build and launch

From `MobileApp/`, use the packaged desktop application for macOS Bluetooth permission attribution:

```bash
./gradlew :desktopApp:runDistributable
```

Start the long-running task once. To build without launching:

```bash
./gradlew :desktopApp:createDistributable
```

Open `desktopApp/build/compose/binaries/main/app/Huddle.app`. Packaging builds/signs the native helper and embeds it. The main/helper bundles carry `NSBluetoothAlwaysUsageDescription`; actual packaged prompt behavior still needs physical testing. The helper is ad-hoc signed for development, and distribution signing signs it before its parent.

A radio-free linkage check uses `nearby-macos/build/HuddleNearbyHelper.app/Contents/MacOS/huddle-nearby-bridge --dry-run`. It exits before creating the native manager. See [nearby-macos/README.md](nearby-macos/README.md) for the helper layout/locator override. Earlier dry-run output was `nativeSDKLinked=true`, `radiosStarted=false`; it did not test the Bluetooth prompt or a physical connection.

For Android, open `MobileApp/` in Android Studio and run `androidApp` on a physical device. Build without launching with:

```bash
./gradlew :androidApp:assembleDebug
```

The APK is `androidApp/build/outputs/apk/debug/androidApp-debug.apk`. Install both apps and required Google Play services before the offline test. No common Wi-Fi network or hotspot is part of setup.

**Temporary interactive desktop UI preview:** build with `./gradlew :desktopApp:createDistributable`, then from `MobileApp/` run `HUDDLE_NEARBY_DEMO=1 ./desktopApp/build/compose/binaries/main/app/Huddle.app/Contents/MacOS/Huddle` to show five fictional nearby people with different Orbital palettes. The central hero remains visible beneath the compact rail. Selecting a person adds a simulated pending invitation/orbit in memory; it never implies their acceptance or creates an activity. Supported profile name/color edits are temporary too. The fixture renders the pure screen without a production ViewModel, radios, or profile/history writes. Restarting resets selections; launch without the environment variable to return to real discovery.

The transparent icon-above-name fixture passed the automated/preview checks and repeated runtime observations below. The earlier static-fixture run passed in 43 seconds with configured lint, 163 JVM tests, 154 Android host executions including 70 previews, Android assembly, and desktop packaging. Its generated preview and launched demo window were inspected. Those older checks validate simulated UI for the earlier layout, not this revision or five physical nearby devices.

## Transparent rail validation

`/tmp/huddle-clean-nearby-rail.log` passed in **42 seconds**, storing the configuration cache: **zero configured lint issues**, **168 JVM tests**, and **156 Android host executions including 72 previews**, with zero failures, errors, or skips. Android debug assembly and desktop packaging passed. Shared JS/Wasm compilation was not rerun for this style pass; the preceding pass covered it. Four orbit UI tests and explicit 40dp live-motion coverage remain passing.

Final phone and desktop screenshots show all five plain live planet icons centered above names, with no backgrounds or pills. The refreshed packaged demo was reopened and **Alex, Mia, and Sam** were selected sequentially; each produced a named pending satellite. The final raised window/screenshot retained all five rail icons, the central hero, and three orbiting pending people. The demo was left open. This confirms interactive in-memory fixture behavior, not acceptance or a physical connection. Android was built only, not launched; actual radio interoperability and packaged Bluetooth permission behavior remain unverified.

## Historical corrected-fluid validation and app observation

Before the current Nearby rail/orbit revision, the corrected internal-fluid renderer passed automated gates, captured-motion inspection, and a packaged-Mac runtime check. The final run passed in 40 seconds with the configuration cache stored: zero configured Spotless/ktlint issues, 163 JVM tests, and 153 Android host executions including 69 previews, with zero test failures, errors, or skips. Android assembly, shared JS/Wasm compilation, desktop packaging, and deep bundle-signature verification passed. Six motion tests now include live production-renderer capture.

The polished palette and actual frames at 0, 1, and 3 seconds were inspected, including soft gel blending. A live-clock capture recorded 300 actual 352 × 352 frames at 40 ms intervals, covering the nominal 12-second period of the 176dp hero at 2× density. After one second, 81.49% of measured interior pixels exceeded an RGB-sum delta of 15; a separate actual-176px test exceeded its 10% changed-pixel requirement. These measurements establish visible image change, not a measured device frame rate or pixel-perfect loop closure.

The updated packaged Mac was reopened and its hero was observed changing, with the full Nearby UI visible. The latest Android build was assembled but was not reinstalled or launched during this correction pass. Physical Mac↔Android radio behavior and packaged Bluetooth permission attribution remain unverified.

Artifacts are in `shared/build/reports/orbital-motion/emerald-hero/`: `orbital-motion.gif`, `motion-metrics.json`, and original PNG frames. The GIF review capture is 25 fps; production updates remain display-paced at approximately 60 fps. The final gate log is `/tmp/huddle-fluid-motion-final.log`.

## Historical app refresh before the motion correction

The refreshed packaged Mac retained the existing Ved profile; Edit profile exposed all six colors, Lava preview appeared orange, Cancel kept Emerald, and scrolling reached the real empty Past huddles section. The Android APK was updated and the known AppActivity launch command succeeded with exit 0. These limited checks do not verify a physical Mac↔Android session or packaged Bluetooth permission attribution. The genuine history was empty; no preview fixture or old in-memory session was inserted into production history.

## Physical acceptance — not completed

Use a real Mac and Android phone. Build/install beforehand, retain Bluetooth, remove external internet, and ensure the devices are not on a shared Wi-Fi network/hotspot. Turning off every radio disables the required Bluetooth path.

1. Complete both actual native permission flows, with matching HDL2/service-v2 builds.
2. Save distinguishable names/photos/colors. Verify the other device receives actual profiles rather than preview fixtures.
3. Edit the name/photo/color during an accepted activity; verify delivery without restarting the activity and confirm photographs stay intact.
4. Check internal motion in the central hero, compact rail, and small orbiting gradient icons; verify the steady outer silhouettes, lifecycle pause/resume, and reduced-motion behavior. Selecting a pending person must not bypass acceptance.
5. Decline an invitation and verify no board access/history; then accept a new invitation and verify both boards agree.
6. Draw on both devices with different colors/widths; exercise clear generations, late joining, and supported recovery. Measure actual delivery instead of inferring it from compilation.
7. Add another supported device if available; claim only the group size physically exercised.
8. Move out of range or disable Bluetooth. Verify useful recovery, paused shared input, and a retained accepted snapshot.
9. Background/foreground each app and verify public visibility stops/resumes appropriately.
10. Leave/end an accepted huddle, scroll below nearby people, and open its dated canvas read-only. Confirm no live rejoin or outgoing edits. Restart and verify the archive/profile persist.
11. Exercise a real database upgrade where feasible; check saved profile/color/history and existing unrelated data. Load more than one history page without losing earlier records.
12. Quit the packaged desktop app and inspect helper cleanup. Record any last-checkpoint loss after abrupt termination rather than claiming guaranteed process-exit durability.

Virtual Bluetooth and shared-LAN tests do not establish communication with the Mac's physical adapter. Record hardware/OS versions, permission decisions, observations, and measurements when this checklist is executed.

## Automated checks

The preceding corrected visible-fluid build passed its scoped checks and motion/preview review. **The transparent icon-above-name refinement passed the checks and repeated interactive-demo observations above.** To run the prescribed gates, use `MobileApp/` with one Gradle invocation at a time:

```bash
./gradlew spotlessApply
./gradlew spotlessCheck
./gradlew :shared:jvmTest :shared:testAndroidHostTest
./gradlew :androidApp:assembleDebug
./gradlew :shared:compileKotlinJs :shared:compileKotlinWasmJs
./gradlew :desktopApp:createDistributable
```

Before the internal-fluid correction, relevant previews were recorded with `./gradlew :shared:recordRoborazziAndroidHostTest`; PNGs are under `shared/src/androidHostTest/snapshots/`. Visual inspection covered the palette/fixed motion phases, all new phone/desktop history views, read-only saved canvas, Lava profile, and updated nearby screen. Do not run aggregate `build`/`check` or routine iOS builds.

**Historical validation before the internal-fluid correction:** `/tmp/huddle-orbital-history-final.log` completed successfully in 35 seconds and stored the configuration cache. Spotless 8.10.0/ktlint 1.8.0 reported zero configured violations; 162 JVM tests and 153 Android host executions including 69 previews passed. Android assembly, shared JS/Wasm compilation, and desktop distributable creation passed. Database v1/v2→v3/color/archive storage, retained paging, read-only UI events, motion/reduced motion, watchdogs, backpressure, and private-error handling passed their automated checks. Deep bundle-signature verification and the helper dry run passed separately. Common tests run on multiple targets, so counts describe executions rather than unique cases. The separate app-refresh observations above cover limited Mac profile/color/history interaction and Android install/launch. They do not establish the actual macOS permission prompt or physical Mac↔Android radio interoperability.

Those earlier corrected-renderer gates, six motion tests, normal-size live captures, polished frame/palette inspection, and packaged-Mac motion observation passed; the preceding rail/orbit and small-icon revision has separate passing automated/preview evidence and interactive-demo observations above, with separate passing checks and repeated demo observations for the transparent rail refinement recorded above. The latest Android build has not been installed/launched in this correction pass; physical-radio and actual packaged-permission checks remain incomplete.

## Remaining limits and later scope

- Configured bounds include 16 nearby people, eight simultaneous activity participants, 16 KiB JPEG profile thumbnails, 120-byte announcements, and 24 KiB native payloads with bounded larger-message framing. These are software limits, not measured radio capacity.
- Live activity admission remains temporary. Local archives preserve accepted work but do not keep the host running. Host migration and merging unaccepted disconnected edits remain outside scope.
- History begins with this implementation; earlier in-memory work is unrecoverable. Sudden process termination can interrupt the latest checkpoint/write.
- General files, full-size photo sharing/annotation, games, undo/erasing, export, live rejoining from archives, browser participation, and additional nearby adapters remain future scope.

See [prd.md](../AiGuidelines/project/prd.md) and [ui_ux.md](../AiGuidelines/project/ui_ux.md) for the product/visual requirements.

Current plain-row evidence: `/tmp/huddle-clean-nearby-rail.log` passed in 42 seconds with zero configured lint issues, 168 JVM tests and 156 Android host executions including 72 previews, zero failures/errors/skips, Android assembly, and desktop packaging. Inspected phone/desktop previews showing all five live planets above centered names without backgrounds. Reopened the packaged demo, selected Alex/Mia/Sam, and observed the center and three pending satellites with the plain row retained. Demo left open; Android was built only.
