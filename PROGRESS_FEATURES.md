# Huddle — Implementation Progress

> Current contest backlog: [CONTEST_TODO.md](CONTEST_TODO.md). It contains unfinished work only. Completed implementation and validation are recorded here and in the current canvas/platform documentation; earlier milestone statements are historical.

Current implementation: Android, macOS and physical iPhone have native nearby adapters without internet or a shared Wi-Fi/hotspot. The rich canvas, selected Draw & Guess game, media, persistence and replay are implemented; current platform parity and physical acceptance are tracked in `CONTEST_TODO.md`. UI, domain rules, persistence and native transport remain separate. Earlier limited-scope milestones below are historical.

The sections below record earlier milestones. LAN verification is historical evidence and does not verify the current Bluetooth transport. Current implementation and verification status appears in the final section.

- [x] Record the product vision and proposed release boundaries in `AiGuidelines/project/prd.md`.
- [x] Confirm Wi-Fi/hotspot connectivity and desktop/Android as the prototype scope.
- [x] Scaffold Huddle screen through `generate_screen.sh`.
- [x] Implement pure shared drawing rules and serializable protocol boundaries.
- [x] Implement desktop hosting, admission credentials, bounded messages, and state snapshots.
- [x] Implement shared client repository and reconnect behavior.
- [x] Implement pure canvas UI and ViewModel with local-network permission handling.
- [x] Disable starter-kit cloud initialization on the prototype path.
- [x] Verify domain/protocol, real loopback multi-client transport, and UI behavior.
- [x] Run scoped quality gates, compile relevant targets, render and inspect previews.
- [x] Document launch instructions, limitations, and the physical-device offline test.

The checkout currently has no `.git` directory; these files can be reviewed locally but no commit is being created.

## Validation results

- Spotless formatting and checks: passed.
- JVM suite: 87 tests passed, including real-socket host/client/reconnect and production ViewModel gesture delivery.
- Android host suite: 60 tests passed. Common tests intentionally execute in both suites.
- Android debug APK: built successfully at `MobileApp/androidApp/build/outputs/apk/debug/androidApp-debug.apk`.
- Desktop compilation: passed.
- Shared JS and Wasm compilation: passed; this is compatibility evidence, not a browser interoperability claim.
- Roborazzi previews: recorded; welcome, connected, and disconnected Huddle PNGs visually inspected.
- No iOS builds or aggregate build/check tasks run.

## Next device verification

- [ ] Follow `MobileApp/HUDDLE_PROTOTYPE.md` on a physical Android phone and desktop, with the router's external internet disconnected but the local network active.

The milestone's code and automated checks are complete. Physical-device Wi-Fi/hotspot behavior is not yet marked verified. The room is in-memory and uses plaintext WebSockets on a trusted LAN.

## Huddle visual design pass

- [x] Establish warm ivory/ink/clay visual identity, linked-arch mark, and bundled Inter typography.
- [x] Implement responsive desktop and phone welcome/join composition.
- [x] Implement paper canvas, floating brush dock, participant roster, and host invitation sidebar/dialog.
- [x] Design reconnect and dark-mode states without changing network or drawing rules.
- [x] Add named brush and room-input accessibility coverage.
- [x] Complete final quality gates and inspect all six updated preview states.

Design source: `AiGuidelines/project/ui_ux.md`. Preview sketches and named participants are isolated fixtures; production room data remains real.

Visual-pass validation: Spotless passed; 89 JVM tests and 115 Android host executions (including preview captures) passed. Android debug assembly, desktop compilation, and shared JS/Wasm compilation passed. All six Huddle previews were recorded and visually inspected: desktop welcome, desktop canvas, phone welcome, phone canvas, reconnect, and dark mode. The preview recorder advances the Compose test clock to a settled inspection frame before capture.

## Orbital implementation

Authorized design: [Huddle / Orbital](https://www.figma.com/design/ZMuJLfrwsXPM7gTInRpfAq?node-id=11-286), implemented for Android and desktop within the existing room feature.

- [x] Bundle the original emerald orb, IBM Plex Mono, and vector controls for offline rendering.
- [x] Implement entry, invitation join, room, canvas, and brush-tool views with responsive desktop layouts.
- [x] Keep all room actions, navigation state, and validated brush settings in the ViewModel.
- [x] Preserve shared normalized canvas geometry, reconnect behavior, and real room data.
- [x] Verify navigation, brush settings, and drawing delivery with meaningful tests.
- [x] Run Spotless/ktlint, required tests, Android and desktop build checks; render and inspect updated previews.

At this earlier stage, automatic room discovery was outside the prototype. This invitation-based flow has now been superseded by the nearby requirement below.

Orbital validation: Spotless 8.10.0 / ktlint 1.8.0 passed without violations under the existing rules; 103 JVM tests and 123 Android host executions passed with no failures. Android debug assembly and desktop compilation passed. All ten Huddle preview states were rendered and visually inspected, including compact desktop and short-screen 1.3× text. Review fixed admitted-disconnect navigation, resize-during-stroke geometry, narrow tools, permission recovery, system Back, loading contrast, inherited text color, control sizing, and canvas gradient continuity. Details: `MobileApp/ORBITAL_QUALITY.md`.

The physical-device Wi-Fi/hotspot checklist above remains outstanding. No iOS builds, aggregate build/check tasks, or app-launch loops were used.

## Nearby people — revised product requirement

The developer explicitly confirmed that discovery and collaboration must work without a shared Wi-Fi network or hotspot. The earlier invitation-based prototype does not satisfy this requirement. Its successful local-socket tests must not be presented as proximity-discovery verification.

Intended flow: open Huddle, automatically discover other visible Huddle users within radio range, show their chosen names and profile thumbnails, and select a person to begin an accepted shared activity. No room codes, cloud profiles, or external internet are required by this flow. OS radio permissions still apply.

- [x] Remove routine connection labels and repetitive network instructions from normal Orbital views; retain actionable errors and recovery.
- [x] Validate the label cleanup and remove those labels from the nearby flow.
- [x] Implement native Android and macOS Bluetooth adapters; no same-LAN discovery fallback.
- [x] Persist the user's chosen public name and thumbnail locally, without accounts or Firebase initialization.
- [x] Start/stop discovery with foreground lifecycle and radio permission handling.
- [x] Replace invitation entry with discovered profiles and a separately accepted activity request.
- [x] Route shared drawing over direct peer payloads, with bounded framing, authority checks, snapshots, and reconnects.
- [x] Complete scoped quality gates, visual checks, packaging, and refresh the test applications.
- [ ] Verify discovery, profile exchange, drawing, and reconnects between a physical Android device and the packaged Mac app with no common network.

The pinned Google Nearby Swift/macOS helper compiles, is ad-hoc signed, and passes a dry-run handshake without starting radios. The Android implementation uses GMS Nearby 19.5.1. The Mac helper explicitly selects BLE; no direct Wi-Fi upgrade is claimed. A compact advertisement announces a profile ID, then the public name and bounded thumbnail are fetched over the native data channel. No sample nearby users enter production state. The normal Android emulator's virtual radio cannot verify Mac-to-phone physical discovery. Windows/Linux, iOS, and browser adapters explicitly report unsupported rather than changing to a LAN dependency.

Current validation: Spotless 8.10.0 / ktlint 1.8.0 passed; 141 JVM and 79 Android host tests passed, including the version-1 database upgrade and saved-profile reopen test. Android debug assembly, shared JS/Wasm compilation, and the macOS app image passed. A separate preview recording passed with 142 host executions including 63 previews; all four new Huddle previews were visually inspected, along with the room and desktop canvas. These execution counts overlap and are not distinct tests.

The packaged main app and embedded helper passed deep ad-hoc signature verification. Packaging restores the native helper's executable permission after Compose's additional-resource copy, with configuration-cache-safe task actions. The embedded helper passed its radio-free dry run. The corrected packaged Mac app was opened and its first-use profile screen observed through accessibility. The APK was installed on the running Android emulator; its activity is resumed. Choosing a profile and the real native radio permission flow remain user-visible setup. A physical Mac/Android session remains unverified; no hardware range or latency is claimed.

## Living Orbital identity and past huddles

Requested: review the Huddle code against starter agent instructions, keep emerald as default, animate its surface subtly, offer profile colors, and scroll from Nearby to real past sessions.

- [x] Review agent-guideline compliance and report lint evidence separately from human judgment.
- [x] Scaffold the local HuddleHistory model using the project's generator.
- [x] Implement local accepted-canvas history, lossless upgrade, and reopen behavior.
- [x] Persist and exchange the selected Orbital color through the existing profile boundary.
- [x] Add gentle surface motion, color choices, and a scrolling Nearby/history layout.
- [x] Verify storage, events, UI rendering, lint, tests, Android assembly, and desktop packaging.

Past sessions begin recording with this feature; earlier unsaved in-memory sessions cannot be reconstructed. Saved canvases open locally without requiring former participants to be present.

Validation: `/tmp/huddle-orbital-history-final.log` passed Spotless/ktlint, 162 JVM tests, 153 Android host executions including 69 previews, Android assembly, shared JS/Wasm compilation, and desktop packaging. Four audit findings were corrected: a deadline now bounds stalled Mac IPC writes, outstanding completed gestures are capped, native disconnect failures preserve local cleanup, and JSON parser errors omit source data. Tests cover each correction plus color storage/wire mapping, history paging/retention/admission/flush/reopen, and rendered motion/reduced-motion/lifecycle behavior.

The palette sheet, phone/desktop history lists, saved-canvas view, and Lava profile dialog were visually inspected. Snapshot capture now applies the same fixed inspection frame to Huddle component previews as screen previews. Deep packaged signature verification and the embedded helper dry run pass. The updated Mac app was opened with the existing profile intact; live UI checks confirmed all six colors, a Lava preview, Cancel, and scrolling to the empty real-history section. The emulator APK was updated and launched. Emerald remains the user's saved color. Physical Mac↔Android radio verification remains outstanding.

## Orbital app icon

- [x] Create an emerald glass planet master with a quiet orbital ring, matching the app's visual identity.
- [x] Export Android adaptive/legacy/themed assets, desktop package/window icons, and iOS icon slots.
- [x] Validate masks/sizes/transparency and compile/package the requested platforms.

Master artwork is generated with the built-in image tool and copied into `MobileApp/branding/icons/`; platform sizes and masks are derived locally without a remote icon service.

Validation: the native exporter type-checks; 25 iOS slots map to correctly sized RGB PNGs without alpha; all five Android adaptive foregrounds fit the central 66 dp safe area; six PNG entries in the Windows ICO directory are valid. The full-size/platform-mask/48 px preview sheet was visually inspected. `/tmp/huddle-app-icon-validation.log` passes formatting/lint, 162 JVM tests, 85 Android host executions, Android assembly, and desktop packaging. The packaged Mac ICNS matches the generated asset byte-for-byte, the bundle's icon key resolves, and deep signature verification passes. The emulator APK was refreshed and launched, and the updated packaged Mac app opened successfully. iOS icon assets were validated without an iOS build.

## Perceptible live-wallpaper motion

The developer reports that the previous 48-second, low-opacity lens effect appears stationary. The replacement should visibly flow within the planet in about a second, inspired by the iPhone X live-wallpaper feel, while retaining the circular silhouette, palette choices, lifecycle pause, and reduced-motion behavior.

- [x] Replace the subtle overlay with clear internal fluid motion: a full-opacity, 32×32 texture mesh with opposing currents, deforming gel masses, and travelling light on a 12-second cycle. The display-paced draw clock updates at approximately 60 Hz on a 60 Hz display, without recomposing the surrounding screen.
- [x] Verify motion at the real 176 dp hero size with meaningful frame differences and a rendered animation artifact. The one-second perceptual test passes; the 352 px (2× density) capture changes 81.49% of sampled interior pixels above the RGB-sum threshold of 15. A 300-frame, 12-second real-renderer GIF and PNG sequence are under `MobileApp/shared/build/reports/orbital-motion/emerald-hero/`. Inspected the material sheet and frames at 0/1/3 seconds; removed hard gel-field alpha cutoffs before final validation.
- [x] Run scoped quality gates, visually inspect the motion, and refresh the app. `/tmp/huddle-fluid-motion-final.log` passed in 40 seconds: zero configured lint violations, 163 JVM tests, 153 Android host executions including 69 previews, Android assembly, shared JS/Wasm compilation, and desktop packaging. Deep bundle signature passed. Reopened the updated packaged Mac, observed changing hero appearances, and confirmed the full Nearby screen. Android was built but not reinstalled/launched for this correction; no physical radio behavior was newly verified.

## Temporary five-person desktop UI preview

User-authorized visual spoof: opt in for one desktop launch with `HUDDLE_NEARBY_DEMO=1`. The pure-screen fixture displays five fictional nearby people with different Orbital palettes, without a ViewModel, radios, or profile/history writes. Default launches retain real discovery. After `./gradlew :desktopApp:createDistributable`, run from `MobileApp/` with `HUDDLE_NEARBY_DEMO=1 ./desktopApp/build/compose/binaries/main/app/Huddle.app/Contents/MacOS/Huddle`; launch without the variable to return to normal.

- [x] Validate and visually inspect the temporary five-person demo. `/tmp/huddle-nearby-demo.log` passed in 43 seconds: configured Spotless/ktlint, 163 JVM tests, 154 Android host executions including 70 previews, zero test failures/errors/skips, Android assembly, and desktop packaging. The generated HuddleNearbyDemo PNG showed five named palettes in one row and empty history. The packaged opt-in app was launched; the `Huddle · Nearby demo` window and all five people were observed, then the full UI was raised and captured. This is simulated UI evidence, not physical nearby discovery.

## Nearby rail and orbiting people

User replaced the nearby grid with the always-present central identity planet, a compact top rail of live nearby planets, and smaller orbiting identities after tapping to invite. Pending invitations remain distinct from accepted drawing admission. The five-person demo now handles selections in memory without radios or persistence.

- [x] Implement the central hero, top rail, live small planets, and orbit placement. Small planets explicitly opt into motion and use a lighter mesh. Demo selections use a pure in-memory reducer; native invitations retain their existing admission rules.
- [x] Verify demo taps, retained central hero, history scrolling, small motion, and reduced motion. Four orbit UI tests and the explicit 40 dp live-texture test pass. Controlled-clock click assertions advance a frame before reading updated semantics.
- [x] Run scoped gates, inspect phone/desktop previews, and reopen the interactive demo. `/tmp/huddle-orbits-verified.log` passed in 42 seconds: configured lint, 168 JVM tests, 156 Android host executions including 72 previews, zero failures/errors/skips, Android assembly, shared JS/Wasm compilation, and desktop packaging. Inspected phone/desktop three-person orbit previews; corrected labels to remain outside the central planet. In the updated packaged demo, clicked Alex/Mia/Sam and observed their satellites moving around the persistent center, with all five live rail identities visible. Demo left open with three selected; Android was built only. No physical radio behavior was verified.

## Plain nearby identity row

User refinement: remove the nearby pill backgrounds and borders. Lay live 56 dp planets left to right, each centered above its name, with 12 dp gaps; retain the central hero and interactive orbits.

- [x] Render/inspect the plain icon/name row and refresh the demo with selected satellites. `/tmp/huddle-clean-nearby-rail.log` passed in 42 seconds: configured lint, 168 JVM and 156 Android host executions including 72 previews, zero failures/errors/skips, Android assembly, and desktop packaging. Phone/desktop previews show all five icons above centered names without backgrounds. Reopened the updated demo and selected Alex/Mia/Sam; the center and three pending orbiting identities remain visible. Android built only.

## Create huddle and pointer feedback

- [x] Show Create huddle after selecting a nearby identity; open the working canvas while preserving remote acceptance rules. Production hosts can start their existing invited activity and draw without admitting unaccepted people or archiving pending-only sessions.
- [x] Make the interactive demo support local strokes, brush controls, clearing, navigation, and ending a huddle without persistence. Only the simulated local identity is admitted; selected demo people remain pending.
- [x] Add hand cursors to enabled Huddle controls and verify UI, logic, previews, and scoped builds. `/tmp/huddle-create-huddle-final.log` passed in 16 seconds: zero configured lint issues, 176 JVM tests, 159 Android host executions including 72 previews, zero failures/errors/skips, Android assembly, shared JS/Wasm compilation, and desktop packaging. Phone/desktop selected-state previews show Create huddle. The full headless UI journey verifies create→draw→brush/tools→clear→leave; production tests cover preacceptance drawing, later snapshots, consent, and pending-only history exclusion. Refreshed the packaged demo and selected all five people; observed the title change to Create huddle. The Mac locked before the final native Create click, so runtime canvas opening was not observed in this pass. Demo remains open for manual use; Android built only.

## Approved expansive collaborative canvas implementation

The accepted plan expands Huddle into a shared creative space: independent cameras; Draw/Select/Hand/Add/Undo/Redo; ink, highlighter and whole-stroke eraser; editable text/notes/photos/shapes/frames; contextual transforms/grouping/layer order; shared reservations and safe undo; private drafts and accepted archives; PNG export; presence/Jump/Follow; Draw and Guess; templates/stickers/votes/timers/dice/file cards/replay. All remain offline, with native macOS/Android first and other source targets retained. Latest steering also requests the first profile/setup page on every fresh launch without deleting saved content.

- [x] CanvasDocument geometry, typed objects, commands, reservations, undo/redo, legacy compatibility and game reducers.
- [x] Responsive expansive CanvasWorkspace screen, complete tools/gestures/context editing and activity UI.
- [x] Versioned saved-work/draft models, media assets/import/export, schema upgrade and archive reopening.
- [x] Host-authoritative document sync, bounded snapshots/assets, presence and recipient-private games while preserving consent.
- [x] Native/demo app integration and per-launch profile setup.
- [x] Unit/UI/native-protocol/migration tests, scoped quality gates, phone/desktop visual inspection and desktop package regeneration.

GitHub delivery follows completed canvas validation. The developer explicitly authorized a public `VedPanse/Huddle` repository.

- [x] Create the public repository and push the complete validated canvas implementation.
- [x] Remove unused starter features and dependencies, preserve attribution and supported platform targets, then revalidate.
- [x] Push the cleanup as a separate follow-up commit.

Canvas validation: `/tmp/huddle-canvas-gates-4.log` passed Spotless/ktlint, 241 JVM tests, 213 Android host executions including 76 previews, Android debug assembly, shared JS/Wasm compilation, and desktop packaging in 57 seconds. Zero test failures/errors/skips. Actual phone, desktop, contextual editing and game PNGs were inspected. Photo tests cover existing/late peers, control-before-upload ordering, interrupted transfer retry and viewport cache paging; replay/export tests cover durable images outside the display cache. The fresh-launch profile regression preserves identity and saved work. Physical Android↔Mac radio interoperability remains unverified.

Starter cleanup validation: `/tmp/huddle-cleanup-gates-3.log` passed in 17 seconds: Spotless/ktlint, 201 JVM tests, 133 Android host executions including 26 Huddle previews, Android debug assembly, shared and app JS/Wasm compilation, actual shared iOS source metadata compilation, and desktop packaging. Zero failures/errors/skips. Retired-feature tests and 50 unrelated previews were removed; Huddle/canvas/nearby/core checks remain, with new bootstrap and reconnect UI regressions. The public initial implementation is commit `3937d3a`; the separate cleanup preserves the v4 schema exactly, raw legacy tables, native Nearby adapters, platform targets, FileKit initialization, icons, fonts and LICENSE. Missing migrations now fail rather than deleting data. SQLite migrations use the official common suspend API, and shared JVM tests explicitly declare their native graphics runtime.

The debug APK shrank from 39,278,327 to 24,594,119 bytes (37% smaller). Fresh phone/desktop PNGs were inspected again, and the packaged Mac app passed deep strict signature verification. Physical Android↔Mac radio testing and a full iOS app build remain outside this validation.

## iPhone nearby adapter

The requested physical iPhone transport now uses the same pinned Google Nearby Swift SDK as macOS, with explicit BLE-only advertising, discovery and requests. There is no shared-network requirement or LAN fallback. Swift owns the SDK lifecycle; the existing Kotlin repository retains profile exchange, invitation admission, canonical canvas/game synchronization and local storage. The iOS simulator explicitly reports sharing unsupported. iOS media import/export remains unsupported.

Bluetooth consent is lazy and uses the existing permission contract, with Settings recovery. A separate native state monitor detects Bluetooth off/denied/unsupported rather than relying on the SDK's optimistic start completion. The callback adapter bounds events, serializes commands with deadlines, clones buffers and preserves genuine cancellation. Terminal transport errors leave the collector alive to process disconnections. Both Apple adapters disconnect on failed byte delivery so the existing reconnect/snapshot path pauses stale editing. Delayed iPhone connection callbacks cannot mutate a replacement session.

Validation on November 28, 2026: the signed physical-iPhone Xcode build succeeded using the configured development team and stable bundle ID. `/tmp/huddle-ios-quality.log` passed in 57 seconds: Spotless/ktlint, 215 JVM tests, 147 Android host executions (including 26 previews), Android assembly, shared JS/Wasm compilation, actual iOS source metadata compilation and desktop packaging. Fourteen new transport tests include four collector recovery scenarios using the real BackgroundExecutor. Zero failures/errors/skips. Actual phone/desktop canvas PNGs were inspected; the packaged Mac passed deep strict signature verification.

The signed device app was installed and launched. Physical iPhone↔Mac profiles appeared in both directions, an iPhone-hosted invitation was accepted on Mac, and the user confirmed iPhone drawing appeared correctly on Mac. A three-second curve replayed over about twelve seconds, so the first live performance test did not pass. Preview traffic is now limited to 16 sampled points/2 KiB/five updates per second; presence and lease traffic are reduced, and iPhone sends await delivery to avoid stale SDK queues. Completed strokes retain their original geometry. Updated hardware latency, bidirectional visual confirmation, network-disabled and recovery checks remain open. Setup and the test procedure are documented in `MobileApp/IOS_NEARBY.md`.

The responsiveness and plain-button-label update passed `/tmp/huddle-responsive-quality.log` in 53 seconds: zero configured lint issues, 221 JVM tests, 153 Android host executions including 26 previews, Android assembly, shared JS/Wasm compilation, actual iOS metadata compilation and Mac packaging. Four codec tests and two bridge traffic regressions cover 3-second host/client gestures, 2 KiB/16-point limits, immediate clearing, compact host relay with endpoint-derived identity and exact canonical 2,048-point geometry. All tests pass with zero failures/errors/skips. The final signed device build passed, was installed/launched again, and the updated Mac reopened with plain Save profile text. Profile/room phone PNGs were inspected; the Mac package signature passes. The previous accepted session was left normally before refreshing the apps.

The user then reported that the new three-second curve test was nearly in sync, with Mac under one second behind. The retest requested iPhone Wi-Fi/mobile data off and Bluetooth on; settings were not independently inspected. Actual new phone strokes and presence were observed in the Mac canvas. This establishes a qualitative improvement on the tested pair, not a guaranteed latency or frame rate. Reconnect/range/sustained-session acceptance remains open.

## Approved dark Freeform canvas refinement

- [x] Follow the final desktop Freeform composition: collapsible huddles sidebar, compact top tools, small bottom-centered drawing capsule and private zoom.
- [x] Use a plain black board without grid, soft backdrop frost, neutral tint and faint borders; disable optical refraction, sheen and lens lighting.
- [x] Preserve every existing feature, real history/participants, typed state/events, immediate tool selection and reservation release when leaving Select.
- [x] Finish scoped checks and inspect the updated phone/desktop/tablet/short-screen/read-only/game and empty-board captures.

Robolectric lacks the native RuntimeShader-effect binding. Android screenshots exercise the genuine API-32 blur/tint material, while native Skia tests/captures exercise the production frosted effect and changing live backdrops. Production code has no inspection-mode effect bypass.

Final visual-pass validation: `/tmp/huddle-frost-final.log` passes in 36 seconds with zero configured Spotless/ktlint violations, 230 JVM tests and 158 Android host executions including 30 previews; no test failures, errors or skips. Android assembly, shared JS/Wasm compilation, actual iOS source metadata compilation and Mac packaging pass. Native Skia captures cover desktop, phone, an empty desktop and the active game. The game capture additionally checks accepted ink pixels; a separate live-backdrop test verifies the frosted surface samples changing content. Sidebar toggle/history routing, small-screen tool/settings access, read-only behavior and reservation release are covered. Updated screenshots and current game ink were inspected. The debug APK is 25,345,921 bytes. Physical transport behavior remains the earlier hardware acceptance boundary.

## Contest parity and submission audit

- [x] Audit original plans, current implementation and the 2026/2027 official contest rules; record a prioritized platform/checklist in `CONTEST_TODO.md`.
- [x] Complete iOS and browser media/profile implementation, promote private-canvas entry, prepare reproducible shared-source evidence and draft submission materials.
- [x] Validate the implementation and update the checklist with precise source versus hardware evidence.

The rich canvas, persistence/replay, templates/widgets and selected Draw & Guess game are present. Lost Together was an alternative, not another required game. iOS/browser codec stubs and browser downloads are being replaced; native Windows/Linux and browser nearby adapters remain unsupported. The current rules require two platforms, a comprehensive launch/readme and a roughly 300-word essay; a short screencast is encouraged.

Contest-parity validation: `/tmp/huddle-contest-gates.log` passed in 1m24s with zero configured lint violations, 231 JVM tests, 160 Android host executions including 32 previews, 133 JS and 133 Wasm browser tests, and nine selected iOS simulator tests. Zero failures/errors/skips. Android assembly, iOS metadata/JS/Wasm compilation and desktop packaging passed; the Mac package passes deep strict signature verification. Actual phone/desktop unsupported-nearby screens show the immediate private-canvas action. Source accounting, all-target launch instructions, a four-minute demo script and the essay project section are prepared. Hardware/provider acceptance, the personal essay introduction/final 300-word edit, the actual recording and the remaining product/platform work stay open in `CONTEST_TODO.md`.

## Kotlin conventions and responsibility cleanup

- [x] Remove all five blanket lint opt-outs and enforce the official profile, explicit imports, naming/comment rules and 140-character lines. Keep only the annotated-Compose naming exception.
- [x] Separate peer channels, invitations/checkpoints/client admission, canvas game/media/transient state, editor gestures/object commands/reconciliation, runtime checkpoint journals and Mac IPC responsibilities.
- [x] Separate UI glyphs/controls/panels, state/events and previews; apply platform source suffixes and idiomatic factory naming without changing application behavior.
- [x] Verify effective lint with a fresh-process negative probe, rerun scoped gates and compare the actual rendered screens.

`/tmp/huddle-conventions-gates-final-2.log` passed in one minute with strict Spotless, 231 JVM tests, 160 Android host executions including 32 previews, 133 JS browser tests and 133 Wasm browser tests; no failures/errors/skips. Android assembly, shared JS/Wasm/iOS metadata compilation, desktop packaging, Mac signature verification and Swift wrapper parsing passed. All 32 current previews are byte-identical to the earlier captures; desktop/phone PNGs were also inspected. All 277 authored Kotlin/Gradle files have no lines over 140 characters or wildcard imports; no source-level ktlint suppressions were added. The source-sharing report was regenerated. Hardware/provider acceptance and submission work remain unchecked in the current contest checklist.


## Remaining contest work — active implementation

User request: keep `CONTEST_TODO.md` limited to unfinished work and implement its remaining software tasks. Existing product features and evidence stay intact.

- [x] Add file-action progress, cancellation and safe explicit retry to the existing canvas, with stale-action/context and external-save boundaries.
- [x] Add browser installation/application caching and validate actual JS/Wasm offline reload and persisted local work.
- [x] Audit native/browser nearby portability against the pinned SDK and actual platform APIs; preserve honest capability reporting.
- [x] Complete the essay from supplied personal facts, bundled-attribution/source review and fresh-checkout verification; remaining entrant artwork declarations stay explicit.
- [x] Run scoped gates and inspect affected phone/desktop renders; move completed items out of the current TODO.

Root owns UI state/events/resources, repository save guards, Gradle, shared integration and validation. Parallel owners handle file-action runtime/tests, browser assets/cache/testing scripts, and native portability/attribution. No new persisted model or feature screen is needed. Physical-device and destination-host checks remain open until observed on those hosts.


Contest essay completed from the entrant's supplied facts: UCSD senior, Mathematics–Computer Science and Data Science double major, Kotlin since 2019, Advent of Code/JetBrains Black Box Cup/ICPC SoCal and prior KMP contest participation, Huddle begun November 20, 2026. `CONTEST_ESSAY.md` contains exactly 300 whitespace-separated words and discloses starter-kit/AI assistance. Age 21 was supplied for eligibility; remaining official entrant declarations and manual submission are not inferred from the essay.

The file-action coordinator has one active request and one safe retry, owner-context checks, stale-view/generation guards and an irreversible save/insert boundary. Native choosers finish before another can open. Private local canvases enable their existing media actions without admitting a nearby peer. UI remains state/events only.

Browser production distributions now include a manifest and complete integrity-checked static caching, bounded same-version repair, safe waiting updates and transient setup feedback. Ten Node tests and four real Chromium application/worker runs pass. Both actual app backends retain Room v4/profile/photo/document bytes after stopping HTTP completely; online/offline exports are byte-identical. The new `MobileApp/BROWSER_OFFLINE.md` records reproducible commands, headless accessibility gaps and the intermittent Wasm post-export capture issue without claiming full browser visual acceptance.

Fresh-source validation passes Android assembly, strict lint, both browser distributions, iOS metadata and Mac packaging in 2m39s. The fresh Mac package launches and opens the accepted archive. The final core gate passes in 28s with 248 JVM and 140 Android host tests; the separate preview run records 36 previews. Shared JS/Wasm compilation, 144 tests per browser backend and six selected native destination tests pass. Physical DeviceHub tests cover iPhone profile/photo import, shared annotation observed on Mac, Files cancel/retry/save/Replace, PNG export and archive reopening after restart. `MobileApp/IOS_NEARBY.md` records the original non-reproduced no-picker report, the corrected diagnostic crash and the limits of these observations.

`MobileApp/NEARBY_PORTABILITY.md` records the actual pinned Windows/Linux SDK gaps and browser radio constraints. Unsupported capabilities remain unchanged. `THIRD_PARTY_NOTICES.md` preserves missing font/runtime/native notices, and `SHARED_CODE_REPORT.md` uses the unchanged counting method. Earlier Orbital reference provenance, real Android/three-device/other-host acceptance and manual contest delivery remain unfinished.
