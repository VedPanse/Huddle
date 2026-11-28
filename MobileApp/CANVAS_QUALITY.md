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
