package com.kotlinfoundation.koko.data.source.nearby

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import androidx.core.graphics.scale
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
        thumbnail = oriented.scale(THUMBNAIL_SIZE, THUMBNAIL_SIZE, filter = true)
        val qualities =
            listOf(
                THUMBNAIL_JPEG_QUALITY_HIGH,
                THUMBNAIL_JPEG_QUALITY_BALANCED,
                THUMBNAIL_JPEG_QUALITY_LOW,
                THUMBNAIL_JPEG_QUALITY_MINIMUM,
            )
        for (quality in qualities) {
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

// Keep the established platform parser and its IOException fallback; replacing it can change imported photo orientation.
@SuppressLint("ExifInterface")
private fun readOrientation(source: ByteArray): Int =
    try {
        ByteArrayInputStream(
            source,
        ).use {
            android.media.ExifInterface(it).getAttributeInt(
                android.media.ExifInterface.TAG_ORIENTATION,
                android.media.ExifInterface.ORIENTATION_NORMAL,
            )
        }
    } catch (_: IOException) {
        android.media.ExifInterface.ORIENTATION_NORMAL
    }

// These orientation constants belong to the retained platform parser; keep the same transform mapping.
@SuppressLint("ExifInterface")
private fun orientationMatrix(orientation: Int): Matrix =
    Matrix().apply {
        when (orientation) {
            android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> {
                setScale(-1f, 1f)
            }

            android.media.ExifInterface.ORIENTATION_ROTATE_180 -> {
                setRotate(HALF_TURN_DEGREES)
            }

            android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                setScale(1f, -1f)
            }

            android.media.ExifInterface.ORIENTATION_TRANSPOSE -> {
                setRotate(QUARTER_TURN_DEGREES)
                postScale(-1f, 1f)
            }

            android.media.ExifInterface.ORIENTATION_ROTATE_90 -> {
                setRotate(QUARTER_TURN_DEGREES)
            }

            android.media.ExifInterface.ORIENTATION_TRANSVERSE -> {
                setRotate(-QUARTER_TURN_DEGREES)
                postScale(-1f, 1f)
            }

            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> {
                setRotate(-QUARTER_TURN_DEGREES)
            }
        }
    }

private const val THUMBNAIL_SIZE = 128

private const val THUMBNAIL_JPEG_QUALITY_HIGH = 88
private const val THUMBNAIL_JPEG_QUALITY_BALANCED = 76
private const val THUMBNAIL_JPEG_QUALITY_LOW = 64
private const val THUMBNAIL_JPEG_QUALITY_MINIMUM = 52
private const val HALF_TURN_DEGREES = 180f
private const val QUARTER_TURN_DEGREES = 90f
