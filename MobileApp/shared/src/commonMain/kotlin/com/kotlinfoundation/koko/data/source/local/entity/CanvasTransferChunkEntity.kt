package com.kotlinfoundation.koko.data.source.local.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import com.kotlinfoundation.koko.domain.model.CanvasTransferChunk
import com.kotlinfoundation.koko.domain.model.copyCanvasAssetBytes
import com.kotlinfoundation.koko.domain.model.ownedCanvasAssetBytes

@Entity(
    tableName = "canvas_transfer_chunk",
    primaryKeys = ["checkpoint_id", "offset"],
    foreignKeys = [
        ForeignKey(
            entity = CanvasTransferCheckpointEntity::class,
            parentColumns = ["id"],
            childColumns = ["checkpoint_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class CanvasTransferChunkEntity(
    @ColumnInfo("checkpoint_id") val checkpointId: String,
    @ColumnInfo("offset") val offset: Int,
    // Stored rows keep the driver buffer contract; domain mappers make defensive immutable copies.
    @Suppress("ArrayInDataClass")
    @ColumnInfo("bytes") val bytes: ByteArray,
    @ColumnInfo("sha256") val sha256: String,
)

fun CanvasTransferChunkEntity.toModel(): CanvasTransferChunk =
    CanvasTransferChunk(checkpointId, offset, ownedCanvasAssetBytes(bytes.copyOf()), sha256)

fun CanvasTransferChunk.toEntity(): CanvasTransferChunkEntity =
    CanvasTransferChunkEntity(checkpointId, offset, bytes.copyCanvasAssetBytes(), sha256)
