# Huddle canvas

## Product behavior

An editor can rename an editable huddle from its board menu. The host accepts a rename against the previous name, independently of drawing revisions. Everyone sees the accepted name, including after reopening or restarting the saved huddle. Earlier unnamed checkpoints retain their original encoding and history labels.

**Current extension status:** HDL13 adds live group messages to admitted canvases. HDL12 added a compact representation for scoped ink previews and terminal markers. HDL11 adds ink nibs and erased gaps. HDL10 added shared board names. HDL9 introduced resilient discovery and scoped ink, with frame-level priority scheduling, bounded lossless wire compression and one lower canvas notice slot. Restart-persistent downloads, descendant merge review and majority recovery remain implemented with Room version 6 and existing migrations. Functional validation is recorded in `../PROGRESS_FEATURES.md`; physical radio/latency acceptance is separate. Code-quality maintenance remains deferred until the remaining feature work is complete.

Current application targets are Android, iOS and JVM desktop. Native nearby sharing retains the no-internet/no-common-Wi-Fi requirement; the former web application is retired.

Profile setup and editing use a dedicated full-screen black page. The Nearby screen and pending invitations are not rendered behind it. Name, photo, Orbital palette, validation and saving retain their existing Huddle state owner and stable local identity. An existing profile can return using Cancel, Escape or native Back; first-use setup requires a name before saving. Short screens and the on-screen keyboard retain a scrolling form. First use shows setup without a premature discovery warning; later launches open Nearby using the saved profile. Explicit editing prefills saved values without erasing work.

The workspace is an expansive shared canvas with a private camera for each person. Pan and zoom never move another person's view. Draw with a pen or highlighter; erase whole strokes. Use Select to move, resize, rotate, duplicate, group, delete, or reorder objects. Hand navigates the canvas. Undo and redo apply to your own accepted changes and stop when another person's later edit makes restoration unsafe.

Add text, notes, photos, rectangles, ellipses, lines, arrows, frames, stickers, votes, timers, dice, file cards, a Draw & Guess table or Connect Four. Drawing, photo annotation and ideas-board templates create ordinary editable objects. Photos retain their original prepared asset while crop, transform, brightness, contrast, saturation, warmth and filter remain document properties. Adjustment previews stay local until a slider is released; one completed change supports shared undo/replay and uses the same color matrix in PNG export. PDF and other file cards offer **Save file**; receiving a card never executes its contents.

The workspace has a black dotted board, a compact title and grouped insertion and session controls. The bottom tray starts with a raised white pencil. Tap Draw in the top toolbar to hide the tray and select objects. Tap it again to return to the last instrument. Tap to switch between pen, pencil, fountain pen, highlighter, eraser, region selector, ruler and brush. The active instrument eases upward while the previous one settles. The tray fits its instrument count to the available width. When tools overflow, half of the next instrument is visible at the trailing edge, with a gradual blur. Scroll to reach the rest. Hovering lifts an instrument for a preview. The board fills the window, including the area under the system bars. The toolbars stay inside the safe area. On compact screens, the rainbow-ringed swatch opens the color picker and the plus button opens Add. Past huddles opens from the title menu, and People opens from the top toolbar. The title menu gives access to templates, widgets, games and export. Narrow phones also offer undo and redo there. Tap the active pencil, pen, fountain pen, highlighter or brush again to open its width settings. Five circle presets show the base widths 1, 3, 8, 16 and 32; the slider allows intermediate widths. Double-tap the eraser to choose Pixel Eraser or Object Eraser and one of five sizes. The size determines how much ink is cut or how close an object must be to the eraser path. Tap the ruler to lay a straightedge on the board. Move and rotate it with two fingers, then draw along either edge with your preferred ink instrument. Tap the ruler again to put it away. Trace a region around object centers to select them together.

In a live canvas, Back saves the local checkpoint and opens Nearby while the session continues syncing. Return to huddle reopens it. Leave huddle waits for pending changes and completes departure. Selecting a nearby person lets you leave and invite them to another huddle. Hosts can also invite a new person to their current canvas.

The participant control shows actual Orbital identities and opens People. Jump moves your camera to another person's view; Follow tracks it until you navigate or draw yourself. Cursor, ink preview and reservation state are transient and excluded from the canonical document and export.

The Canvas title dropdown anchors directly below its trigger and scrolls
within the available window height. Outside clicks and Escape dismiss it without drawing through
the menu. Other editing inspectors retain their existing positions.

Local drawing retains immutable sample prefixes and incremental path geometry instead of rebuilding
the entire stroke for every pointer event. At most sixteen samples form each transient preview;
canonical geometry is normalized once on completion with the existing precision and thinning rules.
The active gesture is still finished before recovery captures completed local work.

Frosted controls capture only the underlying Compose canvas, never an ancestor containing the controls themselves. Liquid 1.1.1 provides cached backdrop blur and tint with refraction, dispersion and lens lighting disabled. The border is uniform and faint. Android 31+ supports backdrop blur; Android 24–30 uses the tinted fallback. These effects do not change saved objects, transport messages or exported chrome-free compositions.

Clear is available to the host in More and requires confirmation. Leaving or opening history flushes pending editor intentions and local checkpoints. A missing connection pauses shared editing while keeping accepted work visible.

## Board controls

The local dot grid moves with the camera and stays out of exports. An unnamed board displays **Untitled**. Tap its title to rename in place, or use the adjacent chevron for document actions. In Select mode, twist an object with two fingers to preview its rotation and lift to commit one undoable edit. A pinch zooms the camera. A mouse can drag the rotation handle. The rainbow swatch opens a spectrum and RGB controls for ink and editable objects. Text insertion and editing use a contrasting writing surface while keeping the selected document color.

## Discovery and live ink — HDL9

HDL12 adds a compact encoding for scoped ink and a one-frame representation of a final preview and its finish marker. The receiver applies the same admission, ordering, expiry and size checks to both phases. The host can include up to eight already queued consecutive ink additions by one artist in a single durable vote. It publishes individual revisions and preserves their undo history after the majority accepts the final checkpoint.

Foreground search intent survives permission waits, Bluetooth power changes and recoverable SDK failures. Only the current startup generation may publish readiness. A startup deadline begins after radio/permission readiness, with retries at one, two, four, eight, sixteen and then thirty seconds. Healthy scanners retain their current sockets. Visible endpoints use a twenty-second connection deadline, a three-second reverse-dial fallback and bounded connection backoff.

Public CONNECT/APPROVE/REJECT/DISCONNECT commands execute outside repository operations. Attempt-tagged completion and bounded cleanup prevent an obsolete native wait from blocking the event pump, approving twice or reviving a newer connection. Native connection completion still waits for the SDK socket/handshake rather than merely enqueueing a request.

Public names and Orbital colors travel in metadata of at most 1 KiB. Reciprocal validated metadata and terminal delivery make a person visible within the fifteen-second handshake deadline; their optional photo does not gate invitation. Photos use 1 KiB raw chunks, a pinned SHA-256 and bounded JPEG validation (16 KiB / 192×192), two incomplete photos and 32 KiB globally, with a 256 KiB completed cache. Silent channels receive a nonce probe after ten seconds idle; neither a matching response nor validated progress within fifteen seconds retires the channel. Presentation-only photo completion never grants or resumes activity admission.

The shared outbound scheduler retains immutable native-incarnation and admission/authority guards. Reliable queues are bounded to 64 requests per endpoint, 1 MiB per endpoint and 8 MiB globally, charged at uncompressed size. Current native adapters dispatch one physical frame at a time so the SDK's global serial byte executor cannot hide a large FIFO ahead of priority traffic. Logical messages yield between terminal receipts for 484-byte bodies plus their 28-byte headers, fitting one 512-byte SDK chunk. Control/canonical/transient/bulk scheduling uses weights 4/2/1/1, explicit admission/phase barriers and per-stream ordering; a message receipt completes only after its final frame. At most two partial streams per peer retain receiver buffers. Small complete control packets use no partial reservation. A header-only abort retires an obsolete partial stream without sending stale document bytes, and late fragments cannot revive it. Only unique progress extends the thirty-second reassembly idle deadline, with a two-minute absolute bound. Timeout/cancellation still retires the exact native send and affected peer, preserving other peers.

Optional wire compression uses a versioned HDZ/zlib envelope only when it saves bytes. Its declared raw size is checked against the 256 KiB logical-message limit before allocation; output is bounded to that size plus one sentinel byte. Checksums, exact output/input consumption and one complete stream are required. Raw JSON remains valid. Stored documents, full-precision geometry and quorum hashes do not change. Preview budgets continue to apply before compression. Bulk, recovery and handoff pages retain lazy 2 KiB bodies; snapshot/lineage/game documents and quorum pages use priority delivery, while optional photos/files remain bulk. Heartbeat and grant reservations last until terminal delivery, preventing timer ticks from queuing stale duplicates.

Recovery payloads are compressed as a whole before 2 KiB paging and Base64 encoding. Headers retain the raw byte length and SHA-256; page totals describe wire bytes. Assembly checks wire bounds before allocation, then exact decoded size and raw digest before any durable vote. Only this recovery path may explicitly use the existing 8 MiB + 64 KiB accepted-value limit; ordinary logical messages remain capped at 256 KiB. Use matching application builds.

At pen-up the artist queues the exact stroke, then sends a small display outline on its own ordered stream. That outline can pass a multi-frame stroke between radio frames. The host checks the artist’s current admission before showing and relaying the outline. Once it queues the actual edit, the host replaces its outline with the full geometry. Peers negotiate compact Add support per admission and earlier builds receive ordinary operations. Each relay belongs to the recipient’s current admission, document and generation. This display layer holds at most 32 submissions and 32,768 points. It retires entries on canonical publication, rejection, session replacement or withdrawal. An outline whose replacement never arrives expires two minutes after its first receipt. Duplicate outlines do not renew that deadline. It never enters saved work, undo or export. All devices still receive the full-precision canonical stroke after majority confirmation.

Live ink carries its document, generation, public authority/connection nonce, gesture ordinal/ID, sequence and game turn. These public nonces are issued only through an accepted private admission snapshot and never contain admission credentials. Update geometry and complete preview envelopes remain at most sixteen sampled points / 2 KiB, at five updates per second including host relay. Each finished gesture retains its sampled outline in pen-up order while waiting for the next send slot. Finished and Cancelled fence individual gestures. Receivers keep up to 24 finished outlines per artist and 128 outlines per room. An active preview expires after two seconds idle; Finished holds it until its canonical object arrives or at most five seconds from the first finish. Duplicate terminals cannot extend that window, revive cancelled ink or replace a newer gesture. No transient geometry enters saved documents or replay.

Local input remains immediate and batches chronological historical pointer samples. Remote painting retains one received geometry and scalar reveal progress for at most fifty milliseconds, with direct rendering under reduced motion. Canonical objects are keyed and transient-only updates skip document checkpoint/reconciliation work. Bounded local diagnostic counters and timing samples contain no profile/endpoint IDs, credentials, message text or document/photo bytes. They do not prove physical latency targets.

## Drafts, history and replay

A canvas with pending invitations is a private draft until someone else accepts. Accepted sessions save as huddles. Nearby scrolls into real local history, with lightweight document previews and pages of twenty records. Drafts reopen for editing. Accepted huddles reopen read-only and offer Edit a copy; archives do not rejoin former hosts. Opening a draft that belongs to a still-live native session forks it to avoid overwriting accepted work.

Past huddles uses solid-color rounded covers on black, with no glow or gradient. Each keeps the real
bounded canvas preview, a two-line title and a small date. Compact mobile layouts use an overlapping
wallet stack: each exposed title tab opens its board directly, the front card shows its full preview,
and older records remain lazily scrollable. Private drafts show their Private marker on the exposed
tab. Desktop retains the grid even in a narrow window; wider tablets also use the grid. Enlarged text
expands mobile tabs and covers, while the grid reduces its column count. Full titles remain accessible.
Repeated avatar rows and Saved huddle labels are omitted. Cover color is stable per saved identity
and never alters saved marks, exports or ownership. Paging actions follow the whole mobile stack,
with legacy duplicates still filtered. The history heading has no New private canvas action;
Start a private canvas remains on the Nearby home screen.

Tapping a nearby person immediately sends an explicit invitation to a new or existing waiting room. The inviter stays on Nearby and can invite others. Accepted guests enter the waiting room, with the admitted roster and waiting caption, without a canvas or an Open canvas action. Admission is confirmed independently from document readiness; a waiting room produces no saved-board archive. Selected people remain visible across decline, timeout and disconnection until the inviter removes them or retries.

**Create huddle** opens the inviter’s full-page **Huddles together** chooser. Its history contains accepted archives whose stable participant IDs include everyone selected and the local person. Exact matches and larger former groups qualify; an archive missing anyone does not. Names, order and current endpoint IDs do not affect matching. Cards show their title, original people, date and bounded preview, without object counts. Metadata loads in pages of twenty, ordered by recency. Accepted archive saves retain former collaborators by stable ID across roster changes and process restart, with current names/order first and at most 48 saved people; private drafts keep their current roster.

**New huddle**, or tapping a past-board card, opens the canvas for the current group. Required photos and archive membership are checked before publication. Preparation failure leaves guests waiting and preserves the selected group. The original archive remains unchanged; restored games use fresh lobbies and former extra participants are not invited automatically. Existing accepted guests enter automatically, and pending invitees join the open canvas after accepting. Full snapshots must finish before editing is ready. Back returns to inviting without closing the waiting room; Cancel huddle closes it. Removing a waiting member revokes that admission.

The application announcement is **HDL13**; participating apps must be updated together. Native BLE transport is retained; application messages require compatible HDL13 peers. Guests cannot send canvas/media/game operations while waiting, and phase updates must come from their admitted host for the current activity. Delayed or duplicate updates cannot reopen another activity or regress its phase.

Replay shows observed accepted checkpoints in order, including object edits, removals and clears. It retains at most 256 recent transitions and an exact starting checkpoint within an 8 MiB journal budget. It does not invent intermediate states skipped by a conflated observation. Private artist clues are never journaled. Playback does not edit the saved current document.

Checkpoint writes coalesce over 500 ms. Leave explicitly flushes, recapturing the latest editable private document if an earlier autosave could not be prepared. Returning to the shared canvas or reviewing a private copy requires that save to succeed; a failure leaves the private document open for retry. Close attempts a final write. Abrupt process termination can lose the most recent unflushed private edits or unaccepted intentions; majority-confirmed shared changes use the separate durable recovery protocol below. Original legacy 4:3 histories remain readable; migration does not reconstruct sessions that were never saved.

### Offline copies and merge review

Canvas → Offline copies creates a named private draft with its own checkpoint ID and a frozen accepted source document. Completed pending local intentions are retained in the private copy. Editing it never mutates the live archive. The baseline, its hash and original activity/host ownership remain immutable in Room. Version 6 adds an explicit merged-target document receipt and accepted room lineage without rewriting the saved source or private draft. Migration preserves existing profiles, assets, drafts, archives and raw compatibility tables.

While admitted to the original source huddle or a compatible authenticated descendant, return to the shared canvas and review the private copy. A three-way comparison identifies automatic changes and conflicting edits/deletions; each item can keep the shared version or use an allowed local version. Review is paged, explicit and invalidated by later shared changes. A board clear cannot silently resurrect old content. Live game state requires game actions. The host validates and commits the complete selected batch atomically against the reviewed revision, versions, leases and budgets; success requires its canonical acknowledgement. The private copy remains saved, including after failure or cancellation.

At most 32 unmerged copies per source/local owner are listed using metadata projections. Accepted lineage records up to 32 actual ancestor checkpoints with document ID, Clear generation, revision and SHA-256. A fresh admitted host must supply hash-bound lineage matching the authoritative snapshot; a matching public profile or a similar group is insufficient. The target host must be an original source participant. The frozen base must fit the ancestor counters and, at the same revision, its exact digest. Review still checks current ownership, generation, versions, reservations, resource limits and live drift; Clear never silently restores old content. Success is recorded only after canonical host acceptance, against the actual target document. Unrelated rooms receive no merge authority, and the private copy remains saved.

### Passing hosting

The connected host can choose **Pass hosting** beside an admitted person in People. That person explicitly accepts. Everyone pauses editing, drains queued intentions and saves the sealed checkpoint before the source host commits the transfer. The successor uses a fresh activity/checkpoint identity, direct one-use admission proofs and new resume credentials; public profiles and old room credentials cannot admit a participant to the successor room. Canvas objects, authors and canonical order remain intact. Games restart in fresh lobbies and undo/reservations/transients reset. The former host leaves and retains its accepted archive.

Precommit cancellation restores the original authority. Once commit may have been delivered, the original host remains frozen; Retry asks the same successor to confirm and never creates competing authority. Both apps must stay open. Active Draw & Guess drawing rounds and unfinished file transfers block handoff. The successor must already store every referenced photo/file; missing files require explicit download before retrying. An unfinished graceful handoff is not silently restarted after process death; a potentially delivered commit keeps the old authority fenced. Majority crash recovery is a separate protocol below.

## Majority crash recovery

The fixed admitted voting group retains durable promises, accepted checkpoints and terminal authority decisions. Canonical shared changes wait for a durable majority before publication. A surviving majority can select the highest accepted checkpoint and establish a fresh hosting activity with new credentials; connectivity alone never shrinks the quorum. Two of three voters can recover, but one of two cannot take over automatically. Without a majority, accepted work stays visible and frozen, and Offline copies can preserve it for private editing. Reconnect or an explicit new/restarted huddle remains available through the ordinary consent flow; it does not grant the isolated survivor authority over the old room.

When the host chooses Leave and enough original voters remain to form a majority, the host drains pending edits and withdraws locally. The remaining voters elect a successor through the same durable recovery flow used after a crash. A guest’s voluntary departure is bound to its admitted credential. If a follower saved a proposal but its acknowledgement went missing, the leader can request the receipt once more on the same authenticated connection within the original timeout. The follower must have accepted the exact proposal before it can acknowledge it.

Process-local voting channels require private admission proofs. Full process restart retains durable work and voting promises but does not restore those channel proofs or automatically admit a public UUID. Fresh explicit admission is required to authorize replacement links; durable promises and terminal/leave markers cannot be reset to manufacture a vote. New membership must fence the previous group and establish the new group's quorum. A former minority host cannot authorize fresh shared reads/writes from cached readiness. The temporary recovery status explains progress without adding a routine connection badge.

Quorum confirmation and local canonical publication share the same serialized transition. A timer
cannot mistake their intermediate state for a failed host, and queued recovery suspicions are
rechecked after pending edits drain. Heartbeat sends coalesce per voter and wait outside the receive
lock; this does not grant document access or change the fixed quorum. Native Mac and Android byte
sends now await terminal SDK delivery, matching iPhone backpressure, instead of letting photo pages
accumulate after enqueue-only acknowledgements. The scheduler routes these bounded pages through the
priority scheduler described above; participating apps must use the same protocol version. Actual radio throughput and latency remain physical acceptance checks.

Each proof-bound voter has a bounded ordered proposal queue that continues after a faster majority completes. It must return the exact request/ballot/sequence/value acknowledgement before receiving its next proposal. Late acceptance of the current committed value replays its guarded durable commit decision. Queues retain at most 64 plans per peer, one accepted-value budget plus 256 KiB per peer and twice that amount globally, sharing raw plans across recipients. Replacement terms, private proofs and native incarnations fence obsolete queued work.

Only unique validated parts of the current leader’s current-ballot proposal refresh recovery liveness. Obsolete proposal/acknowledgement/read replies are ignored after sender/admission checks, while conflicting current values remain invalid. Host probes have a two-second completion/contact-based interval. Recovery acceptance has a twelve-second idle deadline and canvas confirmation a fifteen-second idle deadline; advancing validated delivery may extend the wait up to a two-minute absolute limit. A received frame can extend a confirmation wait only on the currently admitted host link and never counts as a durable vote. Failed or stopped progress preserves local intentions.

A reused public endpoint stays dormant until its current private connection proof is established. It does not enter recovered canvas membership or receive canonical broadcasts. Delivery and recovery errors retain completed local intentions; only a definitive host-validation rejection can roll back its exact local emission, preserving later edits even when their desired content is identical. Recovery finishes the active stroke before capturing the private copy. Rejection correlation is bounded and resets with admission, host, document or generation changes; private views ignore live-room rejection rollback.

During a membership transition, a prepared successor can advance only from a learned final decision of the previous group. If that decision is unknown and the previous majority is unavailable, the room stays fenced until enough previous voters return. A majority of a merely prepared successor does not replace this requirement.

Takeover preserves accepted public objects, authors and canonical order, records the source archive and authenticated ancestry, and starts games in fresh lobbies. Undo, reservations, live ink and private clues do not transfer as authority. Referenced file cards still require explicit byte-download consent; a recovery checkpoint is not evidence that all media bytes are available locally. Background hosting, radio range and uninterrupted recovery timing are not promised. Crash, partition, lost-confirmation and restart behavior still require the checks in `../CONTEST_ACCEPTANCE.md`.

## Export

PNG export supports the viewport, selection or whole current document. The offscreen painter uses the live screen's font resolver and the same geometric primitives. Export resolves photo assets from durable storage instead of relying on the bounded display cache; unavailable media produces an error. Output is bounded to 4096 pixels per side and 16 MiB. A deliberate platform save picker chooses the destination.

Import, download and export share one file-action slot. A nonmodal card reports choosing, preparing, waiting for a peer and saving without inventing a percentage; drawing remains available. The system picker supplies its own Cancel control. Preparation and peer waits can be cancelled from Huddle, and a safe failed or cancelled action offers an explicit retry. A result from a previous document, generation or view cannot mutate the current canvas. Once canonical insertion or an external save starts, an ambiguous failure offers no automatic retry. Cancelling does not recall bytes already sent to a peer or filesystem provider.

Files up to 32 MiB use a separate explicit-download lane with measured byte progress, cancellation and SHA-256 verification before durable availability. The database persists the original explicit download consent and contiguous 16 KiB chunks before advertising their received offset. Actual stored lengths, offsets and chunk hashes are checked after restart; the full file must match its pinned SHA-256 before becoming durably available. No endpoints, packet nonces, admission credentials or external save destinations are stored.

Resumption requires fresh explicit native admission plus a ready authoritative snapshot matching local owner, activity/document, generation, host and resource identity. Each renewed request uses a fresh nonce. A validated ancestor of a restarted/recovered room can rebind a pinned resource only within the same owner/generation and unchanged file metadata; the fresh host manifest must still match the original SHA-256. A public profile, unaccepted invitation or native connection alone grants no resume access. New file cards never auto-download. Completing a restored download never automatically opens the platform save picker; choose Save file again to select its destination.

Normal shutdown preserves partial downloads. Explicit cancellation, leave/revocation and Clear retire consent and chunks durably before reporting success; a fresh unrelated admitted huddle retires the previous activity's consent. Storage failure is reported and does not advance progress or create false completion. An idle saved download pauses for retry rather than discarding verified progress. At most two incomplete saved downloads reserve 32 MiB in total, with one receiver activated at a time; host reception of newly shared uploads remains process-local. Files stay outside the photo display cache, and drawing/control traffic can run between pages.

## Draw & Guess

Creating a table opens a lobby. Other admitted people choose Join or Watch. The host starts with two to eight joined players. Each player receives one 90-second drawing turn. Only the current artist receives the private word and can change the separate game drawing board. Correct guesses earn 100 points and award the artist 25 points per correct guess. The host advances rounds; completed rounds reveal their word and enter the gallery. A game never replaces the free canvas.

Game projections are tailored to each recipient. Current words and private word lists are not embedded in a public document. Late game drawing packets carry a turn index and cannot restore a previous round after the table advances.

## Connect Four

Two admitted people explicitly take red/gold seats; each turn drops a disc into a nonfull column. The host validates actor, seat, turn, reviewed object version and legal board history. Four in any direction wins, and a full board draws. A seated player can restart; after completion another admitted person may start a new game. Canonical state is saved/replayed and rendered in PNG export. Restarting an archive or passing hosting opens fresh game lobbies.

## Architecture

- `domain/model/canvas`: immutable world geometry, typed objects, commands, game projections and replay.
- `domain/canvas`: host authority and pure game transitions.
- `data/source/local/canvas`: versioned codecs and bounded history previews.
- `data/repository`: storage, assets and nearby room orchestration.
- `data/source/nearby`: admitted document protocol, paged transfers, presence and private game relay.
- `presentation/canvas`: editor effects, durable checkpoints and UI mapping.
- `presentation/components/canvas`: deterministic editor controller, drawing surface, tools, cards and export painter.
- `presentation/screens/huddle`: lifecycle/profile/navigation adapter with a pure state/event screen.
- `presentation/screens/huddleprofile`: the full-page profile's immutable presentation state, typed events and pure UI.
- `presentation/screens/huddlegroup`: source-owned invited groups, paged compatible-group history and a pure chooser UI; the Huddle state owner starts fresh native sessions.

The native endpoint supplies actor identity independently of command data. The host checks admission, generation, expected object versions, duplicate operation IDs, reservations and resource budgets before committing. A single logical command represents a completed gesture; live previews can be dropped without losing accepted work. Deltas preserve canonical object order. Late joins and reconnects receive authoritative snapshots.

## Durable schema

Room version 6 keeps the existing database filename, application ID and migrations 1→2→3→4→5→6. The 5→6 migration adds `canvas_transfer_checkpoint`, `canvas_transfer_chunk` (cascading checkpoint foreign key), `canvas_huddle_lineage` and `canvas_recovery_checkpoint`, plus `canvas_branch.merged_target_document_id` and its lookup index. Existing private drafts, accepted archives, offline bases, profiles, assets and retired compatibility tables remain intact. Real Room migration and close/reopen regressions pass; destructive migration is prohibited.

## Resource budgets

| Resource | Limit |
| --- | --- |
| Admitted participants | 8 |
| Objects per document | 2,000 |
| Distinct photo/file assets per document | 256; repeated references reuse one slot |
| Points per stroke / document | 2,048 / 100,000 |
| Document / operation | 8 MiB / 256 KiB |
| Edit reservation | 5 seconds |
| Undo actions per person | 100 |
| Prepared photo | 1024 pixels on longest side, 256 KiB JPEG |
| Source photo / shared file | 20 MiB / 32 MiB |
| Incomplete explicit downloads | 2 saved intents, 32 MiB reserved total; 16 KiB chunks; saved receivers pause after 120 seconds idle |
| Accepted room lineage | 32 ancestor checkpoints |
| Recovery payload / retained full groups | 8 MiB + 64 KiB / 64; terminal vote tombstones remain |
| Pending offline copies | 32 per source/local owner |
| Game drawing per round | 128 KiB |
| Replay | 256 transitions, 8 MiB |

Native payloads remain bounded; larger documents/assets travel in pages with limits on concurrent buffers and idle transfers. Imported media is validated and content-addressed with SHA-256. Android, JVM and iOS have bounded photo/profile preparation and PNG codecs. Physical iPhone picker/save/overwrite and photo annotation/export were exercised. Native nearby capability remains explicit on each current target.

Before web retirement, real JS/Wasm tests retained profile, document and photo bytes across a server-stopped offline reload and exported identical PNGs. Browser download handoff could not confirm a filesystem write, and accessibility/repaint acceptance was still open. These are historical results of a retired platform, not current requirements; the implementation record remains in `../PROGRESS_FEATURES.md`.

## Hardware acceptance still required

Use physical devices and the packaged macOS app with Bluetooth enabled, no internet, and no shared Wi-Fi. The observed iPhone/Mac media, drawing and archive results are in [IOS_NEARBY.md](IOS_NEARBY.md); they do not close Android, three-device gameplay/recovery, radio-setting, range or measured latency acceptance. Emulators and the iOS simulator cannot establish Bluetooth interoperability or range. Automated protocol tests and headless renderings do not replace the remaining hardware checks.


## Nearby feedback

Approval-required Bluetooth/runtime permission and Bluetooth-off states use an application system
alert once per unresolved episode. macOS uses AppKit NSAlert, iPhone/iPad use UIKit UIAlertController
and Android uses its native AlertDialog. Other JVM desktops use their desktop dialog fallback.
The Mac UI-only helper mode never starts a Bluetooth session, and parent interaction is suspended
until its alert closes. Pure previews or an unavailable native presenter use the shared A-style
fallback. Not now leaves private/local work available and an explicit recovery action in the scene.
Saving a first profile no longer independently launches a competing OS permission request; the
application alert's Allow action owns that request. OS consent is never simulated or reset.

Non-blocking failures use the approved compact C-style neutral notice with a blue capsule action,
proportional system typography and responsive spacing. Canvas errors use the same presentation;
Dismiss only clears the displayed message, preserving completed work. Mobile notices retain larger
text, line spacing and 48 dp touch targets. Native system dialogs retain their platform controls.

Within a canvas or read-only archive, scene, editor and explicit action errors share one lower
overlay beneath the toolbar. Notices never consume space above the workspace or move its camera.
Source-specific reconnect/dismiss actions remain intact; a distinct save/action failure retains
priority and other source errors remain stored. Permission alerts retain their lifecycle ownership
when moving between scenes, and their Not now inline fallback uses this same lower slot.
The visible shared pills are 32 dp tall on wide layouts and 36 dp on narrow layouts at normal text
size, inside the larger targets; enlarged text can expand them. Notice padding is reduced accordingly.
Unrelated save errors are not erased by permission recovery. A resolved blocker cancels/dismisses
its owned alert; ordinary recomposition or returning from Settings does not repeatedly show it.

The profile control displays the saved name. Active discovery shows Searching nearby with a quiet
spinner; idle discovery offers Start searching. Unrelated errors do not stop that activity indicator.
A stopped search uses its recovery notice alone, without a duplicate attention label. Recoverable
startup failures retry automatically after 1, 2, 4, 8, 16 and then at most 30 seconds while discovery
remains requested. Retry now skips that delay, reasserts native discovery and retries visible profiles
while preserving admitted connections. Permission/radio blockers wait for real OS approval or power;
an irreversibly closed adapter asks to reopen the app instead of promising another retry. Mac startup
is confirmed by native advertising and scanning readiness, not a successful command-pipe write.
Bluetooth diagnostics are presented as calm, localized advice; internal SDK messages
are not shown in the scene. A searching indicator does not establish physical radio discovery success.

Foreground discovery maintains public profile connections automatically: the lower profile ID
normally initiates, with a three-second reverse-dial fallback for one-sided scan callbacks. Pending
handshakes expire after twenty seconds and retry with bounded exponential backoff. Scan loss alone
does not tear down a pending or established channel. Native scanning remains continuous; it is not
periodically stopped/recreated, because the pinned Apple SDK replaces its underlying scan client and
caches when restarted. Delayed native Found events and visible-peer retries repair incomplete links
without adding a LAN transport or inventing nearby profiles.
Passive public-profile handshake failures stay in that automatic retry path rather than creating a
page-wide warning. Pending-invitation and admitted-activity errors remain visible; invalid public
channels still disconnect. Stopping discovery cancels scheduled recovery without changing admission.

Opening a waiting room delivers phase control to its admitted recipients concurrently with
individual deadlines, so a slow guest cannot spend every other guest's opening deadline. Mac and
iOS retain ordered command dispatch but await independently correlated, bounded terminal payload
receipts outside that dispatch lane. Delivery completion still provides real backpressure. Recovery
readiness still requires the fixed roster and current private proofs; a partial discovery mesh never
shrinks the voting group or grants unready peers document authority.
