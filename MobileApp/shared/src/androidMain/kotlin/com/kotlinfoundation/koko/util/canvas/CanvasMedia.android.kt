package com.kotlinfoundation.koko.util.canvas

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.graphics.createBitmap
import com.kotlinfoundation.koko.data.source.nearby.profilePhotoOrientation
import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

internal actual fun encodeCanvasPng(image: ImageBitmap): ByteArray {
    require(image.width in 1..MAX_EXPORT_EDGE && image.height in 1..MAX_EXPORT_EDGE) { "Export a canvas at most 4096 pixels per side." }
    val output = ByteArrayOutputStream()
    check(image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, LOSSLESS_PNG_QUALITY, output)) {
        "This device cannot encode the canvas export."
    }
    return output.toByteArray().also(::validateCanvasPng)
}

internal actual suspend fun prepareCanvasImage(source: ByteArray): PreparedCanvasImage {
    require(source.size in 1..CanvasAssetLimits.MAX_SOURCE_BYTES)
    val decoded = decodeCanvasImage(source)
    val matrix = canvasOrientationMatrix(source)
    var oriented = decoded
    try {
        if (!matrix.isIdentity) oriented = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        return encodeBoundedCanvasJpeg(oriented)
    } finally {
        if (oriented !== decoded) oriented.recycle()
        decoded.recycle()
    }
}

internal actual suspend fun saveCanvasBytes(
    bytes: ByteArray,
    suggestedName: String,
): Boolean = saveCanvasWithPicker(bytes, suggestedName)

private fun decodeCanvasImage(source: ByteArray): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(source, 0, source.size, bounds)
    require(
        bounds.outWidth in 1..MAX_SOURCE_EDGE && bounds.outHeight in 1..MAX_SOURCE_EDGE &&
            bounds.outWidth.toLong() * bounds.outHeight <= MAX_SOURCE_PIXELS,
    ) {
        "This photo has unsupported dimensions."
    }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample / 2 >= MAX_PREPARED_EDGE) sample *= 2
    return BitmapFactory.decodeByteArray(
        source,
        0,
        source.size,
        BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        },
    )
        ?: error("This photo could not be decoded.")
}

// Match the platform orientation reader and preserve its constants without adding another image parser.
@SuppressLint("ExifInterface")
private fun canvasOrientationMatrix(source: ByteArray): Matrix =
    Matrix().apply {
        when (profilePhotoOrientation(source)) {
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

private fun encodeBoundedCanvasJpeg(oriented: Bitmap): PreparedCanvasImage {
    for (edge in listOf(MAX_PREPARED_EDGE, MEDIUM_PREPARED_EDGE, MIN_PREPARED_EDGE)) {
        val scale = minOf(1f, edge.toFloat() / maxOf(oriented.width, oriented.height))
        val width = (oriented.width * scale).roundToInt().coerceAtLeast(1)
        val height = (oriented.height * scale).roundToInt().coerceAtLeast(1)
        val target = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            Canvas(target).apply {
                drawColor(Color.WHITE)
                drawBitmap(oriented, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
            }
            encodeAtCanvasQualities(target, width, height)?.let { return it }
        } finally {
            target.recycle()
        }
    }
    error("This photo could not be prepared within the canvas size limit.")
}

private fun encodeAtCanvasQualities(
    target: Bitmap,
    width: Int,
    height: Int,
): PreparedCanvasImage? {
    for (quality in listOf(JPEG_QUALITY_HIGH, JPEG_QUALITY_BALANCED, JPEG_QUALITY_MEDIUM, JPEG_QUALITY_LOW, JPEG_QUALITY_MINIMUM)) {
        val output = ByteArrayOutputStream()
        check(target.compress(Bitmap.CompressFormat.JPEG, quality, output)) { "This photo could not be prepared." }
        val bytes = output.toByteArray()
        if (bytes.size <= CanvasAssetLimits.MAX_PHOTO_BYTES) return PreparedCanvasImage(bytes, width, height)
    }
    return null
}

private const val MAX_EXPORT_EDGE = 4096
private const val MAX_SOURCE_EDGE = 32768
private const val MAX_SOURCE_PIXELS = 100_000_000
private const val MAX_PREPARED_EDGE = 1024
private const val MEDIUM_PREPARED_EDGE = 768
private const val MIN_PREPARED_EDGE = 512
private const val JPEG_QUALITY_HIGH = 88
private const val JPEG_QUALITY_BALANCED = 72
private const val JPEG_QUALITY_MEDIUM = 56
private const val JPEG_QUALITY_LOW = 40
private const val JPEG_QUALITY_MINIMUM = 28
private const val LOSSLESS_PNG_QUALITY = 100
private const val HALF_TURN_DEGREES = 180f
private const val QUARTER_TURN_DEGREES = 90f
