package com.kotlinfoundation.koko.data.source.local.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasHuddleLineageCodec
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineage

@Entity(tableName = "canvas_huddle_lineage")
data class CanvasHuddleLineageEntity(
    @PrimaryKey @ColumnInfo("id") val id: String,
    @ColumnInfo("owner_id") val ownerId: String,
    @ColumnInfo("host_profile_id") val hostProfileId: String,
    @ColumnInfo("ancestors_json") val ancestorsJson: String,
    @ColumnInfo("created_at_epoch_millis") val createdAtEpochMillis: Long,
)

fun CanvasHuddleLineageEntity.toModel(): CanvasHuddleLineage =
    CanvasHuddleLineage(id, ownerId, hostProfileId, CanvasHuddleLineageCodec.decode(ancestorsJson), createdAtEpochMillis)

fun CanvasHuddleLineage.toEntity(): CanvasHuddleLineageEntity =
    CanvasHuddleLineageEntity(id, ownerId, hostProfileId, CanvasHuddleLineageCodec.encode(ancestors), createdAtEpochMillis)
