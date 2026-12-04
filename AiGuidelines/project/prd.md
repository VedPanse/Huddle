# Huddle product requirements

## Current authoritative scope

The prior validated additions are nondestructive photo adjustments/filters, 32 MiB file downloads, Connect Four, graceful foreground host handoff and durable private-copy merge review. HDL6 adds persistent explicit downloads across process restart, authenticated descendant-room merge review and majority-based crash recovery. These capabilities and their review corrections pass a functional checkpoint of 650 JVM tests, 426 Android host executions including 64 previews and native builds. Further code-quality maintenance waits until all remaining feature coding is complete, as instructed by the entrant. Physical acceptance remains separate. `CONTEST_ACCEPTANCE.md` records ownership and remaining acceptance; `MobileApp/CANVAS.md` defines exact scope and recovery limits.

Huddle is an accountless, offline creative space with living Orbital identities, explicit nearby activity admission and an expansive shared canvas. Native collaboration needs no internet or common Wi-Fi. The implemented canvas includes typed objects, drawing/selection tools, photos and explicit-download file cards, widgets/templates, Draw & Guess, private drafts, read-only accepted archives, replay and deliberate PNG export.

Current application targets are **Android, iOS and JVM desktop**. The user retired the web application and JS/Wasm targets on November 28, 2026. This supersedes the original web vision, browser-only future proposals and instructions to preserve every original target. Dated browser test observations below remain historical evidence, not current build, launch or acceptance requirements.

`../../MobileApp/CANVAS.md` defines current behavior, architecture and resource budgets. `../../README.md` defines launch instructions and platform capabilities. `../../PROGRESS_FEATURES.md` records implementation evidence; `../../CONTEST_ACCEPTANCE.md` is the active acceptance backlog. `../../MobileApp/IOS_NEARBY.md` distinguishes observed physical iPhone/Mac results from unverified hardware acceptance. Consult those records rather than inferring current status from the historical notes below.

Preserve independent cameras, host authority derived from admitted endpoints, private game clues, conditional per-person undo, bounded previews/transfers and flush-before-leave. Profile exchange and pending/declined invitations grant no document access. Archives open read-only and fork for editing. Room version 6 preserves migrations 1→2→3→4→5→6. Migration 5→6 adds explicit-download checkpoint/chunk, accepted room lineage and recovery checkpoint tables, plus the branch merged-target receipt. The current application protocol is HDL13; all participating apps must update together. No prior drafts, archives, profiles, assets or compatibility tables may be discarded.

Android, macOS and physical iPhone have native nearby adapters. Windows and Linux use a desktop Bluetooth helper. Linux has passed two-app offline validation with virtual controllers. Windows host testing and physical pairings remain open. The iOS simulator supports local editing. Local editing/media capabilities remain separate from sharing. Do not substitute LAN discovery. No cloud/authentication/AI generation/billing/ads/analytics/notifications belong to the current app.

Profile setup and editing use a dedicated black page. Tapping a nearby person immediately sends an invitation. Accepted guests enter the waiting room while the inviter continues selecting people and opens **Huddles together**. History matches the inviter and every selected invitee, including pending invitations; larger former groups qualify when they contain the whole current group. **New huddle** or a past-board card opens the canvas for all accepted participants immediately, with late acceptance joining the current board. The original archive is preserved, former extra people are not invited automatically, and guests gain no canvas access before the host opens it. **Change people** returns to inviting without closing the waiting room; an explicit Cancel huddle ends it.

HDL6 download consent survives process death only for the original explicitly requested bytes. Fresh native admission, a ready authoritative snapshot, exact owner/generation/resource checks and a matching pinned SHA-256 gate resume; no persisted credential or public UUID restores access. Requests use fresh nonces, and restart completion never launches a save picker automatically. File cards remain explicit-download only.

A private copy may be explicitly reviewed in an authenticated descendant of its accepted source. Lineage is bounded to 32 real checkpoint ancestors; source counters/hashes, original membership, current ownership and host acceptance still govern merging. The private copy/frozen base remain unchanged, and Clear or unrelated activity never silently inherits old edits.

Automatic crash takeover requires a majority of the fixed admitted group. Two of three can recover; one of two cannot. A minority keeps accepted work frozen and may create a private offline copy or reconnect explicitly. Durable promises and terminal markers survive restart; full process restart requires fresh explicit admission before voting channels are authorized again. Takeover creates fresh hosting credentials/identity, preserves public objects and restarts games in fresh lobbies. No background hosting or physical recovery result is claimed before acceptance.

## Historical planning record (not implementation instructions)

The following material records earlier product exploration, superseded milestones and dated validation. Statements such as “future scope,” “current milestone,” “choose a game,” HDL2/v3, or unchecked historical acceptance boxes describe their original stage, not today's implementation. Historical test counts are not current test results. Do not restore features or remove implemented tools based on these passages. The live sources above take precedence.

> **Historical contest implementation (November 28, 2026, before web retirement):** Bounded transient file-action stages, cancellation and safe retry were implemented. Real JS/Wasm application tests verified server-stopped offline reload, Room/profile/photo durability and identical PNG export; separate worker tests verified safe updates and cache repair. Physical iPhone/Mac media and archive reopening were exercised. At that stage, the backlog still included browser accessibility/repaint acceptance and unsupported native adapters. Retired browser acceptance is no longer required. Existing native consent, transport and schema boundaries remain authoritative.

> **Historical parity work (November 28, 2026, before web retirement):** The selected game, rich canvas, replay and native nearby adapters were implemented. iOS and browser photo/profile/PNG codecs had actual platform tests; iOS populated-file export staging and the combined quality gates also passed. The observed physical picker and browser persistence/offline results were documented separately from compilation/codec tests; Android/three-device/range and browser accessibility/visual acceptance were still open at that stage. The current backlog above supersedes those historical browser requirements.

> **Current milestone update:** The rich collaborative canvas is implemented on Android/macOS, including typed objects, local drafts/archives, photo/file handling, PNG export, widgets, templates, saved-change replay and Draw & Guess. See `MobileApp/CANVAS.md` for current behavior/limits and `PROGRESS_FEATURES.md` for validation. Earlier “current milestone” passages below are historical scope notes; future ideas are not promises of implemented capability. Cloud/auth/ads/billing starter features are removed.
>
> **iPhone extension (November 28, 2026):** A physical iPhone BLE adapter now shares the same profile/admission/canvas protocol as macOS, without internet or a shared Wi-Fi network. Both devices discovered each other, accepted an iPhone-hosted huddle, and delivered iPhone drawing to Mac. The initial three-second gesture replayed over twelve seconds; after preview limits and delivery backpressure, the user reported Mac under one second behind in the requested offline-phone retest. This is a qualitative result, not an instrumented guarantee; bidirectional visual confirmation, recovery and range checks remain open. The iOS simulator reports nearby sharing unsupported. iOS media import/export is now implemented and physically exercised, including native Files cancellation, retry and overwrite; the latest acceptance record is authoritative. See `MobileApp/IOS_NEARBY.md` for setup and test boundaries. Button labels use plain text without decorative square brackets.

> **Approved canvas refinement (November 28, 2026):** Follow the supplied desktop Freeform composition with the user's plain-black/no-grid override. Use a collapsible desktop huddles sidebar, compact top tools, a bottom-centered drawing capsule and ordinary frosted controls (blur/tint/faint border, no refraction or glossy lens lighting). Preserve existing capabilities and offline admission/transport boundaries. Phones wrap controls and expose scrollable editing popovers. Tool selection is immediate, and the active drawing control opens settings. This supersedes the earlier vertical-palette design.

# Huddle — Product Vision and Requirements

> **Historical status:** Nearby profiles/accepted drawing, six Orbital colors, local canvas history, and corrected visible internal-fluid motion were implemented. That validation passed: zero configured lint issues, 163 JVM tests, and 153 Android host executions including 69 previews, with zero test failures/errors/skips; Android assembly, shared JS/Wasm compilation, desktop packaging, and deep signature verification passed. Production-renderer motion captures and the refreshed packaged-Mac hero were inspected. The Android build was not reinstalled/launched in that correction pass. Physical Mac↔Android radio and packaged Bluetooth permission behavior were still unverified at that stage; the wider vision preserves future ideas.
>
> **Product:** Huddle, built with Kotlin Multiplatform for the Kotlin Multiplatform Contest.
>
> **Scope convention:** The **current authorized milestone** is nearby names/photos, explicitly accepted drawing on macOS/Android, animated Orbital identities with six colors, and local past huddles with read-only saved canvases. The **full vision** and **proposed contest extensions** preserve later files, full-size photos, games, replay, and export; they are not current implementation promises.

## Goal

Huddle brings nearby people and their devices into one shared space where they can exchange files, draw together, work on photos, and play live games without an internet connection.

The experience begins with nearby sharing, but continues after the transfer: a photo becomes a shared canvas, a canvas becomes a game board, and different devices become different ways to participate.

**Product promise:** Bring your devices. Join a Huddle. Share, create, and play together.

## Product Decisions and Assumptions

| Item | Status |
| --- | --- |
| The app is called Huddle. | Established in the discussion. |
| The original product vision included desktop, iOS, Android, and web. | Historical vision; the authorized current targets are Android, iOS and JVM desktop. |
| Nearby sharing, a live canvas, games, and photo editing belong in the vision. | Part of the original vision. |
| The core experience works without external internet. | Part of the original vision. |
| Discovery and drawing require neither internet nor a shared Wi-Fi network/hotspot. | Confirmed requirement; supersedes the earlier LAN milestone. |
| macOS Desktop and Android are the first native nearby targets. | Confirmed milestone; physical interoperability is not yet tested. |
| Huddle opens to real nearby users with chosen names/photos. | Confirmed; permission and first-use public-profile setup are prerequisites. |
| Joining an activity requires explicit recipient acceptance. | Confirmed; automatic public-profile exchange is separate from activity consent. |
| Nearby visibility is foreground-only. | Current milestone boundary. |
| Nearby home keeps the central personal planet, a top rail of live nearby planets, and smaller orbiting invited identities. | Implemented replacement for the grid. Pending invitation and accepted membership remain distinct. The explicit desktop demo simulates selections in memory. Scoped gates, phone/desktop preview inspection, live small-motion tests, and three runtime demo selections passed; no physical radio claim follows. |
| PlanetFlow visibly deforms its internal texture with a steady silhouette/rim. | Implemented: nominal 12-second cycle, display-paced approximately 60 fps, lifecycle/reduced-motion aware. Fresh motion tests, captures, visual inspection, and packaged-Mac observation passed. |
| Profile identities have six Orbital colors. | Authorized: Emerald default, Lava, Amber, Rose, Glacier, Violet; photos are retained. |
| Past huddles appear below nearby people with saved canvases. | Implemented: local accepted-work archives, 20-item paging, all records retained, read-only opening; persistence, paging, migration, and UI checks passed. |
| A later contest extension contains one cooperative game. | Proposed, outside the current nearby/drawing milestone. |
| The game is the map-based cooperative challenge described below. | Proposed concept, not a selected or tested game. |
| The first release is accountless and free, with no ads. | Proposed product policy consistent with offline participation. |
| Orbital is the approved visual direction. | Established; see `ui_ux.md`. Native capability/platform claims remain bounded by adapter support and testing. |

## Target Audience

The proposed primary audience is small groups of friends who are physically together and use a mixture of phones and computers.

Potential situations include a trip, a shared table, a study session, a workshop, or a location with unreliable internet. Educators and facilitators are a secondary audience; classroom suitability and impact require real testing rather than assumptions.

Users should not need a technical explanation of Kotlin, servers, or synchronization. They should see who is nearby, choose whom to invite, understand what they are making public, and decide whether to join a shared activity. Network setup must not be part of the ordinary flow.

## Meaning of Offline

The confirmed milestone is **nearby native communication without internet or a pre-existing shared network**:

- Open supported Huddle apps in the foreground with Bluetooth enabled and the required permissions allowed.
- Discover actual Huddle users within radio reach and exchange their deliberately chosen public profiles automatically.
- Use a native data channel for the profile and accepted activity; do not require a common Wi-Fi network, hotspot, copied address, room code, cloud relay, or account.
- Install the apps, compatible Google Play services on Android, and bundled native helper on macOS beforehand. Core use and bundled assets must work without external internet.
- Do not equate offline with every radio being disabled. Bluetooth is required for the Mac's current BLE path.

This is an AirDrop-inspired interaction, not a claim to implement Apple's private AirDrop transport or its Wi-Fi throughput. Range, latency, battery behavior, and Mac↔Android interoperability require physical measurement. A shared-LAN test is not evidence that this requirement has been met.

## Current Authorized Milestone

The production loop is **open Huddle → see real nearby names/photos → invite someone → recipient accepts → draw together → leave/end → reopen a saved canvas locally**. First use establishes a chosen public name, optional photo, and Orbital color; subsequent foreground launches load the saved profile and begin discovery after permission. Edit profile offers Emerald (default), Lava, Amber, Rose, Glacier, and Violet. A chosen photo remains the identity image. The color affects the main planet hero and the planet fallback when no photo is present, without tinting the photograph. Names still come from actual discovered profiles.

Selected photos are locally prepared as 128 × 128 JPEG thumbnails of at most 16 KiB. Received JPEG dimensions are checked before platform decoding, with a maximum of 192 × 192. A tiny versioned announcement identifies Huddle/profile data; names, thumbnails, and the chosen color follow on the native channel. Persist only this device's own public profile; a directory of discovered profiles is not stored. Accepted activity archives separately retain participant names, never profile photos or admission credentials. Nearby visibility does not verify real identity or grant board access.

PlanetFlow visibly deforms the original texture inside a steady sphere, with broad moving fluid-like light and shadow masses. Its nominal circulation is 12 seconds, with display-paced draw updates at approximately 60 fps (a 16 ms minimum update interval). The original outer silhouette and specular rim remain still. Lifecycle pause/resume, reduced-motion/duration-scale behavior, small still avatars, and fixed inspection phases are preserved. Motion must remain responsive alongside drawing.

Scroll below nearby people to past huddles with local dates, participant names, and bounded canvas previews. Query 20 records initially and load further pages on request; retain all records. A list preview samples at most 24 strokes × 64 points, retaining endpoints. Store the unchanged canonical accepted board separately and load it only when tapped. Opening the saved canvas is read-only and never contacts/rejoins the old host.

Android uses Google Play services Nearby Connections with cluster/low-power options. macOS uses a bundled signed Swift helper and the official Google Nearby Connections Swift SDK pinned to `a2ba4a485152f4ea648e56ab09d4a1a27311487b`, explicitly selecting BLE. Both the main Mac app and helper contain `NSBluetoothAlwaysUsageDescription`; the generated main-app key was inspected. Test actual permission attribution with `./gradlew :desktopApp:runDistributable` or `desktopApp/build/compose/binaries/main/app/Huddle.app`, rather than the raw Java entry point. The helper rebuilt, was signed/bundled, and passed a radio-free dry run. Before the internal-fluid correction, motion/color/history source gates, desktop package/signature checks, and the helper dry run passed. Packaged-Mac profile/color/history smoke checks and Android install/launch also succeeded for that earlier build. Physical Mac↔Android sessions and the real macOS permission flow remain unverified.

Foreground visibility stops on backgrounding and resumes when appropriate on return. Existing activity channels/lifecycle are handled separately; unrestricted background broadcasting is not promised. At this historical milestone, Windows, Linux, iOS and the now-retired web app used unsupported nearby adapters. Current native adapter support is defined above; unsupported native hosts must not silently substitute LAN.

No live code/address entry or routine “Connected locally,” “LOCAL / READY,” same-Wi-Fi, or no-internet badges belong in production. Keep meaningful empty states, invitations, permission recovery, and activity errors. The earlier Ktor/WebSocket LAN implementation is retained for internal compatibility/tests only.

Current configured bounds include 16 nearby people, eight simultaneous activity participants, 120-byte announcements, and 24 KiB native payloads with bounded framing for larger messages. These are software limits, not tested radio capacity. A live activity remains temporary, while accepted canvas snapshots are now archived locally. Coalesce accepted-state checkpoints over a nominal 500 ms window and flush before explicit Leave; host-end/disconnect paths also attempt preservation. A best-effort close flush cannot guarantee completion before process exit: abrupt termination can lose the latest checkpoint window plus outstanding storage I/O. Unaccepted drafts are not archived as accepted work. Recording begins with this implementation; old in-memory sessions cannot be recovered.

Database v1/v2 upgrades migrate to v3, preserving profiles and existing unrelated data while adding color/history. Nearby profile exchange now uses the HDL2: prefix and service ID com.kotlinfoundation.koko.huddle.nearby.v2; update both builds and avoid mixing older protocol versions. General files, full-size photos/photo annotation, games, export, live rejoining from archives, and additional adapters remain later work.

## Full Product Vision

The following capabilities describe the intended product direction. Their release priority is defined separately so the vision does not become a promise to ship every feature for the contest.

### 1. Discover People and Start an Activity

**Purpose:** Give a group one temporary place for sharing and activities.

On foreground launch, people with supported Huddle installations appear by chosen name/photo after first-use setup and permission. No code, pasted address, common Wi-Fi network, or hotspot is required. A person selects a nearby peer and invites them to an activity; the recipient explicitly accepts or declines.

An accepted activity shows its actual participants and useful controls. Participants can leave; the activity host can end it and clear the board with confirmation. Public-profile exchange remains separate from admission. Additional moderation/locking controls belong to later scope unless implemented and tested.

Chosen names/photos are peer supplied, not proof of identity. Native connection approval for profile delivery must never authorize board snapshots or edits before the separate activity decision.

### 2. Share Files Across Devices

**Purpose:** Move content between nearby devices without uploading it to an external service.

Users select files through the platform file picker, choose the intended recipients, and initiate a transfer. Recipients see the sender, filename, type, and size before accepting a download. Transfers show progress and a clear completed, cancelled, or failed state.

The full vision supports photos, documents, and other ordinary files. Saved files remain accessible after the room closes. A failed transfer can be retried; partially received data must never be presented as a complete file.

Broad file-type support, multiple concurrent transfers, large-file optimization, and resumable downloads follow the initial photo-sharing implementation.

### 3. Draw on a Shared Canvas

**Purpose:** Let everyone contribute to the same visible artifact in real time.

The shared canvas supports freehand drawing, selectable colors and stroke widths, and navigation around the board. Participant identity is visible through names and drawing colors, with non-color cues where needed.

For a later expanded toolset, beyond the current drawing/brush/host-clear milestone:

- Draw freehand strokes and add a shared photo as a background.
- Pan and zoom locally without moving everyone else's view.
- Undo or remove your own contributions without erasing someone else's work.
- Let the host clear the board only after confirmation.
- Export the visible composition as an image.

Text, shapes, sticky notes, object selection, and multiple boards are later extensions. A simultaneous-editing policy must be defined before shared objects can be freely moved or transformed.

### 4. Share and Edit Photos Together

**Purpose:** Make a photo something people can work on together, rather than only send.

A user imports a photo from their device and intentionally shares it with the room. Everyone sees a consistent board placement and can annotate it using the canvas tools.

Joining the board includes viewing its shared media, which is explained before entry. Displaying a photo may transfer its display data into the app's session storage; saving the original as a file on the recipient's device requires a separate explicit action.

The original photo remains unchanged. Export creates a new image containing the photo and annotations. Users can choose where supported exports are saved or shared through platform controls.

The later photo extension proposes **photo annotation**, not a complete image editor. The longer-term vision includes crop, rotation, text, stickers, and simple adjustments. Concurrent editing rules for these operations must be designed before they ship.

External AI processing is not part of the offline photo-editing promise.

### 5. Play Live Games

**Purpose:** Turn the shared room and canvas into an activity for the group.

The host selects an available game, participants enter a lobby, and the room explains the rules before play. Each game shows whose actions are needed, current progress, and a clear result.

Devices may serve complementary roles: a computer can show the common board while phones show private clues, drawing tools, or controls. Roles should depend on the activity and screen size rather than arbitrary platform restrictions.

A proposed later contest extension contains one game that reuses the canvas and activity system; games are outside the current nearby/drawing milestone. A catalog of games, user-created games, and arbitrary third-party game hosting are future possibilities, not contest requirements.

### 6. Save the Result

**Purpose:** Let the group keep what they made after a temporary room ends.

The current authorized scope archives accepted canvases locally, with dates, participant names, bounded list previews, and full read-only board reopening below nearby people. All records remain available through 20-item paging. Recording starts with this implementation; prior in-memory sessions are unrecoverable. Exported images, annotated-photo exports, and replay are future extensions.

A replay can show the sequence of shared contributions where implemented. An exported replay must exclude private game clues, admission credentials, and unnecessary participant information.

Saving a board does not imply that a closed room stays available to other devices or that a cloud backup exists.

## Proposed Contest Extensions

After the current nearby/drawing milestone is verified, a proposed contest extension would complete this wider loop:

**Discover nearby people → invite and accept across platforms → draw together → share and annotate a photo → play one cooperative challenge → save the result.**

| Capability | Proposed contest scope | Later scope |
| --- | --- | --- |
| Activities | Explicit invitations between supported nearby peers, accepted participants, leave/end controls. | More activity-management options after the native milestone. |
| Connectivity | Native nearby discovery/data without internet or a shared network on macOS/Android; no code/address form. | Additional public platform adapters and higher-throughput transports after feasibility/testing. |
| Participants | Small-group testing with at least three devices; two working platform targets are the release minimum. | Larger groups after load and usability testing. |
| Canvas | Freehand drawing, colors, widths, own-stroke undo/removal, local pan/zoom, host clear. | Rich objects, text, additional boards, and more editing tools. |
| Photos | Current: chosen public 128 × 128 JPEG profile thumbnail, at most 16 KiB. Proposed extension: separate photo import, transfer, annotation, and export. | Advanced editing and broader media support. |
| General files | Deferred beyond photo transfer. | Recipient-approved documents and other files, then larger/resumable transfers. |
| Games | One complete, tested cooperative game. | More game modes after the first is enjoyable. |
| Recovery | Late join for collaboration and catch-up when an admitted participant reconnects. | Contributions created during a disconnection, host migration, and independently edited board merging. |
| Persistence | Current: local accepted-canvas history, bounded previews, canonical read-only reopening, 20-item paging with all records retained. | Explicit image exports, richer history tools, and replay. |
| Replay | Stretch feature if the operation log is already reliable. | Full replay browsing and sharing. |
| Accounts and monetization | No account or payment required for the proposed release. | Revisit only if the product direction calls for it. |

The first native transport milestone was macOS Desktop and Android. Windows/Linux desktop and iOS participation needed their own supported nearby adapters at that stage. The physical-iPhone extension and current target list above supersede this milestone. Submission materials should claim only behavior actually verified on each current target.

### Proposed Signature Game: Lost Together

**Concept:** Everyone sees a different piece of a map. The group must communicate and draw a route that satisfies all the clues.

Example round:

1. The shared board displays a start point, a destination, and an incomplete map.
2. One participant sees landmarks, another sees blocked paths, and another sees gate rules.
3. Participants explain what they know and annotate the common map.
4. The group submits a proposed route.
5. Huddle checks the route against the puzzle's explicit rules and explains the result.
6. The group can revise the route or start another round.

The first puzzle should be handcrafted and tested with real players. Procedural generation is unnecessary until the basic activity is understandable and enjoyable.

Rules and completion checks must be unambiguous. Private clues are delivered only to their intended participants, not included in a public room snapshot. New players joining during a round can observe the shared board and participate in the next round. A reconnecting player recovers their existing role.

The exact mechanic, scoring, and use of a timer remain design decisions. A drawing-and-guessing game is an alternative, not an additional mandatory mode.

The minimum number of players and whether the host can also play must be settled before implementation. The three clue roles above illustrate the idea; the game demonstration must use enough participants and devices for the final rules.

## Current and Future Screen Map

Nearby, six-color public profiles, invitations, admitted activities, canvas/tools, past-huddle cards, and read-only saved canvases belong to the authorized milestone. Media transfer, expanded editing, games, export, replay, live archive rejoining, and additional moderation remain future proposals.

| Screen or surface | What the user does |
| --- | --- |
| Nearby / Home | See genuine nearby names/photos, invite a person, then scroll below into dated past-huddle cards and load more history. |
| Public Profile | Edit name, bounded photo, and Emerald/Lava/Amber/Rose/Glacier/Violet identity; understand foreground visibility. |
| Activity Invitation | Review the sender and explicitly accept or decline; no board access before acceptance. |
| Activity / Room | See accepted participants, open drawing, invite nearby people, leave/end. Later: additional moderation and game selection. |
| Shared Board / Tools | Current: draw with colors/widths and host clear. Later: pan/zoom, photo backgrounds, own-work undo, and export. |
| Transfer Sheet | Future: review content/progress and accept, decline, cancel, or retry transfers. |
| Game Briefing | Future: learn goal/controls, choose or receive a role, and signal readiness. |
| Game Session | Future: read private clues, contribute to the board, and follow round progress. |
| Results | Future: inspect the outcome/artifact, save it, and replay or return to the activity. |
| Activity / Recovery Controls | Leave/end, respond to permission or connection failure, and use supported recovery. No routine technical-status badges. |
| Saved Canvas | Current: tap a past huddle to load the canonical accepted board read-only; return without rejoining or sending edits. |

The local demo introduces drawing immediately but is never represented as a real multi-device session.

### Wider Future Collaboration Flow

1. People open Huddle in the foreground and see real nearby public profiles without joining a shared network.
2. One person sends a drawing invitation; the recipient explicitly accepts.
3. Accepted participants receive the current board. Declining an invitation grants no board access.
4. A participant imports a photo and shares it onto the board.
5. Other participants add annotations, seeing each contribution as it arrives.
6. A user exports the composition.
7. Participants leave, or the host ends the room after a save reminder.

### Returning and Reconnecting

- Reopening the app restores saved local history/profile without implying that an old activity is running. Opening an archive never rejoins or contacts its former host.
- A disconnected participant sees an unmistakable reconnecting state; game submissions and shared edits are paused until their state is current.
- The first release does not silently accept disconnected edits that it cannot safely merge.
- Rejoining the same running room restores the existing admitted identity and receives missing state without duplicating contributions.
- If the host ends the room or closes the hosting app, participants see that the session is unavailable. Automatic host migration is outside the first release.
- Explicit Leave flushes the latest accepted archive before teardown; host-end/disconnect attempt the same. Preserve actionable storage failures. Abrupt process exit can interrupt the most recent checkpoint/write, and unaccepted drafts are not saved as accepted content.

## Interaction and Reliability Requirements

- Local drawing responds immediately to input; network delivery is not allowed to block the local stroke preview.
- All admitted devices converge on the same accepted shared board operations.
- Replayed or retried operations do not create duplicate strokes, transfers, or game actions.
- Late joiners receive the current board and required assets before being marked ready.
- Host-only actions are validated by the host, not merely hidden in another client's UI.
- Clearing a board cannot cause old delayed strokes to unexpectedly reappear.
- Game rules and timers, where used, are decided consistently by the host.
- Imports enforce documented size and format limits; a rejected asset gives a useful explanation.
- Failed exports and transfers display an error and a recovery path.
- A participant's removal revokes access to subsequent room updates. Previously downloaded content cannot be remotely recalled.

Provisional experience goals, to be measured rather than advertised as achieved:

| Goal | Test condition |
| --- | --- |
| Discover/invite/accept within 30 seconds. | Supported apps/dependencies installed, foreground with Bluetooth/permissions, no internet or shared Wi-Fi/hotspot; measure on physical Mac/Android devices. |
| Establish a usable measured drawing latency. | Physical Mac/Android BLE path, realistic board/profile traffic, recorded hardware; the earlier 250 ms LAN aspiration is not a demonstrated BLE result. |
| Reconnect without losing accepted work. | A client disconnects briefly while the host remains available and other clients keep drawing. |
| Remain usable for a 15-minute expanded session. | Future extension after its features exist: three devices, repeated strokes, one shared photo, a completed round, and an export. |

Hardware, payload sizes, latency distributions, and group-size limits must be recorded alongside results before making performance claims.

## Privacy, Safety, and Permissions

Local operation does not verify another person's identity. Native public-profile exchange and explicit activity consent have different responsibilities; do not describe peer-supplied names/photos as verified identities.

- Do not upload files, drawings, room contents, or game actions to a cloud service as part of the core flow.
- Do not require analytics, advertising, push notifications, or account initialization to participate.
- Require explicit activity invitation acceptance before exposing a board or accepting edits. Automatic native public-profile approval must not bypass it.
- Describe the native SDK transport accurately without claiming verified identity or application-level security proven by compilation.
- Explicitly disclose prototype transport limitations; sensitive sharing must not be a supported claim without appropriate protection.
- Let users choose what they share. Downloading a file requires recipient consent; joining a room does not authorize arbitrary writes to device storage.
- Sanitize transferred filenames, validate asset types and sizes, prevent path traversal, and never automatically execute received content.
- Warn users that other participants can save or screenshot content already shown to them.
- Keep session secrets and file contents out of diagnostic logs. Persistent local data is not automatically encrypted merely because it stays on the device.
- Request the native nearby-device/Bluetooth permissions needed by the supported adapter, with a useful denial/settings path. Older Android versions may also require location permission. Do not turn these permission requirements into a shared-Wi-Fi setup step.
- Use platform file pickers for existing images and files. Do not request broad gallery access unnecessarily.
- Camera/QR features are not part of this milestone; do not introduce them as prerequisites for nearby joining. Profile photo selection uses a platform file picker.

## Technical Notes

### Shared Kotlin Responsibilities

Shared Kotlin owns profiles and OrbColor, activity/participant models, bounded messages, canvas operations/state, synchronization, profile persistence, local history codecs/repositories, bounded previews, and Compose UI. History list queries exclude full board JSON; opening one record loads its canonical board. Future game/replay behavior should also live in shared Kotlin where appropriate.

Platform implementations handle capabilities such as file pickers, camera/QR integration, network permission, hosting availability, exports, and device lifecycle behavior.

Follow the repository conventions: pure domain models, concrete repositories, injected dispatchers, serialized transport DTOs, the existing screen/model scaffold scripts, and pure screen overloads for previews and UI tests.

### Native Nearby Activity Model

The common `NearbyTransport` boundary exposes raw native discovery, connection, byte, and failure callbacks. Android implements it through Google Play services Nearby; macOS implements it through the pinned Swift BLE helper and bounded JSON-line process bridge. `UnsupportedNearbyTransport` makes other targets explicit. Native payloads and application framing are bounded; malformed input and child-process failure must not leave invented or permanently stale peers.

Profile announcements now use HDL2: and service ID `com.kotlinfoundation.koko.huddle.nearby.v2`; older builds must not be mixed with the new exchange. The shared `NearbyRoomRepository` owns public-profile exchange independently from explicit activity invitations. A supported device coordinates an activity only after its invitations are accepted. Accepted operation order, current board, validation, snapshots, clear generations, and private resume behavior belong to shared logic rather than Compose or platform callbacks. Physical delivery/recovery remains to be verified.

The existing desktop Ktor server, invitation URLs, and WebSocket tests are retained as legacy/internal infrastructure. Passing those tests is not a substitute for the new no-shared-network requirement, and they are not a fallback in the live flow.

This bounded design does not require a general conflict-free replicated data type, a peer-to-peer mesh, or server hosting on every platform. Those are additional engineering projects, not prerequisites for the first experience.

The core does not require Firebase. A future cloud-sync proposal would need explicit product authorization and a separate dependency/security design; do not insert cloud startup or a client SDK into shared code as incidental scaffolding.

### Local Data and Lifecycle

Keep local accepted-work archives separate from transient admission and future exports. Archive only accepted activity identity, canonical board, a bounded preview, participant names seen in the activity (bounded to 48), and start/update dates. Do not archive endpoint identifiers, profile thumbnails, or admission/resume credentials. Retain all records and query 20-item pages; full canonical data loads only for the selected saved canvas.

A nominal 500 ms coalescing window reduces active write traffic. Flush accepted state before explicit Leave, and attempt preservation on host-end/disconnect and final close. Do not cancel owned archive work before a normal final flush attempt, but do not promise durability across immediate process termination. Sudden exit can lose the newest checkpoint window plus unfinished I/O. Recording starts now and cannot recover old in-memory rooms. Database v1/v2 migrations to v3 preserve prior profile/app data while adding color/history. Ending an activity revokes live admission; a local archive is read-only and does not reopen that session.

Nearby discovery/advertising is foreground-only in this milestone. Stop public visibility when backgrounded and resume on foreground return when permitted; treat existing activity/channel retention separately. Unrestricted background hosting/synchronization is not assumed.

## Design Guidelines

The approved direction is Orbital: near-black space, bundled planet artwork, IBM Plex Mono, warm activity atmosphere, optical glass controls, and actual nearby identities. Internal PlanetFlow and six saved colors extend the identity; history cards continue below nearby people. Detailed requirements are in `ui_ux.md`.

- Give the shared activity more space than administrative controls.
- Use readable text, sufficient contrast, comfortable touch targets, and keyboard support on desktop.
- Use names, icons, or stroke patterns alongside participant colors.
- Support reduced motion and avoid animation that delays input.
- Adapt tools to phones and larger screens while preserving understandable controls.
- Remove routine connectivity/status badges, including “Connected locally,” “LOCAL / READY,” same-Wi-Fi, and no-internet strips. Keep actionable permission/activity errors, invitation decisions, and recovery.
- Open to nearby people after first-use profile setup/permissions; no code, address, network-selection, or hotspot step.

Orbital color, typography, artwork, history layout, and internal motion rules are established in `ui_ux.md`. The visible-fluid correction uses nominal 12-second circulation with display-paced approximately 60 fps updates. Fresh gates, six motion tests including live capture, polished palette/time-sampled inspection, and packaged-Mac hero observation passed. Existing history/color/migration and earlier profile/history app results are preserved below. Android was built but not reinstalled/launched in this correction pass; physical-radio and packaged-permission observations remain outstanding.

## Monetization

The proposed contest release is free and has no ads, paywall, paid credits, or mandatory account. Core local collaboration must not depend on billing or a remote entitlement check.

Longer-term monetization has not been selected. The starter kit's subscription and credit capabilities are infrastructure, not a decision to use them in Huddle.

## Competitors and Positioning

| Reference | Established capability | Huddle's intended distinction |
| --- | --- | --- |
| [LocalSend](https://localsend.org/) | Cross-platform file sharing over a local network without internet. | Continue into a shared creative or cooperative activity after sharing. |
| [PairDrop](https://github.com/schlagmichdoch/PairDrop) | Cross-platform browser file transfer and device pairing. | A persistent room experience with a common board and live activities. |
| [Excalidraw](https://github.com/excalidraw/excalidraw) | Collaborative whiteboarding and local-first/offline editing capabilities. | A nearby native group activity whose collaboration must work without internet or a pre-existing shared network. Offline editing alone is a different capability. |
| [Jackbox](https://www.jackboxgames.com/) | Shared-screen party games with phones as controllers. | A proposed native nearby activity built around Huddle's cooperative mechanic and shared artifact. |
| [ClipWhisper](https://github.com/Abderrahman44/ClipWhisper_KMP) | A previous contest winner offering local Android/desktop clipboard sync. | Sharing richer collaborative state and enabling a complete group activity. |

These references establish that individual ingredients already exist. Huddle must earn its identity through its particular interaction, usability, and implementation; it must not claim to have invented nearby sharing or phone-controlled multiplayer games.

## Unique Selling Points

1. **Sharing leads into doing something together:** people can work on the content they exchange.
2. **Different devices contribute to one experience:** a shared board and private participant views have complementary purposes.
3. **The core activity continues without external internet:** local participation is a product requirement rather than a fallback screen.
4. **The group keeps a result:** a completed board, annotated photo, or game artifact can leave the session with them.
5. **KMP implements substantive common behavior:** the shared code underpins the interaction, not only a common landing screen.

These are intended differentiators to validate, not claims of market uniqueness or guaranteed contest success.

## Contest Demonstration and Acceptance Criteria

The acceptance demo must use a physical Mac and Android phone with Bluetooth available, internet unavailable, and no shared Wi-Fi/hotspot. Show real names/photos/colors, decline with no access/history, explicit acceptance, live drawing, then leave and reopen the saved canvas locally without rejoining. Exercise 20-item paging, restart persistence, migration, internal motion/reduced motion, permission denial, range loss, lifecycle visibility, recovery, and helper shutdown. A third physical device is useful where verified.

**Historical corrected-fluid validation:** The corrected internal-fluid renderer passed automated gates, captured-motion inspection, and a packaged-Mac runtime check at that milestone. The final run passed in 40 seconds with the configuration cache stored: zero configured Spotless/ktlint issues, 163 JVM tests, and 153 Android host executions including 69 previews, with zero test failures, errors, or skips. Android assembly, shared JS/Wasm compilation, desktop packaging, and deep bundle-signature verification passed. Six motion tests included live production-renderer capture.

The polished palette and actual frames at 0, 1, and 3 seconds were inspected, including soft gel blending. A live-clock capture recorded 300 actual 352 × 352 frames at 40 ms intervals, covering the nominal 12-second period of the 176dp hero at 2× density. After one second, 81.49% of measured interior pixels exceeded an RGB-sum delta of 15; a separate actual-176px test exceeded its 10% changed-pixel requirement. These measurements establish visible image change, not a measured device frame rate or pixel-perfect loop closure. The updated packaged Mac was reopened and its hero was observed changing, with the full Nearby UI visible. The latest Android build was assembled but was not reinstalled or launched during this correction pass. Physical Mac↔Android radio behavior and packaged Bluetooth permission attribution remain unverified.

Motion artifacts are under `MobileApp/shared/build/reports/orbital-motion/emerald-hero/`: `orbital-motion.gif`, `motion-metrics.json`, and the original PNG frames. The review capture runs at 25 fps; production drawing remains display-paced at approximately 60 fps.

**Historical validation before the internal-fluid correction:** the feature gate run passed in 35 seconds and stored the configuration cache: Spotless 8.10.0/ktlint 1.8.0 with zero configured violations, 162 JVM tests, 153 Android host executions including 69 previews, Android assembly, shared JS/Wasm compilation, and desktop packaging. Deep bundle-signature verification and the radio-free helper dry run also passed. Visual inspection covered the palette, all new phone/desktop history views, read-only saved canvas, Lava profile, and updated nearby screen. Storage upgrades from database v1/v2 to v3, retained history/paging, UI events, motion/reduced motion, watchdogs, backpressure, and private-error handling passed their automated checks. Test counts describe executions, not unique cases across targets. The refreshed packaged Mac retained the existing Ved profile; Edit profile exposed all six colors, Lava preview appeared orange, Cancel kept Emerald, and scrolling reached the real empty Past huddles section. The Android APK was updated and the known AppActivity launch command succeeded with exit 0. These limited checks do not verify a physical Mac↔Android session or packaged Bluetooth permission attribution. Virtual Bluetooth and loopback tests do not prove the physical radio path.

If later photo/game/export extensions are selected and implemented, demonstrate their complete flows separately. A profile thumbnail is not evidence of shared photo editing. Submission materials must accurately distinguish current verified behavior, untested integration, and future scope.

The current native milestone is ready for a capability claim only when applicable checks pass. Fresh corrected-fluid source/capture/Mac checks passed; physical radio and packaged-permission checks remain separate. Later photo/game/export checks apply only if those extensions are selected:

- [x] Corrected internal-fluid texture deformation was inspected through normal-size captures, polished palette/time-sampled frames, and the refreshed packaged Mac, with a steady outer rim/silhouette and nominal 12-second circulation.
- [x] Fresh corrected-renderer gates and six motion tests, including live capture, passed; lifecycle/reduced-motion behavior remains covered and the changing hero was observed in the refreshed packaged Mac. The latest Android APK was built, not reinstalled/launched during this pass.

- [ ] Two different platform targets run the product's real core flow.
- [ ] Real nearby profiles and drawing work on physical Mac/Android hardware without internet or a shared network; no hidden remote dependency or LAN fallback is required.
- [ ] Names/photos, foreground visibility, permissions, and separate explicit activity consent behave as specified.
- [ ] Joining, admission, leaving, and host termination have clear outcomes.
- [ ] Simultaneous contributions converge without duplicates or accidental loss of other participants' work.
- [ ] A new participant and a reconnecting participant receive the correct state.
- [ ] Current profile thumbnails meet the 128 × 128 JPEG/16 KiB preparation limit. Later selected photo import/annotation/export flows work within separately documented limits.
- [ ] If a game extension is selected, it has understandable rules and a working conclusion.
- [ ] Invalid input, denied permission, failed transfer, and lost connection produce useful feedback.
- [x] New phone/desktop history, read-only archive, Lava-profile/color-picker, fixed-motion palette, and updated nearby previews rendered and inspected; motion/reduced-motion behavior covered by passing automated checks. This checkbox records source/preview evidence; separate limited Mac smoke checks do not complete physical-radio verification.
- [x] Before the internal-fluid correction, prescribed animation/color/history/migration gates passed: zero configured lint violations, 162 JVM tests, 153 Android host executions including 69 previews, Android assembly, shared JS/Wasm compilation, and desktop packaging. Package-signature/helper dry-run checks also passed.
- [x] Automated checks verify canonical saved work, endpoint-preserving preview bounds, all-record retention and paging, explicit Leave flush, read-only opening, and v1/v2→v3 data preservation. Old in-memory sessions remain unrecoverable, and abrupt process exit can interrupt the latest checkpoint/write.
- [ ] The README contains reproducible installation and launch instructions for every claimed target, network requirements, a feature walkthrough, and known limitations.
- [ ] License, eligibility, required essay, and submission details are checked against the official rules.
- [ ] A short screencast clearly demonstrates actual behavior rather than mockups.

The contest evaluates creativity, KMP use/shared Kotlin, and coding conventions. Platform breadth, polish, and a compelling demo support those criteria but do not guarantee selection.

## Decisions Required Before Implementation

1. Verify the confirmed no-internet/no-shared-network flow on physical Mac/Android hardware and validate packaged Bluetooth permission attribution.
2. Corrected-fluid gates, captured-motion inspection, and packaged-Mac observation passed. Preserve prior history/profile evidence, update/install the new Android build when testing it, and complete physical-radio/packaged-permission acceptance before extending capability claims.
3. Choose the one game, its minimum player count, and the host's role; test its basic mechanic before building a game catalog.
4. Measure configured group/profile limits and actual BLE latency/range; determine any future photo/file limits and platform adapters separately.
5. Validate separate activity consent, recovery, and identity/security boundaries on the current native targets.
6. Preserve approved Orbital design and the production absence of room-code entry/connectivity badges while future surfaces are designed.

The nearby/profile/drawing requirement is already confirmed; these remaining decisions do not reopen it. Keep current implementation, measured verification, and proposed future scope distinguishable.

## References

- [Kotlin Multiplatform Contest](https://kotlinconf.com/contest/)
- [Official contest rules](https://kotlinconf.com/contest-rules/)
- Repository architecture and workflow instructions: `../../AGENTS.md` and `../../skills/README.md`.
