package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Tracks activity-scoped transfer progress for the bounded canonical confirmation wait. */
internal class NearbyCanvasProgress(
    private val operations: Mutex,
    private val clock: () -> Long,
    private val closed: () -> Boolean,
    private val isActivityEndpoint: (String) -> Boolean,
    private val documentId: () -> String,
    private val client: () -> NearbyClientActivity?,
    private val recoveryProgress: () -> Long,
) {
    private val lastCanvasTransferProgress = MutableStateFlow(0L)

    fun confirmationProgress(): Long = maxOf(lastCanvasTransferProgress.value, recoveryProgress())

    suspend fun frameDelivered(
        endpoint: String,
        message: NearbyMessage,
    ) {
        if (message is CanvasWireMessage) {
            operations.withLock {
                if (!closed() && isActivityEndpoint(endpoint) && message.activityId == documentId()) {
                    lastCanvasTransferProgress.value = clock()
                }
            }
        }
    }

    /** Extends only a bounded confirmation wait; a live link is never a vote or edit authorization. */
    fun frameReceived(endpoint: String) {
        val admittedHost = client()?.let { it.hostEndpoint == endpoint && it.credential.isNotEmpty() } == true
        if (admittedHost) lastCanvasTransferProgress.value = clock()
    }
}
