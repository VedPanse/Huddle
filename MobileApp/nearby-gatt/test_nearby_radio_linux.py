import asyncio
import unittest
from importlib.util import find_spec
from unittest.mock import Mock


@unittest.skipUnless(find_spec("dbus_fast"), "Linux D-Bus binding required")
class LegacyIndications(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        from nearby_radio_linux import Indications

        self.peers = Mock()
        self.service = Indications(self.peers, None)
        self.service.channels["a"] = Mock()

    async def test_legacy_confirmation_completes_only_sole_subscription(self):
        ack = asyncio.get_running_loop().create_future()
        self.service.acks["a"] = ack
        self.service.Confirm()
        self.assertTrue(ack.result())
        self.assertFalse(self.service.targeted)

    async def test_legacy_second_subscriber_prevents_broadcast_and_ambiguous_ack(self):
        ack = asyncio.get_running_loop().create_future()
        self.service.acks["a"] = ack
        self.service.channels["b"] = Mock()
        self.service.subscription_changed()
        self.assertFalse(ack.result())
        self.peers.disconnect.assert_called_once_with("a")
        self.assertFalse(self.service.safe_to_indicate.is_set())
        self.service.Confirm()
        self.assertFalse(ack.result())
        self.service.channels.pop("b")
        self.service.subscription_changed()
        self.assertTrue(self.service.safe_to_indicate.is_set())

    async def test_fallback_subscription_without_a_device_blocks_legacy_sends(self):
        self.service.StartNotify()
        self.assertFalse(self.service.safe_to_indicate.is_set())
        self.service.StopNotify()
        self.assertTrue(self.service.safe_to_indicate.is_set())

    async def test_confirm_never_releases_another_peers_targeted_send(self):
        self.service.targeted = True
        self.service.channels["b"] = Mock()
        self.service.subscription_changed()
        ack = asyncio.get_running_loop().create_future()
        self.service.acks["a"] = ack
        self.service.Confirm()
        self.assertFalse(ack.done())
        self.assertTrue(self.service.safe_to_indicate.is_set())
        ack.cancel()
