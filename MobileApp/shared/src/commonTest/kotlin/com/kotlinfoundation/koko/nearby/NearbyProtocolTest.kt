package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.NearbyConfiguration
import com.kotlinfoundation.koko.data.source.nearby.NearbyFramer
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.PublicProfileResponse
import com.kotlinfoundation.koko.data.source.nearby.asResponse
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.PeerProfile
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
    fun `public profiles and announcements preserve exact names photos and stable ids`() {
        val profile = PeerProfile("abc-123", "Ved", jpegHeader(100, 100), OrbColor.VIOLET)
        assertEquals(profile.id, NearbyProtocol.announcedProfileId(NearbyProtocol.announcement(profile.id)))
        val message = NearbyProtocol.decode(NearbyProtocol.encode(PublicProfileResponse(profile.asResponse()))) as PublicProfileResponse
        assertEquals(profile, message.profile.asDomain())
        assertFailsWith<IllegalArgumentException> { NearbyProtocol.announcedProfileId("OTHER:abc".encodeToByteArray()) }
        assertFailsWith<IllegalArgumentException> { NearbyProtocol.announcedProfileId("HDL1:abc".encodeToByteArray()) }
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
