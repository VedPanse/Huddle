# Transport and wire boundaries

Huddle has no HTTP product backend. The native Nearby protocol is not an HTTP request/response service and must not acquire cloud setup, API keys or an internet dependency.

## Current locations

The common package root is `MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/`.

- `data/source/nearby`: native transport contracts, versioned protocol DTOs, bounded framing and admitted canvas relay.
- `data/source/remote/drawing`: retained drawing protocol/DTOs used by the native path and internal legacy transport. The directory name does not imply a cloud service.
- Platform source sets implement native IO. macOS delegates BLE to `MobileApp/nearby-macos`; physical iPhone uses `iosApp/iosApp/IosNearbyDriver.swift`.

Use `@Serializable` and explicit `@SerialName` on wire fields. Map DTOs to pure domain models at data boundaries. Keep stable protocol names and versions; naming cleanup must not change serialized payloads. Native messages may be grouped by protocol responsibility rather than artificially split into HTTP request/response folders.

## Safety and lifecycle

- Public profile exchange never implies activity admission. Derive actors from admitted endpoints, not claimed payload identities.
- Bound payloads, transfer counts, queued bytes and idle buffers. Yield bulk pages so control and ink can proceed.
- Preserve recipient-specific game projections and exclude private clues from saved replay.
- Preserve coroutine cancellation and native send semantics. iPhone send completion waits for delivery, not SDK enqueue.
- Reject malformed input with useful errors without logging raw profiles, credentials, file bytes or frame excerpts.
- Unsupported platforms report unsupported; no LAN fallback is authorized.

Use protocol doubles for boundary tests and real hardware for Bluetooth consent, interoperability, range and recovery. Test serialization compatibility when changing DTOs. Adding a new remote service is a separate product decision, not routine scaffolding.
