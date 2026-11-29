@file:OptIn(ExperimentalWasmJsInterop::class)

package com.kotlinfoundation.koko.util.canvas

import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.impl.use
import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Uint8Array
import org.khronos.webgl.get
import org.w3c.dom.CanvasRenderingContext2D
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.ImageBitmapOptions
import org.w3c.files.Blob
import org.w3c.files.FileReader
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.js.JsAny
import kotlin.js.Promise
import kotlin.js.toJsNumber
import kotlin.js.toJsString
import kotlin.js.unsafeCast
import kotlin.math.roundToInt
import org.w3c.dom.ImageBitmap as BrowserImageBitmap

internal expect fun canvasBrowserResizeOptions(
    width: Int,
    height: Int,
): ImageBitmapOptions

/**
 * Inspects encoded dimensions before asking the browser to decode a resized bitmap. Only bounded
 * bitmap/canvas pixels enter the JPEG encoder; EXIF is applied by the browser, then discarded with
 * the original metadata. Both cancellation paths close a decoded bitmap, including a late promise.
 */
internal suspend fun prepareBrowserJpeg(
    source: ByteArray,
    edgeSizes: List<Int>,
    maximumBytes: Int,
    square: Boolean = false,
): PreparedCanvasImage =
    withContext(Dispatchers.Main) {
        require(
            edgeSizes.isNotEmpty() && edgeSizes.all { it in 1..1024 },
        ) { "Photo output dimensions must stay within the supported size limit." }
        require(maximumBytes in 1..CanvasAssetLimits.MAX_PHOTO_BYTES)
        require(source.size in 1..CanvasAssetLimits.MAX_SOURCE_BYTES) { "Choose a photo smaller than 20 MB." }
        currentCoroutineContext().ensureActive()
        val dimensions = inspectBrowserImage(source)
        val decodeEdge = if (square) 512 else edgeSizes.first()
        val scale = minOf(1.0, decodeEdge.toDouble() / maxOf(dimensions.first, dimensions.second))
        val width = (dimensions.first * scale).roundToInt().coerceAtLeast(1)
        val height = (dimensions.second * scale).roundToInt().coerceAtLeast(1)
        val bitmap =
            awaitBrowserBitmap(
                window.createImageBitmap(canvasBrowserFile(source, "huddle-source-image"), canvasBrowserResizeOptions(width, height)),
            )
        try {
            require(bitmap.width == width && bitmap.height == height) { "This browser could not resize the selected photo safely." }
            for (edge in edgeSizes) {
                currentCoroutineContext().ensureActive()
                val targetScale = minOf(1.0, edge.toDouble() / maxOf(width, height))
                val targetWidth = if (square) edge else (width * targetScale).roundToInt().coerceAtLeast(1)
                val targetHeight = if (square) edge else (height * targetScale).roundToInt().coerceAtLeast(1)
                val canvas = prepareBrowserCanvas(bitmap, targetWidth, targetHeight, square)
                try {
                    for (quality in listOf(0.88, 0.72, 0.56, 0.40, 0.28)) {
                        currentCoroutineContext().ensureActive()
                        val blob = encodeBrowserJpeg(canvas, quality)
                        if (blob.size.toDouble() !in 1.0..maximumBytes.toDouble()) continue
                        val bytes = readBrowserBlob(blob, maximumBytes)
                        require(
                            canvasJpegDimensions(bytes) == (targetWidth to targetHeight),
                        ) { "The browser returned an invalid prepared photo." }
                        return@withContext PreparedCanvasImage(bytes, targetWidth, targetHeight)
                    }
                } finally {
                    canvas.width = 0
                    canvas.height = 0
                }
            }
            error("This photo could not be prepared within the supported size limit.")
        } finally {
            bitmap.close()
        }
    }

private fun inspectBrowserImage(source: ByteArray): Pair<Int, Int> =
    Data.makeFromBytes(source).use { data ->
        Codec.makeFromData(data).use { codec ->
            val info = codec.imageInfo
            require(info.width in 1..32768 && info.height in 1..32768 && info.width.toLong() * info.height <= 100_000_000) {
                "This photo has unsupported dimensions."
            }
            if (codec.encodedOrigin.swapsWidthHeight()) info.height to info.width else info.width to info.height
        }
    }

private suspend fun awaitBrowserBitmap(promise: Promise<BrowserImageBitmap>): BrowserImageBitmap =
    suspendCancellableCoroutine { continuation ->
        promise.then<JsAny?>(
            onFulfilled = { bitmap ->
                if (continuation.isActive) continuation.resume(bitmap) { _, value, _ -> value.close() } else bitmap.close()
                null
            },
            onRejected = {
                if (continuation.isActive) {
                    continuation.resumeWithException(
                        IllegalArgumentException("This browser could not decode the selected photo."),
                    )
                }
                null
            },
        )
    }

private fun prepareBrowserCanvas(
    bitmap: BrowserImageBitmap,
    width: Int,
    height: Int,
    square: Boolean,
): HTMLCanvasElement {
    val canvas =
        (document.createElement("canvas") as HTMLCanvasElement).apply {
            this.width = width
            this.height = height
        }
    val context = requireNotNull(canvas.getContext("2d") as? CanvasRenderingContext2D) { "This browser cannot prepare canvas photos." }
    context.fillStyle = "#ffffff".toJsString()
    context.fillRect(0.0, 0.0, width.toDouble(), height.toDouble())
    if (square) {
        val side = minOf(bitmap.width, bitmap.height).toDouble()
        context.drawImage(
            bitmap,
            (bitmap.width - side) / 2,
            (bitmap.height - side) / 2,
            side,
            side,
            0.0,
            0.0,
            width.toDouble(),
            height.toDouble(),
        )
    } else {
        context.drawImage(bitmap, 0.0, 0.0, width.toDouble(), height.toDouble())
    }
    return canvas
}

private suspend fun encodeBrowserJpeg(
    canvas: HTMLCanvasElement,
    quality: Double,
): Blob =
    suspendCancellableCoroutine { continuation ->
        canvas.toBlob(
            { blob ->
                if (continuation.isActive) {
                    if (blob ==
                        null
                    ) {
                        continuation.resumeWithException(IllegalArgumentException("This browser could not encode the selected photo."))
                    } else {
                        continuation.resume(blob)
                    }
                }
            },
            "image/jpeg",
            quality.toJsNumber(),
        )
    }

/** A Blob is immutable; check its length before starting the bounded asynchronous read. */
internal suspend fun readBrowserBlob(
    blob: Blob,
    maximum: Int,
): ByteArray =
    withContext(Dispatchers.Main) {
        require(blob.size.toDouble() in 1.0..maximum.toDouble()) { "This photo exceeds the supported size limit." }
        suspendCancellableCoroutine { continuation ->
            val reader = FileReader()

            fun clearHandlers() {
                reader.onload = null
                reader.onerror = null
                reader.onabort = null
            }
            reader.onload = {
                clearHandlers()
                if (continuation.isActive) {
                    val buffer = reader.result?.unsafeCast<ArrayBuffer>()
                    if (buffer == null || buffer.byteLength !in 1..maximum) {
                        continuation.resumeWithException(IllegalArgumentException("The selected file could not be read safely."))
                    } else {
                        val values = Uint8Array(buffer)
                        continuation.resume(ByteArray(values.length) { values[it] })
                    }
                }
            }
            reader.onerror = {
                clearHandlers()
                if (continuation.isActive) {
                    continuation.resumeWithException(
                        IllegalArgumentException("The selected file could not be read."),
                    )
                }
            }
            reader.onabort = {
                clearHandlers()
                if (continuation.isActive) {
                    continuation.resumeWithException(
                        IllegalArgumentException("The selected file read was interrupted."),
                    )
                }
            }
            continuation.invokeOnCancellation {
                clearHandlers()
                if (reader.readyState == FileReader.LOADING) reader.abort()
            }
            if (continuation.isActive) reader.readAsArrayBuffer(blob)
        }
    }
