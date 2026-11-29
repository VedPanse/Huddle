---
name: setup-firebase
description: Dormant starter reference for Firebase project/app registration and native integration planning. Huddle removed cloud and authentication; use only after an explicit new product decision. Do not add accounts, startup, dependencies, keys or external service settings as incidental setup.
---

# Firebase setup reference — dormant in Huddle

Huddle is accountless and offline. Firebase, authentication, analytics, notifications, AI generation
and the separate starter backend were removed. This skill is a reference for a future feature the
user explicitly chooses; invoking a general setup or contest task does not authorize those features.
The user already retired the browser platform. There is no platform-retention question to repeat.

Read `AGENTS.md`, the current PRD and `MobileApp/CANVAS.md` first. If a new cloud feature is explicitly
in scope, use the following planning order. The removed starter's initializer, configuration fields,
interceptors and SDKs are not existing integration points.

## 1. Define the approved service and identity boundary

- Specify which service the new feature needs: authentication, storage, sync or a server endpoint.
  Do not enable the rest of Firebase by default or make a local canvas wait for a cloud service.
- Preserve nearby consent and accountless offline behavior. A Firebase account ID must not replace
  stable Huddle profile IDs, archived participants or activity admission credentials.
- Choose the native client/server boundary for the approved platforms. Verify current official
  SDK documentation, supported targets and dependency compatibility before implementation. A
  native SDK and an HTTPS backend are architecture options, not reasons to add another platform.
- Keep credentials and downloaded provider configuration out of version control. External project
  creation, billing, provider changes and deployment require authorization for those actions;
  do not repeat questions already answered in the session.

## 2. Prepare native identifiers

- Read Android's current `applicationId` in `MobileApp/androidApp/build.gradle.kts`.
- Read `PRODUCT_BUNDLE_IDENTIFIER` in `MobileApp/iosApp/iosApp.xcodeproj/project.pbxproj`.
- If the approved authentication provider requires a debug SHA-1, the orchestrator can run
  `./gradlew :androidApp:signingReport` from `MobileApp/`. Do not change application IDs to match
  a provider project; preserve existing installs and data.
- Register only the required native apps in the explicitly chosen Firebase project. Inspect the
  current source before deciding how its configuration is loaded; Huddle has no Firebase startup.

## 3. Configure only the chosen feature

The Firebase console is at https://console.firebase.google.com/. Use its current official setup
instructions for the selected products. Confirm actual project/configuration state; never invent it.

Anonymous authentication is still authentication. Add it only if the approved design requires it;
it is not a prerequisite for Huddle's nearby discovery, invitations, drawing or local archives.
Social sign-in is another explicit choice, not a default next step. Likewise, a paid plan, Cloud
Functions or Storage bucket should be configured only when the chosen service actually needs it.

For server endpoints, `integrate-web-proxy` and `sync-data-firebase` retain starter design references.
Their historical `Web/functions` path and `CLOUD_FUNCTIONS_URL` field are absent from current Huddle.
Create the approved implementation deliberately rather than restoring a removed startup graph.

## 4. Validate without weakening local behavior

- Use focused tests for new initialization, identity, failure and cancellation behavior. Mock service
  boundaries in unit tests and keep secrets out of test fixtures and logs.
- Verify native dependency/source compatibility with the orchestrator's scoped quality gates.
  Android assembly is its build gate; iOS-specific changes use the narrow required metadata or
  explicitly requested behavior check. Do not run routine full iOS builds/tests.
- Check that disabling internet or lacking a cloud account still permits the existing offline app
  flow. Preserve Room data/migrations, stable profiles and explicit nearby activity admission.
- Claim live service/device behavior only when observed, with the actual configuration and limits.

Cloud feature completion does not automatically start authentication, monetization, analytics,
notifications or publication work. Continue only the explicitly chosen product scope.
