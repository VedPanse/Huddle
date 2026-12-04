# Nearby transport portability

Huddle uses Bluetooth for nearby sessions. Android uses Google Play services Nearby Connections. macOS and physical iOS devices use the pinned Google Nearby Swift SDK. Windows and Linux have a desktop helper that speaks the BLE protocol used by these adapters. Physical Windows/Linux interoperability is still under test. The iOS simulator supports local editing. Browser participation was retired.

## Desktop connection

The Windows helper uses WinRT. The Linux helper uses BlueZ over the system D-Bus. Both advertise and scan for Huddle's cluster endpoint, negotiate a Weave GATT stream, and exchange a service-hash introduction before starting a Nearby session. The socket negotiates the smaller packet size offered by the two radios, up to 509 bytes, with a 20-byte fallback. Application records can span many packets.

The pinned Google Windows BLE socket has unfinished stream operations and the upstream Linux backend lacks the radio implementation. Huddle supplies those operations and uses Google's UKEY2 implementation to establish the encrypted D2D channel. The JVM transport uses the same bounded process protocol on all three desktop systems. Shared Kotlin owns profile checks, activity invitations, admission, editing and persistence. [Pinned Windows socket](https://github.com/google/nearby/blob/a2ba4a485152f4ea648e56ab09d4a1a27311487b/internal/platform/implementation/windows/ble_socket.cc) · [Desktop helper](nearby-gatt/README.md)

A successful desktop send requires a matching payload acknowledgment or a matching encrypted keepalive reply sent after the terminal payload record. The pinned Apple endpoint reader dispatches these records in order. This confirms progress through the remote transport. Canvas acceptance still requires the shared protocol's canonical reply.

## Validation

The desktop advertisement passed the pinned Nearby C++ header and cluster parsers. The Java UKEY2 peer exchanged encrypted records with Google's C++ peer as both initiator and responder. Automated tests connect two desktop helpers over an in-memory GATT link, approve a profile connection and deliver application bytes after scanning stops. On Ubuntu 24.04 ARM64, two virtual Bluetooth controllers running through the Linux kernel and BlueZ 5.72 and 5.84 exchanged encrypted payloads in both directions with IP networking disabled. Two production Linux app instances discovered each other with IP disabled. The guest declined one invitation and accepted the next. Both users drew on the same canvas, saw each other's strokes and the host exported the result through the native file chooser. The ARM64 Debian installer was also built and installed. Earlier BlueZ 5.84 runs intermittently timed out while reading the advertisement slot. Three consecutive runs passed after the connection handoff change. Physical timing and discovery reliability remain open. CI includes a radio-free launch check of the packaged Windows and Linux executables. The Apple device record is in [IOS_NEARBY.md](IOS_NEARBY.md).

## Physical acceptance still open

- Build/package on each claimed destination OS from a fresh checkout; retain exact SDK/toolchain versions and bundled native license notices.
- With internet and shared-network paths unavailable, discover actual names/photos, decline an invitation, confirm no canvas disclosure, then accept.
- Verify bidirectional ink and object changes, independent cameras, measured gesture lag, explicit file download/cancellation/retry and photo annotation/export.
- Verify private game clues per recipient, turn-tagged recovery, disconnect/reconnect, native helper teardown and archive reopening.
- Run a sustained three-device session on the intended radio path. Record host OS, hardware, radio settings and observations. Protocol doubles and permission mocks are separate automated evidence.
