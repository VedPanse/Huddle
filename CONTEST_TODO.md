# Huddle — remaining contest work

Deadline: **December 7, 2026, 23:59 CET / 2:59 p.m. Los Angeles time**. See the [official rules](https://kotlinconf.com/contest-rules/). This file contains unfinished work only. Implemented features and validation history are in [README.md](README.md), [CANVAS.md](MobileApp/CANVAS.md), [CANVAS_QUALITY.md](MobileApp/CANVAS_QUALITY.md) and [PROGRESS_FEATURES.md](PROGRESS_FEATURES.md).

Before starting an item, add **[In Progress]**, your chat/branch and the scope you own. Preserve other chats' claims and choose unclaimed work. Remove completed items after recording implementation and validation in `PROGRESS_FEATURES.md`.

## Implementation

- [ ] [In Progress] Complete the requested post-gate manual code review. **Owner: Evaluate Kotlin code quality chat.** Main's final automated gates pass: strict formatting, zero detekt, zero Qodana findings, 312 JVM/223 Android host executions including 50 previews, Android assembly and Mac packaging. Logs and physical-check boundaries are recorded in `PROGRESS_FEATURES.md`; the completed Qodana log is `/tmp/huddle-studio-qodana-clean.log`. Main has released the Gradle slot. Preserve other chats’ active claims. No cross-chat messages or overlapping Gradle invocations are authorized.

- [ ] [In Progress] Implement and validate a Windows/Linux native nearby adapter interoperable with the existing protocol; preserve the no-common-Wi-Fi requirement. **Owner: native transport chat.** WinRT/BlueZ GATT IO helper and common Weave codec/tests implemented; SDK secure-core integration, discovery/advertising, packaging and physical interoperability remain.

## Physical and host acceptance

Latest integrated checkpoint: **main implementation chat**, 312 JVM tests and 223 Android host executions including 50 previews, strict formatting, zero detekt/Qodana findings, Android assembly and Mac packaging. The signed iPhone count-cleanup build was installed; invitation/waiting/board-choice behavior passed in both directions, and the user confirmed smooth Mac drawing received on iPhone. Main's Gradle slot is free.

- [ ] Test a physical Android↔Mac session with external internet off and no shared Wi-Fi/hotspot: discovery, public profiles, consent, drawing, media, reconnect and archive reopening. Use [the prepared acceptance worksheet](CONTEST_ACCEPTANCE.md).
- [ ] Run a three-device, 15-minute session: decline/accept, simultaneous drawing, photo annotation, complete game, late join/reconnect, leave and reopen the saved result.
- [ ] Independently verify radio configuration and measure bidirectional drawing delay on the actual devices; current device/OS records and qualitative observations are documented.
- [ ] Rerun Windows/Linux package and startup CI against the final native-only revision. Earlier recorded commits passed local tests, package creation and captured startup on both hosts; the current integrated checkout has not been published.
- [ ] Complete manual Windows/Linux file-chooser, export and reopening acceptance on destination hosts.

## Submission

- [ ] Confirm redistribution rights and any reference-input restrictions for earlier Orbital artwork; the entrant confirmed ChatGPT as its source, recorded with the bundled texture hash in `THIRD_PARTY_NOTICES.md`. Bundled notices and source/capability review are complete.
- [ ] Confirm remaining entrant eligibility/authorship declarations before submitting; age 21, UCSD senior status and November 20 start date were supplied by the entrant.
- [ ] Record the real-device 3–5 minute screencast using [CONTEST_DEMO.md](CONTEST_DEMO.md).
- [ ] Submit the final reviewed [Huddle repository](https://github.com/VedPanse/Huddle) URL and essay manually through the official form.

Advanced photo adjustments, large resumable transfers, additional games, host migration and disconnected document merging remain optional future scope in the PRD.
