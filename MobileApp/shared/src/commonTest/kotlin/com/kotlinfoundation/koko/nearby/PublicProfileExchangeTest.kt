package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.repository.PublicProfileExchange
import com.kotlinfoundation.koko.data.repository.PublicProfilePhotos
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.ProfileMetadataResponse
import com.kotlinfoundation.koko.data.source.nearby.ProfilePhotoChunk
import com.kotlinfoundation.koko.data.source.nearby.ProfilePhotoRequest
import com.kotlinfoundation.koko.data.source.nearby.ProfilePing
import com.kotlinfoundation.koko.data.source.nearby.ProfilePong
import com.kotlinfoundation.koko.data.source.nearby.PublicProfileLimits
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Metadata progress and native receipts are independent; neither implies activity admission. */
class PublicProfileExchangeTest {
    @Test
    fun `identity becomes ready after reciprocal metadata without waiting for the thumbnail`() {
        val owner = PeerProfile("owner", "Owner")
        val exchange = PublicProfileExchange { 0 }
        val sending = exchange.open("peer", 1, "other", owner).outgoing.single()
        val photo = profilePhoto(16 * 1024)
        val received = assertNotNull(exchange.receive("peer", metadata("other", photo), owner))
        assertTrue(received.ready.isEmpty(), "Receiving metadata does not stand in for our own delivery receipt.")
        val delivered = exchange.complete(sending, null)
        val person = delivered.ready.single().profile
        assertEquals("Other", person.displayName)
        assertEquals(OrbColor.VIOLET, person.orbColor)
        assertTrue(person.photoBytes.isEmpty())
        assertIs<ProfilePhotoRequest>(delivered.outgoing.single().message)
        assertTrue(exchange.complete(sending, null).ready.isEmpty(), "Duplicate receipts cannot publish identity twice.")
        assertTrue(assertNotNull(exchange.receive("peer", metadata("other", photo), owner)).ready.isEmpty())
    }

    @Test
    fun `missing remote metadata expires the connected channel instead of waiting forever`() {
        var now = 0L
        val owner = PeerProfile("owner", "Owner")
        val exchange = PublicProfileExchange { now }
        val sending = exchange.open("peer", 3, "other", owner).outgoing.single()
        exchange.complete(sending, null)
        now = 14_999
        assertTrue(exchange.maintain(owner).expired.isEmpty())
        now = 15_000
        assertEquals(
            3L,
            exchange
                .maintain(owner)
                .expired
                .single()
                .connectionId,
        )
        assertTrue(exchange.maintain(owner).expired.isEmpty(), "Expiry is emitted once per incarnation.")
        assertTrue(assertNotNull(exchange.receive("peer", metadata("other"), owner)).ready.isEmpty())
    }

    @Test
    fun `one withheld delivery receipt does not delay another public identity`() {
        var now = 0L
        val owner = PeerProfile("owner", "Owner")
        val exchange = PublicProfileExchange { now }
        val slow = exchange.open("slow", 1, "slow-person", owner).outgoing.single()
        exchange.receive("slow", metadata("slow-person"), owner)
        val fast = exchange.open("fast", 2, "fast-person", owner).outgoing.single()
        exchange.receive("fast", metadata("fast-person"), owner)
        assertEquals(
            "fast",
            exchange
                .complete(fast, null)
                .ready
                .single()
                .endpointId,
        )
        now = 15_000
        assertEquals(
            "slow",
            exchange
                .maintain(owner)
                .expired
                .single()
                .endpointId,
        )
        assertFalse(exchange.workCurrent(slow))
    }

    @Test
    fun `late receipt cannot ready a later connection with the same native endpoint`() {
        val owner = PeerProfile("owner", "Owner")
        val exchange = PublicProfileExchange { 0 }
        val old = exchange.open("peer", 1, "other", owner).outgoing.single()
        exchange.forget("peer")
        val current = exchange.open("peer", 2, "other", owner).outgoing.single()
        exchange.receive("peer", metadata("other"), owner)
        assertTrue(exchange.complete(old, null).ready.isEmpty())
        assertFalse(exchange.workCurrent(old))
        assertEquals(
            "other",
            exchange
                .complete(current, null)
                .ready
                .single()
                .profile.id,
        )
    }

    @Test
    fun `a stale pong cannot clear the liveness deadline`() {
        var now = 0L
        val owner = PeerProfile("owner", "Owner")
        val exchange = PublicProfileExchange { now }
        val first = exchange.open("peer", 1, "other", owner).outgoing.single()
        exchange.receive("peer", metadata("other"), owner)
        exchange.complete(first, null)
        now = 9_999
        assertTrue(exchange.maintain(owner).outgoing.isEmpty())
        now = 10_000
        val probe = exchange.maintain(owner).outgoing.single()
        assertIs<ProfilePing>(probe.message)
        exchange.complete(probe, null)
        now = 24_999
        exchange.receive("peer", ProfilePong("stale-nonce"), owner)
        assertTrue(exchange.maintain(owner).expired.isEmpty())
        now = 25_000
        assertEquals(
            "peer",
            exchange
                .maintain(owner)
                .expired
                .single()
                .endpointId,
        )
    }

    @Test
    fun `matching pong retains the channel and a later probe has a fresh nonce`() {
        var now = 0L
        val owner = PeerProfile("owner", "Owner")
        val exchange = PublicProfileExchange { now }
        val first = exchange.open("peer", 1, "other", owner).outgoing.single()
        exchange.receive("peer", metadata("other"), owner)
        exchange.complete(first, null)
        now = 10_000
        val probe = exchange.maintain(owner).outgoing.single()
        exchange.complete(probe, null)
        val nonce = assertIs<ProfilePing>(probe.message).nonce
        now = 24_000
        exchange.receive("peer", ProfilePong(nonce), owner)
        now = 25_000
        assertTrue(exchange.maintain(owner).expired.isEmpty())
        now = 34_000
        assertTrue(
            assertIs<ProfilePing>(
                exchange
                    .maintain(owner)
                    .outgoing
                    .single()
                    .message,
            ).nonce != nonce,
        )
    }

    @Test
    fun `validated drawing progress retires a lost pong probe without extending stale work`() {
        var now = 0L
        val owner = PeerProfile("owner", "Owner")
        val exchange = PublicProfileExchange { now }
        val first = exchange.open("peer", 1, "other", owner).outgoing.single()
        exchange.receive("peer", metadata("other"), owner)
        exchange.complete(first, null)
        now = 10_000
        val probe = exchange.maintain(owner).outgoing.single()
        now = 24_000
        exchange.progress("peer")
        assertFalse(exchange.workCurrent(probe), "Late probe completion cannot expire a channel that has since made validated progress.")
        assertTrue(exchange.complete(probe, IllegalStateException("Obsolete probe failure")).expired.isEmpty())
        now = 25_000
        assertTrue(exchange.maintain(owner).expired.isEmpty())
        now = 33_999
        assertTrue(exchange.maintain(owner).outgoing.isEmpty())
        now = 34_000
        val next = exchange.maintain(owner).outgoing.single()
        assertTrue(assertIs<ProfilePing>(next.message).nonce != assertIs<ProfilePing>(probe.message).nonce)
    }

    @Test
    fun `accepted public traffic proves liveness while stale descriptors do not`() {
        listOf(false, true).forEach { validTraffic ->
            var now = 0L
            val owner = PeerProfile("owner", "Owner")
            val exchange = PublicProfileExchange { now }
            val first = exchange.open("peer", 1, "other", owner).outgoing.single()
            exchange.receive("peer", metadata("other", revision = 2), owner)
            exchange.complete(first, null)
            now = 10_000
            exchange.maintain(owner)
            now = 24_999
            if (validTraffic) {
                exchange.receive("peer", ProfilePing("current-peer-probe"), owner)
            } else {
                exchange.receive("peer", metadata("other", revision = 1), owner)
                exchange.receive("peer", ProfilePhotoChunk("old-photo-request", 1, "0".repeat(64), 0, 1, "AA=="), owner)
                exchange.receive("peer", ProfilePong("old-pong"), owner)
            }
            now = 25_000
            assertEquals(if (validTraffic) 0 else 1, exchange.maintain(owner).expired.size)
        }
    }

    @Test
    fun `identity ready reports elapsed exchange time once while presentation changes omit timing`() {
        var now = 100L
        val owner = PeerProfile("owner", "Owner")
        val exchange = PublicProfileExchange { now }
        val first = exchange.open("peer", 1, "other", owner).outgoing.single()
        now = 250
        exchange.receive("peer", metadata("other"), owner)
        now = 350
        assertEquals(
            250L,
            exchange
                .complete(first, null)
                .ready
                .single()
                .elapsedMillis,
        )
        assertTrue(exchange.complete(first, null).ready.isEmpty())
        now = 400
        val change = assertNotNull(exchange.receive("peer", metadata("other", revision = 2).copy(displayName = "New name"), owner))
        assertTrue(change.ready.isEmpty())
        assertEquals(null, change.changed.single().elapsedMillis)
    }

    @Test
    fun `maximum profile photo never enters the identity metadata frame`() {
        val owner = PeerProfile("owner", "名".repeat(48), profilePhoto(16 * 1024), OrbColor.GLACIER)
        val exchange = PublicProfileExchange { 0 }
        val message =
            assertIs<ProfileMetadataResponse>(
                exchange
                    .open("peer", 1, "other", owner)
                    .outgoing
                    .single()
                    .message,
            )
        assertTrue(NearbyProtocol.encode(message).size <= PublicProfileLimits.METADATA_BYTES)
        assertEquals(16 * 1024, message.photoSize)
        assertEquals(canvasSha256(owner.photoBytes.toByteArray()), message.photoSha256)
        assertEquals(owner.copy(photoBytes = emptyList()), message.asPublicProfile())
    }

    @Test
    fun `thumbnail reply before the request receipt cannot strand its next chunk`() {
        val owner = PeerProfile("owner", "Owner")
        val photo = profilePhoto(2048)
        val description = metadata("other", photo)
        val sender = PublicProfilePhotos { 0 }.apply { setOwn(description, photo.toByteArray()) }
        val exchange = PublicProfileExchange { 0 }
        val initial = exchange.open("peer", 1, "other", owner).outgoing.single()
        exchange.receive("peer", description, owner)
        val first = exchange.complete(initial, null).outgoing.single()
        val firstChunk =
            assertIs<ProfilePhotoChunk>(
                sender
                    .request("peer", 1, assertIs<ProfilePhotoRequest>(first.message))
                    .outgoing
                    .single()
                    .message,
            )
        val next = assertNotNull(exchange.receive("peer", firstChunk, owner)).outgoing.single()
        assertFalse(exchange.workCurrent(first))
        assertTrue(exchange.workCurrent(next))
        assertTrue(exchange.complete(first, IllegalStateException("Late receipt failure")).expired.isEmpty())
        val finalChunk =
            assertIs<ProfilePhotoChunk>(
                sender
                    .request("peer", 1, assertIs<ProfilePhotoRequest>(next.message))
                    .outgoing
                    .single()
                    .message,
            )
        val complete = assertNotNull(exchange.receive("peer", finalChunk, owner))
        assertEquals(
            photo,
            complete.changed
                .single()
                .profile.photoBytes,
        )
        assertTrue(complete.ready.isEmpty(), "Optional photo completion cannot replay identity-ready effects.")
    }

    @Test
    fun `editing the local photo invalidates its old queued chunk without resetting identity`() {
        val owner = PeerProfile("owner", "Owner", profilePhoto(2048))
        val exchange = PublicProfileExchange { 0 }
        val initial = exchange.open("peer", 1, "other", owner).outgoing.single()
        val initialMetadata = assertIs<ProfileMetadataResponse>(initial.message)
        exchange.receive("peer", metadata("other"), owner)
        exchange.complete(initial, null)
        val response =
            assertNotNull(
                exchange.receive("peer", ProfilePhotoRequest("photo-request", 1, assertNotNull(initialMetadata.photoSha256), 0), owner),
            ).outgoing.single()
        assertIs<ProfilePhotoChunk>(response.message)
        val update = exchange.updateOwn(owner.copy(photoBytes = emptyList()))
        assertFalse(exchange.workCurrent(response))
        assertEquals(0, assertIs<ProfileMetadataResponse>(update.outgoing.single().message).photoSize)
        assertTrue(exchange.complete(response, IllegalStateException("Late old-photo completion")).expired.isEmpty())
        assertTrue(exchange.complete(update.outgoing.single(), null).ready.isEmpty())
    }
}

internal fun profilePhoto(
    size: Int,
    seed: Byte = 1,
    width: Int = 192,
): List<Byte> {
    val header = jpegHeader(width, 192)
    require(size >= header.size)
    return header.dropLast(2) + List(size - header.size) { seed } + header.takeLast(2)
}

internal fun metadata(
    id: String,
    photo: List<Byte> = emptyList(),
    revision: Long = 1,
): ProfileMetadataResponse =
    ProfileMetadataResponse(
        id,
        "Other",
        OrbColor.VIOLET.id,
        revision,
        photo
            .takeIf {
                it.isNotEmpty()
            }?.toByteArray()
            ?.let(::canvasSha256),
        photo.size,
    )
