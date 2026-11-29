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
    require(image.width in 1..4096 && image.height in 1..4096) { "Export a canvas at most 4096 pixels per side." }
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
    val decoded =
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
                    width in 1..32768 && height in 1..32768 && width.toLong() * height <= 100_000_000,
                ) { "This photo has unsupported dimensions." }
                val sample = ((maxOf(width, height).toLong() + 1023) / 1024).toInt().coerceAtLeast(1)
                reader.read(0, reader.defaultReadParam.apply { setSourceSubsampling(sample, sample, 0, 0) })
            } finally {
                reader.dispose()
            }
        }
    requireNotNull(decoded) { "This photo could not be decoded." }
    try {
        val orientation = profilePhotoOrientation(source)
        for (edge in listOf(1024, 768, 512)) {
            val scale = minOf(1.0, edge.toDouble() / maxOf(decoded.width, decoded.height))
            val width = (decoded.width * scale).roundToInt().coerceAtLeast(1)
            val height = (decoded.height * scale).roundToInt().coerceAtLeast(1)
            val target =
                BufferedImage(
                    if (orientation in
                        5..8
                    ) {
                        height
                    } else {
                        width
                    },
                    if (orientation in 5..8) width else height,
                    BufferedImage.TYPE_INT_RGB,
                )
            try {
                val graphics = target.createGraphics()
                try {
                    graphics.color = Color.WHITE
                    graphics.fillRect(0, 0, target.width, target.height)
                    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                    graphics.translate(target.width / 2.0, target.height / 2.0)
                    when (orientation) {
                        2 -> graphics.scale(-1.0, 1.0)
                        3 -> graphics.rotate(Math.PI)
                        4 -> graphics.scale(1.0, -1.0)
                        5 -> graphics.transform(AffineTransform(0.0, 1.0, 1.0, 0.0, 0.0, 0.0))
                        6 -> graphics.rotate(Math.PI / 2)
                        7 -> graphics.transform(AffineTransform(0.0, -1.0, -1.0, 0.0, 0.0, 0.0))
                        8 -> graphics.rotate(-Math.PI / 2)
                    }
                    graphics.drawImage(decoded, -width / 2, -height / 2, width, height, null)
                } finally {
                    graphics.dispose()
                }
                for (quality in listOf(.88f, .72f, .56f, .40f, .28f)) {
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
            } finally {
                target.flush()
            }
        }
        error("This photo could not be prepared within the canvas size limit.")
    } finally {
        decoded.flush()
    }
}

internal actual suspend fun saveCanvasBytes(
    bytes: ByteArray,
    suggestedName: String,
): Boolean = saveCanvasWithPicker(bytes, suggestedName)
