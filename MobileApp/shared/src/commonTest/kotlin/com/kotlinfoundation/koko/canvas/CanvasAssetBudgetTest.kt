package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.canvas.CanvasMergePlanner
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChange
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChoice
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeDocumentConflictKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasAssetBudgetTest {
    @Test
    fun `photos and files share the durable reference budget`() {
        val elements =
            List(CanvasLimits.MAX_ASSETS) { index ->
                assetElement(index).let { element ->
                    if (index % 2 == 0) {
                        element
                    } else {
                        element.copy(content = CanvasContent.FileCard("asset-$index", "File-$index.txt", "text/plain", 1))
                    }
                }
            }
        val document = CanvasDocument(elements = elements)
        assertEquals(CanvasLimits.MAX_ASSETS, document.assetIds.size)
        assertFailsWith<IllegalArgumentException> {
            document.copy(elements = elements + assetElement(CanvasLimits.MAX_ASSETS))
        }
    }

    @Test
    fun `reusing bytes does not consume another asset slot`() {
        val elements =
            List(CanvasLimits.MAX_ELEMENTS) { index ->
                assetElement(index).copy(content = CanvasContent.Photo("reused-asset"))
            }
        val document = CanvasDocument(elements = elements)
        assertEquals(CanvasLimits.MAX_ELEMENTS, document.elements.size)
        assertEquals(setOf("reused-asset"), document.assetIds)
    }

    @Test
    fun `a restored authority rejects overflow before changing content history or operation identity`() {
        val initial = fullDocument()
        val host = CanvasHost("host", initial)
        val addition = CanvasOperation("retry-after-space", 0, CanvasCommand.Add(assetElement(CanvasLimits.MAX_ASSETS)))

        assertFailsWith<IllegalArgumentException> { host.apply(addition, "host", 0) }
        assertEquals(initial, host.document)
        assertFalse(host.canUndo("host"))
        assertFalse(host.canRedo("host"))

        val removed = initial.elements.first()
        host.apply(CanvasOperation("make-space", 0, CanvasCommand.Delete(removed.id, removed.version)), "host", 0)
        val accepted = host.apply(addition, "host", 0)
        assertEquals(initial.revision + 2, accepted.revision)
        assertEquals(CanvasLimits.MAX_ASSETS, accepted.assetIds.size)
        val added = accepted.elements.last()
        assertEquals("host", added.authorId)
        assertEquals(1L, added.version)
        assertTrue(host.canUndo("host"))
    }

    @Test
    fun `an over-budget merge rejects all changes atomically`() {
        val initial = fullDocument()
        val host = CanvasHost("host", initial)
        val previous = initial.elements.first()
        val changes =
            listOf(
                CanvasMergeChange.Update(previous.version, previous.copy(bounds = previous.bounds.copy(x = 50.0))),
                CanvasMergeChange.Add(assetElement(CanvasLimits.MAX_ASSETS)),
            )
        val merge = CanvasCommand.Merge(initial.id, initial.generation, initial.revision, changes)
        assertFailsWith<IllegalArgumentException> { host.apply(CanvasOperation("overflow-merge", 0, merge), "host", 0) }
        assertEquals(initial, host.document)
        assertFalse(host.canUndo("host"))
        assertTrue(host.leases(0).isEmpty())
    }

    @Test
    fun `combined valid branches report an explicit asset conflict that can be excluded`() {
        val base = CanvasDocument(id = "shared", revision = 10, elements = List(CanvasLimits.MAX_ASSETS - 1, ::assetElement))
        val localAddition = assetElement(CanvasLimits.MAX_ASSETS - 1)
        val local = mergeTestFork(base, base.elements + localAddition)
        val remote = mergeTestRemote(base, base.elements + assetElement(CanvasLimits.MAX_ASSETS))
        val plan = CanvasMergePlanner.plan(base, local, remote)

        val overflow = CanvasMergePlanner.resolve(plan)
        assertFalse(overflow.canApply)
        assertEquals(CanvasMergeDocumentConflictKind.RESOURCE_LIMIT, overflow.documentConflict?.kind)
        assertTrue(overflow.changes.isEmpty())
        assertEquals(null, overflow.preview)

        val keepShared = CanvasMergePlanner.resolve(plan, mapOf(localAddition.id to CanvasMergeChoice.KEEP_REMOTE))
        assertTrue(keepShared.canApply)
        assertFalse(keepShared.hasChanges)
        assertEquals(remote, keepShared.preview)
    }
}

private fun fullDocument(): CanvasDocument =
    CanvasDocument(id = "saved-board", revision = 10, elements = List(CanvasLimits.MAX_ASSETS, ::assetElement))

private fun assetElement(index: Int): CanvasElement =
    CanvasElement(
        id = "photo-$index",
        authorId = "original-author",
        bounds = CanvasBounds(0.0, 0.0, 100.0, 100.0),
        content = CanvasContent.Photo("asset-$index"),
        version = 3,
    )
