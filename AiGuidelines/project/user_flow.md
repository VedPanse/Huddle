# Huddle user flow

Use `../../MobileApp/CANVAS.md` for current detailed behavior and `../../CONTEST_ACCEPTANCE.md` for acceptance still outstanding. Historical test results do not establish a newly modified checkout.

## Profile and nearby

1. Launch to the dedicated profile page when required by first use or the prototype replay setting. Saved values are prefilled without erasing identity or work. Choose a name, optional local photo and one of six Orbital colors. Existing-profile editing supports Cancel/Back/Escape.
2. Explain nearby visibility and obtain applicable Bluetooth/nearby consent lazily. Start foreground discovery only when profile, capability and permission permit it. No account, internet, common Wi-Fi, hotspot, code or address is needed.
3. Show genuine profiles in the Nearby rail and useful empty/error states. A public-profile connection never admits anyone. A private canvas remains available independently of nearby support.
4. Tap nearby people to send invitations immediately. Accepted guests enter the waiting room while the inviter continues inviting and chooses a new board or a past board containing all selected identities. The host’s board choice opens the canvas automatically for accepted guests; late acceptance joins that open board. Pending/declined peers receive no document.

## Canvas and games

After admission, exchange the host's authoritative state. Draw, erase whole strokes and insert/edit typed objects. Each participant retains a private camera; Jump/Follow are explicit. Local previews are replaceable, completed operations are canonical, and per-person undo stops when later edits make restoration unsafe.

Canvas insertion exposes templates, widgets, file cards and Draw & Guess. File cards fetch bytes only through explicit Save file. Photos may load automatically within bounded caches. Draw & Guess opens a Join/Watch lobby, requires at least two joined players, gives only the current artist the private clue and reveals completed rounds in the gallery. Turn tags reject stale drawing packets.

Import/download/export use a bounded file-action state with cancellation during preparation/waiting and explicit safe retry. PNG export resolves durable assets. Preserve the current limits and cancellation/commit boundary.

## Leave, history and recovery

Explicit leave flushes pending editor intentions and checkpoints before teardown; failures remain visible. Private drafts reopen for editing. Accepted huddles reopen read-only and offer Edit a copy. A live native draft cannot be privately edited under its active checkpoint identity. History uses bounded summaries/pages while retaining full records. Archives never silently rejoin or contact former hosts. Replay excludes current private clues and transient presence/ink.

Denied permission, Bluetooth loss, unavailable helpers, unsupported adapters and failed saves produce actionable feedback. Disconnection retains accepted work and pauses shared editing; recovery respects admission and authoritative snapshots. Backgrounding stops public visibility according to the existing lifecycle. No unsupported platform silently uses LAN.

Database v4 migrations preserve legacy records; native protocol HDL4 requires compatible applications. Automated tests do not prove physical range, latency, Bluetooth interoperability or provider behavior. Current physical iPhone/Mac observations live in `../../MobileApp/IOS_NEARBY.md`.
