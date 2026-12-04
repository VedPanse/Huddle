package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.NearbyConfiguration
import com.kotlinfoundation.koko.data.source.nearby.NearbyFramer
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.ProfileMetadataResponse
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NearbyProtocolTest {
    @Test
    fun `large messages reassemble out of order and duplicate chunks never redeliver`() {
        val framer = NearbyFramer()
        val bytes = ByteArray(262_144) { (it % 251).toByte() }
        val frames = framer.split(bytes)
        assertTrue(frames.all { it.size <= NearbyConfiguration.MAX_PAYLOAD_BYTES })
        assertNull(framer.accept("peer", frames.last()))
        assertNull(framer.accept("peer", frames.last()))
        var result: ByteArray? = null
        frames.dropLast(1).reversed().forEach { frame -> result = framer.accept("peer", frame) ?: result }
        assertContentEquals(bytes, result)
        frames.forEach { assertNull(framer.accept("peer", it)) }
    }

    @Test
    fun `conflicting duplicates invalid lengths and excessive incomplete transfers are rejected`() {
        val framer = NearbyFramer()
        val frames = framer.split(ByteArray(50_000) { 1 })
        assertNull(framer.accept("peer", frames.first()))
        val conflicting = frames.first().copyOf().also { it[it.lastIndex] = 2 }
        assertFailsWith<IllegalArgumentException> { framer.accept("peer", conflicting) }
        assertFailsWith<IllegalArgumentException> { framer.accept("peer", frames[1].dropLast(1).toByteArray()) }
        assertNull(framer.accept("peer", framer.split(ByteArray(50_000) { 3 }).first()))
        assertFailsWith<IllegalArgumentException> { framer.accept("peer", framer.split(ByteArray(50_000) { 4 }).first()) }
        assertFailsWith<IllegalArgumentException> { framer.split(ByteArray(262_145)) }
    }

    @Test
    fun `abandoned transfers expire and disconnect releases the peer allocation`() {
        var now = 0L
        val framer = NearbyFramer { now }
        repeat(2) { assertNull(framer.accept("peer", framer.split(ByteArray(50_000) { it.toByte() }).first())) }
        now = NearbyFramer.TIMEOUT_MILLIS + 1
        assertNull(framer.accept("peer", framer.split(ByteArray(50_000) { 3 }).first()))
        framer.forget("peer")
        repeat(2) { assertNull(framer.accept("peer", framer.split(ByteArray(50_000) { 4 }).first())) }
    }

    @Test
    fun `public metadata and announcements preserve exact identity without embedding photo bytes`() {
        val profile = PeerProfile("abc-123", "Ved", jpegHeader(100, 100), OrbColor.VIOLET)
        assertEquals(profile.id, NearbyProtocol.announcedProfileId(NearbyProtocol.announcement(profile.id)))
        val metadata =
            ProfileMetadataResponse(
                profile.id,
                profile.displayName,
                profile.orbColor.id,
                1,
                canvasSha256(profile.photoBytes.toByteArray()),
                profile.photoBytes.size,
            )
        val message = NearbyProtocol.decode(NearbyProtocol.encode(metadata)) as ProfileMetadataResponse
        assertEquals(metadata, message)
        assertEquals(profile.copy(photoBytes = emptyList()), message.asPublicProfile())
        assertFailsWith<IllegalArgumentException> { NearbyProtocol.announcedProfileId("OTHER:abc".encodeToByteArray()) }
        assertFailsWith<IllegalArgumentException> { NearbyProtocol.announcedProfileId("HDL1:abc".encodeToByteArray()) }
        assertFailsWith<IllegalArgumentException> { NearbyProtocol.announcedProfileId("HDL6:abc".encodeToByteArray()) }
        assertFailsWith<IllegalArgumentException> { NearbyProtocol.announcedProfileId("HDL7:abc".encodeToByteArray()) }
        assertFailsWith<IllegalArgumentException> { NearbyProtocol.announcedProfileId("HDL8:abc".encodeToByteArray()) }
        assertFailsWith<IllegalArgumentException> { NearbyProtocol.announcedProfileId("HDL9:abc".encodeToByteArray()) }
        assertFailsWith<IllegalArgumentException> { NearbyProtocol.announcedProfileId("HDL10:abc".encodeToByteArray()) }
    }

    @Test
    fun `small interleaved frames preserve every byte and complete control messages need no partial reservation`() {
        val framer = NearbyFramer()
        val original = ByteArray(6_000) { (it % 251).toByte() }
        val first = framer.outgoing(original, NearbyFramer.PREFERRED_CHUNK_BYTES)
        assertTrue((0 until first.count).all { first.frame(it).size <= 512 })
        val second = framer.outgoing(ByteArray(6_000) { 2 }, NearbyFramer.PREFERRED_CHUNK_BYTES)
        assertNull(framer.accept("peer", first.frame(0)))
        assertNull(framer.accept("peer", second.frame(0)))
        val control = "bounded-control".encodeToByteArray()
        assertContentEquals(control, framer.accept("peer", framer.split(control, NearbyFramer.PREFERRED_CHUNK_BYTES).single()))
        var result: ByteArray? = null
        (1 until first.count).forEach { index -> result = framer.accept("peer", first.frame(index)) ?: result }
        assertContentEquals(original, result)
    }

    @Test
    fun `an empty abort frees only its own partial stream and late old chunks cannot revive it`() {
        val framer = NearbyFramer()
        val first = framer.outgoing(ByteArray(3_000) { 1 }, NearbyFramer.PREFERRED_CHUNK_BYTES)
        val second = framer.outgoing(ByteArray(3_000) { 2 }, NearbyFramer.PREFERRED_CHUNK_BYTES)
        assertNull(framer.accept("peer", first.frame(0)))
        assertNull(framer.accept("peer", second.frame(0)))
        assertNull(framer.accept("peer", first.abort()))
        repeat(first.count) { assertNull(framer.accept("peer", first.frame(it))) }
        val replacement = framer.outgoing(ByteArray(3_000) { 3 }, NearbyFramer.PREFERRED_CHUNK_BYTES)
        assertNull(framer.accept("peer", replacement.frame(0)))
        assertFailsWith<IllegalArgumentException> {
            framer.accept("peer", framer.outgoing(ByteArray(3_000) { 4 }, NearbyFramer.PREFERRED_CHUNK_BYTES).frame(0))
        }
        var result: ByteArray? = null
        (1 until second.count).forEach { result = framer.accept("peer", second.frame(it)) ?: result }
        assertContentEquals(ByteArray(3_000) { 2 }, result)
        assertFailsWith<IllegalArgumentException> { framer.accept("peer", first.abort() + byteArrayOf(1)) }
    }

    @Test
    fun `duplicate frames do not extend an incomplete streams idle budget`() {
        var now = 0L
        val framer = NearbyFramer { now }
        val held = framer.split(ByteArray(3_000) { 1 }, NearbyFramer.PREFERRED_CHUNK_BYTES)
        assertNull(framer.accept("peer", held.first()))
        now = NearbyFramer.TIMEOUT_MILLIS - 1
        assertNull(framer.accept("peer", held.first()))
        now = NearbyFramer.TIMEOUT_MILLIS + 1
        repeat(2) {
            assertNull(framer.accept("peer", framer.split(ByteArray(3_000) { 2 }, NearbyFramer.PREFERRED_CHUNK_BYTES).first()))
        }
    }

    @Test
    fun `malformed frames cannot expose private source data in parser errors`() {
        val secret = "private-resume-credential-never-log-this"
        val bytes =
            """{"type":"activity_resume","activity_id":"room","resume_credential":"$secret","unexpected":true}"""
                .encodeToByteArray()
        val error = assertFails { NearbyProtocol.decode(bytes) }
        assertFalse(error.message.orEmpty().contains(secret))
        assertFalse(error.message.orEmpty().contains("JSON input:"))
    }
}
