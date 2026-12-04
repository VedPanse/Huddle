package com.kotlinfoundation.koko.data.source.nearby

/** A departed activity retains accepted content while discarding access, clues and transient presentation. */
internal fun CanvasLiveState.afterSessionEnd(retainDocument: Boolean): CanvasLiveState =
    if (retainDocument) {
        copy(
            ready = false,
            leases = emptyMap(),
            messages = emptyList(),
            messagingAvailable = false,
            canUndo = false,
            canRedo = false,
            presence = emptyList(),
            previews = emptyList(),
            gamePreviews = emptyMap(),
            gameCanUndo = emptyMap(),
            gameCanRedo = emptyMap(),
            games = games.mapValues { it.value.copy(secretWord = null) },
            availableFileIds = emptySet(),
            assetTransfers = emptyMap(),
        )
    } else {
        CanvasLiveState()
    }
