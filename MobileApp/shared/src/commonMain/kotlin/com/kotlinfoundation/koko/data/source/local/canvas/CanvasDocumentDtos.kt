package com.kotlinfoundation.koko.data.source.local.canvas

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class DocumentEnvelopeDto(
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("document") val document: CanvasDocumentDto,
)

@Serializable
internal data class OperationEnvelopeDto(
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("operation") val operation: CanvasOperationDto,
)

@Serializable
internal data class ProjectionEnvelopeDto(
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("projection") val projection: DrawGuessProjectionDto,
)

@Serializable
internal data class CanvasDocumentDto(
    @SerialName("id") val id: String,
    @SerialName("revision") val revision: Long,
    @SerialName("generation") val generation: Long,
    @SerialName("elements") val elements: List<CanvasElementDto>,
    @SerialName("title") val title: String = "",
)

@Serializable
internal data class CanvasPointDto(
    @SerialName("x") val x: Double,
    @SerialName("y") val y: Double,
)

@Serializable
internal data class CanvasBoundsDto(
    @SerialName("x") val x: Double,
    @SerialName("y") val y: Double,
    @SerialName("width") val width: Double,
    @SerialName("height") val height: Double,
)

@Serializable
internal data class CanvasCropDto(
    @SerialName("left") val left: Double,
    @SerialName("top") val top: Double,
    @SerialName("right") val right: Double,
    @SerialName("bottom") val bottom: Double,
)

@Serializable
internal data class CanvasElementDto(
    @SerialName("id") val id: String,
    @SerialName("author_id") val authorId: String,
    @SerialName("bounds") val bounds: CanvasBoundsDto,
    @SerialName("content") val content: CanvasContentDto,
    @SerialName("rotation_degrees") val rotationDegrees: Double = 0.0,
    @SerialName("z_index") val zIndex: Int = 0,
    @SerialName("version") val version: Long = 0,
    @SerialName("group_id") val groupId: String? = null,
)

@Serializable
internal data class CanvasContentDto(
    @SerialName("kind") val kind: String,
    @SerialName("points") val points: List<CanvasPointDto> = emptyList(),
    @SerialName("nib") val nib: String? = null,
    @SerialName("breaks") val breaks: List<Int> = emptyList(),
    @SerialName("color_argb") val colorArgb: Long? = null,
    @SerialName("width") val width: Double? = null,
    @SerialName("text") val text: String? = null,
    @SerialName("font_size") val fontSize: Double? = null,
    @SerialName("asset_id") val assetId: String? = null,
    @SerialName("crop") val crop: CanvasCropDto? = null,
    @SerialName("photo_adjustments") val photoAdjustments: CanvasPhotoAdjustmentsDto? = null,
    @SerialName("shape") val shape: String? = null,
    @SerialName("fill_argb") val fillArgb: Long? = null,
    @SerialName("stroke_argb") val strokeArgb: Long? = null,
    @SerialName("stroke_width") val strokeWidth: Double? = null,
    @SerialName("widget") val widget: CanvasWidgetDto? = null,
    @SerialName("activity_id") val activityId: String? = null,
    @SerialName("activity_kind") val activityKind: String? = null,
    @SerialName("name") val name: String? = null,
    @SerialName("mime_type") val mimeType: String? = null,
    @SerialName("size_bytes") val sizeBytes: Long? = null,
)

@Serializable
internal data class CanvasWidgetDto(
    @SerialName("kind") val kind: String,
    @SerialName("question") val question: String? = null,
    @SerialName("options") val options: List<String> = emptyList(),
    @SerialName("votes") val votes: Map<String, Int> = emptyMap(),
    @SerialName("duration_seconds") val durationSeconds: Int? = null,
    @SerialName("started_at_millis") val startedAtMillis: Long? = null,
    @SerialName("value") val value: Int? = null,
    @SerialName("emoji") val emoji: String? = null,
    @SerialName("players") val players: List<String> = emptyList(),
    @SerialName("moves") val moves: List<Int> = emptyList(),
)

@Serializable
internal data class CanvasOperationDto(
    @SerialName("id") val id: String,
    @SerialName("generation") val generation: Long,
    @SerialName("command") val command: CanvasCommandDto,
)

@Serializable
internal data class CanvasVersionDto(
    @SerialName("element_id") val elementId: String,
    @SerialName("version") val version: Long,
)

@Serializable
internal data class CanvasTransformDto(
    @SerialName("translation_x") val translationX: Double = 0.0,
    @SerialName("translation_y") val translationY: Double = 0.0,
    @SerialName("scale") val scale: Double = 1.0,
    @SerialName("rotation_degrees") val rotationDegrees: Double = 0.0,
    @SerialName("pivot") val pivot: CanvasPointDto = CanvasPointDto(0.0, 0.0),
)

@Serializable
internal data class CanvasCommandDto(
    @SerialName("kind") val kind: String,
    @SerialName("element") val element: CanvasElementDto? = null,
    @SerialName("element_id") val elementId: String? = null,
    @SerialName("expected_version") val expectedVersion: Long? = null,
    @SerialName("targets") val targets: List<CanvasVersionDto> = emptyList(),
    @SerialName("transform") val transform: CanvasTransformDto? = null,
    @SerialName("widget_action") val widgetAction: String? = null,
    @SerialName("option_index") val optionIndex: Int? = null,
    @SerialName("column") val column: Int? = null,
    @SerialName("merge") val merge: CanvasMergeCommandDto? = null,
    @SerialName("expected_title") val expectedTitle: String? = null,
    @SerialName("title") val title: String? = null,
)

@Serializable
internal data class GamePlayerDto(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
)

@Serializable
internal data class GameGuessDto(
    @SerialName("player_id") val playerId: String,
    @SerialName("text") val text: String,
    @SerialName("correct") val correct: Boolean,
)

@Serializable
internal data class GameGalleryDto(
    @SerialName("round_index") val roundIndex: Int,
    @SerialName("artist_id") val artistId: String,
    @SerialName("word") val word: String,
    @SerialName("document") val document: CanvasDocumentDto,
)

@Serializable
internal data class DrawGuessProjectionDto(
    @SerialName("id") val id: String,
    @SerialName("phase") val phase: String,
    @SerialName("players") val players: List<GamePlayerDto>,
    @SerialName("artist_id") val artistId: String,
    @SerialName("turn_index") val turnIndex: Int,
    @SerialName("total_turns") val totalTurns: Int,
    @SerialName("ends_at_millis") val endsAtMillis: Long,
    @SerialName("scores") val scores: Map<String, Int>,
    @SerialName("guessed_player_ids") val guessedPlayerIds: Set<String>,
    @SerialName("secret_word") val secretWord: String? = null,
    @SerialName("last_revealed_word") val lastRevealedWord: String? = null,
    @SerialName("guesses") val guesses: List<GameGuessDto> = emptyList(),
    @SerialName("gallery") val gallery: List<GameGalleryDto> = emptyList(),
)
