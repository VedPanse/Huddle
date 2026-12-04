---
name: getting-started
description: Get Huddle running on Android, desktop or iOS and continue its local, accountless features. Read the current product and acceptance records, preserve nearby transport and stored identity, and validate with the native quality workflow. Cloud and commercial starter phases are dormant references.
---

# Getting started with Huddle

Huddle is an accountless, offline creative space. Android, macOS and physical iPhone provide native
nearby sharing; other desktop hosts and the iOS simulator report their actual capability. The user
retired the browser platform. Cloud, authentication, AI generation, billing, ads and notifications
were removed and are not prerequisites for running or extending the app.

## Establish the current state

1. Read the repository-root `AGENTS.md`, `README.md`, `MobileApp/CANVAS.md`,
   `AiGuidelines/project/prd.md` and `PROGRESS_FEATURES.md`. Follow current implemented behavior;
   historical starter phases and earlier PRD ideas do not add product scope.
2. Read `CONTEST_ACCEPTANCE.md` and the relevant device acceptance record. Continue the authorized task;
   do not redo completed work or infer hardware acceptance from compilation or protocol doubles.
3. Keep progress files at the repository root, one level above `MobileApp/`. Both workspace views
   can use that same checkout; opening a second IDE window is optional.

## Prepare and run a native target

Run all Gradle commands from `MobileApp/`, one invocation at a time, owned by the orchestrator.

- Use the pinned wrapper/catalog and the JDK requirements in `AGENTS.md`. Code compiles for Java 17;
  tests and the packaged FileKit runtime use JDK 21. Install the Android SDK and, on macOS, Xcode
  command-line tools for the native helper. Native iPhone work requires the appropriate Xcode setup.
- Set only `sdk.dir` in the ignored `MobileApp/local.properties` for local Android builds. Cloud
  keys and provider accounts are unnecessary. Run `./scripts/check_env.sh --phase getting-started`.
- Use `run-the-app` for current launch commands. Desktop starts with `./gradlew :desktopApp:run`.
  Start a long-running run task once and retain it. Use Android assembly and headless previews as
  build/UI gates; install or launch only when the task requires device behavior.
- Physical nearby testing needs real supported devices and actual radio consent. An Android
  emulator or iOS simulator does not prove physical discovery, range, latency or interoperability.
  Preserve the no-internet/no-common-Wi-Fi requirement; do not substitute LAN discovery.

First use opens profile setup; returning users open Nearby with their saved local identity. Explicit
profile editing prefills saved values. Preserve the stable profile ID, saved work and application/database identifiers. Do not rebrand or reset data unless
explicitly requested; use `refactor-package` only for an authorized identity change.

## Implement the authorized local feature

- Keep screens as immutable state plus typed events. `HuddleViewModel` owns lifecycle/navigation,
  `HuddleCanvasRuntime` owns editing effects, and `CanvasEditorController` maps deterministic intents.
  Composables do not own transport, persistence or file pickers.
- Use `new-screen` only for a new feature screen and `new-local-model` for a new stored model.
  Run scaffold scripts sequentially. Preserve generator markers, Room migrations and raw retired
  tables. A change to an existing screen does not require a replacement scaffold.
- Use `save-preferences` for a simple setting and `add-permission` for an actual runtime permission.
  Share independent work in disjoint files as directed by `AGENTS.md`; the orchestrator owns shared
  routing, resources, schema registration and Gradle.
- Keep native public discovery separate from explicit activity admission. Pending or declined
  invitations never grant canvas access. File cards fetch bytes only on explicit download intent.
- Do not restore removed onboarding, paywall, cloud or provider code as feature scaffolding.
  `add-api-service` and the cloud/commercial guides are references only for an explicitly chosen
  new product direction, not dependencies of local canvas work.

## Validate and record

Use `verify-ui` for behavior and actual phone/desktop PNG inspection, then `run-quality-gates` for
scoped native checks. Do not run aggregate `check`, `build` or `clean build`. Do not launch
routine iOS builds/tests; follow the narrow iOS gate when iOS-specific source changes require it.

Record observed results and remaining limitations without assigning a numerical quality score or
claiming physical acceptance from automated checks. Continue the current backlog after validation.
There is no automatic handoff into an integrations, monetization or growth phase. Those retired
starter workflows require an explicit new product decision before any account, dependency, key,
service configuration or external deployment is introduced.
