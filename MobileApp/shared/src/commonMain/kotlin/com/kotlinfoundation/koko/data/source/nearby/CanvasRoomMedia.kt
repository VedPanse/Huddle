package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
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
) {
    private val requestedAssets = mutableSetOf<String>()
    private val automaticPhotoRequests = mutableSetOf<String>()
    private val assetOwners = mutableMapOf<String, String>()
    private var unavailableRestoredFiles = emptySet<String>()
    private val display = CanvasMediaDisplay(state)
    val transfers = CanvasMediaTransfers(state, context, assets, { unavailableRestoredFiles }, send, queue)

    fun clear() {
        requestedAssets.clear()
        automaticPhotoRequests.clear()
        transfers.clear()
        display.clearViewport()
        assetOwners.clear()
        unavailableRestoredFiles = emptySet()
    }

    suspend fun missingStoredFiles(document: CanvasDocument): Set<String> {
        val ids = document.elements.mapNotNull { (it.content as? CanvasContent.FileCard)?.assetId }.toSet()
        val available = assets?.availableFileIds(ids)?.getOrThrow().orEmpty()
        return ids - available
    }

    fun restored(missingFiles: Set<String>) {
        unavailableRestoredFiles = missingFiles.toSet()
    }

    fun disconnected(
        endpoint: String,
        hostDisconnected: Boolean,
    ) {
        if (hostDisconnected) {
            requestedAssets.clear()
            automaticPhotoRequests.clear()
        }
        transfers.disconnected(endpoint)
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
        require(assetOwners.size < MAX_ASSET_REFERENCES || asset.id in assetOwners) { "This huddle has too many media assets." }
        if (!context().isHost) {
            // Photos may finish before their element. FILE bytes always require explicit intent.
            require(
                asset.kind == CanvasAssetKind.PHOTO ||
                    (asset.id in requestedAssets && asset.id !in automaticPhotoRequests && asset.id in state.value.document.assetIds),
            ) { "Request this file explicitly before downloading it." }
        }
        val repository = requireNotNull(assets) { "Media storage is unavailable." }
        repository.storeReceived(asset).getOrThrow()
        unavailableRestoredFiles = unavailableRestoredFiles - asset.id
        assetOwners[asset.id] = endpoint
        if (display.shouldCache(asset, requestedAssets)) {
            display.cacheAsset(asset.id, blob.bytes)
        }
        requestedAssets.remove(asset.id)
        automaticPhotoRequests.remove(asset.id)
        transfers.serveAssetRequests(asset)
        ensurePhotos()
    }

    suspend fun register(asset: CanvasAsset) {
        require(context().activityId.isNotEmpty()) { "Create a huddle before sharing media." }
        require(assetOwners.size < MAX_ASSET_REFERENCES || asset.id in assetOwners) { "This huddle has too many media assets." }
        assets?.storeReceived(asset)?.getOrThrow()
        unavailableRestoredFiles = unavailableRestoredFiles - asset.id
        assetOwners[asset.id] = context().selfId
        if (asset.kind == CanvasAssetKind.PHOTO) display.cacheAsset(asset.id, asset.bytes.toByteArray())
        // Registering an attachment is the sender's explicit share action. FILE bytes are never
        // pushed onward to other recipients; they request them after an explicit download action.
        context().hostEndpoint?.let { transfers.queueAsset(it, asset) }
        transfers.serveAssetRequests(asset)
    }

    suspend fun ensure(viewport: CanvasBounds? = null) {
        if (viewport != null) display.updateViewport(viewport)
        ensurePhotos()
    }

    /** Called only from document/camera/transfer events under the room mutex, never a state collector. */
    suspend fun ensurePhotos() {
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
        val stored = assets?.get(id)?.getOrNull()
        if (stored != null) {
            if (!automaticPhoto || stored.kind == CanvasAssetKind.PHOTO) display.cacheAsset(id, stored.bytes.toByteArray())
        } else if (id !in requestedAssets) {
            check(automaticPhoto || context().hostEndpoint != null) {
                UNAVAILABLE_MEDIA_MESSAGE
            }
            context().hostEndpoint?.let {
                if (automaticPhoto && automaticPhotoRequests.size >= MAX_AUTOMATIC_PHOTO_REQUESTS) return
                require(requestedAssets.size < MAX_ASSET_REFERENCES) { "Too many requested assets." }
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

private const val MAX_ASSET_REFERENCES = 256
