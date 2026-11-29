package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.util.canvas.CanvasAssetManifestResponse
import com.kotlinfoundation.koko.util.canvas.CanvasAssetTransfers
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class CanvasAssetTransferTest {
    @Test
    fun `portable digests match published SHA256 vectors`() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", canvasSha256(byteArrayOf()))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", canvasSha256("abc".encodeToByteArray()))
    }

    @Test
    fun `out of order and duplicate chunks produce only a verified complete asset`() {
        val original = asset("file", ByteArray(40_000) { (it % 251).toByte() })
        val transfers = CanvasAssetTransfers()
        val chunks = CanvasAssetTransfers.chunks(original)
        transfers.begin("peer", CanvasAssetManifestResponse.from(original))
        assertNull(transfers.accept("peer", chunks.last()))
        assertNull(transfers.accept("peer", chunks.last()))
        assertNull(transfers.accept("peer", chunks.first()))
        val received = transfers.accept("peer", chunks[1])!!
        assertEquals(original.id, received.id)
        assertContentEquals(original.bytes.toByteArray(), received.bytes.toByteArray())
        assertFailsWith<IllegalArgumentException> { transfers.accept("peer", chunks[0]) }
    }

    @Test
    fun `digest mismatch conflicting duplicates expiry and quotas reject incomplete content`() {
        var now = 0L
        val transfers = CanvasAssetTransfers { now }
        val original = asset("file", ByteArray(40_000) { it.toByte() })
        val chunks = CanvasAssetTransfers.chunks(original)
        transfers.begin("peer", CanvasAssetManifestResponse.from(original))
        transfers.accept("peer", chunks[0])
        assertFailsWith<IllegalStateException> {
            transfers.accept(
                "peer",
                chunks[0].copy(
                    bytes =
                        chunks[0].bytes.toMutableList().apply {
                            this[0] =
                                42
                        },
                ),
            )
        }
        transfers.begin("peer", CanvasAssetManifestResponse.from(original).copy(sha256 = "0".repeat(64)))
        transfers.accept("peer", chunks[0])
        transfers.accept("peer", chunks[1])
        assertFailsWith<IllegalArgumentException> { transfers.accept("peer", chunks[2]) }
        transfers.begin("peer", CanvasAssetManifestResponse.from(original))
        now = 30_000
        assertFailsWith<IllegalArgumentException> { transfers.accept("peer", chunks[0]) }
        transfers.begin("peer", CanvasAssetManifestResponse.from(original))
        transfers.begin("peer", CanvasAssetManifestResponse.from(original).copy(id = "second"))
        assertFailsWith<IllegalArgumentException> { transfers.begin("peer", CanvasAssetManifestResponse.from(original).copy(id = "third")) }
        transfers.forget("peer")
        transfers.begin("peer", CanvasAssetManifestResponse.from(original).copy(id = "third"))
        transfers.clear()
    }

    private fun asset(
        id: String,
        bytes: ByteArray,
    ) = CanvasAsset(id, "attachment.bin", "application/octet-stream", 0, 0, canvasSha256(bytes), bytes.toList(), CanvasAssetKind.FILE)
}
