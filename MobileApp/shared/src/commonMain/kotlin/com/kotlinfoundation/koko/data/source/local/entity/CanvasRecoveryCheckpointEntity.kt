package com.kotlinfoundation.koko.data.source.local.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryCheckpoint
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryStatus

@Entity(tableName = "canvas_recovery_checkpoint")
data class CanvasRecoveryCheckpointEntity(
    @PrimaryKey @ColumnInfo("id") val id: String,
    @ColumnInfo("owner_profile_id") val ownerProfileId: String,
    @ColumnInfo("configuration_json") val configurationJson: String,
    @ColumnInfo("configuration_sha256") val configurationSha256: String,
    @ColumnInfo("promised_round") val promisedRound: Long,
    @ColumnInfo("promised_candidate_id") val promisedCandidateId: String,
    @ColumnInfo("accepted_round") val acceptedRound: Long,
    @ColumnInfo("accepted_candidate_id") val acceptedCandidateId: String,
    @ColumnInfo("accepted_sequence") val acceptedSequence: Long,
    @ColumnInfo("accepted_value_json") val acceptedValueJson: String,
    @ColumnInfo("accepted_value_sha256") val acceptedValueSha256: String,
    @ColumnInfo("committed_sequence") val committedSequence: Long,
    @ColumnInfo("committed_value_json") val committedValueJson: String,
    @ColumnInfo("committed_value_sha256") val committedValueSha256: String,
    @ColumnInfo("status") val status: String,
    @ColumnInfo("updated_at_epoch_millis") val updatedAtEpochMillis: Long,
)

fun CanvasRecoveryCheckpointEntity.toModel(): CanvasRecoveryCheckpoint =
    CanvasRecoveryCheckpoint(
        id,
        ownerProfileId,
        configurationJson,
        configurationSha256,
        promisedRound,
        promisedCandidateId,
        acceptedRound,
        acceptedCandidateId,
        acceptedSequence,
        acceptedValueJson,
        acceptedValueSha256,
        committedSequence,
        committedValueJson,
        committedValueSha256,
        CanvasRecoveryStatus.valueOf(status),
        updatedAtEpochMillis,
    )

fun CanvasRecoveryCheckpoint.toEntity(): CanvasRecoveryCheckpointEntity =
    CanvasRecoveryCheckpointEntity(
        id,
        ownerProfileId,
        configurationJson,
        configurationSha256,
        promisedRound,
        promisedCandidateId,
        acceptedRound,
        acceptedCandidateId,
        acceptedSequence,
        acceptedValueJson,
        acceptedValueSha256,
        committedSequence,
        committedValueJson,
        committedValueSha256,
        status.name,
        updatedAtEpochMillis,
    )
