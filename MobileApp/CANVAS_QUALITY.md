# Canvas validation

**Current HDL6 status:** implementation/integration and validation are in progress. The new restart, lineage and majority-recovery source has not completed final gates or manual review. Historical counts and clean analyzer results below apply only to their recorded snapshots.

> Historical quality result (November 29, 2026, undo-correction snapshot): strict formatting, detekt and Qodana pass with zero findings; 316 JVM and 227 Android host executions (including 50 previews) pass, alongside Android assembly, shared iOS source compilation and desktop packaging. The post-gate manual review and undo correction are complete with no remaining actionable findings. See [that snapshot's review](HUDDLE_CODE_REVIEW.md). Dated entries below preserve earlier evidence and limitations.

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


## Black canvas and frosted Freeform workspace

The final approved reference uses a collapsible desktop huddles sidebar, compact top controls and a small bottom drawing capsule. The board, thumbnails and PNG export share a pure black background; the grid is removed. Controls use cached 20 dp backdrop blur, a neutral tint and a faint uniform border. Refraction, dispersion, lens edges, sheen and glossy shadows are disabled. Composables retain immutable inputs and typed events. Leaving Select clears its selection and releases reservations so later ink-color changes cannot recolor the old object.

`/tmp/huddle-frost-final.log` passes in 36 seconds: zero configured Spotless/ktlint violations; 230 JVM tests and 158 Android host executions including 30 previews, with zero failures, errors or skips. Android debug assembly, shared JS/Wasm compilation, actual iOS source metadata compilation and desktop packaging pass. The debug APK is 25,345,921 bytes.

Real PNGs for desktop, phone, tablet, short-window/large-text, read-only, contextual selection, empty desktop and game states were inspected. Native Skia captures in `shared/build/reports/canvas-ui/` supplement Android screenshots. A native game capture asserts visible accepted ink; another native rendering test verifies the material samples a changing backdrop. UI regressions cover insertion/settings reachability, sidebar hide/show and real history navigation. All stored models, schema migrations and native consent/transport boundaries remain intact.

Robolectric lacks the native RuntimeShader-effect binding, so Android screenshots use the app's genuine API-32 blur/tint path. Native Skia exercises production frosted rendering without an inspection-mode material bypass. These checks establish rendering and interaction behavior; physical radios and device performance retain the hardware acceptance limits in CANVAS.md.


## Contest platform parity

The original canvas/game/replay/template work remains implemented. The current audit and remaining work are in `../CONTEST_ACCEPTANCE.md`. New iOS/browser image preparation normalizes orientation, bounds decoding/output, flattens alpha and removes private metadata; image/profile preparation is suspendable for browser-native decoding. Browser local-file reads handle error/abort/cancellation, PNG output checks encoded size before copying bytes, and download handoff URLs have an eight-item/32 MiB retention cap.

The iPhone saver exports a complete unique staging file through UIKit rather than the library's empty-placeholder flow. It retains its local delegate through cancellation/dismissal and removes only its own staging directory; picked destination URLs never enter app-side deletion logic. Physical picker/provider behavior remains an acceptance task.

`/tmp/huddle-contest-gates.log` passes in 1m24s: zero configured Spotless/ktlint violations, 231 JVM tests, 160 Android host executions including 32 previews, 133 JS browser tests, 133 Wasm browser tests, and nine selected iOS simulator tests; no failures, errors or skips. Browser tests use real Chromium APIs and the public Compose runtime bootstrap with a software renderer. Native tests cover all eight EXIF orientations, metadata/alpha/bounds and export staging/cleanup/isolation. Android assembly, shared JS/Wasm/iOS metadata compilation and desktop packaging pass; the Mac deep strict signature check passes. Actual phone/desktop local-canvas-entry PNGs were inspected.

These tests do not establish physical Bluetooth interoperability, filesystem-provider UI behavior, browser OPFS persistence/offline reload or Windows/Linux runtime acceptance. Those remain explicitly unchecked in the current platform matrix.

## Behavior-preserving conventions pass

The five blanket ktlint opt-outs are removed. `.editorconfig` explicitly enables naming, wildcard-import, parameter-comment and 140-character line rules with `ktlint_official`; only annotated Compose function naming is exempted. Root/convention-plugin build sources are included in Spotless. A fresh-JVM negative probe rejected invalid naming and oversized code lines, confirming effective enforcement after the pinned engine's EditorConfig cache was refreshed.

Peer framing, invitation expiry, accepted-history buffering and client admission state have focused internal owners. The canvas bridge keeps its mutex/admitted-endpoint authority while game projections, bounded media requests and transient previews have separate owners. Editor gestures, object commands, pure reconciliation and geometry are separate from runtime IO; checkpoint coalescing/replay is separate from effect routing. Mac process lifetime, write watchdog and wire codec are separate. UI controls, glyphs, panel content, typed events and previews are organized by concern. The Swift host calls the idiomatically named shared factory; its entry-point file and application identifiers remain stable.

The final source scan covers 277 authored Kotlin/Gradle files: no physical lines over 140 characters, wildcard imports or source-level ktlint suppressions. SQL/image fixtures retain their original content. Source sharing was regenerated using the unchanged counting method; formatting changes line counts without adding product capability.

`/tmp/huddle-conventions-gates-final-2.log` passed in one minute: strict Spotless/ktlint, 231 JVM tests, 160 Android host executions including 32 previews, 133 JS browser tests and 133 Wasm browser tests; zero failures/errors/skips. Android assembly, JS/Wasm and actual iOS source metadata compilation, and desktop packaging passed. The Mac package passes deep strict signature verification; the updated Swift wrapper also parses. All 32 current preview PNGs match their earlier captures byte for byte, including previews moved to another file; phone/desktop canvas renders were inspected. Room schema output is unchanged.

The conventions checklist is complete; physical radio/provider acceptance remains in `../CONTEST_ACCEPTANCE.md`. These checks establish the refactor's tested behavior and appearance, not a numerical code-quality or contest score.

## File-action lifecycle and remaining contest work

`/tmp/huddle-contest-remaining-gates-fixed.log` passes in 22 seconds: strict Spotless/ktlint, 247 JVM tests, 175 Android host executions including 36 previews, and 144 tests on each browser backend, with zero failures/errors/skips. Android assembly, shared JS/Wasm compilation, actual iOS source metadata compilation and desktop packaging pass. The packaged Mac app passes deep strict signature verification. Real phone and desktop file-action PNGs were inspected.

The new tests cover owner-context confinement, single-action admission, delayed picker/results, context invalidation, safe cancellation/retry, ambiguous external handoff, real private-canvas effects and UI event IDs. Native picker cancellation waits for its actual completion before admitting another picker. Private local canvas readiness now enables its existing media controls without admitting a native peer. Root Spotless targets authored source trees directly so concurrent generated-resource changes cannot race its directory traversal; lint rules are unchanged.

The initial signed physical-iPhone build in `/tmp/huddle-contest-ios-file-actions-build.log` was installed with the existing bundle identifier. The subsequent physical picker/provider results are recorded below; compilation alone was not used as acceptance.

## Final offline, media and fresh-source acceptance

`/tmp/huddle-contest-remaining-final-gates.log` passes in 28 seconds with zero configured lint violations, 248 JVM tests and 140 normal Android host tests, with no failures/errors/skips. The earlier separate recording run produced 36 local preview PNGs; its combined host execution count is not added to the normal suite. Both browser suites pass 144 tests. The added held-mouse regression exercises several moves over a photo, live preview/presence before release and exactly one complete canonical stroke; production gesture code is unchanged.

Six selected `IosCanvasExportDestinationTest` cases pass in `/tmp/huddle-contest-ios-save-guard-tests.log`. The saver rejects source/staging/invalid URLs and distinguishes explicit cancellation. Physical testing exposed a diagnostic `NSLog` vararg crash; its device crash report identified the exact formatting call. Replacing it with the existing logger passed strict lint/iOS metadata (`/tmp/huddle-contest-ios-save-logging-fixed.log`), a new signed build (`/tmp/huddle-contest-ios-save-final-build.log`) and a physical first-save/Files Replace test. Saved profiles and the accepted photo/ink archive survived the update and relaunch. The earlier report of success without a picker was not reproduced in subsequent portrait, landscape and fresh-launch tests; its cause is not asserted.

Physical media observations include public profile import/exchange, a deliberate file-card save with native cancel/retry/overwrite, a photo imported on iPhone and annotated visibly on Mac, PNG export to On My iPhone, and read-only archive reopening on both devices. Mac's saved 151-byte test file matches the original bytes and SHA-256. These runs did not independently inspect radio settings or establish measured latency/range/three-device behavior. Full observations and limits are in [IOS_NEARBY.md](IOS_NEARBY.md).

Ten Node cache tests pass. Four isolated Chromium runs finish with exit 0 and `passed: true`: actual JS/Wasm application offline/storage/media tests and separate actual-distribution worker-update tests. The application tests stop HTTP completely, reopen real Room v4 work through the service worker, check profile/document/photo hashes and export byte-identical 81,896-byte PNGs. They also repair deliberate cache eviction. Separate worker tests verify waiting updates, activation and scope-limited stale-shell retirement. Reproduction commands and test boundaries are in [BROWSER_OFFLINE.md](BROWSER_OFFLINE.md); local reports are under `webApp/build/reports/offline-smoke/`.

Actual JS offline, Wasm history/offline, and Wasm post-export viewport PNGs were inspected. The latter sometimes omits static layers in headless capture, while offline reopening and the explicit PNG export are correct. Main-canvas semantic nodes were also absent after profile-dialog dismissal in these runs. Browser screen-reader/keyboard and interactive Wasm visual acceptance remain open; functional report success is not complete UI-parity evidence.

A separate local source snapshot was committed and freshly cloned under a temporary directory without existing build outputs/project caches. Only `sdk.dir` was supplied locally. `/tmp/huddle-contest-fresh-checkout.log` passes in 2m39s: strict lint, Android assembly, both production browser distributions, iOS source metadata and Mac packaging. Global dependency caches were available; this was not a cold-cache benchmark. The fresh Mac package passes deep strict signature verification, launches, preserves the profile and reopens the accepted archive. The later iOS-only destination/logging correction was validated separately as described above. No Windows/Linux host runtime or physical Android/three-device acceptance is implied.

## Convention cleanup and regression evidence

The November 28, 2026 research-backed pass is recorded in `../PROGRESS_FEATURES.md` under
“Research-backed conventions pass”; sources and the review checklist are in `CODING_CONVENTIONS.md`.
Strict lint, 274 JVM tests, 156 normal Android host tests, Android assembly, JS/Wasm compilation and
Mac packaging pass (`/tmp/huddle-conventions-gates-final.log`). A separate run passes 160 tests per
browser backend and records 46 previews (`/tmp/huddle-conventions-previews-browser.log`). Actual
phone/desktop canvas and group renders were inspected; existing canvas PNGs retain their baseline hashes.

The behavior-preserving extraction keeps legacy stroke queue ownership separate from navigation and
rich-canvas effects. Stale tests were aligned with the existing group-start, reset and game-error
contracts, with stronger no-invitation-before-Start/reset/state-preservation assertions. No production
admission, protocol, schema or game behavior was changed. Existing deprecation warnings and separate
physical/native/browser whole-application acceptance limits remain. These results do not assign or
guarantee a contest score.


## Web platform retirement — November 28, 2026

The entrant explicitly removed web from product scope. Dated JS/Wasm/browser evidence above describes the retired implementation. Current validation targets Android, iOS source compilation and JVM desktop; browser acceptance is cancelled. Native-only build and group-history checks are in progress.

## Native-only and exact-group integration

`/tmp/huddle-native-only-verified.log` passes strict Spotless/ktlint, 288 JVM tests and 165 normal Android host executions, with zero test failures/errors/skips. Android assembly, narrow iOS device/simulator Kotlin source compilation and Mac packaging pass. Separate preview recording completed and actual phone/desktop Huddles together PNGs were inspected. New tests exercise exact stable-ID membership and paging through actual bundled SQLite, deferred invitations, atomic invitation failure/cancellation, consent-gated seeded snapshots, game/media restoration and preservation of the original archive. No new hardware or picker observations are claimed.

The separate detekt scan reports 1,529 findings and remains a failed analysis gate; passing formatting/tests do not imply a clean detekt result. No baseline or rule weakening was applied. Qodana separately completed with 1,021 findings (`/tmp/huddle-native-only-qodana.log`) and remains a failed analysis gate. Its local report is under ignored `build/reports/qodana/`; no cloud upload, baseline or automatic fixes were used.


## Completed analyzer triage and manual follow-up — November 29, 2026

The final undo correction passes `/tmp/huddle-undo-quality-gates.log`: strict Spotless, 316 JVM tests,
227 Android host executions including 50 previews, Android assembly, current iOS source compilation
and desktop packaging. No failures/errors/skips. Detekt and Qodana both exit 0 with zero findings;
the completed Qodana report is `/tmp/huddle-undo-quality-qodana.log`. Source hashes match all 355
maintained Kotlin/KTS inputs. No baseline or finding-threshold relaxation was introduced.

Independent post-gate review found the preexisting same-object undo-chain defect and the correction
then received fresh source/test reviews after the repeated gates. No actionable findings remain in
scope. Details, intentional tooling exceptions and hardware limits are in `HUDDLE_CODE_REVIEW.md`.


## Selected feature integration — November 29, 2026

The five selected extensions now pass `/tmp/huddle-selected-final-gates.log`: strict Spotless/ktlint,
520 JVM executions and 377 Android host executions including 62 recorded previews, with zero failures,
errors or skips. Android debug assembly, shared iOS Arm64 source compilation and Mac packaging pass.
The package passes deep strict signature verification; the pinned embedded helper's dry run confirms
SDK linkage and starts no radios. Twelve new actual phone/desktop renders were inspected. No new
physical-device session, picker/provider observation or GUI launch is claimed for these extensions.

`/tmp/huddle-selected-final-detekt.log` and the final Qodana scan
`/tmp/huddle-selected-final-qodana.log` both exit 0 with zero findings. All 458 maintained Kotlin/KTS
files match the frozen analysis snapshot. No baseline, new blanket exception or finding-threshold relaxation
was introduced. Reports and source-hash metadata remain local under ignored build output.

Manual review corrections cover exact durable native handoff sealing, retryable private captures before
navigation/close, domain enforcement of the existing 256-asset budget, completed optimistic photo export
with safe overflow/recovery, delayed game version checks and deferred file delivery after a lost receipt.
Independent focused follow-up reviews found no further actionable issues. The detailed report is
[HUDDLE_CODE_REVIEW.md](HUDDLE_CODE_REVIEW.md). Shared Room version 5 migration preserves all old tables
and records; physical acceptance of the new flows remains in `../CONTEST_ACCEPTANCE.md`.


## HDL6 recovery, restart downloads and descendant review — November 29, 2026

The current source integrates Room version 6, restart-persistent explicit-download consent/chunks,
accepted room ancestry and durable majority recovery state. Offline merges gain an explicit target
receipt and authenticated descendant review. Existing private drafts, archives, source bases and
compatibility tables survive migration 5→6. Historical passing counts and zero-finding reports above
apply to their dated snapshots only.

`/tmp/huddle-recovery-native-complete.log` passes strict Spotless/ktlint, 638 JVM tests, 356 regular
Android host tests, Android assembly, shared iOS Arm64 compilation and Mac packaging, with no failures,
errors or skips. Separate recording covered all 64 current shared previews; the new actual phone and
desktop recovery renders were inspected. Preview counts are not added to the regular test count.
Deep strict Mac signature verification and the pinned helper's radio-free dry run pass.
The pre-review detekt and Qodana scans both exit 0 with zero findings; all 557 maintained Kotlin/KTS
files matched that snapshot. Post-gate manual review found an unproven reused endpoint entering
recovered membership and a generic error path clearing unrelated completed intentions. Their
corrections, fresh regression gates and final follow-up review are in progress; the passing results
above do not validate those subsequent source changes.

The integrated packaged Mac app preserved its existing profile and reopened an accepted archive read-only.
The initial signed HDL6 iPhone build was installed in place by CLI; the review correction build is pending.
Remaining validation uses background commands after screen access was stopped at the entrant's
request. No new three-device, independently verified radio, range, latency or picker result is claimed.
The F9–F15 procedures in `../CONTEST_ACCEPTANCE.md` remain Not run.

## Functional completion and deferred quality maintenance — November 30, 2026

The three HDL6 extensions and their admission/pending-intent corrections are implemented. The final
functional checkpoint is `/tmp/huddle-recovery-reviewed-native.log`: 650 JVM tests and 426 Android
host executions including 64 previews, zero failures/errors/skips, Android assembly, shared iOS
compilation and Mac packaging. The renders remain byte-identical to their inspected versions.
Equivalent expression/layout cleanup after that checkpoint compiles in the signed iPhone build;
it is not claimed to have a fresh full analyzer/regression pass.

`/tmp/huddle-recovery-iphone-build.log` and `/tmp/huddle-recovery-iphone-install.log` record a successful
signed build and in-place physical-iPhone installation. No app launch, phone screen viewing or new
device-pair acceptance occurred. The earlier Mac existing-data/profile/archive observation remains
separate from the unrun F9–F15 radio/restart/provider procedures.

**Quality maintenance is deferred until all feature coding is complete**, as requested by the entrant.
No formatter, lint, Qodana or manual-review loop remains running. The last completed Qodana scan had
one IncorrectFormatting diagnostic before later equivalent expression cleanup; there is no clean
final Qodana claim. Earlier zero-finding scans retain only their dated scope. The remaining final
quality pass is listed in `../CONTEST_ACCEPTANCE.md`; its ordering is recorded in `../AGENTS.md`.
