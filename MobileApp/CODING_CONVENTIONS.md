# Huddle Kotlin conventions

The baseline is the [official Kotlin coding conventions](https://kotlinlang.org/docs/coding-conventions.html), enforced with the pinned Spotless/ktlint versions in `gradle/libs.versions.toml`. `./gradlew spotlessCheck` is also a required CI step.

## Formatting and exceptions

`.editorconfig` is the single source of formatting configuration. Runtime sources, tests, platform wrappers, Gradle scripts and the convention plugin sources use the `ktlint_official` profile, four-space indentation, explicit imports and a 140-character line limit. Naming and parameter-comment rules remain enabled. Generated/build output is excluded from formatting.

The sole naming configuration exception is `ktlint_function_naming_ignore_when_annotated_with = Composable`, as recommended by [ktlint](https://ktlint.github.io/ktlint/latest/rules/standard/#function-naming). Unit-returning UI composables use PascalCase; value-returning composable helpers use lower camel case. Test names use the test naming support built into ktlint. Generated resource accessors are imported explicitly.

Compiler suppressions must explain a specific platform/dependency limitation next to the affected declaration. A formatting baseline or file-wide lint disable is not a substitute for fixing a violation. Keep necessary native `@OptIn` annotations; they document actual interop APIs rather than hiding lint findings.

Spotless explicitly tracks the root `.editorconfig`. When changing that policy during an existing Gradle session, run `./gradlew --stop` once before validating it: the pinned ktlint engine caches parsed EditorConfig values in its process. A fresh-process negative probe must reject invalid naming and oversized code lines; a green run under stale settings is insufficient.

Use the source-set suffix for platform files with top-level functions. Files containing a single class use that class's name. Existing Swift/JVM entry-point file names are stable interop boundaries.

## Responsibility boundaries

- Screens render immutable state and emit typed events. Lifecycle/permission entry overloads delegate to the pure screen overload.
- `HuddleViewModel` owns navigation and lifecycle. `HuddleCanvasRuntime` routes editor effects; `CanvasCheckpointJournal` owns coalesced canonical saves and bounded replay memory.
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

For shared/platform source changes, also compile JS/Wasm and the affected native metadata, and package desktop as described in `AGENTS.md`. For UI source changes, record the headless previews and inspect actual phone/desktop PNGs. Use existing behavioral tests and render comparisons to check refactors; retain physical acceptance tasks for Bluetooth and native picker behavior.

Spotless reports configured violations. It does not measure architecture, assign a numerical quality score, or guarantee a contest judging result.
