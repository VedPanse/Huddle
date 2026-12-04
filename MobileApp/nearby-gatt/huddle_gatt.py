#!/usr/bin/env python3
"""Explicit, bounded Windows/Linux GATT IO. Low-level diagnostics for the desktop Bluetooth bridge."""

from __future__ import annotations

import argparse
import asyncio
import base64
import hashlib
import importlib.metadata
import json
import queue
import sys
import threading
import uuid

BLEAK_VERSION = "3.1.0"
TO_PERIPHERAL = "00000100-0004-1000-8000-001a11000101"
FROM_PERIPHERAL = "00000100-0004-1000-8000-001a11000102"
MAX_PACKET = 509
MAX_LINE = 2048
QUEUE_CAPACITY = 32
TIMEOUT = 15.0


class TransportError(Exception):
    """Public, data-free error code; never wrap native exception text."""


def probe(platform: str = sys.platform) -> dict:
    """Inspect package metadata only. This does not import Bleak or open radios."""
    try:
        version = importlib.metadata.version("bleak")
    except importlib.metadata.PackageNotFoundError:
        version = None
    backend = {"win32": "winrt", "linux": "bluez"}.get(platform)
    return {
        "event": "capabilities",
        "protocol": 1,
        "backend": backend,
        "dependencyVersion": version,
        "requiredVersion": BLEAK_VERSION,
        "available": backend is not None and version == BLEAK_VERSION,
        "radioStarted": False,
        "nearbyInteroperability": False,
    }


def parse_command(line: bytes, previous_id: int) -> tuple[int, str, bytes | None]:
    if not line or len(line) > MAX_LINE or not line.endswith(b"\n"):
        raise TransportError("invalid_command_line")
    try:
        value = json.loads(line)
    except (ValueError, UnicodeDecodeError):
        raise TransportError("invalid_command_json") from None
    if not isinstance(value, dict):
        raise TransportError("invalid_command")
    command_id = value.get("id")
    if type(command_id) is not int or not previous_id < command_id <= 2**53 - 1:
        raise TransportError("invalid_command_id")
    operation = value.get("command")
    if operation == "close" and set(value) == {"id", "command"}:
        return command_id, operation, None
    if operation != "write" or set(value) != {"id", "command", "data"}:
        raise TransportError("invalid_command")
    encoded = value["data"]
    if not isinstance(encoded, str) or len(encoded) > 680:
        raise TransportError("invalid_packet")
    try:
        packet = base64.b64decode(encoded, validate=True)
    except (ValueError, TypeError):
        raise TransportError("invalid_packet") from None
    if not 1 <= len(packet) <= MAX_PACKET:
        raise TransportError("invalid_packet")
    return command_id, operation, packet


class StdinLines:
    """A daemon reader works on both WinRT and BlueZ without uncancellable executors."""

    def __init__(self, stream, maximum=MAX_LINE):
        self.stream = stream
        self.maximum = maximum
        self.loop = asyncio.get_running_loop()
        self.lines = asyncio.Queue(QUEUE_CAPACITY)
        self.eof = asyncio.Event()
        self.slots = threading.Semaphore(QUEUE_CAPACITY)
        self.closed = threading.Event()
        self.thread = threading.Thread(target=self._read, daemon=True)
        self.thread.start()

    def _read(self):
        while not self.closed.is_set():
            if not self.slots.acquire(timeout=0.1):
                continue
            try:
                line = self.stream.readline(self.maximum + 1)
            except (OSError, ValueError):
                line = b"\x00\n"
            if self.closed.is_set():
                return
            try:
                self.loop.call_soon_threadsafe(self.lines.put_nowait, line)
                if not line:
                    self.loop.call_soon_threadsafe(self.eof.set)
            except RuntimeError:
                return
            if not line or len(line) > self.maximum:
                return

    async def readline(self):
        line = await self.lines.get()
        self.slots.release()
        return line

    def close(self):
        self.closed.set()


class JsonOutput:
    """One daemon owns stdout; stalled readers cannot grow an unbounded output queue."""

    def __init__(self, stream):
        self.stream = stream
        self.events = queue.Queue(QUEUE_CAPACITY)
        self.failed = threading.Event()
        self.thread = threading.Thread(target=self._write, daemon=True)
        self.thread.start()

    def __call__(self, event):
        if self.failed.is_set():
            raise TransportError("output_closed")
        try:
            self.events.put_nowait(json.dumps(event, separators=(",", ":")).encode() + b"\n")
        except queue.Full:
            self.failed.set()
            raise TransportError("output_overflow") from None

    def _write(self):
        try:
            while True:
                line = self.events.get()
                if line is None:
                    return
                self.stream.write(line)
                self.stream.flush()
        except (OSError, ValueError):
            self.failed.set()

    def close(self):
        try:
            self.events.put_nowait(None)
        except queue.Full:
            return
        self.thread.join(timeout=1)


class GattSession:
    """One central link. ATT write acknowledgement is not a Nearby delivery receipt."""

    def __init__(self, device, service, client_factory, emit, timeout=TIMEOUT):
        self.device = device
        self.service = service
        self.client_factory = client_factory
        self.emit = emit
        self.timeout = timeout
        self.notifications = asyncio.Queue(QUEUE_CAPACITY)
        self.notification_slots = threading.BoundedSemaphore(QUEUE_CAPACITY)
        self.failure = asyncio.Event()
        self.failure_code = None
        self.failure_lock = threading.Lock()
        self.closed = False
        self.active_id = None

    def fail(self, code):
        with self.failure_lock:
            if self.closed or self.failure_code is not None:
                return
            self.failure_code = code
        self.loop.call_soon_threadsafe(self.failure.set)

    def notified(self, _characteristic, data):
        if self.closed:
            return
        if not 1 <= len(data) <= MAX_PACKET:
            self.fail("invalid_notification")
            return
        if not self.notification_slots.acquire(blocking=False):
            self.fail("notification_overflow")
            return
        self.loop.call_soon_threadsafe(self.notifications.put_nowait, bytes(data))

    async def _notifications(self):
        while True:
            packet = await self.notifications.get()
            self.notification_slots.release()
            self.emit({"event": "notification", "data": base64.b64encode(packet).decode("ascii")})

    async def _commands(self, source, client, characteristic):
        previous_id = 0
        while True:
            line = await source.readline()
            if not line:
                return
            command_id, operation, packet = parse_command(line, previous_id)
            previous_id = command_id
            self.active_id = command_id
            if operation == "close":
                return
            await asyncio.wait_for(client.write_gatt_char(characteristic, packet, response=True), self.timeout)
            self.emit({"event": "written", "id": command_id})
            self.active_id = None

    async def run(self, source):
        if not hasattr(source, "eof"):
            return await self._run(source)
        session = asyncio.create_task(self._run(source))
        eof = asyncio.create_task(source.eof.wait())
        try:
            await asyncio.wait([session, eof], return_when=asyncio.FIRST_COMPLETED)
            # EOF can coincide with normal command completion. Never interrupt the
            # existing disconnect cleanup after it has set closed.
            if eof.done() and not session.done() and not self.closed:
                session.cancel()
                await asyncio.gather(session, return_exceptions=True)
                return 0
            return await session
        finally:
            eof.cancel()
            session.cancel()
            await asyncio.gather(session, eof, return_exceptions=True)

    async def _run(self, source):
        self.loop = asyncio.get_running_loop()
        client = None
        tasks = []
        error = None
        try:
            client = self.client_factory(
                self.device,
                services=[self.service],
                disconnected_callback=lambda _: self.fail("peer_disconnected"),
                timeout=self.timeout,
            )
            await asyncio.wait_for(client.connect(), self.timeout)
            service = client.services.get_service(self.service)
            if service is None:
                raise TransportError("service_missing")
            write = service.get_characteristic(TO_PERIPHERAL)
            notify = service.get_characteristic(FROM_PERIPHERAL)
            if write is None or "write" not in write.properties:
                raise TransportError("write_characteristic_missing")
            if notify is None or not {"notify", "indicate"}.intersection(notify.properties):
                raise TransportError("notify_characteristic_missing")
            await asyncio.wait_for(client.start_notify(notify, self.notified), self.timeout)
            if self.failure_code is not None:
                raise TransportError(self.failure_code)
            self.emit({"event": "ready", "protocol": 1, "service": self.service, "maxPacketBytes": MAX_PACKET})
            commands = asyncio.create_task(self._commands(source, client, write))
            notifications = asyncio.create_task(self._notifications())
            failed = asyncio.create_task(self.failure.wait())
            tasks = [commands, notifications, failed]
            done, _ = await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
            if self.failure_code is not None:
                raise TransportError(self.failure_code)
            for task in done:
                task.result()
        except TransportError as exception:
            error = str(exception)
        except asyncio.CancelledError:
            raise
        except Exception:  # noqa: BLE001 - redact native errors at the IPC boundary.
            error = "gatt_operation_failed"
        finally:
            self.closed = True
            for task in tasks:
                task.cancel()
            await asyncio.gather(*tasks, return_exceptions=True)
            if client is not None:
                try:
                    await asyncio.wait_for(client.disconnect(), self.timeout)
                except Exception:  # noqa: BLE001 - report teardown failure without leaking device metadata.
                    error = error or "disconnect_failed"
            if error is not None:
                self.emit({"event": "error", "id": self.active_id, "code": error})
            self.emit({"event": "disconnected", "id": self.active_id})
        return 1 if error else 0


WEAVE_SERVICE = "0000fef3-0000-1000-8000-00805f9b34fb"
HUDDLE_SERVICE_ID = "com.kotlinfoundation.koko.huddle.nearby.v3"


async def probe_weave_socket(client, characteristic):
    """Negotiate the baseline GATT socket and send the pinned SDK's V2 service introduction."""
    loop = asyncio.get_running_loop()
    confirmed = loop.create_future()

    def receive(packet):
        if confirmed.done():
            return
        # v1 confirmation, counter zero, no piggybacked record on this probe.
        if len(packet) != 5 or packet[:3] != bytes.fromhex("810001"):
            confirmed.set_exception(TransportError("invalid_weave_confirmation"))
            return
        size = int.from_bytes(packet[3:], "big")
        if not 20 <= size <= MAX_PACKET:
            confirmed.set_exception(TransportError("invalid_weave_packet_size"))
            return
        confirmed.set_result(size)

    def notified(_, data):
        loop.call_soon_threadsafe(receive, bytes(data[:21]))

    await client.start_notify(characteristic[1], notified)
    try:
        # Request a 20-byte socket to fit the minimum ATT write payload on both backends.
        await client.write_gatt_char(characteristic[0], bytes.fromhex("80000100010014"), response=True)
        size = await confirmed
        if size != 20:
            raise TransportError("weave_size_exceeds_request")
        service_hash = hashlib.sha256(HUDDLE_SERVICE_ID.encode("utf-8")).digest()[:3]
        # First and last data fragment, counter one. Control prefix + protobuf IntroductionFrame.
        intro = bytes.fromhex("1c000000080112070a03") + service_hash + bytes.fromhex("1002")
        await client.write_gatt_char(characteristic[0], intro, response=True)
    finally:
        confirmed.cancel()
        await client.stop_notify(characteristic[1])


async def scan_candidates(scanner, emit, seconds=8):
    seen = set()

    def discovered(device, advertisement):
        if WEAVE_SERVICE not in advertisement.service_uuids or device.address in seen or len(seen) >= 32:
            return
        seen.add(device.address)
        emit({"event": "candidate", "device": device.address, "service": WEAVE_SERVICE})

    async with scanner(detection_callback=discovered, service_uuids=[WEAVE_SERVICE]):
        await asyncio.sleep(seconds)
    emit({"event": "scan_complete", "count": len(seen)})


async def run_cli(args, emit):
    capabilities = probe()
    if args.probe:
        emit(capabilities)
        return 0
    if not args.enable_radio:
        raise TransportError("explicit_radio_enable_required")
    if not capabilities["available"]:
        raise TransportError("backend_unavailable")
    if args.scan:
        from bleak import BleakScanner

        await asyncio.wait_for(scan_candidates(BleakScanner, emit), TIMEOUT)
        return 0
    if not args.device or len(args.device) > 256 or any(ord(c) < 32 for c in args.device):
        raise TransportError("invalid_device")
    try:
        service = str(uuid.UUID(args.service))
    except (ValueError, TypeError, AttributeError):
        raise TransportError("invalid_service") from None
    from bleak import BleakClient

    if args.probe_socket:
        async def negotiate():
            async with BleakClient(args.device, services=[service], timeout=TIMEOUT) as client:
                scoped = client.services.get_service(service)
                write = scoped and scoped.get_characteristic(TO_PERIPHERAL)
                notify = scoped and scoped.get_characteristic(FROM_PERIPHERAL)
                if not write or "write" not in write.properties or not notify or not {"notify", "indicate"}.intersection(notify.properties):
                    raise TransportError("weave_characteristics_missing")
                await probe_weave_socket(client, (write, notify))
        await asyncio.wait_for(negotiate(), TIMEOUT)
        emit({"event": "weave_introduction_written", "nearbyInteroperability": False})
        return 0

    source = StdinLines(sys.stdin.buffer)
    try:
        return await GattSession(args.device, service, BleakClient, emit).run(source)
    finally:
        source.close()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--scan", action="store_true")
    mode.add_argument("--probe-socket", action="store_true")
    mode.add_argument("--probe", action="store_true")
    mode.add_argument("--connect", action="store_true")
    parser.add_argument("--enable-radio", action="store_true")
    parser.add_argument("--device")
    parser.add_argument("--service", default=WEAVE_SERVICE)
    args = parser.parse_args()
    # Unbuffered FileIO avoids a daemon owning Python's buffered-stdout lock at exit.
    output = JsonOutput(sys.stdout.buffer.raw)
    try:
        return asyncio.run(run_cli(args, output))
    except KeyboardInterrupt:
        return 130
    except Exception as exception:  # noqa: BLE001 - native failures have no shared exception type.
        code = str(exception) if isinstance(exception, TransportError) else "helper_failed"
        try:
            output({"event": "error", "id": None, "code": code})
        except TransportError:
            pass
        return 1
    finally:
        output.close()


if __name__ == "__main__":
    raise SystemExit(main())
