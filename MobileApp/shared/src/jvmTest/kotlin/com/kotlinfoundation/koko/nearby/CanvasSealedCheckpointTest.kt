package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.dao.CanvasSavedWorkDao
import com.kotlinfoundation.koko.data.source.local.entity.CanvasSavedWorkEntity
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.presentation.canvas.CanvasCheckpointJournal
import com.kotlinfoundation.koko.presentation.canvas.CanvasHandoffCheckpoint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CanvasSealedCheckpointTest {
    @Test
    fun `native capture saves the latest source even when no editor observer has recorded it`() =
        runTest {
            val room = HandoffTestRoom(this)
            val storage = CanvasStorageRepository(RuntimeCanvasWorkDao(), BackgroundExecutor(StandardTestDispatcher(testScheduler)))
            val journal = CanvasCheckpointJournal(backgroundScope, storage, {})
            try {
                room.open()
                val stale = room.host.repository.canvasState.value.document
                val oldMetadata =
                    CanvasCheckpointJournal.Metadata(
                        null,
                        room.host.id,
                        room.host.repository.state.value.participants,
                        10,
                        setOf(stale.id),
                    )
                journal.record(stale, CanvasSavedWorkKind.HUDDLE) { oldMetadata }.getOrThrow()
                room.host.repository
                    .submitCanvas(note("not-observed", room.host.id))
                    .getOrThrow()
                runCurrent()
                val expected = room.host.repository.canvasState.value.document
                val barrier =
                    CanvasHandoffCheckpoint(
                        room.host.repository,
                        room.host.repository,
                        journal,
                        { Result.success(Unit) },
                        { 10 },
                        { emptySet() },
                    )
                barrier.flush(expected.id).getOrThrow()
                val saved = assertNotNull(storage.get(expected.id).getOrThrow())
                assertEquals(expected, CanvasDocumentCodec.decode(saved.documentJson))
                assertEquals(room.host.repository.state.value.participants, saved.participants)
                assertEquals(CanvasSavedWorkKind.HUDDLE, saved.kind)
            } finally {
                journal.close()
                room.close()
            }
        }

    @Test
    fun `metadata failure blocks sealing but a new document and an explicit retry remain usable`() =
        runTest {
            val storage = CanvasStorageRepository(RuntimeCanvasWorkDao(), BackgroundExecutor(StandardTestDispatcher(testScheduler)))
            val errors = mutableListOf<Throwable>()
            val journal = CanvasCheckpointJournal(backgroundScope, storage, errors::add)
            val source = CanvasDocument("source")
            try {
                assertTrue(journal.seal(source) { error("Metadata could not be captured.") }.isFailure)
                assertNull(storage.get(source.id).getOrThrow())
                val unrelated = CanvasDocument("unrelated")
                journal.seal(unrelated) { metadata(unrelated.id) }.getOrThrow()
                journal.seal(source) { metadata(source.id) }.getOrThrow()
                assertNotNull(storage.get(unrelated.id).getOrThrow())
                assertNotNull(storage.get(source.id).getOrThrow())
                assertEquals(1, errors.size)
            } finally {
                journal.close()
            }
        }

    @Test
    fun `failed encoding cannot confirm an older signature with the same revision`() =
        runTest {
            val storage = CanvasStorageRepository(RuntimeCanvasWorkDao(), BackgroundExecutor(StandardTestDispatcher(testScheduler)))
            val journal = CanvasCheckpointJournal(backgroundScope, storage, {})
            val previous = CanvasDocument("source", revision = 1)
            try {
                journal.seal(previous) { metadata(previous.id) }.getOrThrow()
                val oversized =
                    previous.copy(
                        elements =
                            List(CanvasLimits.MAX_ELEMENTS) { index ->
                                CanvasElement(
                                    "note-$index",
                                    "owner",
                                    CanvasBounds(0.0, 0.0, 10.0, 10.0),
                                    CanvasContent.Note("n".repeat(CanvasLimits.MAX_TEXT_LENGTH)),
                                    version = 1,
                                )
                            },
                    )
                assertTrue(journal.seal(oversized) { metadata(previous.id) }.isFailure)
                assertEquals(previous, CanvasDocumentCodec.decode(assertNotNull(storage.get(previous.id).getOrThrow()).documentJson))
                journal.seal(previous) { metadata(previous.id) }.getOrThrow()
            } finally {
                journal.close()
            }
        }

    @Test
    fun `checkpoint queue budget failure is explicit and clearing pending work permits retry`() =
        runTest {
            val storage = CanvasStorageRepository(RuntimeCanvasWorkDao(), BackgroundExecutor(StandardTestDispatcher(testScheduler)))
            val journal = CanvasCheckpointJournal(backgroundScope, storage, {})
            try {
                repeat(100) { index ->
                    val document = CanvasDocument("queued-$index")
                    journal.record(document, CanvasSavedWorkKind.HUDDLE) { metadata(document.id) }.getOrThrow()
                }
                val source = CanvasDocument("source")
                assertTrue(journal.seal(source) { metadata(source.id) }.isFailure)
                journal.flush().getOrThrow()
                journal.seal(source) { metadata(source.id) }.getOrThrow()
                assertNotNull(storage.get(source.id).getOrThrow())
            } finally {
                journal.close()
            }
        }

    @Test
    fun `a storage write acknowledgement without the exact readback cannot confirm a sealed checkpoint`() =
        runTest {
            val dao = SealedCheckpointDao()
            val storage = CanvasStorageRepository(dao, BackgroundExecutor(StandardTestDispatcher(testScheduler)))
            val journal = CanvasCheckpointJournal(backgroundScope, storage, {})
            val previous = CanvasDocument("source")
            try {
                journal.seal(previous) { metadata(previous.id) }.getOrThrow()
                dao.discardWrites = true
                val latest = previous.copy(revision = 1)
                assertTrue(journal.seal(latest) { metadata(latest.id) }.isFailure)
                assertEquals(previous, CanvasDocumentCodec.decode(assertNotNull(storage.get(previous.id).getOrThrow()).documentJson))
                dao.discardWrites = false
                journal.seal(latest) { metadata(latest.id) }.getOrThrow()
                assertEquals(latest, CanvasDocumentCodec.decode(assertNotNull(storage.get(latest.id).getOrThrow()).documentJson))
            } finally {
                journal.close()
            }
        }

    @Test
    fun `an older buffered observation cannot replace the pending or durable sealed revision`() =
        runTest {
            val dao = SealedCheckpointDao()
            val storage = CanvasStorageRepository(dao, BackgroundExecutor(StandardTestDispatcher(testScheduler)))
            val journal = CanvasCheckpointJournal(backgroundScope, storage, {})
            val latest = CanvasDocument("source", revision = 5)
            val older = latest.copy(revision = 4)
            try {
                dao.afterWrite = {
                    dao.afterWrite = {}
                    journal.record(older, CanvasSavedWorkKind.HUDDLE) { metadata(older.id) }.getOrThrow()
                }
                journal.seal(latest) { metadata(latest.id) }.getOrThrow()
                journal.record(older, CanvasSavedWorkKind.HUDDLE) { metadata(older.id) }.getOrThrow()
                journal.flush().getOrThrow()
                assertEquals(latest, CanvasDocumentCodec.decode(assertNotNull(storage.get(latest.id).getOrThrow()).documentJson))
                assertTrue(journal.seal(older) { metadata(older.id) }.isFailure)
                journal.seal(latest) { metadata(latest.id) }.getOrThrow()
            } finally {
                journal.close()
            }
        }

    private fun metadata(id: String) =
        CanvasCheckpointJournal.Metadata(
            saved = null,
            ownerId = "owner",
            participants = listOf(Participant("owner", "Owner")),
            time = 10,
            visibleDocumentIds = setOf(id),
        )
}

internal class SealedCheckpointDao(
    private val actual: CanvasSavedWorkDao = RuntimeCanvasWorkDao(),
) : CanvasSavedWorkDao by actual {
    var discardWrites = false
    var failWrites = false
    var afterWrite: suspend () -> Unit = {}

    override suspend fun upsert(entity: CanvasSavedWorkEntity) {
        check(!failWrites) { "Storage is unavailable." }
        if (!discardWrites) actual.upsert(entity)
        afterWrite()
    }
}
