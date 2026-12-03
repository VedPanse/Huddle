package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobAssembler
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineageLimits
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class CanvasLineageBlobTest {
    @Test
    fun `ancestry uses the real paged transport at its full declared budget`() {
        val bytes = ByteArray(CanvasHuddleLineageLimits.MAX_ENCODED_BYTES) { (it % 127).toByte() }
        val assembler = CanvasBlobAssembler { 0 }
        val completed =
            CanvasBlobAssembler
                .split("activity", "lineage", "", bytes)
                .mapNotNull { assembler.accept("host", it) }
                .single()
        assertEquals("lineage", completed.kind)
        assertContentEquals(bytes, completed.bytes)
    }

    @Test
    fun `oversized ancestry is rejected on send and before reserving receive slots`() {
        val bytes = ByteArray(CanvasHuddleLineageLimits.MAX_ENCODED_BYTES + 1)
        assertFailsWith<IllegalArgumentException> { CanvasBlobAssembler.split("activity", "lineage", "", bytes) }
        val assembler = CanvasBlobAssembler { 0 }
        val forged = CanvasBlobAssembler.split("activity", "document", "", bytes).first().copy(kind = "lineage")
        repeat(4) { index ->
            assertFailsWith<IllegalArgumentException> { assembler.accept("host", forged.copy(transferId = "oversized-$index")) }
        }
        val valid = CanvasBlobAssembler.split("activity", "lineage", "", byteArrayOf(1)).single()
        assertContentEquals(byteArrayOf(1), assertNotNull(assembler.accept("host", valid)).bytes)
    }
}
