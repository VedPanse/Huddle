package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasHuddleLineageCodec
import com.kotlinfoundation.koko.domain.model.CanvasHuddleAncestor
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineage
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineageLimits
import com.kotlinfoundation.koko.domain.model.drawing.DrawingLimits
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CanvasHuddleLineageTest {
    @Test
    fun `codec round trip preserves all checkpoint identities and nearest-parent order`() {
        val base = mergeTestBase()
        val next = base.copy(id = "next", generation = 1, revision = 12)
        val ancestors = listOf(lineageAncestor(next), lineageAncestor(base))
        assertEquals(ancestors, CanvasHuddleLineageCodec.decode(CanvasHuddleLineageCodec.encode(ancestors)))
        val lineage = CanvasHuddleLineage("current", "owner", "host", ancestors, 1)
        assertEquals(listOf("current", "next", "shared"), lineage.sourceDocumentIds)
        assertEquals(ancestors.last(), lineage.ancestor("shared"))
        lineage.requireCompatible(next.copy(id = "current"))
    }

    @Test
    fun `maximum ancestry with maximum length IDs fits bounded wire body without truncation`() {
        val ancestors =
            List(CanvasHuddleLineageLimits.MAX_ANCESTORS) { index ->
                CanvasHuddleAncestor("$index".padEnd(DrawingLimits.MAX_ID_LENGTH, 'x'), 0, 100L - index, "a".repeat(64))
            }
        val encoded = CanvasHuddleLineageCodec.encode(ancestors)
        assertTrue(encoded.encodeToByteArray().size <= CanvasHuddleLineageLimits.MAX_ENCODED_BYTES)
        assertEquals(ancestors, CanvasHuddleLineageCodec.decode(encoded))
        CanvasHuddleLineage("current", "owner", "host", ancestors, 0)
        val tooMany = ancestors + CanvasHuddleAncestor("overflow", 0, 0, "b".repeat(64))
        assertFailsWith<IllegalArgumentException> { CanvasHuddleLineageCodec.encode(tooMany) }
        assertFailsWith<IllegalArgumentException> { CanvasHuddleLineage("current", "owner", "host", tooMany, 0) }
    }

    @Test
    fun `self ancestry duplicates and backwards source counters are rejected`() {
        val ancestor = lineageAncestor(mergeTestBase())
        assertFailsWith<IllegalArgumentException> { CanvasHuddleLineage(ancestor.documentId, "owner", "host", listOf(ancestor), 0) }
        assertFailsWith<IllegalArgumentException> { CanvasHuddleLineage("current", "owner", "host", listOf(ancestor, ancestor), 0) }
        val olderWithNewerRevision = ancestor.copy(documentId = "older", revision = ancestor.revision + 1)
        assertFailsWith<IllegalArgumentException> {
            CanvasHuddleLineage("current", "owner", "host", listOf(ancestor, olderWithNewerRevision), 0)
        }
        val olderWithNewerClear = ancestor.copy(documentId = "older", generation = 1)
        assertFailsWith<IllegalArgumentException> {
            CanvasHuddleLineage("current", "owner", "host", listOf(ancestor, olderWithNewerClear), 0)
        }
    }

    @Test
    fun `current document identity and counters must retain its nearest accepted source`() {
        val source = mergeTestBase().copy(generation = 2, revision = 12)
        val lineage = CanvasHuddleLineage("current", "owner", "host", listOf(lineageAncestor(source)), 0)
        assertFailsWith<IllegalArgumentException> { lineage.requireCompatible(source) }
        assertFailsWith<IllegalArgumentException> { lineage.requireCompatible(source.copy(id = "current", revision = 11)) }
        assertFailsWith<IllegalArgumentException> { lineage.requireCompatible(source.copy(id = "current", generation = 1)) }
    }

    @Test
    fun `invalid digests counters schema fields and oversized bodies fail closed`() {
        val ancestor = lineageAncestor(mergeTestBase())
        assertFailsWith<IllegalArgumentException> { ancestor.copy(checkpointSha256 = "A".repeat(64)) }
        assertFailsWith<IllegalArgumentException> { ancestor.copy(generation = -1) }
        assertFailsWith<IllegalArgumentException> { ancestor.copy(generation = ancestor.revision + 1) }
        val encoded = CanvasHuddleLineageCodec.encode(listOf(ancestor))
        assertFailsWith<IllegalArgumentException> {
            CanvasHuddleLineageCodec.decode(encoded.replace("\"schema_version\":1", "\"schema_version\":2"))
        }
        assertFailsWith<IllegalArgumentException> { CanvasHuddleLineageCodec.decode(encoded.dropLast(1) + ",\"unexpected\":true}") }
        assertFailsWith<IllegalArgumentException> {
            CanvasHuddleLineageCodec.decode(" ".repeat(CanvasHuddleLineageLimits.MAX_ENCODED_BYTES + 1))
        }
    }
}
