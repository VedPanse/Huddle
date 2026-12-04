package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase
import kotlinx.coroutines.flow.MutableStateFlow

/** Short-lived ink/cursor state and send cadence, separate from durable canonical geometry. */
internal class CanvasRoomTransients(
    private val state: MutableStateFlow<CanvasLiveState>,
    private val context: () -> CanvasRoomContext,
    private val nowMillis: () -> Long,
    private val validateActor: (String, String?, Boolean) -> Unit,
    private val ensureTicker: () -> Unit,
) {
    private var lastLocalInk: Long? = null
    private var lastPresence: Long? = null
    private var lastSentPresence: CanvasPresenceRequest? = null
    private val inkLifecycle = CanvasInkLifecycle()
    private val submittedInk = CanvasSubmittedInk()
    private data class RemovedInk(val gameId: String?, val documentId: String, val generation: Long, val id: String)
    private val recentlyRemoved = linkedSetOf<RemovedInk>()

    val hasRemoteActivity: Boolean
        get() = state.value.presence.isNotEmpty() || nextInkExpiryAtMillis != null

    val nextInkExpiryAtMillis: Long? get() = listOfNotNull(inkLifecycle.nextExpiryAtMillis, submittedInk.nextExpiryAtMillis).minOrNull()

    fun clear() {
        lastLocalInk = null
        lastPresence = null
        lastSentPresence = null
        clearInk()
    }

    fun clearInk() {
        inkLifecycle.clear()
        submittedInk.clear()
        recentlyRemoved.clear()
        publishPreviews()
    }

    fun expire(now: Long) {
        submittedInk.expire(now)
        inkLifecycle.expire(now)
        synchronizeCanonical()
        val current = state.value.presence
        val visible = current.filter { now - it.seenAtMillis < PRESENCE_EXPIRY_MILLIS }
        if (visible.size != current.size) state.value = state.value.copy(presence = visible)
    }

    fun noteLocalInk() {
        lastLocalInk = nowMillis()
    }

    fun canSendPresence(packet: CanvasPresenceRequest): Boolean {
        val previous = lastSentPresence
        // The stroke already locates the pen. Retain explicit cursor clears and camera changes.
        if (packet.x != null && previous != null && packet.viewX == previous.viewX && packet.viewY == previous.viewY &&
            packet.viewWidth == previous.viewWidth && packet.viewHeight == previous.viewHeight &&
            lastLocalInk?.let { nowMillis() - it < PRESENCE_INTERVAL_MILLIS } == true
        ) return false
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

    fun submitInk(operationId: String, element: CanvasElement, outlineOnly: Boolean = false): Boolean {
        val document = state.value.document
        if (RemovedInk(null, document.id, document.generation, element.id) in recentlyRemoved) return false
        val expiresAt = if (outlineOnly) nowMillis() + SUBMISSION_TIMEOUT_MILLIS else null
        if (!submittedInk.offer(document, operationId, element, expiresAt)) return false
        if (outlineOnly) ensureTicker()
        publishPreviews()
        return true
    }

    fun refineSubmittedInk(document: CanvasDocument) {
        val current = state.value.document
        if (document.id == current.id && document.generation == current.generation && document.revision > current.revision &&
            submittedInk.refine(document)
        ) publishPreviews()
    }

    fun submittedOutline(operationId: String, actor: String): CanvasElement? = submittedInk.outline(operationId, actor)

    fun submittedBy(actor: String): List<String> = submittedInk.submittedBy(actor)

    fun withdrawInk(operationId: String, authorId: String): Boolean {
        submittedInk.reconcile(state.value.document)
        val removed = submittedInk.withdraw(operationId, authorId) ?: return false
        inkLifecycle.canonical(authorId, null, removed.id)
        publishPreviews()
        return true
    }

    fun previewElement(actor: String, gameId: String?, id: String): CanvasElement? = inkLifecycle.element(actor, gameId, id)

    fun lastPresenceAt(actor: String): Long? =
        state.value.presence
            .firstOrNull { it.personId == actor }
            ?.seenAtMillis

    fun disconnected(
        personId: String?,
        hostDisconnected: Boolean,
    ) {
        if (hostDisconnected) {
            inkLifecycle.clear()
            submittedInk.clear()
            recentlyRemoved.clear()
            state.value = state.value.copy(ready = false, leases = emptyMap(), presence = emptyList())
        }
        if (personId != null) {
            submittedInk.removeActor(personId)
            inkLifecycle.removeActor(personId)
            state.value = state.value.copy(presence = state.value.presence.filterNot { it.personId == personId })
        }
        publishPreviews()
    }

    /** Accepts only the exact private scope validated by the bridge/receiver before this call. */
    fun acceptScopedPreview(actor: String, encoded: String?, gameId: String?, ink: CanvasInkEnvelope): Boolean {
        val room = context()
        val document = if (gameId == null) state.value.document else state.value.gameDocuments[gameId] ?: return false
        if (ink.scope.documentId != document.id || ink.scope.generation != document.generation) return false
        if (gameId == null) {
            if (ink.scope.turnIndex != null) return false
        } else if (state.value.games[gameId]?.turnNumber != ink.scope.turnIndex) return false
        if (room.activityId.isEmpty()) return false
        val phase = ink.phaseValue()
        validateActor(actor, gameId, phase != CanvasInkPhase.UPDATE)
        val bounded = if (phase == CanvasInkPhase.UPDATE) {
            requireNotNull(encoded) { "An ink update requires geometry." }
            require(encoded.encodeToByteArray().size <= CanvasInkPreviewCodec.MAX_BYTES) { "The ink preview is too large." }
            val decoded = CanvasDocumentCodec.decode(encoded)
            require(decoded.id == document.id) { "The preview belongs to another canvas." }
            val element = decoded.elements.single()
            require(element.id == ink.gestureId && element.content is CanvasContent.Ink) { "Invalid ink gesture geometry." }
            val stroke = element.content
            require(stroke.breaks.isEmpty()) { "Live ink must be one continuous gesture." }
            require(stroke.points.size <= CanvasInkPreviewCodec.MAX_POINTS) { "The ink preview has too many points." }
            element.copy(authorId = actor)
        } else {
            require(encoded == null) { "An ink terminal marker cannot carry geometry." }
            null
        }
        val now = nowMillis()
        val accepted = inkLifecycle.accept(actor, gameId, ink, now, bounded)
        if (document.elements.any { it.id == ink.gestureId } ||
            RemovedInk(gameId, document.id, document.generation, ink.gestureId) in recentlyRemoved
        ) {
            inkLifecycle.canonical(actor, gameId, ink.gestureId)
            publishPreviews()
            return false
        }
        publishPreviews()
        if (accepted) ensureTicker()
        return accepted
    }

    /** An Add and Undo can both beat the first radio preview. Fence recent removals by document generation. */
    fun recordRemovals(previous: CanvasDocument, next: CanvasDocument, gameId: String? = null) {
        if (previous === next || previous.id != next.id || previous.generation != next.generation) return
        val remaining = next.elements.mapTo(mutableSetOf()) { it.id }
        previous.elements.forEach { element ->
            if (element.content is CanvasContent.Ink && element.id !in remaining) {
                recentlyRemoved.add(RemovedInk(gameId, next.id, next.generation, element.id))
                if (recentlyRemoved.size > CanvasInkLifecycle.MAX_OUTLINES) recentlyRemoved.remove(recentlyRemoved.first())
            }
        }
    }

    fun synchronizeGames(previous: Map<String, CanvasDocument>) {
        val documents = state.value.gameDocuments
        if (previous === documents) return
        previous.forEach { (gameId, old) -> documents[gameId]?.let { recordRemovals(old, it, gameId) } }
        synchronizeCanonical()
    }

    /** Retires accepted gestures, including markers whose final geometry has yet to arrive. */
    fun synchronizeCanonical() {
        val live = state.value
        submittedInk.reconcile(live.document)
        val canonicalIds = mutableMapOf<String?, Set<String>>()
        inkLifecycle.reconcile { gameId, scope, id ->
            val document = if (gameId == null) live.document else live.gameDocuments[gameId]
            document == null || document.id != scope.documentId || document.generation != scope.generation ||
                (gameId != null && live.games[gameId]?.turnNumber != scope.turnIndex) ||
                id in canonicalIds.getOrPut(gameId) { document.elements.mapTo(mutableSetOf()) { it.id } }
        }
        publishPreviews()
    }

    private fun publishPreviews() {
        val previews = submittedInk.displayWith(inkLifecycle.elements(null))
        val gamePreviews = inkLifecycle.gameElements()
        if (state.value.previews != previews || state.value.gamePreviews != gamePreviews) {
            state.value = state.value.copy(previews = previews, gamePreviews = gamePreviews)
        }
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
        inkLifecycle.removeGame(id)
        recentlyRemoved.removeAll { it.gameId == id }
        publishPreviews()
    }

    internal companion object {
        const val PRESENCE_INTERVAL_MILLIS = 500L
    }
}

private const val SUBMISSION_TIMEOUT_MILLIS = 120_000L
private const val PRESENCE_EXPIRY_MILLIS = 15_000
private const val UNCHANGED_PRESENCE_INTERVAL_MILLIS = 5_000
