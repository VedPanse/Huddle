package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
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
    private val inkLifecycle = CanvasInkLifecycle()
    private val submittedInk = CanvasSubmittedInk()

    private data class RemovedInk(
        val gameId: String?,
        val documentId: String,
        val generation: Long,
        val id: String,
    )

    private val recentlyRemoved = linkedSetOf<RemovedInk>()

    val hasRemoteActivity: Boolean
        get() = state.value.presence.isNotEmpty() || nextInkExpiryAtMillis != null

    val nextInkExpiryAtMillis: Long? get() = listOfNotNull(inkLifecycle.nextExpiryAtMillis, submittedInk.nextExpiryAtMillis).minOrNull()

    fun clear() {
        presence.clear()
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
        presence.expire(now)
    }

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

    /** An Add and Undo can both beat the first radio preview. Fence recent removals by document generation. */
    fun recordRemovals(
        previous: CanvasDocument,
        next: CanvasDocument,
        gameId: String? = null,
    ) {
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
        val previews = submittedInk.displayWith(inkLifecycle.previews.elements(null))
        val gamePreviews = inkLifecycle.previews.gameElements()
        if (state.value.previews != previews || state.value.gamePreviews != gamePreviews) {
            state.value = state.value.copy(previews = previews, gamePreviews = gamePreviews)
        }
    }

    fun clearGamePreviews(id: String) {
        inkLifecycle.removeGame(id)
        recentlyRemoved.removeAll { it.gameId == id }
        publishPreviews()
    }

    val presence = CanvasPresenceTracker(state, context, nowMillis, ensureTicker)

    /** Submitted outlines share the canonical/removal ledger but never enter authority or persistence. */
    inner class SubmittedInkActions internal constructor() {
        fun submitInk(
            operationId: String,
            element: CanvasElement,
            outlineOnly: Boolean = false,
        ): Boolean {
            val document = state.value.document
            if (RemovedInk(null, document.id, document.generation, element.id) in recentlyRemoved) return false
            val expiresAt = if (outlineOnly) nowMillis() + SUBMISSION_TIMEOUT_MILLIS else null
            val offered = submittedInk.offer(document, operationId, element, expiresAt)
            if (offered) {
                if (outlineOnly) ensureTicker()
                publishPreviews()
            }
            return offered
        }

        fun refineSubmittedInk(document: CanvasDocument) {
            val current = state.value.document
            val sameDocument = document.id == current.id && document.generation == current.generation
            if (sameDocument && document.revision > current.revision && submittedInk.refine(document)) {
                publishPreviews()
            }
        }

        fun submittedOutline(
            operationId: String,
            actor: String,
        ): CanvasElement? = submittedInk.outline(operationId, actor)

        fun submittedBy(actor: String): List<String> = submittedInk.submittedBy(actor)

        fun withdrawInk(
            operationId: String,
            authorId: String,
        ): Boolean {
            submittedInk.reconcile(state.value.document)
            val removed = submittedInk.withdraw(operationId, authorId) ?: return false
            inkLifecycle.canonical(authorId, null, removed.id)
            publishPreviews()
            return true
        }
    }

    val submitted = SubmittedInkActions()

    /** Receives scoped preview geometry under the bridge's existing serialized mutation boundary. */
    inner class PreviewReceiver internal constructor() {
        fun previewElement(
            actor: String,
            gameId: String?,
            id: String,
        ): CanvasElement? = inkLifecycle.previews.element(actor, gameId, id)

        fun acceptScopedPreview(
            actor: String,
            encoded: String?,
            gameId: String?,
            ink: CanvasInkEnvelope,
        ): Boolean {
            val room = context()
            val document = currentDocument(gameId, ink, room.activityId) ?: return false
            val phase = ink.phaseValue()
            validateActor(actor, gameId, phase != CanvasInkPhase.UPDATE)
            val bounded = decodePreview(actor, encoded, ink, document, phase)
            val now = nowMillis()
            val accepted = inkLifecycle.accept(actor, gameId, ink, now, bounded)
            return if (document.elements.any { it.id == ink.gestureId } ||
                RemovedInk(gameId, document.id, document.generation, ink.gestureId) in recentlyRemoved
            ) {
                inkLifecycle.canonical(actor, gameId, ink.gestureId)
                publishPreviews()
                false
            } else {
                publishPreviews()
                if (accepted) ensureTicker()
                accepted
            }
        }

        private fun currentDocument(
            gameId: String?,
            ink: CanvasInkEnvelope,
            activityId: String,
        ): CanvasDocument? {
            val document = if (gameId == null) state.value.document else state.value.gameDocuments[gameId]
            val sameDocument = document != null && ink.scope.documentId == document.id && ink.scope.generation == document.generation
            val sameTurn = if (gameId == null) ink.scope.turnIndex == null else state.value.games[gameId]?.turnNumber == ink.scope.turnIndex
            return document.takeIf { sameDocument && sameTurn && activityId.isNotEmpty() }
        }

        private fun decodePreview(
            actor: String,
            encoded: String?,
            ink: CanvasInkEnvelope,
            document: CanvasDocument,
            phase: CanvasInkPhase,
        ): CanvasElement? =
            if (phase == CanvasInkPhase.UPDATE) {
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
    }

    val previews = PreviewReceiver()

    internal companion object {
        const val PRESENCE_INTERVAL_MILLIS = 500L
    }
}

private const val SUBMISSION_TIMEOUT_MILLIS = 120_000L
