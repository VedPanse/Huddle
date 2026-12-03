package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.entity.toEntity
import com.kotlinfoundation.koko.domain.model.CanvasHuddleAncestor
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineageLimits
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanvasHuddleLineageDatabaseTest {
    @Test
    fun `version five migration retains frozen work old receipts profiles assets and retired rows`() =
        runTest {
            val directory = Files.createTempDirectory("huddle-lineage-v5")
            val path = directory.resolve("canvas.db")
            try {
                seedLineageVersionFive(path)
                val database = openBranchDatabase(path)
                try {
                    val branches = branchRepository(database)
                    val branch = assertNotNull(branches.get("private-fork", "owner").getOrThrow())
                    assertEquals(branchArchive().documentJson, branch.baseDocumentJson)
                    assertEquals(lineageDigest(CanvasDocumentCodec.decode(branchArchive().documentJson)), branch.baseSha256)
                    assertEquals(10L, branch.mergedLocalRevision)
                    assertNull(branch.mergedTargetDocumentId)
                    assertTrue(branches.observePending(listOf("shared"), "shared", "owner", "host").first().isEmpty())
                    assertEquals(
                        listOf("private-fork"),
                        branches
                            .observePending(listOf("restart", "shared"), "restart", "owner", "host")
                            .first()
                            .map { it.id },
                    )
                    assertEquals("Saved person", database.peerProfileDao().getOwn()?.displayName)
                    assertContentEquals(branchAssetBytes(), database.canvasAssetDao().getById("stored-asset")?.bytes)
                    assertEquals(listOf("older output", "older credit", "older example"), branchRetiredRows(path))
                    val document = CanvasDocumentCodec.decode(branchArchive().documentJson).copy(id = "restart")
                    lineageRepository(database)
                        .accept(document, "owner", "host", listOf(lineageAncestor(document.copy(id = "shared"))))
                        .getOrThrow()
                    assertNotNull(database.canvasHuddleLineageDao().getById("restart"))
                } finally {
                    database.close()
                }
            } finally {
                directory.toFile().deleteRecursively()
            }
        }

    @Test
    fun `prepared restart uses the actual accepted archive and preserves immutable counters`() =
        runTest {
            withBranchDatabase { database, _, _ ->
                val source = mergeTestBase(mergeTestElement("note", "Accepted")).copy(generation = 2, revision = 14)
                val archive = lineageArchive(source)
                database.canvasSavedWorkDao().upsert(archive.toEntity(source.revision, source.elements.size))
                val repository = lineageRepository(database)
                val prepared = repository.prepareRestart(archive.id, "restart", "owner", "successor").getOrThrow()
                assertEquals(listOf(lineageAncestor(source)), prepared.ancestors)
                assertEquals("restart", prepared.id)
                assertNull(repository.get("restart", "owner").getOrThrow())
                val accepted = repository.accept(source.copy(id = "restart"), "owner", "successor", prepared.ancestors).getOrThrow()
                assertEquals(prepared.ancestors, accepted.ancestors)
                assertEquals(archive.documentJson, database.canvasSavedWorkDao().getById(archive.id)?.documentJson)
            }
        }

    @Test
    fun `accepted lineage is idempotent durable and cannot be replaced by another owner host or chain`() =
        runTest {
            val directory = Files.createTempDirectory("huddle-lineage-reopen")
            val path = directory.resolve("canvas.db")
            val source = mergeTestBase()
            val target = source.copy(id = "restart")
            val ancestors = listOf(lineageAncestor(source))
            try {
                val database = openBranchDatabase(path)
                val accepted =
                    try {
                        val repository = lineageRepository(database)
                        val first = repository.accept(target, "owner", "host", ancestors).getOrThrow()
                        assertEquals(first, repository.accept(target, "owner", "host", ancestors).getOrThrow())
                        assertTrue(repository.accept(target, "other", "host", ancestors).isFailure)
                        assertTrue(repository.accept(target, "owner", "other", ancestors).isFailure)
                        assertTrue(repository.accept(target, "owner", "host", emptyList()).isFailure)
                        assertTrue(repository.get(target.id, "other").isFailure)
                        assertNull(repository.observe(target.id, "other").first())
                        first
                    } finally {
                        database.close()
                    }
                val reopened = openBranchDatabase(path)
                try {
                    assertEquals(accepted, lineageRepository(reopened).get(target.id, "owner").getOrThrow())
                } finally {
                    reopened.close()
                }
            } finally {
                directory.toFile().deleteRecursively()
            }
        }

    @Test
    fun `same revision false fingerprints are rejected before an accepted row exists`() =
        runTest {
            withBranchDatabase { database, _, _ ->
                val source = mergeTestBase()
                val repository = lineageRepository(database)
                val falseAncestor = lineageAncestor(source).copy(checkpointSha256 = "a".repeat(64))
                assertTrue(repository.accept(source.copy(id = "restart"), "owner", "host", listOf(falseAncestor)).isFailure)
                assertNull(database.canvasHuddleLineageDao().getById("restart"))
                val older = source.copy(id = "restart", revision = source.revision - 1)
                assertTrue(repository.accept(older, "owner", "host", listOf(lineageAncestor(source))).isFailure)
            }
        }

    @Test
    fun `private drafts foreign-owned archives and outsider hosts cannot prepare a restart`() =
        runTest {
            withBranchDatabase { database, branches, _ ->
                val source = branchSource()
                val draft = branches.create(source, "private-fork").getOrThrow()
                val repository = lineageRepository(database)
                assertTrue(repository.prepareRestart(draft.id, "restart", "owner", "host").isFailure)
                val archive = lineageArchive(source.base)
                database.canvasSavedWorkDao().upsert(archive.toEntity(source.base.revision, source.base.elements.size))
                assertTrue(repository.prepareRestart(archive.id, "restart", "foreign-owner", "host").isFailure)
                assertTrue(repository.prepareRestart(archive.id, "restart", "owner", "outsider").isFailure)
                assertEquals(CanvasSavedWorkKind.HUDDLE.name, database.canvasSavedWorkDao().getById(archive.id)?.kind)
            }
        }

    @Test
    fun `repeated restarts prepend their actual checkpoint and stop explicitly at the ancestry cap`() =
        runTest {
            withBranchDatabase { database, _, _ ->
                val original = mergeTestBase()
                val middle = original.copy(id = "middle", revision = 12)
                val repository = lineageRepository(database)
                repository.accept(middle, "owner", "host", listOf(lineageAncestor(original))).getOrThrow()
                database.canvasSavedWorkDao().upsert(lineageArchive(middle).toEntity(middle.revision, middle.elements.size))
                val prepared = repository.prepareRestart(middle.id, "latest", "owner", "successor").getOrThrow()
                assertEquals(listOf(lineageAncestor(middle), lineageAncestor(original)), prepared.ancestors)
                val cap = original.copy(id = "cap", revision = 100)
                val parents =
                    List(CanvasHuddleLineageLimits.MAX_ANCESTORS) { index ->
                        CanvasHuddleAncestor("parent-$index", 0, 99L - index, "a".repeat(64))
                    }
                repository.accept(cap, "owner", "host", parents).getOrThrow()
                database.canvasSavedWorkDao().upsert(lineageArchive(cap).toEntity(cap.revision, cap.elements.size))
                assertTrue(repository.prepareRestart(cap.id, "overflow", "owner", "host").isFailure)
                assertNull(database.canvasHuddleLineageDao().getById("overflow"))
            }
        }
}
