"""Desktop helper implementing Huddle's native stdio protocol over BLE only."""

import argparse
import asyncio
import base64
import io
import json
import os
import secrets
import string
import sys
import time
from pathlib import Path

import nearby_radio as radio
from huddle_gatt import HUDDLE_SERVICE_ID, JsonOutput, StdinLines
from nearby_peer import Peer, security_process

REVISION = "a2ba4a485152f4ea648e56ab09d4a1a27311487b"
MAX_PEERS = 8


def decode(command, maximum, allow_empty=False):
    data = base64.b64decode(command["base64"], validate=True)
    if len(data) > maximum or (not data and not allow_empty):
        raise ValueError("Invalid data length")
    return data


class Bridge:
    def __init__(self, emit, java, jar):
        self.emit = emit
        self.java = java
        self.jar = jar
        self.local_id = "".join(
            secrets.choice(string.ascii_letters + string.digits) for _ in range(4)
        )
        self.info = b""
        self.peers = {}
        self.candidates = {}
        self.attempts = {}
        self.sends = {}
        self.active = set()
        self.discovery = None
        self.advertiser = None
        self.radio_control = None
        self.accepting = False
        self.generation = None

    def report(self, phase, **fields):
        if self.generation is not None:
            self.emit(
                "discovery-state", generation=self.generation, phase=phase, **fields
            )
        elif phase == "READY":
            self.emit("discovery-ready")
        elif phase == "FAILED":
            self.emit("failure", discovery_stopped=True, **fields)

    async def discover(self):
        try:
            self.report("STARTING")
            if self.advertiser is None:
                context = radio.advertise(self.local_id, self.info, self.incoming)
                self.radio_control = await context.__aenter__()
                self.advertiser = context
            else:
                await self.radio_control.resume()
            self.accepting = True
            async for device, endpoint, info in radio.discover(
                on_ready=lambda: self.report("READY")
            ):
                if endpoint == self.local_id or not 0 < len(info) <= 120:
                    continue
                now = time.monotonic()
                previous = self.candidates.get(endpoint)
                if previous is None and len(self.candidates) >= 32:
                    continue
                self.candidates[endpoint] = (device, info, now)
                if previous is None or previous[1] != info:
                    self.emit(
                        "found",
                        endpoint=endpoint,
                        base64=base64.b64encode(info).decode(),
                    )
        except Exception:  # noqa: BLE001 - redact native errors at the process boundary.
            self.accepting = False
            await self.suspend_advertising()
            self.report(
                "FAILED",
                message="Bluetooth discovery failed. Check adapter support and Bluetooth access.",
            )

    async def expire_candidates(self):
        while True:
            await asyncio.sleep(10)
            now = time.monotonic()
            for endpoint, entry in list(self.candidates.items()):
                if now - entry[2] > 60:
                    del self.candidates[endpoint]
                    self.emit("lost", endpoint=endpoint)

    async def suspend_advertising(self):
        if self.advertiser is not None:
            if self.active:
                await self.radio_control.pause()
            else:
                context, self.advertiser = self.advertiser, None
                self.radio_control = None
                await context.__aexit__(None, None, None)

    async def stop_discovery(self):
        self.accepting = False
        if self.discovery:
            self.discovery.cancel()
            await asyncio.gather(self.discovery, return_exceptions=True)
            self.discovery = None
        await self.suspend_advertising()
        for endpoint in list(self.candidates):
            self.emit("lost", endpoint=endpoint)
        self.candidates.clear()

    def register(self, peer, endpoint, info):
        if (
            len(endpoint) != 4
            or not endpoint.isascii()
            or not endpoint.isprintable()
            or endpoint == self.local_id
            or not 0 < len(info) <= 120
        ):
            raise ValueError("Invalid or duplicate peer")
        if endpoint in self.attempts:
            # Match Nearby BasePcpHandler::BreakTie when both radios connect simultaneously.
            current = self.peers.get(endpoint)
            if current is not None and (current.ready or current.nonce > peer.nonce):
                raise ConnectionError("Duplicate connection")
            self.attempts[endpoint].cancel()
            if current is not None and current.nonce == peer.nonce:
                raise ConnectionError("Connection nonce collision")
        peer.endpoint = endpoint
        self.peers[endpoint] = peer
        self.attempts[endpoint] = peer.owner
        self.emit(
            "connection-requested",
            endpoint=endpoint,
            base64=base64.b64encode(info).decode(),
        )

    async def incoming(self, link):
        if not self.accepting or len(self.active) >= MAX_PEERS:
            return
        task = asyncio.current_task()
        self.active.add(task)
        try:
            await self.session(link, None, self.info)
        finally:
            self.active.discard(task)

    async def session(self, link, endpoint, info):
        role = "initiator" if endpoint else "responder"
        peer = None
        try:
            async with security_process(role, self.java, self.jar) as crypto:
                peer = Peer(link, crypto, self.emit)
                peer.owner = asyncio.current_task()
                if endpoint:
                    peer.endpoint = endpoint
                    self.peers[endpoint] = peer
                    peer.approval.set_result(True)
                await asyncio.wait_for(
                    peer.negotiate(bool(endpoint), self.local_id, info, self.register),
                    25,
                )
                heartbeat = asyncio.create_task(peer.heartbeat())
                reader = asyncio.create_task(peer.listen())
                try:
                    done, _ = await asyncio.wait(
                        [heartbeat, reader], return_when=asyncio.FIRST_COMPLETED
                    )
                    for task in done:
                        task.result()
                finally:
                    heartbeat.cancel()
                    reader.cancel()
                    await asyncio.gather(heartbeat, reader, return_exceptions=True)
        except Exception:  # noqa: BLE001 - redact native errors at the process boundary.
            affected = peer.endpoint if peer else endpoint
            if affected:
                self.emit(
                    "failure",
                    endpoint=affected,
                    message="Bluetooth session failed. Reconnect to retry.",
                )
        finally:
            if peer:
                peer.close()
                if self.peers.get(peer.endpoint) is peer:
                    del self.peers[peer.endpoint]
                    self.attempts.pop(peer.endpoint, None)
                    self.emit("disconnected", endpoint=peer.endpoint)

    async def outgoing(self, device, endpoint, info):
        try:
            async with radio.central_link(device) as link:
                await self.session(link, endpoint, info)
        except Exception:  # noqa: BLE001 - redact native errors at the process boundary.
            self.emit(
                "failure",
                endpoint=endpoint,
                message="Could not open the Bluetooth connection.",
            )
            self.emit("disconnected", endpoint=endpoint)
        finally:
            if self.attempts.get(endpoint) is asyncio.current_task():
                self.attempts.pop(endpoint)

    async def send(self, peer, data, request):
        try:
            await peer.send(data)
            self.emit("send-result", request_id=request)
        except Exception:  # noqa: BLE001 - redact native errors at the process boundary.
            self.emit(
                "send-result",
                request_id=request,
                message="Bluetooth delivery failed. Reconnect to retry.",
            )
        finally:
            self.sends.pop(request, None)

    async def command(self, cmd):
        kind = cmd["type"]
        endpoint = cmd.get("endpoint")
        peer = self.peers.get(endpoint)
        if kind in ("start", "refresh-discovery"):
            if kind == "start":
                self.info = decode(cmd, 120)
                self.generation = cmd.get("generation")
            elif self.discovery is None:
                return
            await self.stop_discovery()
            self.discovery = asyncio.create_task(self.discover())
        elif kind == "stop-discovery":
            await self.stop_discovery()
        elif kind == "connect":
            if endpoint in self.attempts:
                return
            if endpoint not in self.candidates or len(self.active) >= MAX_PEERS:
                self.emit(
                    "failure", endpoint=endpoint, message="Nearby peer is unavailable."
                )
                return
            task = asyncio.create_task(
                self.outgoing(self.candidates[endpoint][0], endpoint, decode(cmd, 120))
            )
            self.attempts[endpoint] = task
            self.active.add(task)
            task.add_done_callback(self.active.discard)
        elif kind in ("approve", "reject"):
            if peer and not peer.approval.done():
                peer.approval.set_result(kind == "approve")
        elif kind == "disconnect":
            if endpoint in self.attempts:
                self.attempts[endpoint].cancel()
        elif kind == "send":
            key = cmd["request_id"]
            if peer is None or len(self.sends) >= 64 or key in self.sends:
                self.emit(
                    "send-result", request_id=key, message="Bluetooth peer unavailable."
                )
            else:
                self.sends[key] = (
                    endpoint,
                    asyncio.create_task(self.send(peer, decode(cmd, 24576, True), key)),
                )
        elif kind == "cancel-send":
            entry = self.sends.get(cmd["request_id"])
            if entry and entry[0] == endpoint and endpoint in self.attempts:
                self.attempts[endpoint].cancel()

    async def close(self):
        await self.stop_discovery()
        tasks = list(self.active) + [entry[1] for entry in self.sends.values()]
        for task in tasks:
            task.cancel()
        await asyncio.gather(*tasks, return_exceptions=True)
        self.active.clear()
        try:
            await self.suspend_advertising()
        finally:
            await radio.close_idle_connections()


async def run(args):
    if (
        not args.enable_radio
        or args.service_id != HUDDLE_SERVICE_ID
        or args.max_endpoint_info_bytes != 120
        or args.max_payload_bytes != 24576
    ):
        return 2
    assets = (
        Path(sys.executable).parent
        if getattr(sys, "frozen", False)
        else Path(__file__).parent
    )
    java = assets / "runtime" / "bin" / ("java.exe" if os.name == "nt" else "java")
    jar = assets / "nearby-security.jar"
    if not java.is_file() or not jar.is_file():
        return 2
    output = JsonOutput(sys.stdout.buffer.raw)
    # FileIO.readline reads the pipe one byte at a time. Keep a private buffer for
    # the daemon reader so full HDL frames do not generate thousands of syscalls.
    source = StdinLines(io.BufferedReader(sys.stdin.buffer.raw), maximum=65536)
    bridge = Bridge(
        lambda kind, **fields: output({"type": kind, **fields}), str(java), jar
    )
    expirer = asyncio.create_task(bridge.expire_candidates())
    try:
        bridge.emit("ready", mode="ble", revision=REVISION, delivery_ack=True)
        while line := await source.readline():
            if len(line) > 65536 or not line.endswith(b"\n"):
                return 2
            await bridge.command(json.loads(line))
    finally:
        expirer.cancel()
        await asyncio.gather(expirer, return_exceptions=True)
        await bridge.close()
        source.close()
        output.close()
    return 0


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--enable-radio", action="store_true")
    parser.add_argument("--service-id", required=True)
    parser.add_argument("--max-payload-bytes", type=int, required=True)
    parser.add_argument("--max-endpoint-info-bytes", type=int, required=True)
    raise SystemExit(asyncio.run(run(parser.parse_args())))
