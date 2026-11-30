package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A separate admitted-only protocol family; public profile channels cannot access documents. */
@Serializable
sealed interface CanvasWireMessage : NearbyMessage {
    val activityId: String
}

@Serializable
@SerialName("canvas_operation")
data class CanvasOperationRequest(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("operation") val operation: String,
    @SerialName("request_ack") val requestAck: Boolean = false,
) : CanvasWireMessage

/** A canonical host outcome, correlated to the operation's original generation even after Clear. */
@Serializable
@SerialName("canvas_operation_ack")
data class CanvasOperationAckResponse(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("operation_id") val operationId: String,
    @SerialName("generation") val generation: Long,
    @SerialName("revision") val revision: Long,
    @SerialName("error") val error: String? = null,
    @SerialName("request_generation") val requestGeneration: Long = generation,
) : CanvasWireMessage

@Serializable
@SerialName("canvas_delta")
data class CanvasDeltaResponse(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("operation_id") val operationId: String,
    @SerialName("document") val document: String,
    @SerialName("deleted") val deleted: List<String>,
    @SerialName("undo") val undo: List<String>,
    @SerialName("redo") val redo: List<String>,
) : CanvasWireMessage

@Serializable
@SerialName("canvas_snapshot_request")
data class CanvasSnapshotRequest(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("game_id") val gameId: String? = null,
) : CanvasWireMessage

@Serializable
@SerialName("canvas_game_delta")
data class CanvasGameDeltaResponse(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("game_id") val gameId: String,
    @SerialName("turn_index") val turnIndex: Int,
    @SerialName("document") val document: String,
    @SerialName("deleted") val deleted: List<String>,
    @SerialName("undo") val undo: List<String>,
    @SerialName("redo") val redo: List<String>,
) : CanvasWireMessage

@Serializable
@SerialName("canvas_blob")
data class CanvasBlobResponse(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("transfer_id") val transferId: String,
    @SerialName("kind") val kind: String,
    @SerialName("metadata") val metadata: String,
    @SerialName("index") val index: Int,
    @SerialName("count") val count: Int,
    @SerialName("total") val total: Int,
    @SerialName("data") val data: String,
) : CanvasWireMessage

@Serializable
@SerialName("canvas_presence")
data class CanvasPresenceRequest(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("x") val x: Double?,
    @SerialName("y") val y: Double?,
    @SerialName("view_x") val viewX: Double,
    @SerialName("view_y") val viewY: Double,
    @SerialName("view_width") val viewWidth: Double,
    @SerialName("view_height") val viewHeight: Double,
) : CanvasWireMessage

@Serializable
@SerialName("canvas_presence_update")
data class CanvasPresenceResponse(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("person_id") val personId: String,
    @SerialName("presence") val presence: CanvasPresenceRequest,
) : CanvasWireMessage

@Serializable
@SerialName("canvas_lease_update")
data class CanvasLeaseResponse(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("leases") val leases: Map<String, String>,
) : CanvasWireMessage

@Serializable
@SerialName("canvas_preview")
data class CanvasPreviewRequest(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("element") val element: String?,
    @SerialName("game_id") val gameId: String? = null,
) : CanvasWireMessage

@Serializable
@SerialName("canvas_preview_update")
data class CanvasPreviewResponse(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("person_id") val personId: String,
    @SerialName("element") val element: String?,
    @SerialName("game_id") val gameId: String? = null,
) : CanvasWireMessage

@Serializable
@SerialName("canvas_asset_request")
data class CanvasAssetRequest(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("asset_id") val assetId: String,
) : CanvasWireMessage

@Serializable
@SerialName("canvas_game_action")
data class CanvasGameRequest(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("game_id") val gameId: String,
    @SerialName("action") val action: String,
    @SerialName("value") val value: String = "",
) : CanvasWireMessage

@Serializable
@SerialName("canvas_game_update")
data class CanvasGameResponse(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("projection") val projection: String,
) : CanvasWireMessage

@Serializable
@SerialName("canvas_error")
data class CanvasErrorResponse(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("operation_id") val operationId: String,
    @SerialName("message") val message: String,
    @SerialName("refresh_required") val refreshRequired: Boolean = true,
) : CanvasWireMessage
