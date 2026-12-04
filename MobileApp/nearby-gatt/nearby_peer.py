"""One Nearby endpoint channel. Huddle activity admission stays in shared Kotlin."""

import asyncio
import base64
import secrets
import sys
from contextlib import asynccontextmanager

import nearby_frames as frames


@asynccontextmanager
async def security_process(role, java, jar):
    process = await asyncio.create_subprocess_exec(
        java,
        "-jar",
        str(jar),
        role,
        stdin=asyncio.subprocess.PIPE,
        stdout=asyncio.subprocess.PIPE,
        stderr=asyncio.subprocess.DEVNULL,
    )
    lock = asyncio.Lock()

    async def command(action, data=None):
        async with lock:
            line = action.encode("ascii")
            if data is not None:
                line += b" " + base64.b64encode(data)
            process.stdin.write(line + b"\n")
            await process.stdin.drain()
            response = await asyncio.wait_for(process.stdout.readline(), 10)
            if not response.endswith(b"\n"):
                raise ConnectionError("Incomplete secure channel response")
            response = response.removesuffix(b"\n").removesuffix(b"\r")
            if response == b"ok":
                return b""
            if response.startswith(b"ok "):
                return base64.b64decode(response[3:], validate=True)
            raise ConnectionError("Secure Nearby channel failed")

    try:
        yield command
    finally:
        if process.returncode is None:
            try:
                process.kill()
            except ProcessLookupError:
                pass
        await process.wait()


class Peer:
    def __init__(self, link, crypto, emit):
        self.link = link
        self.crypto = crypto
        self.emit = emit
        self.endpoint = None
        self.nonce = secrets.randbits(31)
        self.approval = asyncio.get_running_loop().create_future()
        self.ready = False
        self.outbound = asyncio.Lock()
        self.receipt = None
        self.incoming = frames.IncomingBytes()

    async def negotiate(self, initiator, local_id, local_info, register):
        if initiator:
            await self.link.send(
                frames.connection_request(local_id, local_info, self.nonce)
            )
            await self.link.send(await self.crypto("next"))
            await self.crypto("receive", await self.link.receive())
            await self.link.send(await self.crypto("next"))
        else:
            frame = frames.decode_frame(await self.link.receive())
            if frame.type != frame.CONNECTION_REQUEST:
                raise ValueError("Expected a Nearby connection request")
            request = frame.connection_request
            self.nonce = request.nonce
            register(self, request.endpoint_id, bytes(request.endpoint_info))
            await self.crypto("receive", await self.link.receive())
            await self.link.send(await self.crypto("next"))
            await self.crypto("receive", await self.link.receive())
        await self.crypto("verification")
        accepted = await self.approval
        await self.link.send(
            frames.connection_response(
                accepted, "windows" if sys.platform == "win32" else "linux"
            )
        )
        if not accepted:
            raise ConnectionError("Peer rejected")
        while True:
            frame = frames.decode_frame(await self.link.receive())
            if frame.type == frame.KEEP_ALIVE:
                if not frame.keep_alive.ack:
                    await self.link.send(
                        frames.keep_alive(True, frame.keep_alive.seq_num)
                    )
                continue
            if frame.type != frame.CONNECTION_RESPONSE:
                raise ValueError("Expected a Nearby connection response")
            if not frames.response_accepted(frame.connection_response):
                raise ConnectionError("Peer declined")
            break
        await self.crypto("accept")
        self.ready = True
        self.emit("connected", endpoint=self.endpoint)

    async def transmit(self, frame):
        # Preserve D2D sequence order through encryption AND the final radio write.
        async with self.outbound:
            await self.link.send(await self.crypto("encode", frame))

    async def send(self, data):
        if not self.ready or self.receipt is not None:
            raise ConnectionError("Peer unavailable or busy")
        payload_id = secrets.randbits(63)
        future = asyncio.get_running_loop().create_future()
        barrier = 0x80000000 | secrets.randbits(31)
        self.receipt = payload_id, future, barrier
        try:
            for frame in frames.bytes_payload(payload_id, data):
                await self.transmit(frame)
            # The pinned Apple SDK processes records in order and echoes this sequence.
            # It does not emit PAYLOAD_ACK. A successful ATT write alone cannot settle a send.
            await self.transmit(frames.keep_alive(False, barrier))
            await asyncio.wait_for(future, 14)
        finally:
            self.receipt = None

    def close(self):
        self.ready = False
        if self.receipt is not None and not self.receipt[1].done():
            self.receipt[1].set_exception(ConnectionError("Disconnected"))

    async def listen(self):
        while True:
            ciphertext = await asyncio.wait_for(self.link.receive(), 35)
            frame = frames.decode_frame(await self.crypto("decode", ciphertext))
            if frame.type == frame.DISCONNECTION:
                return
            if frame.type == frame.KEEP_ALIVE:
                if not frame.keep_alive.ack:
                    await self.transmit(
                        frames.keep_alive(True, frame.keep_alive.seq_num)
                    )
                elif (
                    self.receipt
                    and frame.keep_alive.seq_num == self.receipt[2]
                    and not self.receipt[1].done()
                ):
                    self.receipt[1].set_result(None)
            if frame.type != frame.PAYLOAD_TRANSFER:
                continue
            packet = frame.payload_transfer
            payload_id = packet.payload_header.id
            if packet.packet_type == packet.DATA:
                completed = self.incoming.receive(packet)
                if completed is not None:
                    received_id, data = completed
                    self.emit(
                        "bytes",
                        endpoint=self.endpoint,
                        base64=base64.b64encode(data).decode(),
                    )
                    await self.transmit(frames.payload_ack(received_id))
            elif self.receipt is not None and self.receipt[0] == payload_id:
                future = self.receipt[1]
                if not future.done():
                    if packet.packet_type == packet.PAYLOAD_ACK:
                        future.set_result(None)
                    elif packet.packet_type == packet.CONTROL:
                        future.set_exception(ConnectionError("Peer stopped delivery"))

    async def heartbeat(self):
        sequence = 0
        while True:
            await asyncio.sleep(5)
            sequence = (sequence + 1) & 0x7FFFFFFF
            await self.transmit(frames.keep_alive(False, sequence))
