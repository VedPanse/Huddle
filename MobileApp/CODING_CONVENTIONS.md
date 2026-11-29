# Huddle Kotlin conventions

The baseline is the [official Kotlin coding conventions](https://kotlinlang.org/docs/coding-conventions.html), enforced with the pinned Spotless/ktlint versions in `gradle/libs.versions.toml`. `./gradlew spotlessCheck` is also a required CI step.

## Formatting and exceptions

`.editorconfig` is the single source of formatting configuration. Runtime sources, tests, platform wrappers, Gradle scripts and the convention plugin sources use the `ktlint_official` profile, four-space indentation, explicit imports and a 140-character line limit. Naming and parameter-comment rules remain enabled. Generated/build output is excluded from formatting.

The sole naming configuration exception is `ktlint_function_naming_ignore_when_annotated_with = Composable`, as recommended by [ktlint](https://ktlint.github.io/ktlint/latest/rules/standard/#function-naming). Unit-returning UI composables use PascalCase; value-returning composable helpers use lower camel case. Test names use the test naming support built into ktlint. Generated resource accessors are imported explicitly.

Compiler suppressions must explain a specific platform/dependency limitation next to the affected declaration. A formatting baseline or file-wide lint disable is not a substitute for fixing a violation. Keep necessary native `@OptIn` annotations; they document actual interop APIs rather than hiding lint findings.

Spotless explicitly tracks the root `.editorconfig`. When changing that policy during an existing Gradle session, run `./gradlew --stop` once before validating it: the pinned ktlint engine caches parsed EditorConfig values in its process. A fresh-process negative probe must reject invalid naming and oversized code lines; a green run under stale settings is insufficient.

Use the source-set suffix for platform files with top-level functions. Files containing a single class use that class's name. Existing Swift/JVM entry-point file names are stable interop boundaries.

Preserve resource string values when formatting XML: inserted newlines or indentation inside text
nodes can reach the UI. For a long literal whose whitespace must remain exact, a node-level
`xml:space="preserve"` keeps the value intact without disabling formatting inspections. Verify the
generated resource value and rendered output; treat copy edits separately from formatting.

## Responsibility boundaries

- Screens render immutable state and emit typed events. Lifecycle/permission entry overloads delegate to the pure screen overload.
- `HuddleViewModel` owns navigation and lifecycle; `HuddleStrokeController` owns the retained drawing gesture queue and backpressure. `HuddleCanvasRuntime` routes editor effects; `CanvasCheckpointJournal` owns coalesced canonical saves and bounded replay memory.
- `CanvasEditorController` owns local UI state. Gesture lifecycle, versioned selection edits and pure geometry/content construction have focused helpers without transport, storage or picker dependencies.
- `NearbyRoomRepository` serializes activity orchestration. Its peer directory handles discovery/framing, independently of invitation consent and admitted membership.
- `CanvasRoomBridge` checks admitted endpoints and serializes canonical changes. Game projections, bounded media requests and transient previews have separate state owners under the bridge's mutex.
- Domain models and reducers stay independent of Compose and platform IO. Serialized DTOs stay at data boundaries and retain explicit wire names.

Split a file when its responsibilities separate naturally. Keep related methods together, preserve private ownership, and avoid exposing mutable state simply to shorten a file. Use names and KDoc that explain invariants, especially admission, versioning, cancellation, resource budgets and save failure handling. Prefer concrete collaborators over pass-through interfaces or use cases.

## Verification

Run from `MobileApp/`, one Gradle invocation at a time:

```sh
./scripts/check_env.sh --phase getting-started
./gradlew spotlessApply
./gradlew spotlessCheck :shared:jvmTest :shared:testAndroidHostTest :androidApp:assembleDebug
```

For shared/platform source changes, compile the retained native targets and the affected native metadata, and package desktop as described in `AGENTS.md`. For UI source changes, record the headless previews and inspect actual phone/desktop PNGs. Use existing behavioral tests and render comparisons to check refactors; retain physical acceptance tasks for Bluetooth and native picker behavior.

Spotless reports configured violations. It does not measure architecture, assign a numerical quality score, or guarantee a contest judging result.

## Contest rubric and engineering review standard

Research checked November 28, 2026. The [official contest rules](https://kotlinconf.com/contest-rules/)
allocate 40% to creativity, 40% to KMP use/shared Kotlin, and 20% to alignment with
[Kotlin Coding Conventions](https://kotlinlang.org/docs/coding-conventions.html). They do not publish
subweights within that last category or promise full marks for a passing formatter.

Use the following checklist for review; it is our operational interpretation, not an additional official rubric:

| Review concern | Required evidence in Huddle |
| --- | --- |
| Formatting and naming | Strict Spotless/ktlint passes without weakening rules or adding a baseline. |
| Clear APIs | Semantic names, named arguments for ambiguous Boolean/primitive arguments, useful defaults, restricted visibility. |
| Cohesion | A class has an explainable responsibility; extraction preserves ownership and avoids pass-through abstractions. |
| State ownership | Immutable domain/UI values, private mutable state, read-only observable state at boundaries. |
| Concurrency | Owned scopes, injected execution contexts/clocks where needed, cancellation propagation, bounded queues and cleanup. |
| Multiplatform boundaries | Shared domain rules; native IO behind source-set APIs/adapters; every retained target compiles. |
| Correctness | Existing behavioral tests still pass, including consent, host authority, persistence/migrations and backpressure. |
| Documentation | Current guidance agrees with source; historical observations and unverified hardware acceptance are labeled. |

The 140-character line limit is a local policy. Annotated Unit-returning Compose functions use PascalCase;
value-returning composable helpers use lower camel case. Neither file length nor test counts are grading formulas.

### Primary-source rationale

- [Kotlin conventions](https://kotlinlang.org/docs/coding-conventions.html): source organization, names,
  immutability, defaults, named arguments, expression forms and documentation.
- [KMP source-set structure](https://kotlinlang.org/docs/multiplatform/multiplatform-discover-project.html)
  and [platform APIs](https://kotlinlang.org/docs/multiplatform/multiplatform-connect-to-apis.html): share
  common logic while retaining explicit platform implementations; avoid forcing native APIs into common models.
- [Google coroutine guidance](https://developer.android.com/kotlin/coroutines/coroutines-best-practices):
  inject dispatchers, make data operations main-safe, expose immutable state and preserve cancellation.
- [Compose architecture](https://developer.android.com/develop/ui/compose/architecture): state flows down,
  typed events flow up; keep rendering separate from effects.
- [Google code review](https://google.github.io/eng-practices/review/reviewer/looking-for.html) reviews
  design, functionality, complexity, tests, naming, comments, style and documentation.
  Its [review standard](https://google.github.io/eng-practices/review/reviewer/standard.html) favors
  demonstrable improvements to code health rather than requiring perfection.
- [Swift API design](https://www.swift.org/documentation/api-design-guidelines/) and
  [Apple's Modern Swift API Design](https://developer.apple.com/videos/play/wwdc2019/415/) prioritize
  clarity at use sites, appropriate names and APIs that support correct use. Apply those principles to
  interop boundaries; Kotlin conventions govern Kotlin syntax.

These are public engineering guidelines, not Google or Apple senior hiring/leveling rubrics. A senior-level
review of this app should explain its tradeoffs, protect existing work and privacy/consent invariants, and
support claims with reproducible validation. No source here establishes an official contest score.

## Additional analyzers and requested manual review

Run `./scripts/run_detekt.sh` and `./scripts/run_qodana.sh` from `MobileApp/`. Their reports stay in
ignored `build/reports/detekt/` and `build/reports/qodana/`. Detekt's CLI is checksum-verified;
Qodana's Android Community Docker image is pinned by digest. App compiler/dependency versions are
unchanged. The on-demand `code_quality_audit.yml` workflow retains
reports even when findings make the jobs fail. No finding baseline is installed.

Detekt uses 2.0.0-alpha.6, built against Kotlin 2.4.10 and AGP 9.3.1, in isolated light-analysis mode.
This mode covers source rules across maintained Kotlin/KTS source sets but cannot run rules requiring
type resolution. The minimal configuration documents Compose function naming and the established
140-column policy. `--defaults` writes an additional unmodified-rule report for comparison. Findings
produce a nonzero exit code; a passing formatter does not imply a passing detekt audit.

Qodana uses Community for Android 2026.3 (QDJVM-263.8362), including the Android and Compose plugins,
with the recommended profile plus `IncorrectFormatting`. The plain Community JVM engine lacks Android
support and can misreport Compose naming and Android image code; its older reports are historical
diagnostics, not confirmed source defects. Generated/dependency directories are excluded. The launcher
removes an inherited `QODANA_TOKEN`, disables headless statistics and writes local reports; cloud setup
is unnecessary. It requires Docker with 8 GiB available, Python 3, Git and an Android SDK. Apple Silicon
runs the pinned amd64 Android image through Docker emulation. The first import can be slow.
Only maintained Git-listed files enter an ignored analysis snapshot; local provider/signing settings
are omitted and only the SDK path is remapped. Memory/worker overrides apply to that snapshot, leaving
the application's Gradle configuration unchanged. Gradle tooling model resolution runs sequentially
in that snapshot. Linux Docker volumes retain Gradle and Kotlin/Native dependencies. The IDE uses a
fresh anonymous Linux volume for each scan: it supports Unix sockets and avoids stale workspace
models referencing generated metadata from a discarded snapshot. Docker removes it on container exit.
The official JetBrains/Google Jetpack Compose inspection plugin 263.8311.30 is separately checksum
verified. Its semantic naming support recognizes `androidx.compose.runtime.Composable`; ordinary
function naming remains checked. The snapshot registers the exact `@Preview` annotation as an IDE
entry point, which covers the Android wrapper preview. Qodana still reports private common-source `@Preview` methods as
unused despite a valid annotation-entry-point registration. Only those actual reflective IDE/screenshot
entry points carry a local, explained `@Suppress("unused")`; ordinary unused-symbol inspection remains
enabled. The precise underlying K2 resolution limitation is not established by this audit.
Project IDE defaults explicitly use the same 140-column margin as EditorConfig, including Kotlin.
This avoids a conflicting 120-column fallback while file settings load. The XML margin is also 140,
and formatter agreement is checked without changing resource text or disabling formatting inspections.

Intentional exceptions are local and explained at their declaration: generated Room constructors,
SQLite JSON1 alias resolution, Swift entry points, existing byte-buffer identity semantics, injected
background IO, the existing Android EXIF parser, and retained public asynchronous contracts. Version
update notifications are acknowledged on the exact tested pins rather than upgrading the app as a
style fix. The five approved legacy launcher PNGs retain their artwork; only their shape advisory is
acknowledged in `androidApp/lint.xml`, while modern adaptive icons keep the system mask. These are
reviewed exceptions, not proof that the default reports were all application defects.
Run it separately because project import may invoke Gradle. An import failure or unsupported platform
inspection is a reported limitation, never evidence that the code is clean on every KMP target.

Standing review preference: on every user-requested code review, automated gates come first, followed
by a manual review of the relevant source/diff after those checks pass. Report findings with priority,
file/line evidence, trigger, consequence and validation. Report no findings explicitly when applicable;
do not assign a contest grade. If tools remain failing/blocked, state that the full workflow is
incomplete and label any useful manual inspection provisional.

Sources: [detekt compatibility](https://detekt.dev/docs/introduction/compatibility/),
[detekt CLI](https://detekt.dev/docs/gettingstarted/cli/),
[Qodana JVM/Android engines](https://www.jetbrains.com/help/qodana/jvm.html),
[Community token requirements](https://www.jetbrains.com/help/qodana/docker-image-configuration.html)
and [formatting inspection](https://www.jetbrains.com/help/qodana/inspect-code-formatting.html).
