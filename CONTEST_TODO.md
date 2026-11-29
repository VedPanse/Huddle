# Huddle — remaining contest work

Deadline: **December 7, 2026, 23:59 CET / 2:59 p.m. Los Angeles time**. See the [official rules](https://kotlinconf.com/contest-rules/). This file contains unfinished work only. Implemented features and validation history are in [README.md](README.md), [CANVAS.md](MobileApp/CANVAS.md), [CANVAS_QUALITY.md](MobileApp/CANVAS_QUALITY.md) and [PROGRESS_FEATURES.md](PROGRESS_FEATURES.md).

Before starting an item, add **[In Progress]**, your chat/branch and the scope you own. Preserve other chats' claims and choose unclaimed work. Remove completed items after recording implementation and validation in `PROGRESS_FEATURES.md`.

## Implementation


- [ ] [In Progress] Finish browser semantics/keyboard and post-export regression validation after the profile/group UI integration. **Owner: main implementation chat, `codex/remaining-contest-work`.** Named controls and keyboard/storage flows now pass on JS/Wasm; final integrated build/CI remains.
- [ ] [In Progress] Add exact-group past-huddle history with New huddle / Restart, deferred invitations, fresh admission and preserved original archives. **Owner: main implementation chat, `codex/remaining-contest-work`.** Includes storage query, native start, UI and tests.
- [ ] Implement and validate a Windows/Linux native nearby adapter interoperable with the existing protocol; preserve the no-common-Wi-Fi requirement.
- [ ] Design and validate supported browser nearby participation. Local/PWA support alone does not provide nearby communication.

## Physical and host acceptance

- [ ] Test a physical Android↔Mac session with external internet off and no shared Wi-Fi/hotspot: discovery, public profiles, consent, drawing, media, reconnect and archive reopening. Use [the prepared acceptance worksheet](CONTEST_ACCEPTANCE.md).
- [ ] Run a three-device, 15-minute session: decline/accept, simultaneous drawing, photo annotation, complete game, late join/reconnect, leave and reopen the saved result.
- [ ] Independently verify radio configuration and measure bidirectional drawing delay on the actual devices; current device/OS records and qualitative observations are documented.
- [ ] [In Progress] Finish Windows/Linux package and startup CI for the updated UI. **Owner: main implementation chat, `codex/remaining-contest-work`.** Both hosts already pass local tests, package creation and captured startup; final integration remains.
- [ ] Complete manual Windows/Linux file-chooser, export and reopening acceptance on destination hosts.

## Submission

- [ ] Confirm redistribution rights and any reference-input restrictions for earlier Orbital artwork; the entrant confirmed ChatGPT as its source, recorded with the bundled texture hash in `THIRD_PARTY_NOTICES.md`. Bundled notices and source/capability review are complete.
- [ ] Confirm remaining entrant eligibility/authorship declarations before submitting; age 21, UCSD senior status and November 20 start date were supplied by the entrant.
- [ ] Record the real-device 3–5 minute screencast using [CONTEST_DEMO.md](CONTEST_DEMO.md).
- [ ] Submit the final reviewed [Huddle repository](https://github.com/VedPanse/Huddle) URL and essay manually through the official form.

Advanced photo adjustments, large resumable transfers, additional games, host migration and disconnected document merging remain optional future scope in the PRD.
