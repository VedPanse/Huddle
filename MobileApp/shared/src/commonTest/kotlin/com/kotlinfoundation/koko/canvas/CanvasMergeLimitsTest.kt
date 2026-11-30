package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.canvas.CanvasMergePlanner
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChange
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChoice
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeDocumentConflictKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CanvasMergeLimitsTest {
    @Test
    fun `lineage mismatches and regressed revisions are rejected before comparison`() {
        val element = mergeTestElement("note", "Before")
        val base = mergeTestBase(element).copy(generation = 2)
        val local = mergeTestFork(base)
        val invalid =
            listOf(
                local to base.copy(id = "wrong-source"),
                base to base,
                local.copy(revision = 9) to base,
                local to base.copy(revision = 9),
                local to base.copy(generation = 1),
                local to base.copy(elements = listOf(element.copy(content = CanvasContent.Note("Unversioned")))),
            )
        invalid.forEach { (fork, remote) ->
            assertFailsWith<IllegalArgumentException> { CanvasMergePlanner.plan(base, fork, remote) }
        }
        val plan = CanvasMergePlanner.plan(base, local, base)
        assertFailsWith<IllegalArgumentException> { CanvasMergePlanner.resolve(plan, mapOf("unknown" to CanvasMergeChoice.KEEP_REMOTE)) }
    }

    @Test
    fun `a clear on either side is a whole-document conflict and never restores old objects automatically`() {
        val base = mergeTestBase(mergeTestElement("before-clear", "Before"))
        val fork = mergeTestFork(base)
        val clearedFork = fork.copy(generation = 1, elements = emptyList())
        val clearedRemote = mergeTestRemote(base, emptyList()).copy(generation = 1)
        listOf(clearedFork to base, fork to clearedRemote, clearedFork to clearedRemote).forEach { (local, remote) ->
            val plan = CanvasMergePlanner.plan(base, local, remote)
            assertEquals(CanvasMergeDocumentConflictKind.GENERATION_CHANGED, plan.documentConflict?.kind)
            assertTrue(plan.automaticChanges.isEmpty() && plan.conflicts.isEmpty())
            val resolution = CanvasMergePlanner.resolve(plan)
            assertFalse(resolution.canApply)
            assertTrue(resolution.changes.isEmpty())
            assertEquals(null, resolution.preview)
        }
    }

    @Test
    fun `combined object limits are explicit and one automatic change can be excluded to fit`() {
        val base = mergeTestBase()
        val local = mergeTestFork(base, listOf(mergeTestElement("local-a", "A"), mergeTestElement("local-b", "B")))
        val remote = mergeTestRemote(base, List(CanvasLimits.MAX_ELEMENTS - 1) { mergeTestElement("remote-$it", "Shared") })
        val plan = CanvasMergePlanner.plan(base, local, remote)
        val tooLarge = CanvasMergePlanner.resolve(plan)
        assertFalse(tooLarge.canApply)
        assertEquals(CanvasMergeDocumentConflictKind.RESOURCE_LIMIT, tooLarge.documentConflict?.kind)
        val smaller = CanvasMergePlanner.resolve(plan, mapOf("local-b" to CanvasMergeChoice.KEEP_REMOTE))
        assertTrue(smaller.canApply)
        assertEquals(CanvasLimits.MAX_ELEMENTS, smaller.preview?.elements?.size)
        assertEquals("local-a", smaller.changes.single().elementId)
        assertEquals(
            remote.elements.map { it.id },
            smaller.preview
                ?.elements
                ?.dropLast(1)
                ?.map { it.id },
        )
    }

    @Test
    fun `the combined ink budget is bounded even when each input fits independently`() {
        val base = mergeTestBase()
        val points = List(2_000) { CanvasPoint(0.5, 0.5) }

        fun stroke(id: String) = mergeTestElement(id, "unused").copy(content = CanvasContent.Ink(points, 0xFFA9F4C5, 3.0))
        val local = mergeTestFork(base, listOf(stroke("local-a"), stroke("local-b")))
        val remote = mergeTestRemote(base, List(49) { stroke("remote-$it") })
        val plan = CanvasMergePlanner.plan(base, local, remote)
        assertEquals(CanvasMergeDocumentConflictKind.RESOURCE_LIMIT, CanvasMergePlanner.resolve(plan).documentConflict?.kind)
        val smaller = CanvasMergePlanner.resolve(plan, mapOf("local-b" to CanvasMergeChoice.KEEP_REMOTE))
        assertTrue(smaller.canApply)
        assertEquals(CanvasLimits.MAX_TOTAL_POINTS, smaller.preview?.elements?.sumOf { (it.content as CanvasContent.Ink).points.size })
    }

    @Test
    fun `snapshot absence cannot prove that a fresh local identifier is unused at the host`() {
        val base = CanvasDocument(id = "shared")
        val host = CanvasHost("host", base)
        val element = mergeTestElement("previously-used", "Earlier").copy(version = 0)
        host.apply(CanvasOperation("add-before-base-review", 0, CanvasCommand.Add(element)), "host", 0)
        host.apply(CanvasOperation("delete-before-merge", 0, CanvasCommand.Delete(element.id, 1)), "host", 0)
        val local = mergeTestFork(base, listOf(element.copy(content = CanvasContent.Note("Private"))))
        val result = CanvasMergePlanner.resolve(CanvasMergePlanner.plan(base, local, host.document))
        val addition = assertIs<CanvasMergeChange.Add>(result.changes.single())
        assertFailsWith<IllegalArgumentException> {
            host.apply(CanvasOperation("host-must-check-id", 0, CanvasCommand.Add(addition.element)), "host", 0)
        }
        assertTrue(host.document.elements.isEmpty())
    }
}
