package com.kotlinfoundation.koko.util.canvas

import androidx.compose.ui.graphics.ImageBitmap
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.readBytes
import io.github.vinceglb.filekit.size

internal actual fun encodeCanvasPng(image: ImageBitmap): ByteArray = throw UnsupportedOperationException("Canvas PNG export is not supported in this browser yet.")

internal actual fun prepareCanvasImage(source: ByteArray): PreparedCanvasImage = throw UnsupportedOperationException("Canvas photo import is not supported in this browser yet.")
internal actual suspend fun saveCanvasBytes(bytes: ByteArray, suggestedName: String): Boolean = throw UnsupportedOperationException("Canvas downloads are not supported in this browser yet.")
internal actual suspend fun readCanvasSource(file: PlatformFile, maximum: Int): ByteArray {
    require(file.size() in 1..maximum.toLong()) { "This file exceeds the supported size limit." }
    return file.readBytes().also { require(it.size in 1..maximum) }
}
