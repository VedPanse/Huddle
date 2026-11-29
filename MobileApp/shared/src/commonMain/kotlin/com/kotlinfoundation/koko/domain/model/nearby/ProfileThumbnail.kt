package com.kotlinfoundation.koko.domain.model.nearby

/**
 * Checks the JPEG frame dimensions before any platform bitmap decoder can allocate pixels.
 * Only 8-bit baseline/progressive grayscale or RGB thumbnails are accepted.
 */
internal fun requireSafeProfileThumbnail(bytes: List<Byte>) {
    if (bytes.isNotEmpty()) {
        require(bytes.size in MIN_JPEG_BYTES..NearbyLimits.MAX_PHOTO_BYTES) { "The profile thumbnail must be at most 16 KiB." }
        ProfileThumbnail(bytes).validate()
    }
}

/** Reads only segment headers; compressed scan bytes never reach a platform decoder before validation. */
private class ProfileThumbnail(
    private val bytes: List<Byte>,
) {
    private var frameFound = false

    fun validate() {
        require(word(0) == START_OF_IMAGE && word(bytes.size - MARKER_BYTES) == END_OF_IMAGE) {
            "The profile thumbnail must be a JPEG."
        }
        var offset = MARKER_BYTES
        while (offset < bytes.size - MARKER_BYTES) {
            require(byte(offset) == MARKER_PREFIX) { "Invalid JPEG marker." }
            while (offset < bytes.size - MARKER_BYTES && byte(offset) == MARKER_PREFIX) offset++
            val marker = byte(offset++)
            require(marker !in INVALID_FRAME_MARKERS) { "Invalid JPEG frame." }
            if (marker == TEMPORARY_MARKER || marker in FIRST_RESTART_MARKER..LAST_RESTART_MARKER) continue
            require(offset + SEGMENT_LENGTH_BYTES <= bytes.size - MARKER_BYTES) { "Truncated JPEG segment." }
            val length = word(offset)
            require(length >= SEGMENT_LENGTH_BYTES && offset + length <= bytes.size - MARKER_BYTES) { "Invalid JPEG segment length." }
            if (isFrameMarker(marker)) validateFrame(marker, offset, length)
            if (marker == START_OF_SCAN) {
                require(frameFound) { "JPEG dimensions are missing." }
                return
            }
            offset += length
        }
        error("JPEG scan data is missing.")
    }

    private fun isFrameMarker(marker: Int): Boolean = marker in FIRST_FRAME_MARKER..LAST_FRAME_MARKER && marker !in NON_FRAME_MARKERS

    private fun validateFrame(
        marker: Int,
        offset: Int,
        length: Int,
    ) {
        require(!frameFound && marker in SUPPORTED_FRAME_MARKERS) { "Unsupported JPEG frame." }
        require(length >= MIN_FRAME_LENGTH && byte(offset + PRECISION_OFFSET) == SAMPLE_PRECISION_BITS) { "Unsupported JPEG precision." }
        val height = word(offset + HEIGHT_OFFSET)
        val width = word(offset + WIDTH_OFFSET)
        val components = byte(offset + COMPONENT_COUNT_OFFSET)
        require(width in 1..NearbyLimits.MAX_PHOTO_DIMENSION && height in 1..NearbyLimits.MAX_PHOTO_DIMENSION) {
            "The profile thumbnail must be no larger than 192 × 192 pixels."
        }
        require(components in SUPPORTED_COMPONENT_COUNTS && length == FRAME_HEADER_BYTES + components * COMPONENT_DESCRIPTOR_BYTES) {
            "Unsupported JPEG components."
        }
        frameFound = true
    }

    private fun byte(index: Int): Int = bytes[index].toInt() and BYTE_MASK

    private fun word(index: Int): Int = byte(index) * BYTE_RADIX + byte(index + 1)
}

private const val MIN_JPEG_BYTES = 4
private const val BYTE_MASK = 0xff
private const val BYTE_RADIX = 256
private const val MARKER_BYTES = 2
private const val START_OF_IMAGE = 0xffd8
private const val END_OF_IMAGE = 0xffd9
private const val MARKER_PREFIX = 0xff
private const val TEMPORARY_MARKER = 0x01
private const val FIRST_RESTART_MARKER = 0xd0
private const val LAST_RESTART_MARKER = 0xd7
private const val SEGMENT_LENGTH_BYTES = 2
private const val FIRST_FRAME_MARKER = 0xc0
private const val LAST_FRAME_MARKER = 0xcf
private const val START_OF_SCAN = 0xda
private const val MIN_FRAME_LENGTH = 11
private const val PRECISION_OFFSET = 2
private const val SAMPLE_PRECISION_BITS = 8
private const val HEIGHT_OFFSET = 3
private const val WIDTH_OFFSET = 5
private const val COMPONENT_COUNT_OFFSET = 7
private const val FRAME_HEADER_BYTES = 8
private const val COMPONENT_DESCRIPTOR_BYTES = 3
private val INVALID_FRAME_MARKERS = setOf(0, 0xd8, 0xd9)
private val NON_FRAME_MARKERS = setOf(0xc4, 0xc8, 0xcc)
private val SUPPORTED_FRAME_MARKERS = setOf(0xc0, 0xc2)
private val SUPPORTED_COMPONENT_COUNTS = setOf(1, 3)
