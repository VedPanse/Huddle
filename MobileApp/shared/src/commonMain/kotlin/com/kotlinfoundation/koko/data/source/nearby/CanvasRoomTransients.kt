package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import kotlinx.coroutines.flow.MutableStateFlow

/** Short-lived ink/cursor state and send cadence, separate from durable canonical geometry. */
internal class CanvasRoomTransients(
    private val state: MutableStateFlow<CanvasLiveState>,
    private val context: () -> CanvasRoomContext,
    private val nowMillis: () -> Long,
    private val validateActor: (String, String?, Boolean) -> Unit,
    private val ensureTicker: () -> Unit,
) {
    private val previewTimes = mutableMapOf<String, Long>()
    private val previewElements = mutableMapOf<String, CanvasElement>()
    private val gamePreviewElements = mutableMapOf<String, MutableMap<String, CanvasElement>>()
    private val gamePreviewTimes = mutableMapOf<Pair<String, String>, Long>()
    private var lastPreview: Long? = null
    private var lastPresence: Long? = null
    private var lastSentPresence: CanvasPresenceRequest? = null

    val hasRemoteActivity: Boolean
        get() = state.value.presence.isNotEmpty() || previewTimes.isNotEmpty() || gamePreviewTimes.isNotEmpty()

    fun clear() {
        previewElements.clear()
        previewTimes.clear()
        gamePreviewElements.clear()
        gamePreviewTimes.clear()
        lastPreview = null
        lastPresence = null
        lastSentPresence = null
    }

    fun expire(now: Long) {
        previewTimes.filterValues { now - it > PREVIEW_HISTORY_MILLIS }.keys.toList().forEach {
            previewTimes.remove(it)
            previewElements.remove(it)
        }
        gamePreviewTimes.filterValues { now - it > PREVIEW_HISTORY_MILLIS }.keys.toList().forEach { (game, actor) ->
            gamePreviewTimes.remove(game to actor)
            gamePreviewElements[game]?.remove(actor)
        }
        state.value =
            state.value.copy(
                presence = state.value.presence.filter { now - it.seenAtMillis < PRESENCE_EXPIRY_MILLIS },
                previews = previewElements.values.toList(),
                gamePreviews = gamePreviewElements.mapValues { it.value.values.toList() },
            )
    }

    fun canSendPreview(clearing: Boolean): Boolean {
        if (!clearing && lastPreview?.let { nowMillis() - it < CanvasRoomBridge.PREVIEW_INTERVAL_MILLIS } == true) return false
        lastPreview = if (clearing) null else nowMillis()
        return true
    }

    fun canSendPresence(packet: CanvasPresenceRequest): Boolean {
        val elapsed = lastPresence?.let { nowMillis() - it }
        if (elapsed != null) {
            if (elapsed < PRESENCE_INTERVAL_MILLIS ||
                (packet == lastSentPresence && elapsed < UNCHANGED_PRESENCE_INTERVAL_MILLIS)
            ) {
                return false
            }
        }
        lastPresence = nowMillis()
        lastSentPresence = packet
        return true
    }

    fun lastPreviewAt(
        actor: String,
        gameId: String?,
    ): Long? = if (gameId == null) previewTimes[actor] else gamePreviewTimes[gameId to actor]

    fun previewElement(
        actor: String,
        gameId: String?,
    ): CanvasElement? = if (gameId == null) previewElements[actor] else gamePreviewElements[gameId]?.get(actor)

    fun lastPresenceAt(actor: String): Long? =
        state.value.presence
            .firstOrNull { it.personId == actor }
            ?.seenAtMillis

    fun disconnected(
        personId: String?,
        hostDisconnected: Boolean,
    ) {
        if (hostDisconnected) {
            previewElements.clear()
            previewTimes.clear()
            gamePreviewElements.clear()
            gamePreviewTimes.clear()
            state.value =
                state.value.copy(
                    ready = false,
                    leases = emptyMap(),
                    previews = emptyList(),
                    gamePreviews = emptyMap(),
                    presence = emptyList(),
                )
        }
        if (personId != null) {
            previewElements.remove(personId)
            previewTimes.remove(personId)
            gamePreviewElements.values.forEach { it.remove(personId) }
            gamePreviewTimes.keys.removeAll { it.second == personId }
            state.value =
                state.value.copy(
                    previews = previewElements.values.toList(),
                    gamePreviews = gamePreviewElements.mapValues { it.value.values.toList() },
                    presence = state.value.presence.filterNot { it.personId == personId },
                )
        }
    }

    /** Normalizes legacy ink before retention; metadata beyond the preview budget clears stale ink. */
    fun acceptPreview(
        actor: String,
        encoded: String?,
        gameId: String?,
    ) {
        validateActor(actor, gameId, encoded == null)
        val elements = if (gameId == null) previewElements else gamePreviewElements.getOrPut(gameId) { mutableMapOf() }
        if (encoded == null) {
            elements.remove(actor)
            if (gameId == null) previewTimes.remove(actor) else gamePreviewTimes.remove(gameId to actor)
        } else {
            require(encoded.encodeToByteArray().size <= MAX_PREVIEW_DOCUMENT_BYTES) { "The ink preview is too large." }
            val document = CanvasDocumentCodec.decode(encoded)
            require(document.id == (gameId ?: context().activityId)) { "The preview belongs to another canvas." }
            val element = document.elements.single()
            require(element.content is CanvasContent.Ink) { "Only ink has a transient drawing preview." }
            val bounded = CanvasInkPreviewCodec.encode(element.copy(authorId = actor), document.id)
            if (bounded == null) {
                // Preserve the consumed cadence slot; the existing receiver relays an explicit clear.
                elements.remove(actor)
            } else {
                elements[actor] = CanvasDocumentCodec.decode(bounded).elements.single()
            }
            if (gameId == null) previewTimes[actor] = nowMillis() else gamePreviewTimes[gameId to actor] = nowMillis()
        }
        state.value =
            state.value.copy(
                previews = previewElements.values.toList(),
                gamePreviews = gamePreviewElements.mapValues { it.value.values.toList() },
            )
        ensureTicker()
    }

    fun acceptPresence(
        actor: String,
        packet: CanvasPresenceRequest,
    ) {
        require(packet.activityId == context().activityId && (packet.x == null) == (packet.y == null)) { "Invalid canvas presence." }
        val cursor = if (packet.x != null && packet.y != null) CanvasPoint(packet.x, packet.y) else null
        val viewport = CanvasBounds(packet.viewX, packet.viewY, packet.viewWidth, packet.viewHeight)
        val presence = CanvasRemotePresence(actor, cursor, viewport, nowMillis())
        state.value = state.value.copy(presence = state.value.presence.filterNot { it.personId == actor } + presence)
        ensureTicker()
    }

    fun clearGamePreviews(id: String) {
        gamePreviewElements.remove(id)
        gamePreviewTimes.keys.removeAll { it.first == id }
        state.value = state.value.copy(gamePreviews = state.value.gamePreviews - id)
    }

    internal companion object {
        const val PRESENCE_INTERVAL_MILLIS = 500L
    }
}

private const val PREVIEW_HISTORY_MILLIS = 2_000
private const val PRESENCE_EXPIRY_MILLIS = 15_000
private const val UNCHANGED_PRESENCE_INTERVAL_MILLIS = 5_000
private const val MAX_PREVIEW_DOCUMENT_BYTES = 128 * 1024
