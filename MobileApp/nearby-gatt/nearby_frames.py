"""Bounded BLE-only Nearby Connections V1 frames for the desktop radio adapter.

offline_wire_formats_pb2.py is generated from Google's offline_wire_formats.proto
at a2ba4a485152f4ea648e56ab09d4a1a27311487b (Copyright 2020 Google LLC,
Apache License 2.0, see Nearby-LICENSE). Frame bytes exclude the socket length
prefix and D2D secure envelope. The session owns both.
"""

from google.protobuf.message import DecodeError

import offline_wire_formats_pb2 as wire

MAX_PAYLOAD_BYTES = 24 * 1024
MAX_ENDPOINT_INFO_BYTES = 120
MAX_FRAME_BYTES = MAX_PAYLOAD_BYTES + 1024

_FRAME_FIELDS = {
    wire.V1Frame.CONNECTION_REQUEST: "connection_request",
    wire.V1Frame.CONNECTION_RESPONSE: "connection_response",
    wire.V1Frame.PAYLOAD_TRANSFER: "payload_transfer",
    wire.V1Frame.KEEP_ALIVE: "keep_alive",
    wire.V1Frame.DISCONNECTION: "disconnection",
}


def _encode(frame_type, message):
    frame = wire.OfflineFrame(version=wire.OfflineFrame.V1)
    frame.v1.type = frame_type
    getattr(frame.v1, _FRAME_FIELDS[frame_type]).CopyFrom(message)
    return frame.SerializeToString()


def decode_frame(raw: bytes) -> wire.V1Frame:
    """Decode one record and require its declared frame and body to agree."""
    if not 0 < len(raw) <= MAX_FRAME_BYTES:
        raise ValueError("Invalid Nearby frame length")
    try:
        frame = wire.OfflineFrame.FromString(raw)
    except DecodeError as exc:
        raise ValueError("Malformed Nearby frame") from exc
    field = _FRAME_FIELDS.get(frame.v1.type)
    if (frame.version != wire.OfflineFrame.V1 or field is None
            or not frame.v1.HasField(field) or len(frame.v1.ListFields()) != 2):
        raise ValueError("Unsupported or inconsistent Nearby frame")
    return frame.v1


def connection_request(endpoint_id: str, endpoint_info: bytes, nonce: int) -> bytes:
    if len(endpoint_id) != 4 or not endpoint_id.isascii() or not endpoint_id.isalnum():
        raise ValueError("Invalid Nearby endpoint ID")
    if not 0 < len(endpoint_info) <= MAX_ENDPOINT_INFO_BYTES:
        raise ValueError("Invalid Huddle endpoint info")
    request = wire.ConnectionRequestFrame(
        endpoint_id=endpoint_id,
        endpoint_name=endpoint_info.decode("utf-8"),
        endpoint_info=endpoint_info,
        nonce=nonce,
        mediums=[wire.ConnectionRequestFrame.BLE],
    )
    return _encode(wire.V1Frame.CONNECTION_REQUEST, request)


def connection_response(accepted: bool, os_name: str) -> bytes:
    os_type = {"windows": wire.OsInfo.WINDOWS, "linux": wire.OsInfo.LINUX}[os_name.lower()]
    response = wire.ConnectionResponseFrame(
        status=0 if accepted else 9,
        response=wire.ConnectionResponseFrame.ACCEPT if accepted else wire.ConnectionResponseFrame.REJECT,
        os_info=wire.OsInfo(type=os_type),
    )
    return _encode(wire.V1Frame.CONNECTION_RESPONSE, response)


def response_accepted(response: wire.ConnectionResponseFrame) -> bool:
    """Require an explicit accept, including the legacy status when supplied."""
    if response.HasField("response"):
        return (response.response == wire.ConnectionResponseFrame.ACCEPT
                and (not response.HasField("status") or response.status == 0))
    return response.HasField("status") and response.status == 0


def keep_alive(ack: bool, sequence: int) -> bytes:
    return _encode(wire.V1Frame.KEEP_ALIVE, wire.KeepAliveFrame(ack=ack, seq_num=sequence))


def bytes_payload(payload_id: int, body: bytes) -> tuple[bytes, bytes]:
    """Emit the data chunk followed by the SDK's empty terminal chunk."""
    if not 0 < len(body) <= MAX_PAYLOAD_BYTES:
        raise ValueError("Invalid Huddle payload length")
    transfer = wire.PayloadTransferFrame(packet_type=wire.PayloadTransferFrame.DATA)
    transfer.payload_header.id = payload_id
    transfer.payload_header.type = wire.PayloadTransferFrame.PayloadHeader.BYTES
    transfer.payload_header.total_size = len(body)
    transfer.payload_chunk.CopyFrom(wire.PayloadTransferFrame.PayloadChunk(
        offset=0, index=0, flags=0, body=body,
    ))
    data = _encode(wire.V1Frame.PAYLOAD_TRANSFER, transfer)
    transfer.payload_chunk.CopyFrom(wire.PayloadTransferFrame.PayloadChunk(
        offset=len(body), index=1, flags=wire.PayloadTransferFrame.PayloadChunk.LAST_CHUNK,
    ))
    return data, _encode(wire.V1Frame.PAYLOAD_TRANSFER, transfer)


def payload_ack(payload_id: int) -> bytes:
    transfer = wire.PayloadTransferFrame(packet_type=wire.PayloadTransferFrame.PAYLOAD_ACK)
    transfer.payload_header.id = payload_id
    transfer.payload_header.total_size = -1
    return _encode(wire.V1Frame.PAYLOAD_TRANSFER, transfer)


class IncomingBytes:
    """Assemble a single ordered BYTES transfer per authenticated Huddle peer."""

    def __init__(self):
        self._key = None
        self._body = bytearray()
        self._index = 0

    def reset(self):
        self._key = None
        self._body.clear()
        self._index = 0

    def receive(self, transfer: wire.PayloadTransferFrame) -> tuple[int, bytes] | None:
        header = transfer.payload_header
        chunk = transfer.payload_chunk
        key = (header.id, header.total_size)
        terminal = chunk.flags == wire.PayloadTransferFrame.PayloadChunk.LAST_CHUNK
        if (transfer.packet_type != wire.PayloadTransferFrame.DATA
                or not header.HasField("id") or header.type != header.BYTES
                or not 0 < header.total_size <= MAX_PAYLOAD_BYTES
                or self._key not in (None, key)
                or not chunk.HasField("offset") or chunk.offset != len(self._body)
                or (chunk.HasField("index") and chunk.index != self._index)
                or not chunk.HasField("flags") or chunk.flags not in (0, 1)
                or (not chunk.body and not terminal)
                or len(self._body) + len(chunk.body) > header.total_size):
            self.reset()
            raise ValueError("Invalid Nearby BYTES transfer")
        self._key = key
        self._body.extend(chunk.body)
        self._index += 1
        if not terminal:
            return None
        if len(self._body) != header.total_size:
            self.reset()
            raise ValueError("Incomplete Nearby BYTES transfer")
        completed = bytes(self._body)
        self.reset()
        return header.id, completed
