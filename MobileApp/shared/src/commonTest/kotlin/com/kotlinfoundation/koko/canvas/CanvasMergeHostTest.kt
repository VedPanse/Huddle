package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChange
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasMergeHostTest {
    @Test
    fun `one merge commits adds edits and deletions in one revision and one undo group`() {
        val first = mergeTestElement("first", "Before", "first-author")
        val second = mergeTestElement("second", "Remove", "second-author").copy(version = 7, zIndex = 1)
        val fixture = MergeHostFixture(mergeTestBase(first, second))
        val added = mergeTestElement("fresh", "Added", "forged-author").copy(version = 99, zIndex = -20)
        fixture.merge(
            CanvasMergeChange.Update(first.version, first.copy(content = CanvasContent.Note("Edited"), authorId = "forged-author")),
            CanvasMergeChange.Delete(second.id, second.version),
            CanvasMergeChange.Add(added),
        )
        val merged = fixture.host.document
        assertEquals(11L, merged.revision)
        assertEquals(listOf("first", "fresh"), merged.elements.map { it.id })
        assertEquals(listOf("first-author", "peer"), merged.elements.map { it.authorId })
        assertEquals(listOf(4L, 1L), merged.elements.map { it.version })
        assertEquals(2, merged.elements.last().zIndex)
        assertTrue(fixture.host.canUndo("peer"))
        assertFalse(fixture.host.canUndo("host"))

        fixture.accept(CanvasCommand.Undo)
        assertEquals(12L, fixture.host.document.revision)
        assertEquals(
            listOf(first, second),
            fixture.host.document.elements
                .map { it.copy(version = if (it.id == first.id) 3 else 7) },
        )
        assertFalse(fixture.host.canUndo("peer"))
        assertTrue(fixture.host.canRedo("peer"))

        fixture.accept(CanvasCommand.Redo)
        assertEquals(13L, fixture.host.document.revision)
        assertEquals(
            merged.elements,
            fixture.host.document.elements.map { element ->
                element.copy(version = merged.elements.first { it.id == element.id }.version)
            },
        )
        assertFalse(fixture.host.canRedo("peer"))
        assertTrue(fixture.host.canUndo("peer"))
    }

    @Test
    fun `a later foreign edit makes the entire grouped undo ineligible`() {
        val first = mergeTestElement("first", "Before")
        val second = mergeTestElement("second", "Before")
        val fixture = MergeHostFixture(mergeTestBase(first, second))
        fixture.merge(
            CanvasMergeChange.Update(first.version, first.copy(content = CanvasContent.Note("Local first"))),
            CanvasMergeChange.Update(second.version, second.copy(content = CanvasContent.Note("Local second"))),
        )
        val current =
            fixture.host.document.elements
                .first()
        fixture.accept(
            CanvasCommand.Update(current.id, current.version, current.copy(content = CanvasContent.Note("Foreign"))),
            actor = "host",
            nowMillis = CanvasLimits.LEASE_MILLIS,
        )
        val afterForeign = fixture.host.document
        assertFalse(fixture.host.canUndo("peer"))
        assertFailsWith<IllegalArgumentException> { fixture.accept(CanvasCommand.Undo, nowMillis = CanvasLimits.LEASE_MILLIS) }
        assertEquals(afterForeign, fixture.host.document)
        assertEquals(
            CanvasContent.Note("Local second"),
            fixture.host.document.elements
                .last()
                .content,
        )
    }

    @Test
    fun `reviewed document identity generation and revision are all strict preconditions`() {
        val element = mergeTestElement("note", "Before")
        val fixture = MergeHostFixture(mergeTestBase(element))
        val command = fixture.command(CanvasMergeChange.Delete(element.id, element.version))
        val stale =
            listOf(
                command.copy(documentId = "different-board"),
                command.copy(expectedGeneration = 1),
                command.copy(expectedRevision = command.expectedRevision - 1),
            )
        stale.forEach { invalid ->
            assertFailsWith<IllegalArgumentException> { fixture.accept(invalid) }
            assertEquals(mergeTestBase(element), fixture.host.document)
            assertFalse(fixture.host.canUndo("peer"))
        }
        assertFailsWith<IllegalArgumentException> {
            fixture.host.apply(CanvasOperation("wrong-envelope-generation", 1, command), "peer", 0)
        }
        assertEquals(mergeTestBase(element), fixture.host.document)
    }

    @Test
    fun `a failing final target leaves all earlier adds edits and history untouched`() {
        val first = mergeTestElement("first", "Before")
        val second = mergeTestElement("second", "Other").copy(version = 6)
        val fixture = MergeHostFixture(mergeTestBase(first, second))
        val fresh = mergeTestElement("fresh", "New")
        assertFailsWith<IllegalArgumentException> {
            fixture.merge(
                CanvasMergeChange.Add(fresh),
                CanvasMergeChange.Update(first.version, first.copy(content = CanvasContent.Note("Changed"))),
                CanvasMergeChange.Delete(second.id, second.version - 1),
            )
        }
        assertEquals(mergeTestBase(first, second), fixture.host.document)
        assertTrue(fixture.host.leases(0).isEmpty())
        assertFalse(fixture.host.canUndo("peer"))
        fixture.merge(CanvasMergeChange.Add(fresh))
        assertEquals(
            1L,
            fixture.host.document.elements
                .last()
                .version,
        )
    }

    @Test
    fun `final document validation rolls back versions leases history and operation receipt`() {
        val original = mergeTestBase(mergeTestElement("note", "Before"))
        var reject = false
        val host =
            CanvasHost(
                "host",
                original,
                setOf("host", "peer"),
                validateDocument = {
                    require(!reject) { "Injected final document rejection" }
                },
            )
        val element = original.elements.single()
        val command =
            CanvasCommand.Merge(
                original.id,
                original.generation,
                original.revision,
                listOf(CanvasMergeChange.Delete(element.id, 3)),
            )
        val operation = CanvasOperation("retry-merge", 0, command)
        reject = true
        assertFailsWith<IllegalArgumentException> { host.apply(operation, "peer", 0) }
        assertEquals(original, host.document)
        assertTrue(host.leases(0).isEmpty())
        assertFalse(host.canUndo("peer"))
        reject = false
        host.apply(operation, "peer", 0)
        assertEquals(original.revision + 1, host.document.revision)
        assertTrue(host.document.elements.isEmpty())
        host.apply(CanvasOperation("undo-retry", 0, CanvasCommand.Undo), "peer", 0)
        assertEquals(
            5L,
            host.document.elements
                .single()
                .version,
        )
    }

    @Test
    fun `admission is checked before idempotent receipt handling and retries commit only once`() {
        val fixture = MergeHostFixture(mergeTestBase())
        val operation = CanvasOperation("only-once", 0, fixture.command(CanvasMergeChange.Add(mergeTestElement("fresh", "New"))))
        assertFailsWith<IllegalArgumentException> { fixture.host.apply(operation, "outsider", 0) }
        fixture.host.apply(operation, "peer", 0)
        val accepted = fixture.host.document
        fixture.host.apply(operation, "peer", 0)
        assertEquals(accepted, fixture.host.document)
        fixture.host.updateParticipants(setOf("host"))
        assertFailsWith<IllegalArgumentException> { fixture.host.apply(operation, "peer", 0) }
        assertEquals(accepted, fixture.host.document)
    }

    @Test
    fun `foreign reservations reject every merge target until expiry while own reservations permit it`() {
        val first = mergeTestElement("first", "Before")
        val second = mergeTestElement("second", "Other")
        val fixture = MergeHostFixture(mergeTestBase(first, second))
        fixture.accept(CanvasCommand.AcquireLease(second.id), actor = "host")
        val changes =
            arrayOf(
                CanvasMergeChange.Update(first.version, first.copy(content = CanvasContent.Note("Updated"))),
                CanvasMergeChange.Delete(second.id, second.version),
            )
        assertFailsWith<IllegalArgumentException> { fixture.merge(*changes) }
        assertEquals(mergeTestBase(first, second), fixture.host.document)
        fixture.accept(CanvasCommand.AcquireLease(first.id), nowMillis = 1)
        fixture.merge(*changes, nowMillis = CanvasLimits.LEASE_MILLIS)
        assertEquals(
            listOf(first.id),
            fixture.host.document.elements
                .map { it.id },
        )
        assertEquals(
            CanvasContent.Note("Updated"),
            fixture.host.document.elements
                .single()
                .content,
        )
    }

    @Test
    fun `removing a reserved participant releases their focus without removing their contribution`() {
        val element = mergeTestElement("note", "Before", "departing-author")
        val fixture = MergeHostFixture(mergeTestBase(element))
        fixture.accept(CanvasCommand.AcquireLease(element.id))
        fixture.host.updateParticipants(setOf("host"))
        val changed = element.copy(content = CanvasContent.Note("After departure"), authorId = "forged")
        fixture.merge(CanvasMergeChange.Update(element.version, changed), actor = "host")
        assertEquals(
            "departing-author",
            fixture.host.document.elements
                .single()
                .authorId,
        )
    }
}

internal class MergeHostFixture(
    document: CanvasDocument,
) {
    val host = CanvasHost("host", document, setOf("host", "peer"))
    private var sequence = 0

    fun command(vararg changes: CanvasMergeChange): CanvasCommand.Merge =
        CanvasCommand.Merge(host.document.id, host.document.generation, host.document.revision, changes.toList())

    fun accept(
        command: CanvasCommand,
        actor: String = "peer",
        nowMillis: Long = 0,
    ): CanvasDocument = host.apply(CanvasOperation("merge-test-${sequence++}", host.document.generation, command), actor, nowMillis)

    fun merge(
        vararg changes: CanvasMergeChange,
        actor: String = "peer",
        nowMillis: Long = 0,
    ): CanvasDocument = accept(command(*changes), actor, nowMillis)
}
