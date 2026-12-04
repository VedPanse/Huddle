package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.repository.CanvasRecoveryCheckpointRepository
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.data.source.local.dao.CanvasRecoveryCheckpointDao
import com.kotlinfoundation.koko.data.source.local.entity.CanvasRecoveryCheckpointEntity
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryStage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Actual repositories/framing with persistent acceptor doubles; native radio properties are outside this fixture. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class CrashRecoveryTestRoom(
    private val scope: TestScope,
    count: Int = 3,
    private val nativeBytesPerSecond: Int? = null,
    private val nativeFrameOverheadMillis: Long = 0,
) {
    private val dispatcher = StandardTestDispatcher(scope.testScheduler)
    val stores = mutableMapOf<String, CrashRecoveryStores>()
    val network =
        GroupNearbyFixture(dispatcher) { transport, profiles, assets, executor, id ->
            val retained = stores.getOrPut(id) { CrashRecoveryStores() }
            NearbyRoomRepository(
                transport,
                profiles,
                dispatcher,
                executor,
                assets = assets,
                recoveryCheckpoints = CanvasRecoveryCheckpointRepository(retained.votes, executor) { scope.testScheduler.currentTime },
                canvasStorage = CanvasStorageRepository(retained.work, executor) { scope.testScheduler.currentTime },
                canvasClock = { scope.testScheduler.currentTime },
                recoveryClock = { scope.testScheduler.currentTime },
            )
        }.apply {
            nativeBytesPerSecond?.let { rate ->
                maximumNativeSends = 1
                frameDelay = { bytes -> delay(nativeFrameOverheadMillis + (bytes * 1_000L / rate).coerceAtLeast(1)) }
            }
        }
    val nodes = (0 until count).map { network.node(('a'.code + it).toChar().toString()) }
    val host get() = nodes.first()
    val guests get() = nodes.drop(1)

    suspend fun open() {
        nodes.forEach { it.discover() }
        scope.runCurrent()
        if (nativeBytesPerSecond != null) {
            repeat(300) {
                if (nodes.all { it.repository.peopleState.value.people.size == nodes.size - 1 }) return@repeat
                settle(100)
            }
        }
        guests.forEach { guest ->
            host.repository.invite(guest.endpoint).getOrThrow()
            scope.runCurrent()
            guest.repository.acceptInvitation(assertNotNull(guest.repository.peopleState.value.invitation).id).getOrThrow()
            scope.runCurrent()
        }
        if (nativeBytesPerSecond != null) {
            repeat(300) {
                val admitted =
                    nodes.all { it.repository.state.value.status == RoomConnectionStatus.CONNECTED } &&
                        host.repository.state.value.participants.size == nodes.size
                if (!admitted) settle(100)
            }
        }
        assertTrue(nodes.all { it.repository.state.value.status == RoomConnectionStatus.CONNECTED }, errors())
        assertTrue(host.repository.state.value.participants.size == nodes.size, errors())
        val activity = assertNotNull(host.repository.peopleState.value.activity)
        host.repository.openHostedCanvas(activity.id, guests.map { it.id }.toSet()).getOrThrow()
        settle()
        if (nativeBytesPerSecond != null) {
            repeat(300) {
                if (nodes.all(::canvasReady)) return@repeat
                settle(100)
            }
        }
        assertTrue(nodes.all(::canvasReady), errors())
    }

    private fun canvasReady(node: GroupNearbyFixture.Node): Boolean {
        val activity = node.repository.peopleState.value.activity
        val canvas = node.repository.canvasState.value
        return activity?.phase == NearbyActivityPhase.CANVAS && canvas.ready && canvas.document.id == activity.id &&
            node.repository.state.value.status == RoomConnectionStatus.CONNECTED &&
            node.repository.recoveryState.value.stage == NearbyCrashRecoveryStage.ACTIVE
    }

    fun settle(millis: Long = 100) {
        scope.advanceTimeBy(millis)
        scope.runCurrent()
    }

    fun isolateHost() {
        guests.forEach { network.partition(host.endpoint, it.endpoint) }
        scope.runCurrent()
    }

    fun errors(): String =
        nodes.joinToString {
            "${it.endpoint}: ${it.repository.recoveryState.value} / ${it.repository.peopleState.value.error}" +
                " / activity=${it.repository.peopleState.value.activity} canvas=${it.repository.canvasState.value.document.id}" +
                " ready=${it.repository.canvasState.value.ready} room=${it.repository.state.value.status} t=${scope.testScheduler.currentTime}"
        }

    fun close() = network.close()
}

internal class CrashRecoveryStores {
    val votes = CrashRecoveryVoteDao()
    val work = RuntimeCanvasWorkDao()
}

internal class CrashRecoveryVoteDao : CanvasRecoveryCheckpointDao {
    val rows = MutableStateFlow<Map<String, CanvasRecoveryCheckpointEntity>>(emptyMap())
    var failWrites = false
    var beforeWrite: suspend (CanvasRecoveryCheckpointEntity) -> Unit = {}
    var afterWrite: suspend (CanvasRecoveryCheckpointEntity) -> Unit = {}

    override suspend fun getById(id: String): CanvasRecoveryCheckpointEntity? = rows.value[id]

    override fun getByIdFlow(id: String): Flow<CanvasRecoveryCheckpointEntity?> = rows.map { it[id] }

    override fun getAllFlow(): Flow<List<CanvasRecoveryCheckpointEntity>> = rows.map { it.values.toList() }

    override suspend fun getAll(): List<CanvasRecoveryCheckpointEntity> = rows.value.values.toList()

    override suspend fun count(): Int = rows.value.values.count { it.acceptedValueJson.isNotEmpty() }

    override suspend fun retained(
        ownerId: String,
        offset: Int,
    ): CanvasRecoveryCheckpointEntity? =
        rows.value.values
            .filter { it.ownerProfileId == ownerId && it.committedSequence >= 0 && it.committedValueJson.isNotEmpty() }
            .sortedBy { it.id }
            .getOrNull(offset)

    override suspend fun upsert(entity: CanvasRecoveryCheckpointEntity) {
        beforeWrite(entity)
        check(!failWrites) { "The vote could not be stored." }
        rows.value = rows.value + (entity.id to entity)
        afterWrite(entity)
    }

    override suspend fun deleteById(id: String) {
        rows.value = rows.value - id
    }

    override suspend fun delete(entity: CanvasRecoveryCheckpointEntity) = deleteById(entity.id)

    override suspend fun deleteAll() {
        rows.value = emptyMap()
    }
}
