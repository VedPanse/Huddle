package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** A separate admitted-only protocol family; public profile channels cannot access documents. */
@Serializable
sealed interface CanvasWireMessage : NearbyMessage {
    val activityId: String
}

@Serializable
@OptIn(ExperimentalSerializationApi::class)
@SerialName("canvas_operation")
data class CanvasOperationRequest(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("operation") val operation: String,
    @SerialName("request_ack") val requestAck: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("submitted_ink") val submittedInk: CanvasSubmittedInkScope? = null,
    @Transient val compactInk: Boolean = false,
) : CanvasWireMessage

/** A display-only outline bound to one admitted sender or recipient. */
@Serializable
data class CanvasSubmittedInkScope(
    @SerialName("document") val documentId: String,
    @SerialName("author") val authorId: String,
    @SerialName("stream") val streamId: String,
    @SerialName("generation") val generation: Long,
    @SerialName("withdrawn") val withdrawn: Boolean = false,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("origin") val origin: Boolean = false,
)

/** Confirms support for compact submitted ink on this admitted snapshot connection. */
@Serializable
@OptIn(ExperimentalSerializationApi::class)
@SerialName("canvas_ink_ready")
data class CanvasInkReadyRequest(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("stream") val streamId: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("text_messages") val textMessages: Boolean = false,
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
    @SerialName("ink") val ink: CanvasInkEnvelope? = null,
) : CanvasWireMessage

@Serializable
@SerialName("canvas_preview_update")
data class CanvasPreviewResponse(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("person_id") val personId: String,
    @SerialName("element") val element: String?,
    @SerialName("game_id") val gameId: String? = null,
    @SerialName("ink") val ink: CanvasInkEnvelope? = null,
) : CanvasWireMessage

/** HDL7 transient scope is bound to private admission; public profile IDs are insufficient. */
@Serializable
data class CanvasInkScope(
    @SerialName("document_id") val documentId: String,
    @SerialName("generation") val generation: Long,
    @SerialName("authority_token") val authorityToken: String,
    @SerialName("connection_token") val connectionToken: String,
    @SerialName("turn_index") val turnIndex: Int? = null,
)

/** Terminal markers carry no geometry and cannot be conflated with a following gesture. */
@Serializable
data class CanvasInkEnvelope(
    @SerialName("scope") val scope: CanvasInkScope,
    @SerialName("gesture_id") val gestureId: String,
    @SerialName("gesture_ordinal") val gestureOrdinal: Long,
    @SerialName("sequence") val sequence: Long,
    @SerialName("phase") val phase: String,
    @SerialName("finish_sequence") val finishSequence: Long? = null,
)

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
    @SerialName("definitive") val definitive: Boolean = false,
) : CanvasWireMessage
