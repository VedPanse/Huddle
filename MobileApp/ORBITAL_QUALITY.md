# Orbital implementation and quality record

Current target: nearby public profiles and explicitly accepted drawing activities on macOS Desktop and Android, without internet or a shared Wi-Fi network/hotspot. The approved [Orbital design](https://www.figma.com/design/ZMuJLfrwsXPM7gTInRpfAq?node-id=11-286) now includes six local profile materials, lifecycle-aware orb motion, and a local history of accepted drawing activities.

## Structure and behavior

- `HuddleScreen` retains a permission/lifecycle adapter and a pure immutable state/event overload. Foreground discovery begins once the chosen profile and required permissions are available.
- Nearby people come from actual native callbacks with chosen names/photos. No production sample people or fabricated person photographs appear. An absent photo uses the selected Orbital material placeholder, Emerald by default.
- Profile photos are prepared locally as 128 × 128 JPEG thumbnails, at most 16 KiB. This device's chosen profile and OrbColor persist locally. Discovered public-profile records remain transient; accepted activity history separately retains its board and participant names/IDs without peer photos, endpoint IDs, or admission credentials.
- Explicit activity acceptance remains separate from automatic public-profile exchange. Declined/public-only invitations do not create accepted drawing history.
- ViewModels own presentation, validation, drafts, and bounded submission. Repositories own profiles, activity authority, framing, history, and lifecycle; composables do not perform native transport or database IO.
- Six palette values preserve the original texture/material identity. Animated internal convection pauses in the background and respects zero motion-duration scale; small avatars remain still. Saved boards open read-only and history loads compact paged previews.
- Android uses Google Play services Nearby Connections with low-power settings. macOS uses a signed BLE helper with official Nearby Swift SDK commit `a2ba4a485152f4ea648e56ab09d4a1a27311487b`. No shared network is required.
- Windows, Linux, iOS, and web retain an explicit unsupported nearby adapter. Existing source targets remain; legacy LAN infrastructure is internal/test-only with no silent fallback.
- Nearby visibility is foreground-only. Main/helper macOS bundles contain Bluetooth purpose strings; the generated main-app key was inspected. That does not prove the actual packaged TCC permission flow.
- Fonts, original orb artwork, and icons are bundled. The shared canvas preserves normalized 4:3 geometry. Production has no code/address entry or routine “Connected locally,” “LOCAL / READY,” same-Wi-Fi, or no-internet badges; actionable recovery remains.

## Visible-fluid motion correction

The previous 48-second, low-opacity overlay appeared stationary in normal use. It is replaced by a full-opacity 32×32 UV mesh with opposing internal currents, soft moving light fields, and a steady original rim. The nominal cycle is 12 seconds with display-paced updates (16 ms minimum). Animation state is read in the draw path, preserving screen/UI logic separation; lifecycle pause, zero duration scale, static avatars, fixed phases, and six palettes remain covered.

Final evidence: `/tmp/huddle-fluid-motion-final.log` passed in 40 seconds with the configuration cache stored. Spotless/ktlint reported zero configured violations; 163 JVM tests and 153 Android host executions (including 69 previews) passed with zero failures/errors/skips. Android debug assembly, shared JS/Wasm compilation, and desktop distributable creation passed. The regenerated Mac bundle also passed deep signature verification.

The six motion tests include a perceptual assertion at the actual 176 px hero size and a real-renderer capture at 176 dp/2× density. The capture changed 81.49% of sampled interior pixels by RGB-sum delta greater than 15 within one second. Its 300 frames at 40 ms cover the nominal 12-second period; no pixel-perfect loop-closure claim is made. GIF, original PNG frames, and metrics are under `shared/build/reports/orbital-motion/emerald-hero/`.

Visual inspection covered the polished six-palette sheet and frames at 0/1/3 seconds. An initial hard gel-field alpha boundary was removed before this final run. The refreshed packaged Mac app showed multiple changing hero appearances with the full Nearby UI visible. Android was built, not reinstalled/launched during this correction. Physical radio/permission observations remain unchanged.

## Earlier feature verification

Evidence: `/tmp/huddle-orbital-history-final.log` completed successfully in 35 seconds and stored its configuration cache. Existing configured lint rules were retained; no additional weakening/suppression was introduced.

| Check | Evidence |
| --- | --- |
| Spotless 8.10.0 / ktlint 1.8.0 | Passed configured rules; zero reported issues. |
| JVM tests | 162 executions, zero failures/errors/skips. |
| Android host HTML/XML results | 153 reported executions, zero failures/errors/skips; 152 application cases plus one framework storefront-generator marker. |
| Included preview recording | 69 `PreviewScreenshotTest` cases, already included in the host total. |
| Native watchdog | Both real non-reading JVM subprocess tests pass: deadline force-kill and cancellation release the blocked command pipe. No Bluetooth is involved. |
| Drawing backpressure | Stress test attempts 200 gestures and verifies the finite outstanding-gesture policy/recovery. |
| Parser privacy | Malformed-frame test verifies recognizable secret data is absent from parser errors. |
| Production motion | Five separate tests cover convection, lifecycle pause/resume, reduced motion, still small avatars, deterministic phase, and distinct palette renders. |
| History/profile persistence | Tests cover save/paging/open, decline/public-only exclusion, accepted leave/end, latest checkpoint/late close, saved color, and database migrations from versions 1/2 to 3. |
| Android debug assembly | Passed/current task up to date after compilation. |
| Shared JS/Wasm compilation | Passed/current tasks up to date; compilation does not add nearby adapters. |
| Desktop `createDistributable` | Passed/current task up to date; generated `Huddle.app` contains the helper. |
| Native helper / bundled validation | Native build/signing passed; packaged deep signature verification and embedded-helper `--dry-run` passed. Dry run started no radios. |
| Main-app Bluetooth purpose string | Inspected in generated `Huddle.app` Info.plist. |
| Visual inspection | Six-color material sheet, phone/desktop history, read-only saved canvas, and Lava profile dialog inspected. Earlier nearby empty/people/desktop/profile, room, and desktop canvas inspection remains documented. |
| Runtime refresh | Updated packaged Mac app opened with the previous Ved profile intact across database v2→v3; all six profile choices appeared, Lava changed the large preview, Cancel restored Emerald, and the past-huddles control revealed the real empty history. Android reinstall and known-activity launch returned success; no physical radio claim follows. |
| Physical macOS ↔ Android BLE session | Not tested. |
| Real packaged macOS Bluetooth permission flow | Not tested. |

Counts are executions, not distinct cases: common tests run on multiple targets, and the 69 previews/framework marker are included rather than added to the 153 host total. These results supersede the earlier 141/79 source-gate and 142-execution preview records. Neither virtual radios nor legacy loopback sockets prove physical Mac-to-phone interoperability.

Roborazzi now uses inspection mode for both `.screens.huddle.` and `.components.huddle.` previews, producing settled static captures instead of waiting for infinite animation to become idle. Production motion remains enabled and is exercised separately through the Compose animation clock. This is a screenshot-harness adjustment, not a production animation bypass.

ktlint provides configured convention/formatting pass/fail, not an overall numerical quality grade. The detailed [code review](HUDDLE_CODE_REVIEW.md) gives a qualified human **8/10** assessment and records the corrected pipe-deadline, outstanding-gesture, cleanup, and parser-redaction issues. That judgment is subjective, not an official contest score or acceptance probability. The architecture and data/UI separation are substantial; physical device behavior remains an independent uncertainty.

## Reproduce

From `MobileApp/`, with one Gradle invocation at a time:

```bash
./gradlew spotlessCheck
./gradlew :shared:jvmTest :shared:testAndroidHostTest :shared:recordRoborazziAndroidHostTest
./gradlew :androidApp:assembleDebug
./gradlew :shared:compileKotlinJs :shared:compileKotlinWasmJs
./gradlew :desktopApp:createDistributable
```

APK: `androidApp/build/outputs/apk/debug/androidApp-debug.apk`. Preview PNGs: `shared/src/androidHostTest/snapshots/`. See [nearby-macos/README.md](nearby-macos/README.md) for native packaging and a radio-free helper dry run. For actual Bluetooth testing, use `./gradlew :desktopApp:runDistributable` or open `desktopApp/build/compose/binaries/main/app/Huddle.app` so the main application bundle supplies its Bluetooth purpose string. Start run tasks once; they remain running while their window is open.

An earlier packaging check caught Compose's resource copy dropping the embedded helper's executable permission; app-image tasks now restore it before installer creation. The corrected bundle passes deep signature and embedded-helper dry-run checks. Passing those checks does not establish actual Bluetooth access.

Follow [the physical acceptance worksheet](../CONTEST_ACCEPTANCE.md) for physical acceptance with Bluetooth available, no external internet, and no shared Wi-Fi/hotspot. Measure range/latency before claiming them: BLE is not AirDrop's Wi-Fi throughput. General files, full-size shared photos/editing, games, export, and additional native adapters remain later scope. Local read-only accepted-activity history is implemented; reopening it does not restore a live room or merge disconnected edits.

## Nearby rail and orbit revision

`/tmp/huddle-orbits-verified.log` passed in 42 seconds: zero configured lint issues, 168 JVM tests and 156 Android host executions including 72 previews, with zero failures/errors/skips. Android assembly, shared JS/Wasm compilation, desktop packaging, and a separate deep bundle signature check passed. Four orbit UI tests cover selection with a retained center, history access, positional movement/lifecycle, and reduced motion; an additional 40 dp live-texture test preserves static defaults while testing explicit small motion.

Inspected final phone/desktop three-person orbit previews after correcting labels to clear the central sphere. The packaged demo was reopened and actual Alex/Mia/Sam rail clicks produced three pending satellites; changing positions and live textures were observed, with the five-person rail and central orb retained. The demo is interactive in memory only. Android was built but not launched; no new physical-radio claim is made.

## Create huddle and pointer feedback

`/tmp/huddle-create-huddle-final.log` passed in 16 seconds with zero configured lint issues, 176 JVM tests and 159 Android host executions including 72 previews, zero failures/errors/skips, Android assembly, shared JS/Wasm compilation, and desktop packaging. The full UI test exercises selection, conditional Create huddle, canvas strokes, tools/settings, confirmed clear, and leaving. Production tests verify host drawing before guest acceptance, later snapshots, no premature admission, pending-only history exclusion, and navigation. The controlled-clock test explicitly waits for the clear dialog's exit transition before clicking the underlying scene.

Inspected selected-state phone/desktop previews. In the refreshed packaged demo, selection displayed Create huddle and all five people were restored. macOS locked before the final native Create click; native canvas opening and physical-radio behavior were not observed in this pass. The headless functional UI path passes; Android was built only.
