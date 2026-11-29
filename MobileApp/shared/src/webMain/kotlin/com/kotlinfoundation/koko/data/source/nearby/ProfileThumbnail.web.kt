package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits
import com.kotlinfoundation.koko.util.canvas.prepareBrowserJpeg

internal actual suspend fun encodeProfileThumbnail(source: ByteArray): ByteArray =
    prepareBrowserJpeg(
        source = source,
        edgeSizes = listOf(128),
        maximumBytes = NearbyLimits.MAX_PHOTO_BYTES,
        square = true,
    ).bytes
