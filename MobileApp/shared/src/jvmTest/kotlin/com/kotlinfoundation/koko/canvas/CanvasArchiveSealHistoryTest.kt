package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.dao.CanvasSavedWorkDao
import com.kotlinfoundation.koko.data.source.local.entity.CanvasSavedWorkEntity
import com.kotlinfoundation.koko.data.source.local.entity.toEntity
import com.kotlinfoundation.koko.data.source.local.entity.toModel
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.presentation.canvas.CanvasCheckpointJournal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CanvasArchiveSealHistoryTest {
    @Test
    fun `a fresh journal seals the exact accepted document with former durable collaborators after reopening`() =
        runTest {
            withArchiveHistoryDatabase {
                storage.save(archiveHistoryWork()).getOrThrow()
                reopen()
                val journal = CanvasCheckpointJournal(backgroundScope, storage, {})
                val latest = archiveHistoryDocument(2)
                val current = listOf(Participant("owner", "Current owner"), Participant("active", "Current active"))
                try {
                    journal.seal(latest) { archiveSealMetadata(current) }.getOrThrow()
                    reopen()
                    val saved = assertNotNull(storage.get(latest.id).getOrThrow())
                    assertEquals(current + Participant("former", "Former collaborator"), saved.participants)
                    assertEquals(latest, CanvasDocumentCodec.decode(saved.documentJson))
                    assertEquals(CanvasDocumentCodec.encode(latest), saved.documentJson)
                    assertEquals(
                        latest.id,
                        storage
                            .groupPage(setOf("owner", "former"))
                            .getOrThrow()
                            .works
                            .single()
                            .id,
                    )
                } finally {
                    journal.close()
                }
            }
        }

    @Test
    fun `sealed historical membership still rejects extra missing wrong-owner or wrong-kind readback`() =
        runTest {
            for (corruption in ArchiveReadbackCorruption.entries) {
                withArchiveHistoryDatabase {
                    storage.save(archiveHistoryWork()).getOrThrow()
                    reopen()
                    val actual = database.canvasSavedWorkDao()
                    val originalRow = assertNotNull(actual.getById("accepted-archive"))
                    val dao = ArchiveReadbackDao(actual, corruption)
                    val tampered = CanvasStorageRepository(dao, BackgroundExecutor(Dispatchers.Default, reportError = {})) { 2_000 }
                    val journal = CanvasCheckpointJournal(backgroundScope, tampered, {})
                    val latest = archiveHistoryDocument(2)
                    val current = listOf(Participant("owner", "Current owner"), Participant("active", "Current active"))
                    try {
                        assertTrue(journal.seal(latest) { archiveSealMetadata(current) }.isFailure, corruption.name)
                        actual.upsert(originalRow)
                        dao.corruption = null
                        journal.seal(latest) { archiveSealMetadata(current) }.getOrThrow()
                        val saved = assertNotNull(storage.get(latest.id).getOrThrow())
                        assertEquals(current + Participant("former", "Former collaborator"), saved.participants)
                        assertEquals(latest, CanvasDocumentCodec.decode(saved.documentJson))
                    } finally {
                        journal.close()
                    }
                }
            }
        }
}

private fun archiveSealMetadata(people: List<Participant>): CanvasCheckpointJournal.Metadata =
    CanvasCheckpointJournal.Metadata(null, "owner", people, 2_000, setOf("accepted-archive"))

private enum class ArchiveReadbackCorruption { EXTRA_PERSON, MISSING_FORMER, WRONG_OWNER, WRONG_KIND }

/** Mutates the real post-write row only; the expected normalization reads genuine previous durable membership. */
private class ArchiveReadbackDao(
    private val actual: CanvasSavedWorkDao,
    var corruption: ArchiveReadbackCorruption?,
) : CanvasSavedWorkDao by actual {
    override suspend fun upsert(entity: CanvasSavedWorkEntity) {
        val work = entity.toModel()
        val corrupted =
            when (corruption) {
                ArchiveReadbackCorruption.EXTRA_PERSON -> {
                    val people = work.participants + Participant("unexpected", "Unexpected")
                    work.copy(participants = people)
                }

                ArchiveReadbackCorruption.MISSING_FORMER -> {
                    work.copy(participants = work.participants.filterNot { it.id == "former" })
                }

                ArchiveReadbackCorruption.WRONG_OWNER -> {
                    work.copy(ownerId = "wrong-owner")
                }

                ArchiveReadbackCorruption.WRONG_KIND -> {
                    work.copy(kind = CanvasSavedWorkKind.DRAFT)
                }

                null -> {
                    work
                }
            }
        actual.upsert(corrupted.toEntity(entity.documentRevision, entity.elementCount))
    }
}
