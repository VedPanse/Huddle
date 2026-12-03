# Huddle — remaining contest work

Deadline: **December 7, 2026, 23:59 CET / 2:59 p.m. Los Angeles time**. See the [official rules](https://kotlinconf.com/contest-rules/). This file contains unfinished work only. Implemented features and validation history are in [README.md](README.md), [CANVAS.md](MobileApp/CANVAS.md), [CANVAS_QUALITY.md](MobileApp/CANVAS_QUALITY.md) and [PROGRESS_FEATURES.md](PROGRESS_FEATURES.md).

Before starting an item, add **[In Progress]**, your chat/branch and the scope you own. Preserve other chats' claims and choose unclaimed work. Remove completed items after recording implementation and validation in `PROGRESS_FEATURES.md`.

## Implementation


- [ ] [In Progress] Implement and validate a Windows/Linux native nearby adapter interoperable with the existing protocol; preserve the no-common-Wi-Fi requirement. **Owner: native transport chat.** WinRT/BlueZ GATT IO helper and common Weave codec/tests implemented; SDK secure-core integration, discovery/advertising, packaging and physical interoperability remain.
- [ ] Be able to send text messages?

## Final code quality — after feature coding

- [ ] After all remaining feature implementation is complete, run the final formatting/analyzer and focused manual-review pass. **Do not start maintenance while feature coding is unfinished**, per the entrant's November 30 instruction. The last completed Qodana scan reported one formatting diagnostic before subsequent expression cleanup; no clean final Qodana result is claimed.

## Physical and host acceptance

- [ ] [In Progress] Measure sustained physical Pencil drawing and import latency on HDL9. **Owner: this chat / `huddle/remaining-contest-work`.** The December 2 Mac–iPad pause-and-draw and graceful Leave retest passed. On December 2 the user still observed almost 10 seconds of remote drawing lag. Reproduce and time Pencil input to first remote ink and final stroke separately, including during imports and in mixed-device sessions.

- [ ] Verify the December 1 approved A/C recovery flow on real devices: required approval uses a native alert once per unresolved episode, ordinary errors use a blue-pill inline notice, Settings return recovers and completed work remains. Verify macOS retains Bluetooth approval across relaunch and another certificate-signed rebuild. Source implementation, headless/native-dialog regressions, Android assembly and signed Apple builds pass; physical permission retention and Mac/iPhone/four-device discovery still need confirmation. No app preference substitutes for actual OS authorization.

- [ ] **Next physical retest: four-device discovery and startup reliability.** Source fixes and automated regressions were implemented December 1; only Mac was available, so this remains unverified on radios. The November 30 iPad/iPhone/Android/Mac session showed Mac seeing 2 peers, Android 1, iPad 2 and iPhone all 3; invitations worked promptly but Android fell behind at canvas opening. Update all four apps together, reproduce the original setup without internet/shared Wi-Fi, confirm each sees the other 3, invite/accept all, open a new and a saved huddle, and verify Android's initial state and subsequent edits converge everywhere. Record device/build/radio conditions and discovery/startup/drawing delay. See [the four-device worksheet](CONTEST_ACCEPTANCE.md#four-device-discovery-and-startup-retest).

Latest functional checkpoint: **December 2 HDL8 frame scheduling and canvas notices**, 855 JVM tests, 584 Android host executions including 74 previews and 13 focused native iOS tests, with zero failures/errors/skips. Android assembly, signed Mac packaging, signed physical-iOS build, strict app signatures and the helper's radio-free dry-run pass. The unchanged pinned Apple GATT timeout overlay previously passed nine preparer/source regressions; native XCTest additions were not run. The final quality sweep remains deferred. Deployment and physical observations are recorded separately in `PROGRESS_FEATURES.md`; a passing serial-link double is not a radio/latency measurement. Update participating apps together before physical acceptance.

- [ ] Complete [F1–F15 in the feature acceptance worksheet](CONTEST_ACCEPTANCE.md#november-29-feature-acceptance--physical-devices): shared photo settings/export, larger resumable downloads, Connect Four, bidirectional graceful handoff, majority crash/partition recovery, restart-persistent downloads and authenticated descendant offline-copy merge review on supported devices.
- [ ] Complete remaining physical Android↔Mac acceptance: document external internet off and no shared Wi-Fi/hotspot, then verify decline/privacy, media, reconnect and archive reopening. The entrant confirmed discovery, invitation/admission, canvas opening and bidirectional drawing end to end on Samsung SM-S938U1 and Mac on November 30. Use [the prepared acceptance worksheet](CONTEST_ACCEPTANCE.md).
- [ ] Run a three-device, 15-minute session: decline/accept, simultaneous drawing, photo annotation, complete game, late join/reconnect, leave and reopen the saved result.
- [ ] Independently verify radio configuration and measure bidirectional drawing delay on the actual devices; current device/OS records and qualitative observations are documented.
- [ ] Rerun Windows/Linux package and startup CI against the final native-only revision. Earlier recorded commits passed local tests, package creation and captured startup on both hosts; the selected-feature revision still needs fresh destination-host CI.
- [ ] Complete manual Windows/Linux file-chooser, export and reopening acceptance on destination hosts.

## Submission

- [ ] Confirm redistribution rights and any reference-input restrictions for earlier Orbital artwork; the entrant confirmed ChatGPT as its source, recorded with the bundled texture hash in `THIRD_PARTY_NOTICES.md`. Bundled notices and source/capability review are complete.
- [ ] Confirm remaining entrant eligibility/authorship declarations before submitting; age 21, UCSD senior status and November 20 start date were supplied by the entrant.
- [ ] Record the real-device 3–5 minute screencast using [CONTEST_DEMO.md](CONTEST_DEMO.md).
- [ ] Submit the final reviewed [Huddle repository](https://github.com/VedPanse/Huddle) URL and essay manually through the official form.
