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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.TestDispatcher
import kotlin.time.TimeSource

/** Real framing/repositories with test-owned delivery and persistent local profile/asset fakes. */
internal class GroupNearbyFixture(
    private val dispatcher: CoroutineDispatcher,
    private val repositoryFactory: (
        (NearbyTransport, PeerProfileRepository, CanvasAssetRepository, BackgroundExecutor, String) -> NearbyRoomRepository
    )? = null,
) {
    private val clockOrigin = TimeSource.Monotonic.markNow()

    private fun nowMillis(): Long = (dispatcher as? TestDispatcher)?.scheduler?.currentTime ?: clockOrigin.elapsedNow().inWholeMilliseconds

    private val nodes = mutableMapOf<String, Node>()
    private val announcements = mutableMapOf<String, ByteArray>()
    private val connections = mutableSetOf<Set<String>>()
    private val partitions = mutableSetOf<Set<String>>()
    private val inspector = NearbyFramer()

    private data class BufferedRoute(
        val from: String,
        val to: String,
        val transfer: List<Byte>,
    )

    private val filteredFrames = mutableMapOf<BufferedRoute, MutableList<ByteArray>>()
    val packets = mutableListOf<Packet>()
    val discoveryRefreshes = mutableListOf<String>()
    var inviteDelivery: (suspend (Packet) -> Unit)? = null

    /** Acknowledgement delay after actual logical delivery, without blocking unrelated native messages. */
    var afterDelivery: (suspend (Packet) -> Unit)? = null

    /** Whole application-packet loss is independent of how many physical frames carry that packet. */
    var packetDelivery: ((Packet) -> Boolean)? = null

    /** Models asymmetric native scan callbacks without inventing another radio transport. */
    var discoveryDelivery: ((observer: String, advertised: String) -> Boolean)? = null

    /** A native request may fail or remain pending without delivering a connection callback. */
    var connectionRequest: ((from: String, to: String) -> Boolean)? = null

    /** Optional per-app SDK byte serialization and physical frame cost for slow-link regressions. */
    var maximumNativeSends: Int = 16
    var frameDelay: (suspend (Int) -> Unit)? = null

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
            repositoryFactory?.invoke(
                transport,
                PeerProfileRepository(profileDao, executor),
                assetRepository,
                executor,
                requireNotNull(profileDao.row.value).id,
            )
                ?: NearbyRoomRepository(
                    transport,
                    PeerProfileRepository(profileDao, executor),
                    dispatcher,
                    executor,
                    assets = assetRepository,
                    recoveryClock = ::nowMillis,
                )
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

    fun partition(
        first: String,
        second: String,
    ) {
        partitions += setOf(first, second)
        disconnect(first, second)
    }

    private fun advertise(
        endpoint: String,
        info: ByteArray,
    ) {
        announcements[endpoint] = info.copyOf()
        announcements.filterKeys { it != endpoint }.forEach { (other, announcement) ->
            if (discoveryDelivery?.invoke(endpoint, other) != false) {
                nodes.getValue(endpoint).transport.emit(NearbyTransportEvent.Found(other, announcement.copyOf()))
            }
            if (discoveryDelivery?.invoke(other, endpoint) != false) {
                nodes.getValue(other).transport.emit(NearbyTransportEvent.Found(endpoint, info.copyOf()))
            }
        }
    }

    private fun request(
        from: String,
        to: String,
        info: ByteArray,
    ) {
        if (setOf(from, to) in partitions) return
        if (connectionRequest?.invoke(from, to) == false) return
        if (setOf(from, to) !in connections) {
            nodes.getValue(to).transport.emit(NearbyTransportEvent.ConnectionRequested(from, info.copyOf()))
        }
    }

    private fun approve(
        receiver: String,
        initiator: String,
    ) {
        if (setOf(receiver, initiator) in partitions) return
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
        val route = BufferedRoute(from, to, bytes.slice(4 until 20))
        val abort = bytes.size == NearbyFramer.HEADER_BYTES
        val filter = packetDelivery
        val buffered =
            if (filter != null || route in filteredFrames) {
                filteredFrames.getOrPut(route) { mutableListOf() }.also { it += bytes.copyOf() }
            } else {
                null
            }
        if (abort) filteredFrames.remove(route)
        val packet = message?.let { Packet(from, to, it) }
        if (packet != null) packets += packet
        if (buffered == null) {
            nodes.getValue(to).transport.emit(NearbyTransportEvent.BytesReceived(from, bytes.copyOf()))
        } else if (packet != null) {
            filteredFrames.remove(route)
            if (filter?.invoke(packet) != false) {
                buffered.forEach { frame -> nodes.getValue(to).transport.emit(NearbyTransportEvent.BytesReceived(from, frame)) }
            }
        }
        if (message != null) {
            if (message is ActivityInviteRequest) inviteDelivery?.invoke(requireNotNull(packet))
            afterDelivery?.invoke(requireNotNull(packet))
        }
    }

    private fun disconnect(
        first: String,
        second: String,
    ) {
        if (!connections.remove(setOf(first, second))) return
        filteredFrames.keys.removeAll { (it.from == first && it.to == second) || (it.from == second && it.to == first) }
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
        private val nativeBytes = Mutex()
        private val callbacks = Channel<NearbyTransportEvent>(256)
        override val events = callbacks.receiveAsFlow()
        override val isSupported = true
        override val maximumConcurrentSends: Int get() = maximumNativeSends

        fun emit(event: NearbyTransportEvent) {
            callbacks.trySend(event).getOrThrow()
        }

        override suspend fun start(endpointInfo: ByteArray) = advertise(endpoint, endpointInfo)

        override suspend fun refreshDiscovery() {
            val info = announcements[endpoint] ?: return
            discoveryRefreshes += endpoint
            advertise(endpoint, info)
        }

        override suspend fun connect(
            endpointId: String,
            endpointInfo: ByteArray,
        ) = request(endpoint, endpointId, endpointInfo)

        override suspend fun approve(endpointId: String) = approve(endpoint, endpointId)

        override suspend fun reject(endpointId: String) = Unit

        override suspend fun send(
            endpointId: String,
            bytes: ByteArray,
        ) {
            if (maximumNativeSends == 1) {
                nativeBytes.withLock {
                    frameDelay?.invoke(bytes.size)
                    deliver(endpoint, endpointId, bytes)
                }
            } else {
                frameDelay?.invoke(bytes.size)
                deliver(endpoint, endpointId, bytes)
            }
        }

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
