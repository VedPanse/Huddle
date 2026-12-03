package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPropose
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NearbyCrashRecoveryAdmissionFailureTest {
    @Test
    fun `explicit canvas revocation closes old quorum and permanently excludes the removed process`() =
        runTest {
            val room = CrashRecoveryTestRoom(this)
            try {
                room.open()
                val removed = room.guests.last()
                val oldGroup = room.host.repository.recoveryState.value.groupId
                val revoke = async { room.host.repository.removeInvitee(removed.id) }
                runCurrent()
                room.settle(200)
                revoke.await().getOrThrow()
                assertTrue(room.host.repository.canvasState.value.ready, room.errors())
                assertEquals(RoomConnectionStatus.IDLE, removed.repository.state.value.status)
                assertFalse(removed.repository.canvasState.value.ready)
                assertTrue(room.host.repository.recoveryState.value.groupId != oldGroup)
                assertTrue(removed.repository.submitCanvas(note("revoked", removed.id)).isFailure)
                val edit =
                    async {
                        room.guests
                            .first()
                            .repository
                            .submitCanvasConfirmed(note("remaining-member", room.guests.first().id))
                    }
                runCurrent()
                edit.await().getOrThrow()
                room.settle()
                assertTrue(
                    room.host.repository.canvasState.value.document.elements
                        .any { it.id == "remaining-member" },
                )
            } finally {
                room.close()
            }
        }

    @Test
    fun `failed speculative host repair leaves canonical archive intact before a different majority chooses its older source`() =
        runTest {
            val room = CrashRecoveryTestRoom(this)
            try {
                room.open()
                val original = room.host.repository.canvasState.value.document
                val work = room.stores.getValue(room.host.id).work
                val executor = BackgroundExecutor(StandardTestDispatcher(testScheduler), {})
                val storage = CanvasStorageRepository(work, executor) { testScheduler.currentTime }
                val members = room.nodes.map { Participant(it.id, it.endpoint) }
                storage
                    .save(
                        CanvasSavedWork(
                            original.id,
                            "Canonical",
                            CanvasSavedWorkKind.HUDDLE,
                            room.host.id,
                            members,
                            CanvasDocumentCodec.encode(original),
                            0,
                            testScheduler.currentTime,
                        ),
                    ).getOrThrow()
                room.network.packetDelivery = { !(it.from == room.host.endpoint && it.message is RecoveryPropose) }
                val ambiguous = async { room.host.repository.submitCanvasConfirmed(note("never-chosen", room.host.id)) }
                runCurrent()
                room.settle(13_100)
                assertTrue(ambiguous.await().isFailure)
                val accepted =
                    room.stores
                        .getValue(room.host.id)
                        .votes.rows.value.values
                        .single()
                assertTrue(accepted.acceptedRound > 0, room.errors())
                assertTrue(accepted.acceptedValueJson.contains("pending_sources"))
                assertEquals(original, CanvasDocumentCodec.decode(assertNotNull(storage.get(original.id).getOrThrow()).documentJson))
                room.host.repository.close()
                runCurrent()
                room.settle(7_100)
                val recovered =
                    room.guests
                        .first()
                        .repository.canvasState.value.document
                assertTrue(
                    room.guests
                        .first()
                        .repository.state.value.isHost,
                    room.errors(),
                )
                assertFalse(recovered.elements.any { it.id == "never-chosen" })
                assertEquals(original.elements, recovered.elements)
            } finally {
                room.close()
            }
        }
}
