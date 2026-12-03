package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasHostForkTest {
    @Test
    fun `a staged edit does not mutate accepted content versions leases or history`() {
        val host = CanvasHost("host", participants = setOf("guest"))
        val accepted = host.document
        val staged = host.fork()
        staged.apply(CanvasOperation("add", 0, CanvasCommand.Add(forkNote())), "guest", 0)
        assertEquals(accepted, host.document)
        assertFalse(host.canUndo("guest"))
        assertTrue(host.leases(0).isEmpty())
        assertTrue(staged.canUndo("guest"))
        assertEquals(
            "guest",
            staged.document.elements
                .single()
                .authorId,
        )
        assertEquals("guest", staged.leases(0).single().actorId)
    }

    @Test
    fun `a staged undo chain remains independent from its accepted source`() {
        val host = CanvasHost("host")
        host.apply(CanvasOperation("add", 0, CanvasCommand.Add(forkNote())), "host", 0)
        val first = host.document.elements.single()
        host.apply(
            CanvasOperation("update", 0, CanvasCommand.Update(first.id, first.version, first.copy(content = CanvasContent.Note("After")))),
            "host",
            0,
        )
        val accepted = host.document
        val staged = host.fork()
        staged.apply(CanvasOperation("undo", 0, CanvasCommand.Undo), "host", 0)
        staged.apply(CanvasOperation("undo-add", 0, CanvasCommand.Undo), "host", 0)
        assertTrue(staged.document.elements.isEmpty())
        assertEquals(accepted, host.document)
        assertTrue(host.canUndo("host"))
        assertFalse(host.canRedo("host"))
        assertTrue(staged.canRedo("host"))
    }

    @Test
    fun `staging retains deleted identifiers and duplicate operation suppression`() {
        val host = CanvasHost("host")
        val addition = CanvasOperation("add", 0, CanvasCommand.Add(forkNote()))
        host.apply(addition, "host", 0)
        host.apply(CanvasOperation("delete", 0, CanvasCommand.Delete("note", 1)), "host", 0)
        val staged = host.fork()
        assertEquals(host.document, staged.apply(addition, "host", 0))
        assertFailsWith<IllegalArgumentException> {
            staged.apply(CanvasOperation("reuse-deleted-id", 0, CanvasCommand.Add(forkNote())), "host", 0)
        }
        assertEquals(host.document, staged.document)
    }

    @Test
    fun `foreign reservations and conditional undo boundaries survive staging`() {
        val host = CanvasHost("host", participants = setOf("guest"))
        host.apply(CanvasOperation("add", 0, CanvasCommand.Add(forkNote())), "guest", 0)
        val staged = host.fork()
        assertFailsWith<IllegalArgumentException> {
            staged.apply(CanvasOperation("foreign-delete", 0, CanvasCommand.Delete("note", 1)), "host", 1)
        }
        staged.apply(CanvasOperation("delete-after-expiry", 0, CanvasCommand.Delete("note", 1)), "host", 5_001)
        assertEquals(1, host.document.elements.size)
        assertTrue(staged.document.elements.isEmpty())
        assertFalse(staged.canUndo("guest"))
    }
}

private fun forkNote(): CanvasElement =
    CanvasElement("note", "ignored-author", CanvasBounds(0.0, 0.0, 100.0, 100.0), CanvasContent.Note("Before"))
