# Windows/Linux GATT IO groundwork

This isolated command-line helper supplies real central-role GATT IO through Windows
WinRT or Linux BlueZ using [Bleak 3.1.0](https://pypi.org/project/bleak/3.1.0/).
It is not registered as Huddle's NearbyTransport. It does not implement advertising,
Google Nearby's secure connection protocol, user admission, or HDL3 messages. It is
therefore not a completed Windows/Linux nearby adapter and does not enable browser
participation. No LAN or internet data path is used.

The characteristic UUIDs match the pinned Google Nearby Apple Weave socket source
(`GNSUtils.m` at revision `a2ba4a485152f4ea648e56ab09d4a1a27311487b`). Its caller must
perform Weave negotiation/framing, the `GNCMBleConnection` service-ID-hash
introduction and record prefixes, and the higher Nearby authentication/encryption
protocol before passing Huddle payloads. Apple's current socket registers the fixed
FEF3 GATT service; its application service ID is carried above that socket layer.
A raw GATT link is not sufficient proof of
Nearby interoperability. Use only with a peripheral deliberately selected for testing.

## Install and run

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

## Validation and remaining work

```sh
python -m unittest -v test_huddle_gatt
```

Tests exercise the real command/session coordinator with a fake backend: write
completion and serialization, copied notifications, malformed input, queue overflow,
disconnect cancellation, EOF cleanup, and radio-free capability checks. They do not
prove Windows/Linux radio operation, GATT permissions, throughput or interoperability.
Physical host testing plus Nearby core integration remain required before capability
claims change. The app's unsupported state is intentionally retained.

Bleak is MIT licensed; preserve its [upstream license](https://github.com/hbldh/bleak/blob/v3.1.0/LICENSE).
Platform dependencies and their license notices remain in their installed packages;
this prototype helper is not packaged with the application. Reassess bundled notices
before distributing it. No upstream implementation source is copied into this helper.
