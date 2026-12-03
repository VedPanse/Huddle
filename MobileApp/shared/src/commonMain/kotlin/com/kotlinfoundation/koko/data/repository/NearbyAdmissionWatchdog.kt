package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration.Companion.milliseconds

/** Bounds admission waiting under the repository's operation lock, without granting membership. */
internal class NearbyAdmissionWatchdog(
    private val scope: CoroutineScope,
    private val operations: Mutex,
    private val currentClient: () -> NearbyClientActivity?,
    private val discardClient: () -> Unit,
    private val room: MutableStateFlow<DrawingRoomState>,
    private val people: MutableStateFlow<NearbyPeopleState>,
) {
    private var timer: Job? = null

    fun cancel() {
        timer?.cancel()
        timer = null
    }

    fun watch(
        activity: NearbyClientActivity,
        configuringRecovery: Boolean = false,
    ) {
        timer?.cancel()
        timer =
            scope.launch {
                val timeout = if (configuringRecovery) RECOVERY_ADMISSION_TIMEOUT_MILLIS else ADMISSION_TIMEOUT_MILLIS
                delay(timeout.milliseconds)
                operations.withLock {
                    if (currentClient() === activity && activity.awaitingSnapshot) {
                        if (activity.credential.isEmpty()) {
                            discardClient()
                            room.value = DrawingRoomState(error = "The host did not finish admission. Ask for another invitation.")
                        } else {
                            room.update {
                                it.copy(
                                    status = RoomConnectionStatus.DISCONNECTED,
                                    error = "The host did not finish admission. Reconnect to try again.",
                                )
                            }
                        }
                        people.update { it.copy(error = "The host did not finish admission. Ask for another invitation.") }
                    }
                }
            }
    }
}

private const val ADMISSION_TIMEOUT_MILLIS = 20_000L
private const val RECOVERY_ADMISSION_TIMEOUT_MILLIS = 90_000L
