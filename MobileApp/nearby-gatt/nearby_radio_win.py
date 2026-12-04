"""Windows GATT service provider for a regular Nearby BLE advertisement and Weave socket."""

import asyncio
from contextlib import asynccontextmanager
from uuid import UUID

from winrt.windows.devices.bluetooth import BluetoothError
from winrt.windows.devices.bluetooth.genericattributeprofile import (
    GattCharacteristicProperties,
    GattCommunicationStatus,
    GattLocalCharacteristicParameters,
    GattServiceProvider,
    GattServiceProviderAdvertisementStatus,
    GattServiceProviderAdvertisingParameters,
)
from winrt.windows.storage.streams import DataWriter

from huddle_gatt import (
    FROM_PERIPHERAL,
    MAX_PACKET,
    TIMEOUT,
    TO_PERIPHERAL,
    WEAVE_SERVICE,
    TransportError,
)
from nearby_radio import SLOT, AdvertisingControl, IncomingLinks


def buffer(data):
    writer = DataWriter()
    writer.write_bytes(data)
    return writer.detach_buffer()


@asynccontextmanager
async def publish(header, slot, on_connection):
    loop = asyncio.get_running_loop()
    peers = IncomingLinks(on_connection)
    result = await GattServiceProvider.create_async(UUID(WEAVE_SERVICE))
    if result.error != BluetoothError.SUCCESS:
        raise TransportError("windows_gatt_unavailable")
    provider = result.service_provider

    async def characteristic(uuid, properties, *, value=None):
        params = GattLocalCharacteristicParameters()
        params.characteristic_properties = properties
        if value is not None:
            params.static_value = buffer(value)
        result = await provider.service.create_characteristic_async(UUID(uuid), params)
        if result.error != BluetoothError.SUCCESS:
            raise TransportError("windows_characteristic_failed")
        return result.characteristic

    await characteristic(SLOT, GattCharacteristicProperties.READ, value=slot)
    writes = await characteristic(TO_PERIPHERAL, GattCharacteristicProperties.WRITE)
    indications = await characteristic(
        FROM_PERIPHERAL, GattCharacteristicProperties.INDICATE
    )
    ready = loop.create_future()

    def status_changed(_, args):
        status = args.status

        def update():
            if ready.done():
                return
            if status == GattServiceProviderAdvertisementStatus.STARTED:
                ready.set_result(True)
            elif status in (
                GattServiceProviderAdvertisementStatus.ABORTED,
                GattServiceProviderAdvertisementStatus.STARTED_WITHOUT_ALL_ADVERTISEMENT_DATA,
                GattServiceProviderAdvertisementStatus.STOPPED,
            ):
                ready.set_exception(TransportError("windows_advertising_failed"))

        loop.call_soon_threadsafe(update)

    def clients():
        return {c.session.device_id.id: c for c in indications.subscribed_clients}

    def updated(*_):
        def prune():
            for peer in peers.peers.keys() - clients().keys():
                peers.disconnect(peer)

        loop.call_soon_threadsafe(prune)

    def written(_, args):
        deferral = args.get_deferral()

        async def handle():
            try:
                req = await args.get_request_async()
                if req is None:
                    return
                peer = args.session.device_id.id
                recipient = clients().get(peer)
                if recipient is None or req.offset or req.value.length > MAX_PACKET:
                    req.respond_with_protocol_error(0x0D)
                    return

                async def indicate(data):
                    result = await indications.notify_value_for_subscribed_client_async(
                        buffer(data), recipient
                    )
                    if result.status != GattCommunicationStatus.SUCCESS:
                        raise TransportError("windows_indication_failed")

                try:
                    peers.write(
                        peer,
                        bytes(req.value),
                        indicate,
                        min(
                            recipient.max_notification_size,
                            args.session.max_pdu_size - 3,
                        ),
                    )
                except TransportError:
                    req.respond_with_protocol_error(0x0E)
                else:
                    req.respond()
            finally:
                deferral.complete()

        asyncio.run_coroutine_threadsafe(handle(), loop)

    write_token = writes.add_write_requested(written)
    clients_token = indications.add_subscribed_clients_changed(updated)
    status_token = provider.add_advertisement_status_changed(status_changed)
    try:
        params = GattServiceProviderAdvertisingParameters()
        params.is_discoverable = True
        params.is_connectable = True
        params.service_data = buffer(header)
        provider.start_advertising_with_parameters(params)
        await asyncio.wait_for(ready, TIMEOUT)

        async def set_discoverable(enabled):
            # Keep the service connected for existing per-client indications.
            params.is_discoverable = enabled
            params.service_data = buffer(header if enabled else b"")
            provider.update_advertising_parameters(params)

        yield AdvertisingControl(peers, set_discoverable)
    finally:
        try:
            provider.stop_advertising()
        finally:
            writes.remove_write_requested(write_token)
            indications.remove_subscribed_clients_changed(clients_token)
            provider.remove_advertisement_status_changed(status_token)
            await peers.close()
