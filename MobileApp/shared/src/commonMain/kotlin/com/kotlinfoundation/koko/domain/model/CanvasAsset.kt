package com.kotlinfoundation.koko.domain.model

import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId

/** Bounded local media. Repositories defensively copy bytes at storage/import boundaries. */
data class CanvasAsset(
    val id: String,
    val name: String,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val sha256: String,
    val bytes: List<Byte>,
    val kind: CanvasAssetKind = CanvasAssetKind.PHOTO,
) {
    init {
        requireValidDrawingId(id)
        require(
            name.isNotBlank() && name.length <= CanvasAssetLimits.MAX_FILENAME_LENGTH &&
                name.none {
                    it < ' ' || it == '\u007f' || it == '/' || it == '\\'
                },
        ) { "Invalid asset filename." }
        require(
            mimeType.length in 1..CanvasAssetLimits.MAX_MIME_TYPE_LENGTH &&
                mimeType.all {
                    it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "/.+-"
                },
        ) { "Invalid asset type." }
        require(
            sha256.length == CanvasAssetLimits.SHA256_HEX_LENGTH && sha256.all { it in '0'..'9' || it in 'a'..'f' },
        ) { "Invalid asset digest." }
        require(
            bytes.isNotEmpty() &&
                bytes.size <=
                if (kind ==
                    CanvasAssetKind.PHOTO
                ) {
                    CanvasAssetLimits.MAX_PHOTO_BYTES
                } else {
                    CanvasAssetLimits.MAX_FILE_BYTES
                },
        ) { "The canvas asset is too large." }
        if (kind == CanvasAssetKind.PHOTO) {
            require(
                mimeType == "image/jpeg" && width in 1..CanvasAssetLimits.MAX_PHOTO_DIMENSION &&
                    height in 1..CanvasAssetLimits.MAX_PHOTO_DIMENSION,
            ) { "Invalid canvas photo dimensions or type." }
        } else {
            require(width == 0 && height == 0) { "File cards have no decoded image dimensions." }
        }
    }
}

enum class CanvasAssetKind { PHOTO, FILE }

object CanvasAssetLimits {
    const val MAX_FILENAME_LENGTH = 128
    const val MAX_MIME_TYPE_LENGTH = 96
    const val SHA256_HEX_LENGTH = 64
    const val MAX_SOURCE_BYTES = 20 * 1024 * 1024
    const val MAX_PHOTO_BYTES = 256 * 1024
    const val MAX_PHOTO_DIMENSION = 1024
    const val MAX_FILE_BYTES = 32 * 1024 * 1024
    const val MAX_EXPORT_BYTES = 16 * 1024 * 1024
}
