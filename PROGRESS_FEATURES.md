# Huddle — Implementation Progress

## December 3 live huddle messages

Open **People → Messages** in a shared canvas. HDL13 lets admitted participants send up to 500 characters per message. The host identifies the sender from the admitted connection. Each participant holds the latest 64 messages in memory while in that huddle. Update the participating apps together.

On Ubuntu ARM64, two installed copies of Huddle on independent virtual BlueZ controllers exchanged messages with both panels open. Both showed the same authors, text and order. Each process had only a disabled loopback interface. After leaving, inviting the same guest again and restarting the saved board, both message panels were empty. This exercise caught a stale message list in the shared canvas projection. A regression now covers updates while the document stays unchanged.

The rebuilt Debian installer explicitly selects the desktop Java runtime. Launching the installed app from an unrelated directory previously selected the Bluetooth helper’s smaller runtime and failed to load Swing. Linux CI now exercises the installed launcher. Local validation passed 982 JVM tests and 584 Android host tests. The Android debug APK and signed Apple builds succeeded. The updated app was installed on the Mac, iPhone and iPad. Physical Android installation and cross-platform message delivery still need hardware verification.

## December 3 contest entry declarations

The entrant confirmed that he meets the eligibility criteria, created Huddle specifically for this contest, and holds the required submission rights after reviewing sections 1 and 3 of the [official rules](https://kotlinconf.com/contest-rules/). The submission form is still pending.

## December 3 Windows and Linux offline nearby

The desktop build packages a native Bluetooth helper for WinRT and BlueZ, plus its Python runtime and Google's UKEY2 implementation. The JVM starts it through the existing Nearby transport boundary. Profile validation, invitations, canvas synchronization, games and storage remain in shared Kotlin.

On Ubuntu 24.04 ARM64 with IP networking disabled, the packaged app saved a profile, opened a private canvas and reopened a saved drawing. Two production app instances using different profiles and virtual controllers found each other. The guest declined the first invitation and accepted the second. Each participant drew a different stroke, both canvases showed both strokes, and the host exported the shared drawing to a 1310 × 707 PNG through the native file chooser. The Debian package installed successfully. Two helper processes on separate virtual Bluetooth controllers discovered a Huddle announcement, approved the connection and exchanged 512-byte payloads with terminal receipts. This ran on BlueZ 5.72 and 5.84. The desktop UKEY2 implementation also exchanged encrypted records with the C++ implementation used by the Apple helper in both connection roles.

The Windows provider has contract tests. A Windows installation with a physical Bluetooth adapter and physical Linux, Apple and Android pairings still need acceptance. [Transport evidence and remaining checks](MobileApp/NEARBY_PORTABILITY.md)

## December 3 Bluetooth handwriting and recovery

The three-device trace captured a guest canvas operation waiting 27.755 seconds to start sending. Another took 29.416 seconds from enqueue to terminal native delivery. At 02:09 the iPad crashed during Bluetooth socket teardown and the Mac lost the second of its two recovery voters.

HDL12 sends sampled ink in a compact binary packet and can deliver the final sampled outline with its finish marker in one frame. Each peer gets opportunities to send fresh ink while reliable work is pending. Already queued, consecutive ink additions by the same admitted artist can share a durable vote. Each stroke keeps its exact geometry, revision, acknowledgement and undo history. Debug builds record first local and remote paint times for paired measurements.

In the three-device virtual replay, the writer submitted 36 strokes in one minute with a 250 ms terminal receipt delay per frame plus a 10 KB/s link. Both observers received previews for all 36. The 95th percentile time to first visible state was 1.018 seconds on the host and 1.519 seconds on the relayed guest. After the final lift the host took another 92.753 seconds to reach the full document, and the relayed guest took 110.153 seconds. All final ink matched the original points exactly. The full functional run passed 938 JVM tests and 558 Android host checks, and the Android debug APK assembled. Physical latency and sustained stability remain open.

A paired physical GATT capture recorded a 70 ms mark whose preview was lost between send slots. Its first appearance on Mac was about 23.5 s later, after six later marks. The iPad’s Bluetooth system service also restarted during the trial. Huddle survived this reset with the socket cleanup fix. The last stroke reached the Mac as a preview and appeared in the iPad’s durable recovery checkpoint. Its confirmation on the Mac was unverified.

The follow-up build preserves final sampled outlines in pen-up order and lets a peer finish transferring a recovery checkpoint while it is making progress. In the earlier trace, a transfer took 12.6 s and a competing election could start after 6 s. The single recovery notice now explains when another participant must reopen the huddle or the devices are choosing a host. It initially linked to **Save a copy…**. The current build offers **Continue in a private copy** when the device has verified it lacks a majority and can create a local branch.

The updated Mac and iPad negotiated encrypted Bluetooth LE L2CAP. In two bursts of six Device Hub strokes on a fresh canvas, all 12 appeared in writer order and reached canonical paint on Mac. For the eight that the iPad painted before or near pen-up, estimated cross-device first visibility was 364 ms median and 555 ms at the 95th percentile. The Mac displayed all 12 confirmed strokes approximately 401 ms after the final lift. The earlier L2CAP build had shown four strokes out of order in a twelve-stroke trial. A sustained Apple Pencil session, mixed Android session and independent clock calibration remain outstanding. The experimental socket mode is opt-in per process.

The integrated run passed 949 JVM tests and 566 Android host checks. The final three-device synthetic replay delivered 36 of 36 previews on both observers, with first-visibility p95 of 1.017 s and 1.509 s. Their full-document catch-up took 94.497 s and 111.323 s after the last lift under that deliberately slow link. The final Android and signed Apple builds succeeded. Installed on Mac, iPad, iPhone and the Android emulator. Phone and desktop recovery-notice previews were rendered and inspected.

### Handwriting continuity and participant departure

A three-device regression reproduced the iPad “Nascar” report by delaying vote acknowledgements after the first letter. The old host projection dropped the remaining five letters 5.4–6.4 seconds into the test. The same regression now keeps all six visible on the host and the other observer across a six-second confirmation delay. It verifies stroke order and full geometry after confirmation. The temporary pen-up geometry still expires at five seconds. The handoff uses the admitted, queued edit and a bounded display outline tied to the observer’s current admission.

The entrant repeated the test with Mac hosting and iPad drawing. Both Mac and iPhone still lost the last letters on the first fix. Delaying the original iPad Add before it reached the host reproduced that second gap. On the earlier code, one test left only the first letter visible and another lost a long stroke on a serial link with zero injected drops. The sender now queues the exact operation and sends a small, admission-bound outline that can pass it between frames. The host can relay the outline immediately. Tests check every observed editor state for vanished, duplicated, reordered or shortened strokes before checking the final full geometry. The ink codec preserves all Pencil coordinates on the reliable path.

Previously, choosing Leave as the host ended a three-person canvas. Now the host drains queued work and withdraws, allowing the remaining majority to elect a successor. Tests exercise voluntary departure and process exit from the host and guest roles, strokes saved by both survivors, a disconnect during departure, and an isolated follower reporting one available voter out of two. Another regression drops the acknowledgement from a follower that saved a stroke, then removes the faster voter. A single retry of the receipt for the original proposal lets the surviving pair continue without repeating its stroke payload. A device without a majority can explicitly continue in a private copy.

The full validation run passed 964 JVM tests and 573 Android host tests. A follow-up four-device regression also passed: after the host left, each of the three remaining participants saved another stroke and all three retained the same canvas. The signed build was installed on the Mac, iPad Air and iPhone 17 Pro Max. The Mac shared-code digest matched the distribution and each mobile installation URL matched its device inventory. On the deliberately constrained 36-stroke serial-link model, both observers saw all 36 strokes. The 95th percentile first appearance was 0.859 seconds at the host and 1.397 seconds at the other observer. Final durable convergence took 110.867 and 126.512 seconds respectively after the final lift. The slow-link backlog and physical sustained-writing acceptance remain open.

The subsequent Mac-hosted handwriting regression and full JVM suite passed (972 tests). The Android host suite and debug assembly passed, and the waiting-room previews were rendered at phone and desktop widths. On the same deliberately constrained 36-stroke link, the revised protocol delivered all strokes to both peers. The 95th percentile first appearance was 1.576 seconds on the host and 2.467 seconds on the observer. Final convergence was 99.380 and 116.788 seconds after pen-up. This measures a simulated saturated link. First appearance was slower and durable convergence faster than in the previous replay. The revised build was installed and verified on Mac, iPad Air and iPhone 17 Pro Max. The Android debug assembly passed. The entrant confirmed that drawing lag was resolved on the updated devices. Physical host-departure verification remains open.

## December 3 ruler and nearby session diagnostics

The ruler is a local straightedge with two-finger placement and rotation, a degree dial and snapping along either edge with an ink tool. The iOS socket adapter disables the accessory connection alert options when Huddle is in the background. Debug builds trace invitation presentation, packet queue and handling times, ink rendering, canonical confirmation and recovery voter counts. See the [paired capture procedure](MobileApp/IOS_NEARBY.md#capturing-an-intermittent-session-delay). The recurrent retry and reported ink and invitation delays still require a timed reproduction.

The JVM suite passed 919 tests and the Android host suite passed 623 executions. The ruler tablet snapshot was inspected. Android, macOS and physical iOS builds succeeded. Matching updates were installed on the Mac, iPad, iPhone and Android emulator.

## December 3 canvas menus and shared names

The canvas has a camera-aligned dot grid, contextual object menus and inline text entry. The title menu accepts a shared huddle name. HDL10 carries accepted names to admitted peers, checkpoints, replay and reconnect snapshots. Conflicting renames cannot silently overwrite the accepted name. Verified with the JVM suite, Android host tests and screenshot rendering, Android debug assembly, macOS packaging and iOS arm64 compilation. Physical cross-device rename and sustained Pencil latency remain unmeasured on this build.

## December 2 HDL9 reconnect retest

Apple adapters now correlate failed outgoing transfers with the active payload and endpoint, ignore duplicate disconnect callbacks and scope connection errors to their peer. A previously admitted guest can resume with its retained credential on host rediscovery. Ending a room normally clears its state without setting an error. Desktop packaging tracks the native helper as an input. The full JVM suite passed (882 tests), followed by focused graceful-end assertions.

> Current contest backlog: [CONTEST_ACCEPTANCE.md](CONTEST_ACCEPTANCE.md). Open checks are listed at the top. Completed implementation and validation are recorded here and in the current canvas/platform documentation; earlier milestone statements are historical.

Current implementation: Android, macOS and physical iPhone have native nearby adapters without internet or a shared Wi-Fi/hotspot. The rich canvas, selected Draw & Guess game, media, persistence and replay are implemented; current platform parity and physical acceptance are tracked in `CONTEST_ACCEPTANCE.md`. UI, domain rules, persistence and native transport remain separate. Earlier limited-scope milestones below are historical.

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

## Browser, icon and desktop-host completion

User request: implement the remaining contest work. Icon work is assigned to the user's separate agent and excluded from this change. Existing screens/models are reused; no stored-model or screen scaffolding is needed.

- [x] Restore browser main-scene accessibility after modal dismissal, with semantic and keyboard regressions.
- [x] Replace profile setup/editing popups with a dedicated black page, preserving identity, media, colors, save/cancel and keyboard behavior; match the name-field and Save pill shape.
- [x] Reproduce and resolve or isolate Wasm post-export repaint behavior using compositor evidence and an interactive rendering configuration.
- [ ] Add group-specific archive history and fresh-session restart before sending new invitations.
- [ ] Validate desktop local tests, packaged-runtime startup and captured UI on Windows/Linux CI hosts; retain honest unsupported native-radio states.
- [ ] Run scoped gates once changes are integrated, inspect real renders and keep only unfinished items in `CONTEST_TODO.md`.

Independent owners handle the web-only modal/a11y implementation and Wasm rendering regression. Root owns Gradle, CI, shared integration/resources and validation. Browser runs are serialized to avoid interference between owned Chrome instances; Gradle remains orchestrator-only.

The profile-page milestone passes strict lint, 252 JVM tests, 140 normal Android host tests, Android assembly, JS/Wasm distributions and Mac packaging. The separate recording run includes 39 current previews; actual phone/desktop/short-large-text profile PNGs were inspected. Profile setup uses no dialog or underlying Nearby composition. Its pure state/events remain owned by Huddle; the generated unused ViewModel/DI adapter was removed. The name field and Save button use the same 28 dp action-shape token.

Actual JS/Wasm keyboard and Room checks pass without coordinate fallbacks: full-page profile bounds, initial keyboard Save, Edit/Cancel/Escape/reopen, main control activation, named/modal Note semantics, hidden background controls, 48 Tab/Shift+Tab steps, a keyboard-saved real note, and unchanged profile identity/work after reload. The test waits for recomposed text semantics before Tab; an unnecessary focus-preservation workaround was removed after tracing that test race. The entrant subsequently cancelled the web platform; browser integration/CI is no longer planned.

The unchanged Wasm export build was verified with Chrome 158 on Apple M5/ANGLE Metal and Chrome-for-Testing 156 headless-shell. The note/photo/ink remain visible across export, dismissal, idle, hover and resize; the original offline harness also passes. No production renderer fault was reproduced, so no speculative renderer change was added. Reports and reproducible commands are in `MobileApp/BROWSER_OFFLINE.md`.


## Approved cursive h app icon

The user selected the shared-doodle concept, requested its cream stroke become a cursive lowercase h, and approved that refinement for every platform. The exact approved render and prompts are retained in `MobileApp/branding/icons/`; a reproducible mechanical preparation/export pipeline generates Android adaptive/legacy/themed, iPhone/iPad/App Store, macOS/Windows/Linux, desktop-window, browser and iOS launch-logo assets. The gray presentation border is excluded. Earlier artwork/provenance and in-app Orbital identities remain preserved.

Native asset checks pass all 25 iOS mappings, 15 Android PNGs and adaptive safe bounds, three web icons, three transparent launch-logo sizes, six ICO frames, decoded ICNS and desktop resource equality. Small-size/masked and monochrome renders were inspected. `/tmp/huddle-cursive-gates.log` passes strict lint, 248 JVM tests, 140 Android host tests, preview generation, Android assembly and desktop packaging; `/tmp/huddle-cursive-final-assets.log` passes final Android resources and both production web distributions. Packaged Mac and web resources match the selected exports, and Mac signature verification passes. No iOS build, device installation or Windows/Linux destination packaging was performed.


## Huddle native launch branding

The iPhone launch screen now uses dedicated `HuddleLaunchIcon` and `HuddleLaunchBackground` assets in Info.plist, replacing the generic starter resource names and its light/purple backgrounds. The approved cursive h renders at the existing 120 pt size over black in both appearances; regeneration retains the new paths. Android already uses the Huddle launcher icon as its system splash; desktop/web have no separate starter splash. Native `actool` compilation passes for iPhone/iPad, `assetutil` confirms the three 120/240/360 px image renditions, plist references resolve, and the actual launch-logo PNG was inspected. No Kotlin/application runtime behavior changed. The current installed iPhone has not been rebuilt/reinstalled or its cold launch observed in this pass.


The user subsequently requested installation on the connected physical iPhone. The signed Debug build succeeded (`/tmp/huddle-cursive-device-build.log`) and `devicectl` installed it as an update under the unchanged `com.kotlinfoundation.koko` bundle ID on the iPhone 17 Pro Max. The built plist explicitly references `HuddleLaunchIcon` and `HuddleLaunchBackground`. No uninstall or data reset was performed.


## Visible iPhone launch icon

At the user's request, the native iPhone ContentView keeps the Huddle icon on black for two seconds while Compose loads underneath. The delay suspends asynchronously, respects cancellation and hides the covered content from accessibility until revealed. It runs once per ContentView creation and does not replay for ordinary foreground transitions. The signed physical-device build passes (`/tmp/huddle-launch-hold-build.log`).


## Drawn together iPhone startup

The user chose the Drawn together GIF preview. The native iPhone startup overlay plays its draw-in and final hold once over 2.5 seconds while Compose loads underneath, then reveals the app. GIF data is local in the asset catalog, frames are downsampled before decoding (50×240×240 pixels), and the view releases them on dismissal. Cancellation and underlying accessibility hiding remain intact; Reduce Motion uses a static logo and short hold. The signed device build passes (`/tmp/huddle-drawn-startup-build.log`), and assetutil confirms the animation is included in the built catalog.


## Common startup animation and Huddle wordmark

User correction: startup animation and its Huddle text must be common code on every platform. `root/HuddleStartup.kt` in shared commonMain now wraps the shared App entry point used by Android, iOS, desktop and web. It renders the chosen Drawn together frames with a centered cream Huddle wordmark beneath, plays once for 2.5 seconds, and honors Compose motion scaling with a short static hold for reduced motion. Interactive app content starts only after startup; recomposition does not replay it. The Swift-only animation/player and iOS GIF data asset have been removed; ContentView only hosts the common controller. Native OS launch screens remain static until shared UI starts.

The selected GIF is preserved in branding concepts and mechanically exported by `scripts/export_huddle_startup.swift` into one common 50-frame PNG atlas. Decoded image bounds are 2400×1200 (about 12 MB), with no platform GIF decoder. Common controlled-clock UI tests verify the wordmark, delayed content, one-shot behavior and reduced motion. Actual phone/desktop/final/mid-animation PNGs were inspected. `/tmp/huddle-shared-startup-gates.log` passed strict formatting/lint, 258 JVM tests, 181 Android host executions including previews, Android assembly, shared JS/Wasm compilation, desktop packaging and both browser production distributions in 1m40s, with zero failures/errors/skips. Both browser distributions contain the exact atlas bytes and the Mac package signature verifies. The signed physical-iPhone build passes (`/tmp/huddle-shared-startup-device.log`) and includes the common atlas.


## Contest acceptance preparation — contest-readiness chat

- [x] Prepare `CONTEST_ACCEPTANCE.md` with an explicit blank run record, Android/Mac host-role checks, decline/admission boundaries, media cancellation/retry, recovery, archive reopening and a three-device 15-minute sequence.
- [x] Define reproducible visual drawing-delay measurements using both displays in a single camera frame, separate first-preview and completed-stroke measurements, and recorded sample counts/uncertainty.
- [x] Link the worksheet from `CONTEST_DEMO.md` and `CONTEST_TODO.md`; correct stale demo wording about browser offline-reload evidence.

Preparation is complete; no physical acceptance, recording, artwork rights or entrant declarations were inferred. The corresponding TODOs remain open and this chat's preparation claim is released. Existing implementation/icon claims and working edits were preserved. Local Markdown link targets and the 300-word essay were checked. `spotlessCheck` was run after each edit batch; the first two runs fail on existing formatting in the other chat's active shared Kotlin work (`NearbyGroupStart.kt` and additional shared files). Logs: `/tmp/huddle-readiness-lint-claim.log` and `/tmp/huddle-readiness-lint-worksheet.log`. Final lint result is reported separately; no product code was changed here.

The entrant subsequently confirmed that earlier Orbital texture/reference images also came from ChatGPT. `THIRD_PARTY_NOTICES.md` records that source statement and the exact bundled emerald texture SHA-256, separately from the new icon generation record. Original prompts/inputs were not supplied; redistribution declarations remain open rather than inferred. The acceptance/demo local links resolve and the unchanged essay contains exactly 300 whitespace-separated words. Final preparation lint and the post-provenance lint were run; the preparation run still reports formatting violations in the other chat's active Kotlin work. Logs: `/tmp/huddle-readiness-lint-final.log` and `/tmp/huddle-readiness-lint-provenance.log`.


## Icon TODO completion audit — contest-readiness chat

- [x] Independently audit the already implemented, user-approved cursive-h icon replacement and remove its stale unfinished TODO.

The approved master SHA-256 matches `generation.json`. Read-only ImageIO validation passes 25 iOS mappings with opaque icons, all 15 Android exports and adaptive safe radii (30.70–31.16 dp), three opaque browser icons, three transparent HuddleLaunchIcon sizes, six Windows ICO sizes and equality of the desktop window icon/master. Platform entry points reference those exports, and the actual masked 24–64 px readability sheet was inspected. Existing `/tmp/huddle-cursive-gates.log` and `/tmp/huddle-cursive-final-assets.log` both record successful build gates; no new asset generation, installation or device acceptance is claimed. Existing artwork and the other chat's Kotlin edits were preserved.

`spotlessCheck` ran after claiming the item and again after this completion update. The claim run fails on existing formatting in the other chat's active shared Kotlin files; the final result is in `/tmp/huddle-icon-audit-lint-final.log`. Asset verification passes independently of that current repository-wide lint status.

## Research-backed conventions pass — November 28, 2026

The official contest rubric and Kotlin, KMP, Google review/coroutine/Compose and Swift/Apple API-design
sources are linked in `MobileApp/CODING_CONVENTIONS.md`. The published convention category is 20%; no
public subweights, formatter-to-grade conversion or Google/Apple senior-level scoring formula was found
in those sources. The checklist is an engineering interpretation, not a promise of full marks.

Changes preserve app behavior: the retained drawing gesture queue moved from `HuddleViewModel` into
`HuddleStrokeController`, with the same 64-slot channel, 32-pending-gesture admission bound, monotonic
40 ms sampling throttle, generation checks, UNDISPATCHED completed sends and lifecycle close order.
Constructor forwarding now uses named arguments. Strict formatting was applied without weakening rules.
The existing nearby repository and canvas bridge already delegate cohesive responsibilities; they were
not split by an arbitrary line-count threshold.

`AiGuidelines/` now has an authority map and current Huddle technical/product guidance. Removed starter
cloud/paywall flows are explicitly inactive; older PRD/UI exploration and the earlier code review are
clearly historical. `MobileApp/README.md` now describes Huddle and points to current launch instructions.
Existing unrelated group/browser/icon work in the checkout was preserved.

Validation initially exposed seven stale test expectations in ongoing group work. Three rollback cases
now assert complete default bridge reset rather than interpreting `ready` as admission. The second-game
rejection checks canvas error state and unchanged game projections rather than expecting a failed Result.
Three JVM ViewModel cases follow the existing selection → group page → explicit Start flow and assert
that selection/opening sends no invitation. Production admission/game behavior was not changed to make
those tests pass.

Validation from `MobileApp/`, one Gradle invocation at a time:

- `./scripts/check_env.sh --phase getting-started`: Java/SDK available; no cloud keys required.
- `./gradlew spotlessApply`: passed after manually wrapping non-autofixable long expressions.
- `./gradlew spotlessCheck :shared:jvmTest :shared:testAndroidHostTest :androidApp:assembleDebug :shared:compileKotlinWasmJs :shared:compileKotlinJs :desktopApp:createDistributable`: passed in 26 seconds, 274 JVM and 156 normal Android host executions, zero failures/errors/skips. Some valid outputs were cached/up to date. Log: `/tmp/huddle-conventions-gates-final.log`.
- With local Chrome and `-Phuddle.webTests=true`, strict lint, `:shared:recordRoborazziAndroidHostTest`, `:shared:jsBrowserTest` and `:shared:wasmJsBrowserTest` passed in 24 seconds. Each browser backend reports 160 tests; 46 previews were recorded. Preview executions are not added to the normal host count. Log: `/tmp/huddle-conventions-previews-browser.log`.
- Actual phone/desktop canvas and group PNGs were inspected. Existing local PNGs, including the canvas captures, match their pre-pass hashes; four group previews were newly recorded. PNGs remain local artifacts.
- `git diff --check` passes. No schema, dependency-version or wire-format changes were made by this pass.

The existing deprecation warnings remain (Compose test APIs and Gradle compatibility). No routine iOS
build/test or new physical radio/picker acceptance was performed. Browser unit/media checks do not
replace the separate whole-application browser acceptance work. Tests overlap between targets and are
execution counts, not unique specifications. This pass supports convention alignment and refactor
regression safety, not a numerical contest grade.


## Native-only platform scope — November 28, 2026

At the entrant’s explicit request, the web application and both JS/Wasm targets are retired. Browser UI/nearby/offline acceptance work is cancelled. Earlier browser validation entries in this log are historical; `MobileApp/BROWSER_OFFLINE.md` and its reproduction tooling have been removed with the platform.

The cleanup removes the web module, shared browser adapters/tests, SQLite worker, npm dependencies, experimental flags and browser CI. The JVM theme moves from the former desktop/browser source set into `jvmMain`; bounded file access is common native code. Native dialogs call Material directly after removal of the browser-only presentation extension. Scaffolding, asset export, instructions and source accounting target Android, iOS and JVM desktop. Existing database v4 records/migrations, identity, media and no-internet nearby boundaries remain intact. Native validation is in progress.

## detekt/Qodana workflow and standing manual-review preference — November 28, 2026

Added isolated, SHA-256-verified CLI launchers `MobileApp/scripts/run_detekt.sh` and
`MobileApp/scripts/run_qodana.sh`, minimal detekt configuration and local Qodana Community configuration.
The app's Kotlin/Compose/AGP/Gradle pins and runtime dependencies were not changed. Qodana CLI is pinned
2026.3.1; the resolved native engine in this run was QDJVM-263.8362 (distribution 263.8362.39).
It imports the actual Gradle project. Its engine/cache/reports are kept under ignored `MobileApp/build/`;
no inherited QODANA_TOKEN, cloud setup/upload, baseline or auto-fixes are used.

The `run-quality-gates` skill was updated in both discovery locations, alongside `AGENTS.md`, README,
the skill index and `MobileApp/CODING_CONVENTIONS.md`. Standing user preference: automated checks first;
a manual source/diff review follows when requested, after checks pass. Failed/blocked automation remains
explicit, and any early manual inspection is provisional. Installing the workflow is not itself a
manual source review. The separate on-demand `.github/workflows/code_quality_audit.yml` retains reports
even when the audits fail; remote CI was not dispatched in this pass.

Validation and findings (snapshots of a checkout with other ongoing implementation work):

- Both skill files pass `quick_validate.py`; the analyzer/workflow YAML parses, both shell launchers
  pass `bash -n`, and scoped `git diff --check` passes. PyYAML was supplied in an isolated uv environment.
- detekt 2.0.0-alpha.6 matches the app's Kotlin 2.4.10/AGP 9.3.1 pair and runs outside Gradle's compiler
  classpath. Final maintained-source analysis exits 2 with **1,528 findings**: 1,312 MagicNumber,
  59 LongMethod, 43 CyclomaticComplexMethod, 31 TooGenericExceptionCaught, 25 ReturnCount, and other
  findings. Results contain only shared/designsystem source paths. Reports are
  `MobileApp/build/reports/detekt/detekt.{html,sarif}`; log `/tmp/huddle-detekt-final.log`.
- The first unmodified-default detekt snapshot reported 2,353 findings. The documented project policy
  applies only Compose naming and the established 140-column limit. Later source/cache snapshots are
  not directly comparable counts. A negative corrupt-cache probe was rejected before analysis.
- Qodana successfully imports and analyzes the project, then exits 255 because its zero-finding gate
  fails. The final clean-output-location snapshot reports **1,025 findings**, including 422 unused-import,
  191 unreachable-code, 157 function-name and 41 formatting reports. These are tool reports needing
  KMP/Compose-aware triage, not 1,025 confirmed defects. Local report:
  `MobileApp/build/reports/qodana/report/index.html`; SARIF: `qodana.sarif.json`; log:
  `/tmp/huddle-qodana-final.log`. The build-logic test metadata root was reported unresolved; this is
  not proof of semantic coverage on every platform.
- Initial output placement exposed two tooling issues that were corrected: detekt's glob also needed
  explicit top-level build/cache exclusions, and Qodana derives the engine directory two parents above
  its cache path. The cache is now nested under `build/qodana/cache`; first-run native/config artifacts
  were relocated under build. The final SARIF contains no analyzer/cache source findings.
- A fresh Spotless check found two indentation differences in an actively edited group ViewModel test.
  Subsequent local Gradle attempts were stopped when the other implementation chat's full build was
  observed, preserving single-invocation validation ownership. No fresh all-green application gate
  or full manual code-review claim is made for this tooling setup.

The added audits are **not clean yet**. Findings must be triaged/fixed or individually justified before
claiming passing audits or completing the requested post-gate manual-review workflow. No bulk baseline,
severity reduction, broad suppression or relaxed complexity threshold was added to manufacture a pass.

## Exact-group history and native-only validation

Nearby selection now stages stable profile IDs without sending invitations. Create huddle opens a dedicated black Huddles together page with that exact group’s accepted archives, 20 metadata-only records per page and stable timestamp/ID cursors. Renaming or reconnecting does not lose the group. New huddle starts blank; Restart restores the chosen canonical content into a fresh activity before anyone is invited. The old archive is unchanged, and each recipient must accept before receiving its first snapshot. Pending/declined peers stay outside the document. Missing required photos fail before invitations; file-card bytes remain explicit-download only. Restored games receive fresh lobbies without previous private clues. No schema or migration change was needed.

`/tmp/huddle-native-only-verified.log` passes in 24 seconds: strict Spotless/ktlint, 288 JVM tests, 165 normal Android host executions, Android assembly, iOS device/simulator Kotlin source compilation and Mac packaging; zero test failures/errors/skips. Some valid platform outputs were up to date after the preceding fresh native-only build. The separate preview recording in `/tmp/huddle-native-only-final-gates.log` completed; its combined invocation initially failed only on a new test assertion, subsequently corrected and verified. Phone and desktop group-history PNGs were inspected. The integration fixture now waits for the real paged snapshot to complete rather than treating the default local `ready` flag as admission. Radio/provider/three-device and destination-host acceptance remain separate.

The source/configuration scan finds no retained web module, JS/Wasm target, browser-only dependency or browser CI command. New module scaffolding and icon export no longer recreate them. The native download implementation and JVM theme were preserved in their appropriate source sets; database filename/version/migrations and saved records were untouched. Current launch/convention/product docs reflect the native-only scope. Historical browser observations stay labeled as retired evidence.

The additional detekt run in `/tmp/huddle-native-only-detekt.log` fails with 1,529 source-analysis findings across the checkout. This is separate from the passing configured Spotless rules; no baseline, severity reduction or blanket suppression was added. Qodana subsequently completed with 1,021 findings (`/tmp/huddle-native-only-qodana.log`), also a failed gate; its local reports remain under ignored `MobileApp/build/reports/qodana/`. It ran after Gradle without a cloud token, report upload, baseline or automatic fixes. The final Windows/Linux CI rerun awaits a published integrated revision; earlier destination-host CI evidence remains valid only for its recorded commits.


## Windows/Linux native GATT groundwork — native transport chat

User request: start Windows/Linux native nearby interoperability and browser participation, with
`[In Progress]` ownership and lint after each edit batch. The entrant subsequently cancelled web
and confirmed that this chat should continue Windows/Linux only. The main implementation chat
removed browser targets/source; this chat preserved that removal. The native parent TODO remains
in progress because secure-core integration and hardware validation are unfinished.

- [x] Implement the pinned Google Weave BLE packet format in common Kotlin, retaining Apache
  attribution: control/negotiation fields, first/last flags, modulo-eight counters, owned buffers,
  20–509-byte packets, bounded 64 KiB record fragmentation/reassembly, and terminal failure on
  malformed/order/budget errors. No native SDK or document-security rules were replaced.
- [x] Implement an isolated real WinRT/BlueZ central-role GATT IO helper with pinned Bleak 3.1.0,
  explicit radio enable, a radio-free probe, service-scoped characteristics, bounded process IO,
  serialized writes awaiting ATT response, copied notifications and fail-closed overflow/EOF/
  timeout/disconnect cleanup. It is not bundled or registered as a production NearbyTransport.
- [x] Validate nine common packet tests on JVM and Android, plus thirteen Python helper tests.
  Browser packet/IO tests had also passed before the entrant cancelled and removed that platform;
  they are historical results, not tests available in the retained checkout.

`/tmp/huddle-native-gatt-final-build.log` passes the focused JVM/Android tests, Android debug
assembly and Mac desktop packaging in 28 seconds. `spotlessCheck` ran after every edit batch;
`/tmp/huddle-native-gatt-lint-packets.log` passes. The observed main-chat native gate also compiled
both iOS source targets and passed Android assembly/host tests/Mac packaging, but its full JVM
suite fails the independently owned group-history case in `HuddleGroupViewModelTest.kt:224`
(`/tmp/huddle-native-only-final-gates.log`). This chat did not change that test. An earlier
concurrent native build hit KSP `StreamCorruptedException`; it is not counted as a passing gate.

The added project analyzer gates were also run. Detekt still fails with 1,509 repository-wide
findings; `/tmp/huddle-native-gatt-detekt-packets.log` has no findings under the new gatt package.
Qodana completed with 1,024 repository-wide findings, including three new array-in-data-class
warnings. Those packet types were changed to ordinary classes without unused generated equality.
The final Qodana rerun is blocked by its single-instance lock, not a clean analysis result
(`/tmp/huddle-native-gatt-qodana-final.log`). No baseline, rule relaxation or suppression was added.

The exact remaining native integration order is documented in `MobileApp/NEARBY_PORTABILITY.md`:
Weave connection negotiation and service-hash intro/prefix records, a standalone complete Nearby
secure/payload core, discovery/advertising and callback integration, distribution/notice handling,
and real Windows/Linux interoperability with current native Huddle peers. ATT write completion is
not Nearby payload delivery. No raw HDL3 traffic, LAN fallback, extra cloud startup or production
capability claim was introduced. The app still honestly reports unsupported nearby on these hosts.


## Scheduled Mac verification and desktop database wiring — November 28, 2026

The 10 p.m. task resumed and found the quality chat already actively refactoring its claimed source scopes. Those changes were preserved; the main chat took a separate desktop provider/test scope. Inspection of the active Koin binding confirmed that desktop profiles and saved work already use the durable per-user `huddle-nearby.db`. A dormant starter provider still pointed at temporary `local_storage.db`; it was replaced by the real existing provider, and NearbyModule now binds it explicitly. Active macOS, Windows and Linux path rules, the filename, application ID and Room v4 schema/migrations are unchanged. No database move, copy, drop or migration was introduced. Four new JVM tests cover the actual Koin binding, existing OS locations, profile/archive reopening through real Room, and an unavailable-directory failure without replacing data.

`/tmp/huddle-resumed-native-gates.log` passes strict Spotless/ktlint, 292 JVM tests, the Android host suite/preview recording, Android assembly and Mac packaging in 1m1s. The four new provider tests pass. The separate detekt run (`/tmp/huddle-resumed-detekt.log`) reports 159 findings in the concurrently refactored checkout, so the analyzer backlog remains open with its original quality-chat owner. No thresholds, baselines or blanket suppressions were added.

The packaged Mac app launched and displayed the full black profile page with the existing Ved/Glacier identity, then Nearby and a new private canvas. Native UI control reported a Mac lock during subsequent keyboard/drag input, so those actions are not recorded as successful editing acceptance. The user reconnected the physical iPhone; DeviceHub shows its unlocked Settings screen and devicectl confirms Huddle is installed. A current signed iPhone build is in progress. The running Mac app also reported native Bluetooth advertising error 11; the Mac controller independently reports on. The error is being investigated rather than hidden or replaced by a LAN adapter.


## Kotlin analyzer triage checkpoint — November 28, 2026

The quality chat refactored source without changing protocol/storage schema, resource budgets or UI
values. Cohesive owners now separate profile/history/connection events, canvas editing effects,
gesture handling, game recovery/ink/projections, media display/transfers, and native task/process IO.
Named constants preserve the original literal types and values. Static vector glyph data retains its
original path coordinates. Formatting expanded a few methods; those were decomposed again rather
than relaxing limits.

- `./scripts/run_detekt.sh` now exits 0 with **zero findings**, verified in SARIF after formatting.
  No baseline or severity/complexity threshold reduction was added. Narrow documented exceptions
  remain at genuine rollback/cleanup/cancellation/redaction boundaries and stable lifecycle facades;
  magic-number, complexity and formatting findings were resolved in source.
- The combined checkpoint in `/tmp/huddle-triage-checkpoint.log` passes Spotless, Android host tests
  (165 executions), Android debug assembly, `:shared:compileKotlinIosArm64`, desktop distributable
  creation and Roborazzi recording. JVM tests execute 293 cases with one failure: the newly added
  `CanvasTextKeyboardTest` note-focus assertion. The main implementation chat owns that behavior fix;
  the quality chat preserves the test and leaves its fix to that owner, as the user requested.
- The preview comparison preserves all 113 earlier captures byte for byte. Six previews moved to
  a new source file; their new filenames also match the corresponding prior image hashes. Actual
  phone/desktop canvas and phone group PNGs were inspected. Local captures stay ignored.
- The earlier plain JVM Community Qodana engine lacked Android/Compose support and produced
  misleading naming/unreachable-code reports. The launcher now pins the official Community Android
  Docker image by digest; startup logs confirm Android and Compose plugins are loaded. No token,
  cloud upload, automatic fixes or finding baseline is used.
- Android-engine setup uncovered macOS cache-socket and memory constraints. Linux cache volumes
  address socket support. Qodana overwrites `IDEA_VM_OPTIONS`; targeted CLI `--property` flags now
  enforce a verified 2 GiB IDE heap and two processors. An analysis-only snapshot bounds Gradle
  memory/workers and shortens its daemon idle timeout. App Gradle/toolchain settings stay unchanged.
  Corrected Qodana inspection is still running; an import success or failed/OOM report is not green.

This is a checkpoint, not the completed post-gate manual review or a contest score. The latest small
compiler-warning cleanup also awaits the final combined regression run after Qodana. The user declined
cross-chat messaging; the quality chat will let the main chat finish its Mac note fix independently.


## Mac note input fix and native media acceptance — November 28, 2026

The user confirmed that the Mac Note dialog could neither type nor save. A failing regression reproduced the missing input focus. The editor now requests focus from inside its attached dialog content, and canvas shortcuts yield while a text editor is open, including Space. The focused JVM test verifies initial focus, typing without canvas navigation and saving the actual note command. The Mac package built from an isolated stable source snapshot while the quality chat continued its separate refactors. The minimal focus/keyboard changes and regression were applied back to the shared checkout; no popup flags or lifecycle changes were needed.

The user then physically typed and saved a note in the updated Mac app. Computer use observed the real note on the board and reopened it from the latest private draft after leaving. Mac native photo import also passed using the bundled icon as a nonpersonal fixture. Whole-canvas export opened the real macOS save picker; cancellation showed Action cancelled, deliberate retry reopened it, and saving produced a valid 816×816 PNG at `/tmp/Huddle-Mac-acceptance-20261128.png`, which was inspected. The note was covered by the later photo in canonical order, so that export does not establish simultaneous note visibility or photo annotation.

Bluetooth retry cleared the earlier advertising error; subsequent Mac launches stayed clear during these checks. This does not establish its original cause or measured radio reliability. A source-matching signed iPhone build from the stable snapshot passed and was installed without uninstalling the app. The iPhone’s existing local database is Room v4 and contained no saved profile or canvas records; its document database files predate this installation. Physical admission, drawing and radio/media acceptance continue separately. Temporary input diagnostics were confined to the verification snapshot and removed from source; they are not product logging or committed artifacts.


The final integrated main-checkout invocation `/tmp/huddle-final-mac-note-gates.log` passes in 1m5s: Spotless/ktlint, **293 JVM tests** with no failures/errors/skips, Android host tests plus preview recording (**210 executions**, including the preview class), Android debug assembly and Mac packaging. The refreshed phone/desktop canvas PNGs were inspected; generated previews remain local ignored artifacts. Mac bundle signature verification passes. The earlier signed iPhone build passed (`/tmp/huddle-isolated-iphone-build.log`) and installed successfully. The main Mac-note regression also passes in this integrated checkout, resolving the earlier failure seen by the quality chat.

The Mac subsequently locked again, preventing the remaining computer-use drawing/media-reopening and physical iPhone/Mac checks. Those acceptance rows remain open; a running app, passing headless tests and a successful installation are not substituted for physical offline proof. The user was asked to unlock the Mac and confirm iPhone Wi-Fi/cellular off with Bluetooth on.

The post-fix maintained-source detekt run also passes with **zero findings** (`/tmp/huddle-final-mac-note-detekt.log`, exit 0). This is the configured light-analysis gate, not a type-resolution or numerical code-quality score. Qodana remains a separate open quality-chat task; its latest Android-engine attempt failed, so there is no new clean Qodana result to claim.


## Qodana triage source checkpoint — November 29, 2026

A valid Android-capable Qodana scan completed with 735 initial reports. This supersedes the earlier
plain-JVM diagnostics for current triage. Proven unused imports/members and retired theme/notification
scaffolding were removed; safe Duration/KTX/type-inference and expression cleanups preserve existing
values and call ordering. Kotlin IDE formatting and ktlint now reach a shared fixed point, including
an explicit 140-column XML margin that preserves resource string values. No baseline or threshold
change was introduced.

The provisional independent review found a real host retention gap: large legacy ink previews were
bounded only for relay. Host retention now uses the existing 16-point/2-KiB preview codec before state
publication. The existing large legacy-packet regression verifies host/relay equality, byte/point
bounds, actor binding, original metadata and full canonical precision after an actual Add. Invalid
unrepresentable metadata clears transient state consistently; explicit clear/throttle order is retained.
Current native clients already produce bounded previews, and canonical geometry is never sampled.

The final source checkpoint `/tmp/huddle-qodana-triage-gates.log` passes in 49 seconds: Spotless,
293 JVM and 210 Android host test executions (zero failures/errors/skips), Android debug assembly,
shared iOS device compilation, preview recording and desktop packaging. Maintained-source detekt
also passes with zero findings (`/tmp/huddle-qodana-triage-detekt.log`). Recorded previews still match
prior images, including the six moved preview functions under their new filenames.

The Qodana launcher now loads the checksum-pinned official JetBrains/Google Jetpack Compose inspection
plugin, verified in its startup log. It recognizes actual Composable annotations without weakening
ordinary function naming. Preview annotations are registered as reflective IDE entry points. Exact
pinned-version notifications, approved legacy launcher artwork, generated Room/SQLite JSON1 handling,
Swift entry points, existing buffer identity contracts and injected IO boundaries are individually
explained where applicable; `MobileApp/CODING_CONVENTIONS.md` records the policy. App dependency/toolchain
versions, parser/dispatcher behavior, Room schema and wire DTO names remain unchanged.

The fresh full scan is running in `/tmp/huddle-qodana-android-final.log`; its result must be checked
before claiming a clean Qodana gate or completing the requested final manual review. The before-triage
SARIF is retained locally at `MobileApp/build/reports/qodana-triage-before.sarif.json`. Reports stay local;
no cloud upload, publishing, remote CI dispatch or cross-chat message was used.


## Quality defaults and renewed feature integration — November 29, 2026

The quality source checkpoint passes `/tmp/huddle-quality-final-gates.log` in 54 seconds:
293 JVM and 210 Android host executions, no failures/errors/skips, strict formatting,
Android assembly, narrow iOS compilation, desktop packaging and recorded previews.
All 46 current shared preview images match their earlier captures byte for byte.
Detekt passes at that checkpoint. Qodana triage progressed from 735 to 75 to two reports;
all non-formatting reports are now resolved or have the individually documented framework,
reflection or pinned-contract rationale in `MobileApp/CODING_CONVENTIONS.md`.

Repeated full inspections exposed different wrapping reports in unchanged files at 121–140
columns. The shared IDE style files had been ignored, so their apparent copies in prior analysis
snapshots were import-generated defaults. Only `MobileApp/.idea/codeStyles/Project.xml` and
`codeStyleConfig.xml` are now shared; all other IDE state remains ignored. Global and Kotlin
IDE margins explicitly match the existing 140-column EditorConfig policy. The exact cause of
inconsistent per-file EditorConfig resolution remains unproven. No inspection, baseline or
threshold was disabled. The latest two source layouts are formatter-stable; a new full scan
is still required to validate the shared defaults.

The main implementation chat then claimed and began work on immediate invitations, the waiting room and subset
history. The integrated invocation `/tmp/huddle-quality-consistent-gates.log` failed to compile
its intermediate repository wiring and waiting-room UI. Its reported XML test totals belong to the
previous passing checkpoint, not this failed run. The concurrent source also introduces six detekt
reports (`/tmp/huddle-quality-consistent-detekt.log`). Quality work will preserve those active edits
and wait for a compiling checkpoint before integrated validation, final analyzer triage and the
requested post-gate manual review. No cross-chat message was sent; the user explicitly declined it.


The shared IDE defaults have separate positive/negative evidence without EditorConfig:
the pinned formatter preserves 133-column Kotlin and 130-column XML lines, wraps a
141-column Kotlin declaration, and a 120-column control wraps the shorter cases.
Both runs exit 0 and leave the source Project.xml unchanged
(`/tmp/huddle-project-margin-result.json`). This validates the fallback setting itself;
it is not a substitute for the pending integrated Qodana result or manual review.


## Waiting room invitation flow — November 29, 2026

Implemented in the main chat on `codex/remaining-contest-work`. Tapping a nearby
identity now sends an invitation immediately. Accepted guests enter the waiting room while the
host stays on Nearby and keeps inviting. The host opens Huddles together, then chooses New
huddle or a compatible past board; admitted guests enter that canvas automatically, including
people who accept an outstanding invitation after the board opens. Pending, declined and
expired invitations never grant canvas, media or game access.

The intended group includes every selected identity until the host explicitly removes it,
regardless of invitation status. History includes exact groups and earlier larger groups that
contain all current identities, including the host. Restart seeds a fresh activity without
modifying the original archive or inviting its former extra members. Returning from the board
chooser keeps the waiting room open; cancelling it withdraws pending invitations and revokes admitted
waiting membership. Waiting rooms are excluded from both legacy and rich-canvas archives.

State and typed events remain shared across Android, JVM desktop and iOS. The native transport
and framing are retained; the application announcement/protocol is now `HDL4`, so both test
applications must be updated together. There is no Room schema, account or network fallback
change. Three-ViewModel regressions cover both host roles, larger-group restart, late admission,
failed selection, cancellation and the pre-invitation durable-flush race. A second lifecycle
regression pauses restored-photo loading after a ready document exists, then closes the owner:
closing the waiting room before the canvas opens creates no archive and preserves the saved original.

The final invocation `/tmp/huddle-studio-final-tests.log` passes in 26 seconds: strict Spotless,
**312 JVM tests** and **223 Android host executions including 50 previews**, with no failures,
errors or skips. Android debug assembly and Mac packaging pass for these production sources.
The packaged Mac's deep signature verification passes. Maintained-source detekt reports zero
findings (`/tmp/huddle-studio-detekt-final.log` and the local SARIF). The four new waiting/inviting
phone/desktop previews and both group chooser PNGs were visually inspected. Generated captures
remain local ignored artifacts. The initial local Qodana scan was stopped when the user requested
the card-label cleanup below. Its completed replacement found five feature-local issues
(`/tmp/huddle-studio-qodana-final.log`): three formatter differences, an unused helper and a false
positive for the separate cancellation rethrow. Those are resolved without rule changes: the unused
helper is removed, cancellation is explicitly rethrown inside the general exception handler,
boolean expressions have simpler formatting, and the history caption is shorter. The pinned IDE
formatter and ktlint agree on the changed files. The fresh follow-up scan completes with exit 0
and **zero Qodana findings** (`/tmp/huddle-studio-qodana-clean.log` and the fresh local SARIF dated
November 29, 02:42 PST). All 382 maintained source/resource files still match its snapshot at
completion. No baseline, relaxed threshold, new suppression or cloud upload was used. The quality
chat's requested final manual review remains open; Main has released the Gradle slot.

The signed iPhone build passes (`/tmp/huddle-studio-iphone-build.log`) and updates the existing
installation without uninstalling or erasing its identity/data. Device Hub observed immediate
iPhone-to-Mac invitation delivery, the Mac guest waiting with no Open canvas action while the
iPhone host continued on Nearby and its chooser, then automatic Mac canvas entry after New huddle.
After leaving, the reversed roles also passed: iPhone waited for the Mac, and clicking the Mac's
past-board card automatically opened its restored drawing on iPhone. The user confirmed that a
continuous physical Mac stroke draws smoothly and appears on iPhone. Radio settings were not
disabled or independently verified in this run; it is navigation/restart/interoperability evidence,
not a new offline-radio, range or measured-latency result.

Mac automation also reproduced a fast-gesture endpoint loss. The shared gesture adapter now
delivers the release position before committing; the focused test fails with one point before
the fix and passes with the full two-point stroke afterward. Automated Mac drag synthesis still
appears as a tap, while the user's physical continuous stroke passes on both devices; automated
input alone is not treated as a physical mouse or latency measurement.

The follow-up removes object counts from the group chooser and general saved-work cards, retaining
dates and the private-draft/saved-huddle distinction. The unused count plural was removed; stored
metadata is unchanged. `/tmp/huddle-count-final-gates.log` passes in 59 seconds with the same
312 JVM/223 Android host executions, strict formatting, preview recording, Android assembly and
Mac packaging. Detekt remains clean (`/tmp/huddle-count-detekt.log`). The signed iPhone refresh
passes (`/tmp/huddle-count-iphone-build.log`) and installs without erasing data. Updated phone and
desktop chooser PNGs, plus the actual Mac/iPhone saved-history screens, were inspected without counts.

The remaining Mac private-media reopening check also passes on the refreshed package: an existing
private draft reopens its earlier note and the actual locally stored photo, after a process restart.
Combined with the recorded native import/export/cancel/retry observations and the physical drawing
confirmation above, the local Mac acceptance item is complete. Independent radio/performance,
physical Android and three-device acceptance remain open; those are not inferred from this check.

Post-audit regressions pass in 1m7s (`/tmp/huddle-studio-audit-gates.log`): strict formatting,
312 JVM/223 Android host executions including all 50 previews, Android assembly and Mac packaging.
Detekt reports zero findings (`/tmp/huddle-studio-audit-detekt.log`), and the refreshed Mac package
passes deep strict signature verification. The actual phone/desktop group chooser PNGs were
inspected again with the shorter caption and no object counts. The refreshed Mac app launches,
retains its saved identity and canvases, and shows the clean history cards. The implementation and
automated-analysis items are removed from the remaining-work list; final manual review and
outstanding hardware checks retain their existing owners and limits.


## Post-gate manual review: conditional undo correction — November 29, 2026

After the 355-file checkpoint passed Qodana, detekt, Spotless and native application gates,
independent manual review reproduced a P2 history defect: Add → Update → Undo restored the
original object but left its earlier undo entry expecting the old version, blocking another
Undo without any peer edit. The defect predates the history extraction.

`CanvasUndoHistory` now retains private restore-version links and advances only matching
entries in the same actor's remaining source stack after a successful restore. Reverse links
use the actual pre-restore versions, so repeated redo and deletion tombstones remain coherent.
Foreign revisions, including edits with identical visible content, are never rebased away.
No schema, wire DTO, public API, history limit, canonical order or geometry format changed.

Four focused regressions cover repeated same-object undo/redo with deletion, independent-object
interleaving, intervening identical-text peer edits, and foreign-edit redo rejection. Two chain
regressions fail against the old production classes; all 11 focused host tests pass with the fix.
The full invocation `/tmp/huddle-undo-quality-gates.log` passes Spotless, **316 JVM tests** and
**227 Android host executions including 50 previews**, with no failures/errors/skips, Android
assembly, current shared iOS source compilation and desktop packaging. Detekt also passes with
zero findings (`/tmp/huddle-undo-quality-detekt.log`). The fresh Qodana run is still pending in
`/tmp/huddle-undo-quality-qodana.log`; the targeted final follow-up review remains pending that gate.

The other final manual scopes found no actionable issues in current UI/lifecycle/gesture/file
handling, persistence/admission/game/media boundaries or native Android/JVM/iOS transport and
Swift delivery/backpressure behavior. These reviews do not substitute for remaining physical
Android, three-device recovery, range or measured-latency acceptance.


## Quality audit completed — November 29, 2026

The final Qodana run `/tmp/huddle-undo-quality-qodana.log` completed with exit 0 and zero findings at
12:44 UTC. Maintained-source detekt also exits 0 with zero findings. Full current validation passes:
316 JVM and 227 Android host executions including 50 previews, zero failures/errors/skips, strict
Spotless, Android assembly, shared iOS source compilation and desktop packaging. All 355 maintained
Kotlin/KTS source hashes match the analyzed snapshot. Reports remain local under ignored build output.

Two independent targeted source/test reviews after those final gates confirmed that the undo fix
preserves foreign revisions, deletion versions, grouped operations, bounded history and failure
atomicity. The earlier broad manual reviews of the unchanged data, UI/lifecycle and native scopes
remain applicable. No outstanding actionable findings remain within the reviewed scope. The current
report is `MobileApp/HUDDLE_CODE_REVIEW.md`; it distinguishes this conclusion from the historical
subjective prototype score and from contest judging or incomplete hardware acceptance.

The quality workflow, pinned analyzers, shared IDE defaults and updated guideline mirrors remain in
place for future requested reviews. No baseline, threshold relaxation, app-version/dependency upgrade,
cloud upload, remote CI dispatch, publication or cross-chat message was used. Docker and owned awake
assertions were stopped; its 8-GiB analysis limit could not be reverted to 4 GiB while the Mac was
locked and its settings file denied access. This environment limitation is recorded in the review.

## Selected feature extensions — November 29, 2026

The entrant approved implementation of the remaining features. Main owns photo adjustments,
32-MiB resumable explicit file downloads, Connect Four, graceful hosting transfer and offline-copy
merge review on `huddle/remaining-contest-work`.
Photo settings extend existing typed JSON content without a new database table; a shared color
pipeline must render the same accepted settings on screen and in PNG export. Local slider previews
are transient and one completed adjustment becomes one versioned, undoable command. File downloads
remain explicit and admitted, use bounded chunks/progress, and resume in process after a same-activity
admitted reconnect. Restart-persistent transfers are not claimed. Connect Four reuses canonical
widget commands with identity-derived seats and turn checks. Root integrates resources/navigation/
protocol and runs the native quality gates after the disjoint implementations are combined.

The shared implementations are integrated on Android, iOS and JVM desktop. Host handoff uses explicit
successor consent and fresh activity/credentials, seals and verifies the original archive before the
irreversible decision, and keeps the old authority frozen after an ambiguous commit. It restarts games
and undo history; it does not elect a replacement after a crash or partition. All successor media must
already be durable; file downloads remain explicit.

Offline copies keep their own saved IDs and an immutable accepted base/hash in Room version 5.
Three-way review exposes conflicts and deliberate exclusions, refreshes after live drift and submits
an atomic host-validated merge. Canonical acceptance is acknowledged before a merge receipt is saved.
Private copies remain saved. Rejoining the original continuing activity/host is required; restarted or
transferred rooms do not automatically inherit an old merge authority. Partial file downloads resume
only while the apps remain running.

Integrated validation now passes **520 JVM tests**, **377 Android host executions including 62
previews**, strict Spotless/ktlint, zero detekt findings, Android debug assembly, shared iOS Arm64
source compilation and Mac packaging. Common cases overlap across targets. The 12 new phone/desktop
preview PNGs were inspected, including full-workspace handoff consent, photo tools, merge review,
Connect Four and paused byte progress. The packaged app passes deep signature verification and its
embedded helper's radio-free dry run. **The final Qodana scan exits 0 with zero findings and no
baseline. All 458 maintained Kotlin/KTS files match the frozen analysis snapshot.** Final logs are
`/tmp/huddle-selected-final-gates.log`, `/tmp/huddle-selected-final-detekt.log` and
`/tmp/huddle-selected-final-qodana.log`. The source-sharing report records 91.5% common Kotlin, or
89.4% when authored Swift adapters are included in the denominator; these are source measurements,
not contest scores. Independent focused follow-up reviews found no further actionable issues in the
reviewed handoff, checkpoint, merge/resource and snapshot scopes. The five completed implementation
entries are removed from `CONTEST_TODO.md`; the Gradle slot is free.

Review fixes include captured board versions for delayed Connect Four callbacks, deferred file
delivery despite a lost uploader receipt, original content-kind checks for tombstone restoration,
per-scene cancellation ownership, photo export of completed optimistic adjustments, and an explicit
sealed native checkpoint with exact durable readback and stale-observer protection. A failed private
autosave now blocks return/review until the current editable document is captured and saved; close
also retries its final private capture after draining older queued work. The shared document enforces
the existing 256-distinct-asset storage budget before accepting edits, including restored hosts and
atomic merges. Export and private-save snapshots retain completed optimistic edits but report a normal
preparation error if concurrent acceptance temporarily exceeds a document budget. After host rejection
or refreshed state, the same actions work again. Their regressions are included in the integrated counts.
The local quality work neither weakens thresholds nor adds an analyzer baseline.

The Windows/Linux adapter remains owned by the existing transport chat. Existing uncommitted
undo-review corrections and the editor swap file are preserved. New physical acceptance is still
required; [CONTEST_ACCEPTANCE.md](CONTEST_ACCEPTANCE.md) now has eight feature-specific device checks.
No iPhone reinstall, Android installation, public push, remote CI dispatch or contest submission was
performed during this implementation/validation run.


## HDL6 restart and recovery extension — November 29, 2026

The entrant approved persistent explicit file downloads across process restart, authenticated
restarted-room merge review and automatic host replacement when a fixed admitted majority survives.
Implementation is integrated on `huddle/remaining-contest-work`; root owns combined gates.
This entry supersedes the earlier current-scope limitations on these three capabilities while leaving
its historical evidence intact. Automated results and physical observations are recorded separately below.

Room version 6 adds `canvas_transfer_checkpoint`, `canvas_transfer_chunk`, `canvas_huddle_lineage`
and `canvas_recovery_checkpoint`, plus the branch merged-target receipt/index. Migration 5→6 retains
all existing tables, profiles, private drafts, accepted archives, media and immutable branch bases.
The application announcement/framing is HDL6; participating apps must update together.

Explicit downloads save bounded contiguous chunks before advancing received bytes. Normal shutdown
preserves original consent; fresh explicit admission and a ready owner/activity/generation/resource
binding precede renewed requests. Pinned chunk/full SHA-256 checks and fresh nonces prevent a changed
file or old packet from becoming available. Validated same-generation ancestry can rebind matching
resources; cancellation/revocation/Clear/unrelated admission retire consent durably. No restart path
opens the external save picker automatically, and untouched file cards remain unfetched.

Accepted lineage records at most 32 actual checkpoint ancestors. Descendant review preserves the
private copy and original frozen base/hash, requires an original participant host and validated
lineage/counters, refreshes on live drift and records success only after canonical host acceptance.
A Clear or unrelated room never silently inherits old edits. Archive storage also retains former
collaborators across roster changes/reopen, preferring current names within the existing 48-person cap;
sealing still verifies exact normalized membership, owner, kind and document readback.

Durable voting promises/accepted values and old/new group fences underpin majority recovery. Two of
three can recover; one of two cannot automatically take over. Full process restart does not preserve
private channel proofs or auto-admit public profiles. A minority keeps accepted work frozen and may
copy it privately or reconnect explicitly. Takeover uses fresh hosting identity/credentials, preserves
public content and restarts games in fresh lobbies. Recovery preserves learned parent decisions and
repairs an accepted terminal through the surviving old majority before activating a prepared child.
A prepared child cannot invent an unknown parent decision without that majority. Durable source
patches preserve the original archive through repeated takeover; only committed values can promote
archives, and speculative accepted values cannot replace them.

The pre-review native checkpoint passes `/tmp/huddle-recovery-native-complete.log`: strict Spotless/ktlint,
638 JVM executions, 356 regular Android host executions, Android debug assembly, shared iOS Arm64
source compilation and Mac packaging. There are no test failures, errors or skips. A separate preview
recording run covered all 64 current shared previews, including the new phone/desktop recovery
workspace renders; those actual renders were inspected before the entrant stopped screen access.
The package passes deep strict signature verification, and its pinned helper dry run starts no radios.
The pre-review detekt and Qodana scans exit 0 with zero findings; all 557 maintained Kotlin/KTS inputs
match that snapshot. Post-gate manual review found an unproven reused endpoint entering recovered
membership and generic errors clearing unrelated completed local intentions. Corrections and new
regressions are in progress; fresh gates and follow-up review remain required for those changes.

Regressions cover durable acceptance/promise failures, lost decisions and activation messages,
minority fencing, actor/link proof boundaries, fresh admission after process restart, original-archive
preservation, real Room 5→6 migration and close/reopen, explicit-download consent/chunk verification,
ready-transition resume with a fresh nonce, stale packets and descendant merge receipts. Private-copy
autosaves preserve original group membership and canonical object order; pending local edits are
captured before recovery replacement without waiting for an unavailable quorum. Preparation failure
still blocks ordinary leave/review/navigation until the current editable work can be saved.

The actual packaged Mac build reopened the saved Ved profile, nearby page and an existing accepted
group archive read-only without resetting data. It was closed before replacing the package. No new
three-device recovery, independent radio/latency or native picker result is claimed. Physical F9–F15
restart/crash/partition/lineage checks remain Not run in `CONTEST_ACCEPTANCE.md`. The initial signed
HDL6 iPhone build was installed in place by CLI without a launch or screen access; its review
correction update is pending. No public push, external service change or contest submission was
performed. Screen access has stopped; remaining checks use background commands.

## HDL6 implementation complete — November 30, 2026

The three requested features are implemented: automatic host recovery with a surviving admitted
majority, explicit downloads that retain verified chunks across app restart, and reviewed offline-copy
merges into authenticated restarted descendants. Room 6 preserves the existing application identity,
profiles, drafts, accepted archives, source bases, media and all prior migrations/tables. Two of three
voters can recover; one of two remains frozen. Restart does not restore private admission credentials.
Downloads require fresh admission and matching resources, and never open a save picker automatically.
Merge review preserves the private copy/base, checks ancestry and Clear boundaries, and records the
actual target only after canonical acceptance.

Review corrections prevent a reused public endpoint from receiving recovered canvas data without
its current private proof. Generic delivery/recovery errors preserve completed local work; definitive
pure host-validation rejections are bound to the exact local emission and cannot erase newer or
unrelated intentions. Recovery pauses input before capturing its just-completed stroke. The combined
functional checkpoint passes 650 JVM tests and 426 Android host executions including 64 previews,
with zero failures/errors/skips, Android assembly, shared iOS compilation and Mac packaging. Recorded
PNGs are unchanged from their inspected versions. Later equivalent guard/layout cleanup compiles in
the final device build; those edits are not described as a fresh full regression or analyzer pass.

The final signed physical-iPhone build succeeds and is installed in place using `devicectl`, retaining
bundle ID `com.kotlinfoundation.koko`. Logs: `/tmp/huddle-recovery-iphone-build.log` and
`/tmp/huddle-recovery-iphone-install.log`. The app was not opened or viewed. Screen access remains
stopped. Mac existing-data startup/archive observations remain as recorded above; new three-device
BLE, restart/provider and measured latency acceptance is still outstanding.

The entrant explicitly instructed that code-quality maintenance must wait until all feature coding
is complete. That work is stopped: no further formatter, lint, analyzer or review pass is running.
The last completed Qodana scan reported one formatting diagnostic before subsequent equivalent
expression cleanup; no clean final scan is claimed. Final quality work is deferred in
`CONTEST_TODO.md`, and the workflow preference is recorded in `AGENTS.md`. The three completed feature
entries are removed from the unfinished implementation list. Windows/Linux native nearby remains
owned by the other implementation chat, and physical/submission tasks remain. No public push or
contest submission was performed.


## Nearby feedback and profile header — November 30, 2026

Nearby now shows a quiet searching spinner/text during active discovery, a paused state with Start
searching, and an attention state after an error. Unsupported/loading/unconfigured profiles do not
claim to be searching. The top-right profile control shows the saved name and still opens editing.
App-scene Bluetooth errors select calm, localized recovery advice with Retry/Settings; native error
codes and helper diagnostics are kept out of that copy. Known actionable validation messages remain
visible.

Explicit StartDiscovery now always reaches the native adapter, even if a previous error was cleared
while the old discovering flag remained true. Startup keeps the prior error until success and does
not stop admitted connections or replace the active canvas. Same-ID profile edits publish updated
profile bytes without a redundant advertisement restart. The initial radio failure cause has not
been established; native adapters were not changed and no live-device discovery success is claimed.

Forty focused JVM behavior/UI checks pass, along with Android assembly and Mac packaging
(`/tmp/huddle-nearby-feedback-functional.log`). The signed iPhone build succeeds and is installed
in place by CLI (`/tmp/huddle-nearby-feedback-iphone-install.log`), without launching or viewing it. Lint, formatter, detekt
and Qodana maintenance remain deferred as requested; no live screen access was used.


## Discovery retry after failed profile connection — November 30, 2026

The pinned SDK suppresses duplicate Found callbacks for an unchanged endpoint/announcement. Huddle
previously removed failed connecting state but never retried the still-visible endpoint, while
START preserved the SDK discovery cache. Explicit discovery retry now reattempts the bounded set of
visible, unconnected endpoints, skips live/in-flight channels and retains the deterministic initiator
rule and activity consent. Failures are reported independently and cancellation still propagates.
A focused regression rejects the first public connection and suppresses repeat Found callbacks, then
proves recovery with one extra attempt, no automatic activity admission and no retry of connected peers.

Searching now also offers Search again. Forty-one focused behavior/UI checks pass; Android assembly,
Mac packaging and the signed iPhone build pass. The iPhone update was installed in place and the
Mac app reopened. Native SDK BLEv2 and power-readiness compatibility were checked against pinned
source; neither was a demonstrated defect, so Swift adapters remain unchanged. This fixes a proven
retry dead end; the devices' initial radio failure and positive live discovery still require the
current user-assisted test. No lint/formatter/analyzer maintenance or screen viewing was performed.

## Restored-canvas opening and Back navigation — November 30, 2026

The entrant confirmed that the updated Mac and iPhone can discover each other and reported opening
a past huddle. This supersedes the pending positive-discovery observation above; radio configuration
and measured latency have not been independently verified. The supplied screenshot then exposed
automatic presence/preview updates reporting a strict canvas-readiness error during normal snapshot
loading. These transient updates now wait quietly until the admitted canvas is ready. Edits, file
requests and games retain strict readiness and admission checks. A held restored-snapshot regression
checks both the quiet opening state and resumed interaction after delivery.

Opening now shows an Opening huddle progress indicator rather than a read-only archive badge or the
obsolete readiness error. Genuine failures remain visible and dismissible, including failures to
save before navigating; their banner and the progress indicator do not overlap. Errors already
rendered in the workspace no longer repeat in the app-scene banner.

The canvas arrow now returns to Nearby through the editor's flush/checkpoint effect instead of
requesting Leave. It preserves native admission and the current activity, waits for durable writes,
and remains on the canvas if saving fails. Returning from a private draft or read-only archive
restores the live workspace without rewriting the archive. An unready snapshot placeholder is never
checkpointed by navigation. A late group-start completion does not reopen a canvas after Back.

Thirty-one focused JVM repository, mapping, UI and runtime tests pass, including six new native
host/guest navigation regressions. Android assembly, Mac packaging and the preview recording task
pass (`/tmp/huddle-canvas-opening-back-functional.log`); generated phone and desktop previews were
inspected locally. No live screen access or formatter/lint/analyzer maintenance was used. The new
signed iPhone build also succeeds (`/tmp/huddle-canvas-opening-back-iphone-build.log`). Installation,
app restart and physical Back/opening confirmation remain pending the entrant finishing and leaving
the active session; running apps were not replaced while they might still be drawing.

## Samsung advertising permission correction — November 30, 2026

Installed and launched the current Android APK on the entrant's connected Samsung SM-S938U1. Its
Android API 37 Bluetooth and nearby runtime permissions were granted and Bluetooth was enabled,
but Google Play services explicitly refused advertising because ACCESS_WIFI_STATE was absent. The
manifest had limited ACCESS_WIFI_STATE and CHANGE_WIFI_STATE to API 32. Both normal permissions now
remain declared on newer Android versions for the installed Nearby service's preflight checks.
The low-power native transport configuration and the no-internet/no-common-Wi-Fi requirement are
unchanged; no LAN fallback or programmatic Wi-Fi toggle was added.

Active discovery now displays only its searching indicator and text. The redundant Search again
control and its string are removed; paused discovery can still start, and failures retain retry.
Headless UI regressions verify the absence of a restart control while searching, the transition out
of searching on error, and the enabled/disabled paused action.

Nine focused JVM tests and 437 Android host executions, including 64 previews, pass with zero
failures/errors/skips. Android assembly and Mac packaging pass; generated phone and desktop Nearby
PNGs were inspected (`/tmp/huddle-samsung-discovery-functional.log`). The corrected APK is installed
in place and launched; device package inspection confirms both normal permissions are granted.
The Mac was not running and its new package was opened once for the user-assisted retry. The entrant
explicitly confirmed the complete Samsung-to-Mac flow worked end to end, including discovery,
invitation/admission, opening the shared canvas and bidirectional drawing. This is user-reported
physical-device acceptance; independently documented radio configuration and measured latency remain
separate checks. No live screen access,
formatter, lint or analyzer maintenance was used. The iPhone was not rebuilt or updated in this pass.

## Nearby header label removed — November 30, 2026

Removed the top-left NEARBY label from the shared header. Its flexible space keeps the saved-name
profile control aligned right, and existing navigation controls remain available. The existing
screen regression now checks the label is absent. Twenty-seven focused JVM screen tests and 437
Android host executions pass, including 64 previews; phone and desktop Nearby PNGs were inspected.
Android assembly and Mac packaging pass (`/tmp/huddle-remove-nearby-heading.log`). Running apps have
not yet been replaced while the entrant may still be in the verified drawing session. No live screen
access, routine iOS build or code-quality maintenance was performed.

## Profile icon wording and photo placement — November 30, 2026

The profile setup page now says Your icon rather than Your planet; the photo fallback hint uses
the same wording. Choose a photo and the conditional Remove photo action now sit below the complete
icon selection, with the existing picker callbacks and profile validation unchanged. Thirty focused
JVM screen tests pass, along with Android host/preview recording, Android assembly and Mac packaging
(`/tmp/huddle-profile-icon-layout.log`). Phone, desktop and short/large-text profile PNGs were
inspected; the short layout retains scrolling. No device installation, live screen access, routine
iOS build or code-quality maintenance was performed. The borrowed Samsung has been returned.

## Reported canvas bugs — November 30, 2026

All three entries from Bugs I noticed in CONTEST_TODO.md are implemented and removed after functional
validation. The unrelated Windows/Linux native adapter claim and deferred quality work remain.

Drawing now appends immutable indexed sample prefixes with running bounds and bounded preview
projection. Full canonical normalization happens once on PointerUp; retained samples, double
precision, brush properties and the existing 2048-point thinning rule are preserved. The local
renderer extends its remembered path only for new vertices, and accepted path/layout caches survive
unrelated cursor updates. Deterministic regressions cover immutable prefixes, dropped extrema,
512/1024/2048-sample work bounds, exact final geometry, cancellation and recovery capture. A
2048-sample renderer case submits 2048 vertices; each preview projects at most sixteen points.
These are operation-count checks, not measured radio latency or a promised frame rate.

The Canvas title now owns a focusable dropdown directly below its trigger. It follows sidebar
reflow, bounds its width/height to the window, retains frosted styling and scrolls short menus.
Outside dismissal consumes the event; Escape explicitly dismisses the focused popup. Existing More
actions and explicit Leave routing remain. Phone/desktop/short-window previews were inspected.
Tests use bounded scroll actions with explicit clock advancement; the pinned test helper's
performScrollTo could busy-loop with a paused clock, including in an older Nearby history test.

The photo failure was traced to a confirmed gap between durable quorum acceptance and publishing
that value to the canvas. Liveness could schedule a new term during this gap, fencing the following
automatic media read. Recovery now owns confirmation and publication in one serialized transition,
and rechecks queued suspicions after draining. A genuine failed publication still requests repair;
durable promises, fixed majorities, private proofs and resource/hash guards remain strict. New
regressions hold publication, serialize an automatic read, resolve a queued suspicion, preserve real
repair, and import a host photo into an admitted guest with delayed delivery and exact durable bytes.

Mac previously acknowledged only writing the SEND command; its Swift helper also acknowledged SDK
enqueue rather than delivery. Mac now correlates bounded terminal payload receipts, propagates
failure/cancellation/deadlines and closes a failed helper without blocking its event collector.
The local helper handshake requires this delivery capability. Android also waits for exact terminal
SDK success, with bounded pending/retired receipts, cancellation and disconnect cleanup. iPhone's
existing terminal-delivery contract remains unchanged. Heartbeats coalesce and do not hold the
admission receive lock while awaiting delivery. The HDL6 peer envelope/page size is unchanged.
Held-delivery doubles prove protocol and lock behavior, not physical BLE throughput or SDK scheduling.

The combined functional run passes 694 JVM tests and 456 Android host executions including 67
previews, with zero failures/errors/skips. Android assembly, Mac packaging, Swift helper build and
radio-free helper dry-run pass. Logs: /tmp/huddle-contest-bugfix-functional.log and
/tmp/huddle-bugfix-mac-helper.log. The old permission-gate test now distinguishes first startup from
an explicit retry, matching the previously implemented native discovery reassertion policy.
No formatter, lint, analyzer, public push or live screen access was used. Final device installation
and the user-assisted Mac-import/iPhone photo retest are recorded separately below.

The final signed arm64 iPhone build succeeds with the generic physical-iOS destination
(`/tmp/huddle-contest-bugfix-iphone-build.log`). The specific iPhone became unavailable to CoreDevice
before the final destination build/install; the attempted installation failed and did not update it.
Reconnection has been requested. The final artifact includes the explicit dropdown Escape fix and
all other shared corrections. The new packaged Mac was opened once after the entrant confirmed both
devices had left their huddle. New physical photo/drawing results are pending; no phone screen was
viewed and no Android installation was attempted after the borrowed device was returned.

## iPad deployment and first-use profile startup — November 30, 2026

The connected iPad Air (iPad16,8, iPadOS 27.2.1) initially lacked Developer Mode. The existing
libimobiledevice reveal command exposed its setting; the entrant enabled it. Xcode automatic
development provisioning then registered the iPad and updated the existing app profile to cover its
UDID. In-place installation succeeded. An initial launch was rejected by the device's signing/trust
gate; the subsequent CLI retry launched Huddle successfully. No app data was erased and no device
screen was viewed.

The fresh-device warning came from recovery salvage requiring an owner profile before first-use
setup had created it. Salvage now exits when no profile exists, leaving stored checkpoints untouched;
normal profile/admission guards remain. The optional replay-profile prototype flag now defaults to
false: first use opens the full profile page, while subsequent launches go to Nearby with the saved
identity. Explicit editing still prefills the name/photo/icon. README, CANVAS and agent orientation
instructions now describe this default. Huddle remains local and accountless.

A new real-Room recovery-store regression checks clean first setup without premature discovery
errors, saving, a fresh repository/ViewModel launch preserving the profile ID, automatic setup
bypass and explicit editing. Forty-four focused JVM tests and 456 Android host executions including
67 previews pass with zero failures/errors/skips. Android assembly and Mac packaging pass; phone and
desktop previews were inspected (/tmp/huddle-first-use-profile-functional.log).

The final iPad-targeted signed build passes, including local sealed-resource signature verification.
It is installed in place and the launch command succeeds. Logs:
/tmp/huddle-first-use-profile-ipad-build.log and /tmp/huddle-first-use-profile-ipad-install.log.
The iPhone was not updated and the borrowed Android was not contacted. No formatter/lint/analyzer
maintenance or live screen access was used. Physical iPad-to-Mac drawing/media acceptance remains
separate from install/launch and the automated startup regression.

### November 30 — remove Nearby headline

Removed “Your people, right here.” from Nearby and its unused string resource. Selecting a person
still exposes Create huddle; discovery feedback, history and unsupported-platform guidance remain.
Thirty-five scoped JVM tests and 456 Android host executions pass with zero failures/errors/skips;
phone and desktop preview PNGs were inspected. Android assembly and Mac packaging pass
(/tmp/huddle-remove-nearby-headline.log). This change has not been deployed to physical devices.
No code-quality maintenance was run.

The entrant's four-device discovery/startup observation is recorded as the next task for Wednesday,
December 2 in CONTEST_TODO.md. Investigation has not started.

## Four-device discovery and startup reliability — December 1, 2026

Started early at the entrant's request. The original physical observation was asymmetric profile
visibility (Mac 2, Android 1, iPad 2, iPhone all 3), prompt invitations, then Android lagging on
canvas opening. Only Mac was available for this implementation; these source-level findings do
not establish the exact radio cause of that original session.

Confirmed failure paths and fixes:

- Discovery previously allowed only the lower profile ID to initiate. One-sided scan callbacks
  could leave both devices waiting forever. Foreground maintenance now permits a reverse dial after
  three seconds, retries visible failed attempts with exponential backoff capped at thirty seconds,
  and expires stalled handshakes after twenty seconds. Pending approval is tracked before native
  approval; scan Lost alone never cancels an active handshake or established channel. Expired unseen
  attempts release their bounded directory records. The native SDK retains collision tie-breaking.
- Every thirty seconds, scanner-only refresh clears suppressed discovery callbacks while retaining
  advertisements, connection managers, connected peers and private admission. Android and both Apple
  adapters implement it; Apple async completions have generation guards. No LAN fallback, roster
  fabrication, automatic activity admission or Bluetooth startup before consent was added.
- Opening the canvas from the waiting room previously spent one twenty-second deadline sending sequentially, and could mark
  already-notified guests failed when a later send exhausted that deadline. Phase delivery now fans
  out to the bounded admitted roster with individual deadlines and per-peer failures, retaining
  phase-before-canvas ordering.
- Mac and iOS previously held their global command lanes until payload delivery. Pipe/native dispatch
  remains ordered, but bounded independently correlated SEND receipts now wait outside that lane.
  Exact terminal delivery still backpressures callers. Duplicate receipts cannot release another
  send; close/cancellation and genuinely failed transport sessions wake pending callers. A correlated
  Mac peer delivery error no longer tears down unrelated healthy helper channels.

New regressions exercise one-sided four-node discovery while recovery is already forming, a mutually
missed pair restored by periodic scan refresh, independent delayed recipients, current shared edits
from an Android stand-in, direct retry/expiry/cleanup, native receipt bounds and a real OS pipe with
a radio-free helper process double. Recovery still requires the complete fixed roster's current
private proofs and durable majority; discovery repair does not shrink quorum or restore authority
from public profile IDs.

Validation: the focused functional run passes 62 JVM tests and 406 Android host executions, with zero
failures/errors/skips, Android assembly and Mac packaging. The full JVM suite passes all 718 tests
after correcting two test assumptions: a simulated partition must block reconnect attempts rather
than disconnect only once, and first-use bootstrap should assert the profile-screen policy rather
than the retired replay-on-every-launch flag. The changed Swift iOS adapter passes a generic physical
iOS unsigned compile. The Mac helper compiles, passes a radio-free dry-run and its package passes
deep strict signature verification. Final Mac receipt-isolation regression/package results are
recorded below. Logs: /tmp/huddle-four-device-functional.log,
/tmp/huddle-four-device-jvm-regression.log and /tmp/huddle-four-device-ios-compile.log.

The remaining four-device hardware retest is in CONTEST_TODO.md and CONTEST_ACCEPTANCE.md. No mobile
installation, live screen inspection, formatter/analyzer maintenance, commit or GitHub push occurred.

The final Mac-only pass succeeds: 15 receipt/transport regressions, including a failed recipient
while another receipt remains pending, and refreshed packaging (/tmp/huddle-four-device-mac-final.log).
The final packaged helper's radio-free dry-run and the app's deep strict signature verification pass.
The updated packaged Mac app was opened once through the CLI; this does not verify peer discovery
or four-device synchronization. Mobile builds were not installed because those devices were unavailable.

### Wireless iPhone update — December 1, 2026

After the entrant unlocked the iPhone, CoreDevice established a paired `localNetwork` developer
connection to the physical iPhone 17 Pro Max. A fresh signed arm64 Debug build with all completed
updates succeeded and passed deep strict signature verification. `devicectl` installed it in place
under the existing `com.kotlinfoundation.koko` identifier and successfully launched it. No uninstall,
data reset, live screen inspection or code-quality maintenance occurred. Logs:
/tmp/huddle-wireless-iphone-build.log and /tmp/huddle-wireless-iphone-install.log.
This updates the earlier mobile-installation status; the four-device radio retest remains pending.
The proposed further smooth-sync improvements have not been implemented and are not part of this build.

## Bluetooth approval, recovery copy and Mac Settings — December 1, 2026

The entrant reported that Mac and iPhone could not see each other while the generic recovery banner
was shown, then confirmed discovery worked after the macOS Bluetooth prompt appeared and was allowed.
This identifies missing approval as the cause of that occurrence; no further radio failure is claimed
from the screenshot. macOS owns permission persistence, so Huddle does not substitute a saved Boolean
or attempt to bypass system consent.

Changed the title to “Huddle needs a moment.” The Mac Settings callback previously depended on Java
Desktop browser support and could silently return. It now invokes `/usr/bin/open` with the System
Settings bundle and Bluetooth privacy URL. That command successfully opened the System Settings
process without viewing its screen. The existing UI regression now checks both the new title and
the error banner's Settings callback. Phone/desktop recovery previews were rendered and inspected;
32 scoped JVM tests and 474 Android host executions pass with zero failures/errors/skips. Android
assembly and Mac packaging pass (/tmp/huddle-settings-recovery-functional.log).

Both Mac app/helper previously had ad-hoc designated requirements tied to build hashes. Added optional
local certificate-backed development signing for helper and packaged app, signing nested native code
before containing bundles, without exporting credentials or enabling hardened runtime on the JVM.
The existing Apple Development identity is selected only in ignored local.properties; other machines
can configure their own identity or retain the ad-hoc development fallback. Final deep strict signature
verification confirms certificate-backed bundle identities for app and helper. A packaging-task
configuration-cache capture was corrected by capturing the identity as a task-local value; the final
package succeeds with configuration caching (/tmp/huddle-stable-mac-signing.log).

The entrant's now-working app was left running. The prepared signed package and wording/Settings fix
take effect on its next launch; switching identities may prompt once more. Permission retention across
future signed rebuilds remains an explicit physical acceptance item. No phone reinstall, live screen
inspection, permission reset, key export, formatter/analyzer maintenance or GitHub push occurred.
Separate source-audit concerns about periodic scan refresh and overlapping native handshake callbacks
are recorded for controlled follow-up, not presented as the confirmed cause of this permission incident.

### Bluetooth recovery follow-up and design review — December 1, 2026

The entrant reported a repeated warning after approval. Mac startup now requests undecided Core
Bluetooth consent at START, waits for authorization/power before SDK advertising/scanning and emits
confirmed native readiness. Denied/restricted access has permission-specific Settings guidance;
Bluetooth-off is distinct. It never resets or automatically grants OS consent. Matching native
readiness clears only the retained radio failure; a peer failure clears after that exact peer's
validated public profile, and unrelated operation/save errors are preserved. Both Apple adapters
guard late outgoing-handshake failures from clearing newer incoming/connected attempts.

Automatic periodic scan restart was removed: the pinned SDK replaces its underlying Apple scan
client/caches, which the earlier transport double did not represent. Continuous scan callbacks and
bounded visible-peer retries remain. The four-node regression now models a delayed native Found
callback while retaining the fixed private-proof roster, rather than claiming a fake scanner refresh
proves native safety. The explicit refresh transport API remains available but is not automatically
scheduled.

Functional validation passes 725 JVM tests and 481 Android host executions, zero failures/errors/skips,
with Android assembly, native helper and certificate-signed Mac packaging. The changed iOS adapter
also builds successfully as a signed generic physical-iOS Debug app. Logs:
/tmp/huddle-bluetooth-recovery-functional.log and /tmp/huddle-bluetooth-recovery-iphone-build.log.
Phone/desktop/large-font headless notices were inspected; an additional wrapped-action alignment
assertion passes (/tmp/huddle-notice-wrap-check.log). No formatter/analyzer maintenance was run.

The entrant rejected the new frosted notice design and explicitly requested visual options before
implementation. Further UI changes and deployment are held for design selection. Three independent,
offscreen AppKit concepts (native NSAlert, toolbar popover, inline notice) are rendered under
/Users/vedpanse/.codex/visualizations/2026/12/01/huddle-permission-concepts/.
These are design artifacts, not a new installed app. No live device screen was viewed, no mobile
build installed and no Mac restart performed during this follow-up. Physical permission/discovery
acceptance remains open; source fixes must not be represented as a verified hardware resolution.

## Approved A/C alerts across native platforms — December 1, 2026

The entrant selected A (native macOS alert) for required approval and C for non-blocking errors,
with a blue action, then requested full capsules and more space on narrow mobile layouts.
Implemented a shared, immutable alert/presenter boundary. The lifecycle entry supplies native UI;
pure screen tests/previews remain radio-free and use the shared fallback. Confirmed Bluetooth
permission/off and missing runtime approval are blocking; ordinary connection/save errors are not
escalated. Required approval is presented once per unresolved episode, answered before requesting
OS access/opening Settings, and cancelled when its blocker resolves. Not now retains explicit inline
recovery and available local work; a later, genuinely new episode may prompt again.

macOS uses real NSAlert with the approved Huddle icon in a bounded, UI-only mode of the signed helper.
This mode exits before constructing the nearby bridge or radios. While it is open, JVM parent-window
interaction is disabled and restored on result/failure/cancellation. Its exact JSON action response is
separate from the peer protocol. Other JVM desktops retain a desktop dialog fallback. Android uses a
dark native AlertDialog with its application icon; iPhone/iPad use public dark UIKit UIAlertController.
Mobile presenters own dismissal/cancellation and wait for a usable foreground host. Native system
dialogs retain their platform-provided controls; custom shared recovery buttons are full capsules.

C now uses flat neutral surfaces, proportional system type and blue capsule actions. Mobile gets
14 sp copy, 20 sp line height, more padding and spacing while preserving 48 dp targets. Canvas error
messages reuse C and keep the original DismissError event; confirmed permission errors are routed
above the canvas without duplicate banners. Independent save errors remain visible. Copy is shorter.
Phone/desktop/320 dp enlarged-text PNGs were rendered and inspected.

The first-profile automatic OS permission request was removed because the application alert now owns
the explicit Allow action; this prevents competing application/OS dialogs on mobile. Mac's denied-start
path observes only actual authorization while discovery remains requested, so an external Settings
grant can resume its pending start even when no central delegate existed at denial. It does not reset,
grant or re-prompt a denied permission. Bluetooth-off Settings routing now targets the platform's
Bluetooth page when available; app permission recovery retains the app privacy page.

Validation: full JVM suite passes 731 tests; 484 Android host executions pass, including four native
Android dialog regressions. Headless tests cover primary/secondary routing, per-episode deduplication,
native cancellation on recovery, narrow layout and current save/permission/scene behavior. Real OS-pipe
doubles cover native alert mode selection, bounded JSON and termination of a waiting helper. The
Android cancel test explicitly drains its posted Handler callback before awaiting the coroutine.
Final capsule/spacing/profile-flow changes pass 48 focused JVM regressions plus all 484 Android host
executions, Android assembly and signed Mac packaging. iOS native API imports were corrected and the
final signed physical-iOS build passes. Logs: /tmp/huddle-native-alerts-functional.log,
/tmp/huddle-pill-alerts-final.log, /tmp/huddle-native-alerts-mac-final.log and
/tmp/huddle-native-alerts-iphone-final.log. No formatter/analyzer maintenance was run.

The final signed Mac app was opened once. The final signed iPhone build passes strict signature
verification and is installed in place wirelessly under the existing bundle ID; its launch was
rejected because the phone had locked. The entrant can unlock/open it normally. Log:
/tmp/huddle-native-alerts-iphone-install.log. No app uninstall/reset, Android install, iPad install,
live screen viewing, commit or public push occurred. Real permission retention and multi-device radio
acceptance remain pending; automated dialog tests and compilation do not establish those outcomes.

## Continuous nearby search and compact recovery actions — December 1, 2026

Removed the duplicate “Discovery needs attention” status. Searching now reflects actual native
readiness independently of unrelated activity errors. A failed passive public-profile handshake
stays in the existing bounded automatic peer-retry path; it no longer reports a page-wide search
failure. Pending invitations, admitted activities and invalid-channel disconnects retain their
error and consent boundaries.

Actual recoverable advertiser/scanner startup failures retry automatically while foreground discovery
is requested: 1, 2, 4, 8, 16, then at most 30 seconds between attempts. Healthy scanning is never
periodically stopped/recreated. The C notice explains automatic recovery and offers Retry now to
override its delay; it does not suggest restarting a healthy scan. Manual retry reasserts native
startup and visible-peer attempts without dropping admitted channels. Stop cancels scheduled
recovery. Permission/radio blockers wait for real OS action; irreversibly closed adapters ask to
reopen Huddle. No code resets consent or promises to re-prompt denied macOS permission.

Mac START now waits for confirmed native advertising/scanning readiness rather than treating a pipe
write as success. Async startup also hides the idle Start searching affordance until readiness or a
real failure. Mac/iOS native failures distinguish stopped discovery from endpoint-specific failure;
Android connection-result failures retain their endpoint scope. Recovery does not hide later save
errors or alter admission, fixed quorum, private proofs, persisted work or transport delivery rules.

Reduced C notice vertical padding and made its visible pills 32 dp on wide layouts / 36 dp on narrow
layouts at normal text size, retaining 48 dp semantic/tap targets and larger-text expansion. Focus
and pressed feedback, disabled semantics and desktop pointers remain. Phone, desktop and 320 dp
enlarged-text recovery PNGs were rendered and inspected; the recovery notice owns failure feedback
without a second status below the planet.

Validation: the full functional checkpoint passes **738 JVM tests and 488 Android host executions**
(including previews), zero failures/errors/skips, Android assembly and certificate-signed Mac
packaging. A final async-startup regression and its scoped rerun pass **150 JVM tests and 418 Android
host tests**, plus Android assembly and Mac packaging. Logs: /tmp/huddle-continuous-discovery-functional.log
and /tmp/huddle-continuous-discovery-startup.log. The initial compile integration errors were corrected
before these passing runs. The Swift helper's radio-free dry-run and strict Mac signature verification
pass. The changed iOS adapter/common bridge build successfully as a signed generic physical-iOS app;
strict signature verification passes (/tmp/huddle-continuous-discovery-iphone.log).

The updated packaged Mac app was opened once. This revision's iOS artifact is prepared, not installed
on the phone; no Android/iPad installation, live screen inspection, permission reset, formatter/analyzer
maintenance, commit or public push occurred. Real permission retention and multi-device discovery
remain acceptance work in CONTEST_TODO.md; protocol doubles and compile success do not establish
physical range, discovery completeness or latency.

## Neon Past huddles tiles — December 1, 2026

Removed New private canvas from the Past huddles heading; the Nearby hero still offers Start a private
canvas. Replaced the dark padded card stacks with a shared rounded tile: six stable per-identity neon
color palettes, a dark center, the actual bounded document preview, a two-line title and a small date.
Repeated placeholder avatar rows and Saved huddle labels are gone. Private drafts retain a compact
Private marker with the full Private draft accessibility label. Full board titles and original
selection events remain accessible even when the visible title truncates.

Shared radial gradient drawing needs no native blur, image generation or platform-specific assets.
CanvasDocumentThumbnail accepts an optional background color; only these tiles select transparency,
so other thumbnails retain black. Legacy stroke histories use the existing pure legacy-document
mapping for the same input-free tile renderer. No full documents/assets are fetched by the gallery;
stored marks, participants, dates, archive/draft behavior, paging and admission are unchanged.
The adaptive grid reduces columns for enlarged text and lets tile height expand with it.

Validation: 51 focused JVM UI regressions and 490 Android host executions including rendered previews
pass, zero failures/errors/skips; Android assembly and signed Mac packaging pass. Final color polish
passes the four dedicated gallery tests and all 490 Android host executions again, plus both builds.
Logs: /tmp/huddle-neon-history-functional.log and /tmp/huddle-neon-history-final.log. Actual phone,
desktop and 320 dp enlarged-text PNGs were inspected. Tests cover exact saved/legacy selection IDs,
full accessible titles, disabled/busy cards, the retained home action, removed history creation action
and private-draft distinction. Strict Mac signature verification passes.

The old Mac app quit normally and the newly packaged app was opened once. No live screens were viewed,
no phone/Android/iPad installation or routine iOS build was performed for this shared Compose-only
change, and no formatter/analyzer maintenance, commit or GitHub push occurred.

## Solid history covers and phone wallet — December 1, 2026

The entrant replaced the previous neon direction with solid colors. All history covers now use a
stable six-color palette with no radial washes, glow or gradients. Mac retains its grid, including
when the desktop window is narrow. Compact Android/iOS layouts, in either orientation, use a
single-column overlapping wallet; wider tablet layouts retain the grid. A small platform trait
keeps desktop layout selection independent of its window width and supports deterministic previews.

Each non-front mobile cover exposes a readable 76 dp tab, scaled for larger text. Tapping that tab
opens the exact original saved board; the front cover exposes its full preview/date. Private drafts
keep their marker in the visible tab instead of hiding it behind the following cover. The stack
uses lazy item measurement and normal scrolling, with full-sized cover drawing beneath the next
item. Both pagination actions follow the complete stack. Legacy duplicates remain filtered and
saved/legacy selection events, disabled states, archive read-only behavior and private work stay
unchanged. No storage, admission, transport or canvas-content logic changed.

Validation: 46 focused JVM regressions and 490 Android host executions including previews pass,
with zero failures/errors/skips, Android assembly, signed Mac packaging and the narrow physical-iOS
Kotlin compile. Final header/accessibility refinements pass all 11 dedicated gallery/wallet tests,
all 490 Android host executions and the same builds/compile. Logs:
/tmp/huddle-solid-wallet-functional.log and /tmp/huddle-solid-wallet-final.log. Real touch-injection
tests cover first/middle/front cards through overlap, disabled cards, scrolling through 40 entries,
duplicate filtering, both pagination events and larger text. Additional checks prove that the
private marker stays exposed and narrow desktop windows retain side-by-side cards.

Phone, desktop and 320 dp enlarged-text PNGs were rendered and inspected after the final change.
Strict Mac signature verification passes. The previous Mac app quit normally and the updated
packaged app was opened once. No live screens were viewed, no mobile app was installed, no routine
iOS application build was run, and no formatter/analyzer maintenance, commit or public push occurred.

## Entrant-requested history reset and iPhone update — December 1, 2026

The entrant requested deletion of all past huddles, then explicitly included the remaining private
drafts and all devices. Cleared both canvas_saved_work and legacy huddle_history on Mac, physical
iPhone and physical iPad, preserving each existing public profile and other application settings.
Private-copy metadata associated with removed work was also cleared. All three final databases
verify zero saved canvases, zero legacy huddles, one retained profile and successful SQLite integrity
checks. Mac remains empty after reopening. Remote database bytes were read back and SHA-256 matched;
the transferred journal was verified empty. All temporary device-data copies were then removed.

Old crash-recovery payloads initially rebuilt three Mac archive rows on startup. The explicit deletion
therefore also retired the old local recovery groups and compacted their retained public values
using the existing terminal representation. Durable promised/accepted ballots, sequences, digests,
configuration and existing terminal markers were preserved; nonterminal retained groups became
permanently LEFT. No voting context, credential, quorum or promise was reset. Four Mac and two iPhone
retained payloads were retired. The iPad had only one legacy history record and no retained recovery
payload to retire. Profiles were verified unchanged during every mutation.

The final solid-cover/wallet iPhone app builds and passes strict signature verification, and was
installed in place through devicectl under the existing bundle ID. Its launch was rejected because
the phone was locked; the entrant can unlock and open it normally. Logs:
/tmp/huddle-wallet-phone-install-build.log, /tmp/huddle-wallet-phone-install.log and
/tmp/huddle-wallet-phone-launch.log. No uninstall, data-container reset or live screen inspection
occurred. The iPad briefly disconnected during transfer, then reconnected and completed a verified
retry before the entrant replied that it was unavailable physically. Its app was not reinstalled.

The borrowed Android is no longer available and was not contacted or modified. Clearing its own local
history remains pending a reconnection. This was an explicit one-time data operation; no launch-time
wipe or change to normal saving behavior was introduced. No formatter/analyzer maintenance, commit
or public push occurred.

## HDL7 discovery and live ink — December 2, 2026

Implemented generation-aware foreground discovery retries, metadata-first public profile exchange,
bounded optional profile photos and connection liveness probes. CONNECT/APPROVE/REJECT/DISCONNECT
waits now run outside repository operations with attempt-bound completion and cleanup. Public
profile exchange remains separate from explicit activity admission.

The bounded outbound scheduler separates control, canonical, transient and optional bulk traffic,
retains admission/phase barriers and waits for terminal native delivery. One optional bulk page and
one priority packet may coexist per endpoint so a withheld photo receipt cannot stall recovery,
snapshots or canonical edits. Recovery, handoff and bulk pages use lazy 2 KiB bodies. Exact-token
cancellation preserves other peers. A durable recovery decision ticket allows only its exact
committed final notification to complete after local retirement; fixed quorum and private proof
requirements remain intact.

Scoped ink updates carry document/generation/connection/gesture/sequence boundaries, retain at most
16 sampled points / 2 KiB at five updates per second, and use separate finish/cancel fences.
Canonical geometry retains full precision. Local pointer history is batched, transient projections
avoid saved-document reconciliation, and remote reveal retains one latest geometry for at most
50 ms, with direct rendering under reduced motion. These bounds are implementation properties,
not measured physical latency results. Room version 6 and all migrations remain unchanged.

Native tracing identified a pinned Apple SDK GATT deadline that was conditional on an unrelated
disabled flag. Added a tracked, SHA-checked overlay enabling that existing timeout independently
of the flag, with reproducible Mac/iOS build preparation and third-party notice. The SDK revision
remains a2ba4a485152f4ea648e56ab09d4a1a27311487b; BLE-only transport is unchanged. Sanitized native
failure domain/code and bounded stage counters exclude profiles, endpoint IDs and payload bytes.

Validation: 830 JVM tests and 564 Android host executions including 72 previews pass with zero
failures/errors/skips. Android assembly, signed Mac packaging, the radio-free helper dry-run and
the signed physical-iOS application build pass. Both final app signatures verify strictly.
Nine Apple overlay/preparer/source regressions pass; native XCTest additions were not executed.
Actual phone and desktop canvas PNGs were inspected. Logs:
/tmp/huddle-fresh-reinstall-validation.log and /tmp/huddle-fresh-ios-build.log.

The first matching HDL7 physical run still failed to show profiles on Mac and iPhone. Native
tracing reached BLE discovery/connect attempts but did not establish reciprocal public identity.
The Apple timeout overlay bounded the observed failure; it did not prove discovery fixed.
New async public-command integration and the fresh installations below still need a hardware
retest. Four-device completeness and drawing/import latency remain unverified. Formatting,
analyzer maintenance and the final manual quality review remain deferred; no commit or push occurred.

## Fresh Mac and iPhone reinstall — December 2, 2026

At the entrant's explicit request, uninstalled Huddle from the physical iPhone and removed the Mac
application, its complete application-support data and preferences. Reset the two Huddle-specific
Mac Bluetooth authorization records. No prior profile, archive, asset, download checkpoint or
recovery record was restored. The iPad and borrowed Android were not contacted or changed.

Installed the newly signed Mac bundle at /Applications/Huddle.app and opened it with LaunchServices.
The fresh Room database verifies schema version 6, zero profiles, saved canvases, legacy history,
assets, transfer checkpoints and recovery checkpoints, and a successful SQLite quick check.
Normal app launch retains the packaged Huddle icon; the executable was not launched directly.

The first wireless iPhone installation timed out in Apple's CoreDevice connection. After the
entrant unlocked the phone, the retry succeeded under the existing bundle ID. The entrant then
deferred connecting/testing until tomorrow, so no phone launch or further radio test was attempted.
Logs: /tmp/huddle-fresh-uninstall-iphone.log, /tmp/huddle-fresh-install-iphone.log and
/tmp/huddle-fresh-install-iphone-retry.log. Both fresh installations require new local profiles;
Bluetooth approval remains OS-managed. No launch-time wipe was added and no live screen was viewed.

## Matching iPad update and three-device retest preparation — December 2, 2026

The entrant subsequently connected the iPad by cable and reported the iPhone nearby. Reused the
final signed physical-device build above; no relevant iOS/shared source or resource is newer than
the built executable, and its provisioning includes both devices. Installed it in place on the
iPad Air, preserving its existing application data. devicectl confirms installation and launch.
Opened the existing signed Mac application through LaunchServices. Logs:
/tmp/huddle-hdl7-ipad-install.log and /tmp/huddle-hdl7-ipad-launch.log.

Deployment tools report the iPhone unavailable; its fresh installation from the previous pass is
already complete. Asked the entrant to open that app manually, finish profile setup where needed,
allow Bluetooth if prompted and report whether each device sees the other two. No three-device
visibility, admission or latency result is yet recorded. No additional build, data reset, live
screen inspection or quality-maintenance pass occurred.

## iPhone permission-alert crash correction — December 2, 2026

The entrant confirmed Mac↔iPad discovery, then requested another iPhone installation. devicectl
completed it. iOS initially blocked launch for developer trust; after the entrant trusted the
developer, launch succeeded but the app aborted. Retrieved the physical Koko crash report over USB.
Its main-thread Objective-C exception points to _UIAlertControllerPresentationController.setDelegate
inside IosAlertSession.awaitResult, before Bluetooth approval could complete.

Removed every assignment to the UIKit-owned alert presentation delegate and its custom adaptive
dismissal delegate. Documented alert actions and existing owner cancellation/close now own the
result and cleanup. Added a native UIKit regression that constructs the real alert and reaches
presentation through a detached host, checking its actions, preferred action and dark style.
The former assignment aborted before that boundary. No shared admission, persistence or OS
authorization rules changed.

The focused iosSimulatorArm64Test passes one test with zero failures/errors/skips. The signed
physical-iOS build and strict signature verification pass. The shared Roborazzi task passes and
the actual phone/desktop permission fallback PNGs were inspected. Installed the corrected build
in place on iPhone with devicectl and launched it successfully. The entrant confirms it stays open
and sees both Mac and iPad. The same fixed iOS source covers iPad, but updating that device could
not establish Apple's diagnostic connection after its cable was moved; its prior HDL7 app remains.
Logs: /tmp/huddle-ios-alert-regression.log, /tmp/huddle-ios-alert-fix-build.log,
/tmp/huddle-ios-alert-fixed-install.log and /tmp/huddle-ios-alert-fixed-launch.log.

The entrant then confirmed all three devices see each other, but reported roughly 30 seconds of
Pencil drawing lag in an iPad/Mac canvas followed by a recovery-quorum editing freeze. The screenshot
shows both a global scene notice and a lower canvas notice shifting the workspace. These are open
functional failures claimed in CONTEST_TODO.md; discovery success does not establish session
stability or low latency. The entrant prefers devicectl, including wireless deployment/diagnostics
where available. No further data reset, live screen viewing, quality maintenance or push occurred.

## HDL8 frame scheduling, compression and canvas notices — December 2, 2026

The entrant confirmed mutual Mac/iPad/iPhone discovery after the iPhone alert correction. The
Mac/iPad Pencil run then showed roughly thirty seconds of drawing lag, a recovery-quorum freeze
and duplicate scene/editor notices. Pinned SDK inspection identified a global serial executor for
byte payloads: a large payload already submitted prevents another payload from starting, including
on another endpoint. Application-level concurrency did not make its priority lane preempt that FIFO.

Current native adapters now dispatch one physical frame at a time. The shared scheduler constructs
512-byte bodies lazily and yields after each actual terminal receipt, preserving logical stream and
admission/phase barriers. Each frame revalidates the captured native connection and authority.
The whole-message ticket completes only after its final frame. Partial transfers retain at most
two buffers per peer; complete control packets need no partial reservation. An obsolete partial
message sends only a header-sized abort, preventing abandoned buffers from blocking later work.
Unique progress extends the thirty-second idle window, bounded by two minutes total; duplicates
cannot extend it. Uncertain sends still retire only the affected peer through the existing native path.

Added optional bounded lossless HDZ/zlib compression with level-1 JDK and Apple system implementations.
Input and declared output limits are checked before allocation; exact size, checksum, one stream
and complete input consumption are required. Raw JSON remains supported, and small or incompressible
messages stay raw. Queue budgets continue charging uncompressed bytes. Saved JSON, full-precision
geometry, canonical hashes and Room version 6 remain unchanged. Application announcements are now
HDL8, requiring matching participating builds; the native SDK pin/service and BLE-only path remain.

Recovery heartbeat and grant reservations now stay held through terminal delivery rather than
mere enqueue, so timer ticks cannot accumulate stale retries. Added bounded payload-size/timing
summaries and queue gauges without endpoint/profile IDs, credentials or document/photo bytes.
Durable majority, promises, current private proofs, consent and per-person undo remain mandatory.

Canvas and read-only archive feedback now shares one lower overlay below the toolbar. Parent
scene errors no longer move the workspace down. Reconnect/dismiss routing, distinct save/action
priority and native permission ownership survive scene changes; Not now uses the same lower slot.
Other source errors remain stored. Phone and desktop previews were rendered and inspected.

Validation: 855 JVM tests, 584 Android host executions including 74 previews, and 13 focused native
iOS executions pass, with zero failures/errors/skips. Android assembly, Mac packaging, the signed
physical-iOS build, both strict app signatures and the helper's radio-free dry-run pass. New cases
model the SDK's global serial byte executor, interleaved priority traffic, terminal receipts,
authority revocation/abort, raw queue budgets and malformed/compression-bomb inputs. A complete
two-person repository session accepts three 512-point full-precision strokes with live ink sharing
a simulated 10,000-byte/second serial path without a false recovery freeze. This is a functional
regression, not a physical latency measurement. Logical packet-loss doubles now drop a whole
application packet consistently across physical fragmentation; existing minority privacy assertions
remain unchanged and pass. Logs: /tmp/huddle-hdl8-functional.log,
/tmp/huddle-native-compression-regression.log and /tmp/huddle-hdl8-ios-build.log.

devicectl initially rejected both wireless installations because their paired developer tunnels
were unavailable. The entrant left the canvas, then connected iPhone and iPad by USB in sequence.
Both matching apps installed in place and launched successfully. Mac quit normally, received the
matching signed bundle and reopened through LaunchServices. A merging bundle copy initially
retained obsolete hashed JARs; signature verification caught this before launch. The bundle was
replaced from a verified clean staging directory and its final signature passes. Application data
was not reset. Requested a fresh Mac/iPad three-second Pencil curve and Hello there retest, retaining
the session for about a minute. The physical drawing/stability result is pending.

No live screen access, formatter/analyzer maintenance, version-catalog change, commit or push
occurred. The entrant's devicectl preference is retained; use wireless when its developer tunnel is
available, and explain the actual connection failure before requesting USB.


### HDL8 physical drawing retest failed — December 2

The entrant reports that Pencil drawing on iPad did not sync and the other devices lost connection. The Mac size/timing log shows roughly 0.6–0.8 seconds for many 283-byte native deliveries, increasing application queue depth, then delivery failures and native disconnects. Later recovery proposals were fenced by newer terms. These are observations, not proof of an ATT MTU or a specific native failure. Earlier passing doubles used a byte-proportional delay and did not model this large per-payload cost. The source implementation is not physically accepted; diagnosis continues without erasing saved work or weakening durable-majority authorization.

## Comprehensive README and essay revision — December 2, 2026

Replaced the root README with a project introduction, five linked badges, six actual Compose
preview screenshots, platform support matrix, native setup instructions, feature walkthrough,
architecture and persistence overview, validation commands, troubleshooting and attribution links.
Setup covers Android, physical iPhone/iPad, macOS and the Windows/Linux private editor. It preserves
the unsupported nearby boundaries and explicitly records the failed latest Apple drawing retest.
The screenshot directory records preview sources, dimensions and SHA-256 hashes; these curated
documentation images are neither test goldens nor evidence of physical multi-device operation.

Rewrote `CONTEST_ESSAY.md` to exactly 300 words in a more direct, lightly humorous voice. Relevant
offline-display and keyboard work connects the entrant's background to Huddle and shared Kotlin;
the essay acknowledges AI assistance and outstanding real-device limitations.

Validation: local README links resolve, all five badge URLs returned SVGs successfully, screenshot
dimensions/hashes match their source record, and the rendered introduction, gallery and setup were
visually inspected. Essay word count and scoped whitespace checks pass. This was documentation
and existing-image curation only; no application code, Gradle build, radio acceptance or final
formatter/analyzer result is claimed. The final maintenance gates remain deferred until feature
coding is complete. Removed the completed README item from the unfinished contest list.

### Entrant voice revision — December 2

Adopted the entrant's supplied humanized essay wording and trimmed its 358 words to 300.
Preserved the ELIZA aside, Connect Four joke and original ending; cut repeated phrasing
while retaining the experience-to-Huddle connection, shared Kotlin explanation, AI disclosure
and device-testing limitations. Word count and scoped whitespace checks pass; no code changed.


### Paused by entrant — December 2

The entrant asked to pause because the laptop is closing. All source edits are saved. The HDL8 physical failure remains unresolved for acceptance. Work in progress is now HDL9: ordered bounded per-peer recovery fanout, replay of an exact current durable commit to a late voter, unique-progress bounded waits, whole recovery payload compression and 484-byte frame bodies/512-byte total frames. Optional size-only native packet metrics are integrated into build preparation. A scoped 19-test run passed before the final commit-replay/frame-size/thread-visibility edits; new minority catch-up and progress-wait regressions are written but not yet run. No final functional/native build, package, installation, lint, commit or push was performed for HDL9. Resume with the new scoped regressions, then broader functional validation and matching device builds; preserve saved device work before replacement.

## README voice and winning-entry benchmark — December 2, 2026

Reviewed the public READMEs of four past winning entries. Huntit, Clarity and ClipWhisper are
linked from the [current official winners list](https://kotlinconf.com/contest/); TinyComposer
is linked from the [2025 winners announcement](https://kotlinfoundation.org/news/kmp-contest-winners/).
These were their public repository pages as reviewed today, not frozen contest-submission copies.

| Reference | Useful presentation pattern |
| --- | --- |
| [Clarity](https://github.com/reivaj-gg/Clarity) | Visible screenshots/demo and a dedicated walkthrough for evaluators. |
| [Huntit](https://github.com/AdrianIkeaba/huntit) | Platform setup, named app controls and steps for trying each feature. |
| [ClipWhisper](https://github.com/Abderrahman44/ClipWhisper_KMP) | Short motivation, an explanation of the connection flow and platform build commands. |
| [TinyComposer](https://github.com/lemcoder/TinyComposer) | Specific control/gesture instructions and documented save behavior. |

Rewrote Huddle's README in the entrant's direct first-person voice without humor or promotional
claims. Added a starting path for one device, two physical devices and code review; strengthened
walkthrough results and linked shared Kotlin responsibilities to actual source files. Kept the
native setup, feature limits, all 14 fenced command/configuration/tree blocks, five badges and six
screenshots. The latest failed Apple drawing test, unsupported adapters and pending screencast
remain explicit. No numerical claim of being better than another entry is made.

Validation: all 49 local references in rendered HTML resolve, internal navigation anchors resolve,
image descriptions are present and the introduction, setup and source-map renders were inspected.
Scoped whitespace checks pass. Application code and the 300-word essay were untouched; no Gradle
or final formatter/analyzer gate ran for this documentation change. Removed the completed README
revision claim from the unfinished contest list.


### HDL9 resumed functional validation — December 2

Resumed at the entrant’s request. The complete latest shared source passes 880 JVM tests and 527 Android host tests with zero failures/errors/skips; Android assembly and signed desktop packaging pass. The focused iOS run passes 25 native tests covering normal/recovery compression and the UIKit alert. Nine original SDK-preparer tests and eight opt-in packet-metrics overlay tests pass. Strict Mac bundle validation and the helper’s radio-free dry run pass at the unchanged pinned SDK revision.

The 37-case scoped regression run covers measured-style 600 ms serial-frame overhead, full-precision three-voter convergence without campaigning, exact late minority acknowledgement after majority completion, ordered subsequent proposals, guarded current-commit replay, stale packets, unique page progress, absolute/idle deadlines, cancellation and malformed compressed payloads. These remain simulated/native-code checks; they do not establish real drawing speed or stability. The physical iOS build is in progress; HDL9 is not installed yet. The latest physical HDL8 test remains failed. No formatter/analyzer maintenance, commit or push ran.

The matching physical-iOS build completed successfully, and both Apple app bundles pass strict signature verification with the stable application ID. No HDL9 installation has occurred: devicectl reports both paired mobile developer tunnels unavailable. The entrant has been asked which devices can be unlocked/kept awake and to leave open canvases before replacement. A further four-voter measured-overhead stress regression is being prepared while device access is pending.


### Paused again by entrant — December 2

The entrant requested another pause. No HDL9 app was installed or launched on any device; matching signed packages remain built locally. The entrant said iPhone and iPad are available, but the most recent devicectl list still reported their developer tunnels unavailable. No live screen access occurred.

The extra four-voter stress test initially attempted drawing before the final guest completed opening. Strengthening the fixture readiness condition exposed that its acceptance call returns before native admission completes, unintentionally exercising late-membership reconfiguration. The fixture now waits for actual private admission before opening and requires connected CANVAS phase, matching document, ready editor and ACTIVE recovery under its existing thirty-second waits. The last scoped run is /tmp/huddle-hdl9-admitted-opening.log; inspect its result before continuing. These are test-only changes after the passing full functional/native builds. Do not equate earlier passing weak-readiness checks with four-device physical acceptance. Formatting/analyzers, commit, push and device replacement remain deferred.

- HDL9 resumed validation: all 881 JVM tests passed, including the strengthened three- and four-voter slow-link fixtures. Updated and launched the signed Mac app (radio READY). devicectl confirmed iPhone installation, then timed out launching it. iPad install returned CoreDevice 4016. The physical Pencil retest remains pending.
- The iPad developer connection recovered and devicectl confirmed installation of the matching HDL9 app. The iPad remote launch timed out and the iPhone reported a locked screen. Both devices can now open the updated app manually.

- Physical HDL9 Mac/iPad retest: the first Pencil stroke appeared on Mac. After about five seconds the iPad briefly showed the waiting room, then reopened the canvas with an interruption notice. Back showed the Mac profile alongside the notice. Mac logged 512-byte negotiated/current packet sizes, a native failure and two disconnect events, then a fresh public identity. The callback log does not identify the triggering payload or prove the cause.
- Updated Apple sender receipt handling, deduplicated disconnect callbacks, scoped transfer notices to their endpoint and automatically requested credential-bound session resume on host rediscovery. All 882 JVM tests passed. devicectl installed the build on iPad and iPhone. With a physical Mac host and iPad guest, Device Hub drags produced three shared objects across pauses; both diagonal lines appeared on Mac. The Mac retained a stale notice from before admission. Scoped additional helper errors to their endpoint and reinstalled the signed Mac build. Physical Apple Pencil cadence remains unmeasured.

### December 3 — drawing instrument tray

The shared canvas opens with the pencil raised in an eight-instrument tray. Switching instruments animates their vertical positions over 210 ms. The tray scrolls on phones. Pixel erasing cuts ink into disconnected runs while object erasing removes a whole object. A freehand region selects enclosed object centers and grouped siblings. The ruler draws a straight segment with local tick marks. Five nibs have distinct rendering in the editor and PNG export.

HDL11 carries the nib and pen-up boundaries. Older saved ink loads with its original pen appearance. Regression coverage includes nib rendering, saved and preview geometry, conditional undo, edits arriving during an erase gesture, lasso selection, straightedge endpoints, double-tap eraser selection and the transition between raised tools. The final functional run passed 903 JVM tests and 615 Android host checks, Android assembly and desktop packaging. Tablet, phone and desktop Compose renders were inspected.

The instrument tray now adapts to the available width, shows frosted edges when more tools are available, and lifts hovered instruments. Draw toggles the tray and restores the last instrument. The sidebar has been removed. Both erasers have five selectable sizes. The shared JVM suite, Android assembly, desktop packaging and screenshot recording passed for this revision.

Live canvas Back now saves the local checkpoint and returns to Nearby while the session continues syncing. Nearby exposes Return, confirmed Leave and an invitation to a different huddle. An unchanged viewport size no longer cancels a stroke. The edge-to-edge canvas protects controls from system insets. The compact tray includes a rainbow color picker, Add, and a half-visible instrument with a tint-free trailing blur when tools overflow. All 916 JVM tests and 620 Android host checks passed. The user-reported 20-second iPad-to-Mac drawing delay remains tracked separately.

### December 3 — drawing thickness circles

Tapping the active pencil, pen, fountain pen, brush or highlighter opens the existing drawing
inspector with five circle presets for base widths 1, 3, 8, 16 and 32. Circle diameters increase
with the chosen base width and the selected option uses the same white highlight as the eraser
picker. Each choice has a 44 dp target, radio-button semantics, a localized Width description
and the enabled/disabled pointer behavior. The slider remains available for intermediate values.

The control is shared Compose code and emits the existing WidthSelected event. Instrument
selection, nib scaling, stored ink and protocol behavior are unchanged by this feature. The
workspace's concurrent transport work uses HDL12; participating installs were updated together.

Validation: three focused headless regressions cover all five instruments through a committed
stroke, phone layout and intermediate slider values, and disabled choices. The full functional
run passed 937 JVM tests and 638 Android host executions with no failures, errors or skips.
Android assembly, Mac packaging, screenshot recording and the signed physical-iOS build passed.
Phone and desktop width-inspector PNGs were inspected. Logs: /tmp/huddle-stroke-width-test.log,
/tmp/huddle-stroke-width-functional.log and /tmp/huddle-stroke-width-ios.log. Source whitespace
checks pass; final formatter/analyzer maintenance remains deferred until feature coding is done.

Installed the certificate-signed Mac app through a verified replacement bundle and opened it.
Installed the Android emulator update without clearing data. devicectl installed the same iOS
build on iPad and iPhone; iPad launched successfully, while iPhone launch was denied because the
device was locked. Application IDs and saved data were preserved. No physical Android device
was available. Removed the completed thickness-control item from CONTEST_TODO.md.

Windows/Linux offline nearby work: added an explicit FEF3 candidate scan and Weave socket introduction probe to the WinRT/BlueZ helper. The deliberate radio tests need no LAN or internet. All 15 helper tests passed on the Mac with fake peripherals. Production secure-core integration, peripheral advertising, desktop packaging and real Windows/Linux interoperability remain open.
