import asyncio
import base64
import unittest
from types import SimpleNamespace
from unittest.mock import AsyncMock

import nearby_radio as radio
from huddle_gatt import TransportError


class Advertisements(unittest.TestCase):
    def test_mac_truncation_and_apple_name_formats(self):
        # Produced by the pinned Mac SDK's BleAdvertisementHeader and
        # BleAdvertisement::ByteArrayWithExtraField with a real Huddle Bloom filter.
        header = bytes.fromhex("4100000000800001204902544553540000")
        slot = bytes.fromhex(
            "4825e7b3000000192225e7b35a4237390853444b207065657200000000000000003132"
        )
        self.assertEqual(radio.endpoint_from_slot(slot), ("ZB79", b"SDK peer"))
        name = base64.urlsafe_b64encode(header).decode().rstrip("=")
        for advertised in (name, name[:20], base64.a85encode(header).decode()):
            ad = SimpleNamespace(
                service_uuids=[radio.WEAVE_SERVICE],
                local_name=advertised,
                service_data={},
            )
            self.assertIn(
                1, [radio.slots_in_header(raw) for raw in radio.scan_data(ad)]
            )
        self.assertEqual(radio.slots_in_header(b"\x41" + bytes(16)), 0)

    def test_endpoint_identity_requires_both_service_hashes_and_cluster(self):
        header, slot = radio.advertisement("AB12", b"Profile")
        self.assertEqual(radio.slots_in_header(header), 1)
        self.assertEqual(radio.endpoint_from_slot(slot), ("AB12", b"Profile"))
        for index in (0, 1, 4, 8, 9, 16):
            changed = bytearray(slot)
            changed[index] ^= 0x80
            self.assertIsNone(radio.endpoint_from_slot(changed))

    def test_duplicate_service_instances_only_resolve_matching_characteristics(self):
        char = SimpleNamespace(uuid=radio.TO_PERIPHERAL)
        client = SimpleNamespace(
            services=[
                SimpleNamespace(uuid=radio.WEAVE_SERVICE, characteristics=[]),
                SimpleNamespace(uuid=radio.WEAVE_SERVICE, characteristics=[char]),
                SimpleNamespace(uuid="other-service", characteristics=[char]),
            ]
        )
        self.assertEqual(radio.characteristics(client, char.uuid), [char])

    def test_write_and_indicate_must_belong_to_one_socket_service(self):
        write = SimpleNamespace(uuid=radio.TO_PERIPHERAL, properties=["write"])
        indicate = SimpleNamespace(uuid=radio.FROM_PERIPHERAL, properties=["indicate"])

        def service(*chars):
            return SimpleNamespace(uuid=radio.WEAVE_SERVICE, characteristics=chars)

        client = SimpleNamespace(services=[service(write), service(indicate)])
        with self.assertRaises(TransportError):
            radio.socket_characteristics(client)
        client.services = [service(write, indicate), service()]
        self.assertEqual(radio.socket_characteristics(client), (write, indicate))


class RecordTests(unittest.IsolatedAsyncioTestCase):
    async def test_peripheral_uses_smaller_of_requested_and_radio_packet_size(self):
        wire = asyncio.Queue()
        peers = radio.IncomingLinks(AsyncMock())
        try:
            peers.write("1", radio.REQUEST[:5] + bytes.fromhex("0100"), wire.put, 182)
            self.assertEqual(
                await asyncio.wait_for(wire.get(), 1), bytes.fromhex("81000100b6")
            )
            self.assertEqual(peers.peers["1"].packet_size, 182)
        finally:
            await peers.close()

    async def test_two_centrals_complete_independent_full_duplex_streams(self):
        responses = {}

        async def serve(link):
            request = await link.receive()
            responses[request[:1]] = request
            await link.send(request[::-1])

        peers = radio.IncomingLinks(serve)

        async def client(peer, data):
            async def write(packet):
                peers.write(peer, packet, indicate)

            async def indicate(packet):
                central.packet(packet)

            central = radio.RecordLink(write)
            await write(radio.REQUEST)
            await central.ready.wait()
            await central.send_message(radio.INTRODUCTION)
            await central.send(data)
            return await central.receive()

        one = b"a" * 1000
        two = b"b" * 1500
        try:
            results = await asyncio.wait_for(
                asyncio.gather(client("1", one), client("2", two)), 5
            )
            self.assertEqual(results, [one[::-1], two[::-1]])
            self.assertEqual(responses, {b"a": one, b"b": two})
        finally:
            await peers.close()

    async def test_split_length_and_coalesced_records_like_apple_output_stream(self):
        receiver = radio.RecordLink(None)
        receiver.ready.set()

        async def write(packet):
            receiver.packet(packet)

        sender = radio.RecordLink(write)
        await sender.send_message(radio.SERVICE_HASH + b"\x00\x00")
        await sender.send_message(radio.SERVICE_HASH + b"\x00\x02ab\x00\x00\x00\x02cd")
        self.assertEqual(await receiver.receive(), b"ab")
        self.assertEqual(await receiver.receive(), b"cd")

    async def test_counter_overflow_and_wrong_service_fail_closed(self):
        for wire in (
            b"\x2cwrong counter",
            b"\x1cwrong prefix",
            b"\x1c" + radio.SERVICE_HASH + b"\xff" * 4,
        ):
            link = radio.RecordLink(None)
            link.ready.set()
            link.packet(wire)
            with self.assertRaises(TransportError):
                await link.receive()

    async def test_pause_rejects_new_socket_and_preserves_established_socket(self):
        peers = radio.IncomingLinks(AsyncMock())
        existing = radio.RecordLink(None)
        existing.ready.set()
        peers.peers["existing"] = existing
        visibility = AsyncMock()
        control = radio.AdvertisingControl(peers, visibility)
        await control.pause()
        with self.assertRaises(TransportError):
            peers.write("new", radio.REQUEST, None)
        peers.write(
            "existing", b"\x1c" + radio.SERVICE_HASH + b"\x00\x00\x00\x01x", None
        )
        self.assertEqual(await existing.receive(), b"x")
        await control.resume()
        self.assertTrue(peers.accepting)
        self.assertEqual(
            [args.args[0] for args in visibility.await_args_list], [False, True]
        )


class SlotConnectionTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.device = SimpleNamespace(address="12:34:56:78:90:AB")
        self.native = SimpleNamespace(
            on_disconnect=None,
            close=AsyncMock(),
            client=SimpleNamespace(connect=AsyncMock(), is_connected=True),
        )

    async def asyncTearDown(self):
        radio.unsubscribed(self.device.address)
        await radio.close_idle_connections()

    async def test_dial_adopts_discovered_connection_without_disconnecting_first(self):
        from unittest.mock import patch

        with (
            patch.object(radio.sys, "platform", "linux"),
            patch.object(
                radio, "NativeConnection", return_value=self.native
            ) as constructor,
        ):
            async with radio.native_connection(self.device, retain_slot=True) as first:
                self.assertIs(first, self.native)
            self.native.close.assert_not_awaited()
            async with radio.native_connection(self.device) as dial:
                self.assertIs(dial, self.native)
                self.native.close.assert_not_awaited()
            constructor.assert_called_once()
            self.native.client.connect.assert_awaited_once()
            self.native.close.assert_awaited_once()
        self.assertFalse(radio._idle)

    async def test_remote_inbound_subscription_pins_slot_until_unsubscribe(self):
        from unittest.mock import patch

        with (
            patch.object(radio.sys, "platform", "linux"),
            patch.object(radio, "NativeConnection", return_value=self.native),
            patch.object(radio, "SLOT_HANDOFF_SECONDS", 0),
            patch.object(radio.secrets, "randbelow", return_value=0),
        ):
            radio.subscribed(self.device.address)
            async with radio.native_connection(self.device, retain_slot=True):
                pass
            await asyncio.sleep(0)
            await asyncio.sleep(0)
            self.native.close.assert_not_awaited()
            _, retirement = radio._idle[self.device.address]
            radio.unsubscribed(self.device.address)
            await asyncio.wait_for(retirement, 1)
            self.native.close.assert_awaited_once()

    async def test_setup_retries_a_transient_error_before_exposing_a_session(self):
        from unittest.mock import patch

        operation = AsyncMock(side_effect=[OSError(), b"ready"])
        with patch.object(radio.asyncio, "sleep", new=AsyncMock()):
            self.assertEqual(await radio.retry_setup(operation), b"ready")
        self.assertEqual(operation.await_count, 2)

    async def test_incomplete_service_table_is_retried_with_a_new_client(self):
        from unittest.mock import patch

        _, raw = radio.advertisement("T123", b"fresh")
        self.native.client.services = []
        char = SimpleNamespace(uuid=radio.SLOT)
        ready = SimpleNamespace(
            client=SimpleNamespace(
                services=[
                    SimpleNamespace(uuid=radio.WEAVE_SERVICE, characteristics=[char])
                ],
                connect=AsyncMock(),
                is_connected=True,
                read_gatt_char=AsyncMock(return_value=raw),
            ),
            close=AsyncMock(),
        )
        with (
            patch.object(radio.sys, "platform", "linux"),
            patch.object(radio, "NativeConnection", side_effect=[self.native, ready]),
        ):
            result = await radio.retry_setup(lambda: radio.read_slot(self.device, 1))
        self.assertEqual(result, ("T123", b"fresh"))
        self.native.close.assert_awaited_once()
        ready.client.read_gatt_char.assert_awaited_once_with(char)
