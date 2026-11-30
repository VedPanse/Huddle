package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.presentation.canvas.CanvasCheckpointJournal
import com.kotlinfoundation.koko.presentation.canvas.CanvasHandoffCheckpoint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CanvasHandoffCheckpointFenceTest {
    @Test
    fun `final barriers reject a source changed during save while early preflight permits live progress`() =
        runTest {
            for (requireUnchanged in listOf(false, true)) {
                val room = HandoffTestRoom(this)
                val dao = SealedCheckpointDao()
                val storage = CanvasStorageRepository(dao, BackgroundExecutor(StandardTestDispatcher(testScheduler)))
                val journal = CanvasCheckpointJournal(backgroundScope, storage, {})
                try {
                    room.open()
                    val before = room.host.repository.canvasState.value.document
                    val barrier =
                        CanvasHandoffCheckpoint(
                            room.host.repository,
                            room.host.repository,
                            journal,
                            { Result.success(Unit) },
                            { 10 },
                            { emptySet() },
                        )
                    dao.afterWrite = {
                        dao.afterWrite = {}
                        room.host.repository
                            .submitCanvas(note("accepted-during-save", room.host.id))
                            .getOrThrow()
                    }
                    val result = barrier.flush(before.id, requireUnchanged)
                    assertEquals(requireUnchanged, result.isFailure)
                    val after = room.host.repository.canvasState.value.document
                    assertTrue(after.revision > before.revision)
                    barrier.flush(after.id, requireUnchanged = true).getOrThrow()
                    val saved = assertNotNull(storage.get(after.id).getOrThrow())
                    assertEquals(after, CanvasDocumentCodec.decode(saved.documentJson))
                } finally {
                    journal.close()
                    room.close()
                }
            }
        }
}
