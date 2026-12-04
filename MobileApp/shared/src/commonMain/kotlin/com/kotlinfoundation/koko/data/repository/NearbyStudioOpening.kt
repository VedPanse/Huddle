package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.ActivityPhaseResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity
import com.kotlinfoundation.koko.data.source.nearby.asWireValue
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

/** Seeds and hands off one existing authority; the repository retains its lifetime and operation lock. */
internal class NearbyStudioOpening(
    private val directory: NearbyPeerDirectory,
    private val preparation: NearbyGroupStart,
    private val canvas: CanvasRoomBridge,
    private val changed: () -> Unit,
    private val publish: suspend () -> Unit,
    private val disconnect: suspend (String) -> Unit,
) {
    suspend fun open(
        host: NearbyHostedActivity,
        owner: PeerProfile,
        profileIds: Set<String>,
        initialDocument: CanvasDocument?,
    ) {
        if (host.studio.phase == NearbyActivityPhase.CANVAS) return
        require(profileIds.isNotEmpty() && profileIds == host.studio.profileIds) { "The invited group changed. Choose a huddle again." }
        preparation.prepare(host, owner, initialDocument)
        // Bound each phase delivery to 20 s. After publishing CANVAS, finish consistency work
        // before propagating caller cancellation; snapshot/lease/game IO has its own bounds.
        withContext(NonCancellable) {
            host.studio.open()
            changed()
            val failed = notifyOpening(host)
            failed.forEach { disconnect(it) }
            publish()
            host.endpoints.toList().forEach { canvas.admitted(it) }
        }
    }

    private suspend fun notifyOpening(host: NearbyHostedActivity): List<String> =
        coroutineScope {
            val message = ActivityPhaseResponse(host.id, NearbyActivityPhase.CANVAS.asWireValue())
            // At most seven independent recipients; a slow delivery never spends another guest's deadline.
            // Repository ownership is retained while these children only frame/send immutable phase control.
            host.endpoints
                .toList()
                .map { endpoint ->
                    async {
                        // Defer cleanup until every phase send completes, preserving phase-before-canvas ordering.
                        @Suppress("TooGenericExceptionCaught")
                        try {
                            val delivered =
                                withTimeoutOrNull(PHASE_HANDOFF_MILLIS.milliseconds) {
                                    directory.send(endpoint, message)
                                    true
                                } ?: false
                            endpoint.takeUnless { delivered }
                        } catch (error: Exception) {
                            if (error is CancellationException) throw error
                            endpoint
                        }
                    }
                }.awaitAll()
                .filterNotNull()
        }
}

private const val PHASE_HANDOFF_MILLIS = 20_000L
