@file:OptIn(ExperimentalUuidApi::class)

package com.kotlinfoundation.koko.data.source.local.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Compatibility-only row preserving the original starter table in existing databases. */
@Entity(tableName = "example")
data class ExampleEntity(
    @PrimaryKey @ColumnInfo("id") val id: String = Uuid.random().toString(),
    @ColumnInfo("title") val title: String? = null,
)
