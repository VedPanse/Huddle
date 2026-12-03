package com.kotlinfoundation.koko.nearby

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.repository.CanvasHuddleLineageRepository
import com.kotlinfoundation.koko.data.repository.CanvasRecoveryCheckpointRepository
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.repository.CanvasTransferCheckpointRepository
import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.data.source.local.AppDatabase
import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobResponse
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Physical transport is doubled; every feature repository shares its device's real Room database and deterministic IO dispatcher. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class DurableCrashRecoveryTestRoom(
    private val scope: TestScope,
) {
    private val dispatcher = StandardTestDispatcher(scope.testScheduler)
    private val directory = Files.createTempDirectory("huddle-recovery-composition")
    private val stores = mutableMapOf<String, DurableRecoveryStore>()
    private val network =
        GroupNearbyFixture(dispatcher) { transport, profiles, _, executor, id ->
            val store =
                stores.getOrPut(id) {
                    DurableRecoveryStore(directory.resolve("$id.db"), dispatcher) { scope.testScheduler.currentTime }
                }
            NearbyRoomRepository(
                transport,
                profiles,
                dispatcher,
                executor,
                assets = store.assets,
                recoveryCheckpoints = store.recovery,
                canvasStorage = store.storage,
                transferCheckpoints = store.transfers,
                canvasLineages = store.lineages,
                recoveryClock = { scope.testScheduler.currentTime },
            )
        }
    private val nodes = listOf("a", "b", "c").map { network.node(it) }
    val host get() = nodes.first()
    val survivors get() = nodes.drop(1)

    suspend fun open() {
        nodes.forEach { it.discover() }
        scope.runCurrent()
        for (guest in survivors) {
            host.repository.invite(guest.endpoint).getOrThrow()
            scope.runCurrent()
            val invitation = assertNotNull(guest.repository.peopleState.value.invitation)
            guest.repository.acceptInvitation(invitation.id).getOrThrow()
            scope.runCurrent()
        }
        val activity = assertNotNull(host.repository.peopleState.value.activity)
        host.repository.openHostedCanvas(activity.id, survivors.map { it.id }.toSet()).getOrThrow()
        settle()
        assertTrue(nodes.all { it.repository.canvasState.value.ready }, errors())
    }

    fun settle(millis: Long = 100) {
        scope.advanceTimeBy(millis)
        scope.runCurrent()
    }

    fun store(ownerId: String): DurableRecoveryStore = stores.getValue(ownerId)

    /** Stop protocol owners before closing Room so subsequent assertions have no in-memory authority or journal cache. */
    fun stopAndReopen() {
        network.close()
        scope.runCurrent()
        stores.values.forEach { it.reopen() }
    }

    fun errors(): String {
        val states =
            nodes.joinToString { node ->
                val canvas = node.repository.canvasState.value
                "${node.endpoint}: ${node.repository.recoveryState.value}, " +
                    "canvas(id=${canvas.document.id}, revision=${canvas.document.revision}, ready=${canvas.ready}, " +
                    "recovery=${canvas.recoveryMessage}, error=${canvas.error}), people=${node.repository.peopleState.value.error}"
            }
        val packets =
            network.packets.takeLast(16).joinToString { packet ->
                val kind = (packet.message as? CanvasBlobResponse)?.kind ?: packet.message::class.simpleName
                "${packet.from}>${packet.to}:$kind"
            }
        return "$states; recent packets=[$packets]"
    }

    fun close() {
        network.close()
        scope.runCurrent()
        stores.values.forEach { it.database.close() }
        directory.toFile().deleteRecursively()
    }
}

internal class DurableRecoveryStore(
    private val path: Path,
    private val dispatcher: CoroutineDispatcher,
    private val clock: () -> Long,
) {
    private val executor = BackgroundExecutor(dispatcher, reportError = {})
    var database = open()
        private set

    val storage get() = CanvasStorageRepository(database.canvasSavedWorkDao(), executor, clock)
    val assets get() = CanvasAssetRepository(database.canvasAssetDao(), executor)
    val lineages get() = CanvasHuddleLineageRepository(database.canvasHuddleLineageDao(), database.canvasSavedWorkDao(), executor, clock)
    val transfers
        get() =
            CanvasTransferCheckpointRepository(
                database.canvasTransferCheckpointDao(),
                database.canvasTransferChunkDao(),
                executor,
                clock,
            )
    val recovery get() = CanvasRecoveryCheckpointRepository(database.canvasRecoveryCheckpointDao(), executor, clock)

    fun reopen() {
        database.close()
        database = open()
    }

    private fun open(): AppDatabase =
        Room
            .databaseBuilder<AppDatabase>(name = path.toString())
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(dispatcher)
            .build()
}
