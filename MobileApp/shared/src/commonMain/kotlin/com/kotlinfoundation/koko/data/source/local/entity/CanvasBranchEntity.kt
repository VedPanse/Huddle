package com.kotlinfoundation.koko.data.source.local.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey
import com.kotlinfoundation.koko.domain.model.CanvasBranch
import com.kotlinfoundation.koko.domain.model.CanvasBranchSummary

@Entity(
    tableName = "canvas_branch",
    foreignKeys = [
        ForeignKey(
            entity = CanvasSavedWorkEntity::class,
            parentColumns = ["id"],
            childColumns = ["id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["source_activity_id", "owner_id"]), Index(value = ["source_document_id", "owner_id"])],
)
data class CanvasBranchEntity(
    @PrimaryKey @ColumnInfo("id") val id: String,
    @ColumnInfo("source_activity_id") val sourceActivityId: String,
    @ColumnInfo("source_document_id") val sourceDocumentId: String,
    @ColumnInfo("source_host_profile_id") val sourceHostProfileId: String,
    @ColumnInfo("owner_id") val ownerId: String,
    @ColumnInfo("base_document_json") val baseDocumentJson: String,
    @ColumnInfo("base_sha256") val baseSha256: String,
    @ColumnInfo("created_at_epoch_millis") val createdAtEpochMillis: Long,
    @ColumnInfo("merged_local_revision") val mergedLocalRevision: Long? = null,
    @ColumnInfo("merged_shared_revision") val mergedSharedRevision: Long? = null,
    @ColumnInfo("merged_target_document_id") val mergedTargetDocumentId: String? = null,
)

data class CanvasBranchSummaryEntity(
    @ColumnInfo("id") val id: String,
    @ColumnInfo("title") val title: String,
    @ColumnInfo("source_activity_id") val sourceActivityId: String,
    @ColumnInfo("source_document_id") val sourceDocumentId: String,
    @ColumnInfo("source_host_profile_id") val sourceHostProfileId: String,
    @ColumnInfo("owner_id") val ownerId: String,
    @ColumnInfo("updated_at_epoch_millis") val updatedAtEpochMillis: Long,
    @ColumnInfo("local_revision") val localRevision: Long,
    @ColumnInfo("merged_local_revision") val mergedLocalRevision: Long?,
    @ColumnInfo("merged_target_document_id") val mergedTargetDocumentId: String? = null,
)

fun CanvasBranchEntity.toModel(): CanvasBranch =
    CanvasBranch(
        id,
        sourceActivityId,
        sourceDocumentId,
        sourceHostProfileId,
        ownerId,
        baseDocumentJson,
        baseSha256,
        createdAtEpochMillis,
        mergedLocalRevision,
        mergedSharedRevision,
        mergedTargetDocumentId,
    )

fun CanvasBranch.toEntity(): CanvasBranchEntity =
    CanvasBranchEntity(
        id,
        sourceActivityId,
        sourceDocumentId,
        sourceHostProfileId,
        ownerId,
        baseDocumentJson,
        baseSha256,
        createdAtEpochMillis,
        mergedLocalRevision,
        mergedSharedRevision,
        mergedTargetDocumentId,
    )

fun CanvasBranchSummaryEntity.toModel(): CanvasBranchSummary =
    CanvasBranchSummary(
        id,
        title,
        sourceActivityId,
        sourceDocumentId,
        sourceHostProfileId,
        ownerId,
        updatedAtEpochMillis,
        localRevision,
        mergedLocalRevision,
        mergedTargetDocumentId,
    )
