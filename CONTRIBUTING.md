# Contributing to Huddle

Read AGENTS.md, README.md and MobileApp/CANVAS.md first. Keep Huddle accountless and offline; native public discovery is separate from explicit canvas admission.

Work in a feature branch, with one owner per file when using parallel agents. Keep pure immutable canvas/game rules separate from presentation and platform IO. Screens expose state/event inputs so changes can be tested and previewed without a ViewModel or native radio.

Run the local gates from MobileApp:

```sh
./scripts/check_env.sh --phase getting-started
./gradlew spotlessApply
./gradlew spotlessCheck :shared:jvmTest :shared:testAndroidHostTest :androidApp:assembleDebug
```

For UI changes, record previews once with `:shared:recordRoborazziAndroidHostTest` and inspect the actual PNGs. Shared/dependency changes also compile JS/Wasm; desktop changes regenerate `:desktopApp:createDistributable`. Use the narrow iOS metadata check when iOS source/dependencies change. Avoid aggregate build/check tasks and repeated app-launch loops.

Tests should exercise behavior or invariants: admission, canonical synchronization, conditional undo, clue privacy, bounded transfers, actual storage reopen, and user-visible flows. Preserve existing data and migration schemas. Never include local device configuration, provider keys, signing files or build caches in a commit.

Describe the problem, resulting behavior and relevant validation in a PR. Report physical-device limitations honestly; headless UI and simulated radios do not demonstrate Bluetooth range or interoperability. Preserve the MIT license and third-party attribution.
