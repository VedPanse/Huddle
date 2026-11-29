package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import kotlinx.coroutines.flow.MutableStateFlow

/** Bounds decoded display bytes and photo priority independently from durable media storage. */
internal class CanvasMediaDisplay(
    private val state: MutableStateFlow<CanvasLiveState>,
) {
    private var localViewport: CanvasBounds? = null

    fun clearViewport() {
        localViewport = null
    }

    fun updateViewport(viewport: CanvasBounds): Boolean {
        val changed = localViewport != viewport
        if (changed) localViewport = viewport
        return changed
    }

    fun shouldCache(
        asset: CanvasAsset,
        requestedAssets: Set<String>,
    ): Boolean =
        when (asset.kind) {
            CanvasAssetKind.PHOTO -> asset.id in prioritizedPhotoIds()
            CanvasAssetKind.FILE -> asset.id in requestedAssets
        }

    fun prioritizedPhotoIds(): List<String> {
        val photos =
            state.value.document.elements
                .filter { it.content is CanvasContent.Photo }
        val viewport = localViewport
        val ordered =
            if (viewport == null) {
                photos
            } else {
                photos.sortedWith(
                    compareBy<CanvasElement> { element ->
                        val bounds = element.bounds
                        val intersectsViewport =
                            bounds.x <= viewport.x + viewport.width && bounds.x + bounds.width >= viewport.x &&
                                bounds.y <= viewport.y + viewport.height && bounds.y + bounds.height >= viewport.y
                        !intersectsViewport
                    }.thenBy { element ->
                        val dx = element.bounds.center.x - viewport.center.x
                        val dy = element.bounds.center.y - viewport.center.y
                        dx * dx + dy * dy
                    },
                )
            }
        return ordered.map { (it.content as CanvasContent.Photo).assetId }.distinct().take(MAX_CACHED_ASSETS)
    }

    fun cacheAsset(
        id: String,
        bytes: ByteArray,
    ) {
        require(bytes.size <= MAX_MEDIA_BYTES) { "The media asset is too large." }
        val cache =
            state.value.assets
                .toMutableMap()
                .apply { remove(id) }
        while (
            cache.isNotEmpty() &&
            (cache.size >= MAX_CACHED_ASSETS || cache.values.sumOf { it.size.toLong() } + bytes.size > MAX_CACHED_BYTES)
        ) {
            cache.remove(cache.keys.first())
        }
        cache[id] = bytes.copyOf()
        state.value = state.value.copy(assets = cache.toMap())
    }
}

private const val MAX_CACHED_ASSETS = 32
private const val MAX_CACHED_BYTES = 8L * 1024 * 1024
private const val MAX_MEDIA_BYTES = 2 * 1024 * 1024
