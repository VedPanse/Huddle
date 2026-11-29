package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@OptIn(ExperimentalSerializationApi::class)
internal val canvasRoomMetadataJson =
    Json {
        ignoreUnknownKeys = false
        exceptionsWithDebugInfo = false
    }

@Serializable
internal data class CanvasSnapshotMetadataResponse(
    @SerialName("can_undo") val canUndo: Boolean = false,
    @SerialName("can_redo") val canRedo: Boolean = false,
)

@Serializable
internal data class CanvasGameDocumentMetadataResponse(
    @SerialName("game_id") val gameId: String,
    @SerialName("turn_index") val turnIndex: Int,
    @SerialName("can_undo") val canUndo: Boolean = false,
    @SerialName("can_redo") val canRedo: Boolean = false,
)
