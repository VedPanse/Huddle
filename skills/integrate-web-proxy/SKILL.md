---
name: integrate-web-proxy
description: Dormant starter reference for a server-side AI/API proxy with protected provider keys, authentication and bounded requests. Huddle removed its backend and AI generation. Use only after an explicit new product decision; this skill name refers to a backend proxy, not a supported browser app.
---

# Backend proxy reference — dormant in Huddle

Huddle is accountless and offline. The starter's AI generation, Firebase/authentication graph and
`Web/functions` backend were removed. This retained skill name describes a backend design reference;
it does not authorize rebuilding those features or adding a browser platform.

Use it only after the user explicitly chooses remote AI/API behavior. Read the current product
records and inspect source before implementation. `AiTransport`, `AiApiBaseResponse`, provider
services and `CLOUD_FUNCTIONS_URL` are historical starter names, not existing Huddle APIs.

## 1. Define the approved boundary

Specify the remote capability, provider, allowed inputs/outputs, user identity/authorization model,
offline behavior and data retention. Preserve the existing no-internet/no-common-Wi-Fi native
experience; a new server feature cannot become a dependency of nearby discovery or canvas work.

Authentication is a separate design decision. Do not silently add an anonymous or social account.
External project creation, billing, provider settings, secret creation and deployment need
specific authorization for those actions; decisions already made in the session remain valid.

## 2. Keep provider secrets on the server

- Store provider keys in the approved server secret store and grant only the required runtime access.
  Do not compile them into a desktop/mobile app, commit them or expose them in logs.
- Validate caller authorization, request method, payload bounds and input schema before provider IO.
  A bearer token alone does not establish a per-user spending quota or resource budget.
- Bound request duration, concurrency, response size, retries and provider cost. Use stable idempotency
  IDs for mutations that could be repeated after an ambiguous timeout.
- Preserve cancellation where supported. Distinguish request enqueue, remote execution and actual
  completion; do not report one as another.

The original starter used HTTPS Cloud Functions with a server SDK for identity validation and a
secret manager for provider credentials. Those are examples, not current deployed infrastructure.
If that stack is explicitly selected, verify its current official runtime/deployment documentation
and native client compatibility instead of restoring old version assumptions or removed files.

## 3. Specify the response contract

The former proxy used a uniform envelope such as:

```json
{ "statusCode": 200, "errorMessage": null, "data": {} }
```

If the approved design retains it, document success/failure semantics and parse the provider payload
at the data boundary. A direct provider response may have a different shape; never assume its body
is already a proxy envelope. UI/domain code should not need provider-specific transport types.

For image/model providers, verify the actual selected model's request schema and output type.
A single URL, URL list and structured output require different decoding. If the provider returns
an in-progress job, use bounded polling or a documented completion mechanism; a null initial
output does not itself mean success or permanent failure. Do not upload local user files to a
third-party host as an incidental workaround.

## 4. Implement only the chosen service

Create the approved backend in its explicitly selected location; no `Web/` directory is assumed.
Use `add-api-service` for the native client layering: serialized DTOs with `@SerialName`, a Ktor
service, a concrete repository using `BackgroundExecutor` and a ViewModel emitting immutable state.
Inject configuration and dependencies deliberately. Do not restore removed starter navigation,
paywalls, generation screens or auth initialization to obtain one helper.

## 5. Validate and report

- Test valid/invalid requests, authorization, cancellation, timeout, size limits, retries and error
  mapping with service doubles. Unit tests do not spend real provider credits.
- Run the orchestrator's scoped native quality gates; do not add retired browser build commands.
- Check that current local editing, durable Room work, native admission and explicit file downloads
  remain usable without the server or a cloud account.
- Test an actual service deployment only within its authorized scope and report observed results
  separately from mocked or physical-radio acceptance.

Cloud sync uses its own data/identity design; `sync-data-firebase` is another dormant reference.
There is no automatic transition into Firebase, publication, monetization or growth.
