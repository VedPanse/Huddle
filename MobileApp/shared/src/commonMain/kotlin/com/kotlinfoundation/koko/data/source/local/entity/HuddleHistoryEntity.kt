package com.kotlinfoundation.koko.data.source.local.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

/** Canonical drawing and sampled preview are separate columns to keep history queries bounded. */
@Entity(tableName = "huddle_history", indices = [Index(value = ["updated_at_epoch_millis"])])
data class HuddleHistoryEntity(
    @PrimaryKey @ColumnInfo("id") val id: String,
    @ColumnInfo("title") val title: String,
    @ColumnInfo("participants_json") val participantsJson: String,
    @ColumnInfo("board_json") val boardJson: String,
    @ColumnInfo("preview_json") val previewJson: String,
    @ColumnInfo("board_revision") val boardRevision: Long,
    @ColumnInfo("stroke_count") val strokeCount: Int,
    @ColumnInfo("started_at_epoch_millis") val startedAtEpochMillis: Long,
    @ColumnInfo("updated_at_epoch_millis") val updatedAtEpochMillis: Long,
)

/** Projection used by the scrollable list. It deliberately excludes board_json. */
data class HuddleHistorySummaryEntity(
    @ColumnInfo("id") val id: String,
    @ColumnInfo("title") val title: String,
    @ColumnInfo("participants_json") val participantsJson: String,
    @ColumnInfo("preview_json") val previewJson: String,
    @ColumnInfo("stroke_count") val strokeCount: Int,
    @ColumnInfo("started_at_epoch_millis") val startedAtEpochMillis: Long,
    @ColumnInfo("updated_at_epoch_millis") val updatedAtEpochMillis: Long,
)
