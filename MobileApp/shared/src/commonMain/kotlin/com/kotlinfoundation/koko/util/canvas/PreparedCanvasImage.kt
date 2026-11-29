package com.kotlinfoundation.koko.util.canvas

internal data class PreparedCanvasImage(
    // Native preparation owns a buffer instance; retain generated identity equality and copy semantics.
    @Suppress("ArrayInDataClass")
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
)
