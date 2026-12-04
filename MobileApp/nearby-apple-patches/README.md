# Apple BLE GATT connection deadline

This is a tracked, SHA-checked overlay for Google's Nearby SDK at
`a2ba4a485152f4ea648e56ab09d4a1a27311487b`. It changes the same Apple implementation
on iPhone and macOS. It does not change the SDK revision, BLE-only medium selection,
application protocol, permission behavior, or any Nearby feature flag.

## Problem and scope

Discovery must connect to a BLE GATT advertisement server before Nearby can report
an endpoint to Huddle. The pinned Apple adapter has two different deadlines:

- `ble_medium.mm::ConnectToGattServer` gives its synchronous caller 12 seconds. On
  expiry it returns failure, but does not cancel the pending Core Bluetooth request.
- `GNCBLEMedium.m::connectToGATTServerForPeripheral` has a native per-peripheral
  deadline of 10 seconds with callback and cancellation cleanup. Upstream only
  installs it when `bleL2capEnabled` is true. That flag defaults to false.

A failed connection can consequently remain pending below Huddle's `Found` event.
A retry replaces its old completion handler, but has no bounded native cleanup in
this default configuration. Our phone log showed 12-second GATT timeouts followed
by generic native errors on retries. That evidence locates the failure before
public profile exchange; it does not, by itself, identify the advertising device.

The production hunk makes the existing native GATT deadline unconditional. It
preserves the upstream timeout value, serialized native queue, exact peripheral
correlation, queued reconnect behavior, and active-link ownership checks. It does
not enable L2CAP or change how successfully established data channels operate.

## Timer ownership audit

All paths below exist at the pinned revision. The overlay changes installation
only; it keeps the existing invalidation and callback guards.

| Transition | Existing native action retained by the patch |
| --- | --- |
| New GATT attempt | Cancel the previous timer for this peripheral before installing its replacement. |
| Waiting behind an in-flight local disconnect | Install a deadline for the exact queued attempt; its timeout checks object identity before removing it. |
| Successful connection | `didConnectPeripheral` cancels the GATT timer before completing the request and retaining the active client. |
| Failed connection | `didFailToConnectPeripheral` cancels GATT and L2CAP timers before failing/removing pending callbacks. |
| Remote disconnect | `handleDisconnectionForIdentifier` cancels the old timer and clears the old request. |
| Local disconnect with a queued replacement | Preserve the replacement's timer while completing the old disconnect; reconnect using that queued attempt. |
| Late connection during local cancellation | Ignore the callback while cancellation is in flight; do not cancel the queued replacement's deadline. |
| Radio powered off, unauthorized or resetting | `handleCentralManagerUnavailable` cancels all timers and fails/clears retained attempts. |
| Medium stop | `stop` executes `cancelAllConnectionTimeouts` on the native queue. |
| Native deadline expires | Remove its timer and callbacks; cancel the underlying peripheral connection only when no other active GATT/L2CAP claim owns it. |

A successful connection therefore has no remaining deadline that can disconnect
it later. An unrelated endpoint or an independently retained active link is not
cancelled by this timeout.

## Reproducible application

`manifest.json` contains the exact upstream revision, patch SHA-256, and both the
upstream and patched SHA-256 of each affected file. The single patch also carries
native XCTest regressions. A preparer must:

1. Resolve the configured SDK and verify its Git HEAD against the manifest.
2. Verify the patch digest and every affected source digest.
3. Accept an entirely upstream tree or an entirely patched tree. Reject mixed or
   unknown file states; never reset a developer's checkout to make verification pass.
4. For an upstream tree, run `git apply --check`, apply the tracked patch, and verify
   all patched digests. For an already-patched tree, verify and return without edits.
5. Fail the build if preparation or verification fails.

This is a reproducible build overlay, rather than an unrecorded dependency-cache
edit. A fresh checkout or package cache reset must receive the same overlay. The
repository's preparer and native build entry points own integration; this folder
does not alter Xcode, SwiftPM, or Gradle configuration.

For Mac, resolve → prepare → build. For command-line iOS builds, explicitly resolve
and prepare before invoking the actual build. A shared scheme BuildAction pre-action
can check/prepare an already resolved checkout before compilation. An app target
Run Script is insufficient: dependency targets may compile first. Apple documents
pre-actions before their scheme action, but does not guarantee that these scripts
run before package resolution or build planning. Therefore a pre-action must not
be the only first-checkout bootstrap mechanism. See [Apple's scheme documentation](https://developer.apple.com/documentation/xcode/customizing-the-build-schemes-for-a-project).

Full local vendoring is unnecessary for this overlay. If local package references
become necessary, the current source working tree is approximately 137 MB,
including 114 MB of third-party sources; the roughly 588 MB `.git` directory is not
needed in a source export. Keep generated vendor sources outside version control,
populate the four pinned Git submodules, and preserve all upstream licenses. The
tracked patch and manifest themselves are only about 11 KB.

## Verification

Run the radio-free verifier with either an upstream or correctly patched checkout:

```sh
python3 MobileApp/nearby-apple-patches/tests/test_patch.py --sdk-root /absolute/path/to/nearby
```

It copies only the affected files into a temporary directory, applies/reverses the
patch there, checks every digest, and verifies timer installation/invalidation
contracts. Separate temporary Git fixtures exercise the real repository preparer:
idempotence, check-only operation, revision/digest rejection, and refusal to repair
partial or locally edited source. It never modifies the supplied SDK checkout or
invokes a compiler.

The native XCTest hunks run existing timeout, success, disconnect and radio-reset
checks with L2CAP both disabled and enabled. They also add a failed-connection check
that waits past the old timer deadline and asserts one completion, no subsequent
native cancellation, and no retained timer. These tests use upstream fake central
managers and peripherals, not Bluetooth hardware. They belong to the SDK's native
`GNCBLEMediumTest` harness; the ordinary Swift package build does not execute them.
Python source-contract verification does not substitute for compiling and running
those XCTest regressions or for the physical discovery retest.

## Diagnostic privacy

Do not retain raw SDK output as application diagnostics: startup logs may include
profile announcement bytes. To associate a pre-`Found` failure with Huddle, correlate
an ephemeral outgoing advertisement-header hash with the incoming failed-header
hash and timing. The header hash incorporates fresh random bytes; it cannot be
reconstructed from a public profile ID. It must never become an identity or an
admission credential. The public Swift SDK does not expose that outgoing hash, so
any future diagnostic bridge must explicitly emit only the bounded hash, session
generation, stage, outcome and timing—discarding native endpoint IDs, profile data,
and payload bytes before logging. This timeout patch does not add such logging.

Upstream sources and modifications retain Google's Apache-2.0 licensing. The
original license headers remain in the patched files; see the [pinned SDK license](https://github.com/google/nearby/blob/a2ba4a485152f4ea648e56ab09d4a1a27311487b/LICENSE).

## Opt-in Weave packet-size diagnostics

`0002-weave-packet-metrics.patch` and `metrics-manifest.json` add observational
diagnostics to the legacy Apple BLE socket path at the same pinned revision. The
three affected files are disjoint from the GATT timeout overlay. Each manifest
therefore verifies its own exact upstream or patched bytes; apply both in sequence
without resetting the checkout:

```sh
python3 MobileApp/scripts/prepare_nearby_apple_sdk.py --checkout /absolute/path/to/nearby
python3 MobileApp/scripts/prepare_nearby_apple_sdk.py --checkout /absolute/path/to/nearby --manifest MobileApp/nearby-apple-patches/metrics-manifest.json
```

The native Mac helper and iOS app must receive the explicit environment variable
`HUDDLE_BLE_PACKET_METRICS=1` to emit these metrics. With the flag absent or any
other value, the overlay emits nothing. It changes no packet size, handshake,
callback, deadline, feature flag, or delivery semantics. All original source bytes
remain unchanged outside the marked diagnostic additions.

The output is restricted to fixed roles, fixed phases, and integer byte limits:

```text
huddle_weave role=peripheral phase=negotiated offered_bytes=0 negotiated_bytes=185 current_bytes=185
huddle_weave role=central phase=negotiated offered_bytes=185 negotiated_bytes=185 current_bytes=512
huddle_weave role=peripheral phase=first_data negotiated_bytes=185 current_bytes=185
```

Numbers above are illustrative. The overlay logs the selected Weave size during
each socket negotiation, then the first connected send, then at most one later
send if the current OS limit differs from the first send. That last line uses
`phase=current_limit_changed`. It does not log every packet. No endpoint, address,
profile, arbitrary error string, payload, or document content enters these lines.
Do not forward unfiltered upstream SDK stderr with them.

`negotiated_bytes` is the actual retained Weave packet size. For the peripheral,
`current_bytes` is `CBCentral.maximumUpdateValueLength`; for the central it is
`CBPeripheral.maximumWriteValueLengthForType:CBCharacteristicWriteWithResponse`.
The latter may allow long writes and is not, by itself, proof of the notification
MTU. A peripheral that negotiates 20 and later reports a larger current limit
would establish that its retained Weave size is stale. A first size of 20 alone,
or a central write limit larger than the agreed size, does not establish that bug.
Neither observation authorizes unilateral resizing: both peers must agree on
the packet size before a negotiation change can be safe.

Run the independent, radio-free metrics verifier against either supported source
state:

```sh
python3 MobileApp/nearby-apple-patches/tests/test_packet_metrics_patch.py --sdk-root /absolute/path/to/nearby
```

It checks exact hashes, reversibility, byte-for-byte preservation of all upstream
code outside the diagnostic blocks, fixed sanitized formats, the log bound, and
real preparer rejection/idempotence in temporary Git fixtures. The supplied SDK
checkout is only read. These checks do not compile native code or measure hardware
throughput.

The iOS scheme also applies `quiet-ios-manifest.json`. It disables the three Core Bluetooth background alert options when opening a BLE socket so switching apps does not request that the user reopen Huddle. Other connection options pass through.

## Compare GATT and LE credit-based channels on physical devices

The debug SDK overlay in `channel-trial-manifest.json` reads one launch variable when the encrypted Nearby transport is first initialized. Set `HUDDLE_BLE_CHANNEL_TRIAL=baseline` to measure the regular Bluetooth path. Set it to `candidate` to allow the pinned SDK to advertise its L2CAP service multiplexor and try a Bluetooth LE credit-based channel (CoC) when a peer advertises one. Omitting the variable preserves the pinned SDK defaults. The override only selects the Bluetooth flag. On a fresh connection the SDK also listens on GATT and tries its regular BLE connection if opening the candidate channel fails. This experiment does not switch an existing session between sockets.

1. Use matching debug Huddle builds. Set Wi-Fi and cellular data off in Settings, leave Bluetooth on and finish any active canvas before relaunching. Start with exactly two devices. On the Mac, after quitting Huddle, run `open --env APP_DEBUG=true --env HUDDLE_BLE_CHANNEL_TRIAL=baseline --stderr /tmp/huddle-baseline-mac.log /Applications/Huddle.app`. On a paired iPhone or iPad, launch a fresh process via `xcrun devicectl device process launch --device DEVICE --environment-variables '{"HUDDLE_BLE_CHANNEL_TRIAL":"baseline"}' --console com.kotlinfoundation.koko` and capture its output. Repeat with `candidate` on both Apple devices and separate output files. Wireless debugging may be unavailable with Wi-Fi disabled; use USB for captures in that case.
2. Check **both** log markers. `huddle_channel trial=candidate` confirms the flag was applied. `huddle_channel encrypted=l2cap` confirms the actual encrypted endpoint used the candidate socket. `huddle_channel encrypted=gatt` in a candidate run is a fallback and belongs in the GATT results. A missing marker is inconclusive. No peer identifiers are in these records, so keep each trial pair isolated while identifying its transport.
3. Test Mac–iPad, Mac–iPhone and physical Android–Apple, with each peer inviting and drawing in turn. Android uses its installed Google Play Services Nearby provider. Its public Connections API offers no equivalent CoC trial switch; the encrypted-channel marker on the Apple peer establishes which transport that pair negotiated. Android before API 29 stays in fallback acceptance. Include one baseline–candidate pair to verify discovery/admission, drawing and recovery on fallback.
4. Repeat the same one-minute handwriting workload per pair, then two simultaneous writers, a photo transfer and disconnect/rejoin. Log first-mark p95 on each remote display with synchronized capture or shared video, final catch-up time, terminal-payload bytes per second, queue age, and equality of final saved drawings. Include host, direction, hardware, OS and provider versions. Repeat in a mixed three-device room after completing pairwise trials. Keep the production default until physical cross-platform runs meet the agreed latency targets and preserve fallback.

For a local numerical comparison, run `python3 MobileApp/scripts/compare_ble_channel_runs.py BASELINE_LOG CANDIDATE_LOG`. Capture the same interval and workload per process. The script reports the observed socket(s), terminal frame bytes per second over the cumulative-counter window, peak sampled queue depth and sampled per-message dispatch waits. Frames include protocol traffic. Measure cross-device first ink and final convergence separately; these local queue measurements have no cross-device clock assumption.

## Close a backpressured Apple GATT socket

The socket-close overlay follows the Weave metrics overlay on both Apple platforms. In the iPad trace, Core Bluetooth kept rejecting the final disconnect indication after a peer left. The pinned SDK waited for this indication before removing its socket. Its two-second native deallocation assertion then terminated Huddle.

The overlay sends the final indication on a best-effort basis, retires the local socket immediately, and completes blocked writes with a disconnection error. Socket writes and close run on the owner’s serial queue. A delayed handshake confirmation must still refer to the active socket for that central. The native leak assertion stays enabled.

Run `MobileApp/nearby-apple-patches/tests/test_socket_close.sh` on macOS after the helper has built. It compiles the pinned Weave implementations with a fake peripheral that refuses indications, exercises immediate same-peer reconnection and checks that the retired socket is released. To repeat on hardware, have a participant leave a busy three-device canvas while the others draw, wait beyond the two-second watchdog window, then rejoin and check delivery in both directions.
