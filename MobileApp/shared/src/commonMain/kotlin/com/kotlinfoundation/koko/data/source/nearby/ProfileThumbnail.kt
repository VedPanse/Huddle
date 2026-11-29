package com.kotlinfoundation.koko.data.source.nearby

/** Platform decoders sample a central source region before allocating the final 128px JPEG. */
internal expect suspend fun encodeProfileThumbnail(source: ByteArray): ByteArray

/** Reads only JPEG's bounded EXIF orientation field; malformed or absent metadata means upright. */
internal fun profilePhotoOrientation(bytes: ByteArray): Int {
    fun byte(offset: Int): Int = bytes[offset].toInt() and 0xff

    fun word(offset: Int): Int = byte(offset) * 256 + byte(offset + 1)
    if (bytes.size < 4 || word(0) != 0xffd8) return 1
    var offset = 2
    while (offset + 4 < bytes.size && byte(offset) == 0xff) {
        while (offset < bytes.size && byte(offset) == 0xff) offset++
        if (offset + 2 >= bytes.size) return 1
        val marker = byte(offset++)
        if (marker == 0xda || marker == 0xd9) return 1
        if (marker == 0x01 || marker in 0xd0..0xd7) continue
        val length = word(offset)
        if (length < 2 || length > bytes.size - offset) return 1
        if (marker == 0xe1 && length >= 16 && bytes.copyOfRange(offset + 2, offset + 8).contentEquals(EXIF_HEADER)) {
            return tiffOrientation(bytes, offset + 8, offset + length)
        }
        offset += length
    }
    return 1
}

private val EXIF_HEADER = byteArrayOf(0x45, 0x78, 0x69, 0x66, 0, 0)

private fun tiffOrientation(
    bytes: ByteArray,
    start: Int,
    end: Int,
): Int {
    if (end - start < 8) return 1
    val littleEndian = bytes[start] == 0x49.toByte() && bytes[start + 1] == 0x49.toByte()
    if (!littleEndian && !(bytes[start] == 0x4d.toByte() && bytes[start + 1] == 0x4d.toByte())) return 1

    fun unsigned(
        offset: Int,
        count: Int,
    ): Long {
        var result = 0L
        repeat(count) { i ->
            val index = if (littleEndian) offset + count - 1 - i else offset + i
            result = result * 256 + (bytes[index].toInt() and 0xff)
        }
        return result
    }
    if (unsigned(start + 2, 2) != 42L) return 1
    val relative = unsigned(start + 4, 4)
    if (relative > end - start - 2L) return 1
    val directory = start + relative.toInt()
    val entries = unsigned(directory, 2).toInt()
    var offset = directory + 2
    repeat(entries) {
        if (offset > end - 12) return 1
        if (unsigned(offset, 2) == 0x112L && unsigned(offset + 2, 2) == 3L && unsigned(offset + 4, 4) == 1L) {
            return unsigned(offset + 8, 2).toInt().takeIf { it in 1..8 } ?: 1
        }
        offset += 12
    }
    return 1
}
