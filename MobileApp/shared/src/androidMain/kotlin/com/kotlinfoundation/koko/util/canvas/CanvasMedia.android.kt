package com.kotlinfoundation.koko.util.canvas

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import com.kotlinfoundation.koko.data.source.nearby.profilePhotoOrientation
import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

internal actual fun encodeCanvasPng(image: ImageBitmap): ByteArray {
    require(image.width in 1..4096 && image.height in 1..4096) { "Export a canvas at most 4096 pixels per side." }
    val output = ByteArrayOutputStream()
    check(image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, output)) { "This device cannot encode the canvas export." }
    return output.toByteArray().also(::validateCanvasPng)
}

internal actual suspend fun prepareCanvasImage(source: ByteArray): PreparedCanvasImage {
    require(source.size in 1..CanvasAssetLimits.MAX_SOURCE_BYTES)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(source, 0, source.size, bounds)
    require(bounds.outWidth in 1..32768 && bounds.outHeight in 1..32768 && bounds.outWidth.toLong() * bounds.outHeight <= 100_000_000) {
        "This photo has unsupported dimensions."
    }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample / 2 >= 1024) sample *= 2
    val decoded =
        BitmapFactory.decodeByteArray(
            source,
            0,
            source.size,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        )
            ?: error("This photo could not be decoded.")
    val matrix =
        Matrix().apply {
            when (profilePhotoOrientation(source)) {
                2 -> {
                    setScale(-1f, 1f)
                }

                3 -> {
                    setRotate(180f)
                }

                4 -> {
                    setScale(1f, -1f)
                }

                5 -> {
                    setRotate(90f)
                    postScale(-1f, 1f)
                }

                6 -> {
                    setRotate(90f)
                }

                7 -> {
                    setRotate(-90f)
                    postScale(-1f, 1f)
                }

                8 -> {
                    setRotate(-90f)
                }
            }
        }
    var oriented = decoded
    try {
        if (!matrix.isIdentity) oriented = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        for (edge in listOf(1024, 768, 512)) {
            val scale = minOf(1f, edge.toFloat() / maxOf(oriented.width, oriented.height))
            val width = (oriented.width * scale).roundToInt().coerceAtLeast(1)
            val height = (oriented.height * scale).roundToInt().coerceAtLeast(1)
            val target = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                Canvas(target).apply {
                    drawColor(Color.WHITE)
                    drawBitmap(oriented, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
                }
                for (quality in listOf(88, 72, 56, 40, 28)) {
                    val output = ByteArrayOutputStream()
                    check(target.compress(Bitmap.CompressFormat.JPEG, quality, output)) { "This photo could not be prepared." }
                    val bytes = output.toByteArray()
                    if (bytes.size <= CanvasAssetLimits.MAX_PHOTO_BYTES) return PreparedCanvasImage(bytes, width, height)
                }
            } finally {
                target.recycle()
            }
        }
        error("This photo could not be prepared within the canvas size limit.")
    } finally {
        if (oriented !== decoded) oriented.recycle()
        decoded.recycle()
    }
}

internal actual suspend fun saveCanvasBytes(
    bytes: ByteArray,
    suggestedName: String,
): Boolean = saveCanvasWithPicker(bytes, suggestedName)
