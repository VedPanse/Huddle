package com.kotlinfoundation.koko.canvas

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.repository.CanvasTransferCheckpointRepository
import com.kotlinfoundation.koko.data.source.local.AppDatabase
import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobAssembler
import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasFileChunkRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasFileRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasFileTransfers
import com.kotlinfoundation.koko.data.source.nearby.CanvasLiveState
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomContext
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomTransfer
import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasTransferScope
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.util.concurrent.Executors

/** Real SQLite plus actual encoded, bounded file messages. Native admission is represented explicitly, never inferred from a link. */
internal class CanvasTransferRestartFixture(
    private val dispatcher: CoroutineDispatcher,
) {
    private val directory = Files.createTempDirectory("huddle-download-restart")
    val path = directory.resolve("canvas.db")
    var database = openTransferDatabase(path.toString())
        private set
    var checkpoints = checkpointRepository(database)
        private set
    private val source = CanvasAssetRepository(FileAssetDao(), executor())
    var downloaded = CanvasAssetRepository(database.canvasAssetDao(), executor())
        private set
    var hostEndpoint = "host-before-restart"
        private set
    var guestEndpoint = "guest-before-restart"
        private set
    private var admitted = true
    private var ownerId = GUEST.id
    private var ancestorIds = emptyList<String>()
    private val queued = ArrayDeque<TransferEnvelope>()
    val requests = mutableListOf<CanvasFileRequest>()
    val offsets = mutableListOf<Int>()
    var lastChunk: CanvasBlobResponse? = null
        private set
    var maximumWireBytes = 0
        private set
    private val hostState = MutableStateFlow(CanvasLiveState(CanvasDocument(ACTIVITY_ID), ready = true))
    var guestState = MutableStateFlow(hostState.value)
        private set
    private val host = fileService(isHost = true)
    var guest = fileService(isHost = false)
        private set
    val scope get() = CanvasTransferScope(GUEST.id, ACTIVITY_ID, ACTIVITY_ID, 0, HOST.id)

    suspend fun start(asset: CanvasAsset) {
        source.storeReceived(asset).getOrThrow()
        val document = CanvasDocument(ACTIVITY_ID, revision = 1, elements = listOf(CanvasFileNetwork.fileCard(asset)))
        hostState.value = CanvasLiveState(document, ready = true)
        guestState.value = CanvasLiveState(document, ready = true)
        host.register(asset)
        guest.synchronize(freshSnapshot = true)
    }

    suspend fun deliver(until: () -> Boolean = { false }) {
        repeat(10_000) {
            if (until()) return
            val envelope = queued.removeFirstOrNull() ?: return
            when (envelope.to) {
                hostEndpoint -> host.receive(envelope.from, envelope.packet)
                guestEndpoint -> guest.receive(envelope.from, envelope.packet)
            }
        }
        error("The bounded persistent file protocol did not settle.")
    }

    /** Abrupt receiver death preserves only Room rows; every request, buffer, nonce and endpoint is replaced. */
    suspend fun restart() {
        host.disconnected(guestEndpoint, revoked = false)
        guest.clear()
        queued.clear()
        database.close()
        database = openTransferDatabase(path.toString())
        checkpoints = checkpointRepository(database)
        downloaded = CanvasAssetRepository(database.canvasAssetDao(), executor())
        admitted = false
        ancestorIds = emptyList()
        hostEndpoint = "host-after-restart"
        guestEndpoint = "guest-after-restart"
        guestState = MutableStateFlow(hostState.value.copy(ready = false, assetTransfers = emptyMap(), availableFileIds = emptySet()))
        guest = fileService(isHost = false)
    }

    suspend fun admit(
        document: CanvasDocument = hostState.value.document,
        owner: String = GUEST.id,
        ancestorDocumentIds: List<String> = emptyList(),
    ) {
        ownerId = owner
        admitted = true
        ancestorIds = ancestorDocumentIds
        hostState.value = hostState.value.copy(document = document)
        guestState.value = guestState.value.copy(document = document, ready = true)
        guest.synchronize(freshSnapshot = true, reconnecting = true)
    }

    fun corruptFirstChunk() {
        BundledSQLiteDriver().open(path.toString()).use { connection ->
            val corrupt =
                connection.prepare("SELECT bytes FROM canvas_transfer_chunk WHERE offset = 0 LIMIT 1").use {
                    check(it.step())
                    it.getBlob(0).also { bytes -> bytes[0] = (bytes[0] + 1).toByte() }
                }
            connection.prepare("UPDATE canvas_transfer_chunk SET bytes = ? WHERE offset = 0").use {
                it.bindBlob(1, corrupt)
                it.step()
            }
        }
    }

    fun close() {
        guest.clear()
        host.clear()
        database.close()
        directory.toFile().deleteRecursively()
    }

    private fun fileService(isHost: Boolean): CanvasFileTransfers {
        val state = if (isHost) hostState else guestState
        val assets = if (isHost) source else downloaded
        return CanvasFileTransfers(
            state,
            {
                CanvasRoomContext(
                    state.value.document.id,
                    if (isHost) HOST.id else ownerId,
                    if (isHost) HOST else Participant(ownerId, "Guest"),
                    if (isHost && admitted) mapOf(guestEndpoint to Participant(ownerId, "Guest")) else emptyMap(),
                    if (!isHost && admitted) hostEndpoint else null,
                    isHost,
                    if (admitted) HOST.id else null,
                    state.value.document.generation,
                    ancestorDocumentIds = ancestorIds,
                )
            },
            assets,
            { 1_000 },
            { to, packet -> emit(isHost, to, packet) },
            { transfer -> queue(isHost, transfer) },
            { asset -> assets.storeReceived(asset).getOrThrow() },
            {},
            if (isHost) null else checkpoints,
        )
    }

    private fun queue(
        isHost: Boolean,
        transfer: CanvasRoomTransfer,
    ) {
        CanvasBlobAssembler.split(transfer.activityId, transfer.kind, transfer.metadata, transfer.bytes).forEach {
            emit(isHost, transfer.endpoint, it)
        }
    }

    private fun emit(
        isHost: Boolean,
        to: String,
        message: CanvasWireMessage,
    ) {
        val bytes = NearbyProtocol.encode(message)
        maximumWireBytes = maxOf(maximumWireBytes, bytes.size)
        val packet = NearbyProtocol.decode(bytes) as CanvasWireMessage
        if (packet is CanvasFileRequest) requests += packet
        if (packet is CanvasFileChunkRequest) offsets += packet.offset
        if (packet is CanvasBlobResponse && packet.kind == "file_chunk") lastChunk = packet
        queued += TransferEnvelope(if (isHost) hostEndpoint else guestEndpoint, to, packet)
    }

    private fun checkpointRepository(database: AppDatabase) =
        CanvasTransferCheckpointRepository(database.canvasTransferCheckpointDao(), database.canvasTransferChunkDao(), executor()) { 1_000 }

    private fun executor() = BackgroundExecutor(dispatcher, reportError = {})

    companion object {
        const val ACTIVITY_ID = "persistent-download"
        val HOST = CanvasFileNetwork.HOST
        val GUEST = CanvasFileNetwork.GUEST
    }
}

private data class TransferEnvelope(
    val from: String,
    val to: String,
    val packet: CanvasWireMessage,
)

private fun openTransferDatabase(path: String): AppDatabase =
    Room
        .databaseBuilder<AppDatabase>(name = path)
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.Default)
        .build()

internal suspend fun withTransferRestartFixture(action: suspend CanvasTransferRestartFixture.() -> Unit) {
    Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { dispatcher ->
        withContext(dispatcher) {
            val fixture = CanvasTransferRestartFixture(dispatcher)
            try {
                fixture.action()
            } finally {
                fixture.close()
            }
        }
    }
}
