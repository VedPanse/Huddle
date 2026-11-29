package com.kotlinfoundation.koko.data.source.local.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind

@Entity(tableName = "canvas_asset")
data class CanvasAssetEntity(
    @PrimaryKey @ColumnInfo("id") val id: String,
    @ColumnInfo("name") val name: String,
    @ColumnInfo("mime_type") val mimeType: String,
    @ColumnInfo("width") val width: Int,
    @ColumnInfo("height") val height: Int,
    @ColumnInfo("sha256") val sha256: String,
    // Keep stored buffer identity equality and generated copy/hash behavior; Room maps bytes at the data boundary.
    @Suppress("ArrayInDataClass")
    @ColumnInfo("bytes") val bytes: ByteArray,
    @ColumnInfo("kind") val kind: String,
)

fun CanvasAssetEntity.toModel(): CanvasAsset =
    CanvasAsset(id, name, mimeType, width, height, sha256, bytes.toList(), CanvasAssetKind.valueOf(kind))

fun CanvasAsset.toEntity(): CanvasAssetEntity = CanvasAssetEntity(id, name, mimeType, width, height, sha256, bytes.toByteArray(), kind.name)
