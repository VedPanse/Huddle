package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasTransform
import com.kotlinfoundation.koko.domain.model.canvas.CanvasVersion
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidgetAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasHostTest {
    @Test
    fun `admission supplies authorship and retrying an accepted ID cannot repeat or replace it`() {
        val host = CanvasHost("host", participants = setOf("host", "guest"))
        val add = operation("one", CanvasCommand.Add(element("note", "forged")))
        assertFailsWith<IllegalArgumentException> { host.apply(add, "stranger", 0) }
        val accepted = host.apply(add, "guest", 0)
        assertEquals("guest", accepted.elements.single().authorId)
        assertEquals(1L, accepted.elements.single().version)
        assertEquals(accepted, host.apply(add.copy(command = CanvasCommand.Clear), "guest", 1))
        assertEquals(1L, host.document.revision)
    }

    @Test
    fun `leases expire at five seconds and stale edits preserve the last accepted object`() {
        val host = CanvasHost("host", participants = setOf("host", "guest"))
        host.apply(operation("add", CanvasCommand.Add(element("note"))), "host", 0)
        val original = host.document.elements.single()
        val edit =
            operation(
                "edit",
                CanvasCommand.Update(original.id, original.version, original.copy(content = CanvasContent.Note("Guest edit"))),
            )
        assertFailsWith<IllegalArgumentException> { host.apply(edit, "guest", 4_999) }
        host.apply(edit, "guest", 5_000)
        assertEquals("Guest edit", noteText(host))
        assertFailsWith<IllegalArgumentException> { host.apply(edit.copy(id = "stale"), "guest", 5_001) }
        assertEquals(2L, host.document.revision)
        assertEquals("guest", host.leases(5_001).single().actorId)
        host.updateParticipants(setOf("host"))
        assertTrue(host.leases(5_001).isEmpty())
    }

    @Test
    fun `a group transform is atomic and one conditional undo restores the whole group`() {
        val host = CanvasHost("host")
        host.apply(operation("add-a", CanvasCommand.Add(element("a"))), "host", 0)
        host.apply(operation("add-b", CanvasCommand.Add(element("b").copy(bounds = CanvasBounds(100.0, 0.0, 80.0, 60.0)))), "host", 0)
        val before = host.document
        val transform = CanvasTransform(translationX = 25.0, translationY = -10.0, scale = 2.0)
        assertFailsWith<IllegalArgumentException> {
            host.apply(
                operation("invalid-group", CanvasCommand.Transform(listOf(CanvasVersion("a", 1), CanvasVersion("b", 9)), transform)),
                "host",
                0,
            )
        }
        assertEquals(before, host.document)
        host.apply(
            operation("move-group", CanvasCommand.Transform(listOf(CanvasVersion("a", 1), CanvasVersion("b", 1)), transform)),
            "host",
            0,
        )
        assertEquals(
            160.0,
            host.document.elements
                .first { it.id == "a" }
                .bounds.width,
        )
        assertTrue(host.canUndo("host"))
        host.apply(operation("undo", CanvasCommand.Undo), "host", 0)
        assertEquals(before.elements.associate { it.id to it.bounds }, host.document.elements.associate { it.id to it.bounds })
        assertTrue(host.canRedo("host"))
        host.apply(operation("redo", CanvasCommand.Redo), "host", 0)
        assertEquals(
            160.0,
            host.document.elements
                .first { it.id == "a" }
                .bounds.width,
        )
        assertEquals(
            4L,
            host.document.elements
                .first { it.id == "a" }
                .version,
        )
    }

    @Test
    fun `consecutive edits of one object support repeated undo and redo cycles`() {
        val host = CanvasHost("host")
        host.apply(operation("add", CanvasCommand.Add(element("note"))), "host", 0)
        editNote(host, "first-edit", "First")
        editNote(host, "second-edit", "Second")

        repeat(2) { cycle ->
            host.apply(operation("undo-second-$cycle", CanvasCommand.Undo), "host", 0)
            assertEquals("First", noteText(host))
            assertTrue(host.canUndo("host"))
            host.apply(operation("undo-first-$cycle", CanvasCommand.Undo), "host", 0)
            assertEquals("Hello", noteText(host))
            assertTrue(host.canUndo("host"))
            host.apply(operation("undo-add-$cycle", CanvasCommand.Undo), "host", 0)
            assertTrue(host.document.elements.isEmpty())
            assertFalse(host.canUndo("host"))

            host.apply(operation("redo-add-$cycle", CanvasCommand.Redo), "host", 0)
            assertEquals("Hello", noteText(host))
            assertTrue(host.canRedo("host"))
            host.apply(operation("redo-first-$cycle", CanvasCommand.Redo), "host", 0)
            assertEquals("First", noteText(host))
            assertTrue(host.canRedo("host"))
            host.apply(operation("redo-second-$cycle", CanvasCommand.Redo), "host", 0)
            assertEquals("Second", noteText(host))
            assertFalse(host.canRedo("host"))
        }
    }

    @Test
    fun `independent object actions do not interrupt an earlier objects undo and redo chain`() {
        val host = CanvasHost("host")
        host.apply(operation("add-note", CanvasCommand.Add(element("note"))), "host", 0)
        host.apply(operation("add-other", CanvasCommand.Add(element("other"))), "host", 0)
        editNote(host, "edit-note", "Edited")

        host.apply(operation("undo-edit", CanvasCommand.Undo), "host", 0)
        assertEquals("Hello", noteText(host))
        host.apply(operation("undo-other", CanvasCommand.Undo), "host", 0)
        assertEquals(listOf("note"), host.document.elements.map { it.id })
        assertTrue(host.canUndo("host"))
        host.apply(operation("undo-note", CanvasCommand.Undo), "host", 0)
        assertTrue(host.document.elements.isEmpty())

        host.apply(operation("redo-note", CanvasCommand.Redo), "host", 0)
        assertEquals("Hello", noteText(host))
        host.apply(operation("redo-other", CanvasCommand.Redo), "host", 0)
        assertEquals(listOf("note", "other"), host.document.elements.map { it.id })
        assertTrue(host.canRedo("host"))
        host.apply(operation("redo-edit", CanvasCommand.Redo), "host", 0)
        assertEquals("Edited", noteText(host))
        assertEquals("Hello", noteText(host, "other"))
    }

    @Test
    fun `undoing a later local edit does not revive history across another persons edit`() {
        val host = CanvasHost("host", participants = setOf("host", "guest"))
        host.apply(operation("add", CanvasCommand.Add(element("note"))), "host", 0)
        editNote(host, "first-edit", "First")
        // Even identical text is another person's accepted revision, not a local history link.
        editNote(host, "guest-edit", "First", actorId = "guest", nowMillis = 5_000)
        editNote(host, "later-edit", "Later local edit", nowMillis = 10_000)

        host.apply(operation("undo-later", CanvasCommand.Undo), "host", 10_000)
        assertEquals("First", noteText(host))
        assertFalse(host.canUndo("host"))
        val restored = host.document
        assertFailsWith<IllegalArgumentException> { host.apply(operation("unsafe-undo", CanvasCommand.Undo), "host", 10_000) }
        assertEquals(restored, host.document)
        assertTrue(host.canRedo("host"))
        host.apply(operation("redo-later", CanvasCommand.Redo), "host", 10_000)
        assertEquals("Later local edit", noteText(host))
        host.apply(operation("undo-later-again", CanvasCommand.Undo), "host", 10_000)
        assertEquals("First", noteText(host))
        assertFalse(host.canUndo("host"))
    }

    @Test
    fun `another persons edit after undo keeps redo unsafe`() {
        val host = CanvasHost("host", participants = setOf("host", "guest"))
        host.apply(operation("add", CanvasCommand.Add(element("note"))), "host", 0)
        editNote(host, "edit", "Local edit")
        host.apply(operation("undo", CanvasCommand.Undo), "host", 0)
        assertTrue(host.canRedo("host"))
        editNote(host, "guest-edit", "Guest contribution", actorId = "guest", nowMillis = 5_000)

        assertFalse(host.canRedo("host"))
        val accepted = host.document
        assertFailsWith<IllegalArgumentException> { host.apply(operation("unsafe-redo", CanvasCommand.Redo), "host", 10_000) }
        assertEquals(accepted, host.document)
        assertEquals("Guest contribution", noteText(host))
    }

    @Test
    fun `undo cannot overwrite someone else's later contribution`() {
        val host = CanvasHost("host", participants = setOf("host", "guest"))
        host.apply(operation("add", CanvasCommand.Add(element("a"))), "host", 0)
        val original = host.document.elements.single()
        host.apply(
            operation("guest-edit", CanvasCommand.Update("a", 1, original.copy(content = CanvasContent.Note("Keep this")))),
            "guest",
            5_000,
        )
        assertFalse(host.canUndo("host"))
        assertFailsWith<IllegalArgumentException> { host.apply(operation("unsafe-undo", CanvasCommand.Undo), "host", 10_000) }
        assertEquals("Keep this", noteText(host, "a"))
    }

    @Test
    fun `clear requires the host and invalidates delayed operations and undo history`() {
        val host = CanvasHost("host", participants = setOf("host", "guest"))
        host.apply(operation("add", CanvasCommand.Add(element("a"))), "host", 0)
        assertFailsWith<IllegalArgumentException> { host.apply(operation("guest-clear", CanvasCommand.Clear), "guest", 0) }
        val clear = operation("clear", CanvasCommand.Clear)
        host.apply(clear, "host", 0)
        assertTrue(host.document.elements.isEmpty())
        assertEquals(1L, host.document.generation)
        assertFalse(host.canUndo("host"))
        assertEquals(host.document, host.apply(clear, "host", 1))
        assertFailsWith<IllegalArgumentException> { host.apply(operation("late", CanvasCommand.Add(element("late"))), "host", 1) }
    }

    @Test
    fun `widget buttons derive votes and time from their actor and host clock`() {
        val host = CanvasHost("host", participants = setOf("host", "guest"), rollDie = { 6 })
        host.apply(
            operation(
                "add-vote",
                CanvasCommand.Add(element("vote").copy(content = CanvasContent.Widget(CanvasWidget.Vote("Pick one", listOf("A", "B"))))),
            ),
            "host",
            0,
        )
        host.apply(operation("vote", CanvasCommand.WidgetAction("vote", 1, CanvasWidgetAction.Vote(1))), "guest", 50)
        val voteContent =
            host.document.elements
                .single()
                .content as CanvasContent.Widget
        val vote = voteContent.widget as CanvasWidget.Vote
        assertEquals(mapOf("guest" to 1), vote.votes)
        assertForgedVoteRejected(host, vote)
        host.apply(
            operation("add-timer", CanvasCommand.Add(element("timer").copy(content = CanvasContent.Widget(CanvasWidget.Timer(30))))),
            "host",
            5_000,
        )
        host.apply(operation("start-timer", CanvasCommand.WidgetAction("timer", 1, CanvasWidgetAction.StartTimer)), "guest", 7_000)
        val timerElement = host.document.elements.first { it.id == "timer" }
        val timerContent = timerElement.content as CanvasContent.Widget
        val timer = timerContent.widget as CanvasWidget.Timer
        assertEquals(7_000L, timer.startedAtMillis)
        host.apply(
            operation("add-die", CanvasCommand.Add(element("die").copy(content = CanvasContent.Widget(CanvasWidget.Dice())))),
            "host",
            7_000,
        )
        host.apply(operation("roll", CanvasCommand.WidgetAction("die", 1, CanvasWidgetAction.RollDice)), "guest", 7_000)
        val dieElement = host.document.elements.first { it.id == "die" }
        val dieContent = dieElement.content as CanvasContent.Widget
        val die = dieContent.widget as CanvasWidget.Dice
        assertEquals(6, die.value)
    }

    @Test
    fun `checkpoint budget rejection cannot advance content revisions or reserve the operation ID`() {
        val host = CanvasHost("host", validateDocument = { require(it.elements.size <= 1) { "Checkpoint full" } })
        host.apply(operation("one", CanvasCommand.Add(element("a"))), "host", 0)
        val before = host.document
        val rejected = operation("two", CanvasCommand.Add(element("b")))
        assertFailsWith<IllegalArgumentException> { host.apply(rejected, "host", 0) }
        assertEquals(before, host.document)
        host.apply(operation("remove", CanvasCommand.Delete("a", 1)), "host", 0)
        host.apply(rejected, "host", 0)
        assertEquals(
            "b",
            host.document.elements
                .single()
                .id,
        )
    }

    private fun assertForgedVoteRejected(
        host: CanvasHost,
        vote: CanvasWidget.Vote,
    ) {
        val existing = host.document.elements.single()
        assertFailsWith<IllegalArgumentException> {
            host.apply(
                operation(
                    "forge-vote",
                    CanvasCommand.Update(
                        "vote",
                        existing.version,
                        existing.copy(
                            content =
                                CanvasContent.Widget(
                                    vote.copy(
                                        votes =
                                            mapOf("host" to 0),
                                    ),
                                ),
                        ),
                    ),
                ),
                "host",
                5_000,
            )
        }
    }

    private fun operation(
        id: String,
        command: CanvasCommand,
    ) = CanvasOperation(id, 0, command)

    private fun editNote(
        host: CanvasHost,
        operationId: String,
        text: String,
        actorId: String = "host",
        nowMillis: Long = 0,
    ) {
        val original = host.document.elements.single { it.id == "note" }
        host.apply(
            operation(operationId, CanvasCommand.Update(original.id, original.version, original.copy(content = CanvasContent.Note(text)))),
            actorId,
            nowMillis,
        )
    }

    private fun noteText(
        host: CanvasHost,
        id: String = "note",
    ): String {
        val element = host.document.elements.single { it.id == id }
        val note = element.content as CanvasContent.Note
        return note.text
    }

    private fun element(
        id: String,
        authorId: String = "host",
    ) = CanvasElement(id, authorId, CanvasBounds(0.0, 0.0, 80.0, 60.0), CanvasContent.Note("Hello"))
}
