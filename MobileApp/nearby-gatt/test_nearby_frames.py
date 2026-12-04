import unittest

import nearby_frames as frames
import offline_wire_formats_pb2 as wire


class NearbyFrameTests(unittest.TestCase):
    def test_connection_request_uses_ble_and_sdk_legacy_name(self):
        raw = frames.connection_request("AB12", b"HDL-nearby", -301)
        request = wire.OfflineFrame.FromString(raw).v1.connection_request
        self.assertEqual(list(request.mediums), [wire.ConnectionRequestFrame.BLE])
        self.assertEqual(request.endpoint_info, request.endpoint_name.encode())
        self.assertEqual((request.nonce, request.endpoint_id), (-301, "AB12"))
        self.assertFalse(request.HasField("medium_metadata"))

    def test_legacy_and_current_connection_response(self):
        for os_name in ("Windows", "Linux"):
            for accepted in (True, False):
                raw = frames.connection_response(accepted, os_name)
                message = frames.decode_frame(raw).connection_response
                self.assertEqual(frames.response_accepted(message), accepted)
        self.assertTrue(frames.response_accepted(wire.ConnectionResponseFrame(status=0)))
        self.assertFalse(frames.response_accepted(wire.ConnectionResponseFrame()))
        self.assertFalse(frames.response_accepted(wire.ConnectionResponseFrame(status=9, response=1)))

    def test_keep_alive_golden_matches_v1_protobuf_tags(self):
        self.assertEqual(frames.keep_alive(True, 123), bytes.fromhex("08011208080532040801107b"))

    def test_malformed_or_ambiguous_envelopes(self):
        frame = wire.OfflineFrame(version=1)
        frame.v1.type = wire.V1Frame.KEEP_ALIVE
        frame.v1.keep_alive.SetInParent()
        frame.v1.connection_response.response = 1
        for raw in (frame.SerializeToString(), b"", b"truncated", b"x" * (frames.MAX_FRAME_BYTES + 1)):
            with self.assertRaises(ValueError):
                frames.decode_frame(raw)

    def test_receipt_requires_terminal_frame(self):
        rx = frames.IncomingBytes()
        body = bytes(range(256)) * 2
        data, terminal = (frames.decode_frame(raw).payload_transfer for raw in frames.bytes_payload(-22, body))
        self.assertIsNone(rx.receive(data))
        self.assertEqual(rx.receive(terminal), (-22, body))
        with self.assertRaises(ValueError):
            rx.receive(terminal)
        ack = frames.decode_frame(frames.payload_ack(-22)).payload_transfer
        self.assertEqual(ack.packet_type, wire.PayloadTransferFrame.PAYLOAD_ACK)
        self.assertEqual(ack.payload_header.id, -22)
        self.assertEqual(ack.payload_header.total_size, -1)
        self.assertFalse(ack.HasField("payload_chunk"))

    def test_flags_offsets_sizes_and_types_are_checked_before_delivery(self):
        data, terminal = (frames.decode_frame(raw).payload_transfer for raw in frames.bytes_payload(42, b"abc"))
        for field, bad_value in (("flags", 2), ("offset", 1), ("index", 1), ("body", b"long")):
            tampered = wire.PayloadTransferFrame()
            tampered.CopyFrom(data)
            setattr(tampered.payload_chunk, field, bad_value)
            with self.assertRaises(ValueError):
                frames.IncomingBytes().receive(tampered)
        for field, bad_value in (("id", 43), ("total_size", 4), ("type", 2)):
            rx = frames.IncomingBytes()
            rx.receive(data)
            tampered = wire.PayloadTransferFrame()
            tampered.CopyFrom(terminal)
            setattr(tampered.payload_header, field, bad_value)
            with self.assertRaises(ValueError):
                rx.receive(tampered)
            self.assertIsNone(rx.receive(data))
            self.assertEqual(rx.receive(terminal), (42, b"abc"))

    def test_ordered_partial_chunks_and_terminal_with_final_bytes(self):
        data, terminal = (frames.decode_frame(raw).payload_transfer for raw in frames.bytes_payload(42, b"abc"))
        data.payload_chunk.body = b"a"
        terminal.payload_chunk.offset = 1
        terminal.payload_chunk.body = b"bc"
        rx = frames.IncomingBytes()
        self.assertIsNone(rx.receive(data))
        self.assertEqual(rx.receive(terminal), (42, b"abc"))

    def test_size_bounds(self):
        with self.assertRaises(ValueError):
            frames.bytes_payload(1, b" " * (frames.MAX_PAYLOAD_BYTES + 1))
        with self.assertRaises(ValueError):
            frames.connection_request("AB12", b" " * 121, 1)


if __name__ == "__main__":
    unittest.main()
