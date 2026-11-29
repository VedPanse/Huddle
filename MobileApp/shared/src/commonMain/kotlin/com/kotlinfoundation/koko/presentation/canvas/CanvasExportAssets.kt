package com.kotlinfoundation.koko.presentation.canvas

import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

/** Resolves every exported photo from durable assets, independently of the bounded display cache. */
internal suspend fun resolveCanvasExportAssets(
    document: CanvasDocument,
    load: suspend (String) -> CanvasAsset?,
    request: suspend (String) -> Unit,
    timeoutMillis: Long = 30_000,
): Map<String, ByteArray> {
    val ids = document.elements.mapNotNull { (it.content as? CanvasContent.Photo)?.assetId }.toSet()
    val result = linkedMapOf<String, ByteArray>()
    val requested = mutableSetOf<String>()
    var pixels = 0L
    var bytes = 0L
    val complete =
        withTimeoutOrNull(timeoutMillis.milliseconds) {
            while (result.size < ids.size) {
                for (id in ids.filterNot { it in result }) {
                    val asset = load(id)
                    if (asset == null) {
                        if (requested.add(id)) request(id)
                    } else {
                        require(asset.id == id && asset.kind == CanvasAssetKind.PHOTO) { "An exported photo is unavailable." }
                        pixels += asset.width.toLong() * asset.height
                        bytes += asset.bytes.size
                        require(
                            pixels <= 16_777_216 && bytes <= 16 * 1024 * 1024,
                        ) { "Export a smaller area or selection to include all photos safely." }
                        result[id] = asset.bytes.toByteArray()
                    }
                }
                if (result.size < ids.size) delay(100.milliseconds)
            }
            true
        } ?: false
    check(complete) { "Some photos have not finished arriving. Keep the host nearby and try exporting again." }
    return result
}
