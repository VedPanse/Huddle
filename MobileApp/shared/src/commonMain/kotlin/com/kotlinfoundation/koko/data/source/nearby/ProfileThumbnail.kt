package com.kotlinfoundation.koko.data.source.nearby

/** Platform decoders sample a central source region before allocating the final 128px JPEG. */
internal expect suspend fun encodeProfileThumbnail(source: ByteArray): ByteArray

/** Reads only JPEG's bounded EXIF orientation field; malformed or absent metadata means upright. */
internal fun profilePhotoOrientation(bytes: ByteArray): Int = ExifOrientationReader(bytes).read()

/** Bounded header reader; it never decodes pixels or follows offsets outside the EXIF segment. */
private class ExifOrientationReader(
    private val bytes: ByteArray,
) {
    fun read(): Int {
        if (bytes.size < MIN_JPEG_BYTES || word(0) != START_OF_IMAGE) return UPRIGHT
        while (!finished && orientation == null && canReadMarker()) readSegment()
        return orientation ?: UPRIGHT
    }

    private var offset = MARKER_BYTES
    private var finished = false
    private var orientation: Int? = null

    private fun canReadMarker(): Boolean = offset + SEGMENT_PREFIX_BYTES < bytes.size && byte(offset) == MARKER_PREFIX

    private fun readSegment() {
        while (offset < bytes.size && byte(offset) == MARKER_PREFIX) offset++
        if (offset + SEGMENT_LENGTH_BYTES >= bytes.size) {
            finished = true
        } else {
            when (val marker = byte(offset++)) {
                START_OF_SCAN, END_OF_IMAGE_MARKER -> finished = true
                TEMPORARY_MARKER, in FIRST_RESTART_MARKER..LAST_RESTART_MARKER -> Unit
                else -> readPayload(marker)
            }
        }
    }

    private fun readPayload(marker: Int) {
        val length = word(offset)
        if (length < SEGMENT_LENGTH_BYTES || length > bytes.size - offset) {
            finished = true
        } else {
            if (isExifSegment(marker, offset, length)) orientation = tiffOrientation(offset + EXIF_TIFF_OFFSET, offset + length)
            offset += length
        }
    }

    private fun isExifSegment(
        marker: Int,
        offset: Int,
        length: Int,
    ): Boolean =
        marker == EXIF_MARKER && length >= MIN_EXIF_LENGTH &&
            bytes.copyOfRange(offset + SEGMENT_LENGTH_BYTES, offset + EXIF_TIFF_OFFSET).contentEquals(EXIF_HEADER)

    private fun tiffOrientation(
        start: Int,
        end: Int,
    ): Int =
        if (end - start < TIFF_HEADER_BYTES) {
            UPRIGHT
        } else {
            val littleEndian = bytes[start] == LITTLE_ENDIAN_MARKER && bytes[start + 1] == LITTLE_ENDIAN_MARKER
            val bigEndian = bytes[start] == BIG_ENDIAN_MARKER && bytes[start + 1] == BIG_ENDIAN_MARKER
            if (!littleEndian && !bigEndian) UPRIGHT else TiffOrientationReader(bytes, start, end, littleEndian).read()
        }

    private fun byte(offset: Int): Int = bytes[offset].toInt() and BYTE_MASK

    private fun word(offset: Int): Int = byte(offset) * BYTE_RADIX + byte(offset + 1)
}

/** Reads one TIFF directory and returns the first matching orientation tag, including invalid values. */
private class TiffOrientationReader(
    private val bytes: ByteArray,
    private val start: Int,
    private val end: Int,
    private val littleEndian: Boolean,
) {
    fun read(): Int =
        if (unsigned(start + TIFF_MAGIC_OFFSET, SHORT_BYTES) != TIFF_MAGIC) {
            UPRIGHT
        } else {
            val relative = unsigned(start + DIRECTORY_OFFSET_OFFSET, INTEGER_BYTES)
            if (relative > end - start - DIRECTORY_COUNT_BYTES.toLong()) {
                UPRIGHT
            } else {
                val directory = start + relative.toInt()
                val entries = unsigned(directory, DIRECTORY_COUNT_BYTES).toInt()
                readEntries(directory + DIRECTORY_COUNT_BYTES, entries)
            }
        }

    private fun readEntries(
        first: Int,
        count: Int,
    ): Int {
        var offset = first
        var orientation: Int? = null
        var remaining = count
        while (remaining > 0 && orientation == null && offset <= end - DIRECTORY_ENTRY_BYTES) {
            if (isOrientationEntry(offset)) {
                orientation = unsigned(offset + ENTRY_VALUE_OFFSET, SHORT_BYTES).toInt().takeIf { it in 1..MAX_ORIENTATION } ?: UPRIGHT
            } else {
                offset += DIRECTORY_ENTRY_BYTES
            }
            remaining--
        }
        return orientation ?: UPRIGHT
    }

    private fun isOrientationEntry(offset: Int): Boolean =
        unsigned(offset, SHORT_BYTES) == ORIENTATION_TAG && unsigned(offset + ENTRY_TYPE_OFFSET, SHORT_BYTES) == SHORT_TYPE &&
            unsigned(offset + ENTRY_COUNT_OFFSET, INTEGER_BYTES) == 1L

    private fun unsigned(
        offset: Int,
        count: Int,
    ): Long {
        var result = 0L
        repeat(count) { i ->
            val index = if (littleEndian) offset + count - 1 - i else offset + i
            result = result * BYTE_RADIX + (bytes[index].toInt() and BYTE_MASK)
        }
        return result
    }
}

private const val UPRIGHT = 1
private const val MIN_JPEG_BYTES = 4
private const val BYTE_MASK = 0xff
private const val BYTE_RADIX = 256
private const val MARKER_BYTES = 2
private const val SEGMENT_PREFIX_BYTES = 4
private const val SEGMENT_LENGTH_BYTES = 2
private const val START_OF_IMAGE = 0xffd8
private const val MARKER_PREFIX = 0xff
private const val START_OF_SCAN = 0xda
private const val END_OF_IMAGE_MARKER = 0xd9
private const val TEMPORARY_MARKER = 0x01
private const val FIRST_RESTART_MARKER = 0xd0
private const val LAST_RESTART_MARKER = 0xd7
private const val EXIF_MARKER = 0xe1
private const val MIN_EXIF_LENGTH = 16
private const val EXIF_TIFF_OFFSET = 8
private const val TIFF_HEADER_BYTES = 8
private const val LITTLE_ENDIAN_MARKER: Byte = 0x49
private const val BIG_ENDIAN_MARKER: Byte = 0x4d
private const val TIFF_MAGIC_OFFSET = 2
private const val TIFF_MAGIC = 42L
private const val DIRECTORY_OFFSET_OFFSET = 4
private const val DIRECTORY_COUNT_BYTES = 2
private const val SHORT_BYTES = 2
private const val INTEGER_BYTES = 4
private const val DIRECTORY_ENTRY_BYTES = 12
private const val ENTRY_TYPE_OFFSET = 2
private const val ENTRY_COUNT_OFFSET = 4
private const val ENTRY_VALUE_OFFSET = 8
private const val ORIENTATION_TAG = 0x112L
private const val SHORT_TYPE = 3L
private const val MAX_ORIENTATION = 8
private val EXIF_HEADER = byteArrayOf(0x45, 0x78, 0x69, 0x66, 0, 0)
