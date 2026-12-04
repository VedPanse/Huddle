# Huddle physical acceptance worksheet

## Open checks

- [ ] [In Progress] **Native transport chat** — validate Windows and physical WinRT/BlueZ interoperability.
- [ ] [In Progress] **Nearby diagnostics chat** — time sustained drawing, final curve refinement and imports across three devices, including Mac-origin strokes.
- [ ] [In Progress] **Nearby diagnostics chat** — retest recovery after a peer leaves and time invitation delivery from sender to visible prompt.
- [ ] Retest four-device discovery, Bluetooth approval across Mac relaunches, reconnects and a 15-minute three-device session.
- [ ] Complete the F1–F15 worksheet below, Android–Mac offline checks, Windows file export and final Windows/Linux package checks.
- [ ] After feature work, finish the quality gates and manual review. Confirm artwork redistribution rights and complete the manual contest submission.

## December 2 HDL9 reconnect retest

December 2, physical Mac host and iPad guest on HDL9: reopened the saved handwriting canvas, drew twice via Device Hub across a 5.5-second pause and observed both strokes on both screens. No waiting-room transition or warning appeared during that sequence. Host Leave returned the iPad to Nearby with the Mac visible and no error. This run did not measure end-to-end latency or cover four devices.

This is a procedure and blank evidence record, not a passed test. Use it with [open checks](#open-checks), [iPhone observations](MobileApp/IOS_NEARBY.md) and [the demo script](CONTEST_DEMO.md). Existing observations remain valid only within their recorded conditions. Do not reset profiles, delete archives or uninstall apps to prepare a run. Update every participating app to HDL6 before testing the current November 29 extensions. Restart/crash/lineage implementation passes native automated gates; every new row below remains Not run until observed on compatible installed builds.

## Record the run

| Field | Value to fill before testing |
| --- | --- |
| Date, tester and run ID | Pending |
| Commit plus any uncommitted source changes | Pending; record `git rev-parse HEAD` and `git status --short` |
| Installed build on each device | Pending; confirm matching HDL13 builds, not just a matching app name |
| Android model / OS / Play services | Pending |
| Mac model / macOS / packaged app build | Pending |
| Third device model / OS / build | Pending |
| Distance, room and obstacles | Pending |
| Local photo and small PDF test fixtures | Pending; use nonpersonal files available before disconnecting |
| Uncut recording location and frame rate | Pending; retain locally, with participant consent |

Install dependencies and compatible builds before disconnecting. Use the packaged Mac app so Bluetooth consent belongs to the application. Keep all participating apps foregrounded and devices awake. Record each device's actual Settings panels: Bluetooth on, Wi-Fi off, cellular data off where present, hotspot/tethering off, and Ethernet/VPN or other internet paths disconnected. On iPhone use Settings, not only Control Center. A failed website load alone does not prove the radio setup. Do not disconnect a development cable unless the installed app can run independently; explicitly record any cable and whether it exposes networking.

## November 30 Samsung and Mac observation

The entrant explicitly confirmed the physical Samsung SM-S938U1 and Mac flow worked end to end:
nearby discovery, invitation/admission, shared canvas opening and drawing in both directions.
This followed the Android advertising-permission correction and in-place installation. Android
reported API 37; Bluetooth and the app's requested permissions were enabled. No live screens were
viewed by the agent. Exact discovery/drawing timings, isolated radio settings, simultaneous edits,
independent camera behavior and the other detailed acceptance steps below were not separately
reported, so this observation does not mark every condition of A1/A3/A4 or the full worksheet passed.

## HDL8 Apple-device retest — December 2

Code and protocol regressions do not verify BLE performance. Update both physical applications together and record real radio settings, actual device builds and timestamps. No internet or shared Wi-Fi/hotspot is required. Preserve existing saved work and profiles. The targets below assume a healthy admitted quorum; report actual measurements rather than inferring them from a passing build.

| Step | Check / target | Physical result |
| --- | --- | --- |
| M1 | Foreground Mac/iPhone/iPad discover each other without manual retries. Repeat launch order; measure each direction (initial discovery target p95 ≤10 s). | Initial HDL7 run failed; after fresh installation and the iPhone alert correction, the entrant confirmed all three see one another. Matching HDL8 builds are now installed; repeat discovery/timing not yet recorded. |
| M2 | Bluetooth off/on and an OS permission wait recover automatically, without replacing a healthy scanner or another person's connection. | Not run on HDL7 |
| M3 | Invite in each direction; recipient enters the waiting room, inviter chooses new or compatible past board, both open the same canonical canvas. | Not run on HDL7 |
| M4 | Draw three-second curves, then simultaneously. Separate local feedback (target ≤2 display frames), first remote ink (p95 <500 ms) and canonical completion (p95 <1 s). Verify full precision and no lingering/cancelled ghosts. | HDL7 Mac/iPad Pencil run lagged about thirty seconds, then froze for recovery; duplicate notices were visible. HDL8 source/native regressions pass and all three apps are updated; fresh physical retest pending. No instrumented percentiles recorded. |
| M5 | Import a local photo while drawing in both directions. Confirm progress, no spurious election or loss of accepted work, and complete photo bytes after delivery. | Not run on HDL7 |
| M6 | Repeat disconnect/rejoin and app restart with fresh admission as required; saved work and durable recovery promises remain intact. | Not run on HDL7 |

## Four-device discovery and startup retest

Reported November 30: with Mac, iPad, iPhone and Android open, Mac saw 2 peers, Android 1, iPad 2
and iPhone all 3. Invitations arrived promptly and correctly, but Android fell behind when the
huddle opened. December 2 HDL7 source fixes cover generation-tagged radio recovery, metadata-first
profile exchange, connection/identity deadlines, admission delivery fences and priority payload scheduling.
Mac/iPhone/iPad were available December 2; their initial mutual discovery was confirmed, followed by the reported slow Pencil/recovery failure. Matching HDL8 builds are installed for the corrected Apple retest. Android remains unavailable, so the four-device acceptance below is **not run**. Protocol doubles do not measure BLE.

| Step | Expected observation | Result / conditions / timing |
| --- | --- | --- |
| G1 | Install the same current HDL13 build on all four devices. Record names, OS/builds, host role and actual radio settings with no internet/shared Wi-Fi. Keep all apps foregrounded. | Not run |
| G2 | Start in different launch orders. Every device eventually shows the other 3 real profiles without a manual search retry, duplicates or disappearing admitted peers. Record each direction's discovery delay and any automatic refresh delay. | Not run |
| G3 | Invite/accept all three guests. Each invitee enters the waiting room while the inviter continues selecting people. | Not run |
| G4 | Open a new huddle, then repeat with a saved huddle containing distinguishable objects. All four receive current content; Android joins with the same canonical state. Record opening delay per guest. | Not run |
| G5 | Draw/edit on Android and each Apple device. Verify accepted content converges on all four; record first-preview and complete-stroke delay separately. | Not run |
| G6 | Repeat with Android and an Apple mobile device hosting. Exercise a late acceptance and a temporary disconnect/reconnect without losing accepted content or another peer's connection. | Not run |

## Two-device Android and Mac run

Use fresh test content while retaining existing saved records. For each row record Pass, Fail or Not run, a timestamp and the actual observation. Any unexpected disclosure, lost accepted work or stale canonical content is a failure; preserve the evidence before retrying.

| Step | Action and expected result | Result / timestamp / observation |
| --- | --- | --- |
| A1 | Confirm distinct public names/colors and radio settings. Discover each real profile; record elapsed discovery time separately in each direction. | Not run |
| A2 | Mac invites Android; Android declines. Android receives no board content or accepted archive from that declined invitation. Public profile visibility alone remains allowed. | Not run |
| A3 | Tap a person and confirm the invitation appears immediately. Accept explicitly: the guest sees the waiting room, host stays on Nearby and can invite others. Choose New huddle or a compatible past board; accepted guests enter automatically, pending guests only after later acceptance. | Not run |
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

An edited four-minute screencast can demonstrate these features, but cannot replace this sustained recording. This baseline does not verify graceful handoff or offline-copy merging; complete F5–F8 below separately. Background hosting is not promised. HDL6 majority crash/partition recovery needs the separate F9–F15 checks below; this baseline does not validate it.

## Bidirectional drawing-delay measurement

Use one external camera that shows both physical displays in the same frame. Screen recordings with unsynchronized clocks cannot establish end-to-end delay. Record camera frame rate, visible touch/stylus or pointer contact, direction, host role, distance and concurrent traffic. Keep the original speed and footage.

For each direction, draw at least ten distinct strokes over roughly three seconds each. For each stroke record the frame where local ink first appears and where its corresponding remote ink first appears. Compute `(remote frame - local frame) / frames per second * 1000` milliseconds. Separately record frames from local gesture completion to appearance of the complete remote stroke. First preview and full canonical delivery are different measurements; record missing previews or unfinished strokes explicitly rather than discarding them. Report sample count, median, maximum and observation uncertainty (at least one frame per endpoint). This is observed visual delay, not a BLE-only benchmark or a product guarantee.

| Sample | Direction / host | FPS | Local first frame | Remote first frame | First-ink delay ms | Local end frame | Remote complete frame | Completion delay ms / notes |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | Pending | Pending | Pending | Pending | Pending | Pending | Pending | Pending |

Repeat in the reverse direction and under simultaneous drawing/photo traffic. Record failures and retries. Range checks need separate distances/obstacles and disconnect/recovery observations; a successful tabletop run establishes no maximum range.

## Close the evidence record

Record each failed or incomplete step, its reproduction and the build used. After fixes, rerun affected steps on the installed corrected build and preserve both results. Transfer a concise factual result into PROGRESS_FEATURES.md and the relevant platform record; remove a TODO only when its full acceptance condition passes. Keep private device logs, personal media and unredacted participant recordings outside the repository.

The entrant confirmed eligibility, contest-specific creation and submission rights on December 3. The screencast and outstanding physical measurements still need to be recorded. Ubuntu ARM64 passed native PNG export and private-draft reopening with IP disabled. Windows host acceptance and physical Bluetooth pairings remain open.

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
| F8 | Restart the app while retaining an offline copy; rejoin the original room and review it. After a shared Clear or an unrelated new activity, confirm old content is not silently restored. Authenticated descendant-room review is tested separately in F12. | Not run |


## HDL6 restart, lineage and majority acceptance

Record both the original and fresh activity IDs/builds where diagnostics expose them, and retain the original accepted archives/private copies. Repeat supported media paths on Android, physical iPhone and packaged Mac; protocol doubles do not prove radio behavior. Never uninstall or erase app data to simulate a crash. Confirm that a killed installed app can relaunch independently of the development debugger.

| ID | Procedure and required observation | Result |
| --- | --- | --- |
| F9 | Explicitly request a nonpersonal file larger than 2 MiB, stop partway and force-quit only the receiving app. Relaunch without erasing data: no new file is fetched and no save picker appears before fresh explicit admission. After the ready snapshot and matching manifest, confirm the saved byte offset resumes with a new request, final SHA-256 matches and Save file still requires an explicit destination choice. | Not run |
| F10 | Cancel a partial download, restart/readmit and verify it stays cancelled. Repeat with Clear, revoked admission and an unrelated huddle. Retain a second untouched file card and verify it never downloads. Record any storage error; it must not report completion or successful cancellation before durable cleanup. | Not run |
| F11 | Keep three admitted devices in a ready canvas, confirm accepted notes/ink on all, then force-quit the host. With the other two foregrounded/in range, observe Recovering huddle and eventual single fresh host/activity. Compare objects/authors/order and new archives; game lobbies/undo must be fresh, with no private clue replay. Restart the old host: discovery alone must grant neither voting nor canvas access. Use fresh explicit admission before it can rejoin. | Not run |
| F12 | Create an offline copy, edit privately and preserve its source archive. Restart that archive into a new admitted huddle or use a compatible recovered descendant whose host was an original participant. Review conflicts deliberately, change the shared board during review and confirm stale review refresh. Merge only after canonical acceptance; verify the actual target receipt and that the original archive, frozen base and private copy remain saved. Unrelated rooms, wrong identity/source hash or an intervening Clear must not silently inherit edits. | Not run |
| F13 | In a two-person huddle, kill/disconnect the host. The lone survivor must retain frozen accepted work and may create a private offline copy, but must not claim automatic host authority. Reconnect explicitly and verify convergence. Then partition a three-person huddle: the majority may recover; the isolated old host must not publish edits or serve new shared reads from cached readiness. Heal the partition and confirm only one authority. | Not run |
| F14 | With three or more devices, interrupt membership change after the previous group's terminal decision but before the new group's activation; also interrupt a canonical confirmation after durable acceptance. Restore available majorities and verify adoption of the highest accepted work, one host, no dropped accepted object and no permanent stale/paused state. Record exact timing and failures rather than assuming packet-loss coverage. | Not run |
| F15 | Update an existing app database through migration 5→6 without reset. Reopen old drafts, accepted archives, offline copies and photos/files. After a member leaves and apps restart, verify former-member group history still finds the archive and current names win. Resume an originally consented partial file through a validated same-generation descendant; a changed hash/resource or Clear must block it. | Not run |

F14's exact lost-message and durable-write failure windows also require deterministic protocol/real-Room regressions; an ordinary physical crash does not prove every window occurred. Hardware results, automated results and manual source review must be recorded separately.

Host-only observation on November 29: the packaged HDL6 Mac build reopened the existing saved profile and accepted group archives without resetting application data. This covers part of F15 only; it does not complete the device-pair, byte-resumption or majority acceptance procedures. Screen access was stopped at the entrant's request; subsequent checks use background commands.


HDL8 December 2 retest result: **failed**. The entrant reports no drawing sync from iPad and disconnection of the other devices. Earlier pending retest entries above are superseded by this result; the current build is not accepted for sustained drawing. Further size-only native diagnostics and slow-frame recovery regressions are in progress.
