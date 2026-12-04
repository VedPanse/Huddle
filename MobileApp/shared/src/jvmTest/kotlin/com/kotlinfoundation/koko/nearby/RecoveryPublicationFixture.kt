package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasRecoveryCheckpointRepository
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecovery
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryBinding
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryConfiguration
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryContext
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryValue
import com.kotlinfoundation.koko.data.repository.NearbyPeerDirectory
import com.kotlinfoundation.koko.data.repository.install
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryCodec
import com.kotlinfoundation.koko.data.source.nearby.UnsupportedNearbyTransport
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryCheckpoint
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperationReceipt
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplicatedEdit
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope

/** Directly controls canonical publication after an actual durable accept/commit; no radio or quorum is faked. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class RecoveryPublicationFixture(
    private val scope: TestScope,
) {
    val operations = Mutex()
    private val dispatcher = StandardTestDispatcher(scope.testScheduler)
    val checkpoints =
        CanvasRecoveryCheckpointRepository(CrashRecoveryVoteDao(), BackgroundExecutor(dispatcher, reportError = {})) {
            scope.testScheduler.currentTime
        }
    var document = CanvasDocument("publication-board")
    var ready = true
    val errors = mutableListOf<Throwable>()
    val pauseEntered = CompletableDeferred<Unit>()
    var allowPause: CompletableDeferred<Unit>? = null
    private val binding =
        NearbyCrashRecoveryBinding(
            profile = { PeerProfile("host", "Host") },
            host = { null },
            client = { null },
            room = { DrawingRoomState() },
            document = { document },
            ancestry = { emptyList() },
            pauseAndDrain = {
                ready = false
                pauseEntered.complete(Unit)
                allowPause?.await()
            },
            ready = { value, _ -> ready = value },
            resume = { ready = true },
            archive = { _, _, _, _ -> },
            activate = { document = it.document },
            rebind = { },
            beforeReplacement = { },
            ended = { },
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
        val config = NearbyCrashRecoveryConfiguration("publication-group", document.id, listOf(Participant("host", "Host")))
        val configJson = NearbyCrashRecoveryCodec.configuration(config)
        val configHash = canvasSha256(configJson.encodeToByteArray())
        context = NearbyCrashRecoveryContext(config, configJson, configHash, null, emptyMap(), emptyMap(), "host")
        val initial = NearbyCrashRecoveryValue(document, "host", "initial-publication", "host")
        val encoded = NearbyCrashRecoveryCodec.value(initial)
        val digest = canvasSha256(encoded.encodeToByteArray())
        val row =
            CanvasRecoveryCheckpoint(
                config.groupId,
                "host",
                configJson,
                configHash,
                0,
                "host",
                0,
                "host",
                0,
                encoded,
                digest,
                updatedAtEpochMillis = 0,
            )
        checkpoints.create(row).getOrThrow()
        context.install(checkpoints.committed(row.id, 0, digest).getOrThrow())
        context.active = true
        context.announced = true
        context.bootstrapReady.complete(Unit)
        context.votingReady.complete(Unit)
        context.committedVoters = setOf("host")
        recovery.contexts[config.groupId] = context
        recovery.active = context
    }

    fun photoEdit(): CanvasReplicatedEdit {
        val photo = CanvasElement("shared-photo", "host", CanvasBounds(0.0, 0.0, 200.0, 100.0), CanvasContent.Photo("photo-bytes"))
        val next = document.copy(revision = document.revision + 1, elements = document.elements + photo)
        return CanvasReplicatedEdit("add-photo", "host", document, next)
    }

    fun publish(edit: CanvasReplicatedEdit): CanvasOperationReceipt {
        document = edit.next
        return CanvasOperationReceipt(edit.operationId, document.generation, document.revision)
    }

    fun close() {
        allowPause?.complete(Unit)
        recovery.close()
    }
}
