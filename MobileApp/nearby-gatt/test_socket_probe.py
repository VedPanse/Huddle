import unittest

import huddle_gatt as gatt


class Socket:
    def __init__(self, reply):
        self.reply = bytes.fromhex(reply)
        self.writes = []
        self.stopped = False

    async def start_notify(self, characteristic, callback):
        self.callback = callback

    async def stop_notify(self, characteristic):
        self.stopped = True

    async def write_gatt_char(self, characteristic, data, response):
        self.writes.append(data.hex())
        if len(self.writes) == 1:
            self.callback(None, self.reply)


class SocketProbeTests(unittest.IsolatedAsyncioTestCase):
    async def test_minimum_mtu_introduction(self):
        socket = Socket("8100010014")
        await gatt.probe_weave_socket(socket, ("write", "notify"))
        self.assertEqual(socket.writes, ["80000100010014", "1c000000080112070a0325e7b31002"])
        self.assertTrue(socket.stopped)

    async def test_invalid_confirmation_never_sends_introduction(self):
        for reply in ["", "8100020014", "8100010013", "8100010015", "810001001400"]:
            with self.subTest(reply=reply):
                socket = Socket(reply)
                with self.assertRaises(gatt.TransportError):
                    await gatt.probe_weave_socket(socket, ("write", "notify"))
                self.assertEqual(socket.writes, ["80000100010014"])
                self.assertTrue(socket.stopped)
