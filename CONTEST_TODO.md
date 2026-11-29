# Huddle — remaining contest work

Deadline: **December 7, 2026, 23:59 CET / 2:59 p.m. Los Angeles time**. See the [official rules](https://kotlinconf.com/contest-rules/). This file contains unfinished work only. Implemented features and validation history are in [README.md](README.md), [CANVAS.md](MobileApp/CANVAS.md), [CANVAS_QUALITY.md](MobileApp/CANVAS_QUALITY.md) and [PROGRESS_FEATURES.md](PROGRESS_FEATURES.md).

## Implementation

- [ ] Explore stronger Huddle app icon concepts and replace the current icon across Android, iOS, desktop and web.
- [ ] Verify and repair browser main-canvas screen-reader/keyboard semantics after the profile dialog closes; automation currently cannot enumerate that tree.
- [ ] Resolve or isolate the Wasm post-export viewport repaint/capture issue on an interactive browser/GPU; offline reopen and exported PNGs already pass.
- [ ] Implement and validate a Windows/Linux native nearby adapter interoperable with the existing protocol; preserve the no-common-Wi-Fi requirement.
- [ ] Design and validate supported browser nearby participation. Local/PWA support alone does not provide nearby communication.

## Physical and host acceptance

- [ ] Test a physical Android↔Mac session with external internet off and no shared Wi-Fi/hotspot: discovery, public profiles, consent, drawing, media, reconnect and archive reopening.
- [ ] Run a three-device, 15-minute session: decline/accept, simultaneous drawing, photo annotation, complete game, late join/reconnect, leave and reopen the saved result.
- [ ] Independently verify radio configuration and measure bidirectional drawing delay on the actual devices; current device/OS records and qualitative observations are documented.
- [ ] Verify Windows and Linux local features and packaging on their own hosts.

## Submission

- [ ] Confirm redistribution provenance for earlier Orbital texture/reference artwork; the bundled third-party notices and source/capability review are complete.
- [ ] Confirm remaining entrant eligibility/authorship declarations before submitting; age 21, UCSD senior status and November 20 start date were supplied by the entrant.
- [ ] Record the real-device 3–5 minute screencast using [CONTEST_DEMO.md](CONTEST_DEMO.md).
- [ ] Submit the final reviewed [Huddle repository](https://github.com/VedPanse/Huddle) URL and essay manually through the official form.

Advanced photo adjustments, large resumable transfers, additional games, host migration and disconnected document merging remain optional future scope in the PRD.
