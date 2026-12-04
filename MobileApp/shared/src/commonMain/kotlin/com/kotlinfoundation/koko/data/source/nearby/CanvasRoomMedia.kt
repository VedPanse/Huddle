package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.repository.CanvasTransferCheckpointRepository
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Bounded media cache and explicit file requests; invoked only under the room mutex. */
internal class CanvasRoomMedia(
    private val state: MutableStateFlow<CanvasLiveState>,
    private val context: () -> CanvasRoomContext,
    private val assets: CanvasAssetRepository?,
    private val send: suspend (String, CanvasWireMessage) -> Unit,
    queue: (CanvasRoomTransfer) -> Unit,
    nowMillis: () -> Long,
    ensureTicker: () -> Unit,
    checkpoints: CanvasTransferCheckpointRepository? = null,
) {
    private val requestedAssets = mutableSetOf<String>()
    private val automaticPhotoRequests = mutableSetOf<String>()
    private val display = CanvasMediaDisplay(state)
    private val storage = CanvasRoomAssetStorage(assets, context)
    val transfers = CanvasMediaTransfers(state, context, assets, { storage.unavailableRestoredFiles }, send, queue)
    val files = CanvasFileTransfers(state, context, assets, nowMillis, send, queue, storage::acceptFile, ensureTicker, checkpoints)

    fun clear() {
        requestedAssets.clear()
        automaticPhotoRequests.clear()
        transfers.clear()
        files.clear()
        display.clearViewport()
        storage.clear()
    }

    suspend fun missingStoredFiles(document: CanvasDocument): Set<String> = storage.missingStoredFiles(document)

    fun restored(missingFiles: Set<String>) {
        storage.restored(missingFiles)
    }

    suspend fun disconnected(
        endpoint: String,
        hostDisconnected: Boolean,
        revoked: Boolean,
    ) {
        if (hostDisconnected) {
            requestedAssets.clear()
            automaticPhotoRequests.clear()
        }
        transfers.disconnected(endpoint)
        files.disconnected(endpoint, revoked)
    }

    suspend fun updateViewport(viewport: CanvasBounds) {
        if (display.updateViewport(viewport)) {
            ensurePhotos()
        }
    }

    suspend fun acceptBlob(
        endpoint: String,
        blob: CanvasBlobAssembler.Completed,
    ) {
        val metadata = canvasRoomMetadataJson.parseToJsonElement(blob.metadata).jsonObject
        require(metadata.getValue("kind").jsonPrimitive.content == CanvasAssetKind.PHOTO.name) {
            "File bytes require a resumable transfer."
        }
        val asset =
            CanvasAsset(
                metadata.getValue("id").jsonPrimitive.content,
                metadata.getValue("name").jsonPrimitive.content,
                metadata.getValue("mime").jsonPrimitive.content,
                metadata.getValue("width").jsonPrimitive.int,
                metadata.getValue("height").jsonPrimitive.int,
                metadata.getValue("sha256").jsonPrimitive.content,
                blob.bytes.toList(),
                CanvasAssetKind.valueOf(metadata.getValue("kind").jsonPrimitive.content),
            )
        storage.receive(asset, endpoint)
        if (display.shouldCache(asset)) {
            display.cacheAsset(asset.id, blob.bytes)
        }
        requestedAssets.remove(asset.id)
        automaticPhotoRequests.remove(asset.id)
        transfers.serveAssetRequests(asset)
        ensurePhotos()
    }

    suspend fun register(asset: CanvasAsset) {
        storage.register(asset)
        if (asset.kind == CanvasAssetKind.PHOTO) display.cacheAsset(asset.id, asset.bytes.toByteArray())
        // Registering an attachment is the sender's explicit share action. FILE bytes are never
        // pushed onward to other recipients; they request them after an explicit download action.
        if (asset.kind == CanvasAssetKind.FILE) {
            files.register(asset)
        } else {
            context().hostEndpoint?.let { transfers.queueAsset(it, asset) }
            transfers.serveAssetRequests(asset)
        }
    }

    suspend fun ensure(viewport: CanvasBounds? = null) {
        if (viewport != null) display.updateViewport(viewport)
        ensurePhotos()
    }

    /** Called only from document/camera/transfer events under the room mutex, never a state collector. */
    suspend fun ensurePhotos() {
        files.synchronize()
        val photoIds = display.prioritizedPhotoIds()
        val allPhotoIds =
            state.value.document.elements
                .mapNotNull { (it.content as? CanvasContent.Photo)?.assetId }
                .toSet()
        val cached = state.value.assets.filterKeys { it !in allPhotoIds || it in photoIds }
        if (cached.size != state.value.assets.size) state.value = state.value.copy(assets = cached)
        for (id in photoIds) {
            if (id !in state.value.assets && id !in requestedAssets) loadOrRequestAsset(id, automaticPhoto = true)
        }
    }

    /** FILE cards use this only after explicit download intent; ordinary board rendering skips them. */
    suspend fun request(id: String) {
        require(id in state.value.document.assetIds) { "This asset is not part of the admitted canvas." }
        loadOrRequestAsset(id)
    }

    private suspend fun loadOrRequestAsset(
        id: String,
        automaticPhoto: Boolean = false,
    ) {
        if (!automaticPhoto) {
            val hasFileCard =
                state.value.document.elements
                    .any { (it.content as? CanvasContent.FileCard)?.assetId == id }
            if (hasFileCard) {
                files.request(id)
                return
            }
        }
        val stored = assets?.get(id)?.getOrNull()
        if (stored != null) {
            if (stored.kind == CanvasAssetKind.PHOTO) display.cacheAsset(id, stored.bytes.toByteArray())
        } else if (id !in requestedAssets) {
            check(automaticPhoto || context().hostEndpoint != null) {
                UNAVAILABLE_MEDIA_MESSAGE
            }
            context().hostEndpoint?.let {
                if (automaticPhoto && automaticPhotoRequests.size >= MAX_AUTOMATIC_PHOTO_REQUESTS) return
                require(requestedAssets.size < MAX_ROOM_MEDIA_REFERENCES) { "Too many requested assets." }
                requestedAssets += id
                if (automaticPhoto) automaticPhotoRequests += id
                // A failed media request must release request slots for every transport exception, then rethrow unchanged.
                @Suppress("TooGenericExceptionCaught")
                try {
                    send(it, CanvasAssetRequest(context().activityId, id))
                } catch (error: Exception) {
                    requestedAssets.remove(id)
                    automaticPhotoRequests.remove(id)
                    throw error
                }
            }
        }
    }

    private companion object {
        const val MAX_AUTOMATIC_PHOTO_REQUESTS = 2
    }
}

internal const val MAX_ROOM_MEDIA_REFERENCES = 256
