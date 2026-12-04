package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration.Companion.milliseconds

internal data class CanvasMaintenanceContext(
    val room: CanvasRoomContext,
    val authority: CanvasHost?,
    val editingReady: Boolean,
)

/** Owns accepted host projection and its on-demand expiry clock under the bridge's session mutex. */
internal class CanvasRoomMaintenance(
    private val scope: CoroutineScope,
    private val mutex: Mutex,
    private val read: () -> CanvasMaintenanceContext,
    private val markDocumentReady: () -> Unit,
    private val state: MutableStateFlow<CanvasLiveState>,
    private val transients: CanvasRoomTransients,
    private val media: CanvasRoomMedia,
    private val games: CanvasRoomGames,
    private val broadcast: suspend (CanvasWireMessage) -> Unit,
    private val nowMillis: () -> Long,
) {
    private var job: Job? = null

    fun ensure() {
        if (job?.isActive == true) return
        job =
            scope.launch {
                while (true) {
                    val wait =
                        mutex.withLock {
                            if (read().room.activityId.isEmpty() || !needsTicks()) return@launch
                            minOf(TICK_INTERVAL_MILLIS, transients.nextInkExpiryAtMillis?.minus(nowMillis()) ?: TICK_INTERVAL_MILLIS)
                                .coerceAtLeast(1)
                        }
                    delay(wait.milliseconds)
                    mutex.withLock { tick() }
                }
            }
    }

    fun clear() {
        job?.cancel()
        job = null
    }

    fun refreshHost() {
        val context = read()
        context.authority?.let { authority ->
            markDocumentReady()
            state.value =
                state.value.copy(
                    document = authority.document,
                    leases = authority.leases(nowMillis()).associate { it.elementId to it.actorId },
                    canUndo = authority.canUndo(context.room.selfId),
                    canRedo = authority.canRedo(context.room.selfId),
                    ready = context.editingReady,
                    error = null,
                )
        }
    }

    private fun needsTicks(): Boolean {
        val activeLeases = read().authority != null && state.value.leases.isNotEmpty()
        return games.hasDrawingGames || activeLeases || transients.hasRemoteActivity || media.files.hasPending
    }

    private suspend fun tick() {
        val now = nowMillis()
        transients.expire(now)
        media.files.tick()
        val context = read()
        context.authority?.let { authority ->
            val leases = authority.leases(now).associate { it.elementId to it.actorId }
            if (leases != state.value.leases) {
                state.value = state.value.copy(leases = leases)
                broadcast(CanvasLeaseResponse(context.room.activityId, leases))
            }
            games.tick(now)
        }
    }
}

private const val TICK_INTERVAL_MILLIS = 1_000L
