package com.kotlinfoundation.koko.util.canvas

import androidx.compose.ui.graphics.ImageBitmap
import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import io.github.vinceglb.filekit.PlatformFile

internal data class PreparedCanvasImage(
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
)

internal expect suspend fun prepareCanvasImage(source: ByteArray): PreparedCanvasImage

internal expect suspend fun saveCanvasBytes(
    bytes: ByteArray,
    suggestedName: String,
): Boolean

internal expect suspend fun readCanvasSource(
    file: PlatformFile,
    maximum: Int,
): ByteArray

internal expect fun encodeCanvasPng(image: ImageBitmap): ByteArray

internal fun canvasSafeFilename(name: String): String =
    name
        .map { if (it < ' ' || it == '\u007f' || it == '/' || it == '\\') '_' else it }
        .joinToString("")
        .trim()
        .trim('.')
        .take(128)
        .ifBlank { "canvas-file.bin" }

/** Reads bounded JPEG headers before any received photo reaches a platform bitmap decoder. */
internal fun canvasJpegDimensions(bytes: ByteArray): Pair<Int, Int> {
    require(bytes.size in 4..CanvasAssetLimits.MAX_PHOTO_BYTES) { "The canvas photo is too large." }

    fun b(i: Int) = bytes[i].toInt() and 255

    fun word(i: Int) = b(i) * 256 + b(i + 1)
    require(word(0) == 0xffd8 && word(bytes.size - 2) == 0xffd9) { "Canvas previews must be JPEG images." }
    var offset = 2
    var dimensions: Pair<Int, Int>? = null
    while (offset + 3 < bytes.size) {
        require(b(offset) == 255) { "Invalid JPEG header." }
        while (offset < bytes.size && b(offset) == 255) offset++
        require(offset < bytes.size)
        val marker = b(offset++)
        require(marker !in listOf(0, 0xd8, 0xd9, 0xe1, 0xed, 0xfe)) { "Unexpected JPEG metadata or marker." }
        if (marker == 1 || marker in 0xd0..0xd7) continue
        require(offset + 2 <= bytes.size)
        val length = word(offset)
        require(length >= 2 && length <= bytes.size - offset) { "Invalid JPEG segment." }
        if (marker in 0xc0..0xcf && marker !in listOf(0xc4, 0xc8, 0xcc)) {
            require(marker in listOf(0xc0, 0xc2) && dimensions == null && length >= 11 && b(offset + 2) == 8) { "Unsupported JPEG frame." }
            val height = word(offset + 3)
            val width = word(offset + 5)
            val components = b(offset + 7)
            require(width in 1..1024 && height in 1..1024 && components in listOf(1, 3) && length == 8 + components * 3) {
                "Invalid canvas photo dimensions."
            }
            dimensions = width to height
        }
        if (marker == 0xda) return requireNotNull(dimensions) { "JPEG dimensions are missing." }
        offset += length
    }
    error("JPEG image data is missing.")
}

internal fun validateCanvasPng(bytes: ByteArray) {
    require(bytes.size in 33..CanvasAssetLimits.MAX_EXPORT_BYTES) { "The PNG export is too large." }
    require(bytes.take(8) == listOf(137, 80, 78, 71, 13, 10, 26, 10).map(Int::toByte)) { "The renderer did not produce a PNG." }
    require(bytes.copyOfRange(12, 16).decodeToString() == "IHDR") { "Invalid PNG export header." }

    fun integer(offset: Int): Long = (0..3).fold(0L) { value, i -> value * 256 + (bytes[offset + i].toInt() and 255) }
    val width = integer(16)
    val height = integer(20)
    require(width in 1L..4096L && height in 1L..4096L && width * height <= 16_777_216) { "Export a canvas at most 4096 pixels per side." }
    var offset = 8
    var sawData = false
    while (offset + 12 <= bytes.size) {
        val length = integer(offset)
        require(length <= bytes.size - offset - 12L) { "Truncated PNG export." }
        val type = bytes.copyOfRange(offset + 4, offset + 8).decodeToString()
        if (offset == 8) require(type == "IHDR" && length == 13L)
        if (type == "IDAT") sawData = true
        offset += length.toInt() + 12
        if (type == "IEND") {
            require(length == 0L && offset == bytes.size && sawData) { "Invalid PNG export end." }
            return
        }
    }
    error("The PNG export has no complete image data.")
}
