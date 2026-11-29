package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument

internal fun restoredLobbyIds(document: CanvasDocument): List<String> {
    val tables = document.elements.mapNotNull { it.content as? CanvasContent.Activity }
    require(tables.all { it.kind == "draw_guess" }) { "A saved game table needs a newer Huddle app." }
    return tables.map { it.activityId }.distinct().also {
        require(
            it.size <= MAX_GAMES,
        ) { "This saved board has too many game tables." }
    }
}

internal fun validateGameDocument(document: CanvasDocument) {
    require(document.elements.all { it.content is CanvasContent.Ink }) { "Use ink in the drawing game." }
    require(
        CanvasDocumentCodec.encode(document).encodeToByteArray().size <= MAX_GAME_DOCUMENT_BYTES,
    ) { "This round's drawing is full." }
}

private const val MAX_GAMES = 8
private const val MAX_GAME_DOCUMENT_BYTES = 128 * 1024
