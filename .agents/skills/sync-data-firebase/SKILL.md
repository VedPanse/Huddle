---
name: sync-data-firebase
description: Dormant starter design reference for explicitly chosen Firebase backup, cross-device sync or server-authoritative data. Huddle remains accountless and offline; cloud work requires a new product decision and must preserve local Room data, native admission and stable profile identities.
---

# Cloud sync reference — dormant in Huddle

Huddle stores structured work in Room and simple preferences in DataStore. Firebase, authentication
and the starter backend were removed. Use this reference only after the user explicitly chooses
cloud behavior; a request for nearby sharing, persistence or contest completion does not add it.
The browser platform is retired, so do not ask a platform tradeoff question or restore its targets.

## 1. Establish what the approved sync is for

These are different features with different identity and authority requirements:

- **Backup/restore:** mirror selected local work so a reinstall can recover it. Define the recovery
  identity and what the user deliberately uploads.
- **Cross-device continuity:** retain work between installations. A per-install anonymous cloud ID
  alone does not establish a shared user identity. Use the explicitly chosen recovery/account model.
- **Server-authoritative state:** a server validates mutations. Define which new data it owns;
  Huddle's native activity host remains the authority for admitted offline canvas operations.
- **Purchase verification:** store webhooks grant entitlements or balances on a server. Billing and
  credits are removed starter features and require their own explicit new product scope.

If these decisions are already explicit, proceed within them. Clarify only unresolved requirements
that change implementation; do not ask the retired browser-retention question.

## 2. Select and document the native architecture

Compare an appropriate native SDK with an authenticated HTTPS service using current official
compatibility documentation. Do not assume the starter's Firebase SDK, Ktor interceptor, backend,
`AiTransport` or `CLOUD_FUNCTIONS_URL` exists. None is part of current Huddle initialization.

An HTTPS design can keep cloud-specific types at the data boundary:

```text
Native KMP client → authenticated HTTPS endpoint → server SDK → database
```

For that design:

- Authenticate the caller before data access; derive server record ownership from validated identity,
  not an arbitrary user ID supplied in the request body.
- Keep direct-client security rules consistent with the chosen access model. Server SDKs may bypass
  client rules, so endpoint authorization must stand on its own.
- Give retryable mutations stable idempotency IDs. Repeating one request must not duplicate a grant,
  spend or upload. Bound retries, payloads and pending work; preserve cancellation.
- Store service/provider secrets on the server. Do not introduce client secrets or logging of private
  work. External configuration and deployment need authorization for those actions.

## 3. Keep the existing local and nearby boundaries

- Preserve Room as the durable offline path. Do not rename the database, drop raw retired tables or
  enable destructive migration. New stored models use `new-local-model` and a versioned migration.
- Define and test conflict resolution before writing reconciliation code. Preserve canonical object
  order and versions rather than silently overwriting concurrent work.
- Preserve stable profile IDs and archived participant membership; a new cloud identity cannot rekey
  existing sessions or checkpoints. Accepted archives remain read-only and fork for editing.
- Upload only the data the new feature deliberately includes. Transient ink/cursors, activity
  credentials, reservations and private current-game clues are not saved-document sync payloads.
- Do not auto-fetch FILE attachment bytes as part of discovery, board display or cloud scaffolding.
  Keep explicit download consent and the bounded durable-photo/export path.
- Preserve existing native host authority and pending/declined invitation isolation. Cloud sync is
  not a substitute transport for the no-internet/no-common-Wi-Fi experience.

## 4. Implement at existing layer boundaries

Use `add-api-service` for an approved HTTPS path: `@SerialName` DTOs, a service returning raw types,
a concrete repository mapping through `BackgroundExecutor`, then immutable ViewModel state and
UI events. Keep remote types out of domain models and composables. Inject dispatchers/clocks when
asynchronous behavior needs testing. Do not restore obsolete starter navigation or service graphs.

For the former starter credit system, the useful principle is an idempotent server ledger with
validated grants and spends. Its old `CreditRepository`, credit DSL, paywall and transaction DAO
are not live Huddle APIs. The raw retired table exists only to preserve old schema/data.

## 5. Validate the actual approved flow

- Run focused mocked tests for retries, duplicate mutations, conflicts, cancellation and unauthorized
  access. Unit tests do not call a live service.
- Validate retained native targets through the orchestrator's `run-quality-gates` workflow.
- If live sync is explicitly in scope, interrupt internet mid-flow and confirm local work remains
  usable and reconciles according to the documented policy.
- Confirm a previous archive and stable profile survive migration/reconciliation unchanged.
- Record actual observed service behavior separately from automated or hardware acceptance.

`setup-firebase` and `integrate-web-proxy` are related dormant references, not automatic follow-up
work. No cloud service is required by Huddle's current offline product.
