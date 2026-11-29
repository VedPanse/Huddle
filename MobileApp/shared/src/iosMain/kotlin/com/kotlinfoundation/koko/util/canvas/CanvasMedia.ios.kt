package com.kotlinfoundation.koko.util.canvas

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

/** Encodes the shared renderer's pixels without dropping transparent canvas content. */
internal actual fun encodeCanvasPng(image: ImageBitmap): ByteArray {
    require(image.width in 1..MAX_EXPORT_EDGE && image.height in 1..MAX_EXPORT_EDGE) { "Export a canvas at most 4096 pixels per side." }
    val snapshot = Image.makeFromBitmap(image.asSkiaBitmap())
    try {
        val encoded = requireNotNull(snapshot.encodeToData(EncodedImageFormat.PNG)) { "This device cannot encode the canvas export." }
        try {
            require(encoded.size in 1..CanvasAssetLimits.MAX_EXPORT_BYTES) { "The PNG export is too large." }
            return encoded.bytes.also(::validateCanvasPng)
        } finally {
            encoded.close()
        }
    } finally {
        snapshot.close()
    }
}

internal actual suspend fun prepareCanvasImage(source: ByteArray): PreparedCanvasImage =
    prepareIosJpeg(
        source = source,
        maximumDimension = CanvasAssetLimits.MAX_PHOTO_DIMENSION,
        maximumBytes = CanvasAssetLimits.MAX_PHOTO_BYTES,
        square = false,
    )

private const val MAX_EXPORT_EDGE = 4096
