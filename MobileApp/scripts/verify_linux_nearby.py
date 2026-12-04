"""Exercise two installed Huddle Linux bridge processes on separate Bluetooth controllers.

Run on Linux with BlueZ, two powered BLE central/peripheral controllers and Python
3.11+. BlueZ virtual controllers can be created in a disposable VM with
`modprobe hci_vhci` and `btvirt -L -l2` (keep btvirt running). Run as the app's
normal user in an empty IP network namespace so only local D-Bus/Bluetooth is
available. For instance, from MobileApp:

    sudo unshare -n -- runuser -u "$USER" -- python3 scripts/verify_linux_nearby.py \
        /path/to/the/installed/resources/nearby/huddle-nearby-bridge hci0 hci1

Only the two explicitly selected adapters participate. The test does not change
system Bluetooth settings, install packages, or create virtual controllers.
"""

import argparse
import asyncio
import base64
import json
import os
import re
from contextlib import AsyncExitStack, asynccontextmanager
from pathlib import Path
from uuid import uuid4

SERVICE = "com.kotlinfoundation.koko.huddle.nearby.v3"


class Bridge:
    def __init__(self, process, adapter):
        self.process = process
        self.adapter = adapter
        self.seen = []

    async def command(self, kind, **fields):
        self.process.stdin.write(json.dumps({"type": kind, **fields}).encode() + b"\n")
        await self.process.stdin.drain()

    async def event(self, kind, **fields):
        def matches(item):
            return item.get("type") == kind and all(
                item.get(k) == v for k, v in fields.items()
            )

        async def read():
            while True:
                for index, item in enumerate(self.seen):
                    if matches(item):
                        print(f"{self.adapter} received {kind}", flush=True)
                        return self.seen.pop(index)
                line = await self.process.stdout.readline()
                if not line:
                    raise RuntimeError(f"{self.adapter} closed before {kind}")
                item = json.loads(line)
                if (
                    item["type"] == "failure"
                    or item.get("phase") == "FAILED"
                    or (item["type"] == "send-result" and item.get("message"))
                ):
                    raise RuntimeError(f"{self.adapter} reported {item}")
                if len(self.seen) >= 128:
                    raise RuntimeError(f"Unexpected event volume on {self.adapter}")
                self.seen.append(item)

        try:
            return await asyncio.wait_for(read(), 45)
        except TimeoutError as exc:
            raise RuntimeError(f"{self.adapter} timed out waiting for {kind}") from exc


@asynccontextmanager
async def launch(executable, adapter):
    process = await asyncio.create_subprocess_exec(
        executable,
        "--enable-radio",
        "--service-id",
        SERVICE,
        "--max-endpoint-info-bytes",
        "120",
        "--max-payload-bytes",
        "24576",
        env={**os.environ, "HUDDLE_BLUEZ_ADAPTER": adapter},
        stdin=asyncio.subprocess.PIPE,
        stdout=asyncio.subprocess.PIPE,
    )
    try:
        bridge = Bridge(process, adapter)
        await bridge.event("ready", mode="ble", delivery_ack=True)
        yield bridge
    finally:
        if process.returncode is None:
            process.stdin.close()
            try:
                await asyncio.wait_for(process.wait(), 15)
            except TimeoutError:
                process.kill()
                await process.wait()


def encoded(data):
    return base64.b64encode(data).decode("ascii")


async def verify(executable, left_adapter, right_adapter):
    adapters = (left_adapter, right_adapter)
    if left_adapter == right_adapter or not all(
        re.fullmatch(r"hci[0-9]+", name) and Path("/sys/class/bluetooth", name).exists()
        for name in adapters
    ):
        raise ValueError("Pass two different Bluetooth controllers visible to Linux")
    interfaces = [
        line.split(":")[0].strip()
        for line in Path("/proc/net/dev").read_text().splitlines()[2:]
    ]
    if set(interfaces) - {"lo"}:
        raise ValueError("Use an empty network namespace for this offline test")
    async with AsyncExitStack() as stack:
        left = await stack.enter_async_context(launch(executable, left_adapter))
        right = await stack.enter_async_context(launch(executable, right_adapter))
        left_info, right_info = [encoded(f"HDL13:{uuid4()}".encode()) for _ in adapters]
        await left.command("start", base64=left_info, generation=1)
        await left.event("discovery-state", phase="READY", generation=1)
        await right.command("start", base64=right_info, generation=1)
        await right.event("discovery-state", phase="READY", generation=1)
        # The connection uses the endpoint from the actual advertisement/slot read.
        right_id = (await left.event("found", base64=right_info))["endpoint"]
        await left.command("connect", endpoint=right_id, base64=left_info)
        async with asyncio.TaskGroup() as connection:
            connection.create_task(left.event("connected", endpoint=right_id))
            request = await right.event("connection-requested", base64=left_info)
            left_id = request["endpoint"]
            await right.command("approve", endpoint=left_id)
            await right.event("connected", endpoint=left_id)

        # Match the app's native frame ceiling, spanning multiple ATT packets.
        forward, backward = (
            encoded(bytes(range(256)) * 2),
            encoded(bytes(reversed(range(256))) * 2),
        )
        await asyncio.gather(
            left.command(
                "send", endpoint=right_id, request_id="forward", base64=forward
            ),
            right.command(
                "send", endpoint=left_id, request_id="backward", base64=backward
            ),
        )
        for bridge, endpoint, expected, request in (
            (left, right_id, backward, "forward"),
            (right, left_id, forward, "backward"),
        ):
            await bridge.event("bytes", endpoint=endpoint, base64=expected)
            await bridge.event("send-result", request_id=request)
        print(
            "Discovered an HDL13 peer over BLE. Both installed bridges exchanged 512 bytes and confirmed delivery."
        )


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("helper", type=Path)
    parser.add_argument("left_adapter")
    parser.add_argument("right_adapter")
    arguments = parser.parse_args()
    asyncio.run(
        verify(
            arguments.helper.resolve(), arguments.left_adapter, arguments.right_adapter
        )
    )
