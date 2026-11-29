---
name: run-quality-gates
description: Validate Huddle code with Spotless/ktlint, detekt, Qodana and scoped tests/builds; follow passing checks with a manual code review when the user requests one.
---

# Huddle quality gates and requested reviews

Use this workflow before declaring code changes validated, before commits/PRs, and when the user asks
for validation or code review. Read repository `AGENTS.md` and `MobileApp/CODING_CONVENTIONS.md`.
All commands run from `MobileApp/`. Run one Gradle invocation at a time. Qodana can invoke Gradle for
project import: run its launcher separately, after other Gradle commands have finished.

## Automated checks

1. Run `./scripts/check_env.sh --phase getting-started`. Huddle needs Java/Android SDK, no cloud keys.
2. For implementation work, run `./gradlew spotlessApply`, then
   `./gradlew spotlessCheck :shared:jvmTest :shared:testAndroidHostTest :androidApp:assembleDebug`.
   A read-only review runs `spotlessCheck` without autoformatting the user's files.
3. Run `./scripts/run_detekt.sh`. It uses a pinned, checksum-verified isolated CLI and reports to
   `build/reports/detekt/`. This is light source analysis, not type-resolved analysis. It preserves
   default rules except documented Compose naming and the existing 140-column policy.
4. Run `./scripts/run_qodana.sh` separately. It uses a digest-pinned Community Android Docker image
   with Android/Compose plugins, `qodana.yaml`, local output under `build/reports/qodana/`, and no
   inherited cloud token. Docker needs 8 GiB available; Python 3, Git and Android SDK are required.
   The first import is slow, especially with amd64 emulation on Apple Silicon. Only maintained sources
   enter an ignored snapshot; local settings/credentials are omitted and the SDK path is remapped.
   No automatic fixes, baseline or report upload. Plain JVM Community lacks Android support.
5. Apply the additional platform/UI checks required by `AGENTS.md` for the actual change. UI changes
   require `:shared:recordRoborazziAndroidHostTest` and inspection of actual phone/desktop PNGs using
   `verify-ui`. Shared/platform changes require retained native compilation and appropriate packaging/metadata.

Inspect exit codes and actual reports. An analyzer completing with findings is a failed quality gate,
not a clean pass. A download/import/license/tool failure is blocked analysis, not zero findings. Keep
findings visible; do not add baselines, blanket suppressions or raise thresholds to manufacture green.
Triage false positives explicitly, preserving applicable Kotlin/Compose conventions. Keep app Kotlin,
Compose, AGP and Gradle versions pinned; analyzer upgrades must not silently upgrade the app toolchain.

If an automated check fails, read the cause, fix authorized issues and rerun the affected check, then
any relevant regression gates. Report unresolved findings/tool limitations. Do not repeatedly rerun an
unchanged failure, substitute an IDE scan for Qodana without saying so, or claim all checks passed.
The on-demand `.github/workflows/code_quality_audit.yml` runs these extra analyzers and retains reports.
It does not upload to Qodana Cloud or publish comments.

## Manual review when requested

Standing user preference: whenever the user asks for a code review, run the automated checks first;
after they pass, manually review the relevant source and diff. A green tool report never replaces this.

Review concrete correctness risks and architecture: admission/actor authority, private clues, versions,
canonical order, cancellation and scope shutdown, queue/resource bounds, flush-before-leave, migrations,
archive/draft boundaries, native/platform behavior, readable APIs and tests of edge cases. Use the
source-backed checklist in `MobileApp/CODING_CONVENTIONS.md`. Keep review scope tied to the request.

Report actionable findings first with priority, precise file/line, trigger and consequence. State what
was inspected, what was tested, and remaining uncertainty. If there are no findings, say that explicitly
without claiming bug-free code or a contest score. If automation remains blocked/failing, explain why
the full requested workflow is incomplete; any useful manual inspection must be labeled provisional.
Do not imply manual review ran merely because this workflow was installed.

## Execution boundaries

Never run aggregate `check`, `build`, or `clean build`. Do not routinely build/test iOS, install or
launch Android, start repeated desktop app instances, change external service settings or send messages.
Physical Bluetooth/provider acceptance needs real hardware and is distinct from source/test evidence.
Generated analyzer reports/downloads stay under ignored `build/`; no credentials enter the repository.
