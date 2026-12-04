package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.repository.PublicProfilePhotos
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.ProfilePhotoChunk
import com.kotlinfoundation.koko.data.source.nearby.ProfilePhotoRequest
import com.kotlinfoundation.koko.data.source.nearby.PublicProfileLimits
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PublicProfilePhotosTest {
    @Test
    fun `thumbnail requests pull one small chunk at a time and validate the completed JPEG`() {
        val photo = profilePhoto(16 * 1024)
        val description = metadata("person", photo)
        val sender = PublicProfilePhotos { 0 }.apply { setOwn(description, photo.toByteArray()) }
        val receiver = PublicProfilePhotos { 0 }
        assertTrue(receiver.metadata("peer", 1, description).isEmpty())
        var request = assertIs<ProfilePhotoRequest>(receiver.maintain(listOf("peer" to 1L)).single().message)
        repeat(16) { index ->
            assertEquals(index, request.index)
            val response =
                assertIs<ProfilePhotoChunk>(
                    sender
                        .request("peer", 1, request)
                        .outgoing
                        .single()
                        .message,
                )
            assertTrue(NearbyProtocol.encode(response).size <= PublicProfileLimits.CHUNK_ENVELOPE_BYTES)
            val effects = receiver.chunk("peer", 1, response)
            if (index == 15) {
                assertEquals(photo, effects.photo)
                assertTrue(effects.outgoing.isEmpty())
            } else {
                assertEquals(null, effects.photo)
                request = assertIs<ProfilePhotoRequest>(effects.outgoing.single().message)
            }
        }
        assertEquals(0, receiver.incompleteCount)
        assertEquals(photo.size, receiver.cachedBytes)
        assertEquals(photo, receiver.metadata("peer", 2, description))
        assertTrue(receiver.maintain(listOf("peer" to 2L)).isEmpty())
    }

    @Test
    fun `three peers reserve at most two incomplete thumbnails and thirty two kibibytes`() {
        val receiver = PublicProfilePhotos { 0 }
        val descriptions = (1..3).associate { index -> "peer-$index" to metadata("person-$index", profilePhoto(16 * 1024, index.toByte())) }
        descriptions.forEach { (endpoint, description) -> receiver.metadata(endpoint, 1, description) }
        val eligible = descriptions.keys.map { it to 1L }
        assertEquals(2, receiver.maintain(eligible).size)
        assertEquals(2, receiver.incompleteCount)
        assertEquals(32 * 1024, receiver.incompleteBytes)
        assertTrue(receiver.maintain(eligible).isEmpty())
        receiver.forget("peer-1")
        assertEquals("peer-3", receiver.maintain(eligible).single().endpoint)
        assertEquals(32 * 1024, receiver.incompleteBytes)
    }

    @Test
    fun `a lost final thumbnail chunk retries without supplying an unvalidated photo`() {
        var now = 0L
        val photo = profilePhoto(2048)
        val description = metadata("person", photo)
        val sender = PublicProfilePhotos { now }.apply { setOwn(description, photo.toByteArray()) }
        val receiver = PublicProfilePhotos { now }.apply { metadata("peer", 4, description) }
        val first = assertIs<ProfilePhotoRequest>(receiver.maintain(listOf("peer" to 4L)).single().message)
        val chunk =
            assertIs<ProfilePhotoChunk>(
                sender
                    .request("peer", 4, first)
                    .outgoing
                    .single()
                    .message,
            )
        val finalRequest =
            assertIs<ProfilePhotoRequest>(
                receiver
                    .chunk("peer", 4, chunk)
                    .outgoing
                    .single()
                    .message,
            )
        assertEquals(1, finalRequest.index)
        now = 15_000
        assertTrue(receiver.maintain(listOf("peer" to 4L)).isEmpty())
        assertEquals(0, receiver.incompleteBytes)
        assertEquals(0, receiver.cachedBytes)
        now = 16_000
        val retry = assertIs<ProfilePhotoRequest>(receiver.maintain(listOf("peer" to 4L)).single().message)
        assertEquals(0, retry.index)
        assertTrue(retry.requestId != first.requestId)
        val staleFinal =
            assertIs<ProfilePhotoChunk>(
                sender
                    .request("peer", 4, finalRequest)
                    .outgoing
                    .single()
                    .message,
            )
        assertEquals(null, receiver.chunk("peer", 4, staleFinal).photo)
    }

    @Test
    fun `changing or removing a photo rejects late chunks from the earlier descriptor`() {
        val oldPhoto = profilePhoto(2048)
        val old = metadata("person", oldPhoto)
        val sender = PublicProfilePhotos { 0 }.apply { setOwn(old, oldPhoto.toByteArray()) }
        val receiver = PublicProfilePhotos { 0 }.apply { metadata("peer", 1, old) }
        val request = assertIs<ProfilePhotoRequest>(receiver.maintain(listOf("peer" to 1L)).single().message)
        val late =
            assertIs<ProfilePhotoChunk>(
                sender
                    .request("peer", 1, request)
                    .outgoing
                    .single()
                    .message,
            )
        receiver.metadata("peer", 1, metadata("person", revision = 2))
        assertEquals(null, receiver.chunk("peer", 1, late).photo)
        assertEquals(0, receiver.incompleteBytes)
        assertTrue(receiver.maintain(listOf("peer" to 1L)).isEmpty())
    }

    @Test
    fun `bad digest or unsafe JPEG dimensions discard only the optional transfer`() {
        listOf(false, true).forEach { unsafeDimensions ->
            val photo = profilePhoto(512, width = if (unsafeDimensions) 193 else 192)
            val description = metadata("person", photo)
            val sender = PublicProfilePhotos { 0 }.apply { setOwn(description, photo.toByteArray()) }
            val receiver = PublicProfilePhotos { 0 }.apply { metadata("peer", 1, description) }
            val request = assertIs<ProfilePhotoRequest>(receiver.maintain(listOf("peer" to 1L)).single().message)
            val correct =
                assertIs<ProfilePhotoChunk>(
                    sender
                        .request("peer", 1, request)
                        .outgoing
                        .single()
                        .message,
                )
            val packet = if (unsafeDimensions) correct else correct.copy(data = correct.data.replaceFirst('A', 'B'))
            val effects = receiver.chunk("peer", 1, packet)
            assertEquals(null, effects.photo)
            assertEquals(0, receiver.incompleteBytes)
            assertEquals(0, receiver.cachedBytes)
        }
    }

    @Test
    fun `conflicting duplicates never replace validated bytes or grow transfer memory`() {
        val photo = profilePhoto(2048)
        val description = metadata("person", photo)
        val sender = PublicProfilePhotos { 0 }.apply { setOwn(description, photo.toByteArray()) }
        val receiver = PublicProfilePhotos { 0 }.apply { metadata("peer", 1, description) }
        val request = assertIs<ProfilePhotoRequest>(receiver.maintain(listOf("peer" to 1L)).single().message)
        val first =
            assertIs<ProfilePhotoChunk>(
                sender
                    .request("peer", 1, request)
                    .outgoing
                    .single()
                    .message,
            )
        assertNotNull(receiver.chunk("peer", 1, first).outgoing.singleOrNull())
        assertTrue(receiver.chunk("peer", 1, first).outgoing.isEmpty())
        receiver.chunk("peer", 1, first.copy(data = first.data.replaceFirst('A', 'B')))
        assertEquals(0, receiver.incompleteBytes)
        assertEquals(0, receiver.cachedBytes)
    }

    @Test
    fun `out of order matching chunks converge without duplicate allocation`() {
        val photo = profilePhoto(2048)
        val description = metadata("person", photo)
        val sender = PublicProfilePhotos { 0 }.apply { setOwn(description, photo.toByteArray()) }
        val receiver = PublicProfilePhotos { 0 }.apply { metadata("peer", 1, description) }
        val request = assertIs<ProfilePhotoRequest>(receiver.maintain(listOf("peer" to 1L)).single().message)
        val later =
            assertIs<ProfilePhotoChunk>(
                sender
                    .request("peer", 1, request.copy(index = 1))
                    .outgoing
                    .single()
                    .message,
            )
        val missing =
            assertIs<ProfilePhotoRequest>(
                receiver
                    .chunk("peer", 1, later)
                    .outgoing
                    .single()
                    .message,
            )
        assertEquals(0, missing.index)
        val earlier =
            assertIs<ProfilePhotoChunk>(
                sender
                    .request("peer", 1, missing)
                    .outgoing
                    .single()
                    .message,
            )
        assertEquals(photo, receiver.chunk("peer", 1, earlier).photo)
        assertEquals(null, receiver.chunk("peer", 1, later).photo)
        assertEquals(0, receiver.incompleteBytes)
    }

    @Test
    fun `completed photo cache stays bounded and a removed descriptor releases its bytes`() {
        val receiver = PublicProfilePhotos { 0 }
        repeat(17) { index ->
            val endpoint = "peer-$index"
            val photo = profilePhoto(16 * 1024, (index + 1).toByte())
            val description = metadata("person-$index", photo)
            val sender = PublicProfilePhotos { 0 }.apply { setOwn(description, photo.toByteArray()) }
            receiver.metadata(endpoint, 1, description)
            var request = assertIs<ProfilePhotoRequest>(receiver.maintain(listOf(endpoint to 1L)).single().message)
            repeat(16) { part ->
                val chunk =
                    assertIs<ProfilePhotoChunk>(
                        sender
                            .request(endpoint, 1, request)
                            .outgoing
                            .single()
                            .message,
                    )
                val result = receiver.chunk(endpoint, 1, chunk)
                if (part < 15) request = assertIs<ProfilePhotoRequest>(result.outgoing.single().message)
            }
            assertTrue(receiver.cachedBytes <= 256 * 1024)
        }
        assertEquals(256 * 1024, receiver.cachedBytes)
        repeat(17) { receiver.forget("peer-$it") }
        assertEquals(0, receiver.cachedBytes)
    }
}
