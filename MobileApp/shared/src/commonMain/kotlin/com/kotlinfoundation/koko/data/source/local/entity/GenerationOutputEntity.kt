@file:OptIn(ExperimentalTime::class, ExperimentalUuidApi::class)

package com.kotlinfoundation.koko.data.source.local.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Retained schema row so existing v4 databases keep their legacy data during Huddle upgrades. */
@Entity(tableName = "generation_outputs")
data class GenerationOutputEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String = Uuid.random().toString(),
    @ColumnInfo(name = "user_input") val userInput: String,
    @ColumnInfo(name = "input_params_as_string") val inputParamsAsString: String = "",
    @ColumnInfo(name = "output_file_name") val outputFileName: String? = null,
    @ColumnInfo(name = "output_file_type") val outputFileType: String? = null,
    @ColumnInfo("created_at") val createdAt: Long =
        Clock.System
            .now()
            .toEpochMilliseconds(),
    @ColumnInfo(name = "status") val status: String? = null,
)
