# Huddle code review

## HDL6 recovery review — November 29–30, 2026

The three extensions add durable majority crash recovery, restart-persistent explicit downloads and
authenticated descendant-room merge review. Post-gate review found the two issues below; their fixes
and regressions pass the recorded native checkpoint. **Further quality maintenance and final
follow-up review are deferred until all remaining feature coding is complete**, per the entrant's
November 30 instruction. Earlier clean reports apply to their recorded snapshots.

| Gate | Latest result |
| --- | --- |
| Spotless / ktlint | Passed strict existing rules. |
| JVM tests | 650 executions; zero failures, errors or skips. |
| Android host tests | 426 executions including 64 previews; zero failures, errors or skips. |
| Native builds | Android assembly, shared iOS Arm64 compilation and Mac packaging passed. |
| Mac package | Deep strict signature verification passed. The unchanged pinned helper's dry run starts no radios. |
| Maintained-source detekt | Exit 0; zero findings in light analysis. |
| Qodana | Deferred. The last completed scan reported one formatting diagnostic before subsequent expression cleanup. No clean final result is claimed. |
| Render comparison | All 64 current previews recorded. PNGs remain byte-identical to their previously inspected versions. |
| Physical iPhone | Replacement signed HDL6 build containing review fixes built and installed in place by CLI. The app was not launched or viewed; no UI acceptance is claimed. |

Logs are `/tmp/huddle-recovery-reviewed-native.log`, `/tmp/huddle-recovery-reviewed-detekt.log` and
`/tmp/huddle-recovery-reviewed-qodana.log`. Reports, source hashes and previews remain local ignored
artifacts. Common tests overlap across targets; execution counts are not a distinct-specification total.

### Corrected findings

- **P1: recovered admission.** `NearbyCrashRecoveryPublication` previously classified an endpoint as
  active using a retained binding and its public connected profile. It now requires the current
  private proof-bound connection. An unproven restarted endpoint remains dormant. The new regression
  reuses the old host's profile/endpoint, proves no canvas delivery before or after a surviving-majority
  edit, then verifies fresh explicit invitation/acceptance.
- **P2: pending local work.** Generic errors previously cleared every optimistic edit. They now report
  advisory status without discarding completed work. Only pure host-validation failures produce
  definitive, operation-correlated rejection. A fresh local emission token protects unrelated and
  newer same-object edits, including identical updates/deletions; duplicate replies cannot roll back
  later input. Correlation is bounded and reset on authority/document changes. Private views ignore
  live-room rejection rollback, and recovery pauses input before capturing the just-completed stroke.
  Eleven regressions cover controller identity, native feedback/budgets, ambiguous durable outcomes
  and actual runtime/Room preservation.

The earlier focused download review found no actionable issues in transactional chunks, hashes,
consent, fresh admission/ancestry binding, readiness-triggered resume or migration/reopening. Final
follow-up review of the corrected admission and intent paths is deferred until feature coding is complete.
Root also inspected Room registration/migration, DI, archive participant retention, commit ownership,
lineage framing/budgets and error classification. Two declaration-local SQLite JSON1 inspection
exceptions match the existing bundled-SQLite limitation and have actual Room test coverage; no global
inspection disable, baseline or raised threshold was introduced.

An integrated packaged Mac build preserved its saved profile and reopened an existing accepted
archive read-only. Live screen access was then stopped at the entrant's request; remaining work uses
background commands. No new phone UI, native picker, independently verified radio, latency or positive
three-device takeover result is claimed. Majority recovery requires two of three voters; one of two
stays frozen. Full process restart needs fresh admission, downloads never reopen a save picker
automatically, and descendant merges retain the original private copy/base and Clear boundaries.
Physical F9–F15 acceptance remains in `../CONTEST_ACCEPTANCE.md`.

## Selected feature review — November 29, 2026

The new photo settings, resumable explicit files, Connect Four, graceful host handoff and offline-copy
merge review pass the native gates and final Qodana scan. **No outstanding actionable findings
remain in the reviewed scope.** This section supersedes the earlier checkpoint counts below for these
new features; physical-device acceptance remains separate.

| Gate | Current result |
| --- | --- |
| Spotless / ktlint | Passed the existing strict rules. |
| Maintained-source detekt | Exit 0; zero findings in light analysis. |
| Qodana Community for Android | Exit 0; zero findings, no baseline or threshold relaxation. All 458 maintained Kotlin/KTS files match the snapshot. |
| JVM tests | 520 executions; zero failures, errors or skips. |
| Android host tests | 377 executions including 62 previews; zero failures, errors or skips. |
| Android / iOS / Mac | Android debug assembly, shared iOS Arm64 source compilation and Mac distributable passed. |
| Mac package | Deep strict signature verification and embedded-helper dry run passed; dry run starts no radios. |
| Visual checks | Twelve new actual phone/desktop PNGs inspected for photo settings, Connect Four, byte progress, merge review and handoff. |

Automated tests include actual Room version-5 migration/reopening and branch lineage, canonical
acknowledgement and atomic merge rejection, three-peer handoff consent/recovery/security, turn/version
races, bounded transfer cancellation/resume and shared rendering/export. Common cases overlap across
targets; execution counts are not a distinct-specification total. Logs are
`/tmp/huddle-selected-final-gates.log`, `/tmp/huddle-selected-final-detekt.log` and
`/tmp/huddle-selected-final-qodana.log`. Local reports and previews remain ignored artifacts.

### Corrections made during manual review

- **P1: handoff durability.** Final readiness/commit now force an exact native accepted checkpoint,
  verify its durable document and metadata, and revalidate the current native content after IO.
  A lagging editor observer or an open private view cannot supply the handoff archive. Metadata,
  encoding, queue/storage and readback failures block the transition and remain retryable; older
  normal observations cannot overwrite the sealed revision. Nine focused regressions cover these paths.
- **P1: private-draft flush.** A failed autosave preparation previously allowed return/review to use an
  older durable draft. Navigation now retries the latest editable private authority and requires
  successful capture/flush. Close attempts the same capture and drains/retries a bounded-queue failure.
  Read-only archives stay unchanged. Four real-Room regressions use an injected clock to reproduce a
  metadata failure, recovery, final close and a 256-asset save/reopen without reflection.
- **P2: accepted export snapshot.** Export now freezes completed optimistic settings and the clicked
  camera/selection, while cancelling unfinished photo previews. A concurrent accepted addition or
  deletion can temporarily push optimistic content beyond object/asset budgets; export and private
  save now report a preparation error without throwing or discarding those pending edits. Thirteen
  snapshot regressions cover completed settings, replay/game scopes, overflow and host-rejection recovery.
- **Resource and authority boundaries.** Domain documents enforce the existing 256-distinct-photo/file
  limit, reused bytes consume one slot, restored hosts reject overflow atomically, and merge review
  exposes a resolvable resource conflict. Delayed Connect Four callbacks carry their rendered version;
  lost uploader receipts cannot strand deferred downloads; tombstone restoration preserves content kind;
  cancelled review scenes cannot release another scene's input pause.

Independent follow-up reviews found no further actionable issues in handoff/ACK, private checkpoints,
asset limits or guarded snapshots. The final analyzer is also clean. No rule threshold,
baseline, dependency version or persistent identity was weakened.

These are source, automated-protocol, persistence and headless-UI results. No new physical iPhone or
Android session, file-provider interaction, radio-setting inspection, range or latency measurement was
performed for these extensions. Graceful handoff requires foreground apps and durable successor media;
file resume is in-process; old branches merge only into their original continuing activity/host.
The new physical checks remain in `../CONTEST_ACCEPTANCE.md` and `../CONTEST_TODO.md`.

## Completed quality audit — November 29, 2026

**Final result: no outstanding actionable findings in the reviewed scope.** Automated gates passed,
then independent manual source/diff review found one P2 conditional-undo defect. The correction passed
all gates again and received two independent targeted follow-up reviews with no remaining findings.
This is a code-review conclusion, not a numerical contest grade or a guarantee of full marks.

### Correction found by manual review

Add → Update → Undo restored the original object but advanced its version without reconnecting the
same person's earlier history entry. A second Undo was incorrectly rejected despite no peer edit.
`CanvasUndoHistory` now records private restore-version links and rebases only exact matches in the
same actor's remaining source stack after a successful commit. Reverse links retain actual pre-restore
versions. Other actors' revisions, including identical-content edits, remain protected. Schema, wire
DTOs, public APIs, history limits, leases, canonical order and geometry precision are unchanged.

Four regressions in `shared/src/commonTest/kotlin/com/kotlinfoundation/koko/canvas/CanvasHostTest.kt`
cover repeated undo/redo with tombstones, independent-object interleaving and both foreign-edit
boundaries. Two chain regressions fail against the old production classes; all 11 focused host tests
pass with the correction. Earlier triage also corrected host retention of oversized legacy ink previews
using the existing 16-point/2-KiB codec, without sampling canonical saved geometry.

### Final evidence

| Gate | Result |
| --- | --- |
| Spotless / ktlint | Passed with strict naming, explicit imports and the existing 140-column policy. |
| Maintained-source detekt | Exit 0; zero SARIF findings. Light analysis, not a type-resolution claim. |
| Qodana Community for Android | Exit 0; zero findings; recommended profile plus IncorrectFormatting; no baseline. |
| JVM tests | 316 executions; zero failures, errors or skips. |
| Android host tests | 227 executions including 50 previews; zero failures, errors or skips. |
| Android debug assembly | Passed. |
| Current shared iOS source compilation | Passed. No routine iOS tests or reinstall was added by this quality pass. |
| Desktop distributable | Passed. |
| Visual checks | Actual phone/desktop canvas, waiting room and history PNGs inspected. |

Final logs are `/tmp/huddle-undo-quality-gates.log`, `/tmp/huddle-undo-quality-detekt.log` and
`/tmp/huddle-undo-quality-qodana.log`. The Qodana report completed at 12:44 UTC on November 29.
Local SARIF/HTML reports and `quality-final-checks.json` are under ignored `MobileApp/build/reports/`.
All 355 maintained Kotlin/KTS files match the analyzed snapshot's source-hash manifest. Common tests
execute on multiple targets; these counts are not a unique-test total, and the 50 previews are already
included in the Android host count.

### Manual scope and limits

Review covered waiting room admission, opening and reconnection, selected-group history and SQLite
predicates, repositories and queues, Room v4/migrations/legacy tables, actor/generation/version rules,
game privacy/recovery, media/export budgets, UI/editor/lifecycle/file-context handling, gesture/focus
regressions, Android/JVM/iOS adapters and both Swift bridges, delivery backpressure, unsupported native
adapters and GATT groundwork, tests, DI/startup and the quality workflow. The undo correction and tests
received fresh independent review after their final gates passed.

App dependency/compiler versions remain pinned. No baseline, global inspection disable or raised
finding threshold was added. The documented local exceptions cover reflective previews/Swift entry
points, generated Room and SQLite JSON1 handling, existing buffer-identity/public API/IO contracts and
exact version pins. These are reviewed framework or compatibility boundaries, not 735 application bugs.
See [the current conventions and workflow](CODING_CONVENTIONS.md) for details and primary sources.

The main chat's waiting room and presentation changes are separately recorded in the progress log;
they are not described as behavior-preserving formatting. The quality refactors preserve that current
product flow while correcting the documented preview/history invariants. Physical Android, three-device
recovery, independently verified radio settings, range and measured latency remain separate acceptance
work in `../CONTEST_TODO.md` and `IOS_NEARBY.md`. Remote CI was not triggered, and no publication or
cross-chat message was sent by this quality chat.

Docker and task-owned sleep-prevention processes were stopped after analysis. Qodana required an
8-GiB Docker limit. Restoring the original 4-GiB limit was blocked by macOS settings-file access and the
locked desktop; the limit remains 8 GiB. Docker is stopped, so that VM is not left consuming memory.

---

# Historical prototype audit — November 28, 2026

> **Historical scope:** This report records an earlier prototype audit and its fixes. It is not the current convention configuration, source-size report, platform acceptance status or a fresh validation of the working tree. See [CODING_CONVENTIONS.md](CODING_CONVENTIONS.md), [CANVAS_QUALITY.md](CANVAS_QUALITY.md), [IOS_NEARBY.md](IOS_NEARBY.md) and [the progress log](../PROGRESS_FEATURES.md) for current policy and later evidence. The 8/10 below is a historical subjective assessment, not a contest grade.

Review date: 2026-11-28. Scope: Huddle's common drawing/nearby/profile models, transport messages, repository, ViewModel, screen state/lifecycle, Android adapter, macOS process bridge, native BLE helper, DI, and focused tests. The merged source now also includes six saved Orbital colors, lifecycle-aware orb motion, and local accepted-activity history. Their focused source, migration, motion, and UI tests pass; this does not establish physical radio behavior.

**Assessment: good prototype architecture, with real recovery/backpressure issues found and corrected during review. It is not yet a verified physical Mac-to-Android product.** My human assessment is **8/10 for code quality**. That is a review judgment, not a Kotlin-tool score, an official contest grade, or a probability of acceptance. The audit corrections pass the final merged gates recorded below. The numerical assessment remains subjective and limited to this prototype and review scope.

## What the tools establish

The repository uses Spotless 8.10.0 with ktlint 1.8.0. They report pass/fail for configured formatting and convention rules, not an overall numerical quality score. At the time of this historical audit, the build configuration did not add Detekt or Qodana. Both are now separate quality gates documented in `CODING_CONVENTIONS.md`.

At this earlier audit, the repository overrode several lint rules. Those blanket opt-outs have since been removed: the current `.editorconfig` enables naming, explicit imports, parameter-comment and 140-character line checks. Only annotated Compose naming is exempted. The runs below describe their historical configuration; use a fresh `spotlessCheck` for the current checkout.

Earlier animation/color/history source-quality evidence:

| Evidence | Result |
| --- | --- |
| `/tmp/huddle-orbital-history-final.log` | `BUILD SUCCESSFUL in 35s`; configuration cache stored. |
| Spotless 8.10.0 / ktlint 1.8.0 | Passed configured rules with no reported issues. |
| JVM XML test reports | 162 executions, zero failures/errors/skips. |
| Android host HTML/XML reports | 153 reported executions, zero failures/errors/skips: 152 application cases plus one framework storefront-generator marker. |
| Included preview recording | 69 `PreviewScreenshotTest` cases, included in the host total rather than added to it. |
| Android debug assembly | Passed/current task up to date after compilation. |
| Shared JS/Wasm compilation | Passed/current tasks up to date; these targets still have unsupported nearby adapters. |
| Desktop distributable | Passed/current task up to date; generated `desktopApp/build/compose/binaries/main/app/Huddle.app` contains its native helper. |
| Packaged helper | Deep code-sign verification and embedded-helper `--dry-run` passed; no radios started by the dry run. |
| Visual inspection | Six-color material sheet, phone/desktop history, read-only saved canvas, and Lava profile dialog inspected, alongside earlier documented nearby/activity views. |
| Updated app runtime | Packaged Mac app preserved the existing Ved profile across v2→v3, showed six palette choices, previewed Lava, restored Emerald on Cancel, and revealed genuine empty history. Android reinstall and known-activity launch returned success. |

Common tests run on multiple targets. These are execution counts, not distinct specifications; the 69 preview cases and framework marker are already included in the 153 reported host total. The final merged run covers the two real non-reading JVM watchdog tests, 200-gesture backpressure stress, parser-secret redaction, five motion tests, saved color, history save/paging/open/decline/leave/late-close behavior, and database migrations from versions 1/2 to 3. I inspected the final log and XML reports without running a competing Gradle invocation.

## Visible-fluid renderer follow-up

The developer's observation that the orb appeared stationary led to replacing the subtle overlay with full-opacity internal UV deformation, a 12-second period, soft moving illumination, and display-paced draw updates. The fixed mesh geometry/image/shader are cached; phase changes invalidate drawing rather than recomposing the surrounding screen. A visual review caught hard gel-field edges, which were replaced with fields that fade fully to transparent before final validation.

`/tmp/huddle-fluid-motion-final.log` passed in 40 seconds: zero configured Spotless/ktlint violations, 163 JVM tests, and 153 Android host executions including 69 previews, all with zero failures/errors/skips. Android assembly, shared JS/Wasm compilation, and desktop packaging passed; deep Mac bundle-signature verification passed separately. Six motion tests now cover visible one-second change at the actual hero size, lifecycle pause/resume, reduced motion, static avatars, deterministic phase, distinct palettes, and a 300-frame actual-renderer capture. The capture's sampled interior changed 81.49% above RGB-sum delta 15 after one second at 2× density.

The polished material sheet and frames at 0/1/3 seconds were inspected. The updated packaged Mac was reopened and its changing hero appearances observed with the full Nearby screen visible. Android was built but not reinstalled/launched in this follow-up. These results do not change the subjective 8/10 prototype assessment or establish physical nearby behavior.

## Findings and changes

### P1 — a blocked native command pipe could freeze repository operations

Original location: `shared/src/jvmMain/kotlin/com/kotlinfoundation/koko/data/source/nearby/MacNearbyTransport.kt:113`, direct blocking `Process.outputStream.write/flush` under the command mutex. The shared repository holds its operation mutex while sending. Its coroutine timeout cannot reliably interrupt a blocking process-pipe write. If the helper stops reading, including under bidirectional callback/pipe backpressure, drawing and visibility-stop operations could wait indefinitely.

**Correction implemented and validated:** `MacNearbyCommandWriter` now uses an independent daemon deadline scheduler. A stalled write/flush forcibly terminates the owned helper, resumes the caller with a fixed actionable failure, and releases the pipes. Caller cancellation also terminates an unfinished command's helper rather than leaving a partial JSON line in a live process. Closing the transport cancels writer waiters and shuts down its worker scope/watchdog. Existing two-argument transport construction remains valid; an optional `writeTimeoutMillis` parameter defaults to 5,000 ms.

Two JVM tests use a real non-reading JVM subprocess to saturate the OS pipe. One verifies forced termination at the short watchdog deadline; the other verifies cancellation without waiting for a 30-second deadline. The portable fixture uses the test JVM and its own compiled class, without a shell or Bluetooth. It does not invent production peers. Reference: `shared/src/jvmTest/kotlin/com/kotlinfoundation/koko/data/source/nearby/MacNearbyTransportTest.kt`.

### P2 — a bounded channel did not bound all completed gestures

Original location: `shared/src/commonMain/kotlin/com/kotlinfoundation/koko/presentation/screens/huddle/HuddleViewModel.kt:239`, one suspended coroutine per completed stroke plus an ever-growing `pendingPreviews` list. When sends lagged, the 64-slot channel alone did not cap the total retained gestures/coroutines.

**Correction implemented and validated:** the source has a finite `MAX_PENDING_STROKES = 32` admission policy before starting another gesture. The slow-consumer stress test attempts 200 gestures and checks the finite backlog and recovery behavior. This is a behavior/resource issue that ktlint cannot detect.

### P2 — native disconnect failure could skip local cleanup

Original location: `NearbyRoomRepository.safeSend`, formerly `data/repository/NearbyRoomRepository.kt:512`. Its error branch called native `disconnect` before removing local peer/admission state. If native cleanup threw, for example after Android permission loss, the local cleanup was skipped.

**Correction included in the passing merge:** `safeSend` uses `disconnectInvalidPeer`, whose native cleanup failure does not prevent `disconnected` from updating local state. The final regression suites pass. This was a conditional code-path defect, not a reproduced hardware failure.

### P2 — decoder exception messages can expose malformed input

Locations: `data/source/remote/drawing/DrawingProtocol.kt:10`, `data/source/nearby/NearbyProtocol.kt:31`, and `data/BackgroundExecutor.kt:15`. Before this review, the central JSON configuration left `exceptionsWithDebugInfo` at its pinned kotlinx.serialization 1.11.0 default of true. A decoding exception can contain JSON excerpts; the background executor logs exception messages and the repository can display them. Redacted DTO `toString()` functions do not protect this exception path. Malformed profile/frame data or resume-credential text could consequently appear in diagnostics/UI.

**Correction implemented and validated:** `DrawingProtocol` sets `exceptionsWithDebugInfo = false`. The malformed-frame test containing recognizable dummy secret data passes and checks that parser errors do not expose it. The official [kotlinx.serialization documentation](https://kotlinlang.org/api/kotlinx.serialization/kotlinx-serialization-json/kotlinx.serialization.json/-json-builder/exceptions-with-debug-info.html) describes this input-data behavior; the locally pinned jar also exposes the option and its true experimental default. This finding is separate from native IPC stderr, which is already discarded correctly.

## Architecture and starter-guideline alignment

| Area | Assessment |
| --- | --- |
| UI/logic separation | Good. Pure `HuddleScreen(uiState, onUiEvent)` renders state; its outer overload handles lifecycle/permissions. The ViewModel emits repository actions and owns drafts; transport and activity authority remain below Compose. |
| Domain | Good. Drawing/profile/history domain types have no Room, serialization, Ktor, or platform annotations. Numeric/identity/image bounds, append-only strokes, revision ordering, and clear generations have pure checks and meaningful tests. |
| DTO mapping | Good naming and explicit serial names; profiles/strokes map at boundaries. Nearby request/response DTOs are grouped in `data/source/nearby/NearbyMessages.kt`, unlike the HTTP guide's separate `remote/request` and `remote/response` folders. Document this native-transport exception or align placement later; it is not a runtime bug. |
| Repositories | Concrete repositories and `BackgroundExecutor` are used. History stores accepted boards and participant names locally, uses small paged summaries, excludes admission credentials/native endpoint identifiers, and has checkpoint/close and migration coverage. Try/catch blocks generally implement rollback, cleanup, or specific recovery, rather than redundantly rewrapping results. No unnecessary pass-through use cases were added. |
| Interfaces | `NearbyTransport` has real Android/macOS implementations plus an explicit unsupported adapter. `DrawingSession` has live nearby and retained LAN implementations. These are justified abstraction boundaries. |
| DI | Constructor injection and target-specific native bindings are clear. The own-profile repository is shared; activity/transport repositories are factories owned by the ViewModel and closed with it. This resource ownership justifies departing from the usual singleton-repository default. |
| Coroutines/lifecycle | Dispatchers are injected; owned `SupervisorJob` scopes are cancelled; screen work uses `viewModelScope`. Native tasks and framing are bounded. The watchdog intentionally uses its own platform scheduler so a blocked IO dispatcher cannot disable the deadline. |
| Consent | Public-profile connection approval is separate from activity acceptance. The host admits only the matching accepted invitation; stroke authors and host updates are checked. Resume credentials are separately bound to admitted identities. Tests exercise decline, unauthorized drawing, malformed peers, and resume/leave behavior. |
| Native IPC privacy | JVM stderr is drained into a fixed buffer without persistence; malformed native JSON becomes a fixed error. No peer/credential raw-frame retention was found in this process bridge. The common decoder-exception issue above has also been corrected and covered by the redaction test. |
| Capability honesty | No hidden shared-LAN fallback. Unsupported targets retain explicit adapters, and preview people are isolated fixtures. The BLE helper links an official pinned SDK rather than simulated peers. |

Some starter technical guides still show the old `composeApp/` tree. The current `AGENTS.md`/repository `shared/` layout and `root/Di.kt` conventions take precedence; the old sample paths are not evidence that current code is misplaced. No Firebase client SDK was added to common code. The web platform was subsequently removed at the entrant’s explicit request; earlier JS/Wasm build records below are historical.

## Remaining limits and next checks

`NearbyRoomRepository` is now roughly 700 lines, and the ViewModel is roughly 370. Their responsibilities are identifiable, but further feature growth should split cohesive activity-admission or profile/discovery logic before these become difficult to audit. File length alone is not a correctness failure; avoid a generic framework or pass-through use-case layer just to reduce it.

The current passing source checks do not prove physical Mac↔Android discovery, Google Play services interoperability, macOS TCC attribution, real radio loss/recovery, background behavior, range, or latency. The main and helper Bluetooth purpose strings and helper packaging are present; the real packaged permission flow remains unverified. Use `:desktopApp:runDistributable`/the generated `Huddle.app` for that test. Emulator virtual Bluetooth and legacy loopback sockets do not establish the physical Mac path.

The watchdog, finite-gesture, native-cleanup, and parser-redaction corrections are merged and their current scoped gates pass. Static screenshot capture uses inspection mode for both Huddle screen and component previews so perpetual motion does not prevent settling; separate production motion tests advance the Compose animation clock and verify foreground/background and reduced-motion behavior. This is not disabling animation in production to make screenshots pass.

The updated packaged Mac app was opened and the profile/palette/cancel/empty-history interactions above were observed. Android reinstall and known-activity launch succeeded. This runtime evidence does not establish Android rendered UI inspection, a physical Mac↔Android session, or the real Bluetooth permission prompt. Physical acceptance remains separate: no internet or shared Wi-Fi/hotspot, actual public profiles, explicit invitation decline/accept, live drawing, and real packaged macOS permission/loss/recovery checks. The four corrected findings do not justify a blanket claim that all future behavior is bug-free.
