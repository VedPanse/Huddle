package com.kotlinfoundation.koko.nearby

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kotlinfoundation.koko.canvas.CanvasFileNetwork
import com.kotlinfoundation.koko.canvas.FileAssetDao
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.repository.CanvasTransferCheckpointRepository
import com.kotlinfoundation.koko.data.source.local.AppDatabase
import com.kotlinfoundation.koko.data.source.nearby.CanvasFileChunkRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasFileRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.domain.model.CanvasTransferLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import java.nio.file.Files

/** Encoded production bridges plus a real reopened receiver database; readiness is controlled independently of election messages. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class CanvasDownloadReadyBridgeFixture(
    private val scope: TestScope,
) {
    private val dispatcher = StandardTestDispatcher(scope.testScheduler)
    private val executor = BackgroundExecutor(dispatcher, reportError = {})
    private val directory = Files.createTempDirectory("huddle-ready-download")
    private val path = directory.resolve("canvas.db")
    var database = openDatabase()
        private set
    val downloaded get() = CanvasAssetRepository(database.canvasAssetDao(), executor)
    private val source = CanvasAssetRepository(FileAssetDao(), executor)
    private var clientEndpoint = "client-before"
    private val packets = ArrayDeque<ReadyBridgePacket>()
    val requests = mutableListOf<CanvasFileRequest>()
    val offsets = mutableListOf<Int>()
    val asset = CanvasFileNetwork.asset(3 * CanvasTransferLimits.CHUNK_BYTES + 31)
    val document = CanvasDocument("ready-download", revision = 1, elements = listOf(CanvasFileNetwork.fileCard(asset)))
    private val host = bridge(isHost = true)
    var client = bridge(isHost = false)
        private set
    val receivedBytes
        get() =
            client.state.value.assetTransfers[asset.id]
                ?.receivedBytes ?: 0

    suspend fun open() {
        source.storeReceived(asset).getOrThrow()
        host.configureHost(document.id, CanvasFileNetwork.HOST, mapOf(clientEndpoint to CanvasFileNetwork.GUEST), document)
        host.registerAsset(asset)
        configureClient()
        host.admitted(clientEndpoint)
        deliver()
        check(client.state.value.ready)
    }

    suspend fun restartFencedClient() {
        client.end()
        host.disconnected(clientEndpoint)
        packets.clear()
        database.close()
        database = openDatabase()
        clientEndpoint = "client-after"
        client = bridge(isHost = false)
        host.configureHost(document.id, CanvasFileNetwork.HOST, mapOf(clientEndpoint to CanvasFileNetwork.GUEST), document)
        configureClient()
        client.setRecoveryReady(false)
        host.admitted(clientEndpoint)
    }

    suspend fun deliver(until: () -> Boolean = { false }) {
        repeat(1_000) {
            scope.runCurrent()
            if (until()) return
            val packet = packets.removeFirstOrNull()
            if (packet != null) {
                val receiver = if (packet.to == "host") host else client
                receiver.receive(packet.from, packet.message)
            } else {
                scope.advanceTimeBy(3)
                scope.runCurrent()
                if (packets.isEmpty()) return
            }
        }
        error("The bounded encoded bridge transfer did not settle.")
    }

    suspend fun close() {
        client.end()
        host.end()
        database.close()
        directory.toFile().deleteRecursively()
    }

    private suspend fun configureClient() {
        client.configureClient(document.id, CanvasFileNetwork.GUEST.id, "host", CanvasDocument(document.id), CanvasFileNetwork.HOST.id)
    }

    private fun bridge(isHost: Boolean): CanvasRoomBridge {
        val checkpoints =
            if (isHost) {
                null
            } else {
                CanvasTransferCheckpointRepository(database.canvasTransferCheckpointDao(), database.canvasTransferChunkDao(), executor) {
                    scope.testScheduler.currentTime
                }
            }
        return CanvasRoomBridge(
            scope.backgroundScope,
            { to, message ->
                val packet = NearbyProtocol.decode(NearbyProtocol.encode(message)) as CanvasWireMessage
                if (packet is CanvasFileRequest) requests += packet
                if (packet is CanvasFileChunkRequest) offsets += packet.offset
                packets += ReadyBridgePacket(if (isHost) "host" else clientEndpoint, to, packet)
            },
            if (isHost) source else downloaded,
            checkpoints = checkpoints,
            nowMillis = { scope.testScheduler.currentTime },
        )
    }

    private fun openDatabase(): AppDatabase =
        Room
            .databaseBuilder<AppDatabase>(name = path.toString())
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(dispatcher)
            .build()
}

private data class ReadyBridgePacket(
    val from: String,
    val to: String,
    val message: CanvasWireMessage,
)
