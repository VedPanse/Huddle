> **Current parity follow-up:** iOS and both browser backends now implement photo/profile preparation and PNG encoding; browser downloads and iPhone populated-file export staging are implemented. The immediate Start a private canvas action works independently of nearby support. Native codecs/staging, browser APIs, shared tests and current builds pass; physical/provider, browser persistence/offline reload, and unsupported nearby targets remain in `CONTEST_TODO.md`. The older limits and future-scope passages below are historical.

> **Implemented canvas update:** Huddle now opens profile setup on every fresh launch with saved values prefilled, then Nearby. Create huddle opens the expansive workspace; local saved drafts/accepted archives appear below the home hero. Current detailed canvas/game/media/replay flows are documented in `MobileApp/CANVAS.md`. The older prototype milestone and validation text below is retained as history. Protocol is now HDL3 and database version 4.

# Huddle Nearby Prototype User Flow

The implemented macOS/Android experience includes genuine nearby identities, explicitly accepted drawing, six Orbital colors, visible internal-fluid planet motion, and local saved canvases below nearby people. The corrected build passed fresh scoped gates and motion inspection: zero configured lint issues, 163 JVM tests, and 153 Android host executions including 69 previews, with no test failures/errors/skips. The refreshed packaged-Mac hero was observed changing. Android assembled successfully but was not reinstalled/launched in this correction pass. Physical Mac↔Android and packaged Bluetooth permission behavior remain unverified.

## First use and foreground discovery

1. Open Huddle directly, without an account, cloud lookup, quiz, or paywall.
2. Choose the public name and optional photo nearby Huddle users will see. Prepare the photo locally as a 128 × 128 JPEG thumbnail, at most 16 KiB. The receiving side validates JPEG dimensions before decoding; images over 192 × 192 are rejected.
3. Choose an Orbital color: **Emerald** by default, or **Lava, Amber, Rose, Glacier, Violet**. The choice is saved with this device's profile and exchanged with nearby profiles. A chosen photo remains the identity image; the color changes the planet fallback and main Orbital hero, without tinting the photo.
4. Explain public visibility and request the applicable nearby-device/Bluetooth permission. Bluetooth must be on. Do not ask for a shared Wi-Fi network, hotspot, or address.
5. Once profile and permissions are available, automatically discover and advertise while foregrounded. Subsequent launches load the saved identity. Only genuine profiles populate the list; an empty production list stays empty until a real person appears.
6. Edit the name, photo, or color through Edit profile. Profile changes preserve an existing accepted activity. Do not extract a private account photo or persist a directory of discovered profiles.

PlanetFlow visibly deforms the original texture inside a steady sphere, with broad moving fluid-like light and shadow masses. Its nominal circulation is 12 seconds, with display-paced draw updates at approximately 60 fps (a 16 ms minimum update interval). The original outer silhouette and specular rim remain still. Lifecycle pause/resume, reduced-motion/duration-scale behavior, small still avatars, and fixed inspection phases are preserved. Motion must remain responsive alongside drawing.

## Nearby people and past huddles

After selecting at least one person, replace the home title with **Create huddle**. This opens the working canvas and keeps the chosen invitations pending until recipients accept. Hosts can draw before acceptance; no unaccepted identity gains access or becomes an admitted participant. The explicit desktop demo supports this flow and local drawing in memory, without radios or persistence. Enabled clickable controls use a hand pointer on desktop; disabled controls retain the normal pointer.

1. Keep the large personal planet centered on home even when other people are nearby. Show nearby identities in a compact horizontal rail at the top, with live planet gradients. Tapping a person sends the existing invitation and adds their smaller live planet to the central orbit while pending; pending invites remain labelled and do not grant drawing access. Accepted identities can also appear in the orbit when viewing Nearby. The explicit five-person desktop demo simulates these selections in memory only.
2. Scroll below nearby people to see **Past huddles**, with participant names, local dates, and a small canvas preview. History exists only for accepted activities recorded by this build; public-profile exchange, pending invitations, and declined invitations create no saved huddle.
3. Load history in pages of 20. Request another page to see more; all saved records are retained rather than deleted after a fixed count.
4. Tap a saved huddle to open its full canonical canvas in a read-only view. Return to nearby/history without sending strokes or contacting the former host. Opening an archive does not rejoin, resume, or make an ended activity available to other devices.

History list previews sample at most 24 strokes and 64 points per stroke while retaining endpoints. The complete accepted board is stored separately and loaded only when opened. Archives keep activity identity, accepted drawing data, participant names, and dates; they exclude endpoint identifiers, profile photos, and admission/resume credentials.

## Start and leave a drawing activity

1. Select a nearby person and send an activity invitation.
2. Show the sender's chosen identity with explicit accept/decline actions. Automatic native approval for public profiles does not admit anyone to a board.
3. Declining grants no activity access. Accepting admits the participant and delivers the host's authoritative snapshot.
4. Draw with immediate local previews and ordered accepted shared strokes. Open tools to change named color and bounded pen width without recreating the activity.
5. The host can invite more people and clear after confirmation. Participants can leave; the host can end the activity.
6. Coalesce accepted-state archive checkpoints over a nominal 500 ms window. Explicit Leave flushes accepted work before session teardown. Host-end and disconnect paths also attempt to preserve the latest accepted snapshot.
7. Return to nearby and scroll to the saved result. Host termination revokes live admission; the archive is a local copy, not a running room.

Recording begins with the new archive implementation. Earlier in-memory sessions cannot be recovered. Draft or disconnected edits that the host never accepted are not saved as accepted work. Checkpoints and a best-effort final close flush reduce loss, but abrupt process termination can lose the latest checkpoint window and any outstanding storage write; app-close callbacks cannot guarantee completion before process exit.

No production room-code/address field or QR joining requirement appears. Remove routine “Connected locally,” “LOCAL / READY,” same-Wi-Fi, and no-internet badges. Empty states, decisions, and failures have useful actions without technical status decoration.

## Failure, recovery, and upgrades

- Denied permission or disabled Bluetooth exposes allow/settings/retry actions while retaining the chosen identity. Queued discovery callbacks cannot reopen public visibility after backgrounding.
- Stop foreground visibility on backgrounding and resume on return when permitted. Existing activity channels have their own lifecycle; unrestricted background broadcasting or hosting is not promised.
- Keep accepted work visible while an activity channel is disconnected, pause shared input, and receive a fresh accepted snapshot before drawing resumes. Returning to range does not authorize a new activity or merge unaccepted edits.
- Unsupported platforms report capability honestly. Windows, Linux, iOS, and web do not silently switch to LAN.
- Database v1/v2 upgrades migrate to v3, preserving existing profile and older app data while adding saved canvases and the chosen Orbital color. A migration does not invent old session history.
- The nearby profile format now uses the **HDL2** announcement prefix and service ID **com.kotlinfoundation.koko.huddle.nearby.v2**. Update both apps; older protocol builds are deliberately excluded rather than mixed into the new profile exchange.

## Validation boundary

macOS uses the pinned official Nearby Swift BLE helper; Android uses Google Play services Nearby Connections. Install dependencies beforehand and keep apps foregrounded. No fixed range, latency, or throughput is established without hardware measurements.

**Current corrected-fluid validation:** The corrected internal-fluid renderer passed fresh automated gates, captured-motion inspection, and a packaged-Mac runtime check. The final run passed in 40 seconds with the configuration cache stored: zero configured Spotless/ktlint issues, 163 JVM tests, and 153 Android host executions including 69 previews, with zero test failures, errors, or skips. Android assembly, shared JS/Wasm compilation, desktop packaging, and deep bundle-signature verification passed. Six motion tests now include live production-renderer capture. The polished palette and actual frames at 0, 1, and 3 seconds were inspected, including soft gel blending. A live-clock capture recorded 300 actual 352 × 352 frames at 40 ms intervals, covering the nominal 12-second period of the 176dp hero at 2× density. After one second, 81.49% of measured interior pixels exceeded an RGB-sum delta of 15; a separate actual-176px test exceeded its 10% changed-pixel requirement. These measurements establish visible image change, not a measured device frame rate or pixel-perfect loop closure. The updated packaged Mac was reopened and its hero was observed changing, with the full Nearby UI visible. The latest Android build was assembled but was not reinstalled or launched during this correction pass. Physical Mac↔Android radio behavior and packaged Bluetooth permission attribution remain unverified.

Motion artifacts are under `MobileApp/shared/build/reports/orbital-motion/emerald-hero/`: `orbital-motion.gif`, `motion-metrics.json`, and the original PNG frames. The review capture runs at 25 fps; production drawing remains display-paced at approximately 60 fps.

**Historical validation before the internal-fluid correction:** animation/reduced motion, six-color persistence/exchange, archive paging/read-only behavior, database v1/v2→v3 preservation, UI events, watchdogs, backpressure, and private-error handling passed automated checks. The 35-second gate run reported zero configured Spotless/ktlint violations, 162 JVM tests, and 153 Android host executions including 69 previews; Android assembly, shared JS/Wasm compilation, desktop packaging, deep signature verification, and the radio-free helper dry run also passed. The palette, new phone/desktop history, read-only saved canvas, Lava profile, and updated nearby view were visually inspected. The refreshed packaged Mac retained the existing Ved profile; Edit profile exposed all six colors, Lava preview appeared orange, Cancel kept Emerald, and scrolling reached the real empty Past huddles section. The Android APK was updated and the known AppActivity launch command succeeded with exit 0. These limited checks do not verify a physical Mac↔Android session or packaged Bluetooth permission attribution.

Corrected-renderer source gates, six motion tests, live capture inspection, and the packaged-Mac motion check passed. Physical acceptance must separately demonstrate actual names/photos/colors, decline/accept boundaries, live drawing without internet or shared Wi-Fi, lifecycle and permission behavior, then local archive reopening after leaving/restarting. Use `:desktopApp:runDistributable` or the generated `Huddle.app` for packaged Mac permission attribution.

Legacy code/address LAN joining remains internal/test-only. General files, full-size photo sharing/editing, games, export, live rejoining from archives, and further native adapters remain future scope.
