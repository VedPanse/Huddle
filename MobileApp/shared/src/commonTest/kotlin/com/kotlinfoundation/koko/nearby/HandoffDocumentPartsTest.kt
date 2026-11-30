package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.repository.HANDOFF_CHUNK_BYTES
import com.kotlinfoundation.koko.data.repository.HandoffDocumentParts
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffDocumentPart
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffGrant
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffJoin
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffPrepare
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class HandoffDocumentPartsTest {
    @Test
    fun `staged checkpoints accept reordered identical duplicates and require the final digest`() {
        val bytes = ByteArray(HANDOFF_CHUNK_BYTES + 5) { (it % 127).toByte() }
        val hash = canvasSha256(bytes)
        val parts = HandoffDocumentParts(bytes.size, hash)
        val first = packet(bytes.copyOfRange(0, HANDOFF_CHUNK_BYTES), 0, bytes.size, hash)
        val last = packet(bytes.copyOfRange(HANDOFF_CHUNK_BYTES, bytes.size), 1, bytes.size, hash)
        assertNull(parts.accept(last))
        assertNull(parts.accept(last))
        assertContentEquals(bytes, parts.accept(first))
        val corrupt = HandoffDocumentParts(bytes.size, "0".repeat(64))
        corrupt.accept(first.copy(snapshotHash = "0".repeat(64)))
        assertFailsWith<IllegalArgumentException> { corrupt.accept(last.copy(snapshotHash = "0".repeat(64))) }
    }

    @Test
    fun `checkpoint sizes headers and conflicting duplicates are bounded before replacement`() {
        val bytes = byteArrayOf(1, 2, 3)
        val hash = canvasSha256(bytes)
        assertFailsWith<IllegalArgumentException> { HandoffDocumentParts(0, hash) }
        assertFailsWith<IllegalArgumentException> { HandoffDocumentParts(CanvasLimits.MAX_CHECKPOINT_BYTES + 1, hash) }
        val parts = HandoffDocumentParts(HANDOFF_CHUNK_BYTES + 1, hash)
        val page = packet(ByteArray(HANDOFF_CHUNK_BYTES), 0, HANDOFF_CHUNK_BYTES + 1, hash)
        assertNull(parts.accept(page))
        assertFailsWith<IllegalArgumentException> { parts.accept(page.copy(data = Base64.encode(ByteArray(HANDOFF_CHUNK_BYTES) { 1 }))) }
        assertFailsWith<IllegalArgumentException> { parts.accept(page.copy(index = 2)) }
        assertFailsWith<IllegalArgumentException> { parts.accept(page.copy(total = 4)) }
        assertFailsWith<IllegalArgumentException> { parts.accept(page.copy(data = "A".repeat(HANDOFF_CHUNK_BYTES * 2))) }
    }

    @Test
    fun `proofs credentials and document bytes are absent from diagnostic strings`() {
        val secret = "a".repeat(32)
        val messages =
            listOf(
                HostHandoffJoin("proposal", "activity", secret),
                HostHandoffGrant("proposal", "activity", secret),
                HostHandoffPrepare("proposal", "activity", "new-activity", "target", "b".repeat(64), emptyList(), proof = secret),
                packet(secret.encodeToByteArray(), 0, secret.length, "b".repeat(64)),
            )
        messages.forEach { assertFalse(it.toString().contains(secret)) }
    }

    private fun packet(
        bytes: ByteArray,
        index: Int,
        total: Int,
        hash: String,
    ) = HostHandoffDocumentPart("proposal", "activity", index, total, hash, Base64.encode(bytes))
}
