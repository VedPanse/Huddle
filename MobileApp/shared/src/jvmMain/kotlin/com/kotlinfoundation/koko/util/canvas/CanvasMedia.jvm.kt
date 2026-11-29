package com.kotlinfoundation.koko.util.canvas

import androidx.compose.ui.graphics.ImageBitmap
import com.kotlinfoundation.koko.data.source.nearby.profilePhotoOrientation
import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.MemoryCacheImageOutputStream
import kotlin.math.roundToInt

internal actual fun encodeCanvasPng(image: ImageBitmap): ByteArray {
    require(image.width in 1..MAX_EXPORT_EDGE && image.height in 1..MAX_EXPORT_EDGE) { "Export a canvas at most 4096 pixels per side." }
    val pixels = IntArray(image.width * image.height).also { image.readPixels(it) }
    val bitmap = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
    try {
        bitmap.setRGB(0, 0, image.width, image.height, pixels, 0, image.width)
        val output = ByteArrayOutputStream()
        check(ImageIO.write(bitmap, "png", output)) { "This computer cannot encode PNG exports." }
        return output.toByteArray().also(::validateCanvasPng)
    } finally {
        bitmap.flush()
    }
}

internal actual suspend fun prepareCanvasImage(source: ByteArray): PreparedCanvasImage {
    require(source.size in 1..CanvasAssetLimits.MAX_SOURCE_BYTES)
    val decoded = decodeCanvasImage(source)
    requireNotNull(decoded) { "This photo could not be decoded." }
    try {
        val orientation = profilePhotoOrientation(source)
        return encodeBoundedCanvasJpeg(decoded, orientation)
    } finally {
        decoded.flush()
    }
}

internal actual suspend fun saveCanvasBytes(
    bytes: ByteArray,
    suggestedName: String,
): Boolean = saveCanvasWithPicker(bytes, suggestedName)

private fun decodeCanvasImage(source: ByteArray): BufferedImage? =
    ImageIO.createImageInputStream(ByteArrayInputStream(source)).use { input ->
        requireNotNull(input) { "This photo could not be read." }
        val readers = ImageIO.getImageReaders(input)
        require(readers.hasNext()) { "Choose a JPEG or PNG photo supported by this computer." }
        val reader = readers.next()
        try {
            reader.setInput(input, true, true)
            val width = reader.getWidth(0)
            val height = reader.getHeight(0)
            require(
                width in 1..MAX_SOURCE_EDGE && height in 1..MAX_SOURCE_EDGE && width.toLong() * height <= MAX_SOURCE_PIXELS,
            ) { "This photo has unsupported dimensions." }
            val sample = ((maxOf(width, height).toLong() + SUBSAMPLE_ROUNDING_OFFSET) / MAX_PREPARED_EDGE).toInt().coerceAtLeast(1)
            reader.read(0, reader.defaultReadParam.apply { setSourceSubsampling(sample, sample, 0, 0) })
        } finally {
            reader.dispose()
        }
    }

private fun encodeBoundedCanvasJpeg(
    decoded: BufferedImage,
    orientation: Int,
): PreparedCanvasImage {
    for (edge in listOf(MAX_PREPARED_EDGE, MEDIUM_PREPARED_EDGE, MIN_PREPARED_EDGE)) {
        val scale = minOf(1.0, edge.toDouble() / maxOf(decoded.width, decoded.height))
        val width = (decoded.width * scale).roundToInt().coerceAtLeast(1)
        val height = (decoded.height * scale).roundToInt().coerceAtLeast(1)
        val target =
            BufferedImage(
                if (orientation in
                    EXIF_TRANSPOSE..8
                ) {
                    height
                } else {
                    width
                },
                if (orientation in EXIF_TRANSPOSE..8) width else height,
                BufferedImage.TYPE_INT_RGB,
            )
        try {
            drawOrientedCanvasImage(decoded, target, orientation, width, height)
            encodeAtCanvasQualities(target)?.let { return it }
        } finally {
            target.flush()
        }
    }
    error("This photo could not be prepared within the canvas size limit.")
}

private fun drawOrientedCanvasImage(
    decoded: BufferedImage,
    target: BufferedImage,
    orientation: Int,
    width: Int,
    height: Int,
) {
    val graphics = target.createGraphics()
    try {
        graphics.color = Color.WHITE
        graphics.fillRect(0, 0, target.width, target.height)
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        graphics.translate(target.width / 2.0, target.height / 2.0)
        when (orientation) {
            2 -> graphics.scale(-1.0, 1.0)
            EXIF_ROTATE_180 -> graphics.rotate(Math.PI)
            EXIF_FLIP_VERTICAL -> graphics.scale(1.0, -1.0)
            EXIF_TRANSPOSE -> graphics.transform(AffineTransform(0.0, 1.0, 1.0, 0.0, 0.0, 0.0))
            EXIF_ROTATE_90 -> graphics.rotate(Math.PI / 2)
            EXIF_TRANSVERSE -> graphics.transform(AffineTransform(0.0, -1.0, -1.0, 0.0, 0.0, 0.0))
            EXIF_ROTATE_270 -> graphics.rotate(-Math.PI / 2)
        }
        graphics.drawImage(decoded, -width / 2, -height / 2, width, height, null)
    } finally {
        graphics.dispose()
    }
}

private fun encodeAtCanvasQualities(target: BufferedImage): PreparedCanvasImage? {
    for (quality in listOf(JPEG_QUALITY_HIGH, JPEG_QUALITY_BALANCED, JPEG_QUALITY_MEDIUM, JPEG_QUALITY_LOW, JPEG_QUALITY_MINIMUM)) {
        val output = ByteArrayOutputStream()
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        try {
            MemoryCacheImageOutputStream(output).use { stream ->
                writer.output = stream
                val parameters =
                    writer.defaultWriteParam.apply {
                        compressionMode = ImageWriteParam.MODE_EXPLICIT
                        compressionQuality = quality
                    }
                writer.write(null, IIOImage(target, null, null), parameters)
                stream.flush()
            }
        } finally {
            writer.dispose()
        }
        val bytes = output.toByteArray()
        if (bytes.size <= CanvasAssetLimits.MAX_PHOTO_BYTES) return PreparedCanvasImage(bytes, target.width, target.height)
    }
    return null
}

private const val MAX_EXPORT_EDGE = 4096
private const val MAX_SOURCE_EDGE = 32768
private const val MAX_SOURCE_PIXELS = 100_000_000
private const val MAX_PREPARED_EDGE = 1024
private const val MEDIUM_PREPARED_EDGE = 768
private const val MIN_PREPARED_EDGE = 512
private const val EXIF_ROTATE_180 = 3
private const val EXIF_FLIP_VERTICAL = 4
private const val EXIF_TRANSPOSE = 5
private const val EXIF_ROTATE_90 = 6
private const val EXIF_TRANSVERSE = 7
private const val EXIF_ROTATE_270 = 8
private const val JPEG_QUALITY_HIGH = .88f
private const val JPEG_QUALITY_BALANCED = .72f
private const val JPEG_QUALITY_MEDIUM = .56f
private const val JPEG_QUALITY_LOW = .40f
private const val JPEG_QUALITY_MINIMUM = .28f
private const val SUBSAMPLE_ROUNDING_OFFSET = 1023
