package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.canvas.CanvasMergePlanner
import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCrop
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChange
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChoice
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeConflictKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoAdjustments
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoFilter
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CanvasMergePolicyTest {
    @Test
    fun `private vote timer dice and Connect Four actions cannot become ordinary merged edits`() {
        val states =
            listOf(
                CanvasWidget.Vote(
                    "Question",
                    listOf("Yes", "No"),
                ) to CanvasWidget.Vote("Question", listOf("Yes", "No"), mapOf("peer" to 0)),
                CanvasWidget.Timer() to CanvasWidget.Timer(startedAtMillis = 1),
                CanvasWidget.Dice(1) to CanvasWidget.Dice(6),
                CanvasConnectFour() to CanvasConnectFour().join("host"),
            )
        states.forEach { (before, after) ->
            val element = mergeTestElement("widget", "unused").copy(content = CanvasContent.Widget(before))
            val base = mergeTestBase(element)
            val local = mergeTestFork(base, listOf(element.copy(content = CanvasContent.Widget(after), version = 4)))
            val plan = CanvasMergePlanner.plan(base, local, base)
            assertEquals(CanvasMergeConflictKind.UNSUPPORTED_CONTENT, plan.conflicts.single().kind)
            assertFalse(plan.conflicts.single().canUseLocal)
            assertTrue(plan.automaticChanges.isEmpty())
            assertFailsWith<IllegalArgumentException> { CanvasMergePlanner.resolve(plan, mapOf("widget" to CanvasMergeChoice.USE_LOCAL)) }
            assertTrue(CanvasMergePlanner.resolve(plan, mapOf("widget" to CanvasMergeChoice.KEEP_REMOTE)).canApply)
        }
    }

    @Test
    fun `new activities and widgets carrying private runtime state remain explicit unsupported conflicts`() {
        val content =
            listOf(
                CanvasContent.Activity("private-game"),
                CanvasContent.Widget(CanvasWidget.Vote("Question", listOf("Yes", "No"), mapOf("private-player" to 1))),
                CanvasContent.Widget(CanvasWidget.Timer(startedAtMillis = 1)),
                CanvasContent.Widget(CanvasWidget.Dice(4)),
                CanvasContent.Widget(CanvasConnectFour().join("private-player")),
            )
        content.forEach { payload ->
            val base = mergeTestBase()
            val local = mergeTestFork(base, listOf(mergeTestElement("private-content", "unused").copy(content = payload)))
            val plan = CanvasMergePlanner.plan(base, local, base)
            assertEquals(CanvasMergeConflictKind.UNSUPPORTED_CONTENT, plan.conflicts.single().kind)
            assertFalse(plan.conflicts.single().canUseLocal)
            assertTrue(plan.automaticChanges.isEmpty())
        }
    }

    @Test
    fun `new empty widgets and ordinary stickers do not import private gameplay`() {
        val widgets =
            listOf(
                CanvasWidget.Vote("Question", listOf("Yes", "No")),
                CanvasWidget.Timer(),
                CanvasWidget.Dice(),
                CanvasConnectFour(),
                CanvasWidget.Sticker("⭐"),
            )
        widgets.forEach { widget ->
            val base = mergeTestBase()
            val local = mergeTestFork(base, listOf(mergeTestElement("new-widget", "unused").copy(content = CanvasContent.Widget(widget))))
            val result = CanvasMergePlanner.resolve(CanvasMergePlanner.plan(base, local, base))
            assertTrue(result.canApply)
            assertIs<CanvasMergeChange.Add>(result.changes.single())
        }
    }

    @Test
    fun `widget geometry can merge without replaying or overwriting a peer's runtime actions`() {
        val element =
            mergeTestElement(
                "vote",
                "unused",
            ).copy(content = CanvasContent.Widget(CanvasWidget.Vote("Question", listOf("Yes", "No"))))
        val base = mergeTestBase(element)
        val local = mergeTestFork(base, listOf(element.copy(bounds = element.bounds.copy(x = 30.0), version = 4)))
        val unchanged = CanvasMergePlanner.plan(base, local, base)
        assertIs<CanvasMergeChange.Update>(unchanged.automaticChanges.single())
        val voted = CanvasContent.Widget(CanvasWidget.Vote("Question", listOf("Yes", "No"), mapOf("peer" to 1)))
        val remote = mergeTestRemote(base, listOf(element.copy(content = voted, version = 4)))
        val conflicted = CanvasMergePlanner.plan(base, local, remote)
        assertEquals(CanvasMergeConflictKind.EDIT_EDIT, conflicted.conflicts.single().kind)
        assertFalse(conflicted.conflicts.single().canUseLocal)
        val result = CanvasMergePlanner.resolve(conflicted, mapOf("vote" to CanvasMergeChoice.KEEP_REMOTE))
        assertEquals(
            voted,
            result.preview
                ?.elements
                ?.single()
                ?.content,
        )
    }

    @Test
    fun `deleted game tables and widgets cannot be restored through ordinary object changes`() {
        val payloads = listOf(CanvasContent.Activity("game"), CanvasContent.Widget(CanvasWidget.Dice()))
        payloads.forEach { content ->
            val element = mergeTestElement("table", "unused").copy(content = content)
            val base = mergeTestBase(element)
            val local = mergeTestFork(base, listOf(element.copy(bounds = element.bounds.copy(x = 40.0), version = 4)))
            val remote = mergeTestRemote(base, emptyList())
            val plan = CanvasMergePlanner.plan(base, local, remote)
            assertEquals(CanvasMergeConflictKind.EDIT_DELETE, plan.conflicts.single().kind)
            assertFalse(plan.conflicts.single().canUseLocal)
        }
    }

    @Test
    fun `ordinary photo settings and crop remain mergeable without replacing their original asset`() {
        val photo = mergeTestElement("photo", "unused").copy(content = CanvasContent.Photo("original-asset"))
        val base = mergeTestBase(photo)
        val changed =
            CanvasContent.Photo(
                "original-asset",
                CanvasCrop(left = 0.1, right = 0.9),
                CanvasPhotoAdjustments(brightness = 0.2, filter = CanvasPhotoFilter.SEPIA),
            )
        val local = mergeTestFork(base, listOf(photo.copy(content = changed, rotationDegrees = 15.0, version = 4)))
        val result = CanvasMergePlanner.resolve(CanvasMergePlanner.plan(base, local, base))
        val update = assertIs<CanvasMergeChange.Update>(result.changes.single())
        assertTrue(result.canApply)
        assertEquals(changed, update.element.content)
        assertEquals(15.0, update.element.rotationDegrees)
        assertEquals(photo.authorId, update.element.authorId)
    }

    @Test
    fun `a content-kind replacement cannot bypass the host's ordinary edit policy`() {
        val element = mergeTestElement("object", "Note")
        val base = mergeTestBase(element)
        val local = mergeTestFork(base, listOf(element.copy(content = CanvasContent.Photo("asset"), version = 4)))
        val plan = CanvasMergePlanner.plan(base, local, base)
        assertEquals(CanvasMergeConflictKind.UNSUPPORTED_CONTENT, plan.conflicts.single().kind)
        assertFalse(plan.conflicts.single().canUseLocal)
    }
}
