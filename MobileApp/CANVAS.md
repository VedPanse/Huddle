# Huddle canvas

## Product behavior

Current application targets are Android, iOS and JVM desktop. Native nearby sharing retains the no-internet/no-common-Wi-Fi requirement; the former web application is retired.

Profile setup and editing use a dedicated full-screen black page. The Nearby screen and pending invitations are not rendered behind it. Name, photo, Orbital palette, validation and saving retain their existing Huddle state owner and stable local identity. An existing profile can return using Cancel, Escape or native Back; first-use setup requires a name before saving. Short screens and the on-screen keyboard retain a scrolling form. Prototype relaunch setup still prefills saved values without erasing work.

The workspace is an expansive shared canvas with a private camera for each person. Pan and zoom never move another person's view. Draw with a pen or highlighter; erase whole strokes. Use Select to move, resize, rotate, duplicate, group, delete, or reorder objects. Hand navigates the canvas. Undo and redo apply to your own accepted changes and stop when another person's later edit makes restoration unsafe.

Add text, notes, photos, rectangles, ellipses, lines, arrows, frames, stickers, votes, timers, dice, file cards, a Draw & Guess table or Connect Four. Drawing, photo annotation and ideas-board templates create ordinary editable objects. Photos retain their original prepared asset while crop, transform, brightness, contrast, saturation, warmth and filter remain document properties. Adjustment previews stay local until a slider is released; one completed change supports shared undo/replay and uses the same color matrix in PNG export. PDF and other file cards offer **Save file**; receiving a card never executes its contents.

The workspace follows the approved desktop Freeform composition with a pure black board and no grid. A collapsible desktop sidebar opens actual saved-huddle history and shows real current participants. Compact document/insertion/session controls sit above the board; a small select/hand/drawing/color capsule sits at the bottom center, with private zoom at lower left. Phones wrap the top controls and place zoom above the drawing toolbar. The active drawing control opens a bottom-centered instrument/color/width popover. Shapes and media have dedicated insertion menus. Canvas → Add retains every template, widget and game; Canvas → Export retains the PNG options. Short inspectors scroll. Very narrow phones expose undo/redo through the Canvas menu.

The participant control shows actual Orbital identities and opens People. Jump moves your camera to another person's view; Follow tracks it until you navigate or draw yourself. Cursor, ink preview and reservation state are transient and excluded from the canonical document and export.

Frosted controls capture only the underlying Compose canvas, never an ancestor containing the controls themselves. Liquid 1.1.1 provides cached backdrop blur and tint with refraction, dispersion and lens lighting disabled. The border is uniform and faint. Android 31+ supports backdrop blur; Android 24–30 uses the tinted fallback. These effects do not change saved objects, transport messages or exported chrome-free compositions.

Clear is available to the host in More and requires confirmation. Leaving or opening history flushes pending editor intentions and local checkpoints. A missing connection pauses shared editing while keeping accepted work visible.

## Drafts, history and replay

A canvas with pending invitations is a private draft until someone else accepts. Accepted sessions save as huddles. Nearby scrolls into real local history, with lightweight document previews and pages of twenty records. Drafts reopen for editing. Accepted huddles reopen read-only and offer Edit a copy; archives do not rejoin former hosts. Opening a draft that belongs to a still-live native session forks it to avoid overwriting accepted work.

Tapping a nearby person immediately sends an explicit invitation into a fresh/reused waiting studio. The inviter stays on Nearby and can invite others. Accepted guests enter Shared Studio, with the admitted roster and waiting caption, without a canvas or an Open canvas action. Admission is confirmed independently from document readiness; a waiting studio produces no saved-board archive. Selected people remain visible across decline, timeout and disconnection until the inviter removes them or retries.

**Create huddle** opens the inviter’s full-page **Huddles together** chooser. Its history contains accepted archives whose stable participant IDs include everyone selected and the local person. Exact matches and larger former groups qualify; an archive missing anyone does not. Names, order and current endpoint IDs do not affect matching. Cards show their title, original people, date and bounded preview, without object counts. Metadata loads in pages of twenty, ordered by recency.

**New huddle**, or tapping a past-board card, opens the current studio’s canvas. Required photos and archive membership are checked before publication. Preparation failure leaves guests waiting and preserves the selected group. The original archive remains unchanged; restored games use fresh lobbies and former extra participants are not invited automatically. Existing accepted guests enter automatically, and pending invitees join the open canvas after accepting. Full snapshots must finish before editing is ready. Back returns to inviting without ending the studio; Cancel huddle closes it. Removing a waiting member revokes that admission.

The application announcement is **HDL5**; participating apps must be updated together. Native BLE transport and framing are unchanged. Guests cannot send canvas/media/game operations while waiting, and phase updates must come from their admitted host for the current activity. Delayed or duplicate updates cannot reopen another activity or regress its phase.

Replay shows observed accepted checkpoints in order, including object edits, removals and clears. It retains at most 256 recent transitions and an exact starting checkpoint within an 8 MiB journal budget. It does not invent intermediate states skipped by a conflated observation. Private artist clues are never journaled. Playback does not edit the saved current document.

Checkpoint writes coalesce over 500 ms. Leave explicitly flushes, recapturing the latest editable private document if an earlier autosave could not be prepared. Returning to the shared canvas or reviewing a private copy requires that save to succeed; a failure leaves the private document open for retry. Close attempts a final write, but abrupt process termination can lose the most recent pending window. Original legacy 4:3 histories remain readable; migration does not reconstruct sessions that were never saved.

### Offline copies and merge review

Canvas → Offline copies creates a named private draft with its own checkpoint ID and a frozen accepted source document. Completed pending local intentions are retained in the private copy. Editing it never mutates the live archive. The baseline, its hash and original activity/host ownership are stored in Room version 5; migration preserves all existing profiles, assets, drafts, archives and raw compatibility tables.

While admitted to the original still-running source huddle, return to the shared canvas and review the private copy. A three-way comparison identifies automatic changes and conflicting edits/deletions; each item can keep the shared version or use an allowed local version. Review is paged, explicit and invalidated by later shared changes. A board clear cannot silently resurrect old content. Live game state requires game actions. The host validates and commits the complete selected batch atomically against the reviewed revision, versions, leases and budgets; success requires its canonical acknowledgement. The private copy remains saved, including after failure or cancellation.

At most 32 unmerged copies per source/local owner are listed using metadata projections. Merge bases survive app restart, but merging requires the original source activity and host; a restarted or transferred room is a new authority and does not automatically accept an old branch. This is explicit review for a continuing room, not a general cross-room synchronization service.

### Passing hosting

The connected host can choose **Pass hosting** beside an admitted person in People. That person explicitly accepts. Everyone pauses editing, drains queued intentions and saves the sealed checkpoint before the source host commits the transfer. The successor uses a fresh activity/checkpoint identity, direct one-use admission proofs and new resume credentials; public profiles and old room credentials cannot admit a participant to the successor room. Canvas objects, authors and canonical order remain intact. Games restart in fresh lobbies and undo/reservations/transients reset. The former host leaves and retains its accepted archive.

Precommit cancellation restores the original authority. Once commit may have been delivered, the original host remains frozen; Retry asks the same successor to confirm and never creates competing authority. Both apps must stay open. Active Draw & Guess drawing rounds and unfinished file transfers block handoff. The successor must already store every referenced photo/file; missing files require explicit download before retrying. Automatic crash/partition election and app-restart recovery of an unfinished handoff are unsupported.

## Export

PNG export supports the viewport, selection or whole current document. The offscreen painter uses the live screen's font resolver and the same geometric primitives. Export resolves photo assets from durable storage instead of relying on the bounded display cache; unavailable media produces an error. Output is bounded to 4096 pixels per side and 16 MiB. A deliberate platform save picker chooses the destination.

Import, download and export share one file-action slot. A nonmodal card reports choosing, preparing, waiting for a peer and saving without inventing a percentage; drawing remains available. The system picker supplies its own Cancel control. Preparation and peer waits can be cancelled from Huddle, and a safe failed or cancelled action offers an explicit retry. A result from a previous document, generation or view cannot mutate the current canvas. Once canonical insertion or an external save starts, an ambiguous failure offers no automatic retry. Cancelling does not recall bytes already sent to a peer or filesystem provider.

Files up to 32 MiB use a separate explicit-download lane with measured byte progress, cancellation and SHA-256 verification before durable availability. A same-process interruption retains bounded buffers; a newly admitted endpoint for the same stable peer can resume only after its fresh authoritative snapshot matches the activity/generation. App restart does not retain partial transfers. Clear, revocation, timeout, owner/activity changes and cancellation invalidate partial state. At most two incoming files share one 32 MiB buffer budget. Files remain outside the photo display cache, and control/drawing messages can run between 16 KiB pages.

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
| Incoming file buffers | 2 transfers, 32 MiB total, 120-second idle expiry |
| Pending offline copies | 32 per source/local owner |
| Game drawing per round | 128 KiB |
| Replay | 256 transitions, 8 MiB |

Native payloads remain bounded; larger documents/assets travel in pages with limits on concurrent buffers and idle transfers. Imported media is validated and content-addressed with SHA-256. Android, JVM and iOS have bounded photo/profile preparation and PNG codecs. Physical iPhone picker/save/overwrite and photo annotation/export were exercised. Native nearby capability remains explicit on each current target.

Before web retirement, real JS/Wasm tests retained profile, document and photo bytes across a server-stopped offline reload and exported identical PNGs. Browser download handoff could not confirm a filesystem write, and accessibility/repaint acceptance was still open. These are historical results of a retired platform, not current requirements; the implementation record remains in `../PROGRESS_FEATURES.md`.

## Hardware acceptance still required

Use physical devices and the packaged macOS app with Bluetooth enabled, no internet, and no shared Wi-Fi. The observed iPhone/Mac media, drawing and archive results are in [IOS_NEARBY.md](IOS_NEARBY.md); they do not close Android, three-device gameplay/recovery, radio-setting, range or measured latency acceptance. Emulators and the iOS simulator cannot establish Bluetooth interoperability or range. Automated protocol tests and headless renderings do not replace the remaining hardware checks.
