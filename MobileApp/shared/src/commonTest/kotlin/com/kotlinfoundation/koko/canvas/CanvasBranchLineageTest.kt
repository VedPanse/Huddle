package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.canvas.CanvasMergePlanner
import com.kotlinfoundation.koko.domain.canvas.planCanvasBranchMerge
import com.kotlinfoundation.koko.domain.model.CanvasBranch
import com.kotlinfoundation.koko.domain.model.CanvasHuddleAncestor
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineage
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBranchMergeTarget
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChange
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeConflictKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeDocumentConflictKind
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CanvasBranchLineageTest {
    @Test
    fun `restart comparison retains original frozen base and current host expected versions`() {
        val element = mergeTestElement("note", "Before")
        val base = mergeTestBase(element)
        val branch = lineageBranch(base)
        val local = mergeTestFork(base, listOf(element.copy(content = CanvasContent.Note("Offline"), version = 4)))
        val remote = base.copy(id = "restarted")
        val plan = planCanvasBranchMerge(branch, base, local, lineageTarget(remote, base), lineageParticipants())
        val result = CanvasMergePlanner.resolve(plan)
        assertFalse(plan.hasConflicts)
        assertEquals("restarted", result.documentId)
        assertEquals(base.generation, result.expectedGeneration)
        assertEquals(base.revision, result.expectedRevision)
        val update = assertIs<CanvasMergeChange.Update>(result.changes.single())
        assertEquals(element.version, update.expectedVersion)
        assertEquals(element.authorId, update.element.authorId)
        assertEquals(base.copy(id = "restarted"), plan.base)
        assertEquals(CanvasDocumentCodec.encode(base), branch.baseDocumentJson)
        assertEquals(lineageDigest(base), branch.baseSha256)
    }

    @Test
    fun `independent shared edits after restart combine with private changes without reordering`() {
        val first = mergeTestElement("first", "First")
        val second = mergeTestElement("second", "Second")
        val base = mergeTestBase(first, second)
        val local = mergeTestFork(base, listOf(first.copy(content = CanvasContent.Note("Local"), version = 4), second))
        val remote = base.copy(id = "restarted", revision = 11, elements = listOf(second.copy(version = 4), first))
        val plan = planCanvasBranchMerge(lineageBranch(base), base, local, lineageTarget(remote, base), lineageParticipants())
        val result = CanvasMergePlanner.resolve(plan)
        assertFalse(plan.hasConflicts)
        assertEquals(listOf("second", "first"), result.preview?.elements?.map { it.id })
        assertEquals("first", result.changes.single().elementId)
        assertEquals(11L, result.expectedRevision)
    }

    @Test
    fun `foreign element revisions after restart remain explicit conflicts`() {
        val element = mergeTestElement("note", "Before")
        val base = mergeTestBase(element)
        val local = mergeTestFork(base, listOf(element.copy(content = CanvasContent.Note("Local"), version = 4)))
        val remote = base.copy(id = "restarted", revision = 12, elements = listOf(element.copy(version = 5)))
        val plan = planCanvasBranchMerge(lineageBranch(base), base, local, lineageTarget(remote, base), lineageParticipants())
        assertEquals(CanvasMergeConflictKind.REMOTE_REVISION, plan.conflicts.single().kind)
        assertFalse(CanvasMergePlanner.resolve(plan).canApply)
    }

    @Test
    fun `repeated restarts retain recognition of the original branch source`() {
        val base = mergeTestBase(mergeTestElement("note", "Before"))
        val middle = base.copy(id = "middle", revision = 12)
        val remote = middle.copy(id = "latest", revision = 13)
        val lineage = CanvasHuddleLineage(remote.id, "owner", "successor", listOf(lineageAncestor(middle), lineageAncestor(base)), 10)
        val target = CanvasBranchMergeTarget(remote, "owner", "successor", lineage)
        val plan = planCanvasBranchMerge(lineageBranch(base), base, mergeTestFork(base), target, lineageParticipants())
        assertEquals("latest", plan.base.id)
        assertEquals(base.revision, plan.base.revision)
        assertEquals(base.elements, plan.base.elements)
        assertTrue(CanvasMergePlanner.resolve(plan).canApply)
    }

    @Test
    fun `private or shared clear remains a whole-board conflict across a restart`() {
        val base = mergeTestBase(mergeTestElement("note", "Before"))
        val cleared = base.copy(id = "restarted", generation = 1, revision = 11, elements = emptyList())
        val remotePlan =
            planCanvasBranchMerge(
                lineageBranch(base),
                base,
                mergeTestFork(base),
                lineageTarget(cleared, base),
                lineageParticipants(),
            )
        assertEquals(CanvasMergeDocumentConflictKind.GENERATION_CHANGED, remotePlan.documentConflict?.kind)
        assertTrue(remotePlan.automaticChanges.isEmpty())
        assertFalse(CanvasMergePlanner.resolve(remotePlan).canApply)
        val privateClear = mergeTestFork(base).copy(generation = 1, elements = emptyList())
        val privatePlan =
            planCanvasBranchMerge(
                lineageBranch(base),
                base,
                privateClear,
                lineageTarget(base.copy(id = "restarted"), base),
                lineageParticipants(),
            )
        assertEquals(CanvasMergeDocumentConflictKind.GENERATION_CHANGED, privatePlan.documentConflict?.kind)
    }

    @Test
    fun `same revision source hashes must match the immutable accepted base`() {
        val base = mergeTestBase(mergeTestElement("note", "Before"))
        val changed = base.copy(elements = listOf(base.elements.single().copy(content = CanvasContent.Note("Other archive"))))
        assertFailsWith<IllegalArgumentException> {
            planCanvasBranchMerge(
                lineageBranch(base),
                base,
                mergeTestFork(base),
                lineageTarget(changed.copy(id = "restarted"), changed),
                lineageParticipants(),
            )
        }
    }

    @Test
    fun `archives older than the branch base and unrelated documents cannot claim the branch`() {
        val base = mergeTestBase(mergeTestElement("note", "Before"))
        val older = base.copy(revision = 9)
        val remote = base.copy(id = "restarted")
        assertFailsWith<IllegalArgumentException> {
            planCanvasBranchMerge(lineageBranch(base), base, mergeTestFork(base), lineageTarget(remote, older), lineageParticipants())
        }
        val target = CanvasBranchMergeTarget(remote, "owner", "successor", null)
        assertFailsWith<IllegalStateException> {
            planCanvasBranchMerge(lineageBranch(base), base, mergeTestFork(base), target, lineageParticipants())
        }
    }

    @Test
    fun `a discovered outsider cannot receive a private merge even with matching source fingerprints`() {
        val base = mergeTestBase(mergeTestElement("note", "Before"))
        val target = lineageTarget(base.copy(id = "restarted"), base, host = "outsider")
        assertFailsWith<IllegalArgumentException> {
            planCanvasBranchMerge(lineageBranch(base), base, mergeTestFork(base), target, lineageParticipants())
        }
        val wrongOwner = target.copy(ownerId = "outsider", lineage = target.lineage?.copy(ownerId = "outsider"))
        assertFailsWith<IllegalArgumentException> {
            planCanvasBranchMerge(lineageBranch(base), base, mergeTestFork(base), wrongOwner, lineageParticipants())
        }
    }

    @Test
    fun `original activity still requires its original admitted host`() {
        val base = mergeTestBase(mergeTestElement("note", "Before"))
        val original = CanvasBranchMergeTarget(base, "owner", "host", null)
        assertTrue(
            CanvasMergePlanner
                .resolve(
                    planCanvasBranchMerge(
                        lineageBranch(base),
                        base,
                        mergeTestFork(base),
                        original,
                        lineageParticipants(),
                    ),
                ).canApply,
        )
        assertFailsWith<IllegalArgumentException> {
            planCanvasBranchMerge(
                lineageBranch(base),
                base,
                mergeTestFork(base),
                original.copy(hostProfileId = "successor"),
                lineageParticipants(),
            )
        }
    }
}

internal fun lineageDigest(document: CanvasDocument): String = canvasSha256(CanvasDocumentCodec.encode(document).encodeToByteArray())

internal fun lineageAncestor(document: CanvasDocument): CanvasHuddleAncestor =
    CanvasHuddleAncestor(document.id, document.generation, document.revision, lineageDigest(document))

internal fun lineageParticipants(): List<Participant> =
    listOf(Participant("owner", "Owner"), Participant("host", "Host"), Participant("successor", "Next host"))

internal fun lineageBranch(base: CanvasDocument): CanvasBranch =
    CanvasBranch("private-fork", "original-activity", base.id, "host", "owner", CanvasDocumentCodec.encode(base), lineageDigest(base), 10)

internal fun lineageTarget(
    document: CanvasDocument,
    source: CanvasDocument,
    host: String = "successor",
): CanvasBranchMergeTarget =
    CanvasBranchMergeTarget(document, "owner", host, CanvasHuddleLineage(document.id, "owner", host, listOf(lineageAncestor(source)), 10))
