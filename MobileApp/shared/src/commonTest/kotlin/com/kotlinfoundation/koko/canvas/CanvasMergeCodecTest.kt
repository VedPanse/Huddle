package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChange
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class CanvasMergeCodecTest {
    @Test
    fun `all merge changes preserve review preconditions and original payloads through the wire codec`() {
        val changes =
            listOf(
                CanvasMergeChange.Add(mergeTestElement("new", "Added")),
                CanvasMergeChange.Update(7, mergeTestElement("changed", "Updated")),
                CanvasMergeChange.Delete("deleted", 9),
                CanvasMergeChange.Restore(3, mergeTestElement("restored", "Restored")),
            )
        val operation = CanvasOperation("merge", 2, CanvasCommand.Merge("shared", 2, 12, changes))
        val encoded = CanvasDocumentCodec.encodeOperation(operation)
        assertEquals(operation, CanvasDocumentCodec.decodeOperation(encoded))
        listOf("document_id", "generation", "revision", "changes").forEach { field ->
            assertTrue(encoded.contains("\"$field\""))
        }
    }

    @Test
    fun `unknown change kinds missing versions and duplicate targets cannot decode into a partial merge`() {
        val operation =
            CanvasOperation(
                "merge",
                0,
                CanvasCommand.Merge("shared", 0, 10, listOf(CanvasMergeChange.Delete("target", 3))),
            )
        val encoded = CanvasDocumentCodec.encodeOperation(operation)
        assertFails { CanvasDocumentCodec.decodeOperation(encoded.replace("\"kind\":\"delete\"", "\"kind\":\"future\"")) }
        assertFails { CanvasDocumentCodec.decodeOperation(encoded.replace("\"version\":3", "\"version\":null")) }
        assertFails { CanvasDocumentCodec.decodeOperation(encoded.replace("\"version\":3", "\"version\":-1")) }
        val target = """{"kind":"delete","element_id":"target","version":3}"""
        assertTrue(encoded.contains(target))
        assertFails { CanvasDocumentCodec.decodeOperation(encoded.replace(target, "$target,$target")) }
    }

    @Test
    fun `empty or mismatched merge checkpoints cannot become valid operations`() {
        assertFails { CanvasCommand.Merge("shared", 0, 0, emptyList()) }
        assertFails { CanvasCommand.Merge("shared", 2, 1, listOf(CanvasMergeChange.Delete("target", 0))) }
        assertFails {
            CanvasCommand.Merge(
                "shared",
                0,
                0,
                listOf(CanvasMergeChange.Add(mergeTestElement("target", "Added")), CanvasMergeChange.Delete("target", 0)),
            )
        }
    }
}
