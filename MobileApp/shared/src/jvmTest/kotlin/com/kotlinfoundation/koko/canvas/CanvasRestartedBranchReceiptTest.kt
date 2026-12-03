package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.entity.toEntity
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CanvasRestartedBranchReceiptTest {
    @Test
    fun `a copy merged into its source is still available against a restarted target`() =
        runTest {
            withBranchDatabase { _, repository, _ ->
                val source = branchSource().copy(participants = lineageParticipants())
                val draft = repository.create(source, "private-fork").getOrThrow()
                val before = assertNotNull(repository.get(draft.id, "owner").getOrThrow())
                repository.markMerged(draft.id, "owner", source.base.revision, 11).getOrThrow()
                val sourcePending = repository.observePending(listOf(source.base.id), source.base.id, "owner", "host").first()
                assertTrue(sourcePending.isEmpty())
                val pending = repository.observePending(listOf("restart", source.base.id), "restart", "owner", "successor").first()
                assertEquals(listOf(draft.id), pending.map { it.id })
                val marked = assertNotNull(repository.get(draft.id, "owner").getOrThrow())
                assertEquals(source.base.id, marked.mergedTargetDocumentId)
                assertEquals(before.baseDocumentJson, marked.baseDocumentJson)
                assertEquals(before.baseSha256, marked.baseSha256)
            }
        }

    @Test
    fun `target-specific receipts do not hide an unchanged private copy from another restart`() =
        runTest {
            withBranchDatabase { _, repository, _ ->
                val source = branchSource().copy(participants = lineageParticipants())
                repository.create(source, "private-fork").getOrThrow()
                repository.markMerged("private-fork", "owner", source.base.revision, 12, "restart-a").getOrThrow()
                val firstTarget = repository.observePending(listOf("restart-a", source.base.id), "restart-a", "owner", "successor").first()
                assertTrue(firstTarget.isEmpty())
                val otherSources = listOf("restart-b", "restart-a", source.base.id)
                val other = repository.observePending(otherSources, "restart-b", "owner", "host").first()
                assertEquals(listOf("private-fork"), other.map { it.id })
                repository.markMerged("private-fork", "owner", source.base.revision, 13, "restart-b").getOrThrow()
                assertEquals("restart-b", repository.get("private-fork", "owner").getOrThrow()?.mergedTargetDocumentId)
                val secondTarget = repository.observePending(listOf("restart-b", source.base.id), "restart-b", "owner", "host").first()
                assertTrue(secondTarget.isEmpty())
            }
        }

    @Test
    fun `new private edits reappear for the same target and stale review cannot overwrite its receipt`() =
        runTest {
            withBranchDatabase { database, repository, _ ->
                val source = branchSource().copy(participants = lineageParticipants())
                val draft = repository.create(source, "private-fork").getOrThrow()
                repository.markMerged(draft.id, "owner", source.base.revision, 12, "restart").getOrThrow()
                val local = CanvasDocumentCodec.decode(draft.documentJson)
                val changed = local.elements.single().copy(version = 4, content = CanvasContent.Note("Another private change"))
                val latest = local.copy(revision = local.revision + 1, elements = listOf(changed))
                val updated = draft.copy(documentJson = CanvasDocumentCodec.encode(latest), updatedAtEpochMillis = 2_000)
                database.canvasSavedWorkDao().upsert(updated.toEntity(latest.revision, latest.elements.size))
                val targetPending = repository.observePending(listOf("restart", source.base.id), "restart", "owner", "successor").first()
                val pending = targetPending.single()
                assertEquals(latest.revision, pending.localRevision)
                assertTrue(repository.markMerged(draft.id, "owner", local.revision, 13, "restart").isFailure)
                val unchanged = assertNotNull(repository.get(draft.id, "owner").getOrThrow())
                assertEquals(local.revision, unchanged.mergedLocalRevision)
                assertEquals(12L, unchanged.mergedSharedRevision)
                assertEquals("restart", unchanged.mergedTargetDocumentId)
            }
        }

    @Test
    fun `original participants and the local owner gate pending listings without loading private content`() =
        runTest {
            val driver = BranchRecordingDriver()
            withBranchDatabase(driver) { _, repository, path ->
                val source = branchSource().copy(participants = lineageParticipants())
                repository.create(source, "private-fork").getOrThrow()
                assertTrue(repository.allowsHost("private-fork", "owner", "successor").getOrThrow())
                assertFalse(repository.allowsHost("private-fork", "owner", "outsider").getOrThrow())
                assertFalse(repository.allowsHost("private-fork", "other", "host").getOrThrow())
                branchExecute(path, "UPDATE canvas_branch SET base_document_json = 'not-loaded' WHERE id = 'private-fork'")
                branchExecute(path, "UPDATE canvas_saved_work SET document_json = 'not-loaded' WHERE id = 'private-fork'")
                driver.queries.clear()
                val sources = listOf("restart", source.base.id)
                val pending = repository.observePending(sources, "restart", "owner", "successor").first()
                val outsiders = repository.observePending(sources, "restart", "owner", "outsider").first()
                val otherOwner = repository.observePending(sources, "restart", "other", "host").first()
                assertEquals(listOf("private-fork"), pending.map { it.id })
                assertTrue(outsiders.isEmpty())
                assertTrue(otherOwner.isEmpty())
                val queries = driver.queries.filter { "FROM canvas_branch" in it && "JOIN canvas_saved_work" in it }
                assertTrue(queries.isNotEmpty())
                queries.forEach { query ->
                    assertTrue(listOf("base_document_json", "document_json", "base_sha256", "SELECT *").none { it in query })
                }
            }
        }
}
