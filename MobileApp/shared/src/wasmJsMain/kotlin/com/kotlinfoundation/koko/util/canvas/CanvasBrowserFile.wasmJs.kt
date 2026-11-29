package com.kotlinfoundation.koko.util.canvas

import io.github.vinceglb.filekit.utils.toJsArray
import org.w3c.dom.ImageBitmapOptions
import org.w3c.files.File

@OptIn(ExperimentalWasmJsInterop::class)
internal actual fun canvasBrowserFile(
    bytes: ByteArray,
    name: String,
): File = File(bytes.toJsArray(), name)

@OptIn(ExperimentalWasmJsInterop::class)
@JsFun("(width, height) => ({imageOrientation: 'from-image', resizeWidth: width, resizeHeight: height, resizeQuality: 'high'})")
internal actual external fun canvasBrowserResizeOptions(
    width: Int,
    height: Int,
): ImageBitmapOptions
