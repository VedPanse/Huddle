package com.kotlinfoundation.koko.domain.model.drawing

/** Connection lifetime is independent of the screen's form and brush selection. */
enum class RoomConnectionStatus { IDLE, CONNECTING, CONNECTED, DISCONNECTED }

/** Accepted room state; draft strokes belong to presentation until acknowledged by the host. */
data class DrawingRoomState(
    val status: RoomConnectionStatus = RoomConnectionStatus.IDLE,
    val board: DrawingBoard = DrawingBoard(),
    val participants: List<Participant> = emptyList(),
    val participantId: String = "",
    val inviteLinks: List<String> = emptyList(),
    val isHost: Boolean = false,
    val error: String? = null,
)
