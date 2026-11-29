# iPhone nearby sharing

Huddle's physical iPhone adapter uses Google Nearby Connections over Bluetooth LE, matching the packaged Mac helper's `.cluster` strategy, `HDL4` application announcements and unchanged native framing and service identifier. Advertising, discovery and outgoing connection requests explicitly select only `.ble`. There is no LAN, Wi-Fi Direct, WebRTC or internet fallback. This is a public Nearby SDK implementation, not Apple's proprietary AirDrop protocol.

Both Apple targets pin Nearby to `a2ba4a485152f4ea648e56ab09d4a1a27311487b`. Xcode resolves the `NearbyConnections` product and its transitive cryptography dependencies; those packages do not add Firebase application initialization or cloud calls.

## Run on iPhone

1. Open `iosApp/iosApp.xcodeproj` in Xcode and select the `iosApp` scheme.
2. Connect a physical iPhone, unlock it with its passcode, trust the Mac and enable Developer Mode when requested by iOS. Select that phone as the run destination and your development team under Signing & Capabilities. Keep the existing `com.kotlinfoundation.koko` bundle identifier so saved data is retained.
3. Run. The normal build phase builds the shared Kotlin framework and bundles local resources. Every fresh app launch intentionally opens profile setup with saved values prefilled. Confirm a name and Orbital color, then allow Huddle's Bluetooth request.
4. Open the packaged Mac Huddle app and confirm its profile too. Allow Bluetooth in macOS System Settings if requested. Keep Bluetooth enabled and both apps visible in the foreground.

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

The Kotlin callback adapter serializes commands, enforces a deadline, clones mutable byte buffers and bounds pending events to 64. Overflow or malformed callbacks closes the native session and reports failure/disconnections. A transport failure is an ordinary operation error, preserving the event collector so it can finish disconnect recovery; genuine coroutine cancellation remains cancellation. iPhone send completion waits for actual payload delivery, so the common conflated preview/presence channels can replace stale updates while the radio is busy.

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

## SDK references

- [Pinned Swift APIs](https://github.com/google/nearby/tree/a2ba4a485152f4ea648e56ab09d4a1a27311487b/connections/swift/NearbyConnections/Sources)
- [Pinned Apple BLE implementation](https://github.com/google/nearby/blob/a2ba4a485152f4ea648e56ab09d4a1a27311487b/internal/platform/implementation/apple/ble_medium.mm)
- [Google Swift setup](https://developers.google.com/nearby/connections/swift/get-started)
- [Apple Bluetooth purpose string](https://developer.apple.com/documentation/BundleResources/Information-Property-List/NSBluetoothAlwaysUsageDescription)
