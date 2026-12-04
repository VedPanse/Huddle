# Agent Skills

Vendor-neutral skills for AI coding agents (Claude Code, Codex, Gemini CLI, Cursor, …) working in this repo.
Each skill is a `<name>/SKILL.md` file in the open [Agent Skills](https://agentskills.io) format:
YAML frontmatter (`name`, `description`) followed by step-by-step instructions.

**Current Huddle scope:** native Android, desktop and iOS; accountless, offline nearby collaboration.
The browser platform is retired. Cloud, authentication, AI generation, billing, ads, analytics,
notifications and the separate backend were removed. Retained starter guides for those features are
dormant references requiring an explicit new product decision, not a checklist to restore them.
Read `AGENTS.md`, the current product records and `CONTEST_ACCEPTANCE.md` before following a workflow.

The skills are **vendor-neutral** — plain Markdown with real commands, file paths, and console
URLs; no assistant-specific syntax. Any agent that reads them can run them. Only *discovery* differs
per tool, so the repo ships a pointer file for each:

| Agent | How it finds the skills |
|---|---|
| Claude Code | Auto-discovered — `.claude/skills` symlinks to this folder |
| Codex | Reads [`AGENTS.md`](../AGENTS.md) (Skills section → this index) |
| Gemini CLI | Reads `GEMINI.md` (symlinked to `AGENTS.md`) |
| Cursor | Reads `.cursorrules` (points here) |
| GitHub Copilot | Reads `.github/copilot-instructions.md` (points here) |
| Any other / no AI | Open this index and read the matching `SKILL.md` — every step is followable by hand |

**No AI? Walk them manually.** Follow current native/local workflows directly. Check current official
documentation when an explicitly chosen new integration needs an external service.

## Two layers

**Guides** provide an ordered workflow. `getting-started` describes current native/local development;
the original commercial/cloud phase guides remain starter references. Labels distinguish agent work,
actual human-only actions and validation. Do not invent device, console or credential state, or treat
a retired guide's next phase as authorized work.

**Progress files** live at your **git repo root** — the folder that contains `MobileApp/`, **not** inside
it (if you opened `MobileApp/` in the IDE, they're one level up at `../PROGRESS_*.md`) — and get committed,
so any session resumes where the last one stopped. **`PROGRESS_FEATURES.md`** records implementation
evidence; **`CONTEST_ACCEPTANCE.md`** is the current acceptance backlog. Earlier phase progress files are
historical. Read current records first, continue authorized unfinished work and preserve observed limits.

**Task skills** do one job each and are usable standalone. The guides call them by name.

## Current local environment

Set `sdk.dir` in the ignored `MobileApp/local.properties` and run
`MobileApp/scripts/check_env.sh --phase getting-started` from `MobileApp/` using `./scripts/check_env.sh`.
Cloud/provider keys and accounts are unnecessary. The sole current compile-time product setting is
`AppConfiguration.REPLAY_PROFILE_SETUP_ON_LAUNCH`; preserve its saved identity and work.

Retired service-key names and configuration paths in starter references do not exist as active Huddle
integration points. Do not add keys, SDK initialization or dependencies to make those examples compile.

## Current workflow and retained starter phases

**Starting from an idea?** Run **[new-app](new-app/SKILL.md)** first — it interviews you, writes the
PRD / user flow / UI direction, and records the decisions you can defer. It then hands straight to the
local/native guide. Huddle already has product records and stable application IDs; do not restart
product definition or rebrand it unless requested. There is no automatic handoff to a cloud phase.

| Phase | Guide | You end with |
|---|---|---|
| 1 · First Run | [getting-started](getting-started/SKILL.md) | The app **running on your own device**, rebranded, with **your MVP features** built — no cloud. |
| 2 · Integrations | [integrations](integrations/SKILL.md) | Dormant cloud/auth reference; requires an explicit new product decision. |
| 3 · Publication | [publishing](publishing/SKILL.md) | Native release/store guidance, only when publication is explicitly requested. |
| 4 · Monetization | [monetization](monetization/SKILL.md) | Dormant billing/ads reference; requires an explicit new product decision. |
| 5 · Growth | [growth](growth/SKILL.md) | Dormant analytics/notifications reference; no automatic startup or dependency restoration. |

## Task skills by phase

**Phase 1 — First Run (local-only)**

| Skill | Use when |
|---|---|
| [new-app](new-app/SKILL.md) | Starting from an idea — interview, write the PRD/user-flow/UI docs, pick name + id, record deferred decisions |
| [build-features](build-features/SKILL.md) | Building your app's real features from the PRD (also later: "add streaks to my habit tracker") |
| [run-the-app](run-the-app/SKILL.md) | Building/running the native app on Android, desktop or iOS |
| [refactor-package](refactor-package/SKILL.md) | Renaming the package / applicationId / bundle ID / display name (rebrand) |
| [new-screen](new-screen/SKILL.md) | Adding a screen (scaffolds UI + route + DI wiring) |
| [new-local-model](new-local-model/SKILL.md) | Storing a model locally (Room entity + DAO + DI) |
| [add-api-service](add-api-service/SKILL.md) | An explicitly chosen HTTP feature; reference for DTO → service → repository → ViewModel layering |
| [save-preferences](save-preferences/SKILL.md) | Persisting a simple typed key/value setting (DataStore) |
| [add-permission](add-permission/SKILL.md) | Requesting a runtime permission (camera, notifications, …) |
| [new-module](new-module/SKILL.md) | Adding a new Gradle KMP library module |

**Phase 2 — Dormant integration references**

| Skill | Use when |
|---|---|
| [configure-environment](configure-environment/SKILL.md) | Historical configuration catalog; current local development needs only `sdk.dir` |
| [setup-firebase](setup-firebase/SKILL.md) | An explicitly chosen future Firebase service; preserve accountless native behavior |
| [enable-auth](enable-auth/SKILL.md) | Retired starter social-sign-in reference; requires explicit new product scope |
| [integrate-web-proxy](integrate-web-proxy/SKILL.md) | An explicitly chosen backend proxy; its name does not imply a browser app |
| [sync-data-firebase](sync-data-firebase/SKILL.md) | An explicitly chosen backup/sync design with identity, conflict and idempotency boundaries |

**Phase 3 — Publication**

| Skill | Use when |
|---|---|
| [generate-app-icons](generate-app-icons/SKILL.md) | Setting/replacing the app + launcher icons |
| [bump-version](bump-version/SKILL.md) | Bumping versionCode / versionName for a release |
| [setup-signing](setup-signing/SKILL.md) | Release signing + moving keys out of the app into CI secrets |
| [capture-app-screens](capture-app-screens/SKILL.md) | Capturing your real screens as plain PNGs at store pixel sizes (no headlines / device frames — this kit has no design step) |
| [setup-appstore-connect](setup-appstore-connect/SKILL.md) | Creating + configuring the App Store Connect listing |
| [setup-google-play](setup-google-play/SKILL.md) | Creating + configuring the Google Play Console listing |
| [publish-release](publish-release/SKILL.md) | Building signed artifacts and submitting for review |

**Phase 4 — Dormant monetization references**

| Skill | Use when |
|---|---|
| [design-paywall](design-paywall/SKILL.md) | Authoring the offer / pricing / trial / paywall copy |
| [setup-subscriptions](setup-subscriptions/SKILL.md) | Adding subscriptions (Adapty default / RevenueCat) |
| [enable-credits](enable-credits/SKILL.md) | Adding a credit balance + credit-pack IAPs |
| [enable-ads](enable-ads/SKILL.md) | Turning on AdMob banner / interstitial / rewarded ads |

**Phase 5 — Retained growth references**

| Skill | Use when |
|---|---|
| [setup-analytics](setup-analytics/SKILL.md) | Analytics, Crashlytics, Remote Config feature flags |
| [enable-notifications](enable-notifications/SKILL.md) | Push (FCM) + local notifications |
| [design-onboarding](design-onboarding/SKILL.md) | Designing/polishing the first-run onboarding |
| [add-virality-loop](add-virality-loop/SKILL.md) | Referral / share / win-back / in-app review prompts |

**Cross-phase**

| Skill | Use when |
|---|---|
| [verify-ui](verify-ui/SKILL.md) | Confirming a screen behaves (headless Compose test, ~2s) and looks right (render a PNG and look at it) |
| [run-quality-gates](run-quality-gates/SKILL.md) | Validating changes and requested reviews (Spotless, detekt, Qodana, tests/builds, then requested manual review) |
| [sync-template](sync-template/SKILL.md) | Pulling template updates into an app created from this kit (survives the package rename; see `CHANGELOG.md`) |
