package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.source.local.dao.CanvasAssetDao
import com.kotlinfoundation.koko.data.source.local.entity.CanvasAssetEntity
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.ownedCanvasAssetBytes
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent

/** Real encoded bridge messages with explicit link loss and stable-identity endpoint replacement. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class CanvasFileNetwork(
    private val scope: TestScope,
) {
    var hostEndpoint = "host-a"
        private set
    var guestEndpoint = "guest-a"
        private set
    val sent = mutableListOf<FileEnvelope>()
    private val packets = ArrayDeque<FileEnvelope>()
    var rewrite: (CanvasWireMessage) -> CanvasWireMessage = { it }
    private val hostDao = FileAssetDao()
    val guestDao = FileAssetDao()
    val hostAssets = repository(hostDao)
    val guestAssets = repository(guestDao)
    val host = bridge(true, hostAssets)
    val guest = bridge(false, guestAssets)

    suspend fun start() {
        configure()
        host.admitted(guestEndpoint)
        deliver()
    }

    suspend fun share(asset: CanvasAsset) {
        host.registerAsset(asset)
        host.submit(CanvasCommand.Add(fileCard(asset)))
        deliver()
    }

    suspend fun reconnect() {
        hostEndpoint = "host-b"
        guestEndpoint = "guest-b"
        configure()
        host.admitted(guestEndpoint)
    }

    suspend fun disconnect(revoked: Boolean = false) {
        host.disconnected(guestEndpoint, revoked)
        guest.disconnected(hostEndpoint, revoked)
        host.configureHost("files", HOST, emptyMap(), host.state.value.document)
        packets.clear()
    }

    suspend fun deliver(until: () -> Boolean = { false }) {
        repeat(10_000) {
            if (until()) return
            val envelope = packets.removeFirstOrNull()
            if (envelope != null) {
                val destination =
                    when (envelope.to) {
                        hostEndpoint -> host
                        guestEndpoint -> guest
                        else -> null
                    }
                destination?.receive(envelope.from, rewrite(envelope.packet))
            } else {
                scope.runCurrent()
                if (packets.isEmpty()) {
                    scope.advanceTimeBy(3)
                    scope.runCurrent()
                    if (packets.isEmpty()) return
                }
            }
        }
        error("The bounded file protocol did not settle.")
    }

    private suspend fun configure() {
        host.configureHost("files", HOST, mapOf(guestEndpoint to GUEST), host.state.value.document)
        guest.configureClient("files", GUEST.id, hostEndpoint, guest.state.value.document, HOST.id)
    }

    private fun repository(dao: CanvasAssetDao): CanvasAssetRepository =
        CanvasAssetRepository(dao, BackgroundExecutor(StandardTestDispatcher(scope.testScheduler), reportError = {}))

    private fun bridge(
        isHost: Boolean,
        assets: CanvasAssetRepository,
    ): CanvasRoomBridge =
        CanvasRoomBridge(
            scope.backgroundScope,
            { to, message ->
                val encoded = NearbyProtocol.encode(message)
                val from = if (isHost) hostEndpoint else guestEndpoint
                val envelope = FileEnvelope(from, to, NearbyProtocol.decode(encoded) as CanvasWireMessage, encoded.size)
                packets.addLast(envelope)
                sent += envelope
            },
            assets,
            nowMillis = { 1_000 + scope.testScheduler.currentTime },
        )

    companion object {
        val HOST = Participant("host-person", "Host")
        val GUEST = Participant("guest-person", "Guest")

        fun asset(size: Int = 64 * 1024): CanvasAsset {
            val bytes = ByteArray(size) { (it % 251).toByte() }
            val hash = canvasSha256(bytes)
            return CanvasAsset(
                "asset-$hash",
                "shared.bin",
                "application/octet-stream",
                0,
                0,
                hash,
                ownedCanvasAssetBytes(bytes),
                CanvasAssetKind.FILE,
            )
        }

        fun fileCard(asset: CanvasAsset): CanvasElement =
            CanvasElement(
                "file-${asset.id}",
                HOST.id,
                CanvasBounds(0.0, 0.0, 240.0, 180.0),
                CanvasContent.FileCard(asset.id, asset.name, asset.mimeType, asset.bytes.size.toLong()),
            )
    }
}

internal data class FileEnvelope(
    val from: String,
    val to: String,
    val packet: CanvasWireMessage,
    val wireBytes: Int,
)

internal class FileAssetDao : CanvasAssetDao {
    private val rows = mutableMapOf<String, CanvasAssetEntity>()
    var blobReads = 0
        private set

    override suspend fun getById(id: String): CanvasAssetEntity? {
        blobReads++
        return rows[id]
    }

    override suspend fun exists(id: String): Boolean = id in rows

    override suspend fun availableIds(
        ids: List<String>,
        kind: String,
    ): List<String> = ids.filter { rows[it]?.kind == kind }

    override suspend fun upsert(entity: CanvasAssetEntity) {
        rows[entity.id] = entity.copy(bytes = entity.bytes.copyOf())
    }

    override suspend fun deleteById(id: String) {
        rows.remove(id)
    }
}
