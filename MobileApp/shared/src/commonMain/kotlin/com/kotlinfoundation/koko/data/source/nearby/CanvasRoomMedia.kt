package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Bounded media cache and explicit file requests; invoked only under the room mutex. */
internal class CanvasRoomMedia(
    private val state: MutableStateFlow<CanvasLiveState>,
    private val context: () -> CanvasRoomContext,
    private val assets: CanvasAssetRepository?,
    private val send: suspend (String, CanvasWireMessage) -> Unit,
    private val queue: (CanvasRoomTransfer) -> Unit,
) {
    private val requestedAssets = mutableSetOf<String>()
    private val automaticPhotoRequests = mutableSetOf<String>()
    private val deferredAssetRequests = mutableSetOf<Pair<String, String>>()
    private val assetOwners = mutableMapOf<String, String>()
    private var localViewport: CanvasBounds? = null

    fun clear() {
        requestedAssets.clear()
        automaticPhotoRequests.clear()
        deferredAssetRequests.clear()
        localViewport = null
        assetOwners.clear()
    }

    fun disconnected(
        endpoint: String,
        hostDisconnected: Boolean,
    ) {
        if (hostDisconnected) {
            requestedAssets.clear()
            automaticPhotoRequests.clear()
        }
        deferredAssetRequests.removeAll { it.first == endpoint }
    }

    suspend fun updateViewport(viewport: CanvasBounds) {
        if (localViewport != viewport) {
            localViewport = viewport
            ensurePhotos()
        }
    }

    suspend fun receiveRequest(
        endpoint: String,
        assetId: String,
    ) {
        if (assetId in state.value.document.assetIds) {
            val asset = assets?.get(assetId)?.getOrNull()
            if (asset != null) {
                queueAsset(endpoint, asset)
            } else {
                require(deferredAssetRequests.size < 256 || endpoint to assetId in deferredAssetRequests) {
                    "Too many pending media requests."
                }
                deferredAssetRequests += endpoint to assetId
            }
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
        require(assetOwners.size < 256 || asset.id in assetOwners) { "This huddle has too many media assets." }
        if (!context().isHost) {
            // Photos may finish before their element. FILE bytes always require explicit intent.
            require(
                asset.kind == CanvasAssetKind.PHOTO ||
                    (asset.id in requestedAssets && asset.id !in automaticPhotoRequests && asset.id in state.value.document.assetIds),
            ) { "Request this file explicitly before downloading it." }
        }
        val repository = requireNotNull(assets) { "Media storage is unavailable." }
        repository.storeReceived(asset).getOrThrow()
        assetOwners[asset.id] = endpoint
        if (
            (asset.kind == CanvasAssetKind.PHOTO && asset.id in prioritizedPhotoIds()) ||
            (asset.kind == CanvasAssetKind.FILE && asset.id in requestedAssets)
        ) {
            cacheAsset(asset.id, blob.bytes)
        }
        requestedAssets.remove(asset.id)
        automaticPhotoRequests.remove(asset.id)
        serveAssetRequests(asset)
        ensurePhotos()
    }

    suspend fun register(asset: CanvasAsset) {
        require(context().activityId.isNotEmpty()) { "Create a huddle before sharing media." }
        require(assetOwners.size < 256 || asset.id in assetOwners) { "This huddle has too many media assets." }
        assets?.storeReceived(asset)?.getOrThrow()
        assetOwners[asset.id] = context().selfId
        if (asset.kind == CanvasAssetKind.PHOTO) cacheAsset(asset.id, asset.bytes.toByteArray())
        // Registering an attachment is the sender's explicit share action. FILE bytes are never
        // pushed onward to other recipients; they request them after an explicit download action.
        context().hostEndpoint?.let { queueAsset(it, asset) }
        serveAssetRequests(asset)
    }

    suspend fun ensure(viewport: CanvasBounds? = null) {
        if (viewport != null) localViewport = viewport
        ensurePhotos()
    }

    /** Called only from document/camera/transfer events under the room mutex, never a state collector. */
    suspend fun ensurePhotos() {
        val photoIds = prioritizedPhotoIds()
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

    private fun prioritizedPhotoIds(): List<String> {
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
                        !(
                            bounds.x <= viewport.x + viewport.width && bounds.x + bounds.width >= viewport.x &&
                                bounds.y <= viewport.y + viewport.height && bounds.y + bounds.height >= viewport.y
                        )
                    }.thenBy { element ->
                        val dx = element.bounds.center.x - viewport.center.x
                        val dy = element.bounds.center.y - viewport.center.y
                        dx * dx + dy * dy
                    },
                )
            }
        return ordered.map { (it.content as CanvasContent.Photo).assetId }.distinct().take(MAX_CACHED_ASSETS)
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
            if (!automaticPhoto || stored.kind == CanvasAssetKind.PHOTO) cacheAsset(id, stored.bytes.toByteArray())
        } else if (id !in requestedAssets) {
            context().hostEndpoint?.let {
                if (automaticPhoto && automaticPhotoRequests.size >= MAX_AUTOMATIC_PHOTO_REQUESTS) return
                require(requestedAssets.size < 256) { "Too many requested assets." }
                requestedAssets += id
                if (automaticPhoto) automaticPhotoRequests += id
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

    private fun cacheAsset(
        id: String,
        bytes: ByteArray,
    ) {
        require(bytes.size <= 2 * 1024 * 1024) { "The media asset is too large." }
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

    private fun queueAsset(
        endpoint: String,
        asset: CanvasAsset,
    ) {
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

    private fun serveAssetRequests(asset: CanvasAsset) {
        val waiting = deferredAssetRequests.filter { it.second == asset.id }
        deferredAssetRequests.removeAll(waiting.toSet())
        if (asset.id in state.value.document.assetIds) {
            waiting.filter { context().isAllowed(it.first) }.forEach { queueAsset(it.first, asset) }
        }
    }

    private companion object {
        const val MAX_CACHED_ASSETS = 32
        const val MAX_AUTOMATIC_PHOTO_REQUESTS = 2
        const val MAX_CACHED_BYTES = 8L * 1024 * 1024
    }
}
