package com.kotlinfoundation.koko.util.canvas

import androidx.compose.ui.graphics.ImageBitmap
import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits

internal expect suspend fun prepareCanvasImage(source: ByteArray): PreparedCanvasImage

internal expect suspend fun saveCanvasBytes(
    bytes: ByteArray,
    suggestedName: String,
): Boolean

internal expect fun encodeCanvasPng(image: ImageBitmap): ByteArray

internal fun canvasSafeFilename(name: String): String =
    name
        .map { if (it.isUnsafeCanvasFilenameCharacter()) '_' else it }
        .joinToString("")
        .trim()
        .trim('.')
        .take(MAX_CANVAS_FILENAME_LENGTH)
        .ifBlank { "canvas-file.bin" }

/** Reads bounded JPEG headers before any received photo reaches a platform bitmap decoder. */
internal fun canvasJpegDimensions(bytes: ByteArray): Pair<Int, Int> {
    require(bytes.size in JPEG_MIN_BYTES..CanvasAssetLimits.MAX_PHOTO_BYTES) { "The canvas photo is too large." }

    fun b(i: Int) = bytes[i].toInt() and BYTE_MASK

    fun word(i: Int) = b(i) * BYTE_RADIX + b(i + 1)
    require(word(0) == JPEG_START && word(bytes.size - JPEG_WORD_BYTES) == JPEG_END) { "Canvas previews must be JPEG images." }
    var offset = JPEG_WORD_BYTES
    var dimensions: Pair<Int, Int>? = null
    while (offset + JPEG_HEIGHT_OFFSET < bytes.size) {
        require(b(offset) == JPEG_MARKER_PREFIX) { "Invalid JPEG header." }
        while (offset < bytes.size && b(offset) == JPEG_MARKER_PREFIX) offset++
        require(offset < bytes.size)
        val marker = b(offset++)
        require(marker !in UNEXPECTED_JPEG_MARKERS) { "Unexpected JPEG metadata or marker." }
        if (marker == 1 || marker in JPEG_RESTART_MARKERS) continue
        require(offset + JPEG_WORD_BYTES <= bytes.size)
        val length = word(offset)
        require(length >= JPEG_WORD_BYTES && length <= bytes.size - offset) { "Invalid JPEG segment." }
        if (marker in JPEG_FRAME_MARKERS && marker !in JPEG_NON_FRAME_MARKERS) {
            dimensions =
                readJpegFrame(
                    marker = marker,
                    length = length,
                    previousDimensions = dimensions,
                    byte = ::b,
                    word = ::word,
                    offset = offset,
                )
        }
        if (marker == JPEG_START_SCAN) return requireNotNull(dimensions) { "JPEG dimensions are missing." }
        offset += length
    }
    error("JPEG image data is missing.")
}

internal fun validateCanvasPng(bytes: ByteArray) {
    require(bytes.size in PNG_MIN_BYTES..CanvasAssetLimits.MAX_EXPORT_BYTES) { "The PNG export is too large." }
    require(bytes.take(PNG_SIGNATURE_BYTES) == PNG_SIGNATURE) { "The renderer did not produce a PNG." }
    require(bytes.copyOfRange(PNG_HEADER_TYPE_OFFSET, PNG_WIDTH_OFFSET).decodeToString() == "IHDR") { "Invalid PNG export header." }

    fun integer(offset: Int): Long =
        (0 until PNG_WORD_BYTES).fold(0L) { value, i ->
            value * BYTE_RADIX +
                (bytes[offset + i].toInt() and BYTE_MASK)
        }

    val width = integer(PNG_WIDTH_OFFSET)
    val height = integer(PNG_HEIGHT_OFFSET)
    require(width in 1L..PNG_MAX_SIDE && height in 1L..PNG_MAX_SIDE && width * height <= PNG_MAX_PIXELS) {
        "Export a canvas at most 4096 pixels per side."
    }
    var offset = PNG_SIGNATURE_BYTES
    var sawData = false
    while (offset + PNG_CHUNK_OVERHEAD <= bytes.size) {
        val length = integer(offset)
        require(length <= bytes.size - offset - PNG_CHUNK_OVERHEAD.toLong()) { "Truncated PNG export." }
        val type = bytes.copyOfRange(offset + PNG_WORD_BYTES, offset + PNG_CHUNK_HEADER_BYTES).decodeToString()
        if (offset == PNG_SIGNATURE_BYTES) require(type == "IHDR" && length == PNG_IHDR_BYTES)
        if (type == "IDAT") sawData = true
        offset += length.toInt() + PNG_CHUNK_OVERHEAD
        if (type == "IEND") {
            require(length == 0L && offset == bytes.size && sawData) { "Invalid PNG export end." }
            return
        }
    }
    error("The PNG export has no complete image data.")
}

private const val MAX_CANVAS_FILENAME_LENGTH = 128
private const val BYTE_MASK = 255
private const val BYTE_RADIX = 256
private const val JPEG_MIN_BYTES = 4
private const val JPEG_WORD_BYTES = 2
private const val JPEG_MARKER_PREFIX = 255
private const val JPEG_START = 0xffd8
private const val JPEG_END = 0xffd9
private const val JPEG_SAMPLE_BITS = 8
private const val JPEG_HEIGHT_OFFSET = 3
private const val JPEG_WIDTH_OFFSET = 5
private const val JPEG_COMPONENTS_OFFSET = 7
private const val JPEG_MIN_FRAME_BYTES = 11
private const val JPEG_FRAME_HEADER_BYTES = 8
private const val JPEG_COMPONENT_BYTES = 3
private const val JPEG_MAX_SIDE = 1024
private const val JPEG_START_SCAN = 0xda
private val UNEXPECTED_JPEG_MARKERS = listOf(0, 0xd8, 0xd9, 0xe1, 0xed, 0xfe)
private val JPEG_RESTART_MARKERS = 0xd0..0xd7
private val JPEG_FRAME_MARKERS = 0xc0..0xcf
private val JPEG_NON_FRAME_MARKERS = listOf(0xc4, 0xc8, 0xcc)
private val SUPPORTED_JPEG_FRAMES = listOf(0xc0, 0xc2)
private val JPEG_COMPONENT_COUNTS = listOf(1, 3)
private const val PNG_MIN_BYTES = 33
private const val PNG_SIGNATURE_BYTES = 8
private val PNG_SIGNATURE = listOf(137, 80, 78, 71, 13, 10, 26, 10).map(Int::toByte)
private const val PNG_WORD_BYTES = 4
private const val PNG_HEADER_TYPE_OFFSET = 12
private const val PNG_WIDTH_OFFSET = 16
private const val PNG_HEIGHT_OFFSET = 20
private const val PNG_MAX_SIDE = 4096L
private const val PNG_MAX_PIXELS = 16_777_216
private const val PNG_CHUNK_OVERHEAD = 12
private const val PNG_CHUNK_HEADER_BYTES = 8
private const val PNG_IHDR_BYTES = 13L

private fun Char.isUnsafeCanvasFilenameCharacter(): Boolean = this < ' ' || this in UNSAFE_FILENAME_CHARACTERS

private val UNSAFE_FILENAME_CHARACTERS = setOf('\u007f', '/', '\\')

private fun readJpegFrame(
    marker: Int,
    length: Int,
    previousDimensions: Pair<Int, Int>?,
    byte: (Int) -> Int,
    word: (Int) -> Int,
    offset: Int,
): Pair<Int, Int> {
    require(
        marker in SUPPORTED_JPEG_FRAMES && previousDimensions == null &&
            length >= JPEG_MIN_FRAME_BYTES && byte(offset + JPEG_WORD_BYTES) == JPEG_SAMPLE_BITS,
    ) { "Unsupported JPEG frame." }
    val height = word(offset + JPEG_HEIGHT_OFFSET)
    val width = word(offset + JPEG_WIDTH_OFFSET)
    val components = byte(offset + JPEG_COMPONENTS_OFFSET)
    require(
        width in 1..JPEG_MAX_SIDE && height in 1..JPEG_MAX_SIDE &&
            components in JPEG_COMPONENT_COUNTS && length == JPEG_FRAME_HEADER_BYTES + components * JPEG_COMPONENT_BYTES,
    ) {
        "Invalid canvas photo dimensions."
    }
    return width to height
}
