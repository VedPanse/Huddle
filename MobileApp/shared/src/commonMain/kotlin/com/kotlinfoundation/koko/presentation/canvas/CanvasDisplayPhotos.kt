package com.kotlinfoundation.koko.presentation.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Prioritizes visible, nearby, frontmost photos; FILE cards never participate in image loading. */
internal fun visibleCanvasPhotoIds(
    document: CanvasDocument,
    viewport: CanvasBounds,
): List<String> =
    document.elements
        .asSequence()
        .filter { element ->
            if (element.content !is CanvasContent.Photo) return@filter false
            val angle = element.rotationDegrees * PI / HALF_CIRCLE_DEGREES
            val halfWidth = (abs(cos(angle)) * element.bounds.width + abs(sin(angle)) * element.bounds.height) / 2
            val halfHeight = (abs(sin(angle)) * element.bounds.width + abs(cos(angle)) * element.bounds.height) / 2
            val center = element.bounds.center
            center.x + halfWidth >= viewport.x && center.x - halfWidth <= viewport.x + viewport.width &&
                center.y + halfHeight >= viewport.y && center.y - halfHeight <= viewport.y + viewport.height
        }.sortedWith(
            compareBy<com.kotlinfoundation.koko.domain.model.canvas.CanvasElement> {
                val dx = it.bounds.center.x - viewport.center.x
                val dy = it.bounds.center.y - viewport.center.y
                dx * dx + dy * dy
            }.thenByDescending { it.zIndex },
        ).map { (it.content as CanvasContent.Photo).assetId }
        .distinct()
        .take(MAX_DISPLAY_PHOTOS)
        .toList()

/** A display cache is independent from export, which resolves every selected photo separately. */
internal fun boundedCanvasPhotoCache(
    ids: List<String>,
    available: Map<String, ByteArray>,
): Map<String, ByteArray> {
    val result = linkedMapOf<String, ByteArray>()
    var bytes = 0L
    for (id in ids.distinct().take(MAX_DISPLAY_PHOTOS)) {
        val image = available[id]
        if (image != null && bytes + image.size <= MAX_DISPLAY_PHOTO_BYTES) {
            result[id] = image
            bytes += image.size
        }
    }
    return result
}

internal const val MAX_DISPLAY_PHOTOS = 32
internal const val MAX_DISPLAY_PHOTO_BYTES = 8 * 1024 * 1024

private const val HALF_CIRCLE_DEGREES = 180
