package com.kotlinfoundation.koko.data.source.nearby

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.media.ExifInterface
import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

@Suppress("DEPRECATION") // The byte-array region decoder supports the app's API24 minimum.
internal actual suspend fun encodeProfileThumbnail(source: ByteArray): ByteArray {
    val decoder =
        try {
            BitmapRegionDecoder.newInstance(source, 0, source.size, false)
        } catch (error: IOException) {
            throw IllegalArgumentException("This photo could not be read. Choose a JPEG, PNG, or WebP image.", error)
        }
    try {
        val side = minOf(decoder.width, decoder.height)
        require(side > 0) { "This photo has no readable pixels." }
        var sample = 1
        while (side / sample / 2 >= THUMBNAIL_SIZE) sample *= 2
        val left = (decoder.width - side) / 2
        val top = (decoder.height - side) / 2
        val region =
            decoder.decodeRegion(
                Rect(left, top, left + side, top + side),
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                },
            ) ?: throw IllegalArgumentException("This photo could not be read. Choose another image.")
        return thumbnailFromRegion(region, readOrientation(source))
    } finally {
        decoder.recycle()
    }
}

private fun thumbnailFromRegion(
    region: Bitmap,
    orientation: Int,
): ByteArray {
    var oriented = region
    var thumbnail = region
    try {
        val matrix = orientationMatrix(orientation)
        if (!matrix.isIdentity) oriented = Bitmap.createBitmap(region, 0, 0, region.width, region.height, matrix, true)
        thumbnail = Bitmap.createScaledBitmap(oriented, THUMBNAIL_SIZE, THUMBNAIL_SIZE, true)
        for (quality in listOf(88, 76, 64, 52)) {
            val bytes =
                ByteArrayOutputStream().use { output ->
                    check(thumbnail.compress(Bitmap.CompressFormat.JPEG, quality, output)) { "This photo could not be prepared." }
                    output.toByteArray()
                }
            if (bytes.size <= NearbyLimits.MAX_PHOTO_BYTES) return bytes
        }
        throw IllegalArgumentException("This photo could not be made small enough. Choose another image.")
    } finally {
        if (thumbnail !== oriented && thumbnail !== region) thumbnail.recycle()
        if (oriented !== region) oriented.recycle()
        region.recycle()
    }
}

private fun readOrientation(source: ByteArray): Int =
    try {
        ByteArrayInputStream(
            source,
        ).use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
    } catch (_: IOException) {
        ExifInterface.ORIENTATION_NORMAL
    }

private fun orientationMatrix(orientation: Int): Matrix =
    Matrix().apply {
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> {
                setScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_ROTATE_180 -> {
                setRotate(180f)
            }

            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                setScale(1f, -1f)
            }

            ExifInterface.ORIENTATION_TRANSPOSE -> {
                setRotate(90f)
                postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_ROTATE_90 -> {
                setRotate(90f)
            }

            ExifInterface.ORIENTATION_TRANSVERSE -> {
                setRotate(-90f)
                postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_ROTATE_270 -> {
                setRotate(-90f)
            }
        }
    }

private const val THUMBNAIL_SIZE = 128
