# Huddle macOS nearby helper

This native helper links the official Google Nearby Connections Swift SDK at commit
`a2ba4a485152f4ea648e56ab09d4a1a27311487b`. `Package.resolved` also locks its dependencies.
It supports macOS 10.15 and later and explicitly selects **BLE only** for discovery,
advertising and connection requests. There is no LAN or internet fallback.

The Swift SDK and helper compile on the current Apple Silicon Mac. That is a compiler
check, not proof of an Android-to-Mac radio connection. The real Bluetooth permission
flow and physical-device interoperability still require a separate runtime test.
The ordinary Android emulator's virtual Bluetooth controller does not represent this
Mac's physical adapter.

## Build

From `MobileApp/`:

```sh
nearby-macos/scripts/build-helper.sh debug
nearby-macos/build/HuddleNearbyHelper.app/Contents/MacOS/huddle-nearby-bridge --dry-run
```

The build uses four compiler jobs, assembles a genuine Mach-O `.app` bundle with its
Bluetooth purpose string, and ad-hoc signs and verifies it. `release` is accepted in
place of `debug`. Build once for each CPU architecture you distribute; this script
builds the current host architecture. No command above starts scanning or requests
Bluetooth access. Running the helper without `--enable-radio`, or with `--dry-run`,
exits before creating the native manager.

`HUDDLE_NEARBY_SWIFT_SCRATCH_PATH` can point to an existing SwiftPM build cache. Generated
files and dependencies remain outside source control.

## Desktop packaging

The script writes:

- `build/HuddleNearbyHelper.app` — signed native helper bundle.
- `build/app-resources/macos/nearby/HuddleNearbyHelper.app` — staged Compose resources.

Configure Compose Desktop's `appResourcesRootDir` to `nearby-macos/build/app-resources`
and make the relevant desktop run/package tasks depend on this native build on macOS.
Compose copies `macos/` contents to `compose.application.resources.dir`, so the installed
helper is `nearby/HuddleNearbyHelper.app/Contents/MacOS/huddle-nearby-bridge` beneath that
directory. Preserve the executable permission and the helper bundle hierarchy.

This wiring is implemented in `desktopApp/build.gradle.kts`. Compose 1.11.1's additional-resource
copy inside the packaging task drops the helper's executable bit even when `prepareAppResources`
preserves it. The debug/release app-image tasks restore that bit before dependent installers run.
Task actions capture only a configured local file, so configuration caching stays enabled. The
packaged helper has been executed with `--dry-run` and the containing app passed deep signature
verification. The packaged JRE is Java 21, also required by the current FileKit dependency.

`findMacNearbyHelperPath()` checks that packaged location, then the checkout's build
location. `-Dhuddle.nearby.helper.path=/absolute/path/to/HuddleNearbyHelper.app` overrides
the locator; an executable path also works. `MacNearbyTransport` reports no support if
the OS is unsupported or its helper is missing.

The **main Huddle application bundle must also contain**
`NSBluetoothAlwaysUsageDescription`, for example the same text as `Info.plist` here.
macOS privacy attribution can follow the responsible parent application, so the helper
purpose string alone does not prove the parent JVM app has permission. A sandboxed
distribution also needs the applicable Bluetooth sandbox capability. Validate the real
prompt from the packaged application. For Developer ID distribution, sign the nested
helper with the distribution identity before signing/notarizing the parent app; local
ad-hoc signing is only a development artifact.

For local development, set `huddle.macSigningIdentity` in ignored `MobileApp/local.properties`
to an existing Keychain certificate's complete name, or set `HUDDLE_MAC_SIGNING_IDENTITY`.
Desktop packaging uses that identity for the helper and signs nested native code before the app
bundle with `scripts/sign_macos_dev.sh`. Private keys remain in Keychain. Without this optional
setting, the original ad-hoc development behavior remains.

macOS owns Bluetooth authorization. Ad-hoc designated requirements can be tied to changing code
hashes, so approval for one build may not survive rebuilding. The same certificate-backed identity
and bundle identifiers allow macOS to recognize subsequent builds. Switching from ad-hoc signing
can require another approval; certificate changes, revoked access or OS policy can also prompt.
No stored app preference can safely replace an OS permission check. This local development signing
flow does not notarize the app or prepare it for public distribution.

## Private process protocol

`MacNearbyTransport` starts the helper with `--enable-radio --service-id SERVICE_ID
--max-payload-bytes 24576 --max-endpoint-info-bytes 120`, taking all three configuration
values from Kotlin's `NearbyConfiguration`.

Standard input/output use UTF-8 newline-delimited JSON; stdout never intentionally
contains diagnostics. Each line is at most 65,536 bytes, pending native commands are
bounded to 64, and the Kotlin callback channel is bounded to 64. SDK stderr is drained
without retaining participant metadata. Invalid input, oversized payloads, failed
transfers and unexpected helper exits become failures rather than invented peers.

Commands:

| `type` | Additional fields | Meaning |
| --- | --- | --- |
| `start` | `base64` announcement | Start scan + advertising, or refresh advertising without dropping connections. |
| `refresh-discovery` | None | Refresh only the scanner/cache, retaining advertisements and channels. |
| `connect` | `endpoint`, `base64` announcement | Request the public-profile transport connection over BLE. |
| `approve` / `reject` | `endpoint` | Accept or reject a pending public-profile transport connection. |
| `send` | `endpoint`, `base64` bytes, `request_id` UUID | Send a payload; the matching terminal `send-result` releases its caller. |
| `disconnect` | `endpoint` | Release one connection. |
| `stop-discovery` | None | Stop advertisements and scanning; retain established connections. |
| `shutdown` | None | Disconnect endpoints and exit. EOF also shuts the helper down. |

Callbacks map directly to `Found`, `Lost`, `ConnectionRequested`, `Connected`,
`Disconnected`, `BytesReceived` and `Failure`. The initial `ready` line identifies the
SDK revision and BLE mode; it does not create a UI peer.

The command pipe remains ordered, but up to 64 independently correlated terminal send receipts can
be pending. Waiting for one peer's delivery does not hold the command writer or block another peer's
control. Native enqueue alone is never reported as successful delivery. Helper teardown wakes all
pending callers; invalid/duplicate/obsolete receipts cannot release another send.

Nearby's invitation and verification callbacks are coordinated by one `approve`
command, regardless of callback ordering. Outbound public-profile requests approve
their later native verification callback. This is discovery of public profiles, not
an identity-verification ceremony; names and images remain peer supplied. Shared
activity approval belongs to the Kotlin repository and is a separate decision.
