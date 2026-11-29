// Copyright 2020 Google LLC
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     https://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package com.kotlinfoundation.koko.data.source.nearby.gatt

/** Decoded Weave BLE socket packet; the payload remains opaque to the socket layer. */
internal sealed interface WeavePacket {
    val counter: Int

    class ConnectionRequest(
        val minVersion: Int,
        val maxVersion: Int,
        val maxPacketSize: Int,
        val payload: ByteArray,
    ) : WeavePacket {
        override val counter = 0
    }

    class ConnectionConfirm(
        val version: Int,
        val packetSize: Int,
        val payload: ByteArray,
    ) : WeavePacket {
        override val counter = 0
    }

    data class Error(
        override val counter: Int,
    ) : WeavePacket

    class Data(
        override val counter: Int,
        val first: Boolean,
        val last: Boolean,
        val payload: ByteArray,
    ) : WeavePacket
}

/**
 * Kotlin adaptation of Google's Apache-2.0 GNSWeavePacket.{h,m}, at Nearby revision
 * a2ba4a485152f4ea648e56ab09d4a1a27311487b, under
 * internal/platform/implementation/apple/Mediums/BLE/Sockets/Source/Shared/.
 *
 * This preserves the existing socket wire format. It does not implement Nearby authentication,
 * payload delivery acknowledgement, profile exchange or activity admission.
 */
internal object WeavePacketCodec {
    const val MIN_PACKET_SIZE = 20
    const val MAX_PACKET_SIZE = 509
    const val HEADER_SIZE = 1
    const val COUNTER_MODULUS = 8
    private const val DEFAULT_PROTOCOL_VERSION = 1
    private const val MAX_CONTROL_SIZE = 20
    private const val CONTROL_PACKET_FLAG = 0x80
    private const val COUNTER_SHIFT = 4
    private const val COUNTER_MASK = COUNTER_MODULUS - 1
    private const val CONTROL_COMMAND_MASK = 0x0f
    private const val FIRST_PACKET_FLAG = 0x08
    private const val LAST_PACKET_FLAG = 0x04
    private const val RESERVED_DATA_FLAGS = 0x03
    private const val REQUEST_COMMAND = 0
    private const val CONFIRM_COMMAND = 1
    private const val ERROR_COMMAND = 2
    private const val BYTE_MASK = 0xff
    private const val WORD_MAX = 0xffff
    private const val BITS_PER_BYTE = 8
    private const val WORD_SIZE = 2
    private const val VERSION_OFFSET = HEADER_SIZE
    private const val REQUEST_MAX_VERSION_OFFSET = VERSION_OFFSET + WORD_SIZE
    private const val REQUEST_PACKET_SIZE_OFFSET = REQUEST_MAX_VERSION_OFFSET + WORD_SIZE
    private const val REQUEST_HEADER_SIZE = REQUEST_PACKET_SIZE_OFFSET + WORD_SIZE
    private const val CONFIRM_PACKET_SIZE_OFFSET = VERSION_OFFSET + WORD_SIZE
    private const val CONFIRM_HEADER_SIZE = CONFIRM_PACKET_SIZE_OFFSET + WORD_SIZE
    private const val MAX_REQUEST_PAYLOAD = MAX_CONTROL_SIZE - REQUEST_HEADER_SIZE
    private const val MAX_CONFIRM_PAYLOAD = MAX_CONTROL_SIZE - CONFIRM_HEADER_SIZE

    /** A zero maximum requests the peripheral's default packet size, as Apple's central does. */
    fun connectionRequest(
        maxPacketSize: Int = 0,
        payload: ByteArray = byteArrayOf(),
        minVersion: Int = DEFAULT_PROTOCOL_VERSION,
        maxVersion: Int = DEFAULT_PROTOCOL_VERSION,
    ): ByteArray {
        require(minVersion in 0..WORD_MAX && maxVersion in minVersion..WORD_MAX) { "Invalid Weave version interval." }
        require(maxPacketSize == 0 || maxPacketSize in MIN_PACKET_SIZE..MAX_PACKET_SIZE) { "Invalid Weave packet size." }
        require(payload.size <= MAX_REQUEST_PAYLOAD) { "Weave connection request data exceeds 13 bytes." }
        return byteArrayOf(controlHeader(REQUEST_COMMAND)) + word(minVersion) + word(maxVersion) + word(maxPacketSize) + payload
    }

    fun connectionConfirm(
        packetSize: Int = MIN_PACKET_SIZE,
        payload: ByteArray = byteArrayOf(),
        version: Int = DEFAULT_PROTOCOL_VERSION,
    ): ByteArray {
        require(version in 0..WORD_MAX) { "Invalid Weave version." }
        requirePacketSize(packetSize)
        require(payload.size <= MAX_CONFIRM_PAYLOAD) { "Weave connection confirm data exceeds 15 bytes." }
        return byteArrayOf(controlHeader(CONFIRM_COMMAND)) + word(version) + word(packetSize) + payload
    }

    fun error(counter: Int): ByteArray {
        requireCounter(counter)
        return byteArrayOf(controlHeader(ERROR_COMMAND, counter))
    }

    fun data(
        counter: Int,
        first: Boolean,
        last: Boolean,
        payload: ByteArray,
        packetSize: Int = MIN_PACKET_SIZE,
    ): ByteArray {
        requireCounter(counter)
        requirePacketSize(packetSize)
        require(payload.size < packetSize) { "Weave data exceeds the negotiated packet size." }
        val header =
            (counter shl COUNTER_SHIFT) or (if (first) FIRST_PACKET_FLAG else 0) or (if (last) LAST_PACKET_FLAG else 0)
        return byteArrayOf(header.toByte()) + payload
    }

    fun decode(
        bytes: ByteArray,
        packetSize: Int = MIN_PACKET_SIZE,
    ): WeavePacket {
        requirePacketSize(packetSize)
        require(bytes.size in HEADER_SIZE..packetSize) { "Invalid Weave packet length." }
        val header = bytes[0].toInt() and BYTE_MASK
        val counter = (header shr COUNTER_SHIFT) and COUNTER_MASK
        if (header and CONTROL_PACKET_FLAG == 0) {
            require(header and RESERVED_DATA_FLAGS == 0) { "Reserved Weave data flags are set." }
            return WeavePacket.Data(
                counter,
                header and FIRST_PACKET_FLAG != 0,
                header and LAST_PACKET_FLAG != 0,
                bytes.copyOfRange(HEADER_SIZE, bytes.size),
            )
        }
        require(bytes.size <= MAX_CONTROL_SIZE) { "Weave control packet exceeds 20 bytes." }
        return when (header and CONTROL_COMMAND_MASK) {
            REQUEST_COMMAND -> {
                require(counter == 0 && bytes.size >= REQUEST_HEADER_SIZE) { "Invalid Weave connection request." }
                val minVersion = readWord(bytes, VERSION_OFFSET)
                val maxVersion = readWord(bytes, REQUEST_MAX_VERSION_OFFSET)
                val maxPacketSize = readWord(bytes, REQUEST_PACKET_SIZE_OFFSET)
                require(minVersion <= maxVersion) { "Invalid Weave version interval." }
                require(maxPacketSize == 0 || maxPacketSize in MIN_PACKET_SIZE..MAX_PACKET_SIZE) { "Invalid Weave packet size." }
                WeavePacket.ConnectionRequest(minVersion, maxVersion, maxPacketSize, bytes.copyOfRange(REQUEST_HEADER_SIZE, bytes.size))
            }

            CONFIRM_COMMAND -> {
                require(counter == 0 && bytes.size >= CONFIRM_HEADER_SIZE) { "Invalid Weave connection confirm." }
                val selectedSize = readWord(bytes, CONFIRM_PACKET_SIZE_OFFSET)
                requirePacketSize(selectedSize)
                WeavePacket.ConnectionConfirm(
                    readWord(bytes, VERSION_OFFSET),
                    selectedSize,
                    bytes.copyOfRange(CONFIRM_HEADER_SIZE, bytes.size),
                )
            }

            ERROR_COMMAND -> {
                require(bytes.size == HEADER_SIZE) { "Weave error packets have no payload." }
                WeavePacket.Error(counter)
            }

            else -> {
                throw IllegalArgumentException("Unknown Weave control command.")
            }
        }
    }

    internal fun requirePacketSize(packetSize: Int) {
        require(packetSize in MIN_PACKET_SIZE..MAX_PACKET_SIZE) { "Invalid Weave packet size." }
    }

    internal fun requireCounter(counter: Int) {
        require(counter in 0 until COUNTER_MODULUS) { "Invalid Weave packet counter." }
    }

    private fun controlHeader(
        command: Int,
        counter: Int = 0,
    ) = (CONTROL_PACKET_FLAG or command or (counter shl COUNTER_SHIFT)).toByte()

    private fun word(value: Int) = byteArrayOf((value shr BITS_PER_BYTE).toByte(), value.toByte())

    private fun readWord(
        bytes: ByteArray,
        offset: Int,
    ) = ((bytes[offset].toInt() and BYTE_MASK) shl BITS_PER_BYTE) or (bytes[offset + 1].toInt() and BYTE_MASK)
}
