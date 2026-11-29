package com.kotlinfoundation.koko.data.source.nearby.gatt

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WeavePacketTest {
    @Test
    fun `connection packets match pinned Apple big endian wire vectors`() {
        val request = hex(0x80, 0, 1, 0, 1, 0, 0)
        assertContentEquals(request, WeavePacketCodec.connectionRequest())
        val decodedRequest = assertIs<WeavePacket.ConnectionRequest>(WeavePacketCodec.decode(request))
        assertEquals(1, decodedRequest.minVersion)
        assertEquals(1, decodedRequest.maxVersion)
        assertEquals(0, decodedRequest.maxPacketSize)
        assertTrue(decodedRequest.payload.isEmpty())

        val sizedRequest = hex(0x80, 0, 0, 0, 3, 0, 200, 0xab, 0xcd)
        assertContentEquals(sizedRequest, WeavePacketCodec.connectionRequest(200, hex(0xab, 0xcd), minVersion = 0, maxVersion = 3))
        val decodedSized = assertIs<WeavePacket.ConnectionRequest>(WeavePacketCodec.decode(sizedRequest))
        assertEquals(200, decodedSized.maxPacketSize)
        assertContentEquals(hex(0xab, 0xcd), decodedSized.payload)

        val confirm = hex(0x81, 0, 1, 0, 20)
        assertContentEquals(confirm, WeavePacketCodec.connectionConfirm())
        val decodedConfirm = assertIs<WeavePacket.ConnectionConfirm>(WeavePacketCodec.decode(confirm))
        assertEquals(1, decodedConfirm.version)
        assertEquals(20, decodedConfirm.packetSize)
    }

    @Test
    fun `header vectors preserve error counters and data first last flags`() {
        assertContentEquals(hex(0xf2), WeavePacketCodec.error(7))
        assertEquals(7, assertIs<WeavePacket.Error>(WeavePacketCodec.decode(hex(0xf2))).counter)
        val message = "Small data".encodeToByteArray()
        assertContentEquals(hex(0x7c) + message, WeavePacketCodec.data(7, first = true, last = true, payload = message))
        val packet = assertIs<WeavePacket.Data>(WeavePacketCodec.decode(hex(0x7c) + message))
        assertEquals(7, packet.counter)
        assertTrue(packet.first && packet.last)
        assertContentEquals(message, packet.payload)
    }

    @Test
    fun `control lengths reserved bits malformed sizes and unknown commands fail before data is exposed`() {
        val invalid =
            listOf(
                byteArrayOf(),
                hex(0x80, 0, 1, 0, 1, 0),
                hex(0x81, 0, 1, 0),
                hex(0x80, 0, 2, 0, 1, 0, 20),
                hex(0x80, 0, 1, 0, 1, 0, 19),
                hex(0x81, 0, 1, 2, 0),
                hex(0x90, 0, 1, 0, 1, 0, 20),
                hex(0x91, 0, 1, 0, 20),
                hex(0x82, 0),
                hex(0x83),
                hex(0x01, 0),
                hex(0x02, 0),
                hex(0x80) + ByteArray(20),
            )
        invalid.forEach { bytes -> assertFailsWith<IllegalArgumentException> { WeavePacketCodec.decode(bytes) } }
        assertFailsWith<IllegalArgumentException> { WeavePacketCodec.data(8, true, true, byteArrayOf()) }
        assertFailsWith<IllegalArgumentException> { WeavePacketCodec.data(-1, true, true, byteArrayOf()) }
        assertFailsWith<IllegalArgumentException> { WeavePacketCodec.connectionRequest(payload = ByteArray(14)) }
        assertFailsWith<IllegalArgumentException> { WeavePacketCodec.connectionConfirm(payload = ByteArray(16)) }
        assertFailsWith<IllegalArgumentException> { WeavePacketCodec.decode(ByteArray(21)) }
    }

    @Test
    fun `maximum control payloads fit the initial twenty byte packet`() {
        val requestPayload = ByteArray(13) { it.toByte() }
        val confirmPayload = ByteArray(15) { it.toByte() }
        val request = WeavePacketCodec.connectionRequest(payload = requestPayload)
        val confirm = WeavePacketCodec.connectionConfirm(payload = confirmPayload)
        assertEquals(20, request.size)
        assertEquals(20, confirm.size)
        assertContentEquals(requestPayload, assertIs<WeavePacket.ConnectionRequest>(WeavePacketCodec.decode(request)).payload)
        assertContentEquals(confirmPayload, assertIs<WeavePacket.ConnectionConfirm>(WeavePacketCodec.decode(confirm)).payload)
    }

    @Test
    fun `maximum record survives packet counter wraps and consecutive records remain ordered`() {
        val first = ByteArray(WeavePacketFragmenter.MAX_MESSAGE_BYTES) { (it * 37).toByte() }
        val packets = WeavePacketFragmenter.fragment(first)
        assertTrue(packets.all { it.size in 2..20 })
        assertTrue(packets.size > 8)
        val assembler = WeavePacketAssembler()
        packets.dropLast(1).forEach { assertNull(assembler.accept(it)) }
        assertContentEquals(first, assembler.accept(packets.last()))
        val second = hex(0xab, 0xcd)
        val secondPacket = WeavePacketFragmenter.fragment(second, initialCounter = (1 + packets.size) % 8).single()
        assertContentEquals(second, assembler.accept(secondPacket))
    }

    @Test
    fun `empty single packet records and negotiated maximum packets preserve exact bytes`() {
        val empty = WeavePacketFragmenter.fragment(byteArrayOf(), initialCounter = 7).single()
        assertContentEquals(hex(0x7c), empty)
        assertContentEquals(byteArrayOf(), WeavePacketAssembler(initialCounter = 7).accept(empty))

        val message = ByteArray(1024) { it.toByte() }
        val packets = WeavePacketFragmenter.fragment(message, packetSize = 509)
        assertEquals(listOf(509, 509, 9), packets.map { it.size })
        val assembler = WeavePacketAssembler(packetSize = 509)
        assertNull(assembler.accept(packets[0]))
        assertNull(assembler.accept(packets[1]))
        assertContentEquals(message, assembler.accept(packets[2]))
    }

    @Test
    fun `dropped duplicate reordered and replacement first packets terminate the receive lane`() {
        val packets = WeavePacketFragmenter.fragment(ByteArray(60))
        listOf(
            listOf(packets[1]),
            listOf(packets[0], packets[0]),
            listOf(packets[0], packets[2]),
            listOf(packets[0], WeavePacketCodec.data(2, true, false, hex(1))),
            listOf(WeavePacketCodec.connectionConfirm()),
            listOf(WeavePacketCodec.data(1, true, false, byteArrayOf())),
        ).forEach { invalidSequence ->
            val assembler = WeavePacketAssembler()
            invalidSequence.dropLast(1).forEach { assertNull(assembler.accept(it)) }
            assertFailsWith<IllegalArgumentException> { assembler.accept(invalidSequence.last()) }
            assertFailsWith<IllegalStateException> { assembler.accept(packets.first()) }
        }
    }

    @Test
    fun `record budget is enforced cumulatively and timeout close discards partial data`() {
        val packets = WeavePacketFragmenter.fragment(ByteArray(40))
        val assembler = WeavePacketAssembler(maxMessageBytes = 30)
        assertNull(assembler.accept(packets[0]))
        assertFailsWith<IllegalArgumentException> { assembler.accept(packets[1]) }
        assertFailsWith<IllegalStateException> { assembler.accept(packets[2]) }
        assertFailsWith<IllegalArgumentException> { WeavePacketFragmenter.fragment(ByteArray(31), maxMessageBytes = 30) }

        val interrupted = WeavePacketAssembler()
        assertNull(interrupted.accept(packets[0]))
        interrupted.close()
        assertFailsWith<IllegalStateException> { interrupted.accept(packets[1]) }
        val replacement = WeavePacketAssembler()
        assertNull(replacement.accept(packets[0]))
        assertNull(replacement.accept(packets[1]))
        assertContentEquals(ByteArray(40), replacement.accept(packets[2]))
    }

    @Test
    fun `decoder and fragmenter retain owned copies across native buffer reuse`() {
        val source = hex(0x1c, 1, 2, 3)
        val packet = assertIs<WeavePacket.Data>(WeavePacketCodec.decode(source))
        source.fill(0)
        assertContentEquals(hex(1, 2, 3), packet.payload)
        val message = hex(1, 2, 3)
        val fragmented = WeavePacketFragmenter.fragment(message).single()
        message.fill(0)
        assertContentEquals(hex(0x1c, 1, 2, 3), fragmented)
    }

    private fun hex(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }
}
