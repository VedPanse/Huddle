package com.kotlinfoundation.koko.presentation.canvas

import com.kotlinfoundation.koko.data.repository.DrawingSession
import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import kotlinx.coroutines.CancellationException

/** Explicit native archive barrier, independent of the editor's visible document and its autosave observer. */
internal class CanvasHandoffCheckpoint(
    private val nearby: NearbyRoomRepository?,
    private val session: DrawingSession,
    private val journal: CanvasCheckpointJournal,
    private val drain: suspend () -> Result<Unit>,
    private val nowMillis: () -> Long,
    private val visibleDocumentIds: () -> Set<String>,
) {
    // A failed capture, record, save or readback blocks this attempt; caller cancellation remains structural.
    @Suppress("TooGenericExceptionCaught")
    suspend fun flush(
        sourceActivityId: String,
        requireUnchanged: Boolean = false,
    ): Result<Unit> =
        try {
            drain().getOrThrow()
            val snapshot = capture(sourceActivityId)
            journal.seal(snapshot.document) { snapshot.metadata }.getOrThrow()
            val current = capture(sourceActivityId)
            require(current.hostProfileId == snapshot.hostProfileId && current.metadata.ownerId == snapshot.metadata.ownerId) {
                "The admitted activity changed while saving its sealed checkpoint."
            }
            // Equality includes the ID, generation, revision, canonical order and every content property.
            // Readback already verified the captured document hash; only final protocol barriers require it to remain current.
            require(!requireUnchanged || current.document == snapshot.document) {
                "The sealed canvas changed while saving. Retry before transferring hosting."
            }
            Result.success(Unit)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            Result.failure(error)
        }

    private fun capture(sourceActivityId: String): NativeCheckpoint {
        val repository = requireNotNull(nearby) { "Nearby sharing is unavailable." }
        val people = repository.peopleState.value
        val activity = requireNotNull(people.activity) { "This admitted activity has ended." }
        val room = session.state.value
        val live = repository.canvasState.value
        require(activity.id == sourceActivityId && activity.phase == NearbyActivityPhase.CANVAS) { "This admitted canvas changed." }
        require(room.status == RoomConnectionStatus.CONNECTED && live.ready && live.document.id == sourceActivityId) {
            "Wait for the admitted canvas to finish opening before transferring hosting."
        }
        val profile = requireNotNull(people.profile) { "Save your profile before transferring hosting." }
        require(room.participantId == profile.id && room.participants.any { it.id == profile.id }) { "This activity has not admitted you." }
        val metadata =
            CanvasCheckpointJournal.Metadata(
                saved = null,
                ownerId = profile.id,
                participants = room.participants.toList(),
                time = nowMillis(),
                visibleDocumentIds = visibleDocumentIds() + sourceActivityId,
            )
        return NativeCheckpoint(live.document, activity.hostProfileId, metadata)
    }

    private data class NativeCheckpoint(
        val document: CanvasDocument,
        val hostProfileId: String,
        val metadata: CanvasCheckpointJournal.Metadata,
    )
}
