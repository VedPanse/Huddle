package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.Participant

/** Validates durable media independently of the photo display cache and without fetching FILE bytes. */
internal suspend fun validateCanvasHandoffAssets(
    document: CanvasDocument,
    assets: CanvasAssetRepository?,
) {
    CanvasDocumentCodec.encode(document)
    val photos = document.elements.mapNotNull { (it.content as? CanvasContent.Photo)?.assetId }.toSet()
    val files = document.elements.mapNotNull { (it.content as? CanvasContent.FileCard)?.assetId }.toSet()
    if (photos.isNotEmpty()) requireNotNull(assets).requirePhotosAvailable(photos).getOrThrow()
    val available = assets?.availableFileIds(files)?.getOrThrow().orEmpty()
    require(available.containsAll(files)) { "Download every shared file on this device before accepting hosting." }
}

internal data class PreparedCanvasAuthority(
    val host: CanvasHost,
    val missingFiles: Set<String>,
)

/** Every hosted entry point validates the same bounded document and includes the local authority. */
internal fun CanvasDocument.asCanvasAuthority(
    hostId: String,
    participants: Collection<Participant>,
): CanvasHost = CanvasHost(hostId, this, participants.map { it.id }.toSet() + hostId) { CanvasDocumentCodec.encode(it) }

/** All fallible preparation precedes replacing the bridge's admitted authority and session state. */
internal suspend fun prepareCanvasAuthority(
    person: Participant,
    admitted: Map<String, Participant>,
    document: CanvasDocument,
    media: CanvasRoomMedia,
): PreparedCanvasAuthority {
    val missingFiles = media.missingStoredFiles(document)
    val replacement = document.asCanvasAuthority(person.id, admitted.values)
    return PreparedCanvasAuthority(replacement, missingFiles)
}
