# Huddle mobile and multiplatform workspace

Huddle is an accountless, offline creative canvas for nearby people. The authoritative
[repository README](../README.md) contains platform status, prerequisites, launch commands,
feature walkthroughs and capability limits. No Firebase/provider credentials are required.

## Modules

- `shared`: Kotlin domain rules, repositories, Room 3 storage, native protocol, editor and Compose UI.
- `androidApp`, `desktopApp`, `iosApp`: Android, JVM desktop and iOS entry points and wrappers.
- `nearby-macos`: pinned Google Nearby Swift BLE helper; physical iPhone uses the matching in-process adapter.
- `designsystem`: retained theme and shared icons.
- `build-logic`, `scripts`: pinned conventions and local scaffolding/validation helpers.

The current product targets Android, iOS and JVM desktop; the web application is retired.
Android/macOS/physical iPhone have native nearby adapters. Other JVM desktops and the iOS simulator
report nearby sharing unsupported; local editing remains available. No LAN fallback is provided.
See [CANVAS.md](CANVAS.md) and [IOS_NEARBY.md](IOS_NEARBY.md).

## Development

Read [AGENTS.md](../AGENTS.md) and [Kotlin conventions](CODING_CONVENTIONS.md). Run commands from this directory,
one Gradle invocation at a time:

```sh
./scripts/check_env.sh --phase getting-started
./gradlew spotlessApply
./gradlew spotlessCheck :shared:jvmTest :shared:testAndroidHostTest :androidApp:assembleDebug
./gradlew :desktopApp:createDistributable
```

UI changes also require headless preview recording and actual PNG inspection. Code compiles for Java 17;
tests and the packaged FileKit runtime use JDK 21. Keep pinned versions and all remaining native source targets.
iOS-specific dependency changes require the narrow metadata compile or applicable native behavior check;
routine iOS builds/tests are not required.

Use `scripts/generate_screen.sh FeatureName` for a new screen and integrate it into Huddle's existing
stage/event ownership. Use `scripts/make_local.sh ModelName` sequentially for a new stored model, with an
explicit migration. Preserve insertion markers, existing schema/data and third-party attributions.
Starter workflows describing cloud, authentication, subscriptions or removed Navigation 3 code are not
instructions to restore those features.
