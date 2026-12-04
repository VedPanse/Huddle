package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasRecoveryCheckpointRepository
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecovery
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryBinding
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryConfiguration
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryContext
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryValue
import com.kotlinfoundation.koko.data.repository.NearbyDiagnosticEvent
import com.kotlinfoundation.koko.data.repository.NearbyPeerDirectory
import com.kotlinfoundation.koko.data.repository.NearbyRecoveryReadAwaiter
import com.kotlinfoundation.koko.data.repository.install
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryCodec
import com.kotlinfoundation.koko.data.source.nearby.RecoveryGrantAck
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPrepare
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPropose
import com.kotlinfoundation.koko.data.source.nearby.RecoveryReadGrant
import com.kotlinfoundation.koko.data.source.nearby.UnsupportedNearbyTransport
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryBallot
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryCheckpoint
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Late packets cannot revive an old term or tear down the proven channel carrying its successor. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyStaleRecoveryPacketsTest {
    @Test
    fun `a delayed old proposal preserves the newer durable promise and the native connection`() =
        runTest {
            val room = CrashRecoveryTestRoom(this, count = 2)
            try {
                room.open()
                val guest = room.guests.single()
                val oldProposal = room.acceptedProposal(this)
                room.network.send(
                    room.host.endpoint,
                    guest.endpoint,
                    RecoveryPrepare(oldProposal.groupId, "newer-host-promise", oldProposal.round + 1, room.host.id),
                )
                room.settle()
                val votes = room.stores.getValue(guest.id).votes
                val promised = assertNotNull(votes.rows.value[oldProposal.groupId])
                assertEquals(oldProposal.round + 1, promised.promisedRound)
                val disconnects = room.disconnects()

                room.network.send(room.host.endpoint, guest.endpoint, oldProposal.copy(requestId = "late-old-proposal"))
                room.settle()

                assertEquals(promised, votes.rows.value[oldProposal.groupId])
                assertEquals(disconnects, room.disconnects(), room.errors())
            } finally {
                room.close()
            }
        }

    @Test
    fun `a delayed grant acknowledgement cannot disconnect the newly promised host term`() =
        runTest {
            val room = CrashRecoveryTestRoom(this, count = 2)
            try {
                room.open()
                val guest = room.guests.single()
                val group = assertNotNull(room.host.repository.recoveryState.value.groupId)
                val votes = room.stores.getValue(room.host.id).votes
                val old = assertNotNull(votes.rows.value[group])
                val activity = room.host.repository.canvasState.value.document.id
                room.network.send(
                    guest.endpoint,
                    room.host.endpoint,
                    RecoveryPrepare(group, "newer-guest-promise", old.promisedRound + 1, guest.id),
                )
                room.settle()
                val promised = assertNotNull(votes.rows.value[group])
                assertEquals(old.promisedRound + 1, promised.promisedRound)
                val disconnects = room.disconnects()

                room.network.send(
                    guest.endpoint,
                    room.host.endpoint,
                    RecoveryGrantAck(group, activity, old.acceptedRound, old.acceptedCandidateId),
                )
                room.settle()

                assertEquals(promised, votes.rows.value[group])
                assertEquals(disconnects, room.disconnects(), room.errors())
            } finally {
                room.close()
            }
        }

    @Test
    fun `a stale read grant leaves the pending read unfulfilled and the durable promise intact`() =
        runTest {
            val fixture = StaleRecoveryReadFixture(this)
            try {
                fixture.open()
                val row = assertNotNull(fixture.context.row)
                val pending = NearbyRecoveryReadAwaiter()
                fixture.context.reads["old-read-request"] = pending

                fixture.operations.withLock {
                    fixture.recovery.receive(
                        fixture.host,
                        RecoveryReadGrant(
                            fixture.context.configuration.groupId,
                            "old-read-request",
                            row.acceptedRound,
                            row.acceptedCandidateId,
                            row.acceptedSequence,
                            row.acceptedValueSha256,
                            fixture.context.configuration.profileIds
                                .toList(),
                        ),
                    )
                }

                assertFalse(pending.complete.isCompleted)
                assertNull(pending.grant)
                assertEquals(row, fixture.context.row)
                assertEquals(row, fixture.checkpoints.get(row.id).getOrThrow())
                assertEquals(setOf(fixture.host.profile.id), fixture.context.liveBindings)
                assertTrue(fixture.errors.isEmpty())
            } finally {
                fixture.close()
            }
        }

    @Test
    fun `a conflicting proposal for the current accepted term still rejects its native sender`() =
        runTest {
            val room = CrashRecoveryTestRoom(this, count = 2)
            try {
                room.open()
                val guest = room.guests.single()
                val proposal = room.acceptedProposal(this)
                val votes = room.stores.getValue(guest.id).votes
                val accepted = assertNotNull(votes.rows.value[proposal.groupId])
                val disconnects = room.disconnects().getValue(guest.id)
                val conflictingHash = if (proposal.valueSha256 == "0".repeat(64)) "1".repeat(64) else "0".repeat(64)

                room.network.send(
                    room.host.endpoint,
                    guest.endpoint,
                    proposal.copy(requestId = "conflicting-current-proposal", valueSha256 = conflictingHash),
                )
                room.settle()

                assertEquals(accepted, votes.rows.value[proposal.groupId])
                assertTrue(room.disconnects().getValue(guest.id) > disconnects, room.errors())
            } finally {
                room.close()
            }
        }

    private suspend fun CrashRecoveryTestRoom.acceptedProposal(scope: TestScope): RecoveryPropose {
        val submitted = scope.async { host.repository.submitCanvasConfirmed(note("accepted-baseline", host.id)) }
        scope.runCurrent()
        submitted.await().getOrThrow()
        settle()
        return network.packets.last { it.from == host.endpoint && it.message is RecoveryPropose }.message as RecoveryPropose
    }

    private fun CrashRecoveryTestRoom.disconnects(): Map<String, Long> =
        nodes.associate { node ->
            node.id to (node.repository.diagnosticState.value.counters[NearbyDiagnosticEvent.NATIVE_DISCONNECTED] ?: 0L)
        }
}

/** A pending provider read is process-local, so this fixture exposes that boundary without reflection. */
@OptIn(ExperimentalCoroutinesApi::class)
private class StaleRecoveryReadFixture(
    scope: TestScope,
) {
    val operations = Mutex()
    private val dispatcher = StandardTestDispatcher(scope.testScheduler)
    val checkpoints =
        CanvasRecoveryCheckpointRepository(CrashRecoveryVoteDao(), BackgroundExecutor(dispatcher, reportError = {})) {
            scope.testScheduler.currentTime
        }
    val host = NearbyPerson("host-connection", PeerProfile("host", "Host"))
    private val ownProfile = PeerProfile("guest", "Guest")
    private val document = CanvasDocument("stale-read-board")
    val errors = mutableListOf<Throwable>()
    private val binding =
        NearbyCrashRecoveryBinding(
            profile = { ownProfile },
            host = { null },
            client = { null },
            room = { DrawingRoomState() },
            document = { document },
            ancestry = { emptyList() },
            pauseAndDrain = {},
            ready = { _, _ -> },
            resume = {},
            archive = { _, _, _, _ -> },
            activate = {},
            rebind = {},
            beforeReplacement = {},
            ended = {},
            error = errors::add,
        )
    val recovery =
        NearbyCrashRecovery(
            scope.backgroundScope,
            operations,
            NearbyPeerDirectory(UnsupportedNearbyTransport()),
            checkpoints,
            binding,
            { scope.testScheduler.currentTime },
        )
    lateinit var context: NearbyCrashRecoveryContext
        private set

    suspend fun open() {
        val configuration =
            NearbyCrashRecoveryConfiguration(
                "stale-read-group",
                document.id,
                listOf(Participant(ownProfile.id, ownProfile.displayName), Participant(host.profile.id, host.profile.displayName)),
            )
        val encoded = NearbyCrashRecoveryCodec.configuration(configuration)
        val digest = canvasSha256(encoded.encodeToByteArray())
        context =
            NearbyCrashRecoveryContext(
                configuration,
                encoded,
                digest,
                host.endpointId,
                emptyMap(),
                emptyMap(),
                ownProfile.id,
            )
        val value = NearbyCrashRecoveryValue(document, host.profile.id, "accepted-read-baseline", host.profile.id)
        val valueJson = NearbyCrashRecoveryCodec.value(value)
        val valueHash = canvasSha256(valueJson.encodeToByteArray())
        val initial =
            CanvasRecoveryCheckpoint(
                configuration.groupId,
                ownProfile.id,
                encoded,
                digest,
                0,
                host.profile.id,
                0,
                host.profile.id,
                0,
                valueJson,
                valueHash,
                updatedAtEpochMillis = 0,
            )
        checkpoints.create(initial).getOrThrow()
        checkpoints.committed(initial.id, 0, valueHash).getOrThrow()
        context.install(checkpoints.promise(initial.id, digest, CanvasRecoveryBallot(1, ownProfile.id)).getOrThrow())
        context.bindings[host.profile.id] = host.endpointId
        context.liveBindings += host.profile.id
        context.active = true
        context.announced = true
        context.bootstrapReady.complete(Unit)
        context.votingReady.complete(Unit)
        recovery.contexts[configuration.groupId] = context
        recovery.active = context
    }

    fun close() = recovery.close()
}
