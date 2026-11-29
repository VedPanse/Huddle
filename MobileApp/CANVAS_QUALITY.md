# Canvas validation

The final pre-cleanup canvas gate run passed in 57 seconds (`/tmp/huddle-canvas-gates-4.log`).

- Spotless 8.10.0 / ktlint 1.8.0: zero configured violations, with no new rule suppression.
- JVM: 241 tests; Android host: 213 executions including 76 previews. No failures, errors or skips. These suites overlap and are not distinct-test totals.
- Android debug APK, shared JS/Wasm compilation and desktop application packaging passed.
- Real preview PNGs for phone, desktop, contextual object editing and the game table were inspected.
- Headless journeys cover nearby selection → canvas → drawing/color/width → undo → confirmed clear → leave, text editing, read-only archives, compact widget actions, real PNG export and explicit game joining.
- Reducer/protocol tests cover admission, canonical ordering, stale edits, safe per-person undo, reservations, snapshot recovery, private clues, turn-tagged game deltas, completed-round galleries, media bounds and SHA-256 verification.
- Media tests cover photos for existing/late participants, upload ordering, interrupted transfer retry, viewport cache paging and complete exports beyond the display cache.
- Real SQLite tests cover migration/reopen durability, previews, assets, private drafts, accepted archives, forks and replay.

The debug APK before starter cleanup is 39,278,327 bytes. No physical Android↔Mac radio check, range/latency benchmark, iOS build, or app-store submission was performed. Unsupported nearby/media targets remain explicit. The hardware acceptance checklist is in CANVAS.md.

## Final cleanup verification

`/tmp/huddle-cleanup-gates-3.log` passes in 17 seconds: zero configured lint violations; 201 JVM tests and 133 Android host executions including 26 Huddle previews, with zero failures/errors/skips. Test counts fell because retired starter features and unrelated component-gallery previews were removed; all Huddle/canvas/nearby/core coverage remains. Added real app bootstrap/DI and native reconnect-action regressions pass.

Android assembly, shared and app JS/Wasm compilation, actual shared iOS source metadata compilation and desktop packaging pass. No full iOS build or physical-radio session was performed. Room v4 schema export is unchanged; raw legacy tables retain data without obsolete feature APIs. Missing migrations now fail safely.

## iPhone adapter validation

The iPhone extension passed a signed physical-device Xcode build with the native Nearby SDK linked at the same revision as Mac. Shared quality gates passed in 57 seconds: zero configured Spotless/ktlint violations, 215 JVM tests, 147 Android host executions including 26 previews, Android assembly, JS/Wasm compilation, actual iOS metadata compilation and desktop packaging. Fourteen new transport tests verify native bounds, ordering, immutable buffers, overflow, deadlines, teardown and non-canceling error recovery. Fresh phone/desktop canvas PNGs were inspected. Mac package deep signature verification passes.

This supersedes the earlier statement that no full iOS build was performed. Compilation and protocol doubles do not prove physical iPhone↔Mac BLE discovery, drawing, range or latency. The hardware checklist remains open in [IOS_NEARBY.md](IOS_NEARBY.md). No iOS media import/export capability is claimed.

The user subsequently confirmed physical profile discovery, admission and iPhone-to-Mac drawing delivery. Initial latency was poor (about 12 seconds to replay a 3-second curve). The bounded-preview/backpressure/plain-label correction passed fresh gates in 53 seconds: 221 JVM tests and 153 Android host executions, zero failures/errors/skips, Spotless/ktlint, Android assembly, JS/Wasm and iOS metadata compilation, Mac packaging and package signature. Phone profile/room PNGs show unbracketed button labels. The corrected signed iPhone build was installed/launched and Mac reopened.

In the requested offline-phone retest, the user reported that Mac was nearly in sync, under one second behind. New phone strokes and presence were observed in the Mac canvas. Radio settings were not independently inspected, and this was not an instrumented benchmark. Full recovery/range/sustained-session checks remain open.

The final debug APK is 24,594,119 bytes, 37% smaller than before cleanup. Actual phone/desktop previews were inspected again. The packaged Mac app passes deep strict signature verification.
