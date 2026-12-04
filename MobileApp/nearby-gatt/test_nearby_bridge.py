"""Run shared-desktop IPC commands over the real encrypted and fragmented helper path."""

import asyncio
import base64
import shutil
import unittest
from contextlib import asynccontextmanager
from pathlib import Path
from unittest.mock import patch

import nearby_radio as radio
from nearby_bridge import Bridge

JAR = Path(__file__).resolve().parents[1] / "nearby-security/target/nearby-security.jar"


@unittest.skipUnless(
    shutil.which("java") and JAR.is_file(), "Build the security jar first"
)
class BridgeCommandTests(unittest.IsolatedAsyncioTestCase):
    async def test_discovery_approval_delivery_and_stop(self):
        events = asyncio.Queue()
        java = shutil.which("java")
        alice = Bridge(
            lambda kind, **fields: events.put_nowait(("alice", kind, fields)), java, JAR
        )
        bob = Bridge(
            lambda kind, **fields: events.put_nowait(("bob", kind, fields)), java, JAR
        )
        alice.info, bob.info = b"HDL13:alice", b"HDL13:bob"
        bob.accepting = True

        @asynccontextmanager
        async def central_link(_):
            async def indicate(packet):
                caller.packet(packet)

            async def write(packet):
                peers.write("caller", packet, indicate)

            caller = radio.RecordLink(write)
            peers = radio.IncomingLinks(bob.incoming)
            try:
                await write(radio.REQUEST)
                await asyncio.wait_for(caller.ready.wait(), 2)
                await caller.send_message(radio.INTRODUCTION)
                yield caller
            finally:
                caller.close()
                await peers.close()

        async def event(owner, kind):
            while True:
                sender, received, fields = await asyncio.wait_for(events.get(), 5)
                if received == "failure":
                    self.fail(str(fields))
                if sender == owner and received == kind:
                    return fields

        with patch.object(radio, "central_link", central_link):
            alice.candidates[bob.local_id] = ("peer", bob.info, 0)
            try:
                await alice.command(
                    {
                        "type": "connect",
                        "endpoint": bob.local_id,
                        "base64": base64.b64encode(alice.info),
                    }
                )
                request = await event("bob", "connection-requested")
                self.assertEqual(request["endpoint"], alice.local_id)
                self.assertFalse(alice.peers[bob.local_id].ready)
                await bob.command({"type": "approve", "endpoint": alice.local_id})
                await event("alice", "connected")
                await bob.command({"type": "stop-discovery"})
                content = bytes(range(256)) * 2
                await alice.command(
                    {
                        "type": "send",
                        "endpoint": bob.local_id,
                        "request_id": "test",
                        "base64": base64.b64encode(content),
                    }
                )
                received = await event("bob", "bytes")
                self.assertEqual(base64.b64decode(received["base64"]), content)
                self.assertEqual(
                    await event("alice", "send-result"), {"request_id": "test"}
                )
                await bob.command({"type": "disconnect", "endpoint": alice.local_id})
                await event("bob", "disconnected")
                self.assertNotIn(alice.local_id, bob.peers)
            finally:
                await alice.close()
                await bob.close()
