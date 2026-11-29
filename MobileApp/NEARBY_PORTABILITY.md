# Nearby transport portability

Reviewed November 28, 2026 against Huddle and Google Nearby revision `a2ba4a485152f4ea648e56ab09d4a1a27311487b`. This is an implementation design and acceptance record. Windows and Linux nearby adapters are **not implemented or enabled** by this review.

## Current boundary and evidence

`NearbyTransport` exposes advertising/discovery, native connection approval, bounded byte delivery and lifecycle events. Shared Kotlin independently performs public-profile validation, activity invitation/admission, endpoint-derived actor binding, replay/credential checks and document synchronization. New adapters must use the same service ID and payload limits and must not admit a peer merely because a radio or profile channel connects.

| Host | Available implementation | Evidence and remaining dependency |
| --- | --- | --- |
| Android | Google Play services Nearby Connections | Existing application adapter; physical Mac interoperability remains an acceptance test |
| macOS | Pinned Google Nearby Swift SDK, explicit BLE-only helper | Helper/source/package checks; existing user-observed iPhone drawing is recorded in `IOS_NEARBY.md` |
| Physical iPhone | Same SDK revision, explicit BLE-only in-process adapter | User-observed discovery/admission/drawing; sustained media/recovery tests remain |
| Windows | SDK advertising/scanning and other transports exist; required BLE socket stream is unfinished at this pin | Complete and test the missing native BLE byte channel before adding a JVM bridge |
| Linux | Connections core can build, but the upstream Linux radio backend is absent | Implement or obtain a compatible native medium; building the core does not provide a radio adapter |

The upstream [Connections README](https://github.com/google/nearby/blob/a2ba4a485152f4ea648e56ab09d4a1a27311487b/connections/README.md) distinguishes core builds from implemented media and explicitly records the Linux gap. Its Apple medium table is older than the actual Swift BLE implementation used by Huddle, so it is insufficient evidence on its own. The source checkout's revision was verified directly.

In the pinned Windows [BLE socket source](https://github.com/google/nearby/blob/a2ba4a485152f4ea648e56ab09d4a1a27311487b/internal/platform/implementation/windows/ble_socket.cc), `Connect()` returns false and stream reads/writes return IO errors. The [Windows medium](https://github.com/google/nearby/blob/a2ba4a485152f4ea648e56ab09d4a1a27311487b/internal/platform/implementation/windows/ble.cc) delegates connection establishment to that socket. Wrapping this implementation would expose discovery without a working Huddle drawing channel. Enabling Wi-Fi LAN or relying on an Android hotspot would change the product requirement.

## Native adapter design

The following is the proposed integration after a working native medium exists:

1. Keep the SDK pinned and implement/test the missing Windows BLE socket and server socket paths, including peer-compatible framing, cancellation, teardown and backpressure. Linux needs a real OS-backed medium implementing the Nearby platform API; the default `g3` implementation must not be presented as a Linux Bluetooth backend. The relevant upstream selection is in [the platform BUILD file](https://github.com/google/nearby/blob/a2ba4a485152f4ea648e56ab09d4a1a27311487b/internal/platform/implementation/BUILD).
2. Add an owned native helper process per supported host, using the SDK's [C API](https://github.com/google/nearby/blob/a2ba4a485152f4ea648e56ab09d4a1a27311487b/connections/c/nc.h): create/close service, start/stop advertising/discovery, request/accept/reject connection, send/cancel payload and disconnect. Set `NC_COMMON_OPTIONS.allowed_mediums` explicitly to the tested offline media and retain the current service ID.
3. Reuse the bounded JSON-line process contract used on Mac, with a version/revision handshake, endpoint validation, watchdog deadlines and terminal send delivery acknowledgement. Keep native diagnostics out of profile/canvas state. A JVM process adapter must report unsupported when its host binary or radio capability is absent.
4. Register the additional JVM implementation only after native builds and hardware interoperability pass. The application repositories and document protocol remain shared Kotlin; no platform helper receives authority to bypass invitations or forge actor IDs.

The upstream [C build targets](https://github.com/google/nearby/blob/a2ba4a485152f4ea648e56ab09d4a1a27311487b/connections/c/BUILD) include `nc_windows`, but refer to platform/toolchain and internal-tree dependencies. They are build-integration starting points, not a verified standalone command for this checkout. A Windows host/toolchain and Linux host/radio are required for native build/runtime acceptance; this Mac session cannot establish those properties. A separate custom BLE protocol would require changes to every participating native adapter and an explicit compatibility/version plan, rather than pretending to implement Google's wire protocol.

The web platform and its proposed guest mode were retired at the entrant’s request on November 28, 2026. Native interoperability remains the scope of this design.

## Acceptance gates before changing capability claims

- Build/package on each claimed destination OS from a fresh checkout; retain exact SDK/toolchain versions and bundled native license notices.
- With internet and shared-network paths unavailable, discover actual names/photos, decline an invitation, confirm no canvas disclosure, then accept.
- Verify bidirectional ink and object changes, independent cameras, measured gesture lag, explicit file download/cancellation/retry and photo annotation/export.
- Verify private game clues per recipient, turn-tagged recovery, disconnect/reconnect, native helper teardown and archive reopening.
- Run a sustained three-device session on the intended radio path. Record host OS, hardware, radio settings and observations. Protocol doubles and permission mocks are separate automated evidence.

Until these gates pass, the existing unsupported capability states remain accurate.


## Implemented native transport groundwork — November 28, 2026

These components are implementation work, deliberately not registered as a supported `NearbyTransport`:

- `shared/src/commonMain/.../nearby/gatt/WeavePacket.kt` and `WeavePacketAssembler.kt` implement the
  pinned Apple's actual Weave control/data headers, big-endian negotiation fields, modulo-eight
  counters and bounded record reassembly. Malformed/order/budget failures close the receive lane.
  The caller must close a partial lane on timeout or disconnect. The record cap is 64 KiB; packet
  sizes are 20–509 bytes. This is an additional local resource budget, not an upstream throughput claim.
- [The Windows/Linux IO helper](nearby-gatt/README.md) uses the actual Bleak WinRT/BlueZ clients,
  requires an explicit radio-enabling command, scopes characteristics to the chosen service, and
  exchanges bounded raw GATT packets over its process pipe. Its probe is radio-free. It is an isolated
  development helper with a separately installed pinned dependency, not a packaged desktop adapter.

The existing Apple socket service is FEF3 (`0000fef3-0000-1000-8000-00805f9b34fb`), with write UUID
`00000100-0004-1000-8000-001a11000101` and notification UUID
`00000100-0004-1000-8000-001a11000102`. These constants were verified in the pinned source's
`ble_medium.mm` and `GNSUtils.m`. GATT access alone does not provide Huddle peer discovery.

### Remaining native integration, in order

1. Negotiate the Weave socket and preserve its ordered counters per connection. Add the SDK's actual
   service-hash introduction/prefix records (`GNCMBleConnection.m`/`GNCMBleUtils.m`), with upstream
   vectors and resource limits. The new packet codec alone does not implement this connection state.
2. Connect that socket to the complete Nearby secure connection/payload core. Windows needs a
   standalone core build; Linux also needs discovery/advertising and a platform backend. Do not put
   raw application bytes onto the GATT link.
3. Map validated secure SDK callbacks into the existing `NearbyTransport` profile/endpoint boundary.
   Preserve delivery completion rather than treating an ATT write as delivered canvas data. Keep native
   discovery lifecycle explicit, with normal separate activity consent.
4. Package the supported native dependencies and notices, then test physical Windows/Linux clients
   with current native Huddle peers, internet off and no shared Wi-Fi. Only after those checks should
   DI/capability reporting be enabled.

Nine common packet tests pass on JVM. Thirteen Python tests exercise the helper's actual session
coordinator with a fake OS client. They cover bounds, ordering, buffer ownership, cancellation, EOF,
overflow and ATT response backpressure; they do not establish pairing, radio permissions, secure
Nearby handshake or hardware interoperability. The native contest item remains in progress.
Production unsupported states and existing native SDK pins remain unchanged.

During this work, the main implementation chat marked browser work cancelled at the entrant's request
and removed the web targets and browser source, including an experimental GATT client. Before removal,
nine packet tests and five GATT IO tests passed on each browser backend in Chromium. Those are historical
checks of the removed source, not tests available in the retained native checkout. No browser support
is claimed or reintroduced here.
