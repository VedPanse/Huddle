# Huddle canvas

## Product behavior

The workspace is an expansive shared canvas with a private camera for each person. Pan and zoom never move another person's view. Draw with a pen or highlighter; erase whole strokes. Use Select to move, resize, rotate, duplicate, group, delete, or reorder objects. Hand navigates the canvas. Undo and redo apply to your own accepted changes and stop when another person's later edit makes restoration unsafe.

Add text, notes, photos, rectangles, ellipses, lines, arrows, frames, stickers, votes, timers, dice, file cards, or a Draw & Guess table. Drawing, photo annotation and ideas-board templates create ordinary editable objects. Photos retain their original prepared asset while crop and transform remain document properties. PDF and other file cards offer Download; receiving a card never executes its contents.

The people row anchors participants in the workspace. Jump moves your camera to another person's view; Follow tracks it until you navigate or draw yourself. Cursor, ink preview and reservation state are transient and excluded from the canonical document and export.

Clear is available to the host in More and requires confirmation. Leaving or opening history flushes pending editor intentions and local checkpoints. A missing connection pauses shared editing while keeping accepted work visible.

## Drafts, history and replay

A canvas with pending invitations is a private draft until someone else accepts. Accepted sessions save as huddles. Nearby scrolls into real local history, with lightweight document previews and pages of twenty records. Drafts reopen for editing. Accepted huddles reopen read-only and offer Edit a copy; archives do not rejoin former hosts. Opening a draft that belongs to a still-live native session forks it to avoid overwriting accepted work.

Replay shows observed accepted checkpoints in order, including object edits, removals and clears. It retains at most 256 recent transitions and an exact starting checkpoint within an 8 MiB journal budget. It does not invent intermediate states skipped by a conflated observation. Private artist clues are never journaled. Playback does not edit the saved current document.

Checkpoint writes coalesce over 500 ms. Leave explicitly flushes. Close attempts a final write, but abrupt process termination can lose the most recent pending window. Original legacy 4:3 histories remain readable; migration does not reconstruct sessions that were never saved.

## Export

PNG export supports the viewport, selection or whole current document. The offscreen painter uses the live screen's font resolver and the same geometric primitives. Export resolves photo assets from durable storage instead of relying on the bounded display cache; unavailable media produces an error. Output is bounded to 4096 pixels per side and 16 MiB. A deliberate platform save picker chooses the destination.

## Draw & Guess

Creating a table opens a lobby. Other admitted people choose Join or Watch. The host starts with two to eight joined players. Each player receives one 90-second drawing turn. Only the current artist receives the private word and can change the separate game drawing board. Correct guesses earn 100 points and award the artist 25 points per correct guess. The host advances rounds; completed rounds reveal their word and enter the gallery. A game never replaces the free canvas.

Game projections are tailored to each recipient. Current words and private word lists are not embedded in a public document. Late game drawing packets carry a turn index and cannot restore a previous round after the table advances.

## Architecture

- `domain/model/canvas`: immutable world geometry, typed objects, commands, game projections and replay.
- `domain/canvas`: host authority and pure game transitions.
- `data/source/local/canvas`: versioned codecs and bounded history previews.
- `data/repository`: storage, assets and nearby room orchestration.
- `data/source/nearby`: admitted document protocol, paged transfers, presence and private game relay.
- `presentation/canvas`: editor effects, durable checkpoints and UI mapping.
- `presentation/components/canvas`: deterministic editor controller, drawing surface, tools, cards and export painter.
- `presentation/screens/huddle`: lifecycle/profile/navigation adapter with a pure state/event screen.

The native endpoint supplies actor identity independently of command data. The host checks admission, generation, expected object versions, duplicate operation IDs, reservations and resource budgets before committing. A single logical command represents a completed gesture; live previews can be dropped without losing accepted work. Deltas preserve canonical object order. Late joins and reconnects receive authoritative snapshots.

## Resource budgets

| Resource | Limit |
| --- | --- |
| Admitted participants | 8 |
| Objects per document | 2,000 |
| Points per stroke / document | 2,048 / 100,000 |
| Document / operation | 8 MiB / 256 KiB |
| Edit reservation | 5 seconds |
| Undo actions per person | 100 |
| Prepared photo | 1024 pixels on longest side, 256 KiB JPEG |
| Source photo / shared file | 20 MiB / 2 MiB |
| Game drawing per round | 128 KiB |
| Replay | 256 transitions, 8 MiB |

Native payloads remain bounded; larger documents/assets travel in pages with limits on concurrent buffers and idle transfers. Imported media is validated and content-addressed with SHA-256. Desktop and Android support media operations. Other source targets compile and report unsupported operations explicitly.

## Hardware acceptance still required

Use a physical Android device or iPhone and the packaged macOS app with Bluetooth enabled, no internet, and no shared Wi-Fi. Confirm real names/photos/colors, decline versus accept, bidirectional drawing and object edits, reconnect, game clue privacy, and local archive reopening after both apps restart. Check photo import/export on Android/macOS; the iPhone adapter supports shared canvas traffic, but iOS media import/export remains unsupported. Emulators and the iOS simulator cannot establish Bluetooth interoperability or range. Automated protocol tests and headless renderings do not replace this hardware check. iPhone setup and a reproducible offline test are in [IOS_NEARBY.md](IOS_NEARBY.md).
