package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase

/** Maps admitted membership into canvas authority while the repository holds its operation lock. */
internal class NearbyCanvasConfiguration(
    private val directory: NearbyPeerDirectory,
    private val canvas: CanvasRoomBridge,
) {
    suspend fun configureHost(activity: NearbyHostedActivity): DrawingRoomState {
        val room = activity.roomState
        if (activity.studio.phase == NearbyActivityPhase.CANVAS) {
            canvas.configureHost(
                activity.id,
                room.participants.first(),
                activity.endpoints.associateWith { endpoint ->
                    val profile = requireNotNull(directory[endpoint]).profile
                    Participant(profile.id, profile.displayName)
                },
                CanvasDocument.fromLegacy(room.board, activity.id),
                connectionIds =
                    activity.endpoints
                        .mapNotNull { endpoint ->
                            directory.connectionId(endpoint)?.let { endpoint to it }
                        }.toMap(),
            )
        }
        return room
    }

    suspend fun configureClient(
        activity: NearbyClientActivity,
        selfId: String,
        room: DrawingRoomState,
    ) {
        canvas.configureClient(
            activity.id,
            selfId,
            activity.hostEndpoint,
            CanvasDocument.fromLegacy(room.board, activity.id),
            hostProfileId = activity.hostProfileId,
            connectionId = directory.connectionId(activity.hostEndpoint) ?: 0L,
        )
        canvas.requestSnapshot()
    }
}
