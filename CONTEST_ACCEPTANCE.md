# Huddle physical acceptance worksheet

This is a procedure and blank evidence record, not a passed test. Use it with [the remaining checklist](CONTEST_TODO.md), [iPhone observations](MobileApp/IOS_NEARBY.md) and [the demo script](CONTEST_DEMO.md). Existing observations remain valid only within their recorded conditions. Do not reset profiles, delete archives or uninstall apps to prepare a run. Update every participating app to HDL5 before testing the November 29 extensions.

## Record the run

| Field | Value to fill before testing |
| --- | --- |
| Date, tester and run ID | Pending |
| Commit plus any uncommitted source changes | Pending; record `git rev-parse HEAD` and `git status --short` |
| Installed build on each device | Pending; confirm matching HDL4 builds, not just a matching app name |
| Android model / OS / Play services | Pending |
| Mac model / macOS / packaged app build | Pending |
| Third device model / OS / build | Pending |
| Distance, room and obstacles | Pending |
| Local photo and small PDF test fixtures | Pending; use nonpersonal files available before disconnecting |
| Uncut recording location and frame rate | Pending; retain locally, with participant consent |

Install dependencies and compatible builds before disconnecting. Use the packaged Mac app so Bluetooth consent belongs to the application. Keep all participating apps foregrounded and devices awake. Record each device's actual Settings panels: Bluetooth on, Wi-Fi off, cellular data off where present, hotspot/tethering off, and Ethernet/VPN or other internet paths disconnected. On iPhone use Settings, not only Control Center. A failed website load alone does not prove the radio setup. Do not disconnect a development cable unless the installed app can run independently; explicitly record any cable and whether it exposes networking.

## Two-device Android and Mac run

Use fresh test content while retaining existing saved records. For each row record Pass, Fail or Not run, a timestamp and the actual observation. Any unexpected disclosure, lost accepted work or stale canonical content is a failure; preserve the evidence before retrying.

| Step | Action and expected result | Result / timestamp / observation |
| --- | --- | --- |
| A1 | Confirm distinct public names/colors and radio settings. Discover each real profile; record elapsed discovery time separately in each direction. | Not run |
| A2 | Mac invites Android; Android declines. Android receives no board content or accepted archive from that declined invitation. Public profile visibility alone remains allowed. | Not run |
| A3 | Tap a person and confirm the invitation appears immediately. Accept explicitly: guest shows Shared Studio, host stays on Nearby and can invite others. Choose New huddle or a compatible past board; accepted guests enter automatically, pending guests only after later acceptance. | Not run |
| A4 | Draw identifiable strokes in both directions, then simultaneously. Confirm full final strokes without duplicates. Pan/zoom one camera; the other stays independent. | Not run |
| A5 | Add/move a note and shape. Undo your own accepted change. Exercise a competing object edit; undo must not erase another person's later change. | Not run |
| A6 | Import the local photo, annotate from the other device, crop/move it and explicitly export PNG. Open the saved PNG and verify photo and ink. | Not run |
| A7 | Share the small file card. Receiving it must not open a save picker automatically. Explicitly Save file; exercise cancel, deliberate retry and save. Compare downloaded bytes or SHA-256 with the source. | Not run |
| A8 | Switch off the client's Bluetooth briefly. Confirm disconnected shared editing pauses. Restore Bluetooth and use recovery; accepted content returns without duplicate edits. Record outage/recovery duration. | Not run |
| A9 | Leave normally to flush. Reopen the accepted archive read-only on both devices, restart apps and reopen again. Confirm durable photo/ink and existing records remain. Opening history must not rejoin the old room. | Not run |
| A10 | Repeat invitation/admission, bidirectional drawing and recovery with Android hosting. | Not run |

## Three-device sustained run

Start an uncut 15-minute recording after all three devices' setup is documented. Use Android, Mac and a physical iPhone where available; a simulator is not a third radio participant.

| Window | Required actions | Result / timestamps / observations |
| --- | --- | --- |
| Minutes 0–3 | Host starts with one accepted participant. Third person declines, then accepts a fresh invitation after a note and strokes exist. Confirm no pre-admission board access and correct late-join snapshot. | Not run |
| Minutes 3–6 | All draw simultaneously; change tools, move objects, pan independent cameras, and annotate a shared photo. Check final convergence on every device. | Not run |
| Minutes 6–10 | At least two people Join Draw & Guess; the other may Watch. Show artist and guesser views separately. Only the artist sees the current clue. Finish a round and inspect its result/gallery. | Not run |
| Minutes 10–13 | Interrupt one client's Bluetooth while the host remains foregrounded. Other peers keep editing. Restore/reconnect; confirm catch-up, correct current game turn and no private clue leakage. | Not run |
| Minutes 13–15+ | Export, leave normally and reopen on each device. Restart apps and verify the saved result and original archives. Continue beyond 15 minutes if required to complete the game or recovery; record actual duration. | Not run |

An edited four-minute screencast can demonstrate these features, but cannot replace this sustained recording. This baseline does not verify graceful handoff or offline-copy merging; complete F5–F8 below separately. Background hosting and crash/partition host election remain unsupported.

## Bidirectional drawing-delay measurement

Use one external camera that shows both physical displays in the same frame. Screen recordings with unsynchronized clocks cannot establish end-to-end delay. Record camera frame rate, visible touch/stylus or pointer contact, direction, host role, distance and concurrent traffic. Keep the original speed and footage.

For each direction, draw at least ten distinct strokes over roughly three seconds each. For each stroke record the frame where local ink first appears and where its corresponding remote ink first appears. Compute `(remote frame - local frame) / frames per second * 1000` milliseconds. Separately record frames from local gesture completion to appearance of the complete remote stroke. First preview and full canonical delivery are different measurements; record missing previews or unfinished strokes explicitly rather than discarding them. Report sample count, median, maximum and observation uncertainty (at least one frame per endpoint). This is observed visual delay, not a BLE-only benchmark or a product guarantee.

| Sample | Direction / host | FPS | Local first frame | Remote first frame | First-ink delay ms | Local end frame | Remote complete frame | Completion delay ms / notes |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | Pending | Pending | Pending | Pending | Pending | Pending | Pending | Pending |

Repeat in the reverse direction and under simultaneous drawing/photo traffic. Record failures and retries. Range checks need separate distances/obstacles and disconnect/recovery observations; a successful tabletop run establishes no maximum range.

## Close the evidence record

Record each failed or incomplete step, its reproduction and the build used. After fixes, rerun affected steps on the installed corrected build and preserve both results. Transfer a concise factual result into PROGRESS_FEATURES.md and the relevant platform record; remove a TODO only when its full acceptance condition passes. Keep private device logs, personal media and unredacted participant recordings outside the repository.

The actual screencast, physical measurements and entrant declarations remain pending until supplied or observed. Windows/Linux destination-host chooser/export/reopening checks remain separate from native nearby support, which is unsupported on those hosts.

## November 29 feature acceptance — physical devices

These rows require actual devices; automated state/protocol, SQLite and UI tests do not complete them.
Repeat supported shared UI flows on Android, iPhone and Mac, and record exact build/device/radio settings.

| ID | Procedure | Result |
| --- | --- | --- |
| F1 | Adjust a shared photo's brightness, contrast, saturation, warmth and filter. Confirm one completed slider gesture is one undo step; compare the other device, saved archive/replay and exported PNG. | Not run |
| F2 | Explicitly download a nonpersonal file larger than the former limit. Check measured bytes while drawing on another device; cancel and retry deliberately. Save through the platform picker and compare SHA-256. | Not run |
| F3 | Interrupt a partial download without closing either app. Reconnect/readmit the same stable profile and verify resumption after the fresh snapshot; clear/revoke instead and verify the partial request cannot resume. | Not run |
| F4 | Play Connect Four from two devices: seats, rapid clicks, full column, win/draw, restart, late join and saved/replayed board. Confirm another person's later turn cannot be overwritten by a stale action. | Not run |
| F5 | Pass hosting Mac→iPhone, then iPhone→Mac in a fresh room. Accept explicitly, confirm object placement/authorship/order, fresh game lobbies and new undo history; former host must leave without ending the successor room. | Not run |
| F6 | Cancel a handoff before commit, then interrupt its final confirmation and retry. Confirm no concurrent old/new authority. Missing successor files and an active Draw & Guess round must block preflight without silently downloading files. | Not run |
| F7 | Create a private offline copy, disconnect, edit it, then rejoin its original still-running room. Change/delete the same object remotely, review each conflict, refresh after a new remote edit and merge deliberately. Confirm the shared result and that the private copy remains saved. | Not run |
| F8 | Restart the app while retaining an offline copy; rejoin the original room and review it. After a shared Clear or a new/transferred activity, confirm old content is not silently restored or merged into that other authority. | Not run |
