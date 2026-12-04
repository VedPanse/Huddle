"""Exercise the desktop WinRT registration and callback contract without a live radio."""

import asyncio
import importlib.util
import sys
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock, Mock, patch
from uuid import UUID

import nearby_radio as radio


class Buffer(bytes):
    @property
    def length(self):
        return len(self)


class Writer:
    def write_bytes(self, value, /):
        if not isinstance(value, bytes):
            raise TypeError("byte buffer required")
        self.data = Buffer(value)

    def detach_buffer(self):
        return self.data


class WindowsProvider:
    def __init__(self, props, status):
        self.props = props
        self.status = status
        self.service = self
        self.characteristics = {}
        self.targets = asyncio.Queue()
        self.stop_advertising = Mock()
        self.remove_advertisement_status_changed = Mock()
        self.update_advertising_parameters = Mock()

    def add_advertisement_status_changed(self, handler, /):
        self.status_changed = handler
        return 1

    def start_advertising_with_parameters(self, params, /):
        self.parameters = params
        self.status_changed(self, SimpleNamespace(status=self.status))

    async def create_characteristic_async(self, uuid, params, /):
        if not isinstance(uuid, UUID):
            raise TypeError("UUID required")
        if uuid == UUID(radio.SLOT):
            assert params.characteristic_properties == self.props.READ
            assert isinstance(params.static_value, Buffer)
        elif uuid == UUID(radio.TO_PERIPHERAL):
            assert params.characteristic_properties == self.props.WRITE
        elif uuid == UUID(radio.FROM_PERIPHERAL):
            assert params.characteristic_properties == self.props.INDICATE
            assert not hasattr(params, "static_value")
        else:
            raise ValueError("unexpected GATT characteristic")
        char = SimpleNamespace(
            params=params,
            subscribed_clients=[],
            remove_write_requested=Mock(),
            remove_subscribed_clients_changed=Mock(),
            notify_value_for_subscribed_client_async=self.indicate,
        )

        def add_writer(handler):
            char.written = handler
            return 2

        char.add_write_requested = add_writer
        char.add_subscribed_clients_changed = Mock(return_value=3)
        self.characteristics[str(uuid)] = char
        return SimpleNamespace(characteristic=char, error=0)

    async def indicate(self, value, client, /):
        await self.targets.put((value, client))
        return SimpleNamespace(status=0)


def load_provider(status_value=1):
    gatt_path = "winrt.windows.devices.bluetooth.genericattributeprofile"
    props = SimpleNamespace(READ=2, WRITE=8, INDICATE=32)
    status = SimpleNamespace(
        STARTED=1, ABORTED=2, STOPPED=3, STARTED_WITHOUT_ALL_ADVERTISEMENT_DATA=4
    )
    provider = WindowsProvider(props, status_value)
    factory = AsyncMock(
        return_value=SimpleNamespace(error=0, service_provider=provider)
    )
    modules = {
        gatt_path: SimpleNamespace(
            GattServiceProvider=SimpleNamespace(create_async=factory),
            GattCharacteristicProperties=props,
            GattCommunicationStatus=SimpleNamespace(SUCCESS=0),
            GattServiceProviderAdvertisementStatus=status,
            GattLocalCharacteristicParameters=SimpleNamespace,
            GattServiceProviderAdvertisingParameters=SimpleNamespace,
        ),
        "winrt.windows.devices.bluetooth": SimpleNamespace(
            BluetoothError=SimpleNamespace(SUCCESS=0)
        ),
        "winrt.windows.storage.streams": SimpleNamespace(DataWriter=Writer),
    }
    with patch.dict(sys.modules, modules):
        spec = importlib.util.spec_from_file_location(
            "radio_win_contract", Path(__file__).with_name("nearby_radio_win.py")
        )
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
    return module, provider, factory


class WindowsRadioTests(unittest.IsolatedAsyncioTestCase):
    async def test_publishes_static_slot_then_indicates_only_to_writer_using_its_mtu(
        self,
    ):
        module, provider, factory = load_provider()
        header, slot = radio.advertisement("TEST", b"Windows")

        async def session(link):
            await link.send((await link.receive())[::-1])

        async with module.publish(header, slot, session) as control:
            factory.assert_awaited_once_with(UUID(radio.WEAVE_SERVICE))
            self.assertEqual(provider.parameters.service_data, header)
            self.assertTrue(provider.parameters.is_connectable)
            self.assertTrue(provider.parameters.is_discoverable)
            self.assertEqual(
                provider.characteristics[radio.SLOT].params.static_value, slot
            )
            write = provider.characteristics[radio.TO_PERIPHERAL]
            indicate = provider.characteristics[radio.FROM_PERIPHERAL]

            def subscriber(device):
                return SimpleNamespace(
                    session=SimpleNamespace(
                        device_id=SimpleNamespace(id=device), max_pdu_size=103
                    ),
                    max_notification_size=77,
                )

            source = subscriber("sender")
            indicate.subscribed_clients = [subscriber("bystander"), source]

            async def att(data):
                done = asyncio.Event()
                req = SimpleNamespace(
                    offset=0,
                    value=Buffer(data),
                    respond=Mock(),
                    respond_with_protocol_error=Mock(),
                )
                args = SimpleNamespace(
                    session=source.session,
                    get_deferral=lambda: SimpleNamespace(complete=done.set),
                    get_request_async=AsyncMock(return_value=req),
                )
                write.written(write, args)
                await asyncio.wait_for(done.wait(), 2)
                req.respond.assert_called_once()
                req.respond_with_protocol_error.assert_not_called()

            central = radio.RecordLink(att, 100)
            await att(radio.REQUEST[:5] + bytes.fromhex("0064"))
            confirmation, target = await asyncio.wait_for(provider.targets.get(), 2)
            self.assertIs(target, source)
            self.assertEqual(confirmation, bytes.fromhex("810001004d"))
            central.packet(confirmation)
            await central.send_message(radio.INTRODUCTION)
            await control.pause()
            self.assertFalse(provider.parameters.is_discoverable)
            await central.send(b"two handles")
            output, target = await asyncio.wait_for(provider.targets.get(), 2)
            self.assertIs(target, source)
            central.packet(output)
            self.assertEqual(await central.receive(), b"seldnah owt")
            await control.resume()
            self.assertTrue(provider.parameters.is_discoverable)
            self.assertEqual(provider.parameters.service_data, header)
        provider.stop_advertising.assert_called_once()
        provider.remove_advertisement_status_changed.assert_called_once_with(1)
        write.remove_write_requested.assert_called_once_with(2)
        indicate.remove_subscribed_clients_changed.assert_called_once_with(3)

    async def test_partial_advertisement_is_reported_as_failed(self):
        module, provider, _ = load_provider(status_value=4)
        with self.assertRaisesRegex(radio.TransportError, "advertising_failed"):
            async with module.publish(b"header", b"slot", AsyncMock()):
                self.fail("provider signaled partial service data")
        provider.stop_advertising.assert_called_once()
