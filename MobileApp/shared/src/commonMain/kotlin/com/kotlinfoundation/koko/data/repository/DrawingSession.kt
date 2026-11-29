package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import kotlinx.coroutines.flow.StateFlow

/** Shared pen/session operations supported by the LAN prototype and direct nearby transport. */
interface DrawingSession {
    val state: StateFlow<DrawingRoomState>

    suspend fun sendStroke(
        stroke: DrawingStroke,
        boardGeneration: Long,
    ): Result<Unit>

    suspend fun clearBoard(): Result<Unit>

    suspend fun leave(): Result<Unit>

    fun close()
}
