---
name: integrations
description: Dormant starter guide for explicitly chosen cloud, authentication or remote-service work. Huddle removed these integrations and remains accountless and offline. General setup, local features or contest tasks do not activate this phase.
---

# Integrations reference — dormant in Huddle

The original starter had a five-phase journey that added Firebase, authentication, an AI proxy,
subscriptions and analytics after local development. Huddle removed those features and the separate
backend. Finishing local work does not begin that journey. The browser platform is retired too.

Use this guide only after the user explicitly chooses a new product direction involving a remote
service. Read `AGENTS.md`, the current PRD, `MobileApp/CANVAS.md` and `CONTEST_ACCEPTANCE.md` first. Do not
restore starter accounts, dependencies, startup, keys or service settings as incidental scaffolding.

## Scoped integration checklist

1. **Record the actual new requirement.** Identify the remote feature, its user value, data/identity
   boundary and offline behavior. Respect decisions already made in the session; clarify only
   consequential missing requirements. There is no browser-platform tradeoff question to repeat.
2. **Inspect current source.** Old Firebase initializers, `AiTransport`, provider services, subscription
   configuration and `Web/functions` are historical names, not present Huddle integration points.
3. **Choose only the necessary building block.**
   - `add-api-service` describes a Ktor DTO/service/repository/ViewModel boundary for approved HTTP.
   - `setup-firebase` is a dormant reference if Firebase itself was explicitly chosen.
   - `sync-data-firebase` covers backup, cross-device identity, conflict handling and idempotency.
   - `integrate-web-proxy` retains server-side provider-key and response-envelope design guidance.
4. **Prepare a reviewable native implementation.** Keep local Room work and native sharing usable
   without internet or a cloud account. Preserve stable profiles, migrations, archive isolation,
   explicit admission, per-recipient clues and explicit FILE downloads.
5. **Keep external actions scoped.** Project creation, billing, provider settings and deployments need
   authorization for those actions. Never invent credentials or console state; keep provider files,
   secrets and signing material out of version control. Do not request keys that local Huddle
   development does not use.
6. **Validate the change.** Use mocked boundary tests and the orchestrator's scoped native quality
   gates. Verify actual service behavior only when explicitly included, and record hardware/service
   limits honestly. Automatic tests do not establish physical radio interoperability.

Cloud authentication, social sign-in, subscriptions, billing, analytics and notifications are
separate product choices. None is a default step or prerequisite for nearby discovery, accepted
canvas sessions, private drafts or read-only archives. Completing one approved integration does
not automatically activate another phase or authorize publishing.
