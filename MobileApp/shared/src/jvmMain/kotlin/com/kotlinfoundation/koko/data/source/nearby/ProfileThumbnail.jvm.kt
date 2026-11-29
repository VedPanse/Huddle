package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits
import java.awt.Color
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.MemoryCacheImageOutputStream

internal actual suspend fun encodeProfileThumbnail(source: ByteArray): ByteArray {
    val region =
        try {
            readCenterRegion(source)
        } catch (error: IOException) {
            throw IllegalArgumentException("This photo could not be read. Choose another JPEG or PNG image.", error)
        }
    try {
        val thumbnail = renderThumbnail(region, profilePhotoOrientation(source))
        try {
            return encodeJpeg(thumbnail)
        } finally {
            thumbnail.flush()
        }
    } finally {
        region.flush()
    }
}

private fun readCenterRegion(source: ByteArray): BufferedImage {
    ImageIO.createImageInputStream(ByteArrayInputStream(source)).use { input ->
        requireNotNull(input) { "This photo could not be read. Choose another image." }
        val readers = ImageIO.getImageReaders(input)
        require(readers.hasNext()) { "Choose a JPEG or PNG photo supported by this computer." }
        val reader = readers.next()
        try {
            reader.setInput(input, true, true)
            val width = reader.getWidth(0)
            val height = reader.getHeight(0)
            val side = minOf(width, height)
            require(side > 0) { "This photo has no readable pixels." }
            val parameters =
                reader.defaultReadParam.apply {
                    sourceRegion = Rectangle((width - side) / 2, (height - side) / 2, side, side)
                    val sample = (side / THUMBNAIL_SIZE).coerceAtLeast(1)
                    setSourceSubsampling(sample, sample, 0, 0)
                }
            return reader.read(0, parameters)
        } finally {
            reader.dispose()
        }
    }
}

private fun renderThumbnail(
    region: BufferedImage,
    orientation: Int,
): BufferedImage {
    val target = BufferedImage(THUMBNAIL_SIZE, THUMBNAIL_SIZE, BufferedImage.TYPE_INT_RGB)
    val graphics = target.createGraphics()
    try {
        graphics.color = Color.BLACK
        graphics.fillRect(0, 0, THUMBNAIL_SIZE, THUMBNAIL_SIZE)
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        graphics.translate(THUMBNAIL_SIZE / 2.0, THUMBNAIL_SIZE / 2.0)
        when (orientation) {
            2 -> graphics.scale(-1.0, 1.0)
            EXIF_ROTATE_180 -> graphics.rotate(Math.PI)
            EXIF_FLIP_VERTICAL -> graphics.scale(1.0, -1.0)
            EXIF_TRANSPOSE -> graphics.transform(AffineTransform(0.0, 1.0, 1.0, 0.0, 0.0, 0.0))
            EXIF_ROTATE_90 -> graphics.rotate(Math.PI / 2)
            EXIF_TRANSVERSE -> graphics.transform(AffineTransform(0.0, -1.0, -1.0, 0.0, 0.0, 0.0))
            EXIF_ROTATE_270 -> graphics.rotate(-Math.PI / 2)
        }
        graphics.drawImage(region, -THUMBNAIL_SIZE / 2, -THUMBNAIL_SIZE / 2, THUMBNAIL_SIZE, THUMBNAIL_SIZE, null)
    } finally {
        graphics.dispose()
    }
    return target
}

private fun encodeJpeg(thumbnail: BufferedImage): ByteArray {
    val writers = ImageIO.getImageWritersByFormatName("jpeg")
    check(writers.hasNext()) { "This computer cannot prepare JPEG profile photos." }
    val writer = writers.next()
    try {
        val qualities =
            listOf(
                THUMBNAIL_JPEG_QUALITY_HIGH,
                THUMBNAIL_JPEG_QUALITY_BALANCED,
                THUMBNAIL_JPEG_QUALITY_LOW,
                THUMBNAIL_JPEG_QUALITY_MINIMUM,
            )
        for (quality in qualities) {
            val output = ByteArrayOutputStream()
            MemoryCacheImageOutputStream(output).use { stream ->
                writer.output = stream
                val parameters =
                    writer.defaultWriteParam.apply {
                        compressionMode = ImageWriteParam.MODE_EXPLICIT
                        compressionQuality = quality
                    }
                writer.write(null, IIOImage(thumbnail, null, null), parameters)
                stream.flush()
            }
            val bytes = output.toByteArray()
            if (bytes.size <= NearbyLimits.MAX_PHOTO_BYTES) return bytes
            writer.reset()
        }
        throw IllegalArgumentException("This photo could not be made small enough. Choose another image.")
    } finally {
        writer.dispose()
    }
}

private const val THUMBNAIL_SIZE = 128

private const val THUMBNAIL_JPEG_QUALITY_HIGH = .88f
private const val THUMBNAIL_JPEG_QUALITY_BALANCED = .76f
private const val THUMBNAIL_JPEG_QUALITY_LOW = .64f
private const val THUMBNAIL_JPEG_QUALITY_MINIMUM = .52f
private const val EXIF_ROTATE_180 = 3
private const val EXIF_FLIP_VERTICAL = 4
private const val EXIF_TRANSPOSE = 5
private const val EXIF_ROTATE_90 = 6
private const val EXIF_TRANSVERSE = 7
private const val EXIF_ROTATE_270 = 8
