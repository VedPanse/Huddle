"""UKEY2 integration over an ordered, in-memory pair of endpoint channels."""

import asyncio
import base64
import os
import shutil
import unittest
from pathlib import Path

import nearby_frames as frames
from nearby_peer import Peer, security_process

JAR = Path(os.environ.get(
    "HUDDLE_SECURITY_JAR",
    Path(__file__).resolve().parents[1] / "nearby-security" / "target" / "nearby-security.jar",
))
JAVA = shutil.which("java")
CALLER_INFO = b"HDL13:de82a35c-52b5-48fa-b31a-6387fb716276"


class MemoryLink:
    def __init__(self):
        self.inbox = asyncio.Queue()
        self.sent = []

    async def send(self, record):
        self.sent.append(record)
        self.remote.inbox.put_nowait(record)

    async def receive(self):
        return await self.inbox.get()


@unittest.skipUnless(JAVA and JAR.is_file(), "Build nearby-security.jar and install Java to test UKEY2")
class EncryptedPeerTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        caller_link, receiver_link = MemoryLink(), MemoryLink()
        caller_link.remote = receiver_link
        receiver_link.remote = caller_link
        self.events = []
        self.readers = []

        def emit(kind, **fields):
            self.events.append((kind, fields))

        async def peer(link, role):
            context = security_process(role, JAVA, JAR)
            crypto = await context.__aenter__()
            self.addAsyncCleanup(context.__aexit__, None, None, None)
            return Peer(link, crypto, emit)

        self.caller = await peer(caller_link, "initiator")
        self.receiver = await peer(receiver_link, "responder")
        self.caller.endpoint = "DEST"
        self.caller.approval.set_result(True)
        self.addAsyncCleanup(self.stop_listeners)

    async def stop_listeners(self):
        for reader in self.readers:
            reader.cancel()
        await asyncio.gather(*self.readers, return_exceptions=True)
        self.caller.close()
        self.receiver.close()

    async def negotiate(self, accepted=True):
        def register(peer, endpoint_id, info):
            self.assertIs(peer, self.receiver)
            self.assertEqual((endpoint_id, info), ("AB12", CALLER_INFO))
            peer.endpoint = endpoint_id
            peer.approval.set_result(accepted)

        results = await asyncio.wait_for(asyncio.gather(
            self.caller.negotiate(True, "AB12", CALLER_INFO, register),
            self.receiver.negotiate(False, "DEST", CALLER_INFO, register),
            return_exceptions=True,
        ), 10)
        if accepted:
            for result in results:
                self.assertIsNone(result)
            for peer in (self.caller, self.receiver):
                self.readers.append(asyncio.create_task(peer.listen()))
        return results

    async def test_encrypted_bidirectional_transfers(self):
        await self.negotiate()
        forward = b"test frame caller to receiver" * 15
        backward = b"test frame receiver to caller" * 7
        await asyncio.wait_for(asyncio.gather(self.caller.send(forward), self.receiver.send(backward)), 5)
        received = {(data["endpoint"], base64.b64decode(data["base64"]))
                    for kind, data in self.events if kind == "bytes"}
        self.assertEqual(received, {("AB12", forward), ("DEST", backward)})
        for plaintext, peer in ((forward, self.caller), (backward, self.receiver)):
            self.assertFalse(any(plaintext in record for record in peer.link.sent))

    async def test_matching_barrier_required_when_sdk_omits_payload_ack(self):
        await self.negotiate()
        transmit = self.receiver.transmit
        mismatched_sent = asyncio.Event()
        release = asyncio.Event()

        async def reply(raw):
            frame = frames.decode_frame(raw)
            if frame.type == frame.PAYLOAD_TRANSFER:
                packet = frame.payload_transfer
                self.assertEqual(packet.packet_type, packet.PAYLOAD_ACK)
                await transmit(frames.payload_ack(packet.payload_header.id ^ 1))
                return
            self.assertEqual(frame.type, frame.KEEP_ALIVE)
            self.assertTrue(frame.keep_alive.ack)
            self.assertTrue(frame.keep_alive.seq_num & (1 << 31))
            await transmit(frames.keep_alive(True, frame.keep_alive.seq_num ^ 1))
            # A normal heartbeat ACK must also leave the delivery pending.
            await transmit(frames.keep_alive(True, 1))
            mismatched_sent.set()
            await release.wait()
            await transmit(raw)

        self.receiver.transmit = reply
        send = asyncio.create_task(self.caller.send(b"canvas edit"))
        try:
            await asyncio.wait_for(mismatched_sent.wait(), 5)
            with self.assertRaises(asyncio.TimeoutError):
                await asyncio.wait_for(asyncio.shield(send), 0.1)
            release.set()
            await asyncio.wait_for(send, 5)
        finally:
            release.set()
            send.cancel()
            await asyncio.gather(send, return_exceptions=True)

    async def test_remote_rejection_keeps_encryption_and_delivery_disabled(self):
        results = await self.negotiate(accepted=False)
        self.assertTrue(all(isinstance(result, ConnectionError) for result in results), results)
        self.assertEqual(self.events, [])
        for peer in (self.caller, self.receiver):
            self.assertFalse(peer.ready)
            with self.assertRaises(ConnectionError):
                await peer.send(b"before admission")
