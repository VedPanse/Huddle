package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument

/** Mutex-confined durable media registration and restoration metadata, separate from display and transfers. */
internal class CanvasRoomAssetStorage(
    private val assets: CanvasAssetRepository?,
    private val context: () -> CanvasRoomContext,
) {
    private val owners = mutableMapOf<String, String>()
    var unavailableRestoredFiles: Set<String> = emptySet()
        private set

    fun clear() {
        owners.clear()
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

    suspend fun receive(
        asset: CanvasAsset,
        owner: String,
    ) {
        requireSlot(asset.id)
        requireNotNull(assets) { "Media storage is unavailable." }.storeReceived(asset).getOrThrow()
        record(asset.id, owner)
    }

    suspend fun register(asset: CanvasAsset) {
        require(context().activityId.isNotEmpty()) { "Create a huddle before sharing media." }
        requireSlot(asset.id)
        assets?.storeReceived(asset)?.getOrThrow()
        record(asset.id, context().selfId)
    }

    suspend fun acceptFile(asset: CanvasAsset) {
        require(asset.kind == CanvasAssetKind.FILE)
        receive(asset, context().selfId)
    }

    private fun requireSlot(id: String) {
        require(owners.size < MAX_ROOM_MEDIA_REFERENCES || id in owners) { "This huddle has too many media assets." }
    }

    private fun record(
        id: String,
        owner: String,
    ) {
        unavailableRestoredFiles = unavailableRestoredFiles - id
        owners[id] = owner
    }
}
