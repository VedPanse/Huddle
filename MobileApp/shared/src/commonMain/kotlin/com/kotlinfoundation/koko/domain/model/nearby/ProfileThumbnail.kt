package com.kotlinfoundation.koko.domain.model.nearby

/**
 * Checks the JPEG frame dimensions before any platform bitmap decoder can allocate pixels.
 * Only 8-bit baseline/progressive grayscale or RGB thumbnails are accepted.
 */
internal fun requireSafeProfileThumbnail(bytes: List<Byte>) {
    if (bytes.isEmpty()) return
    require(bytes.size in 4..NearbyLimits.MAX_PHOTO_BYTES) { "The profile thumbnail must be at most 16 KiB." }

    fun byte(index: Int): Int = bytes[index].toInt() and 0xff

    fun word(index: Int): Int = byte(index) * 256 + byte(index + 1)
    require(word(0) == 0xffd8 && word(bytes.size - 2) == 0xffd9) { "The profile thumbnail must be a JPEG." }
    var offset = 2
    var frameFound = false
    while (offset < bytes.size - 2) {
        require(byte(offset) == 0xff) { "Invalid JPEG marker." }
        while (offset < bytes.size - 2 && byte(offset) == 0xff) offset++
        val marker = byte(offset++)
        require(marker !in listOf(0, 0xd8, 0xd9)) { "Invalid JPEG frame." }
        if (marker == 0x01 || marker in 0xd0..0xd7) continue
        require(offset + 2 <= bytes.size - 2) { "Truncated JPEG segment." }
        val length = word(offset)
        require(length >= 2 && offset + length <= bytes.size - 2) { "Invalid JPEG segment length." }
        if (marker in 0xc0..0xcf && marker !in listOf(0xc4, 0xc8, 0xcc)) {
            require(!frameFound && marker in listOf(0xc0, 0xc2)) { "Unsupported JPEG frame." }
            require(length >= 11 && byte(offset + 2) == 8) { "Unsupported JPEG precision." }
            val height = word(offset + 3)
            val width = word(offset + 5)
            val components = byte(offset + 7)
            require(width in 1..NearbyLimits.MAX_PHOTO_DIMENSION && height in 1..NearbyLimits.MAX_PHOTO_DIMENSION) {
                "The profile thumbnail must be no larger than 192 × 192 pixels."
            }
            require(components in listOf(1, 3) && length == 8 + components * 3) { "Unsupported JPEG components." }
            frameFound = true
        }
        if (marker == 0xda) {
            require(frameFound) { "JPEG dimensions are missing." }
            return
        }
        offset += length
    }
    error("JPEG scan data is missing.")
}
