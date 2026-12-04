---
name: koko-getting-started
description: Native Huddle workspace orientation and skill discovery. Continue the current accountless, offline product on Android, desktop and iOS; the browser platform and starter cloud/commercial features are retired.
---

# Huddle workspace orientation

Huddle originated in the KMP Contest Starter Kit, nicknamed Koko. Its current product is an
accountless, offline creative canvas with native nearby discovery and explicit activity admission.
The browser platform, separate backend, cloud/authentication, AI generation, billing, ads, analytics
and notifications were removed. Retained starter guides are references, not instructions to restore
those features.

## Read and locate current work

1. Read the repository-root `AGENTS.md`, `README.md`, `MobileApp/CANVAS.md`,
   `AiGuidelines/project/prd.md` and `PROGRESS_FEATURES.md`.
2. Use root `CONTEST_ACCEPTANCE.md` for the active acceptance backlog. Preserve completed work and
   recorded physical-device limits; earlier phase checklists are historical.
3. Run Gradle from `MobileApp/`, one invocation at a time, owned by the orchestrator. A second IDE
   window is optional; no window handoff is a prerequisite for making progress.
4. Keep progress records at the repository root. Do not create duplicate phase files inside
   `MobileApp/` or automatically start an integrations phase after local validation.

## Native/local workflows

The authoritative [skills index](../../../skills/README.md) describes the current workflows.

- [getting-started](../../../skills/getting-started/SKILL.md): local environment and current native flow.
- [run-the-app](../../../skills/run-the-app/SKILL.md): Android, desktop and iOS launch commands.
- [build-features](../../../skills/build-features/SKILL.md): authorized features grounded in current product records.
- [new-screen](../../../skills/new-screen/SKILL.md): scaffold only a new feature screen, then wire current state/events.
- [new-local-model](../../../skills/new-local-model/SKILL.md): Room 3 model/DAO with versioned migrations.
- [save-preferences](../../../skills/save-preferences/SKILL.md): simple local settings.
- [add-permission](../../../skills/add-permission/SKILL.md): actual runtime consent.
- [new-module](../../../skills/new-module/SKILL.md): an approved native KMP library module.
- [verify-ui](../../../skills/verify-ui/SKILL.md): headless behavior and actual phone/desktop PNG inspection.
- [run-quality-gates](../../../skills/run-quality-gates/SKILL.md): scoped native checks and requested quality review.

Preserve stable application/database/profile identifiers, Room migrations, raw retired tables and
third-party attributions. Keep public profile exchange separate from admitted canvas access. Actual
radio behavior requires supported physical devices; neither an emulator nor protocol doubles prove it.

## Dormant starter references

`integrations`, `setup-firebase`, `sync-data-firebase`, `integrate-web-proxy`, `enable-auth`,
`monetization` and `growth` require an explicit new product decision before introducing their removed
features. `add-api-service` is a layering reference only for an explicitly chosen HTTP feature.
Do not request service keys, restore old classes or configure/deploy external services merely because
those guides remain in the repository. Native release/store workflows apply only when requested.
