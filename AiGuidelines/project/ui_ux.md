# Huddle — Orbital

## Current canvas direction — approved Freeform reference

The latest November 28 reference is the supplied desktop Freeform screenshot. Use its composition with a plain black canvas, no grid, a left huddles sidebar, compact top insertion/document/session controls, bottom-left private zoom and a compact drawing capsule at bottom center. The sidebar shows actual current participants and opens saved history; do not invent board categories or counts. Keep the Orbital home and identity system.

Use ordinary frosted controls: real backdrop blur, a neutral dark tint, and a faint uniform border. Refraction, dispersion, illuminated lens rims, sheen and glossy shadows are disabled. The Compose canvas is the sole capture source; frosted controls remain siblings. Android versions without backdrop blur retain tint. Keep original vector instruments and system sans-serif chrome. No visual asset is loaded over the network.

Phones wrap the header and place zoom above the bottom drawing capsule. Drawing settings and selection inspectors open above the capsule and scroll in short windows. Tool selection stays separate from settings; leaving Select clears its selection and releases reservations. Every existing feature remains reachable through insertion, People, or the Canvas menu. Preserve independent cameras, gestures, keyboard shortcuts, read-only archives, consent and disconnected edit gating.

## Current presentation rules

Use the retained Orbital home and dedicated full-page profile setup/edit form. Preserve local strings, six named colors, actual profile photos, accessible names/selected-state semantics, scrolling on short screens and keyboard/back behavior. Enabled interactive desktop controls show the hand pointer; disabled controls show the normal pointer. Motion respects lifecycle and reduced-motion settings; no essential state is conveyed by animation or color alone.

The current source defines the nearby/group selection sequence. Staged identities and pending invitations must remain distinct from admitted members; decorative orbiting never grants access. Private drafts and accepted archives are separate, and archives open read-only with Edit a copy. File-action progress remains nonmodal, bounded and honest about cancellation/save completion.

Tapping a nearby identity sends its invitation immediately. The inviter stays on Nearby while accepted guests see the waiting room and wait for the host's board choice. Create huddle opens Huddles together; New huddle or a past-board card opens that canvas for admitted guests, including later acceptances. History includes a larger former group only when it contains every selected identity and the host. Returning from the chooser keeps the waiting room open; Cancel huddle ends it. Invitation progress is per person, so sending one invitation does not disable the rest of the rail.

Past-huddle cards show the title, people and date with their canvas preview. Omit object counts; retain the private-draft or saved-huddle distinction in general saved history.

`../../MobileApp/CANVAS.md` defines current tools, menus and responsive layout. `../../PROGRESS_FEATURES.md` and platform acceptance records contain evidence; do not copy historical counts as fresh results.

## Historical design and validation notes

The following section records earlier visual exploration and dated validation. Its grid, optical-glass, unimplemented-tool, invitation-on-tap and platform-status statements are superseded by the approved current section, the live source and CANVAS.md. It is reference history, not an instruction to revert the current canvas or change admission behavior.

## Earlier design notes

The approved direction is [Huddle / Orbital in Figma](https://www.figma.com/design/ZMuJLfrwsXPM7gTInRpfAq?node-id=11-286): near-black space, compact sans-serif labels, illuminated objects, warm atmosphere, and optical glass. Visible internal-fluid motion, six saved profile colors, and local canvas history are implemented. The latest user-approved Nearby revision keeps the central hero visible, moves people into a compact top rail, and shows selected pending/admitted people as live orbiting planets. **The transparent icon-above-name rail refinement passed automated/preview checks and repeated interactive-demo observation.** Earlier layout results remain historical evidence. Physical nearby/permission behavior remains unverified.

## Visual identity and motion

- Enabled clickable controls show the hand pointer on desktop. Decorative art and the drawing surface do not inherit a button pointer.
- Once a nearby identity is selected, replace “Your people, right here.” with a **Create huddle** action that opens the working canvas. Selected invitations remain pending until accepted; the local host may draw while waiting. The explicit desktop demo supports the same local flow in memory.

- Black `#000000` surrounds content; graphite `#161616` supports fields and secondary actions. Chalk `#F8F9F7` is primary text/action; secondary text is `#B0B2B2`.
- IBM Plex Mono and its SIL Open Font License are bundled. Runtime rendering does not fetch fonts or planet artwork from the internet.
- Named Orbital identities are **Emerald** (default), **Lava, Amber, Rose, Glacier, Violet**. Edit profile exposes all six with labels and selected-state semantics. Save the choice locally and exchange its stable identifier with nearby profiles.
- Preserve chosen profile photos and their public-profile exchange. The selected color controls the main hero and a person’s gradient planet. Where the profile UI displays a photograph, keep the actual photo and do not recolor it. Names always come from genuine profiles. No production fixture becomes a nearby person.
- PlanetFlow produces clearly visible fluid texture deformation **inside** the sphere, with full-opacity texture warping and broad moving light/shadow masses. Keep the original silhouette and specular rim still. Use a nominal 12-second circulation and display-paced draw updates at approximately 60 fps (a 16 ms minimum interval), without rebuilding the screen on each update.
- Pause motion with lifecycle visibility, respect reduced-motion/duration-scale settings, and show a stable phase for still/inspection rendering. Small avatars remain still by default; the Nearby rail and orbiting gradient icons explicitly opt into live motion with `animateSmall = true`. Use a 16 × 16 mesh for small artwork (below 64dp or at most 128 physical pixels) and 32 × 32 for the normal-size hero. Motion must not delay pen input, hide names, or become a requirement for understanding state.
- Use centered pill labels without decorative square brackets. Glass controls have a dark optical center, thin illuminated rim, and asymmetric highlights. Every implemented action has a name and a comfortable touch target.
- Preserve the dark identity across surfaces, system bars, and native launch background. Mint `#A9F4C5`, cobalt, coral, and honey are named drawing colors; brush color and Orbital identity color are distinct settings.
- No routine “Connected locally,” “LOCAL / READY,” same-Wi-Fi, or no-internet status strips. Reserve feedback for decisions, useful empty states, failures, and recovery.

## Screens and behavior

Destinations share the Huddle ViewModel/repository; navigation must not rebuild transports or restart an accepted activity.

1. **Profile:** chosen name, optional locally prepared 128 × 128 JPEG thumbnail of at most 16 KiB, six-color selector, and concise public-visibility explanation. Allow editing/removing the photo while preserving the saved color. Validate received JPEG dimensions before decoding, with a maximum of 192 × 192.
2. **Nearby home:** always retain the central hero in the saved Orbital color, after profile and permission availability. Actual nearby people occupy a compact top rail rather than replacing the hero with a large grid. The rail and selected orbiting planets use live gradients, including small icons. Never show code/address forms, invented peers, or manual network setup instructions.
3. **Past huddles:** scroll below nearby people into local history cards with participant names, dates, and canvas previews. Query 20 items initially and offer another page; retain every record. Empty history is honest and does not imply old in-memory work can be recovered.
4. **Saved canvas:** tapping a history card opens the full canonical board read-only. Keep a clear return action and saved context. Do not enable drawing, send events to the former host, or imply live rejoining.
5. **Empty/error:** useful permission, Bluetooth, unsupported-adapter, missing-helper, storage, and retry/settings states. Never silently replace nearby communication with LAN.
6. **Invitation:** actual sender identity and direct accept/decline actions. Public-profile exchange is independent from activity admission.
7. **Activity:** warm gray/peach-to-wine-to-coral atmosphere, partial edge orbs, admitted participants, implemented invite/leave/end actions, and an open-canvas action.
8. **Canvas/tools:** midnight/cobalt, a faint micro-grid, actual accepted strokes, named brushes, bounded width slider, and floating glass controls. Empty production boards remain empty. Do not show unimplemented eraser, undo, layers, games, or export controls.

## Nearby rail and orbit revision

The central hero remains the anchor whether the discovered list is empty or populated. Place people left to right in a transparent top rail: each 56 × 84dp column has a 56dp live icon centered above the centered name, with an 8dp icon/name gap and 12dp between people. Use no card, pill, or background behind a person. Keep each name and selection action accessible. The main hero, rail planets, and orbiting planets visibly flow internally. The outer glass silhouettes stay steady while satellites move around the hero. Still/inspection rendering and reduced motion retain a deterministic arrangement without requiring motion to identify anyone.

Selecting a person sends a real activity invitation. Its outgoing-pending state may place that person in orbit immediately, with a readable pending indication. An already admitted person may also appear in orbit. **An orbiting planet never implies acceptance:** pending invitations remain distinct from actual admitted participants, and the recipient must still explicitly accept before sharing a canvas. Decline, expiry, loss, and admission changes must follow repository state rather than decorative animation. Do not invent accepted people to complete an orbit.

Keep Past huddles below this composition in the same scrollable home, with the existing visible scroll action, paged local cards, and read-only saved canvases. Do not replace history with the orbit or let orbital navigation send edits to an archive.

The explicitly enabled desktop demo supports interactive selections in memory. Selecting one of its five fictional people only adds a simulated pending invitation/orbit; it does not simulate remote acceptance, create an activity, invoke radios, or write profiles/history. Supported demo name/color edits are also temporary. Restarting the fixture resets its state, and ordinary launches use real discovery.

The transparent rail refinement passed `/tmp/huddle-clean-nearby-rail.log` in **42 seconds**, with the configuration cache stored: **zero configured lint issues**, **168 JVM tests**, and **156 Android host executions including 72 previews**, with zero failures, errors, or skips. Android debug assembly and desktop packaging passed. Shared JS/Wasm compilation was not rerun for this style pass; the preceding pass covered it. Orbit UI and explicit 40dp live-motion coverage remain passing.

Final phone and desktop screenshots show all five plain live planets centered above their names, without backgrounds or pills. In the reopened packaged demo, Alex, Mia, and Sam were selected sequentially; each produced a named pending satellite. The final raised window retained the central hero, all five rail icons, and the three orbiters, and was left open. These are interactive fixture observations, not remote consent or radio verification. Android was built but not launched; physical nearby interoperability and packaged Bluetooth permission behavior remain unverified.

## Saved-work data and lifecycle

History captures accepted activity identity, canonical drawing data, participant names seen in the activity (bounded to 48), start/update dates, and a sampled preview. List previews contain at most **24 strokes × 64 points**, sampled with endpoints retained; full-resolution board data is loaded only on opening. Canonical data is not replaced by the thumbnail. Do not persist endpoint identifiers, profile photos, or admission/resume credentials in history.

Coalesce active accepted-state checkpoints over a nominal **500 ms** window. Explicit Leave flushes accepted work before teardown; host-end and disconnect also attempt preservation. A best-effort final close flush is additional protection, not a guarantee against immediate process exit. Abrupt termination can lose the latest checkpoint window plus outstanding storage I/O. Unaccepted drafts and disconnected edits are not archived as accepted work.

Recording starts with this implementation. Prior in-memory sessions are unrecoverable. Ending an activity revokes admission; reopening its local archive never recreates a room or contacts former participants.

Database v1/v2 upgrades migrate to **v3**, preserving existing profiles/older tables and adding Orbital color/history. Nearby profile exchange uses **HDL2** and **com.kotlinfoundation.koko.huddle.nearby.v2**; both apps must update, and old builds must not be mixed into the new exchange.

## Responsive layout and accessibility

Phones preserve the central object even when people are present, with a compact top rail and selected orbiting planets. Nearby people and past huddles share one scrollable home; controls remain reachable in short windows and with larger fonts. Use safe areas/keyboard insets and at least 48dp touch targets.

Desktop uses generous Orbital space with the same persistent hero, compact top rail, and orbit, followed by an adaptive history layout. The live canvas occupies the workspace with useful activity actions alongside; archived boards use the same normalized geometry without live controls. Do not reserve panels for IP addresses or diagnostics.

Keep normalized 4:3 board geometry. Center its input viewport with faint extent marks; reject letterbox margin starts and end active gestures before resize changes the mapping. Both live and saved boards use consistent rendering.

Pure screens render state and emit sealed intent. ViewModels own presentation/submission, repositories own accepted activity and local archives, and platform adapters own permission dialogs and radios. History lists use lightweight summaries; selected archives load their complete board separately.

Names, photos, invitations, colors, brushes, history cards, icons, and canvases need useful semantics. Selected color must be expressed by a name/selection state, not color alone. Preserve keyboard focus, back navigation, clear confirmation, and disabled drawing for disconnected or saved boards.

## Presence, platform, and verification boundaries

Start discovery/advertising only while foregrounded after profile and permissions are ready. Backgrounding stops public visibility; accepted channels are handled separately. Do not promise unrestricted background broadcasting or hosting. Peer-supplied profiles are not verified real identities, and automatic native channel approval never grants activity access.

Android uses Google Play services Nearby Connections. macOS uses the official Swift SDK pinned to `a2ba4a485152f4ea648e56ab09d4a1a27311487b` through the BLE helper. Windows, Linux, iOS, and web keep explicit unsupported nearby adapters and their source targets. Legacy LAN is internal/test infrastructure.

**Historical corrected-fluid validation (before the Nearby rail/orbit revision):** The corrected internal-fluid renderer passed fresh automated gates, captured-motion inspection, and a packaged-Mac runtime check. The final run passed in 40 seconds with the configuration cache stored: zero configured Spotless/ktlint issues, 163 JVM tests, and 153 Android host executions including 69 previews, with zero test failures, errors, or skips. Android assembly, shared JS/Wasm compilation, desktop packaging, and deep bundle-signature verification passed. Six motion tests now include live production-renderer capture.

The polished palette and actual frames at 0, 1, and 3 seconds were inspected, including soft gel blending. A live-clock capture recorded 300 actual 352 × 352 frames at 40 ms intervals, covering the nominal 12-second period of the 176dp hero at 2× density. After one second, 81.49% of measured interior pixels exceeded an RGB-sum delta of 15; a separate actual-176px test exceeded its 10% changed-pixel requirement. These measurements establish visible image change, not a measured device frame rate or pixel-perfect loop closure. The updated packaged Mac was reopened and its hero was observed changing, with the full Nearby UI visible. The latest Android build was assembled but was not reinstalled or launched during this correction pass. Physical Mac↔Android radio behavior and packaged Bluetooth permission attribution remain unverified.

Motion artifacts are under `MobileApp/shared/build/reports/orbital-motion/emerald-hero/`: `orbital-motion.gif`, `motion-metrics.json`, and the original PNG frames. The review capture runs at 25 fps; production drawing remains display-paced at approximately 60 fps.

**Historical validation before the internal-fluid correction:** the feature gate run passed in 35 seconds with the configuration cache stored: Spotless 8.10.0/ktlint 1.8.0 reported zero configured violations; 162 JVM tests and 153 Android host executions including 69 previews passed, alongside Android assembly, shared JS/Wasm compilation, and desktop packaging. Tests cover database v1/v2→v3/color/archive persistence, retained history paging, read-only UI events, motion/reduced motion, watchdogs, backpressure, and private-error handling. Visual inspection covered the palette/fixed motion phases, all new phone/desktop history views, read-only saved canvas, Lava profile, and updated nearby screen. Deep package-signature verification and the helper's radio-free dry run also passed. The refreshed packaged Mac retained the existing Ved profile; Edit profile exposed all six colors, Lava preview appeared orange, Cancel kept Emerald, and scrolling reached the real empty Past huddles section. The Android APK was updated and the known AppActivity launch command succeeded with exit 0. These limited checks do not verify a physical Mac↔Android session or packaged Bluetooth permission attribution.

Those earlier automated gates, normal-size fluid-motion captures, polished frame/palette inspection, and packaged-Mac observations passed. The earlier rail/orbit composition, interactive demo, and explicit small-orb motion passed the automated/preview checks and runtime observations recorded above; the transparent rail refinement has its own passing checks and repeated demo observations recorded above. The corrected texture visibly deforms while the outside remains steady; lifecycle/reduced-motion behavior remains covered. Physical Mac↔Android names/photos/colors/drawing with no internet or shared network, plus real packaged permission behavior, remain untested. Helper linkage/dry-run, virtual Bluetooth, and loopback tests do not prove the radio path. No range, latency, or AirDrop-like throughput claim is established. Full photo editing, files, games, export, live archive rejoining, and additional adapters remain future scope.

Current plain-row evidence: `/tmp/huddle-clean-nearby-rail.log` passed in 42 seconds with zero configured lint issues, 168 JVM tests and 156 Android host executions including 72 previews, zero failures/errors/skips, Android assembly, and desktop packaging. Inspected phone/desktop previews showing all five live planets above centered names without backgrounds. Reopened the packaged demo, selected Alex/Mia/Sam, and observed the center and three pending satellites with the plain row retained. Demo left open; Android was built only.
