package com.kotlinfoundation.koko.data.source.local.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import com.kotlinfoundation.koko.domain.model.CanvasTransferCheckpoint
import com.kotlinfoundation.koko.domain.model.CanvasTransferResource
import com.kotlinfoundation.koko.domain.model.CanvasTransferScope

@Entity(
    tableName = "canvas_transfer_checkpoint",
    indices = [
        Index(
            value = ["owner_profile_id", "activity_id", "document_id", "generation", "host_profile_id", "asset_id"],
            unique = true,
        ),
    ],
)
data class CanvasTransferCheckpointEntity(
    @PrimaryKey @ColumnInfo("id") val id: String,
    @ColumnInfo("owner_profile_id") val ownerProfileId: String,
    @ColumnInfo("activity_id") val activityId: String,
    @ColumnInfo("document_id") val documentId: String,
    @ColumnInfo("generation") val generation: Long,
    @ColumnInfo("host_profile_id") val hostProfileId: String,
    @ColumnInfo("asset_id") val assetId: String,
    @ColumnInfo("file_name") val fileName: String,
    @ColumnInfo("mime_type") val mimeType: String,
    @ColumnInfo("total_bytes") val totalBytes: Int,
    @ColumnInfo("expected_sha256") val expectedSha256: String?,
    @ColumnInfo("source_peer_id") val sourcePeerId: String?,
    @ColumnInfo("received_bytes") val receivedBytes: Int,
    @ColumnInfo("created_at_epoch_millis") val createdAtEpochMillis: Long,
    @ColumnInfo("updated_at_epoch_millis") val updatedAtEpochMillis: Long,
)

fun CanvasTransferCheckpointEntity.toModel(): CanvasTransferCheckpoint =
    CanvasTransferCheckpoint(
        id,
        CanvasTransferScope(ownerProfileId, activityId, documentId, generation, hostProfileId),
        CanvasTransferResource(assetId, fileName, mimeType, totalBytes, expectedSha256),
        sourcePeerId,
        receivedBytes,
        createdAtEpochMillis,
        updatedAtEpochMillis,
    )

fun CanvasTransferCheckpoint.toEntity(): CanvasTransferCheckpointEntity =
    CanvasTransferCheckpointEntity(
        id,
        scope.ownerProfileId,
        scope.activityId,
        scope.documentId,
        scope.generation,
        scope.hostProfileId,
        resource.assetId,
        resource.name,
        resource.mimeType,
        resource.byteCount,
        resource.sha256,
        sourcePeerId,
        receivedBytes,
        createdAtEpochMillis,
        updatedAtEpochMillis,
    )
