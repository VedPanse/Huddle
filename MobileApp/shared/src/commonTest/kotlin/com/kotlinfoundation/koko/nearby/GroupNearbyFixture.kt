package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.data.repository.PeerProfileRepository
import com.kotlinfoundation.koko.data.source.local.dao.CanvasAssetDao
import com.kotlinfoundation.koko.data.source.local.entity.CanvasAssetEntity
import com.kotlinfoundation.koko.data.source.local.entity.PeerProfileEntity
import com.kotlinfoundation.koko.data.source.nearby.ActivityInviteRequest
import com.kotlinfoundation.koko.data.source.nearby.NearbyFramer
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

/** Real framing/repositories with test-owned delivery and persistent local profile/asset fakes. */
internal class GroupNearbyFixture(
    private val dispatcher: CoroutineDispatcher,
) {
    private val nodes = mutableMapOf<String, Node>()
    private val announcements = mutableMapOf<String, ByteArray>()
    private val connections = mutableSetOf<Set<String>>()
    private val inspector = NearbyFramer()
    val packets = mutableListOf<Packet>()
    var inviteDelivery: (suspend (Packet) -> Unit)? = null

    /** Control-packet loss at the native boundary; a lost final page leaves normal framing incomplete. */
    var packetDelivery: ((Packet) -> Boolean)? = null

    fun node(
        endpoint: String,
        profile: FakePeerProfileDao? = null,
    ): Node {
        val profileDao =
            profile ?: FakePeerProfileDao().apply {
                row.value = PeerProfileEntity(id = "person-$endpoint", displayName = endpoint)
            }
        val assets = GroupAssetDao()
        val executor = BackgroundExecutor(dispatcher, reportError = {})
        val assetRepository = CanvasAssetRepository(assets, executor)
        val transport = Transport(endpoint)
        val repository =
            NearbyRoomRepository(transport, PeerProfileRepository(profileDao, executor), dispatcher, executor, assets = assetRepository)
        return Node(endpoint, profileDao, assets, assetRepository, repository, transport).also { nodes[endpoint] = it }
    }

    fun close() {
        nodes.values.toList().forEach { it.repository.close() }
    }

    suspend fun send(
        from: String,
        to: String,
        message: NearbyMessage,
    ) {
        NearbyFramer().split(NearbyProtocol.encode(message)).forEach { nodes.getValue(from).transport.send(to, it) }
    }

    fun invites(): List<Packet> = packets.filter { it.message is ActivityInviteRequest }

    private fun advertise(
        endpoint: String,
        info: ByteArray,
    ) {
        announcements[endpoint] = info.copyOf()
        announcements.filterKeys { it != endpoint }.forEach { (other, announcement) ->
            nodes.getValue(endpoint).transport.emit(NearbyTransportEvent.Found(other, announcement.copyOf()))
            nodes.getValue(other).transport.emit(NearbyTransportEvent.Found(endpoint, info.copyOf()))
        }
    }

    private fun request(
        from: String,
        to: String,
        info: ByteArray,
    ) {
        if (setOf(from, to) !in connections) {
            nodes.getValue(to).transport.emit(NearbyTransportEvent.ConnectionRequested(from, info.copyOf()))
        }
    }

    private fun approve(
        receiver: String,
        initiator: String,
    ) {
        if (!connections.add(setOf(receiver, initiator))) return
        nodes.getValue(receiver).transport.emit(NearbyTransportEvent.Connected(initiator))
        nodes.getValue(initiator).transport.emit(NearbyTransportEvent.Connected(receiver))
    }

    private suspend fun deliver(
        from: String,
        to: String,
        bytes: ByteArray,
    ) {
        check(setOf(from, to) in connections)
        val message = inspector.accept("$from-$to", bytes)?.let(NearbyProtocol::decode)
        val packet = message?.let { Packet(from, to, it) }
        if (packet != null) packets += packet
        if (packet == null || packetDelivery?.invoke(packet) != false) {
            nodes.getValue(to).transport.emit(NearbyTransportEvent.BytesReceived(from, bytes.copyOf()))
        }
        if (message != null) {
            if (message is ActivityInviteRequest) inviteDelivery?.invoke(requireNotNull(packet))
        }
    }

    private fun disconnect(
        first: String,
        second: String,
    ) {
        if (!connections.remove(setOf(first, second))) return
        nodes.getValue(first).transport.emit(NearbyTransportEvent.Disconnected(second))
        nodes.getValue(second).transport.emit(NearbyTransportEvent.Disconnected(first))
    }

    private fun stop(endpoint: String) {
        announcements.remove(endpoint)
        nodes.filterKeys { it != endpoint }.values.forEach { it.transport.emit(NearbyTransportEvent.Lost(endpoint)) }
    }

    private fun release(endpoint: String) {
        connections.filter { endpoint in it }.toList().forEach { connection ->
            disconnect(endpoint, connection.first { it != endpoint })
        }
        stop(endpoint)
    }

    inner class Transport(
        private val endpoint: String,
    ) : NearbyTransport {
        private val callbacks = Channel<NearbyTransportEvent>(256)
        override val events = callbacks.receiveAsFlow()
        override val isSupported = true

        fun emit(event: NearbyTransportEvent) {
            callbacks.trySend(event).getOrThrow()
        }

        override suspend fun start(endpointInfo: ByteArray) = advertise(endpoint, endpointInfo)

        override suspend fun connect(
            endpointId: String,
            endpointInfo: ByteArray,
        ) = request(endpoint, endpointId, endpointInfo)

        override suspend fun approve(endpointId: String) = approve(endpoint, endpointId)

        override suspend fun reject(endpointId: String) = Unit

        override suspend fun send(
            endpointId: String,
            bytes: ByteArray,
        ) = deliver(endpoint, endpointId, bytes)

        override suspend fun disconnect(endpointId: String) = disconnect(endpoint, endpointId)

        override suspend fun stopDiscovery() = stop(endpoint)

        override fun close() = release(endpoint)
    }

    data class Node(
        val endpoint: String,
        val profile: FakePeerProfileDao,
        val assetDao: GroupAssetDao,
        val assets: CanvasAssetRepository,
        val repository: NearbyRoomRepository,
        val transport: Transport,
    ) {
        val id: String get() = requireNotNull(profile.row.value).id

        suspend fun discover() {
            repository.initialize().getOrThrow()
            repository.startDiscovery().getOrThrow()
        }
    }

    data class Packet(
        val from: String,
        val to: String,
        val message: NearbyMessage,
    )
}

internal class GroupAssetDao : CanvasAssetDao {
    private val rows = mutableMapOf<String, CanvasAssetEntity>()
    val reads = mutableListOf<String>()
    var beforeRead: suspend (String) -> Unit = {}

    override suspend fun exists(id: String): Boolean = id in rows

    override suspend fun getById(id: String): CanvasAssetEntity? {
        reads += id
        beforeRead(id)
        return rows[id]
    }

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
