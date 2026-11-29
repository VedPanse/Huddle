# Huddle — contest readiness

Audited November 28, 2026 against the repository and the [current rules](https://kotlinconf.com/contest-rules/). Deadline: **December 7, 2026 at 23:59 CET / 2:59 p.m. Los Angeles time**. The [contest page](https://kotlinconf.com/contest/) requires at least two platforms. Judging weights are novelty 40%, Kotlin Multiplatform/shared Kotlin 40%, and Kotlin conventions 20%. These weights are not an acceptance probability.

A checked implementation item means code and its stated automated checks exist. It does not imply physical-device acceptance. This file is the current checklist; earlier milestone lists in `PROGRESS_FEATURES.md` remain historical.

## Already implemented

- [x] Chosen public names/photos/Orbital identities, explicit invitations and separate admission.
- [x] Native nearby adapters for Android, macOS and physical iPhone; no internet/common-network requirement or LAN fallback.
- [x] Expansive shared canvas: ink/highlighter/eraser, independent cameras, text/notes/shapes/photos/frames, selection/transforms/grouping, per-person undo and reservations.
- [x] Bounded canonical synchronization, previews, snapshots, asset validation, late-join and reconnect protocol.
- [x] Photo annotation/cropping/rotation, explicit-download file/PDF cards and PNG export on Android/JVM.
- [x] Local private drafts, accepted archives, read-only opening, editable copies and saved-change replay.
- [x] Templates, votes, timers, dice and stickers.
- [x] One complete game: Draw & Guess, with private artist clues, turns, scoring and completed-round galleries.
- [x] Shared state/event UI, pure reducers, platform IO boundaries and configured Spotless/ktlint checks.

Lost Together was an alternative to Draw & Guess, not a second mandatory game. No cloud AI, accounts, billing or analytics are needed for the offline product.

## Current implementation work

- [x] Finish iPhone canvas photo preparation, orientation/metadata handling and PNG encoding; verify bounded native codecs.
- [x] Finish iPhone profile-photo preparation. Explicit Files save/read already exists in the shared non-web implementation.
- [x] Finish browser canvas photo preparation, profile thumbnails, PNG encoding and explicit downloads for both JS and Wasm.
- [x] Replace the iPhone empty-placeholder save flow with export of a complete, uniquely staged file and verify temporary-file isolation/cleanup.
- [x] Expose the existing private-canvas action directly on Nearby, especially where nearby transport is unavailable.
- [x] Add a reproducible shared Kotlin/source accounting report, with exclusions and a stated method.
- [x] Document installation, key-feature walkthroughs and capability limits for every target.
- [x] Prepare a 3–5 minute real-device demo script and the project portion of the required 300-word essay.
- [x] Merge implementation, run scoped gates and inspect affected phone/desktop renders.

## Platform acceptance — do not infer from compilation

| Target | Current baseline | Remaining acceptance |
| --- | --- | --- |
| Android | Nearby, local/shared canvas, media, storage | Physical Mac↔Android discovery, consent, drawing, photo/file flow, reconnect and archive reopen |
| macOS | Nearby, local/shared canvas, media, storage | Sustained/recovery/range and three-device feature demonstration |
| Physical iPhone | Nearby/shared canvas exercised; user reported sub-second lag after the backlog fix | New media/profile picker/save behavior; bidirectional and sustained offline session |
| Windows/Linux JVM | Shared local canvas, JVM media/storage implementation | Host-specific run/package checks; nearby adapter remains unsupported |
| JS/Wasm browser | Private canvas/storage source, reachable through New draft | New media, actual browser persistence/reload and offline installation/cache checks; nearby remains unsupported |

- [ ] Run a physical Android↔Mac session with external internet off and no common Wi-Fi/hotspot.
- [ ] Run a physical iPhone↔Mac session covering the new photo import, annotation, explicit save and PNG export.
- [ ] Run a three-device, 15-minute session: invite/decline/accept, simultaneous drawing, photo annotation, complete game, late join/reconnect, leave and reopen the saved result.
- [ ] Record devices/OS versions, radio setup and observed gesture delay; retain measured evidence rather than promising a universal latency/range.
- [ ] Exercise actual JS and Wasm browser entry points, profile/media actions and Room persistence across reload on correctly isolated hosting.
- [ ] Add and verify browser offline cache/install support before promising offline reload of a previously loaded app.
- [ ] Verify Windows and Linux local features on their own hosts before claiming runtime parity.

## Remaining product work, ordered after parity

- [ ] Show real file-action progress (indeterminate where byte progress is unavailable), cancellation and deliberate retry without admitting unaccepted peers or automatically saving files.
- [ ] Design and validate a Windows/Linux native nearby adapter, including interoperability with the existing admitted protocol.
- [ ] Design supported browser nearby participation without redefining the product as same-LAN sharing. Browser-local/PWA support does not supply this adapter.

Advanced photo adjustments, large resumable transfers, more games, host migration, editing while disconnected and merging independently edited documents remain stretch work. Complete the demonstrated offline loop before expanding these.

## Coding conventions final pass (20% criterion)

- [x] Rerun configured Spotless/ktlint and compare the lint setup/source organization with the official Kotlin conventions. Audit: `/tmp/huddle-conventions-audit.log`, passed November 28, 2026.
- [x] Replace blanket naming/import/line-length rule opt-outs with a single annotated-Compose naming exception; generated resource imports are explicit.
- [x] Review dense long lines, large files, platform-specific file naming, public boundaries/KDoc and Kotlin idioms; separate cohesive responsibilities without adding pass-through layers.
- [x] Verify effective lint enforcement in a fresh process, including negative naming/line-length probes, rather than relying on cached settings.
- [x] Rerun relevant quality gates after cleanup, compare current renders with the earlier captures and perform a human conventions review. A clean configured linter is not a jury score.

The original audit found five globally disabled rules and 148 runtime lines over 200 characters. All five rules are now explicitly enabled. The final scan of 277 authored Kotlin/Gradle files found no lines over 140 characters, wildcard imports or source-level ktlint suppressions. Peer channels/invitations/checkpoints, canvas games/media/transients, editor gestures/object edits/reconciliation, Mac IPC and UI composition now have focused owners. The repository still has substantial orchestration files; file size alone is not a quality score. Policy and boundaries are documented in [CODING_CONVENTIONS.md](MobileApp/CODING_CONVENTIONS.md), following the [official Kotlin conventions](https://kotlinlang.org/docs/coding-conventions.html).

Conventions verification: `/tmp/huddle-conventions-gates-final-2.log` passed in one minute with strict Spotless, 231 JVM tests, 160 Android host executions, 133 JS browser tests and 133 Wasm browser tests; zero failures/errors/skips. Android assembly, JS/Wasm and actual iOS source metadata compilation, desktop packaging and Mac deep strict signature verification passed. All 32 current preview PNGs matched their earlier captures byte for byte; desktop/phone renders were also inspected. The fresh-process lint probe rejected the deliberately invalid code. Hardware/provider checks above remain open.

## Submission package

- [ ] Confirm personal eligibility and contest-period authorship with the entrant.
- [ ] Finalize the required 300-word personal/project/technology essay with truthful education and Kotlin background supplied by the entrant.
- [ ] Record the real-device 3–5 minute screencast; use the prepared script and show actual behavior.
- [ ] Verify the launch instructions from a fresh checkout on the claimed targets.
- [ ] Review license/third-party attribution, public repository state, source-sharing evidence and the final capability matrix.
- [ ] Submit the final GitHub URL and essay through the official form. Submission is a manual final action, not an automated script.

## Completed implementation evidence

The iOS codec suite passed five tests in the iOS simulator (`/tmp/huddle-contest-ios-media-test-2.log`): image bounds/aspect, white alpha flattening and PNG alpha, 128-pixel profile cropping, all eight EXIF orientations and metadata removal, malformed/oversized input rejection. These are codec tests; the physical picker/save and radio checks above remain open.

Both real headless-Chromium media suites passed six tests each (`/tmp/huddle-contest-browser-media-test-4.log`), covering photo/profile preparation, all EXIF orientations, malformed/oversized inputs, local-file read limits and PNG pixels. Browser download requests have an eight-URL/32 MiB retention cap. Whole-app persistence, offline reload and device filesystem handoff remain separate acceptance checks.

The consolidated gate `/tmp/huddle-contest-gates.log` passed in 1m24s: zero configured Spotless/ktlint violations; 231 JVM, 160 Android host (including 32 previews), 133 JS browser, 133 Wasm browser and nine selected iOS simulator tests, with zero failures/errors/skips. Common tests execute in multiple suites, so these are not distinct-test totals. Android assembly, shared iOS metadata/JS/Wasm compilation, desktop packaging and deep strict Mac signature verification passed. Actual phone/desktop private-canvas entry renders were inspected.

The iPhone saver now exports already-populated bytes through the native document picker, with one owned staging directory per request. Four native tests cover successful byte staging/cleanup, cancellation and duplicate-name isolation, failure cleanup and input limits. The picker callbacks are implemented; physical Files-provider save/cancel/overwrite behavior is still unchecked above.
