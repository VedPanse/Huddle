package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.util.canvas.prepareIosJpeg

/** Uses fresh, centered pixels rather than forwarding source metadata to nearby people. */
internal actual suspend fun encodeProfileThumbnail(source: ByteArray): ByteArray =
    prepareIosJpeg(
        source = source,
        maximumDimension = 128,
        maximumBytes = 16 * 1024,
        square = true,
    ).bytes
