package com.kotlinfoundation.koko.canvas

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.entity.toEntity
import com.kotlinfoundation.koko.domain.model.CanvasBranchLimits
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Real Room/SQLite checks for private drafts, frozen merge ancestry and the version-four migration. */
class CanvasBranchDatabaseTest {
    @Test
    fun `version four profiles assets archives and retired rows survive migration and frozen fork reopening`() =
        runTest {
            val directory = Files.createTempDirectory("huddle-branch-migration")
            val path = directory.resolve("canvas.db")
            val archive = branchArchive()
            val source = branchSource(base = CanvasDocumentCodec.decode(archive.documentJson))
            try {
                seedBranchVersionFour(path, archive.toEntity(source.base.revision, source.base.elements.size))
                val database = openBranchDatabase(path)
                val frozenJson = CanvasDocumentCodec.encode(source.base)
                try {
                    val profile = assertNotNull(database.peerProfileDao().getOwn())
                    assertEquals("owner", profile.id)
                    assertEquals("Saved person", profile.displayName)
                    assertEquals("glacier", profile.orbColor)
                    assertContentEquals(byteArrayOf(1, 2, 3), profile.photoBytes)
                    val asset = assertNotNull(database.canvasAssetDao().getById("stored-asset"))
                    assertContentEquals(branchAssetBytes(), asset.bytes)
                    assertEquals(canvasSha256(branchAssetBytes()), asset.sha256)
                    val accepted = assertNotNull(database.canvasSavedWorkDao().getById(archive.id))
                    assertEquals(archive.toEntity(source.base.revision, source.base.elements.size), accepted)
                    val repository = branchRepository(database)
                    val draft = repository.create(source, "offline-copy").getOrThrow()
                    assertEquals(CanvasSavedWorkKind.DRAFT, draft.kind)
                    assertEquals(source.base.copy(id = draft.id), CanvasDocumentCodec.decode(draft.documentJson))
                    val branch = assertNotNull(repository.get(draft.id, "owner").getOrThrow())
                    assertEquals(frozenJson, branch.baseDocumentJson)
                    assertEquals(canvasSha256(frozenJson.encodeToByteArray()), branch.baseSha256)
                    assertEquals(source.sourceHostProfileId, branch.sourceHostProfileId)
                } finally {
                    database.close()
                }
                val reopened = openBranchDatabase(path)
                try {
                    val repository = branchRepository(reopened)
                    val branch = assertNotNull(repository.get("offline-copy", "owner").getOrThrow())
                    assertEquals(frozenJson, branch.baseDocumentJson)
                    assertEquals(source.base, CanvasDocumentCodec.decode(branch.baseDocumentJson))
                    assertNotNull(reopened.canvasSavedWorkDao().getById("offline-copy"))
                    assertEquals(archive.documentJson, reopened.canvasSavedWorkDao().getById(archive.id)?.documentJson)
                    assertContentEquals(branchAssetBytes(), reopened.canvasAssetDao().getById("stored-asset")?.bytes)
                    assertEquals("Saved person", reopened.peerProfileDao().getOwn()?.displayName)
                    assertEquals(listOf("older output", "older credit", "older example"), branchRetiredRows(path))
                } finally {
                    reopened.close()
                }
            } finally {
                directory.toFile().deleteRecursively()
            }
        }

    @Test
    fun `optimistic local content is preserved privately while only accepted state becomes the frozen base`() =
        runTest {
            withBranchDatabase { database, repository, _ ->
                val source = branchSource()
                val original = source.base.elements.single()
                val local = source.base.copy(elements = listOf(original.copy(content = CanvasContent.Note("Pending private input"))))
                val draft = repository.create(source.copy(local = local), "offline-copy").getOrThrow()
                val privateDocument = CanvasDocumentCodec.decode(draft.documentJson)
                assertEquals(local.copy(id = draft.id), privateDocument)
                val branch = assertNotNull(repository.get(draft.id, "owner").getOrThrow())
                assertEquals(source.base, CanvasDocumentCodec.decode(branch.baseDocumentJson))
                assertEquals(source.base.revision, database.canvasSavedWorkDao().getById(draft.id)?.documentRevision)
            }
        }

    @Test
    fun `duplicate private IDs leave both existing records unchanged`() =
        runTest {
            withBranchDatabase { database, repository, _ ->
                val first = repository.create(branchSource(), "offline-copy").getOrThrow()
                val branch = repository.get(first.id, "owner").getOrThrow()
                assertTrue(repository.create(branchSource().copy(title = "Replacement"), first.id).isFailure)
                assertEquals(first.documentJson, database.canvasSavedWorkDao().getById(first.id)?.documentJson)
                assertEquals(first.title, database.canvasSavedWorkDao().getById(first.id)?.title)
                assertEquals(branch, repository.get(first.id, "owner").getOrThrow())
                assertEquals(1, database.canvasBranchDao().pendingCount("activity", "owner"))
            }
        }

    @Test
    fun `a failure after draft insertion rolls back both rows and allows a safe retry`() =
        runTest {
            withBranchDatabase { database, repository, path ->
                database.canvasBranchDao().pendingCount("activity", "owner")
                branchExecute(
                    path,
                    """
                    CREATE TRIGGER reject_branch BEFORE INSERT ON canvas_branch
                    BEGIN SELECT RAISE(ABORT, 'Injected lineage insertion failure'); END
                    """.trimIndent(),
                )
                assertTrue(repository.create(branchSource(), "offline-copy").isFailure)
                assertNull(database.canvasSavedWorkDao().getById("offline-copy"))
                assertNull(database.canvasBranchDao().getById("offline-copy"))
                assertEquals(0, database.canvasBranchDao().pendingCount("activity", "owner"))
                branchExecute(path, "DROP TRIGGER reject_branch")
                repository.create(branchSource(), "offline-copy").getOrThrow()
                assertNotNull(database.canvasSavedWorkDao().getById("offline-copy"))
                assertNotNull(repository.get("offline-copy", "owner").getOrThrow())
            }
        }

    @Test
    fun `owners cannot list open or mark another profile's private fork as merged`() =
        runTest {
            withBranchDatabase { database, repository, _ ->
                repository.create(branchSource(owner = "owner"), "owner-copy").getOrThrow()
                repository.create(branchSource(owner = "other"), "other-copy").getOrThrow()
                assertEquals(listOf("owner-copy"), repository.observePending("activity", "owner").first().map { it.id })
                assertEquals(listOf("other-copy"), repository.observePending("activity", "other").first().map { it.id })
                assertTrue(repository.get("owner-copy", "other").isFailure)
                assertTrue(repository.markMerged("owner-copy", "other", 10, 11).isFailure)
                assertNull(database.canvasBranchDao().getById("owner-copy")?.mergedLocalRevision)
                assertNull(repository.get("missing-copy", "owner").getOrThrow())
            }
        }

    @Test
    fun `pending summaries execute a projection without loading either document or frozen ancestry`() =
        runTest {
            val driver = BranchRecordingDriver()
            withBranchDatabase(driver) { _, repository, path ->
                repository.create(branchSource(), "offline-copy").getOrThrow()
                branchExecute(path, "UPDATE canvas_branch SET base_document_json = 'not-loaded' WHERE id = 'offline-copy'")
                branchExecute(path, "UPDATE canvas_saved_work SET document_json = 'not-loaded' WHERE id = 'offline-copy'")
                driver.queries.clear()
                val summary = repository.observePending("activity", "owner").first().single()
                assertEquals("offline-copy", summary.id)
                assertEquals("Offline canvas", summary.title)
                assertEquals(10L, summary.localRevision)
                val queries = driver.queries.filter { "FROM canvas_branch" in it && "JOIN canvas_saved_work" in it }
                assertTrue(queries.isNotEmpty())
                queries.forEach { query ->
                    assertTrue(listOf("base_document_json", "document_json", "base_sha256", "SELECT *").none { it in query })
                }
                assertTrue(repository.get("offline-copy", "owner").isFailure)
            }
        }

    @Test
    fun `opening a fork rejects altered ancestry even when its stored digest is internally consistent`() =
        runTest {
            withBranchDatabase { _, repository, path ->
                repository.create(branchSource(), "offline-copy").getOrThrow()
                val original = assertNotNull(repository.get("offline-copy", "owner").getOrThrow())
                val foreign = CanvasDocumentCodec.decode(original.baseDocumentJson).copy(id = "foreign-source")
                val encoded = CanvasDocumentCodec.encode(foreign)
                BundledSQLiteDriver().open(path.toString()).use { connection ->
                    connection.prepare("UPDATE canvas_branch SET base_document_json = ?, base_sha256 = ? WHERE id = 'offline-copy'").use {
                        it.bindText(1, encoded)
                        it.bindText(2, canvasSha256(encoded.encodeToByteArray()))
                        it.step()
                    }
                }
                assertTrue(repository.get("offline-copy", "owner").isFailure)
                assertEquals(
                    "offline-copy",
                    repository
                        .observePending("activity", "owner")
                        .first()
                        .single()
                        .id,
                )
            }
        }

    @Test
    fun `pending copies are capped per source and owner without creating an orphan at the limit`() =
        runTest {
            withBranchDatabase { database, repository, _ ->
                val source = branchSource()
                repeat(CanvasBranchLimits.MAX_PENDING_PER_SOURCE) { index ->
                    repository.create(source, "copy-$index").getOrThrow()
                }
                assertTrue(repository.create(source, "over-limit").isFailure)
                assertNull(database.canvasSavedWorkDao().getById("over-limit"))
                assertNull(database.canvasBranchDao().getById("over-limit"))
                assertEquals(32, repository.observePending("activity", "owner").first().size)
                repository.create(branchSource(owner = "other"), "different-owner").getOrThrow()
                repository.create(source.copy(sourceActivityId = "different-activity"), "different-source").getOrThrow()
                repository.markMerged("copy-0", "owner", source.base.revision, 11).getOrThrow()
                repository.create(source, "after-merge").getOrThrow()
                assertEquals(32, database.canvasBranchDao().pendingCount("activity", "owner"))
                assertNotNull(database.canvasSavedWorkDao().getById("copy-0"))
                assertNotNull(repository.get("copy-0", "owner").getOrThrow())
            }
        }

    @Test
    fun `merge receipts require the reviewed local revision and retain edited copies for another review`() =
        runTest {
            withBranchDatabase { database, repository, _ ->
                val source = branchSource()
                val draft = repository.create(source, "offline-copy").getOrThrow()
                val frozen = assertNotNull(repository.get(draft.id, "owner").getOrThrow())
                repository.markMerged(draft.id, "owner", 10, 20).getOrThrow()
                assertTrue(repository.observePending("activity", "owner").first().isEmpty())
                val local = CanvasDocumentCodec.decode(draft.documentJson)
                val edited =
                    local.copy(
                        revision = 11,
                        elements = listOf(local.elements.single().copy(content = CanvasContent.Note("New input"))),
                    )
                val updated = draft.copy(documentJson = CanvasDocumentCodec.encode(edited), updatedAtEpochMillis = 2_000)
                database.canvasSavedWorkDao().upsert(updated.toEntity(edited.revision, edited.elements.size))
                val pending = repository.observePending("activity", "owner").first().single()
                assertEquals(11L, pending.localRevision)
                assertEquals(10L, pending.mergedLocalRevision)
                assertTrue(repository.markMerged(draft.id, "owner", 10, 21).isFailure)
                val stale = assertNotNull(repository.get(draft.id, "owner").getOrThrow())
                assertEquals(10L, stale.mergedLocalRevision)
                assertEquals(20L, stale.mergedSharedRevision)
                repository.markMerged(draft.id, "owner", 11, 21).getOrThrow()
                val merged = assertNotNull(repository.get(draft.id, "owner").getOrThrow())
                assertEquals(frozen.baseDocumentJson, merged.baseDocumentJson)
                assertEquals(frozen.baseSha256, merged.baseSha256)
                assertEquals(11L, merged.mergedLocalRevision)
                assertEquals(21L, merged.mergedSharedRevision)
                assertTrue(repository.observePending("activity", "owner").first().isEmpty())
                assertEquals(updated.documentJson, database.canvasSavedWorkDao().getById(draft.id)?.documentJson)
            }
        }

    @Test
    fun `foreign key cleanup removes only lineage belonging to the explicitly deleted private copy`() =
        runTest {
            withBranchDatabase { database, repository, _ ->
                repository.create(branchSource(), "deleted-copy").getOrThrow()
                repository.create(branchSource(), "retained-copy").getOrThrow()
                database.canvasSavedWorkDao().deleteById("deleted-copy")
                assertNull(database.canvasBranchDao().getById("deleted-copy"))
                assertNotNull(database.canvasBranchDao().getById("retained-copy"))
                assertEquals(listOf("retained-copy"), repository.observePending("activity", "owner").first().map { it.id })
            }
        }
}
