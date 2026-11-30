package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.canvas.CanvasMergeAuthority
import com.kotlinfoundation.koko.domain.canvas.CanvasMergePolicy
import com.kotlinfoundation.koko.domain.canvas.MAX_TRACKED_CANVAS_IDS
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChange
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasMergeAuthorityTest {
    @Test
    fun `explicit restoration uses the host's original author and next tombstone version`() {
        val element = mergeTestElement("note", "Original", "original-author")
        val fixture = MergeHostFixture(mergeTestBase(element))
        fixture.accept(CanvasCommand.Delete(element.id, element.version), actor = "host")
        val restored = element.copy(content = CanvasContent.Note("Offline edit"), authorId = "forged-author", version = 100)
        fixture.merge(CanvasMergeChange.Restore(element.version, restored))
        val accepted =
            fixture.host.document.elements
                .single()
        assertEquals("original-author", accepted.authorId)
        assertEquals(5L, accepted.version)
        assertEquals(CanvasContent.Note("Offline edit"), accepted.content)
        fixture.accept(CanvasCommand.Undo)
        assertTrue(
            fixture.host.document.elements
                .isEmpty(),
        )
        fixture.accept(CanvasCommand.Redo)
        assertEquals(
            "original-author",
            fixture.host.document.elements
                .single()
                .authorId,
        )
        assertEquals(
            7L,
            fixture.host.document.elements
                .single()
                .version,
        )
    }

    @Test
    fun `unknown and reconstructed tombstones are rejected and a used ID cannot become an Add`() {
        val element = mergeTestElement("note", "Original")
        val fixture = MergeHostFixture(mergeTestBase(element))
        fixture.accept(CanvasCommand.Delete(element.id, element.version))
        val deleted = fixture.host.document
        assertFailsWith<IllegalArgumentException> { fixture.merge(CanvasMergeChange.Add(element)) }
        assertFailsWith<IllegalArgumentException> {
            fixture.merge(CanvasMergeChange.Restore(0, element.copy(id = "unknown")))
        }
        assertEquals(deleted, fixture.host.document)
        val transferred = CanvasHost("host", deleted, setOf("host", "peer"))
        val command = CanvasCommand.Merge(deleted.id, deleted.generation, deleted.revision, listOf(CanvasMergeChange.Restore(3, element)))
        assertFailsWith<IllegalArgumentException> { transferred.apply(CanvasOperation("after-authority-change", 0, command), "peer", 0) }
        assertEquals(deleted, transferred.document)
    }

    @Test
    fun `Clear invalidates deleted IDs even if the host still knows their original author`() {
        val element = mergeTestElement("note", "Original")
        val fixture = MergeHostFixture(mergeTestBase(element))
        fixture.accept(CanvasCommand.Delete(element.id, element.version))
        fixture.accept(CanvasCommand.Clear, actor = "host")
        val cleared = fixture.host.document
        assertFailsWith<IllegalArgumentException> { fixture.merge(CanvasMergeChange.Restore(element.version, element)) }
        assertEquals(cleared, fixture.host.document)
        assertEquals(1L, cleared.generation)
        assertFalse(fixture.host.canUndo("peer"))
        assertFalse(fixture.host.canUndo("host"))
    }

    @Test
    fun `a restored version must precede the host's deletion tombstone`() {
        val element = mergeTestElement("note", "Original")
        val fixture = MergeHostFixture(mergeTestBase(element))
        fixture.accept(CanvasCommand.Delete(element.id, element.version))
        listOf(4L, 100L).forEach { impossibleBase ->
            assertFailsWith<IllegalArgumentException> { fixture.merge(CanvasMergeChange.Restore(impossibleBase, element)) }
        }
        assertTrue(
            fixture.host.document.elements
                .isEmpty(),
        )
        fixture.merge(CanvasMergeChange.Restore(3, element))
        assertEquals(
            5L,
            fixture.host.document.elements
                .single()
                .version,
        )
    }

    @Test
    fun `a crafted restore cannot replace a deleted note with a photo or file`() {
        val note = mergeTestElement("deleted-note", "Original", "original-author")
        val fixture = MergeHostFixture(mergeTestBase(note))
        fixture.accept(CanvasCommand.Delete(note.id, note.version), actor = "host")
        val deleted = fixture.host.document
        val replacements =
            listOf(
                CanvasContent.Photo("forged-asset"),
                CanvasContent.FileCard("forged-asset", "forged.txt", "text/plain", 1),
            )
        replacements.forEach { content ->
            assertFailsWith<IllegalArgumentException> {
                fixture.merge(
                    CanvasMergeChange.Add(mergeTestElement("fresh", "Should roll back")),
                    CanvasMergeChange.Restore(note.version, note.copy(content = content, authorId = "forged-author")),
                )
            }
            assertEquals(deleted, fixture.host.document)
            assertFalse(fixture.host.canUndo("peer"))
            assertTrue(fixture.host.leases(0).isEmpty())
        }
        fixture.merge(CanvasMergeChange.Restore(note.version, note.copy(content = CanvasContent.Note("Valid same-kind edit"))))
        val restored =
            fixture.host.document.elements
                .single()
        assertEquals("original-author", restored.authorId)
        assertEquals(5L, restored.version)
        assertEquals(CanvasContent.Note("Valid same-kind edit"), restored.content)
    }

    @Test
    fun `a crafted restore cannot disguise a deleted activity as an ordinary note`() {
        val table = mergeTestElement("table", "Unused").copy(content = CanvasContent.Activity("live-game"))
        val fixture = MergeHostFixture(mergeTestBase(table))
        fixture.accept(CanvasCommand.Delete(table.id, table.version), actor = "host")
        val deleted = fixture.host.document
        assertFailsWith<IllegalArgumentException> {
            fixture.merge(CanvasMergeChange.Restore(table.version, table.copy(content = CanvasContent.Note("Disguised game table"))))
        }
        assertEquals(deleted, fixture.host.document)
        assertFalse(fixture.host.canUndo("peer"))
    }

    @Test
    fun `private game state cannot be imported through Add or Update even alongside a valid edit`() {
        val payloads =
            listOf(
                CanvasWidget.Vote("Question", listOf("Yes", "No")) to
                    CanvasWidget.Vote("Question", listOf("Yes", "No"), mapOf("forged-voter" to 1)),
                CanvasWidget.Timer() to CanvasWidget.Timer(startedAtMillis = 123),
                CanvasWidget.Dice() to CanvasWidget.Dice(6),
                CanvasConnectFour() to CanvasConnectFour().join("forged-player"),
            )
        payloads.forEach { (empty, played) ->
            val widget = mergeTestElement("widget", "Unused").copy(content = CanvasContent.Widget(empty))
            val note = mergeTestElement("note", "Before")
            val original = mergeTestBase(note, widget)
            val fixture = MergeHostFixture(original)
            val invalid = widget.copy(content = CanvasContent.Widget(played))
            listOf(
                CanvasMergeChange.Add(invalid.copy(id = "fresh-widget")),
                CanvasMergeChange.Update(widget.version, invalid),
            ).forEach { change ->
                assertFailsWith<IllegalArgumentException> {
                    fixture.merge(CanvasMergeChange.Update(note.version, note.copy(content = CanvasContent.Note("Changed"))), change)
                }
                assertEquals(original, fixture.host.document)
                assertFalse(fixture.host.canUndo("peer"))
            }
        }
    }

    @Test
    fun `empty widgets and unchanged game geometry can merge without importing game actions`() {
        val widgets =
            listOf(
                CanvasWidget.Vote("Question", listOf("Yes", "No")),
                CanvasWidget.Timer(),
                CanvasWidget.Dice(),
                CanvasConnectFour(),
            )
        widgets.forEach { widget ->
            val element = mergeTestElement("widget", "Unused").copy(content = CanvasContent.Widget(widget))
            val fixture = MergeHostFixture(mergeTestBase())
            fixture.merge(CanvasMergeChange.Add(element))
            val current =
                fixture.host.document.elements
                    .single()
            fixture.merge(CanvasMergeChange.Update(current.version, current.copy(bounds = current.bounds.copy(x = 50.0))))
            assertEquals(
                element.content,
                fixture.host.document.elements
                    .single()
                    .content,
            )
            assertEquals(
                50.0,
                fixture.host.document.elements
                    .single()
                    .bounds.x,
            )
        }
    }

    @Test
    fun `a live game table cannot be created changed or deleted through an offline merge`() {
        val table = mergeTestElement("table", "Unused").copy(content = CanvasContent.Activity("live-game"))
        val fixture = MergeHostFixture(mergeTestBase(table))
        val invalid =
            listOf(
                CanvasMergeChange.Add(table.copy(id = "another-table")),
                CanvasMergeChange.Update(table.version, table.copy(content = CanvasContent.Activity("forged-game"))),
                CanvasMergeChange.Delete(table.id, table.version),
            )
        invalid.forEach { change ->
            assertFailsWith<IllegalArgumentException> { fixture.merge(change) }
            assertEquals(mergeTestBase(table), fixture.host.document)
        }
        fixture.merge(CanvasMergeChange.Update(table.version, table.copy(bounds = table.bounds.copy(x = 20.0))))
        assertEquals(
            table.content,
            fixture.host.document.elements
                .single()
                .content,
        )
    }

    @Test
    fun `even known tombstones do not authorize restoring widget or activity payloads`() {
        val protected = listOf(CanvasContent.Activity("live-game"), CanvasContent.Widget(CanvasConnectFour()))
        protected.forEach { content ->
            val element: CanvasElement = mergeTestElement("protected", "Unused").copy(content = content)
            val fixture = MergeHostFixture(mergeTestBase(element))
            fixture.accept(CanvasCommand.Delete(element.id, element.version), actor = "host")
            val deleted = fixture.host.document
            assertFailsWith<IllegalArgumentException> { fixture.merge(CanvasMergeChange.Restore(element.version, element)) }
            assertEquals(deleted, fixture.host.document)
        }
    }

    @Test
    fun `known identifier history is bounded before accepting a fresh addition`() {
        val versions = (0 until MAX_TRACKED_CANVAS_IDS - 1).associate { "known-$it" to 1L }.toMutableMap()
        val authority = CanvasMergeAuthority(versions, emptyMap(), emptyMap(), emptyMap(), emptyMap())
        val document = mergeTestBase()
        val command =
            CanvasCommand.Merge(
                document.id,
                document.generation,
                document.revision,
                listOf(CanvasMergeChange.Add(mergeTestElement("fresh", "New"))),
            )
        assertEquals(setOf("fresh"), CanvasMergePolicy.prepare(command, document, "peer", authority).keys)
        versions["last-known"] = 1
        assertFailsWith<IllegalArgumentException> { CanvasMergePolicy.prepare(command, document, "peer", authority) }
        assertTrue(document.elements.isEmpty())
    }
}
