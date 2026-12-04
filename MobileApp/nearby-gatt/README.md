# Windows and Linux nearby helper

Huddle's desktop app starts this helper when the user enables nearby discovery. It uses WinRT on Windows and BlueZ on Linux. Installation bundles the Bluetooth libraries, Python runtime and Java UKEY2 helper. No service, account, internet connection or common Wi-Fi is required at runtime.

## Build from source

Build on the destination OS. Install JDK 21, Maven and Python 3.12 with venv and pip support. Set `JAVA_HOME` and put Maven and Python on your path. On Linux, install BlueZ and start the system Bluetooth service. A minimal Ubuntu build host also needs the Python shared library matching its interpreter (for example, `libpython3.12`) and `python3-venv`. The adapter and driver must support both BLE central and peripheral roles. The initial build downloads dependencies. From `MobileApp/`, run `./gradlew :desktopApp:createDistributable` or `gradlew.bat :desktopApp:createDistributable` on Windows. The app image includes the bridge and its licenses.

## Connection and delivery

`nearby_bridge.py` handles the desktop app's native commands. `nearby_radio.py` supplies discovery, the service-hash introduction and bounded, ordered Weave records. `nearby_peer.py` performs the Nearby connection exchange and delegates encryption to Google's UKEY2 implementation. Application bytes become available only after both sides approve the connection. Shared Kotlin still requires a separate invitation for canvas access.

BlueZ 5.80 and later can route indications to individual subscribers. On older BlueZ, the helper suspends outgoing indications when several subscribers share the characteristic. Connections where Linux is the central use separate channels. On Windows, the adapter and driver must support peripheral mode and service-data advertising.

The packaged helper announces IPC readiness without powering the radio. It reports discovery ready after advertising and scanning start. A failed radio startup is reported to the app. Physical Windows/Linux sessions with Android, iOS and macOS still need acceptance testing. [Validation and device checks](../NEARBY_PORTABILITY.md)

## Low-level diagnostics

Use Python 3.10 or newer in an isolated environment on the destination OS:

```sh
python -m venv .venv
# Activate with .venv/bin/activate on Linux, .venv/Scripts/Activate.ps1 on Windows.
python -m pip install -r requirements.txt
python huddle_gatt.py --probe
```

Probe reads dependency metadata without importing Bleak, constructing an adapter,
scanning or requesting Bluetooth permission. It reports availability only for the
pinned package and supported OS; `nearbyInteroperability` stays false. Install the
dependencies before testing offline. See Bleak's [Linux requirements](https://bleak.readthedocs.io/en/stable/backends/linux.html)
and [Windows requirements](https://bleak.readthedocs.io/en/stable/backends/windows.html).
BlueZ and a usable system D-Bus session are required on Linux; Windows needs a
supported Bluetooth adapter and WinRT access. Those capabilities require real hosts.

To test a Windows or Linux Bluetooth adapter with a nearby Apple device advertising the
baseline Weave GATT service, run:

```sh
python huddle_gatt.py --scan --enable-radio
python huddle_gatt.py --probe-socket --enable-radio --device DEVICE_IDENTIFIER
```

The eight-second scan lists up to 32 distinct devices advertising FEF3. This service can
belong to other Nearby apps. Select your own test device before running the socket probe.
The probe requests a 20-byte Weave v1 socket, checks the confirmation and writes the V2
introduction containing Huddle's three-byte service hash. Its success means the local
ATT write completed. Secure Nearby connection, peer identity and canvas admission still
require the higher-level SDK. Devices using another advertising or transport path may
not appear in this scan.

Connection is an explicit action and requires all three inputs:

```sh
python huddle_gatt.py --connect --enable-radio --service 0000fef3-0000-1000-8000-00805f9b34fb --device DEVICE_IDENTIFIER
```

The service UUID is caller-supplied; the example is the standard Weave service, not
a claim that every Huddle advertisement exposes it. The helper resolves write and
notification characteristics within that exact service, avoiding ambiguous UUIDs
from unrelated services. No persistent pairing or radio startup occurs at import.

Stdin and stdout use bounded UTF-8 JSON lines. Each command has an increasing integer
ID from 1 through 2^53−1; no unknown fields are accepted:

```json
{"id":1,"command":"write","data":"gAABAAEAFA=="}
{"id":2,"command":"close"}
```

Writes contain one caller-framed 1–509-byte GATT packet. The example is illustrative;
the helper does not validate its Weave content. Maximum input line size is 2048 bytes.
`ready` follows characteristic validation and notification subscription. `written`
acknowledges a completed ATT write with response, not SDK enqueue or end-to-end Nearby
payload delivery. `notification` carries copied base64 packet bytes. `disconnected`
acknowledges close/EOF or reports teardown. `error` uses fixed codes and an active
command ID where known; it never echoes native errors, device identifiers or packet
contents. Stdout has one writer and bounded buffering. Command and notification queues
are capped at 32; malformed/oversized data, overflow, disconnect and write timeouts
terminate the link. EOF closes the connection. Diagnostics do not include private data.

## Automated checks

Build `../nearby-security` with `mvn package`, install `requirements.txt` in a development environment, then run `python -m unittest discover -v` here. Tests that exercise the Java peer require the built jar and Java on PATH. [UKEY2 implementation and notices](../nearby-security/README.md)


On Linux, the [two-controller smoke test](../scripts/verify_linux_nearby.py) starts two copies of the installed helper. It requires an isolated IP network namespace and two separate powered BLE controllers. Each process uses `HUDDLE_BLUEZ_ADAPTER` to select its controller. The test discovers a public announcement, approves the profile connection and checks bidirectional bytes and terminal delivery receipts.
