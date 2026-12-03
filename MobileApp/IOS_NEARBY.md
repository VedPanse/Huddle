# iPhone nearby sharing

## December 2 HDL9 reconnect retest

Matching HDL9 builds were installed on Mac, iPad and iPhone. On a restarted saved canvas, two iPad strokes sent through Device Hub with a 5.5-second pause appeared on Mac. Both devices stayed on the canvas without a warning. After the Mac host chose Leave, the iPad returned to Nearby, displayed the Mac and showed no interruption banner. Sustained physical Pencil input and iPhone participation remain separate checks.

Huddle's physical iPhone adapter uses Google Nearby Connections over Bluetooth LE, matching the packaged Mac helper's `.cluster` strategy, `HDL4` application announcements and unchanged native framing and service identifier. Advertising, discovery and outgoing connection requests explicitly select only `.ble`. There is no LAN, Wi-Fi Direct, WebRTC or internet fallback. This is a public Nearby SDK implementation, not Apple's proprietary AirDrop protocol.

Both Apple targets pin Nearby to `a2ba4a485152f4ea648e56ab09d4a1a27311487b`. Xcode resolves the `NearbyConnections` product and its transitive cryptography dependencies; those packages do not add Firebase application initialization or cloud calls.

## Run on iPhone

1. Open `iosApp/iosApp.xcodeproj` in Xcode and select the `iosApp` scheme.
2. Connect a physical iPhone, unlock it with its passcode, trust the Mac and enable Developer Mode when requested by iOS. Select that phone as the run destination and your development team under Signing & Capabilities. Keep the existing `com.kotlinfoundation.koko` bundle identifier so saved data is retained.
3. Run. The normal build phase builds the shared Kotlin framework and bundles local resources. First use opens profile setup; subsequent launches use the saved identity and open Nearby. Confirm a name and Orbital color on first use, then allow Huddle's Bluetooth request.
4. Open the packaged Mac Huddle app and save its profile if this is its first use. Allow Bluetooth in macOS System Settings if requested. Keep Bluetooth enabled and both apps visible in the foreground.

The purpose string is `NSBluetoothAlwaysUsageDescription`. BLE-only foreground operation requests no location, local-network or Wi-Fi entitlement. Denial provides the existing Settings recovery action. Bluetooth off, unavailable or restarting is reported as an error rather than a silent successful discovery. No radios start during application initialization or profile setup.

The iOS simulator deliberately reports nearby sharing as unsupported. It can render the shared UI but cannot test this physical Bluetooth path. A locked phone can also prevent Xcode from mounting its developer image; unlock with the passcode and retry the device operation.

## Offline acceptance test

These checks require real hardware and are not established by compilation or fake-driver tests.

1. Disable Wi-Fi in **iPhone Settings**, disable Mac Wi-Fi, and disconnect any Ethernet/tethered internet. Keep Bluetooth enabled. Control Center's Wi-Fi button alone is not the test setup. Do this after the build and installation; dependency downloads require internet during development.
2. Confirm both profiles with distinct names/colors. They should appear in each other's nearby rail. Record discovery time and the exact hardware/OS versions.
3. On Mac, tap the iPhone: its invitation must appear before Create huddle is used. Decline first; no canvas/archive is granted. Invite again and accept: iPhone shows Shared Studio waiting while Mac remains on Nearby. Mac chooses Create huddle, then New huddle or a compatible past board; iPhone enters that canvas automatically. Repeat with iPhone inviting and Mac waiting, including acceptance after the host has already opened a board.
4. Draw several strokes in both directions, change colors, add text/shapes and move objects. Verify the accepted canvas converges while each device keeps its own pan/zoom. Repeat with iPhone hosting.
5. Briefly disable Bluetooth on the client. Editing must pause after disconnection. Restore Bluetooth, foreground both apps and use Reconnect; the authoritative board must return without duplicate changes.
6. Leave normally and reopen the locally saved huddle on each device. It opens read-only without rejoining. Restart both apps and confirm profile setup preserves identity and saved work.

Do not claim physical interoperability, latency, range, background operation or group performance beyond the recorded evidence. Bluetooth LE is the current data path; large boards/assets can be slow. The initial transport change did not implement iOS media. The later parity pass supplies bounded photo/profile codecs and populated-file PNG/file export staging, with nine simulator tests. Subsequent physical picker/save/cancel/overwrite results are recorded below; the current remaining acceptance is in `../CONTEST_TODO.md`.

## Boundaries

Swift owns SDK and Core Bluetooth lifecycle; shared Kotlin owns public profile exchange, invitation consent, admitted actor identity, canvas ordering/snapshots, game privacy and persistence. Approving a native profile connection never admits someone to an activity.

The Kotlin callback adapter serializes lifecycle commands and send dispatch, enforces deadlines, clones mutable byte buffers and bounds pending events to 64. Up to sixteen sends await independently correlated terminal delivery receipts outside that command lane, so one peer does not block another peer's dispatch. Overflow or malformed callbacks closes the native session and reports failure/disconnections. A transport failure is an ordinary operation error, preserving the event collector so it can finish disconnect recovery; genuine coroutine cancellation remains cancellation. iPhone send completion still waits for actual payload delivery, so the common conflated preview/presence channels can replace stale updates while the radio is busy.

Foreground discovery retries incomplete public-profile connections while retaining continuous native
scanning. Outbound attempt tokens prevent late callbacks from clearing a newer incoming connection.
Automatic periodic scan restarts were removed after inspecting the pinned SDK's client/cache replacement.
Four-device protocol regressions and an
unsigned generic-iOS compile pass do not establish physical iPad/iPhone/Android/Mac reliability.

The approved application-level A-style permission alert now uses public UIKit UIAlertController in
dark appearance, with documented system controls. Its Allow action requests real OS authorization;
Settings opens the documented app-settings URL for a prior denial. Not now keeps local work available.
The presenter waits briefly for the foreground view to attach, handles cancellation and does not
retain callback cycles. Recomposition does not reopen the same unresolved alert. Non-blocking status
uses the shared C-style notice with blue capsule actions; OS permission sheets keep their own controls.

The iPhone driver limits endpoints to 128, native messages to 24 KiB, announcements to 120 bytes and outgoing native transfers to 64 plus one waiting send. It observes Bluetooth state independently because the pinned SDK's advertisement completion alone does not prove the radio is powered on. Discovery stops with foreground visibility; active channels are handled separately. No Bluetooth background modes are enabled.

Live previews contain at most 16 sampled points and 2 KiB and are sent at most five times per second. Their normalized coordinates are rounded to 0.001; completed canonical strokes retain all original points and precision. Clear messages bypass preview throttling. Hosts bound relayed previews and derive their author from the admitted endpoint. Presence is limited to two updates per second, with unchanged updates suppressed for five seconds; unchanged lease maps are not repeatedly broadcast.

Successful native enqueue does not prove delivery. A failed/canceled byte transfer disconnects its active endpoint, pausing edits and allowing the existing reconnect/snapshot path to restore canonical state. Delayed callbacks are checked against their original manager/generation. Closing the driver releases approval callbacks, delegates, pending commands and native resources.

## Physical observations

The signed app was installed and launched on an iPhone 17 Pro Max. The phone saw the Mac's profile, the Mac saw the phone's chosen profile, and an iPhone-hosted invitation was accepted on Mac. The user confirmed that an iPhone stroke appeared correctly on Mac. The first performance test was poor: a curve drawn over about three seconds replayed over about twelve seconds. This prompted preview byte/rate limits and delivery backpressure.

After the corrected apps were installed/reopened, the user reported the Mac was nearly in sync, less than one second behind. That retest was requested with iPhone Wi-Fi and mobile data off and Bluetooth on; radio settings were not independently inspected. The Mac's live canvas showed the new phone strokes and presence. This is a qualitative hardware result, not an instrumented latency/frame-rate benchmark. Full bidirectional visual, reconnection, range and sustained-session checks remain open.

## Physical media acceptance — November 28, 2026

The updated signed app ran on the connected iPhone 17 Pro Max with iOS 27.2.1. The Mac ran macOS 27.2.1 (26B131). The user selected a local profile photo and sent an invitation; its identity and the admitted shared canvas were observed on Mac.

Through DeviceHub, the physical iPhone's native Files picker was observed in portrait and landscape. Cancel produced the cancelled state, explicit retry reopened the picker, and a 151-byte test file was saved under **On My iPhone**. Reopening the picker showed the file and its size; overwrite required the native Replace prompt. A separate 31,863-byte PNG file card was explicitly saved locally. Mac save/cancel/retry/overwrite also passed, and the written test file matched its original bytes and SHA-256 exactly.

The same photo already chosen for the public profile was imported through the iPhone's Photos picker, annotated on iPhone and observed with its ink on Mac. Whole-canvas PNG export opened the native Files picker and produced a visible 412 KB artifact under **On My iPhone**. After leaving, updating/restarting the iPhone and restarting Mac from a fresh-checkout package, both reopened the accepted six-object archive read-only with its durable photo and ink intact.

The user initially reported a success card with no picker or resulting file. Subsequent tests, including the first save after another fresh launch, displayed the picker and saved successfully. Its original cause was not established. The saver now rejects callbacks that identify its own source/staging file or an invalid destination. Six selected native destination tests pass. A crash introduced by direct native vararg diagnostic formatting was identified from the iPhone crash report, replaced with the existing logger, and the corrected signed app passed the physical first-save/Replace test.

These media runs did not independently verify radio/network settings or measure latency. Automated Mac drag synthesis produced dots rather than a continuous curve; a dedicated mouse-input regression checks the application's held-pointer path separately. Physical Android, three-device gameplay/recovery, range and instrumented performance acceptance remain open. Personal photos and device logs are not bundled in the repository.

## Shared Studio navigation acceptance — November 29, 2026

Both applications were updated to `HDL4`, retaining saved names, colors and profile IDs. Device Hub
and Mac accessibility observations confirm that tapping the Mac on iPhone delivers an invitation
before Create huddle. Accepting puts Mac in Shared Studio with a waiting caption and Leave room,
while iPhone stays on Nearby and then its board chooser. New huddle opens the canvas on Mac
automatically; the received board becomes editable after its snapshot arrives.

The reverse direction also passed: Mac invited immediately, iPhone accepted into the waiting room,
and clicking a past-board card on Mac automatically opened its restored drawing on iPhone. A phone
drawing mark was delivered to Mac, saved with the accepted group and restored through that restart.
The user confirmed that a continuous physical Mac stroke draws smoothly and appears on iPhone.
The new shared regression suite covers late acceptance after opening, larger historical groups,
consent denial, cancellation, obsolete requests and exclusion of unopened studios from archives.

These were foreground navigation and interoperability checks. Wi-Fi/radio settings were not
disabled or independently verified, and no latency/range measurement or three-device claim is made.
The no-internet/no-common-network adapter selection remains BLE-only as described above.

## November 30 photo/recovery correction

The reported failure occurred when Mac imported a photo while iPhone was already in the canvas.
A deterministic regression reproduces the durable-acceptance/local-publication gap that could
schedule a false recovery term and fence the automatic photo read. Confirmation and publication are
now serialized together, queued suspicions are rechecked, and genuine missing publication remains
repairable. Mac now waits for SDK terminal byte delivery, matching iPhone's existing backpressure;
heartbeat delivery coalesces without holding the admission receive lock. HDL6 peer pages and quorum
rules are unchanged. See `../PROGRESS_FEATURES.md` for the full passing functional checkpoint.

The signed arm64 device build passes. Final installation and a new physical Mac-import/iPhone
retest are pending because CoreDevice reports the iPhone unavailable. Earlier physical observations
above are not presented as verification of this later fix. No live screen access was used.

## iPad Air installation — November 30, 2026

The iPad Air (iPad16,8, iPadOS 27.2.1) is installed with the current signed app and CLI launch
succeeds. The entrant enabled Developer Mode, and development signing/trust now permits launch; the
existing development profile was updated to include this iPad. The final update also removes the premature first-use
profile warning and skips setup on later launches with a saved profile. Bundle ID and local data
are retained. No device screen was viewed. This records deployment/startup only; iPad-to-Mac radio,
drawing and media results have not yet been supplied or observed.

## HDL7 discovery diagnosis and fresh installation — December 2, 2026

The first updated HDL7 Mac/iPhone run showed Searching nearby without profiles on either device.
Mac stage diagnostics observed native discovery and failed connections, without reciprocal public
identity. The iPhone native log exposed GATT connection deadlines before an application-level
profile exchange completed. These observations do not establish one conclusive radio failure cause.

The pinned SDK's existing ten-second GATT timer was enabled only behind an unrelated disabled flag,
while its outer wait could return without canceling the pending native connection. A tracked,
SHA-checked overlay now enables that existing cleanup timer independently of the flag. The SDK pin
and BLE-only adapter remain unchanged. Mac and iOS build preparation verifies the source hashes;
both native builds pass and nine preparer/source tests pass. Added native XCTest coverage was not
executed. Subsequent traces show the bounded native timeout, not successful profile discovery.

Shared public connection/approval/rejection/cleanup commands now wait outside repository operations,
with attempt-tagged completion, cancellation and cleanup deadlines. The final signed device build
passes alongside 830 JVM and 564 Android host executions. These protocol/build checks are not
physical interoperability or latency evidence.

The entrant then requested deletion of both apps and all their local data. The iPhone app was
uninstalled; Mac's application data/preferences were removed and its Huddle-specific Bluetooth
approval reset. Fresh signed matching builds are installed on both devices. Mac was opened normally
at /Applications/Huddle.app and its new database verifies no profile or saved work. The iPhone
wireless installation succeeded on retry after a CoreDevice timeout. The entrant deferred further
connection/testing until tomorrow, so the fresh phone installation was not launched or inspected.
Fresh profile setup, any OS Bluetooth approval and reciprocal discovery are the next checks.

The entrant subsequently connected the iPad by cable. The same signed matching build installed
in place, preserving its data, and devicectl confirms iPad launch. Mac was reopened normally.
The iPhone is nearby but unavailable to deployment tools; its fresh install above is complete.
The entrant was asked to open it manually, finish any profile/Bluetooth setup and report whether
each of the three devices sees the other two. That visibility result is pending.

No live screens were viewed in this pass. There is no new physical drawing/import latency,
range or four-device acceptance result. Older physical observations above retain their original scope.

## HDL8 Pencil latency and notice correction — December 2, 2026

The entrant confirmed mutual discovery on Mac, iPad and iPhone and successful iPhone startup after
the permission-alert fix. In a Mac/iPad canvas, writing Hello there with Pencil then took roughly
thirty seconds to follow on Mac and froze for recovery quorum. The supplied screenshot showed an
upper scene notice and a lower editor notice displacing the workspace. This is a failed latency
and stability result, despite successful discovery.

HDL8 now schedules 512-byte frame bodies between terminal receipts, limits native byte dispatch to
one physical frame and adds bounded lossless zlib envelopes. This keeps priority decisions before
the pinned SDK's global serial byte executor. Raw queue/preview budgets, exact canonical geometry,
durable quorum hashes and Room version 6 stay intact. Heartbeat/grant reservations await delivery.
Scene/editor feedback shares one lower overlay; native alert episode ownership remains intact.

855 JVM, 584 Android host and 13 focused native iOS executions pass, including cross-platform
compression, malformed/bomb inputs, the native UIKit alert and serial-link recovery/ink cases.
The signed physical-device build and strict signatures pass. These checks do not measure radio
latency. Both iPhone and iPad received the identical HDL8 build in place through devicectl and
launched; Mac received its matching signed app and opened normally. Local data was preserved.
Wireless installs initially failed with CoreDevice 4016 and unavailable paired developer tunnels;
the entrant connected the devices by USB in sequence. A fresh Pencil retest is pending.

Use devicectl for future deployment and diagnostics, including wireless when the paired developer
connection is available. A nearby Bluetooth app connection does not itself establish that developer
tunnel. No live screen viewing occurred in this pass.

## SDK references

- [Pinned Swift APIs](https://github.com/google/nearby/tree/a2ba4a485152f4ea648e56ab09d4a1a27311487b/connections/swift/NearbyConnections/Sources)
- [Pinned Apple BLE implementation](https://github.com/google/nearby/blob/a2ba4a485152f4ea648e56ab09d4a1a27311487b/internal/platform/implementation/apple/ble_medium.mm)
- [Google Swift setup](https://developers.google.com/nearby/connections/swift/get-started)
- [Apple Bluetooth purpose string](https://developer.apple.com/documentation/BundleResources/Information-Property-List/NSBluetoothAlwaysUsageDescription)


HDL8 December 2 retest result: **failed**. The entrant reports no drawing sync from iPad and disconnection of the other devices. Earlier pending retest entries above are superseded by this result; the current build is not accepted for sustained drawing. Further size-only native diagnostics and slow-frame recovery regressions are in progress.


## HDL9 candidate — December 2, 2026

The failed HDL8 drawing result led to fixes for per-message overhead and false recovery: 484-byte frame bodies/512-byte complete frames, whole-recovery-payload lossless compression before paging, bounded progress-based waits, stale-term reply handling and ordered per-voter delivery that continues after majority completion. A late exact acceptance can recover the current durable commit notification. All admission, proof, fixed-majority and canonical precision requirements remain intact.

The source passes 880 JVM and 527 Android host tests, 25 focused native iOS tests, Android assembly, signed desktop packaging and a signed physical-iOS build. These are not radio/latency results. Matching HDL9 must be installed on every participating device; deployment and physical acceptance are pending. The optional SDK packet-size overlay is compiled into both Apple builds and activated only by `HUDDLE_BLE_PACKET_METRICS=1`. The Mac drains all other SDK stderr without retaining it. No data reset is required.
