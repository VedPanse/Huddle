"""BlueZ local GATT service. AcquireNotify binds each indication FD to a single Device1."""

# D-Bus methods and properties require literal wire signatures as annotations.
# ruff: noqa: F821
import asyncio
import socket
from contextlib import asynccontextmanager

from dbus_fast import BusType, DBusError, Message, MessageType, PropertyAccess, Variant
from dbus_fast.aio import MessageBus
from dbus_fast.service import ServiceInterface, dbus_property, method

from huddle_gatt import (
    FROM_PERIPHERAL,
    TIMEOUT,
    TO_PERIPHERAL,
    WEAVE_SERVICE,
    TransportError,
)
from nearby_radio import (
    SLOT,
    AdvertisingControl,
    IncomingLinks,
    bluez_adapter,
    subscribed,
    unsubscribed,
)

APP = "/org/huddle/nearby"
SERVICE = APP + "/service0"
ADVERTISEMENT = "/org/huddle/advertisement"
READ = PropertyAccess.READ
MANAGER = "org.bluez.GattManager1"
AD_MANAGER = "org.bluez.LEAdvertisingManager1"


class Service(ServiceInterface):
    def __init__(self):
        super().__init__("org.bluez.GattService1")

    @dbus_property(access=READ)
    def UUID(self) -> "s":
        return WEAVE_SERVICE

    @dbus_property(access=READ)
    def Primary(self) -> "b":
        return True


class Characteristic(ServiceInterface):
    def __init__(self, uuid, flag):
        super().__init__("org.bluez.GattCharacteristic1")
        self.uuid = uuid
        self.flag = flag

    @dbus_property(access=READ)
    def UUID(self) -> "s":
        return self.uuid

    @dbus_property(access=READ)
    def Flags(self) -> "as":
        return [self.flag]

    @dbus_property(access=READ)
    def Service(self) -> "o":
        return SERVICE


class Slot(Characteristic):
    def __init__(self, slot):
        super().__init__(SLOT, "read")
        self.slot = slot

    @method()
    def ReadValue(self, options: "a{sv}") -> "ay":
        offset = options.get("offset")
        return self.slot[offset.value if offset else 0 :]


class Advertisement(ServiceInterface):
    def __init__(self, header):
        super().__init__("org.bluez.LEAdvertisement1")
        self.header = header

    @dbus_property(access=READ)
    def Type(self) -> "s":
        return "peripheral"

    @dbus_property(access=READ)
    def Discoverable(self) -> "b":
        return True

    @dbus_property(access=READ)
    def ServiceUUIDs(self) -> "as":
        return [WEAVE_SERVICE]

    @dbus_property(access=READ)
    def ServiceData(self) -> "a{sv}":
        return {WEAVE_SERVICE: Variant("ay", self.header)}

    @method()
    def Release(self):
        pass


class Indications(Characteristic):
    def __init__(self, peers, bus):
        super().__init__(FROM_PERIPHERAL, "indicate")
        self.peers = peers
        self.bus = bus
        self.loop = asyncio.get_running_loop()
        self.channels = {}
        self.packet_sizes = {}
        self.acks = {}
        self.barriers = set()
        # BlueZ before 5.80 broadcasts acquired indications and invokes
        # Confirm() without a device argument. A targeted FD confirmation is
        # positive runtime evidence of the newer, per-client path.
        self.targeted = False
        self.unknown_subscriber = False
        self.safe_to_indicate = asyncio.Event()
        self.safe_to_indicate.set()

    def subscription_changed(self):
        if self.targeted or (len(self.channels) <= 1 and not self.unknown_subscriber):
            self.safe_to_indicate.set()
        else:
            self.safe_to_indicate.clear()
            for peer, ack in list(self.acks.items()):
                if not ack.done():
                    ack.set_result(False)
                    self.peers.disconnect(peer)

    @method()
    def StartNotify(self):
        # If AcquireNotify failed, bluetoothd may enable the CCC anyway. Its
        # fallback callback lacks a peer identity. Keep legacy sends disabled.
        self.unknown_subscriber = True
        self.subscription_changed()

    @method()
    def StopNotify(self):
        # bluetoothd calls this when the unacquired CCC session is released.
        self.unknown_subscriber = False
        self.subscription_changed()

    @method()
    def Confirm(self):
        if self.targeted or self.unknown_subscriber or len(self.channels) != 1:
            return
        peer = next(iter(self.channels))
        ack = self.acks.get(peer)
        if ack and not ack.done():
            ack.set_result(True)

    def disconnect(self, peer):
        self.packet_sizes.pop(peer, None)
        channel = self.channels.pop(peer, None)
        if channel:
            unsubscribed(peer.rsplit("/dev_", 1)[-1].replace("_", ":"))
            self.loop.remove_reader(channel)
            channel.close()
        self.peers.disconnect(peer)
        ack = self.acks.pop(peer, None)
        if ack and not ack.done():
            ack.set_result(False)
        self.subscription_changed()

    async def send(self, peer, packet):
        await self.safe_to_indicate.wait()
        channel = self.channels.get(peer)
        if channel is None or peer in self.acks:
            raise TransportError("indication_unavailable")
        ack = self.loop.create_future()
        self.acks[peer] = ack
        try:
            await self.loop.sock_sendall(channel, packet)
            if not await ack:
                raise TransportError("indication_failed")
        finally:
            self.acks.pop(peer, None)

    @dbus_property(access=READ)
    def NotifyAcquired(self) -> "b":
        return bool(self.channels)

    @method()
    def AcquireNotify(self, options: "a{sv}") -> "hq":
        peer = options["device"].value
        if peer in self.channels or len(self.channels) >= 16:
            raise DBusError(
                "org.bluez.Error.NotPermitted", "Indication channel unavailable"
            )
        channel, native = socket.socketpair(type=socket.SOCK_SEQPACKET)
        channel.setblocking(False)
        self.channels[peer] = channel
        subscribed(peer.rsplit("/dev_", 1)[-1].replace("_", ":"))
        self.subscription_changed()
        self.packet_sizes[peer] = options["mtu"].value - 3

        def acknowledged():
            try:
                data = channel.recv(16)
            except BlockingIOError:
                return
            except OSError:
                data = b""
            ack = self.acks.get(peer)
            if data == b"\x01" and ack and not ack.done():
                self.targeted = True
                self.subscription_changed()
                ack.set_result(True)
            else:
                self.disconnect(peer)

        self.loop.add_reader(channel, acknowledged)

        # dbus-fast sends SCM_RIGHTS asynchronously. Keep the source descriptor
        # until a subsequent bus reply proves the AcquireNotify response was sent.
        async def release_descriptor():
            try:
                await self.bus.call(
                    Message(
                        destination="org.freedesktop.DBus",
                        path="/org/freedesktop/DBus",
                        interface="org.freedesktop.DBus",
                        member="GetId",
                    )
                )
            finally:
                native.close()

        task = asyncio.create_task(release_descriptor())
        self.barriers.add(task)
        task.add_done_callback(self.barriers.discard)
        return [native.fileno(), min(517, options["mtu"].value)]


class Writes(Characteristic):
    def __init__(self, indications):
        super().__init__(TO_PERIPHERAL, "write")
        self.indications = indications

    @method()
    def WriteValue(self, value: "ay", options: "a{sv}"):
        peer = options["device"].value
        if (
            (
                not self.indications.safe_to_indicate.is_set()
                and peer not in self.indications.peers.peers
            )
            or peer not in self.indications.channels
            or (options.get("offset") and options["offset"].value)
        ):
            raise DBusError("org.bluez.Error.NotPermitted", "Subscribe before writing")
        try:
            self.indications.peers.write(
                peer,
                bytes(value),
                lambda data: self.indications.send(peer, data),
                self.indications.packet_sizes[peer],
            )
        except TransportError:
            raise DBusError(
                "org.bluez.Error.Failed", "Invalid socket request"
            ) from None


@asynccontextmanager
async def publish(header, slot, on_connection):
    bus = await MessageBus(bus_type=BusType.SYSTEM, negotiate_unix_fd=True).connect()

    async def call(
        path, interface, member, signature="", body=None, destination="org.bluez"
    ):
        reply = await asyncio.wait_for(
            bus.call(
                Message(
                    destination=destination,
                    path=path,
                    interface=interface,
                    member=member,
                    signature=signature,
                    body=body or [],
                )
            ),
            TIMEOUT,
        )
        if reply.message_type == MessageType.ERROR:
            raise TransportError("bluez_registration_failed")
        return reply.body

    peers = IncomingLinks(on_connection)
    indications = Indications(peers, bus)
    try:
        daemon = "org.freedesktop.DBus"
        (owner,) = await call(
            "/org/freedesktop/DBus",
            daemon,
            "GetNameOwner",
            "s",
            ["org.bluez"],
            destination=daemon,
        )

        def allow_bluez(msg):
            if (
                msg.message_type == MessageType.METHOD_CALL
                and msg.sender != owner
                and (msg.path == ADVERTISEMENT or msg.path.startswith(APP + "/"))
                and msg.interface
                in ("org.bluez.GattCharacteristic1", "org.bluez.LEAdvertisement1")
            ):
                return Message.new_error(
                    msg, "org.freedesktop.DBus.Error.AccessDenied", "BlueZ required"
                )
            return None

        bus.add_message_handler(allow_bluez)
        (objects,) = await call(
            "/", "org.freedesktop.DBus.ObjectManager", "GetManagedObjects"
        )
        requested_adapter = bluez_adapter()
        adapter = next(
            (
                p
                for p, obj in objects.items()
                if (requested_adapter is None or p == "/org/bluez/" + requested_adapter)
                and MANAGER in obj
                and AD_MANAGER in obj
                and obj.get("org.bluez.Adapter1", {})
                .get("Powered", Variant("b", False))
                .value
            ),
            None,
        )
        if adapter is None:
            raise TransportError("bluez_peripheral_unavailable")
        bus.export(SERVICE, Service())
        bus.export(SERVICE + "/slot", Slot(slot))
        bus.export(SERVICE + "/write", Writes(indications))
        bus.export(SERVICE + "/indicate", indications)
        bus.export(ADVERTISEMENT, Advertisement(header))
        await call(adapter, MANAGER, "RegisterApplication", "oa{sv}", [APP, {}])
        try:
            visible = False

            async def set_discoverable(enabled):
                nonlocal visible
                if enabled == visible:
                    return
                if enabled:
                    await call(
                        adapter,
                        AD_MANAGER,
                        "RegisterAdvertisement",
                        "oa{sv}",
                        [ADVERTISEMENT, {}],
                    )
                else:
                    await call(
                        adapter,
                        AD_MANAGER,
                        "UnregisterAdvertisement",
                        "o",
                        [ADVERTISEMENT],
                    )
                visible = enabled

            await set_discoverable(True)
            try:
                yield AdvertisingControl(peers, set_discoverable)
            finally:
                await set_discoverable(False)
        finally:
            await call(adapter, MANAGER, "UnregisterApplication", "o", [APP])
    finally:
        for peer in list(indications.channels):
            indications.disconnect(peer)
        await peers.close()
        bus.disconnect()
