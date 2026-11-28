package com.kotlinfoundation.koko.util.canvas

import androidx.compose.ui.graphics.ImageBitmap

internal actual fun encodeCanvasPng(image: ImageBitmap): ByteArray = throw UnsupportedOperationException("Canvas PNG export is not supported on this platform yet.")
internal actual fun prepareCanvasImage(source: ByteArray): PreparedCanvasImage = throw UnsupportedOperationException("Canvas photo import is not supported on this platform yet.")
