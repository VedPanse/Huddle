package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.local.entity.CanvasRecoveryCheckpointEntity
import com.kotlinfoundation.koko.data.source.nearby.RecoveryCommit
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPrepare
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NearbyCrashRecoveryFailureTest {
    @Test
    fun `local accept failure before or after actual durable upsert repairs its term without leaking the round`() =
        runTest {
            for (afterUpsert in listOf(false, true)) {
                val room = CrashRecoveryTestRoom(this)
                try {
                    room.open()
                    val dao = room.stores.getValue(room.host.id).votes
                    val group = assertNotNull(room.host.repository.recoveryState.value.groupId)
                    var failOnce = true
                    val inject: suspend (CanvasRecoveryCheckpointEntity) -> Unit = { row ->
                        if (failOnce && row.acceptedSequence > row.committedSequence) {
                            failOnce = false
                            error("Injected local accept failure.")
                        }
                    }
                    if (afterUpsert) dao.afterWrite = inject else dao.beforeWrite = inject
                    val failed = async { room.host.repository.submitCanvasConfirmed(note("uncertain-local", room.host.id)) }
                    runCurrent()
                    assertTrue(failed.await().isFailure)
                    room.settle(2_100)
                    assertTrue(
                        dao.rows.value
                            .getValue(group)
                            .promisedRound > 0,
                        room.errors(),
                    )
                    assertTrue(room.host.repository.canvasState.value.ready, room.errors())
                    assertEquals(
                        afterUpsert,
                        room.host.repository.canvasState.value.document.elements
                            .any { it.id == "uncertain-local" },
                    )
                    val next = async { room.host.repository.submitCanvasConfirmed(note("after-repair", room.host.id)) }
                    runCurrent()
                    assertTrue(next.await().isSuccess, room.errors())
                } finally {
                    room.close()
                }
            }
        }

    @Test
    fun `durable promise followed by IO error reloads the actual term and successfully retries election`() =
        runTest {
            val room = CrashRecoveryTestRoom(this)
            try {
                room.open()
                val candidate = room.guests.first()
                val dao = room.stores.getValue(candidate.id).votes
                var failOnce = true
                dao.afterWrite = { row ->
                    if (failOnce && row.promisedRound > 0) {
                        failOnce = false
                        error("Injected error after durable promise.")
                    }
                }
                room.isolateHost()
                room.settle(9_100)
                assertTrue(candidate.repository.state.value.isHost, room.errors())
                assertTrue(candidate.repository.canvasState.value.ready, room.errors())
                assertTrue(
                    dao.rows.value.values
                        .any { it.promisedRound > 1 },
                )
            } finally {
                room.close()
            }
        }

    @Test
    fun `followers with delayed commits and healthy heartbeats do not start competing elections`() =
        runTest {
            val room = CrashRecoveryTestRoom(this)
            try {
                room.open()
                val before = room.network.packets.size
                room.network.packetDelivery = { it.message !is RecoveryCommit }
                val edit = async { room.host.repository.submitCanvasConfirmed(note("delayed-commit", room.host.id)) }
                runCurrent()
                edit.await().getOrThrow()
                room.settle(5_100)
                assertTrue(room.host.repository.state.value.isHost)
                assertFalse(
                    room.network.packets
                        .drop(before)
                        .any { it.message is RecoveryPrepare },
                    room.errors(),
                )
                assertTrue(room.guests.all { it.repository.canvasState.value.ready }, room.errors())
                assertTrue(
                    room.guests.all {
                        it.repository.canvasState.value.document.elements.any { element ->
                            element.id == "delayed-commit"
                        }
                    },
                )
            } finally {
                room.close()
            }
        }
}
