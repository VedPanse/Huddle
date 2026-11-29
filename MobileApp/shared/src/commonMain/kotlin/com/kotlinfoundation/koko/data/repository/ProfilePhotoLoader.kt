package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.source.nearby.encodeProfileThumbnail
import com.kotlinfoundation.koko.domain.model.nearby.requireSafeProfileThumbnail
import com.kotlinfoundation.koko.util.canvas.readCanvasSource
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.size

/** Converts a user-selected local image into a metadata-free, bounded public profile thumbnail. */
class ProfilePhotoLoader(
    private val backgroundExecutor: BackgroundExecutor,
) {
    suspend fun load(file: PlatformFile): Result<List<Byte>> =
        backgroundExecutor.execute {
            require(file.size() in 1..MAX_SOURCE_BYTES) { "Choose a photo smaller than 20 MB." }
            val source = readCanvasSource(file, MAX_SOURCE_BYTES.toInt())
            require(source.isNotEmpty() && source.size <= MAX_SOURCE_BYTES) { "Choose a photo smaller than 20 MB." }
            val thumbnail = encodeProfileThumbnail(source).toList()
            requireSafeProfileThumbnail(thumbnail)
            Result.success(thumbnail)
        }

    private companion object {
        const val MAX_SOURCE_BYTES = 20L * 1024 * 1024
    }
}
