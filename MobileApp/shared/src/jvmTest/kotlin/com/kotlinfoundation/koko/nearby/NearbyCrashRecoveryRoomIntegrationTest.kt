package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryCodec
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Exercises recovery with the same nonnull Room-backed dependencies composed in production. No radio behavior is implied. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyCrashRecoveryRoomIntegrationTest {
    @Test
    fun `majority takeover preserves exact source and recovered archives plus durable lineage with every repository enabled`() =
        runTest {
            val room = DurableCrashRecoveryTestRoom(this)
            try {
                room.open()
                val committed = async { room.host.repository.submitCanvasConfirmed(note("room-backed-note", room.host.id)) }
                runCurrent()
                committed.await().getOrThrow()
                room.settle()
                val original = room.host.repository.canvasState.value.document
                assertTrue(original.elements.any { it.id == "room-backed-note" })
                room.host.repository.close()
                runCurrent()
                room.settle(7_100)

                val successor = room.survivors.first()
                assertTrue(successor.repository.state.value.isHost, room.errors())
                val recovered = successor.repository.canvasState.value.document
                assertNotEquals(original.id, recovered.id)
                assertEquals(original.copy(id = recovered.id), recovered)
                for (survivor in room.survivors) {
                    assertTrue(survivor.repository.canvasState.value.ready, room.errors())
                    assertEquals(recovered, survivor.repository.canvasState.value.document)
                    assertArchives(room.store(survivor.id), survivor.id, successor.id, original, recovered)
                }

                room.stopAndReopen()
                for (survivor in room.survivors) {
                    assertArchives(room.store(survivor.id), survivor.id, successor.id, original, recovered)
                }
            } finally {
                room.close()
            }
        }

    private suspend fun assertArchives(
        store: DurableRecoveryStore,
        ownerId: String,
        hostId: String,
        original: CanvasDocument,
        recovered: CanvasDocument,
    ) {
        val source = assertNotNull(store.storage.get(original.id).getOrThrow())
        val target = assertNotNull(store.storage.get(recovered.id).getOrThrow())
        assertEquals(CanvasSavedWorkKind.HUDDLE, source.kind)
        assertEquals(CanvasSavedWorkKind.HUDDLE, target.kind)
        assertEquals(ownerId, source.ownerId)
        assertEquals(ownerId, target.ownerId)
        assertEquals(original, CanvasDocumentCodec.decode(source.documentJson))
        assertEquals(recovered, CanvasDocumentCodec.decode(target.documentJson))
        assertEquals(setOf("person-a", "person-b", "person-c"), source.participants.map { it.id }.toSet())
        assertEquals(source.participants.map { it.id }.toSet(), target.participants.map { it.id }.toSet())

        val lineage = assertNotNull(store.lineages.get(recovered.id, ownerId).getOrThrow())
        lineage.requireCompatible(recovered)
        assertEquals(hostId, lineage.hostProfileId)
        val ancestor = lineage.ancestors.single()
        assertEquals(original.id, ancestor.documentId)
        assertEquals(original.generation, ancestor.generation)
        assertEquals(original.revision, ancestor.revision)
        assertEquals(canvasSha256(CanvasDocumentCodec.encode(original).encodeToByteArray()), ancestor.checkpointSha256)
        val accepted = store.database.canvasRecoveryCheckpointDao().getAll()
        assertTrue(
            accepted.any { checkpoint ->
                checkpoint.status == "ACTIVE" && checkpoint.committedSequence >= 0 &&
                    NearbyCrashRecoveryCodec.value(checkpoint.committedValueJson).document == recovered
            },
        )
        assertTrue(
            store.database
                .canvasTransferCheckpointDao()
                .getAll()
                .isEmpty(),
        )
    }
}
