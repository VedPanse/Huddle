"""BLE-only transport of length-delimited Nearby endpoint records."""

import asyncio
import base64
import binascii
import hashlib
import os
import re
import secrets
import sys
from collections import OrderedDict
from contextlib import AsyncExitStack, asynccontextmanager, suppress

from huddle_gatt import (
    FROM_PERIPHERAL,
    HUDDLE_SERVICE_ID,
    MAX_PACKET,
    TIMEOUT,
    TO_PERIPHERAL,
    WEAVE_SERVICE,
    TransportError,
)

SERVICE_HASH = hashlib.sha256(HUDDLE_SERVICE_ID.encode()).digest()[:3]
INTRODUCTION = (
    bytes.fromhex("000000080112070a03") + SERVICE_HASH + bytes.fromhex("1002")
)
REQUEST = bytes.fromhex("80000100010014")
CONFIRMATION = bytes.fromhex("8100010014")
SLOT = "00000000-0000-3000-8000-000000000000"
MAX_RECORD = 65536
SLOT_HANDOFF_SECONDS = 2
# The pinned SDK's Murmur3 x64-128 double-hash Bloom positions for HUDDLE_SERVICE_ID.
BLOOM_POSITIONS = (39, 48)


def advertisement(endpoint_id, info):
    endpoint = endpoint_id.encode("ascii")
    if len(endpoint) != 4 or not endpoint.isalnum() or not 1 <= len(info) <= 131:
        raise ValueError("invalid_endpoint_advertisement")
    inner = b"\x22" + SERVICE_HASH + endpoint + bytes([len(info)]) + info + bytes(8)
    slot = (
        b"\x48"
        + SERVICE_HASH
        + len(inner).to_bytes(4, "big")
        + inner
        + secrets.token_bytes(2)
    )
    bloom = bytearray(10)
    for position in (*BLOOM_POSITIONS, *(secrets.randbelow(80) for _ in range(5))):
        bloom[position // 8] |= 1 << (position % 8)
    return b"\x41" + bloom + hashlib.sha256(slot).digest()[:4] + bytes(2), slot


def endpoint_from_slot(slot):
    if slot[:4] != b"\x48" + SERVICE_HASH:
        return None
    size = int.from_bytes(slot[4:8], "big")
    inner = slot[8 : 8 + size]
    if len(inner) != size or inner[:4] != b"\x22" + SERVICE_HASH or len(inner) < 16:
        return None
    endpoint, length = inner[4:8], inner[8]
    if not endpoint.isalnum() or not 1 <= length <= 131 or 15 + length > size:
        return None
    return endpoint.decode("ascii"), bytes(inner[9 : 9 + length])


def scan_data(ad):
    native = ad.service_data.get(WEAVE_SERVICE)
    if native:
        yield bytes(native)
    if WEAVE_SERVICE in ad.service_uuids and ad.local_name and len(ad.local_name) <= 64:
        try:
            yield base64.b64decode(
                ad.local_name + "===", altchars=b"-_", validate=False
            )
        except (ValueError, binascii.Error):
            pass
        try:
            yield base64.a85decode(ad.local_name)
        except ValueError:
            pass


def slots_in_header(data):
    if not 15 <= len(data) <= 17 or data[0] >> 5 != 2:
        return 0
    if not all(data[1 + p // 8] & (1 << (p % 8)) for p in BLOOM_POSITIONS):
        return 0
    return data[0] & 15


def characteristics(client, uuid):
    return [
        c
        for service in client.services
        if service.uuid == WEAVE_SERVICE
        for c in service.characteristics
        if c.uuid == uuid
    ]


def socket_characteristics(client):
    candidates = []
    for service in client.services:
        if service.uuid != WEAVE_SERVICE:
            continue
        writes = [
            c
            for c in service.characteristics
            if c.uuid == TO_PERIPHERAL and "write" in c.properties
        ]
        indications = [
            c
            for c in service.characteristics
            if c.uuid == FROM_PERIPHERAL and "indicate" in c.properties
        ]
        if len(writes) == 1 and len(indications) == 1:
            candidates.append((writes[0], indications[0]))
    if len(candidates) != 1:
        raise TransportError("ambiguous_or_missing_weave_socket")
    return candidates[0]


# On BlueZ, disconnecting one client of a Device1 can sever every socket to
# that address. A slot read and a live channel must never own it concurrently.
_device_access = {}


@asynccontextmanager
async def device_access(device):
    key = device.address
    lock, count = _device_access.get(key, (asyncio.Lock(), 0))
    _device_access[key] = lock, count + 1
    try:
        async with lock:
            yield
    finally:
        _, count = _device_access[key]
        if count == 1:
            del _device_access[key]
        else:
            _device_access[key] = lock, count - 1


# A Device1 link belongs to the adapter, not to a BleakClient instance.
# A second local or remote role can start using it while slot reads complete.
_idle = {}
_inbound = {}


def subscribed(address):
    _inbound[address.upper()] = asyncio.Event()


def unsubscribed(address):
    event = _inbound.pop(address.upper(), None)
    if event is not None:
        event.set()


class NativeConnection:
    def __init__(self, device):
        from bleak import BleakClient

        self.on_disconnect = None
        loop = asyncio.get_running_loop()

        def disconnected(_):
            loop.call_soon_threadsafe(self._lost)

        self.client = BleakClient(
            device,
            disconnected_callback=disconnected,
            services=[WEAVE_SERVICE],
            timeout=TIMEOUT,
        )

    def _lost(self):
        if self.on_disconnect is not None:
            self.on_disconnect()

    async def close(self):
        from bleak.exc import BleakError

        with suppress(BleakError, OSError, TimeoutError):
            await asyncio.wait_for(self.client.disconnect(), TIMEOUT)


async def retire_idle(device, connection):
    address = device.address.upper()
    # Give the application the chance to adopt the already-discovered GATT
    # client. Desynchronize simultaneous slot reads on two nearby computers.
    await asyncio.sleep(SLOT_HANDOFF_SECONDS + secrets.randbelow(500) / 1000)
    while True:
        event = _inbound.get(address)
        if event is not None:
            await event.wait()
        async with device_access(device):
            if address in _inbound:
                continue
            if _idle.get(address, (None,))[0] is connection:
                del _idle[address]
                await connection.close()
            return


async def close_idle_connections():
    """Release any discovery-slot clients after the application's live sessions stop."""
    cached = list(_idle.values())
    _idle.clear()
    for _, retirement in cached:
        retirement.cancel()
    await asyncio.gather(
        *(retirement for _, retirement in cached), return_exceptions=True
    )
    await asyncio.gather(*(connection.close() for connection, _ in cached))


@asynccontextmanager
async def native_connection(device, retain_slot=False):
    address = device.address.upper()
    async with device_access(device):
        cached = _idle.pop(address, None)
        if cached:
            connection, retirement = cached
            retirement.cancel()
        if not cached or not connection.client.is_connected:
            connection = NativeConnection(device)
            await connection.client.connect()
        success = False
        try:
            yield connection
            success = True
        finally:
            connection.on_disconnect = None
            if (
                sys.platform.startswith("linux")
                and connection.client.is_connected
                and (address in _inbound or success and retain_slot and len(_idle) < 8)
            ):
                task = asyncio.create_task(retire_idle(device, connection))
                _idle[address] = connection, task
            else:
                await connection.close()


async def retry_setup(operation):
    """Retry only connection setup, before exposing a Nearby session to a caller."""
    from bleak.exc import BleakError

    for attempt in range(3):
        try:
            return await operation()
        except (BleakError, OSError, TimeoutError, TransportError) as error:
            if attempt == 2 or (
                isinstance(error, TransportError) and str(error) != "link_disconnected"
            ):
                raise
            await asyncio.sleep((attempt + 1) * 0.2 + secrets.randbelow(400) / 1000)


def bluez_adapter():
    name = os.environ.get("HUDDLE_BLUEZ_ADAPTER")
    if name is not None and not re.fullmatch(r"hci[0-9]{1,5}", name):
        raise TransportError("invalid_bluez_adapter")
    return name


async def read_slot(device, count):
    from bleak.exc import BleakError

    async with native_connection(device, retain_slot=True) as connection:
        client = connection.client
        slots = [
            char
            for index in range(count)
            for char in characteristics(client, SLOT[:-1] + format(index, "x"))
        ]
        if not slots:
            # BlueZ can publish ServicesResolved while a just-restarted
            # peripheral's application characteristics are still absent.
            raise BleakError("advertisement_slot_unavailable")
        for char in slots:
            peer = endpoint_from_slot(await client.read_gatt_char(char))
            if peer:
                return peer
    return None


async def discover(on_ready=None):
    """Yield verified public endpoint advertisements. No socket introduction or admission occurs."""
    from bleak import BleakScanner
    from bleak.exc import BleakError

    queue = asyncio.Queue(maxsize=32)
    recent = OrderedDict()
    loop = asyncio.get_running_loop()

    def found(device, ad):
        if queue.full() or not device.address or device.address == "00:00:00:00:00:00":
            return
        for data in scan_data(ad):
            count = slots_in_header(data)
            endpoint = endpoint_from_slot(data)
            if count or endpoint:
                key = (device.address, data)
                if recent.get(key, (-120, None))[0] + 10 > loop.time():
                    return
                endpoint = endpoint or recent.get(key, (0, None))[1]
                recent[key] = loop.time(), endpoint
                recent.move_to_end(key)
                if len(recent) > 64:
                    recent.popitem(last=False)
                queue.put_nowait((device, count, endpoint, key))
                return

    # Service-data-only advertisements can omit the list-of-services AD structure.
    bluez = {"filters": {"DuplicateData": True}}
    if sys.platform.startswith("linux") and (adapter := bluez_adapter()):
        bluez["adapter"] = adapter
    async with BleakScanner(detection_callback=found, bluez=bluez):
        if on_ready:
            on_ready()
        while True:
            device, count, endpoint, key = await queue.get()
            if endpoint:
                yield device, *endpoint
                continue

            if device.address in _device_access or device.address.upper() in _inbound:
                continue

            try:
                peer = await asyncio.wait_for(
                    retry_setup(
                        lambda device=device, count=count: read_slot(device, count)
                    ),
                    TIMEOUT,
                )
            except (TimeoutError, BleakError, OSError):
                continue
            if peer:
                if key in recent:
                    recent[key] = loop.time(), peer
                yield device, *peer


class RecordLink:
    """One peer's Weave and endpoint-channel stream. Callbacks run on the owning loop."""

    def __init__(self, write_packet, packet_size=20):
        self.packet_size = packet_size
        self.write_packet = write_packet
        self.out_counter = 1
        self.in_counter = 1
        self.incoming = asyncio.Queue(maxsize=16)
        self.socket_message = None
        self.stream = bytearray()
        self.send_lock = asyncio.Lock()
        self.closed = False
        self.ready = asyncio.Event()
        self.needs_intro = False

    def close(self):
        self.closed = True
        self.ready.set()
        while not self.incoming.empty():
            self.incoming.get_nowait()
        self.incoming.put_nowait(None)

    async def receive(self):
        if self.closed:
            raise TransportError("link_disconnected")
        record = await self.incoming.get()
        if record is None:
            raise TransportError("link_disconnected")
        return record

    async def send_message(self, data):
        capacity = self.packet_size - 1
        for offset in range(0, len(data), capacity):
            if self.closed:
                raise TransportError("link_disconnected")
            first = offset == 0
            last = offset + capacity >= len(data)
            header = (self.out_counter << 4) | (8 if first else 0) | (4 if last else 0)
            self.out_counter = (self.out_counter + 1) % 8
            await asyncio.wait_for(
                self.write_packet(bytes([header]) + data[offset : offset + capacity]),
                TIMEOUT,
            )

    async def send(self, record):
        if not 1 <= len(record) <= MAX_RECORD:
            raise ValueError("invalid_record_length")
        async with self.send_lock:
            try:
                await self.send_message(
                    SERVICE_HASH + len(record).to_bytes(4, "big") + record
                )
            except BaseException:
                self.close()
                raise

    def packet(self, packet):
        if self.closed:
            return
        if not self.ready.is_set() and not self.needs_intro:
            selected = int.from_bytes(packet[3:5], "big")
            if (
                len(packet) == 5
                and packet[:3] == CONFIRMATION[:3]
                and 20 <= selected <= self.packet_size
            ):
                self.packet_size = selected
                self.ready.set()
            else:
                self.close()
            return
        if not 1 < len(packet) <= self.packet_size:
            self.close()
            return
        header = packet[0]
        if (
            header & 0x83
            or header >> 4 != self.in_counter
            or bool(header & 8) != (self.socket_message is None)
        ):
            self.close()
            return
        self.in_counter = (self.in_counter + 1) % 8
        if self.socket_message is None:
            self.socket_message = bytearray()
        self.socket_message.extend(packet[1:])
        if len(self.socket_message) > MAX_RECORD + 7:
            self.close()
        elif header & 4:
            message, self.socket_message = self.socket_message, None
            if self.needs_intro:
                if message != INTRODUCTION:
                    self.close()
                    return
                self.needs_intro = False
                self.ready.set()
            elif message[:3] == SERVICE_HASH:
                self.stream.extend(message[3:])
                while len(self.stream) >= 4:
                    length = int.from_bytes(self.stream[:4], "big")
                    if not 1 <= length <= MAX_RECORD:
                        self.close()
                        return
                    if len(self.stream) < length + 4:
                        break
                    if self.incoming.full():
                        self.close()
                        return
                    self.incoming.put_nowait(bytes(self.stream[4 : 4 + length]))
                    del self.stream[: 4 + length]
            else:
                self.close()


@asynccontextmanager
async def _weave_connection(device):
    loop = asyncio.get_running_loop()
    async with native_connection(device) as connection:
        client = connection.client
        write_char, indication = socket_characteristics(client)

        async def write(packet):
            await client.write_gatt_char(write_char, packet, response=True)

        link = RecordLink(write)
        connection.on_disconnect = link.close
        subscribed_to_peer = False
        try:
            await client.start_notify(
                indication,
                lambda _, value: loop.call_soon_threadsafe(link.packet, bytes(value)),
            )
            subscribed_to_peer = True
            # The short ATT write size is safe for writes with response too.
            link.packet_size = max(
                20, min(MAX_PACKET, write_char.max_write_without_response_size)
            )
            await write(REQUEST[:5] + link.packet_size.to_bytes(2, "big"))
            await link.ready.wait()
            await link.send_message(INTRODUCTION)
            yield link
        finally:
            link.close()
            if subscribed_to_peer and client.is_connected:
                from bleak.exc import BleakError

                with suppress(BleakError, OSError, TimeoutError):
                    await asyncio.wait_for(client.stop_notify(indication), TIMEOUT)


@asynccontextmanager
async def central_link(device):
    async with AsyncExitStack() as stack:

        async def open_socket():
            return await asyncio.wait_for(
                stack.enter_async_context(_weave_connection(device)), 5
            )

        link = await asyncio.wait_for(retry_setup(open_socket), TIMEOUT)
        yield link


@asynccontextmanager
async def advertise(endpoint_id, endpoint_info, on_connection):
    header, slot = advertisement(endpoint_id, endpoint_info)
    if sys.platform == "win32":
        from nearby_radio_win import publish
    elif sys.platform.startswith("linux"):
        from nearby_radio_linux import publish
    else:
        raise TransportError("unsupported_platform")
    async with publish(header, slot, on_connection) as control:
        yield control


class IncomingLinks:
    """Map each GATT client's writes to its own subscribed indication channel."""

    def __init__(self, on_connection):
        self.on_connection = on_connection
        self.accepting = True
        self.peers = {}
        self.tasks = set()

    def write(self, peer, packet, indicate, maximum_packet=20):
        if peer in self.peers:
            self.peers[peer].packet(packet)
            return
        if (
            not self.accepting
            or len(self.peers) >= 16
            or len(packet) != 7
            or packet[0] != 0x80
        ):
            raise TransportError("invalid_connection_request")
        minimum = int.from_bytes(packet[1:3], "big")
        maximum = int.from_bytes(packet[3:5], "big")
        size = int.from_bytes(packet[5:], "big")
        if not minimum <= 1 <= maximum or (size and size < 20):
            raise TransportError("unsupported_weave_version")
        packet_size = min(size or MAX_PACKET, MAX_PACKET, maximum_packet)
        if packet_size < 20:
            raise TransportError("insufficient_att_mtu")
        link = RecordLink(indicate, packet_size)
        link.needs_intro = True
        self.peers[peer] = link

        async def serve():
            try:
                confirmation = CONFIRMATION[:3] + packet_size.to_bytes(2, "big")
                await asyncio.wait_for(indicate(confirmation), TIMEOUT)
                await asyncio.wait_for(link.ready.wait(), TIMEOUT)
                if not link.closed:
                    await self.on_connection(link)
            finally:
                if self.peers.get(peer) is link:
                    self.peers.pop(peer)
                link.close()

        task = asyncio.create_task(serve())
        self.tasks.add(task)
        task.add_done_callback(self._done)

    def _done(self, task):
        self.tasks.discard(task)
        if not task.cancelled():
            task.exception()

    def disconnect(self, peer):
        if link := self.peers.pop(peer, None):
            link.close()

    async def close(self):
        for link in self.peers.values():
            link.close()
        for task in self.tasks:
            task.cancel()
        await asyncio.gather(*self.tasks, return_exceptions=True)


class AdvertisingControl:
    """Suspend discovery while preserving the established socket service."""

    def __init__(self, peers, set_discoverable):
        self.peers = peers
        self.set_discoverable = set_discoverable

    async def pause(self):
        if self.peers.accepting:
            self.peers.accepting = False
            await self.set_discoverable(False)

    async def resume(self):
        if not self.peers.accepting:
            await self.set_discoverable(True)
            self.peers.accepting = True
