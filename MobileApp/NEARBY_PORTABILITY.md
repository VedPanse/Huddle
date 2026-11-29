# Nearby transport portability

Reviewed November 28, 2026 against Huddle and Google Nearby revision `a2ba4a485152f4ea648e56ab09d4a1a27311487b`. This is an implementation design and acceptance record. Windows, Linux and browser nearby adapters are **not implemented or enabled** by this review.

## Current boundary and evidence

`NearbyTransport` exposes advertising/discovery, native connection approval, bounded byte delivery and lifecycle events. Shared Kotlin independently performs public-profile validation, activity invitation/admission, endpoint-derived actor binding, replay/credential checks and document synchronization. New adapters must use the same service ID and payload limits and must not admit a peer merely because a radio or profile channel connects.

| Host | Available implementation | Evidence and remaining dependency |
| --- | --- | --- |
| Android | Google Play services Nearby Connections | Existing application adapter; physical Mac interoperability remains an acceptance test |
| macOS | Pinned Google Nearby Swift SDK, explicit BLE-only helper | Helper/source/package checks; existing user-observed iPhone drawing is recorded in `IOS_NEARBY.md` |
| Physical iPhone | Same SDK revision, explicit BLE-only in-process adapter | User-observed discovery/admission/drawing; sustained media/recovery tests remain |
| Windows | SDK advertising/scanning and other transports exist; required BLE socket stream is unfinished at this pin | Complete and test the missing native BLE byte channel before adding a JVM bridge |
| Linux | Connections core can build, but the upstream Linux radio backend is absent | Implement or obtain a compatible native medium; building the core does not provide a radio adapter |
| Browser | Web Bluetooth can request a remote GATT peripheral in supported browsers | Requires an explicit chooser and a separately implemented compatible native peripheral service; no existing Huddle web adapter |

The upstream [Connections README](https://github.com/google/nearby/blob/a2ba4a485152f4ea648e56ab09d4a1a27311487b/connections/README.md) distinguishes core builds from implemented media and explicitly records the Linux gap. Its Apple medium table is older than the actual Swift BLE implementation used by Huddle, so it is insufficient evidence on its own. The source checkout's revision was verified directly.

In the pinned Windows [BLE socket source](https://github.com/google/nearby/blob/a2ba4a485152f4ea648e56ab09d4a1a27311487b/internal/platform/implementation/windows/ble_socket.cc), `Connect()` returns false and stream reads/writes return IO errors. The [Windows medium](https://github.com/google/nearby/blob/a2ba4a485152f4ea648e56ab09d4a1a27311487b/internal/platform/implementation/windows/ble.cc) delegates connection establishment to that socket. Wrapping this implementation would expose discovery without a working Huddle drawing channel. Enabling Wi-Fi LAN or relying on an Android hotspot would change the product requirement.

## Native adapter design

The following is the proposed integration after a working native medium exists:

1. Keep the SDK pinned and implement/test the missing Windows BLE socket and server socket paths, including peer-compatible framing, cancellation, teardown and backpressure. Linux needs a real OS-backed medium implementing the Nearby platform API; the default `g3` implementation must not be presented as a Linux Bluetooth backend. The relevant upstream selection is in [the platform BUILD file](https://github.com/google/nearby/blob/a2ba4a485152f4ea648e56ab09d4a1a27311487b/internal/platform/implementation/BUILD).
2. Add an owned native helper process per supported host, using the SDK's [C API](https://github.com/google/nearby/blob/a2ba4a485152f4ea648e56ab09d4a1a27311487b/connections/c/nc.h): create/close service, start/stop advertising/discovery, request/accept/reject connection, send/cancel payload and disconnect. Set `NC_COMMON_OPTIONS.allowed_mediums` explicitly to the tested offline media and retain the current service ID.
3. Reuse the bounded JSON-line process contract used on Mac, with a version/revision handshake, endpoint validation, watchdog deadlines and terminal send delivery acknowledgement. Keep native diagnostics out of profile/canvas state. A JVM process adapter must report unsupported when its host binary or radio capability is absent.
4. Register the additional JVM implementation only after native builds and hardware interoperability pass. The application repositories and document protocol remain shared Kotlin; no platform helper receives authority to bypass invitations or forge actor IDs.

The upstream [C build targets](https://github.com/google/nearby/blob/a2ba4a485152f4ea648e56ab09d4a1a27311487b/connections/c/BUILD) include `nc_windows`, but refer to platform/toolchain and internal-tree dependencies. They are build-integration starting points, not a verified standalone command for this checkout. A Windows host/toolchain and Linux host/radio are required for native build/runtime acceptance; this Mac session cannot establish those properties. A separate custom BLE protocol would require changes to every participating native adapter and an explicit compatibility/version plan, rather than pretending to implement Google's wire protocol.

## Browser participation design

The current [Chrome Web Bluetooth guide](https://developer.chrome.com/docs/capabilities/bluetooth) documents a secure-context, user-gesture device chooser and a central-to-remote-GATT-server model. That interface does not provide Huddle's automatic browser profile advertising on app launch. The [Web Bluetooth specification](https://webbluetoothcg.github.io/web-bluetooth/) exposes remote GATT objects; a browser PWA installation does not add a native Nearby SDK or a peripheral advertiser.

A feasible future **explicit browser-to-native-host mode** would need:

- A native Huddle peripheral service dedicated to browser guests, with a documented service/characteristic schema, bounded chunks and real delivery acknowledgement. This service does not exist in the current adapters.
- An explicit browser Connect action invoking the system chooser. After connection, exchange deliberately chosen profiles, then require the normal separate activity invitation and acceptance. This narrower interaction must be described honestly; it cannot silently replace the automatic nearby-person experience.
- An authenticated, encrypted session design suitable for the custom GATT link, with user-verifiable pairing where necessary. Existing HDL3 document messages do not by themselves replace the native SDK's connection security. No private clue, document snapshot or file bytes may be published before admission.
- A native host that routes each guest through its own bound endpoint/actor and recipient-specific game projection. Cancellation, reconnect credentials, generation checks, transport backpressure and transfer/cache budgets must survive that route.
- A tested browser/OS support matrix and capability detection. Unsupported browsers retain private local canvases. A cached app shell supplies offline loading, not nearby connectivity.

This design uses direct Bluetooth and needs no shared network, but requires substantial native and browser implementation plus physical tests. WebRTC with a cloud signaling server, a same-LAN web server, fabricated peers and unverified generic-GATT compatibility are not substitutes.

## Acceptance gates before changing capability claims

- Build/package on each claimed destination OS from a fresh checkout; retain exact SDK/toolchain versions and bundled native license notices.
- With internet and shared-network paths unavailable, discover actual names/photos, decline an invitation, confirm no canvas disclosure, then accept.
- Verify bidirectional ink and object changes, independent cameras, measured gesture lag, explicit file download/cancellation/retry and photo annotation/export.
- Verify private game clues per recipient, turn-tagged recovery, disconnect/reconnect, helper/browser teardown and archive reopening.
- Run a sustained three-device session on the intended radio path. Record host OS, hardware, radio settings and observations. Protocol doubles and a browser permission mock are separate automated evidence.

Until these gates pass, the existing unsupported capability states remain accurate.
