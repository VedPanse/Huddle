package com.kotlinfoundation.koko.data.source.local.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasPreviewCodec
import com.kotlinfoundation.koko.data.source.remote.drawing.DrawingProtocol
import com.kotlinfoundation.koko.data.source.remote.response.drawing.ParticipantResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.asResponse
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkSummary

@Entity(tableName = "canvas_saved_work")
data class CanvasSavedWorkEntity(
    @PrimaryKey @ColumnInfo("id") val id: String,
    @ColumnInfo("title") val title: String,
    @ColumnInfo("kind") val kind: String,
    @ColumnInfo("owner_id") val ownerId: String,
    @ColumnInfo("participants_json") val participantsJson: String,
    @ColumnInfo("document_json") val documentJson: String,
    @ColumnInfo("document_revision") val documentRevision: Long,
    @ColumnInfo("element_count") val elementCount: Int,
    @ColumnInfo("asset_ids_json") val assetIdsJson: String,
    @ColumnInfo("started_at_epoch_millis") val startedAtEpochMillis: Long,
    @ColumnInfo("updated_at_epoch_millis") val updatedAtEpochMillis: Long,
    @ColumnInfo("preview_json") val previewJson: String = "",
    @ColumnInfo("replay_json") val replayJson: String = "",
)

data class CanvasSavedWorkSummaryEntity(
    @ColumnInfo("id") val id: String,
    @ColumnInfo("title") val title: String,
    @ColumnInfo("kind") val kind: String,
    @ColumnInfo("owner_id") val ownerId: String,
    @ColumnInfo("participants_json") val participantsJson: String,
    @ColumnInfo("element_count") val elementCount: Int,
    @ColumnInfo("started_at_epoch_millis") val startedAtEpochMillis: Long,
    @ColumnInfo("updated_at_epoch_millis") val updatedAtEpochMillis: Long,
    @ColumnInfo("preview_json") val previewJson: String = "",
)

fun CanvasSavedWorkEntity.toModel(): CanvasSavedWork {
    require(participantsJson.length <= MAX_PARTICIPANTS_JSON_LENGTH && assetIdsJson.length <= MAX_ASSET_IDS_JSON_LENGTH)
    return CanvasSavedWork(
        id,
        title,
        CanvasSavedWorkKind.valueOf(kind),
        ownerId,
        DrawingProtocol.json.decodeFromString<List<ParticipantResponse>>(participantsJson).map { it.asDomain() },
        documentJson,
        startedAtEpochMillis,
        updatedAtEpochMillis,
        DrawingProtocol.json.decodeFromString<List<String>>(assetIdsJson),
        replayJson,
    )
}

fun CanvasSavedWork.toEntity(
    documentRevision: Long,
    elementCount: Int,
): CanvasSavedWorkEntity =
    CanvasSavedWorkEntity(
        id,
        title,
        kind.name,
        ownerId,
        DrawingProtocol.json.encodeToString(participants.map { it.asResponse() }),
        documentJson,
        documentRevision,
        elementCount,
        DrawingProtocol.json.encodeToString(assetIds),
        startedAtEpochMillis,
        updatedAtEpochMillis,
        CanvasPreviewCodec.encode(CanvasDocumentCodec.decode(documentJson)),
        replayJson,
    )

fun CanvasSavedWorkSummaryEntity.toModel(): CanvasSavedWorkSummary {
    require(participantsJson.length <= MAX_PARTICIPANTS_JSON_LENGTH && elementCount >= 0)
    return CanvasSavedWorkSummary(
        id,
        title,
        CanvasSavedWorkKind.valueOf(kind),
        ownerId,
        DrawingProtocol.json.decodeFromString<List<ParticipantResponse>>(participantsJson).map { it.asDomain() },
        elementCount,
        startedAtEpochMillis,
        updatedAtEpochMillis,
        previewJson.takeIf { it.isNotEmpty() }?.let(CanvasPreviewCodec::decode),
    )
}

private const val MAX_PARTICIPANTS_JSON_LENGTH = 24 * 1024
private const val MAX_ASSET_IDS_JSON_LENGTH = 32 * 1024
