package com.kotlinfoundation.koko.canvas

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.source.local.AppDatabase
import com.kotlinfoundation.koko.data.source.local.entity.CanvasSavedWorkEntity
import com.kotlinfoundation.koko.data.source.remote.drawing.DrawingProtocol
import com.kotlinfoundation.koko.data.source.remote.response.drawing.asResponse
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkCursor
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Exercises the real pinned SQLite JSON functions and Room projection, not an in-memory query imitation. */
class CanvasGroupHistoryDatabaseTest {
    private val group = setOf("owner", "alex", "mia")

    @Test
    fun `group history includes containing groups while ignoring names and order`() =
        runTest {
            withDatabase { database, repository ->
                val dao = database.canvasSavedWorkDao()
                dao.upsert(row("old", 100, people("owner", "alex", "mia")))
                dao.upsert(
                    row("new", 200, listOf(Participant("mia", "New name"), Participant("owner", "Renamed"), Participant("alex", "A"))),
                )
                dao.upsert(row("subset", 300, people("owner", "alex")))
                dao.upsert(row("superset", 400, people("owner", "alex", "mia", "extra")))
                dao.upsert(row("different", 500, people("owner", "alex", "other")))
                dao.upsert(row("duplicate", 600, people("owner", "alex", "alex")))
                dao.upsert(row("draft", 700, people("owner", "alex", "mia"), CanvasSavedWorkKind.DRAFT))
                dao.upsert(
                    row("names-only", 800, listOf(Participant("other-owner", "owner"), Participant("b", "alex"), Participant("c", "mia"))),
                )
                dao.upsert(row("larger-missing", 900, people("owner", "alex", "other", "extra")))
                dao.upsert(row("without-owner", 1_000, people("alex", "mia", "other", "extra")))

                val page = repository.groupPage(linkedSetOf("mia", "alex", "owner")).getOrThrow()
                assertEquals(listOf("superset", "new", "old"), page.works.map { it.id })
                assertEquals(
                    "New name",
                    page.works
                        .single { it.id == "new" }
                        .participants
                        .first()
                        .name,
                )
                assertTrue(page.works.all { it.kind == CanvasSavedWorkKind.HUDDLE })
                assertTrue(page.works.all { it.preview == null })
                assertNull(page.nextCursor)
            }
        }

    @Test
    fun `keyset pages mix exact and larger groups across equal dates without dropping the lookahead`() =
        runTest {
            withDatabase { database, repository ->
                repeat(25) { index ->
                    val checkpointId = "tie-${index.toString().padStart(2, '0')}"
                    val members =
                        if (index % 2 == 0) {
                            people("owner", "alex", "mia", "former-$index")
                        } else {
                            people("owner", "alex", "mia")
                        }
                    database.canvasSavedWorkDao().upsert(row(checkpointId, 100, members))
                    database.canvasSavedWorkDao().upsert(
                        row("unmatched-$index", 100, people("owner", "alex", "other", "extra")),
                    )
                }
                val first = repository.groupPage(group).getOrThrow()
                assertEquals(20, first.works.size)
                assertEquals("tie-24", first.works.first().id)
                assertEquals("tie-05", first.works.last().id)
                assertEquals(CanvasSavedWorkCursor(100, "tie-05"), first.nextCursor)
                assertTrue(first.works.any { it.participants.size == group.size })
                assertTrue(first.works.any { it.participants.size > group.size })

                val second = repository.groupPage(group, assertNotNull(first.nextCursor)).getOrThrow()
                assertEquals(listOf("tie-04", "tie-03", "tie-02", "tie-01", "tie-00"), second.works.map { it.id })
                assertNull(second.nextCursor)
                assertEquals(25, (first.works + second.works).map { it.id }.distinct().size)
            }
        }

    @Test
    fun `an older matching huddle remains reachable beyond one thousand unrelated records`() =
        runTest {
            withDatabase { database, repository ->
                val dao = database.canvasSavedWorkDao()
                dao.upsert(row("old-group", 1, people("owner", "alex", "mia")))
                repeat(1_005) { index ->
                    dao.upsert(row("unrelated-$index", 1_000L + index, people("owner", "other")))
                }
                assertFalse(repository.observeSaved(1_000).first().any { it.id == "old-group" })

                val page = repository.groupPage(group).getOrThrow()
                assertEquals(listOf("old-group"), page.works.map { it.id })
                assertNull(page.nextCursor)
                // Canonical document/replay columns deliberately are not valid JSON. A list query
                // that loads/decodes full work rather than its bounded metadata would fail this test.
                assertEquals("not-loaded", dao.getById("old-group")?.documentJson)
            }
        }

    @Test
    fun `group and cursor validation reject unsupported inputs before querying`() =
        runTest {
            withDatabase { _, repository ->
                assertTrue(repository.groupPage(emptySet()).isFailure)
                assertTrue(repository.groupPage(setOf("owner")).isFailure)
                assertTrue(repository.groupPage((0..8).map { "person-$it" }.toSet()).isFailure)
                assertTrue(repository.groupPage(setOf("owner", "invalid profile id")).isFailure)
                assertTrue(repository.groupPage(setOf("owner", "x".repeat(1_000))).isFailure)
                assertFailsWith<IllegalArgumentException> { CanvasSavedWorkCursor(-1, "saved") }
                assertFailsWith<IllegalArgumentException> { CanvasSavedWorkCursor(0, "invalid id") }
                assertFailsWith<IllegalArgumentException> { CanvasSavedWorkCursor(0, "") }
                assertTrue(
                    repository
                        .groupPage(setOf("owner", "other"))
                        .getOrThrow()
                        .works
                        .isEmpty(),
                )
            }
        }

    private suspend fun withDatabase(block: suspend (AppDatabase, CanvasStorageRepository) -> Unit) {
        val directory = Files.createTempDirectory("huddle-group-history")
        val database =
            Room
                .databaseBuilder<AppDatabase>(name = directory.resolve("canvas.db").toString())
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.Default)
                .build()
        try {
            val repository =
                CanvasStorageRepository(database.canvasSavedWorkDao(), BackgroundExecutor(Dispatchers.Default, reportError = {}))
            block(database, repository)
        } finally {
            database.close()
            directory.toFile().deleteRecursively()
        }
    }

    private fun people(vararg ids: String): List<Participant> = ids.map { Participant(it, it) }

    private fun row(
        id: String,
        time: Long,
        people: List<Participant>,
        kind: CanvasSavedWorkKind = CanvasSavedWorkKind.HUDDLE,
    ) = CanvasSavedWorkEntity(
        id = id,
        title = "A saved group",
        kind = kind.name,
        ownerId = "owner",
        participantsJson = DrawingProtocol.json.encodeToString(people.map { it.asResponse() }),
        documentJson = "not-loaded",
        documentRevision = 0,
        elementCount = 0,
        assetIdsJson = "[]",
        startedAtEpochMillis = 0,
        updatedAtEpochMillis = time,
        replayJson = "not-loaded",
    )
}
