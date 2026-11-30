package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Owns deferred explicit byte requests and wire metadata, invoked only under the room mutex. */
internal class CanvasMediaTransfers(
    private val state: MutableStateFlow<CanvasLiveState>,
    private val context: () -> CanvasRoomContext,
    private val assets: CanvasAssetRepository?,
    private val unavailableRestoredFiles: () -> Set<String>,
    private val send: suspend (String, CanvasWireMessage) -> Unit,
    private val queue: (CanvasRoomTransfer) -> Unit,
) {
    private val deferredAssetRequests = mutableSetOf<Pair<String, String>>()

    fun clear() {
        deferredAssetRequests.clear()
    }

    fun disconnected(endpoint: String) {
        deferredAssetRequests.removeAll { it.first == endpoint }
    }

    suspend fun receiveRequest(
        endpoint: String,
        assetId: String,
    ) {
        if (assetId in state.value.document.assetIds) {
            val asset = assets?.get(assetId)?.getOrNull()
            if (asset != null) {
                if (asset.kind != CanvasAssetKind.PHOTO) {
                    send(endpoint, CanvasErrorResponse(context().activityId, "", "This photo is unavailable.", refreshRequired = false))
                    return
                }
                queueAsset(endpoint, asset)
            } else {
                if (assetId in unavailableRestoredFiles()) {
                    // The current wire request has no nonce. Report scoped availability through the
                    // existing error path; do not pretend this identifies a particular UI retry.
                    send(
                        endpoint,
                        CanvasErrorResponse(context().activityId, "", UNAVAILABLE_MEDIA_MESSAGE, refreshRequired = false),
                    )
                }
                require(deferredAssetRequests.size < MAX_ASSET_REFERENCES || endpoint to assetId in deferredAssetRequests) {
                    "Too many pending media requests."
                }
                deferredAssetRequests += endpoint to assetId
            }
        }
    }

    fun queueAsset(
        endpoint: String,
        asset: CanvasAsset,
    ) {
        require(asset.kind == CanvasAssetKind.PHOTO) { "Files use bounded resumable pages." }
        val metadata =
            buildJsonObject {
                put("id", asset.id)
                put("name", asset.name)
                put("mime", asset.mimeType)
                put("width", asset.width)
                put("height", asset.height)
                put("sha256", asset.sha256)
                put("kind", asset.kind.name)
            }.toString()
        queue(CanvasRoomTransfer(endpoint, context().activityId, "asset", metadata, asset.bytes.toByteArray()))
    }

    fun serveAssetRequests(asset: CanvasAsset) {
        val waiting = deferredAssetRequests.filter { it.second == asset.id }
        deferredAssetRequests.removeAll(waiting.toSet())
        if (asset.id in state.value.document.assetIds) {
            waiting.filter { context().isAllowed(it.first) }.forEach { queueAsset(it.first, asset) }
        }
    }
}

internal const val UNAVAILABLE_MEDIA_MESSAGE = "This media is not stored on the host device. Ask its owner to share it again."
private const val MAX_ASSET_REFERENCES = 256
