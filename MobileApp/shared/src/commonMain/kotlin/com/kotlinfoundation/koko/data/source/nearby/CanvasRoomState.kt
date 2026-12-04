package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferProgress
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasIntentRejection
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessProjection
import com.kotlinfoundation.koko.domain.model.nearby.HuddleTextMessage

/** Ephemeral remote camera/cursor state; excluded from durable canvas documents. */
data class CanvasRemotePresence(
    val personId: String,
    val cursor: CanvasPoint?,
    val viewport: CanvasBounds,
    val seenAtMillis: Long,
)

data class CanvasLiveState(
    val document: CanvasDocument = CanvasDocument(),
    val leases: Map<String, String> = emptyMap(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val presence: List<CanvasRemotePresence> = emptyList(),
    val previews: List<CanvasElement> = emptyList(),
    val assets: Map<String, ByteArray> = emptyMap(),
    val availableFileIds: Set<String> = emptySet(),
    val assetTransfers: Map<String, CanvasAssetTransferProgress> = emptyMap(),
    val games: Map<String, DrawGuessProjection> = emptyMap(),
    val gameDocuments: Map<String, CanvasDocument> = emptyMap(),
    val gamePreviews: Map<String, List<CanvasElement>> = emptyMap(),
    val gameCanUndo: Map<String, Boolean> = emptyMap(),
    val gameCanRedo: Map<String, Boolean> = emptyMap(),
    val ready: Boolean = true,
    val error: String? = null,
    val rejectedIntents: List<CanvasIntentRejection> = emptyList(),
    val recoveryMessage: String? = null,
    val wasShared: Boolean = false,
    val messages: List<HuddleTextMessage> = emptyList(),
    val messagingAvailable: Boolean = false,
)
