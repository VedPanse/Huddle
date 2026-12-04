# Huddle

Huddle is an accountless, offline creative space built with Kotlin and Compose Multiplatform. Its main experience is Android, macOS and physical iPhone nearby discovery, explicit activity admission, living Orbital identities and a shared expansive canvas. Preserve the existing no-internet/no-common-Wi-Fi requirement. Unsupported native adapters, including the iOS simulator, must report that honestly; do not substitute LAN discovery. Physical iPhone/Mac observations and remaining acceptance checks are recorded in `MobileApp/IOS_NEARBY.md`.

Read `README.md`, `MobileApp/CANVAS.md`, `AiGuidelines/project/prd.md` and `PROGRESS_FEATURES.md` before changing product behavior. Earlier PRD sections record future ideas; current implemented behavior and limits are documented in CANVAS.md. The project originated in the KMP contest starter kit; preserve LICENSE and third-party font/artwork attributions.

## Layout

- `MobileApp/shared`: shared models, reducers, repositories, local Room storage, protocol DTOs, editor controller, UI and tests.
- `MobileApp/androidApp`, `desktopApp`, `iosApp`: Android, JVM desktop and iOS entry points/wrappers.
- `MobileApp/nearby-macos`: pinned Google Nearby Swift BLE process. This Google dependency is essential transport, not a retired cloud service.
- `MobileApp/iosApp/iosApp/IosNearbyDriver.swift`: in-process BLE-only iPhone SDK adapter at the same revision as macOS; shared Kotlin owns profile/admission/canvas rules. Preserve lazy Bluetooth consent and construction without radio startup.
- `MobileApp/designsystem`: the retained theme and two shared icons.
- `skills/` and `.agents/skills/`: project workflows. Use the relevant workflow, resolving obsolete starter examples against current Huddle code.

The current product targets Android, iOS and JVM desktop. The web app and JS/Wasm source targets were retired at the user's request; do not reintroduce browser runtime/build/test scaffolding as incidental work.

Cloud/authentication/AI generation/billing/ads/notifications and the separate Firebase website were removed. Do not reintroduce their startup, keys or dependencies as incidental scaffolding. The app's only compile-time product setting currently is `AppConfiguration.REPLAY_PROFILE_SETUP_ON_LAUNCH`, false. First use requires a local profile; subsequent launches open Nearby with that saved identity. Explicit profile editing remains available without erasing identity or work.

## Architecture and Kotlin conventions

Keep UI and logic separate. Screens accept immutable state and typed events; an entry overload may collect a ViewModel. `HuddleViewModel` owns lifecycle/navigation, delegates the retained drawing queue to `HuddleStrokeController`, and delegates rich editing effects to `HuddleCanvasRuntime`. `CanvasEditorController` maps gestures/tools into deterministic intents; it owns no transport, file picker or database. Composables render state and emit events.

Pure canvas/game models and reducers live in `domain/model/canvas` and `domain/canvas`. Data codecs and serialized wire DTOs live in data; DTO fields use `@SerialName`. Repositories map storage/wire values at their boundaries. Prefer concrete repositories; interfaces need multiple live implementations. Do not add pass-through use cases. Inject dispatchers and clocks where asynchronous behavior needs testing; preserve cancellation. Server/platform IO uses BackgroundExecutor. Avoid redundant catch/wrap layers.

Use Kotlin idioms, immutable `val` data, small cohesive functions, semantic names and KDoc for meaningful public boundaries. Use `androidx.compose.ui.tooling.preview.Preview`. Match the current Orbital palette and local resource strings. Enabled interactive desktop controls use the hand pointer; disabled controls use the normal pointer. Avoid routine connection badges.

## Nearby and canvas invariants

Public profile exchange does not admit a peer. Pending/declined invitations never grant document access. The host derives actor identity from an admitted endpoint, validates generations/versions/resource budgets and publishes canonical changes. Preserve consent, credential and reconnect boundaries.

The application protocol is HDL13; update participating apps together. Native byte dispatch is limited to one terminal-delivery frame at a time, with priority scheduling between 484-byte frame bodies (512 bytes with framing). Compression is lossless and bounded by the declared decoded size; queue budgets charge raw bytes. Recovery promises/accepted values must be durable before votes or canonical publication. A fixed admitted majority authorizes recovery; never shrink quorum to connected peers or let one of two take over. Full process restart cannot restore voting/admission authority from public UUIDs or reset durable promises/terminal markers.

Recovered active membership requires a current private proof-bound connection. A retained endpoint/profile match alone grants no activity access. Generic delivery/recovery errors preserve completed local intentions; only pure host-validation failures authorize an exact emission-correlated rollback. Keep correlation bounded, clear it on admission/host/document/generation changes, and protect newer equal-content edits, duplicate replies and private views. Finish the active gesture before capturing recovery work.

Keep independent cameras, conditional per-person undo, five-second reservations, bounded previews and paged snapshots. Preserve canonical object order. Transient cursor/ink state is excluded from saved documents. File cards fetch bytes only on explicit download; automatic loading is photo-only. Photo display caches and pending transfers are bounded; export resolves durable assets rather than relying on the display cache.

Live ink previews retain at most 16 sampled points/2 KiB and five updates per second, including host relay. Scoped Update/Finished/Cancelled markers preserve terminal fences; clear bypasses throttling. Active previews expire after two seconds idle, finished previews at five seconds from the first finish; canonical geometry keeps full precision. iPhone native send completion waits for delivery, not merely SDK enqueue, so conflated transient channels apply real backpressure. Preserve this distinction when changing transport code.

Game projections are recipient-specific. Only the current artist receives the current clue; completed rounds may reveal their word. Turn-tagged snapshots/deltas cannot overwrite a later round. Private clues never enter saved-change replay.

## Persistence

The database filename and application ID are stable. Room 3 uses `androidx.room3`, not Room 2 imports. The database is version 6 with migrations 1→2→3→4→5→6. Version 5 adds offline-branch provenance; 5→6 adds explicit-download checkpoints/chunks, accepted huddle lineage and recovery acceptor state, plus the branch merged-target receipt. Preserve all previous drafts, archives, profiles, assets and source baselines. The three raw retired starter entities remain solely to preserve old tables; they have no application DAOs or feature dependencies. Never drop them as a cleanup or enable destructive migration as a convenience.

For a new stored model, run `MobileApp/scripts/make_local.sh ModelName` sequentially, then define real fields and a versioned migration. Preserve generator insertion markers. For a new feature screen, run `scripts/generate_screen.sh FeatureName`; wire it into Huddle's stage/event flow rather than restoring the removed starter Navigation 3 app. Keep modifier optional after required screen inputs.

Explicit file-download consent/chunks survive normal shutdown, but resume requires fresh explicit admission, a ready bound snapshot, a fresh nonce and the pinned SHA-256. Never persist endpoint credentials or automatically reopen the external save picker. Validated same-generation lineage may rebind exact resources; Clear, revocation and unrelated admission must not inherit consent. Accepted lineage is bounded to 32 ancestors; branch review retains frozen source hashes, ownership/version/lease guards and canonical merge acknowledgements.

Private drafts and accepted archives are distinct. Archives open read-only and fork for editing. A live native draft cannot be edited privately under the same checkpoint ID. Preserve flush-before-leave behavior, failure reporting, replay budgets and all saved records.

## Validation

Finish the agreed feature coding before starting code-quality maintenance. Do not interleave formatter/lint-only cleanup loops with unfinished implementation. Functional builds and scoped behavior regressions may run during coding. The final formatting, analyzer and manual-review pass waits until the remaining feature implementation is complete, per the entrant's November 30 instruction.

All Gradle commands run from `MobileApp/`. One Gradle invocation at a time, run by the orchestrator. Read failures and fix their cause before rerunning.

```sh
./scripts/check_env.sh --phase getting-started
./gradlew spotlessApply
./gradlew spotlessCheck :shared:jvmTest :shared:testAndroidHostTest :androidApp:assembleDebug
```

For UI changes, also run `:shared:recordRoborazziAndroidHostTest` and inspect the actual phone/desktop PNGs. Previews are local artifacts, not committed golden files. Desktop packaging uses `:desktopApp:createDistributable`.

Never run aggregate `check`, `build`, or `clean build`. Do not run routine iOS builds/tests. For iOS-specific source/dependency changes, use the narrow metadata compile or the explicitly required iOS behavior check. Retain all remaining Android, JVM desktop and iOS device/simulator source targets.

Run `./scripts/run_detekt.sh` and then `./scripts/run_qodana.sh` as additional quality gates. Both retain local reports under ignored `MobileApp/build/reports/` and fail on findings; do not add a baseline or loosen rules to manufacture a pass. Qodana imports may invoke Gradle, so run it separately after other Gradle work. Its Community launcher does not inherit a cloud token or upload reports. See `MobileApp/CODING_CONVENTIONS.md` and the `run-quality-gates` skill for scope and tool limitations.

When the user requests a code review, run the automated quality gates first, then manually review the relevant source/diff after they pass. Report actionable findings with file/line evidence, tests and remaining uncertainty. A tool pass does not replace the requested manual review. If automation is failing or blocked, report that status; any manual inspection is provisional, and the full review workflow is incomplete.

Spotless/ktlint reports configured violations, not a numerical quality score. Tests run on JDK 21 while code compiles for Java 17; FileKit has Java 21 dependency bytecode. Keep this distinction and avoid its Java-21 inline helpers when compiling Java-17 code. Kotlin/Compose/AGP/Gradle versions remain pinned in the version catalog/wrapper.

A successful Android assembly is the Android build gate; do not install/launch repeatedly to verify it. Use headless UI tests/previews. Long-running desktop run tasks do not exit: start once and keep them running. Physical Mac↔Android BLE behavior, permissions, range and latency require real hardware; an emulator and protocol doubles do not prove those properties.

After user-facing app changes pass their functional checks, install the updated builds on the Mac and available supported devices. Prefer devicectl for paired iPhones and iPads, including wireless connections. Report which installs succeeded and which devices were unavailable.

## Working in parallel

Use `huddle/` as the prefix for feature branches.

Before starting an item under **Open checks** in `CONTEST_ACCEPTANCE.md`, mark it `[In Progress]` with your chat/branch and a brief ownership scope. Preserve other chats' claims; choose unclaimed work unless coordinated. Keep the claim current while working. After validation, record the result in `PROGRESS_FEATURES.md` and remove the completed item from **Open checks**.

Parallelize independent reads and implementations in disjoint feature folders. Give each file one owner. Root DI, schema registration, resources, Gradle files and shared navigation integration belong to the orchestrator. Scaffold scripts are sequential. Subagents do not run Gradle. Merge work, format and validate once before committing.

Never stage local.properties, provider configs, signing keys, credentials, generated builds or dependency caches. Do not publish, message others, or change external service settings without authorization for that action.
