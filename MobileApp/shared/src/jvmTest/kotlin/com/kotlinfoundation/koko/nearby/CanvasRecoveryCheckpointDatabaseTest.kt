package com.kotlinfoundation.koko.nearby

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasRecoveryCheckpointRepository
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryConfiguration
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryTerminal
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryTerminalKind
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryValue
import com.kotlinfoundation.koko.data.repository.NearbyRecoveryArchive
import com.kotlinfoundation.koko.data.repository.adoptionValue
import com.kotlinfoundation.koko.data.repository.pendingRecoverySources
import com.kotlinfoundation.koko.data.source.local.AppDatabase
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryCodec
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryAcceptance
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryAcceptanceKind
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryBallot
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryCheckpoint
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryStatus
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.io.path.deleteExisting
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CanvasRecoveryCheckpointDatabaseTest {
    @Test
    fun `persisted promises survive reopening and reject stale or competing term proposals`() =
        runBlocking {
            withRecoveryDatabase {
                val initial = recoveryInitialRow()
                repository.create(initial).getOrThrow()
                repository.committed(initial.id, 0, initial.acceptedValueSha256).getOrThrow()
                repository.promise(initial.id, initial.configurationSha256, CanvasRecoveryBallot(7, "bob")).getOrThrow()
                restart()
                val retained = assertNotNull(repository.get(initial.id).getOrThrow())
                assertEquals(7L, retained.promisedRound)
                assertEquals("bob", retained.promisedCandidateId)
                assertTrue(repository.promise(initial.id, initial.configurationSha256, CanvasRecoveryBallot(7, "alice")).isFailure)
                assertTrue(repository.accept(recoveryProposal(initial, CanvasRecoveryBallot(0, "alice"), 1)).isFailure)
                assertTrue(repository.create(initial).isFailure)
                repository.promise(initial.id, initial.configurationSha256, CanvasRecoveryBallot(7, "cara")).getOrThrow()
                assertTrue(repository.accept(recoveryProposal(initial, CanvasRecoveryBallot(7, "bob"), 1)).isFailure)
                repository.accept(recoveryProposal(initial, CanvasRecoveryBallot(7, "cara"), 1)).getOrThrow()
                restart()
                val accepted = assertNotNull(repository.get(initial.id).getOrThrow())
                assertEquals(1L, accepted.acceptedSequence)
                assertEquals("cara", accepted.acceptedCandidateId)
                assertTrue(repository.committed(initial.id, 1, "0".repeat(64)).isFailure)
                repository.committed(initial.id, 1, accepted.acceptedValueSha256).getOrThrow()
                assertTrue(repository.accept(recoveryProposal(initial, CanvasRecoveryBallot(7, "cara"), 1, "different")).isFailure)
            }
        }

    @Test
    fun `terminal compaction retains permanent promises without consuming active checkpoint capacity`() =
        runBlocking {
            withRecoveryDatabase {
                repeat(65) { index ->
                    val initial = recoveryInitialRow("finished-$index", terminal = true)
                    repository.create(initial).getOrThrow()
                    repository.committed(initial.id, 0, initial.acceptedValueSha256, CanvasRecoveryStatus.TERMINAL).getOrThrow()
                    val value = NearbyCrashRecoveryCodec.value(initial.acceptedValueJson)
                    val storage = CanvasStorageRepository(database.canvasSavedWorkDao(), BackgroundExecutor(Dispatchers.Default, {}))
                    val members = NearbyCrashRecoveryCodec.configuration(initial.configurationJson).members
                    storage
                        .save(
                            CanvasSavedWork(
                                value.document.id,
                                "Accepted archive",
                                CanvasSavedWorkKind.HUDDLE,
                                "alice",
                                members,
                                CanvasDocumentCodec.encode(value.document),
                                0,
                                0,
                            ),
                        ).getOrThrow()
                    assertEquals(
                        value.document,
                        CanvasDocumentCodec.decode(assertNotNull(storage.get(value.document.id).getOrThrow()).documentJson),
                    )
                    assertTrue(repository.compact(initial.id, "0".repeat(64)).isFailure)
                    repository.compact(initial.id, initial.acceptedValueSha256).getOrThrow()
                }
                assertEquals(0, database.canvasRecoveryCheckpointDao().count())
                restart()
                val tombstone = assertNotNull(repository.get("finished-0").getOrThrow())
                assertEquals(CanvasRecoveryStatus.TERMINAL, tombstone.status)
                assertTrue(tombstone.acceptedValueJson.isEmpty())
                assertTrue(repository.promise(tombstone.id, tombstone.configurationSha256, CanvasRecoveryBallot(99, "bob")).isFailure)
                assertTrue(repository.create(recoveryInitialRow("finished-0")).isFailure)
                assertFalse(tombstone.configurationJson.contains("credential"))
            }
        }

    @Test
    fun `two speculative adoptions retain exact source chain across reopening and archive it only after commitment`() =
        runBlocking {
            withRecoveryDatabase {
                val base = recoveryGameDocument()
                val initial = recoveryDocumentRow(base)
                repository.create(initial).getOrThrow()
                repository.committed(initial.id, 0, initial.acceptedValueSha256).getOrThrow()
                val members = NearbyCrashRecoveryCodec.configuration(initial.configurationJson).members
                archive().salvage(NearbyCrashRecoveryCodec.value(initial.acceptedValueJson), members)
                val speculative = recoverySpeculativeValue(initial)
                val first = adoptionValue(speculative, "candidate-b", "bob")
                repository.accept(recoveryValueProposal(initial, CanvasRecoveryBallot(1, "bob"), 1, first)).getOrThrow()
                restart()
                val retainedFirst = NearbyCrashRecoveryCodec.value(assertNotNull(repository.get(initial.id).getOrThrow()).acceptedValueJson)
                val second = adoptionValue(retainedFirst, "candidate-c", "cara")
                repository.accept(recoveryValueProposal(initial, CanvasRecoveryBallot(2, "cara"), 2, second)).getOrThrow()
                restart()
                val accepted = assertNotNull(repository.get(initial.id).getOrThrow())
                val restored = NearbyCrashRecoveryCodec.value(accepted.acceptedValueJson)
                assertEquals(listOf(first.document, speculative.document), pendingRecoverySources(restored).map { it.document })
                assertEquals(base, savedDocument("canvas"))
                assertEquals(null, storage().get("candidate-b").getOrThrow())
                repository.committed(initial.id, accepted.acceptedSequence, accepted.acceptedValueSha256).getOrThrow()
                restart()
                val chosen = NearbyCrashRecoveryCodec.value(assertNotNull(repository.get(initial.id).getOrThrow()).committedValueJson)
                archive().salvage(chosen, members)
                assertEquals(speculative.document, savedDocument("canvas"))
                assertEquals(first.document, savedDocument("candidate-b"))
                assertEquals(second.document, savedDocument("candidate-c"))
            }
        }

    @Test
    fun `a failed speculative adoption cannot poison a later quorum choosing the older canonical source`() =
        runBlocking {
            withRecoveryDatabase {
                val base = recoveryGameDocument()
                val initial = recoveryDocumentRow(base)
                repository.create(initial).getOrThrow()
                repository.committed(initial.id, 0, initial.acceptedValueSha256).getOrThrow()
                val members = NearbyCrashRecoveryCodec.configuration(initial.configurationJson).members
                archive().salvage(NearbyCrashRecoveryCodec.value(initial.acceptedValueJson), members)
                val failed = adoptionValue(recoverySpeculativeValue(initial), "failed-b", "bob")
                repository.accept(recoveryValueProposal(initial, CanvasRecoveryBallot(1, "bob"), 1, failed)).getOrThrow()
                restart()
                assertEquals(base, savedDocument("canvas"))
                val valid = adoptionValue(NearbyCrashRecoveryCodec.value(initial.acceptedValueJson), "chosen-c", "cara")
                val accepted = repository.accept(recoveryValueProposal(initial, CanvasRecoveryBallot(2, "cara"), 2, valid)).getOrThrow()
                repository.committed(initial.id, accepted.acceptedSequence, accepted.acceptedValueSha256).getOrThrow()
                restart()
                val chosen = NearbyCrashRecoveryCodec.value(assertNotNull(repository.get(initial.id).getOrThrow()).committedValueJson)
                archive().salvage(chosen, members)
                assertEquals(base, savedDocument("canvas"))
                assertEquals(valid.document, savedDocument("chosen-c"))
                assertEquals(null, storage().get("failed-b").getOrThrow())
            }
        }

    @Test
    fun `a full active row is not compacted and a commit cannot invent a terminal decision`() =
        runBlocking {
            withRecoveryDatabase {
                val initial = recoveryInitialRow()
                repository.create(initial).getOrThrow()
                assertTrue(repository.committed(initial.id, 0, initial.acceptedValueSha256, CanvasRecoveryStatus.TERMINAL).isFailure)
                repository.committed(initial.id, 0, initial.acceptedValueSha256).getOrThrow()
                assertTrue(repository.compact(initial.id, initial.acceptedValueSha256).isFailure)
                repository.fence(initial.id).getOrThrow()
                restart()
                val restored = assertNotNull(repository.get(initial.id).getOrThrow())
                assertEquals(CanvasRecoveryStatus.FENCED, restored.status)
                assertEquals(initial.acceptedValueSha256, restored.committedValueSha256)
                assertEquals(initial.acceptedValueJson, restored.committedValueJson)
            }
        }
}

private class RecoveryDatabase {
    private val directory = Files.createTempDirectory("huddle-recovery-votes")
    private val path = directory.resolve("canvas.db")
    var database = open()
        private set
    var repository = repository()
        private set

    fun restart() {
        database.close()
        database = open()
        repository = repository()
    }

    fun close() {
        database.close()
        Files.walk(directory).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach { it.deleteExisting() } }
    }

    fun storage() = CanvasStorageRepository(database.canvasSavedWorkDao(), BackgroundExecutor(Dispatchers.Default, {}))

    fun archive() = NearbyRecoveryArchive(storage(), null, { PeerProfile("alice", "Alice") })

    suspend fun savedDocument(id: String): CanvasDocument =
        CanvasDocumentCodec.decode(assertNotNull(storage().get(id).getOrThrow()).documentJson)

    private fun open(): AppDatabase =
        Room
            .databaseBuilder<AppDatabase>(name = path.toString())
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.Default)
            .build()

    private fun repository() =
        CanvasRecoveryCheckpointRepository(
            database.canvasRecoveryCheckpointDao(),
            BackgroundExecutor(
                Dispatchers.Default,
                {
                },
            ),
        )
}

private suspend fun withRecoveryDatabase(action: suspend RecoveryDatabase.() -> Unit) {
    val fixture = RecoveryDatabase()
    try {
        fixture.action()
    } finally {
        fixture.close()
    }
}

private fun recoveryInitialRow(
    id: String = "group",
    terminal: Boolean = false,
): CanvasRecoveryCheckpoint {
    val configuration =
        NearbyCrashRecoveryConfiguration(
            id,
            "canvas",
            listOf(Participant("alice", "Alice"), Participant("bob", "Bob"), Participant("cara", "Cara")),
        )
    val configurationJson = NearbyCrashRecoveryCodec.configuration(configuration)
    val value =
        NearbyCrashRecoveryValue(
            CanvasDocument("canvas"),
            "alice",
            "initial",
            "alice",
            terminal = if (terminal) NearbyCrashRecoveryTerminal(NearbyCrashRecoveryTerminalKind.ENDED) else null,
        )
    val encoded = NearbyCrashRecoveryCodec.value(value)
    return CanvasRecoveryCheckpoint(
        id,
        "alice",
        configurationJson,
        canvasSha256(configurationJson.encodeToByteArray()),
        0,
        "alice",
        0,
        "alice",
        0,
        encoded,
        canvasSha256(encoded.encodeToByteArray()),
        updatedAtEpochMillis = 0,
    )
}

private fun recoveryProposal(
    initial: CanvasRecoveryCheckpoint,
    ballot: CanvasRecoveryBallot,
    sequence: Long,
    operationId: String = "adopted",
): CanvasRecoveryAcceptance {
    val value =
        NearbyCrashRecoveryCodec.value(initial.acceptedValueJson).copy(
            leaderProfileId = ballot.candidateId,
            actorId = ballot.candidateId,
            operationId = operationId,
        )
    val encoded = NearbyCrashRecoveryCodec.value(value)
    return CanvasRecoveryAcceptance(
        initial.id,
        initial.configurationSha256,
        ballot,
        sequence,
        initial.acceptedValueSha256,
        encoded,
        canvasSha256(encoded.encodeToByteArray()),
        if (ballot.round == 0L) CanvasRecoveryAcceptanceKind.APPEND else CanvasRecoveryAcceptanceKind.ADOPT,
    )
}

private fun recoveryGameDocument(): CanvasDocument =
    CanvasDocument(
        "canvas",
        revision = 7,
        generation = 2,
        elements =
            listOf(
                CanvasElement(
                    "game",
                    "alice",
                    CanvasBounds(0.0, 0.0, 200.0, 160.0),
                    CanvasContent.Widget(CanvasConnectFour(listOf("alice", "bob"), listOf(0, 1, 0, 1))),
                    version = 7,
                ),
                CanvasElement(
                    "shared-note",
                    "bob",
                    CanvasBounds(200.0, 0.0, 200.0, 100.0),
                    CanvasContent.Note("Canonical content"),
                    version = 4,
                    zIndex = 1,
                ),
            ),
    )

private fun recoveryDocumentRow(document: CanvasDocument): CanvasRecoveryCheckpoint {
    val initial = recoveryInitialRow()
    val value = NearbyCrashRecoveryCodec.value(initial.acceptedValueJson).copy(document = document)
    val encoded = NearbyCrashRecoveryCodec.value(value)
    return initial.copy(acceptedValueJson = encoded, acceptedValueSha256 = canvasSha256(encoded.encodeToByteArray()))
}

private fun recoverySpeculativeValue(initial: CanvasRecoveryCheckpoint): NearbyCrashRecoveryValue {
    val source = NearbyCrashRecoveryCodec.value(initial.acceptedValueJson)
    val extra =
        CanvasElement("minority-only", "alice", CanvasBounds(0.0, 200.0, 120.0, 80.0), CanvasContent.Note("Unconfirmed"), version = 8)
    return source.copy(document = source.document.copy(revision = 8, elements = source.document.elements + extra))
}

private fun recoveryValueProposal(
    initial: CanvasRecoveryCheckpoint,
    ballot: CanvasRecoveryBallot,
    sequence: Long,
    value: NearbyCrashRecoveryValue,
): CanvasRecoveryAcceptance {
    val encoded = NearbyCrashRecoveryCodec.value(value)
    return CanvasRecoveryAcceptance(
        initial.id,
        initial.configurationSha256,
        ballot,
        sequence,
        initial.acceptedValueSha256,
        encoded,
        canvasSha256(encoded.encodeToByteArray()),
        CanvasRecoveryAcceptanceKind.ADOPT,
    )
}
