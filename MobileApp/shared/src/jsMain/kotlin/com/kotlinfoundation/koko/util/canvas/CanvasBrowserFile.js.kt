package com.kotlinfoundation.koko.util.canvas

import org.khronos.webgl.Int8Array
import org.khronos.webgl.set
import org.w3c.dom.ImageBitmapOptions
import org.w3c.files.File

internal actual fun canvasBrowserFile(
    bytes: ByteArray,
    name: String,
): File {
    val values = Int8Array(bytes.size)
    for (index in bytes.indices) values[index] = bytes[index]
    return File(arrayOf(values), name)
}

// The generated browser enum predates "from-image". Declare the current option explicitly so
// browsers apply EXIF rotation/mirroring before resizing rather than requesting the old "none".
internal actual fun canvasBrowserResizeOptions(
    width: Int,
    height: Int,
): ImageBitmapOptions = js("({imageOrientation: 'from-image', resizeWidth: width, resizeHeight: height, resizeQuality: 'high'})")
