package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasFileManifestResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasFileOfferResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasFileTransferSession
import com.kotlinfoundation.koko.data.source.nearby.CanvasIncomingFile
import com.kotlinfoundation.koko.data.source.nearby.CanvasLiveState
import com.kotlinfoundation.koko.data.source.nearby.CanvasOutgoingFiles
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomContext
import com.kotlinfoundation.koko.data.source.nearby.FILE_CHUNK_BYTES
import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import com.kotlinfoundation.koko.domain.model.copyCanvasAssetBytes
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanvasFileBuffersTest {
    @Test
    fun `contiguous receiver validates duplicate bytes and rejects gaps before copying`() {
        val asset = CanvasFileNetwork.asset(FILE_CHUNK_BYTES + 3)
        val manifest = CanvasFileManifestResponse.from(asset)
        val incoming = CanvasIncomingFile("peer", "endpoint", "nonce", manifest, 0, 0)
        val first = asset.bytes.take(FILE_CHUNK_BYTES).toByteArray()
        assertFailsWith<IllegalArgumentException> { incoming.accept(FILE_CHUNK_BYTES, byteArrayOf(1, 2, 3), 1) }
        assertEquals(0, incoming.receivedBytes)
        incoming.accept(0, first, 1)
        incoming.accept(0, first.copyOf(), 2)
        assertEquals(FILE_CHUNK_BYTES, incoming.receivedBytes)
        assertFailsWith<IllegalArgumentException> { incoming.accept(0, first.copyOf().apply { this[0]++ }, 3) }
        assertTrue(incoming.accept(FILE_CHUNK_BYTES, asset.bytes.takeLast(3).toByteArray(), 4))
        assertContentEquals(asset.bytes.copyCanvasAssetBytes(), incoming.completedAsset().bytes.copyCanvasAssetBytes())
    }

    @Test
    fun `declared incoming reservations bound both bytes and transfers per peer`() =
        runTest {
            val state = MutableStateFlow(CanvasLiveState())
            val context =
                CanvasRoomContext(
                    "files",
                    "host",
                    Participant("host", "Host"),
                    mapOf(
                        "alice" to Participant("alice", "Alice"),
                        "bob" to Participant("bob", "Bob"),
                    ),
                    null,
                    true,
                )
            val session = CanvasFileTransferSession(state, { context }, null, { 0L }, { _, _ -> }, {}, {}, {})
            val large = CanvasFileManifestResponse("large", "large.bin", "application/octet-stream", "0".repeat(64), 17 * 1024 * 1024)
            session.receiveOffer("alice", CanvasFileOfferResponse("files", "first", 0, large, true))
            assertFailsWith<IllegalArgumentException> {
                session.receiveOffer("bob", CanvasFileOfferResponse("files", "second", 0, large.copy(assetId = "another"), true))
            }
            assertFailsWith<IllegalArgumentException> {
                val smallest = large.copy(assetId = "small", byteCount = 1)
                session.receiveOffer("alice", CanvasFileOfferResponse("files", "third", 0, smallest, true))
            }
            assertEquals(1, session.incoming.size)
            assertEquals(17 * 1024 * 1024, session.incoming.values.sumOf { it.manifest.byteCount })
            assertEquals(0, session.incoming.getValue("large").receivedBytes)
        }

    @Test
    fun `outgoing nonces remain scoped to admitted identities and requests cannot skip pages`() {
        val sources = CanvasOutgoingFiles()
        val asset = CanvasFileNetwork.asset()
        val alice = CanvasOutgoingFiles.Entry("same-nonce", "alice-endpoint", "alice", asset, 0, false, 0)
        val bob = CanvasOutgoingFiles.Entry("same-nonce", "bob-endpoint", "bob", asset, 0, false, 0)
        sources.add(alice)
        sources.add(bob)
        assertEquals(alice, sources.find("alice-endpoint", "same-nonce", asset.id, 0))
        assertEquals(bob, sources.find("bob-endpoint", "same-nonce", asset.id, 0))
        assertNull(sources.find("mallory", "same-nonce", asset.id, 0))
        assertNotNull(alice.chunk(0, 1))
        assertFailsWith<IllegalArgumentException> { alice.chunk(FILE_CHUNK_BYTES * 2, 2) }
        assertNotNull(alice.chunk(FILE_CHUNK_BYTES, 3))
        sources.remove(alice)
        assertNotNull(sources.find("bob-endpoint", "same-nonce", asset.id, 0))
    }

    @Test
    fun `large manifests reject oversized and invalid metadata before buffer allocation`() {
        val max =
            CanvasFileManifestResponse("file", "file.bin", "application/octet-stream", "0".repeat(64), CanvasAssetLimits.MAX_FILE_BYTES)
        assertEquals(32 * 1024 * 1024, max.byteCount)
        assertFailsWith<IllegalArgumentException> { max.copy(byteCount = max.byteCount + 1) }
        assertFailsWith<IllegalArgumentException> { max.copy(sha256 = "not-a-digest") }
        assertFailsWith<IllegalArgumentException> { max.copy(name = "../outside.bin") }
    }
}
