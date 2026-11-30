package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.canvas.CanvasMergePlanner
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChange
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChoice
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeConflictKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CanvasMergePlannerTest {
    @Test
    fun `independent local and remote edits preserve each other's objects`() {
        val first = mergeTestElement("first", "Before")
        val second = mergeTestElement("second", "Other")
        val base = mergeTestBase(first, second)
        val local = mergeTestFork(base, listOf(first.copy(content = CanvasContent.Note("Local"), version = 4), second))
        val remote = mergeTestRemote(base, listOf(first, second.copy(content = CanvasContent.Note("Remote"), version = 4)))
        val plan = CanvasMergePlanner.plan(base, local, remote)
        assertFalse(plan.hasConflicts)
        val change = assertIs<CanvasMergeChange.Update>(plan.automaticChanges.single())
        assertEquals("first", change.elementId)
        assertEquals(3L, change.expectedVersion)
        val result = CanvasMergePlanner.resolve(plan)
        assertTrue(result.canApply && result.hasChanges)
        assertEquals(remote.revision, result.expectedRevision)
        assertEquals(listOf("Local", "Remote"), result.preview?.elements?.map { (it.content as CanvasContent.Note).text })
    }

    @Test
    fun `a remote-only edit or revision needs no local operation`() {
        val element = mergeTestElement("note", "Before")
        val base = mergeTestBase(element)
        val remote = mergeTestRemote(base, listOf(element.copy(version = 7)))
        val result = CanvasMergePlanner.resolve(CanvasMergePlanner.plan(base, mergeTestFork(base), remote))
        assertTrue(result.canApply)
        assertFalse(result.hasChanges)
        assertEquals(remote, result.preview)
    }

    @Test
    fun `equal visible edits retain the remote version instead of publishing a redundant change`() {
        val element = mergeTestElement("note", "Before")
        val base = mergeTestBase(element)
        val local = mergeTestFork(base, listOf(element.copy(content = CanvasContent.Note("Together"), version = 4)))
        val remote = mergeTestRemote(base, listOf(element.copy(content = CanvasContent.Note("Together"), version = 8)))
        val plan = CanvasMergePlanner.plan(base, local, remote)
        assertFalse(plan.hasConflicts)
        assertTrue(plan.automaticChanges.isEmpty())
        assertEquals(
            8L,
            CanvasMergePlanner
                .resolve(plan)
                .preview
                ?.elements
                ?.single()
                ?.version,
        )
    }

    @Test
    fun `a foreign revision with identical visible content still requires a conflict decision`() {
        val element = mergeTestElement("note", "Before")
        val base = mergeTestBase(element)
        val local = mergeTestFork(base, listOf(element.copy(content = CanvasContent.Note("Local"), version = 4)))
        val remote = mergeTestRemote(base, listOf(element.copy(version = 6)))
        val plan = CanvasMergePlanner.plan(base, local, remote)
        assertEquals(CanvasMergeConflictKind.REMOTE_REVISION, plan.conflicts.single().kind)
        assertFalse(CanvasMergePlanner.resolve(plan).canApply)
        val localResult = CanvasMergePlanner.resolve(plan, mapOf("note" to CanvasMergeChoice.USE_LOCAL))
        assertEquals(6L, assertIs<CanvasMergeChange.Update>(localResult.changes.single()).expectedVersion)
        val remoteResult = CanvasMergePlanner.resolve(plan, mapOf("note" to CanvasMergeChoice.KEEP_REMOTE))
        assertTrue(remoteResult.canApply)
        assertEquals(remote, remoteResult.preview)
    }

    @Test
    fun `edit-edit choices use current versions and preserve the shared object's author`() {
        val element = mergeTestElement("note", "Before")
        val base = mergeTestBase(element)
        val local =
            mergeTestFork(base, listOf(element.copy(content = CanvasContent.Note("Local"), authorId = "private-owner", version = 4)))
        val remote =
            mergeTestRemote(base, listOf(element.copy(content = CanvasContent.Note("Remote"), authorId = "shared-author", version = 9)))
        val plan = CanvasMergePlanner.plan(base, local, remote)
        assertEquals(CanvasMergeConflictKind.EDIT_EDIT, plan.conflicts.single().kind)
        val result = CanvasMergePlanner.resolve(plan, mapOf("note" to CanvasMergeChoice.USE_LOCAL))
        val update = assertIs<CanvasMergeChange.Update>(result.changes.single())
        assertEquals(9L, update.expectedVersion)
        assertEquals("shared-author", update.element.authorId)
        assertEquals(CanvasContent.Note("Local"), update.element.content)
    }

    @Test
    fun `local deletion and remote deletion combine without resurrecting either object`() {
        val localDelete = mergeTestElement("local-delete", "Local deletion")
        val remoteDelete = mergeTestElement("remote-delete", "Remote deletion")
        val bothDelete = mergeTestElement("both-delete", "Both delete")
        val base = mergeTestBase(localDelete, remoteDelete, bothDelete)
        val local = mergeTestFork(base, listOf(remoteDelete))
        val remote = mergeTestRemote(base, listOf(localDelete))
        val plan = CanvasMergePlanner.plan(base, local, remote)
        assertFalse(plan.hasConflicts)
        val deletion = assertIs<CanvasMergeChange.Delete>(plan.automaticChanges.single())
        assertEquals("local-delete", deletion.elementId)
        assertEquals(3L, deletion.expectedVersion)
        assertTrue(
            CanvasMergePlanner
                .resolve(plan)
                .preview
                ?.elements
                .orEmpty()
                .isEmpty(),
        )
    }

    @Test
    fun `editing a deleted object requires an explicit host-validated restore`() {
        val element = mergeTestElement("note", "Before")
        val base = mergeTestBase(element)
        val local =
            mergeTestFork(base, listOf(element.copy(content = CanvasContent.Note("Local"), authorId = "private-owner", version = 4)))
        val remote = mergeTestRemote(base, emptyList())
        val plan = CanvasMergePlanner.plan(base, local, remote)
        assertEquals(CanvasMergeConflictKind.EDIT_DELETE, plan.conflicts.single().kind)
        assertTrue(plan.automaticChanges.isEmpty())
        assertFalse(CanvasMergePlanner.resolve(plan).canApply)
        val result = CanvasMergePlanner.resolve(plan, mapOf("note" to CanvasMergeChoice.USE_LOCAL))
        val restore = assertIs<CanvasMergeChange.Restore>(result.changes.single())
        assertEquals(3L, restore.baseVersion)
        assertEquals(element.authorId, restore.element.authorId)
        assertEquals(CanvasContent.Note("Local"), restore.element.content)
        assertEquals(remote.generation, result.expectedGeneration)
    }

    @Test
    fun `deleting a remotely edited object requires the reviewed current version`() {
        val element = mergeTestElement("note", "Before")
        val base = mergeTestBase(element)
        val local = mergeTestFork(base, emptyList())
        val remote = mergeTestRemote(base, listOf(element.copy(content = CanvasContent.Note("Remote"), version = 6)))
        val plan = CanvasMergePlanner.plan(base, local, remote)
        assertEquals(CanvasMergeConflictKind.DELETE_EDIT, plan.conflicts.single().kind)
        val result = CanvasMergePlanner.resolve(plan, mapOf("note" to CanvasMergeChoice.USE_LOCAL))
        assertEquals(CanvasMergeChange.Delete("note", 6), result.changes.single())
        assertTrue(
            result.preview
                ?.elements
                .orEmpty()
                .isEmpty(),
        )
    }

    @Test
    fun `an add-add collision never silently replaces a shared object or its author`() {
        val base = mergeTestBase()
        val local = mergeTestFork(base, listOf(mergeTestElement("same-id", "Local", author = "local-author")))
        val remote = mergeTestRemote(base, listOf(mergeTestElement("same-id", "Remote", author = "remote-author")))
        val plan = CanvasMergePlanner.plan(base, local, remote)
        assertEquals(CanvasMergeConflictKind.ADD_ADD, plan.conflicts.single().kind)
        assertFalse(CanvasMergePlanner.resolve(plan).canApply)
        val result = CanvasMergePlanner.resolve(plan, mapOf("same-id" to CanvasMergeChoice.USE_LOCAL))
        val change = assertIs<CanvasMergeChange.Update>(result.changes.single())
        assertEquals("remote-author", change.element.authorId)
        assertEquals(CanvasContent.Note("Local"), change.element.content)
    }

    @Test
    fun `canonical remote order stays intact and fresh local IDs append in local order`() {
        val first = mergeTestElement("first", "Before")
        val second = mergeTestElement("second", "Second")
        val base = mergeTestBase(first, second)
        val freshZ = mergeTestElement("fresh-z", "New Z", author = "private-author").copy(zIndex = 50)
        val freshA = mergeTestElement("fresh-a", "New A", author = "private-author").copy(zIndex = -50)
        val local = mergeTestFork(base, listOf(first.copy(content = CanvasContent.Note("Local"), version = 4), second, freshZ, freshA))
        val remote = mergeTestRemote(base, listOf(second, first, mergeTestElement("remote-new", "New shared")))
        val plan = CanvasMergePlanner.plan(base, local, remote)
        val result = CanvasMergePlanner.resolve(plan, mapOf("first" to CanvasMergeChoice.KEEP_REMOTE))
        assertEquals(listOf("second", "first", "remote-new", "fresh-z", "fresh-a"), result.preview?.elements?.map { it.id })
        assertEquals(listOf("fresh-z", "fresh-a"), result.changes.map { it.elementId })
        result.changes.forEach { change ->
            val addition = assertIs<CanvasMergeChange.Add>(change)
            assertEquals("private-author", addition.element.authorId)
            assertEquals(0L, addition.element.version)
        }
    }
}

internal fun mergeTestElement(
    id: String,
    text: String,
    author: String = "original-author",
): CanvasElement = CanvasElement(id, author, CanvasBounds(0.0, 0.0, 100.0, 100.0), CanvasContent.Note(text), version = 3)

internal fun mergeTestBase(vararg elements: CanvasElement): CanvasDocument =
    CanvasDocument(id = "shared", revision = 10, elements = elements.toList())

internal fun mergeTestFork(
    base: CanvasDocument,
    elements: List<CanvasElement> = base.elements,
): CanvasDocument = base.copy(id = "private-fork", revision = base.revision + 1, elements = elements)

internal fun mergeTestRemote(
    base: CanvasDocument,
    elements: List<CanvasElement>,
): CanvasDocument = base.copy(revision = base.revision + 2, elements = elements)
