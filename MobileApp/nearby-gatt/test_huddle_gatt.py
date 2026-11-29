"""Radio-free behavioral tests of the real helper with a controlled GATT backend."""

import argparse
import asyncio
import base64
import importlib.metadata
import json
import unittest
from unittest.mock import patch

import huddle_gatt as gatt


def command(command_id, packet=b"packet"):
    return (json.dumps({"id": command_id, "command": "write", "data": base64.b64encode(packet).decode()}) + "\n").encode()


class Source:
    def __init__(self, *lines):
        self.lines = asyncio.Queue()
        self.eof = asyncio.Event()
        for line in lines:
            self.lines.put_nowait(line)

    async def readline(self):
        line = await self.lines.get()
        if not line:
            self.eof.set()
        return line


class Characteristic:
    def __init__(self, properties):
        self.properties = properties


class FakeClient:
    def __init__(self):
        self.services = self
        self.disconnected = False
        self.write_started = asyncio.Event()
        self.release_write = asyncio.Event()
        self.release_write.set()
        self.writes = []
        self.notify = None
        self.disconnect_callback = None
        self.selected_service = None

    def factory(self, device, services, disconnected_callback, timeout):
        self.disconnect_callback = disconnected_callback
        self.selected_service = services[0]
        return self

    def get_service(self, service):
        return self if service == self.selected_service else None

    def get_characteristic(self, characteristic):
        if characteristic == gatt.TO_PERIPHERAL:
            return Characteristic(["write"])
        if characteristic == gatt.FROM_PERIPHERAL:
            return Characteristic(["notify"])
        return None

    async def connect(self):
        pass

    async def start_notify(self, characteristic, callback):
        self.notify = callback

    async def write_gatt_char(self, characteristic, packet, response):
        self.writes.append((packet, response))
        self.write_started.set()
        await self.release_write.wait()

    async def disconnect(self):
        self.disconnected = True


class CommandTests(unittest.TestCase):
    def test_packet_bound_and_monotonic_ids(self):
        self.assertEqual(gatt.parse_command(command(2, b"a" * 509), 1)[2], b"a" * 509)
        for line in (command(2, b"a" * 510), command(1), command(True), command(2, b""), b"[]\n", b"{}", b"x" * 2049):
            with self.subTest(line=line[:30]), self.assertRaises(gatt.TransportError):
                gatt.parse_command(line, 1)

    def test_probe_has_no_import_or_radio_construction(self):
        with patch.object(importlib.metadata, "version", return_value=gatt.BLEAK_VERSION):
            self.assertTrue(gatt.probe("linux")["available"])
            self.assertFalse(gatt.probe("darwin")["available"])
            self.assertFalse(gatt.probe("win32")["radioStarted"])
        with patch.object(importlib.metadata, "version", side_effect=importlib.metadata.PackageNotFoundError):
            self.assertFalse(gatt.probe("linux")["available"])


class SessionTests(unittest.IsolatedAsyncioTestCase):
    async def make_session(self, source):
        self.client = FakeClient()
        self.events = []
        self.ready = asyncio.Event()

        def emit(event):
            self.events.append(event)
            if event["event"] == "ready":
                self.ready.set()

        self.session = gatt.GattSession("device", "0000fef3-0000-1000-8000-00805f9b34fb", self.client.factory, emit, timeout=1)
        self.task = asyncio.create_task(self.session.run(source))
        await self.ready.wait()

    async def test_writes_acknowledge_only_after_att_completion_and_serialize(self):
        source = Source(command(1), command(2), b'{"id":3,"command":"close"}\n')
        await self.make_session(source)
        self.client.release_write.clear()
        await self.client.write_started.wait()
        self.assertEqual(len(self.client.writes), 1)
        self.assertFalse(any(event["event"] == "written" for event in self.events))
        self.client.release_write.set()
        self.assertEqual(await self.task, 0)
        self.assertEqual([event["id"] for event in self.events if event["event"] == "written"], [1, 2])
        self.assertTrue(all(response for _, response in self.client.writes))
        self.assertEqual(self.events[-1], {"event": "disconnected", "id": 3})
        self.assertTrue(self.client.disconnected)

    async def test_notification_copies_mutable_native_buffer(self):
        source = Source()
        await self.make_session(source)
        data = bytearray(b"original")
        self.client.notify(None, data)
        data[:] = b"modified"
        for _ in range(5):
            await asyncio.sleep(0)
        source.lines.put_nowait(b"")
        self.assertEqual(await self.task, 0)
        notification = next(event for event in self.events if event["event"] == "notification")
        self.assertEqual(base64.b64decode(notification["data"]), b"original")

    async def test_notification_overflow_disconnects_instead_of_unbounded_queue(self):
        await self.make_session(Source())
        for _ in range(gatt.QUEUE_CAPACITY + 1):
            self.client.notify(None, b"packet")
        self.assertEqual(await self.task, 1)
        self.assertTrue(any(event.get("code") == "notification_overflow" for event in self.events))
        self.assertTrue(self.client.disconnected)

    async def test_oversized_notification_fails_closed(self):
        await self.make_session(Source())
        self.client.notify(None, bytearray(510))
        self.assertEqual(await self.task, 1)
        self.assertTrue(any(event.get("code") == "invalid_notification" for event in self.events))

    async def test_disconnect_cancels_pending_write_without_acknowledgement(self):
        await self.make_session(Source(command(1)))
        self.client.release_write.clear()
        await self.client.write_started.wait()
        self.client.disconnect_callback(self.client)
        self.assertEqual(await self.task, 1)
        self.assertFalse(any(event["event"] == "written" for event in self.events))
        self.assertTrue(self.client.disconnected)

    async def test_invalid_id_closes_and_does_not_echo_command_data(self):
        await self.make_session(Source(command(1), command(1)))
        self.assertEqual(await self.task, 1)
        self.assertEqual(len(self.client.writes), 1)
        self.assertTrue(any(event.get("code") == "invalid_command_id" for event in self.events))

    async def test_eof_disconnects(self):
        await self.make_session(Source(b""))
        self.assertEqual(await self.task, 0)
        self.assertTrue(self.client.disconnected)

    async def test_eof_cancels_inflight_write_without_waiting_for_write_timeout(self):
        source = Source(command(1))
        await self.make_session(source)
        self.client.release_write.clear()
        await self.client.write_started.wait()
        source.eof.set()
        self.assertEqual(await asyncio.wait_for(self.task, 0.2), 0)
        self.assertFalse(any(event["event"] == "written" for event in self.events))
        self.assertTrue(self.client.disconnected)

    async def test_late_notifications_after_teardown_are_ignored(self):
        await self.make_session(Source(b""))
        await self.task
        before = list(self.events)
        self.client.notify(None, b"late")
        await asyncio.sleep(0)
        self.assertEqual(self.events, before)

    async def test_ready_and_errors_do_not_expose_device_identifier_or_native_error(self):
        await self.make_session(Source(command(1)))

        async def broken_write(*args, **kwargs):
            raise RuntimeError("private native identifier and sensitive data")

        # Start on a gated first write; trigger a failure only after ready.
        self.client.write_gatt_char = broken_write
        self.assertEqual(await self.task, 1)
        serialized = json.dumps(self.events)
        self.assertNotIn("private native", serialized)
        self.assertNotIn('"device"', serialized)
        self.assertTrue(any(event.get("code") == "gatt_operation_failed" for event in self.events))

    async def test_radio_enable_required_before_import(self):
        args = argparse.Namespace(probe=False, connect=True, enable_radio=False, device="device", service=None)
        with self.assertRaisesRegex(gatt.TransportError, "explicit_radio_enable_required"):
            await gatt.run_cli(args, lambda event: None)


if __name__ == "__main__":
    unittest.main()
