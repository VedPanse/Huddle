# Huddle — remaining contest work

Deadline: **December 7, 2026, 23:59 CET / 2:59 p.m. Los Angeles time**. See the [official rules](https://kotlinconf.com/contest-rules/). This file contains unfinished work only. Implemented features and validation history are in [README.md](README.md), [CANVAS.md](MobileApp/CANVAS.md), [CANVAS_QUALITY.md](MobileApp/CANVAS_QUALITY.md) and [PROGRESS_FEATURES.md](PROGRESS_FEATURES.md).

Before starting an item, add **[In Progress]**, your chat/branch and the scope you own. Preserve other chats' claims and choose unclaimed work. Remove completed items after recording implementation and validation in `PROGRESS_FEATURES.md`.

## Implementation

- [ ] [In Progress] Implement and validate a Windows/Linux native nearby adapter interoperable with the existing protocol; preserve the no-common-Wi-Fi requirement. **Owner: native transport chat.** WinRT/BlueZ GATT IO helper and common Weave codec/tests implemented; SDK secure-core integration, discovery/advertising, packaging and physical interoperability remain.

## Physical and host acceptance

Latest integrated checkpoint: **November 29 selected feature extensions**, 520 JVM tests and 377 Android host executions including 62 previews, strict formatting, zero detekt/Qodana findings, Android assembly, shared iOS source compilation and Mac packaging. All 458 maintained Kotlin/KTS inputs match the analyzed snapshot. The Gradle slot is free. Earlier installed iPhone/Mac invitation, media and drawing observations remain recorded separately; the new feature builds have not been installed or exercised on physical devices. Update participating apps together to HDL5 before testing.

- [ ] Complete [F1–F8 in the feature acceptance worksheet](CONTEST_ACCEPTANCE.md#november-29-feature-acceptance--physical-devices): shared photo settings/export, larger resumable downloads, Connect Four, bidirectional graceful handoff/recovery and durable offline-copy merge review on supported devices.
- [ ] Test a physical Android↔Mac session with external internet off and no shared Wi-Fi/hotspot: discovery, public profiles, consent, drawing, media, reconnect and archive reopening. Use [the prepared acceptance worksheet](CONTEST_ACCEPTANCE.md).
- [ ] Run a three-device, 15-minute session: decline/accept, simultaneous drawing, photo annotation, complete game, late join/reconnect, leave and reopen the saved result.
- [ ] Independently verify radio configuration and measure bidirectional drawing delay on the actual devices; current device/OS records and qualitative observations are documented.
- [ ] Rerun Windows/Linux package and startup CI against the final native-only revision. Earlier recorded commits passed local tests, package creation and captured startup on both hosts; the selected-feature revision still needs fresh destination-host CI.
- [ ] Complete manual Windows/Linux file-chooser, export and reopening acceptance on destination hosts.

## Submission

- [ ] Confirm redistribution rights and any reference-input restrictions for earlier Orbital artwork; the entrant confirmed ChatGPT as its source, recorded with the bundled texture hash in `THIRD_PARTY_NOTICES.md`. Bundled notices and source/capability review are complete.
- [ ] Confirm remaining entrant eligibility/authorship declarations before submitting; age 21, UCSD senior status and November 20 start date were supplied by the entrant.
- [ ] Record the real-device 3–5 minute screencast using [CONTEST_DEMO.md](CONTEST_DEMO.md).
- [ ] Submit the final reviewed [Huddle repository](https://github.com/VedPanse/Huddle) URL and essay manually through the official form.
