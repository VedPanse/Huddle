package com.kotlinfoundation.koko.data.repository

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.ActivityEndedResponse
import com.kotlinfoundation.koko.data.source.nearby.ActivityInviteRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.data.source.nearby.InvitationCancelledResponse
import com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitationStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

/** Prepares a new authority before any invitations; all calls hold the repository's operation lock. */
internal class NearbyGroupStart(
    private val directory: NearbyPeerDirectory,
    private val invitations: NearbyInvitations,
    private val canvas: CanvasRoomBridge,
    private val assets: CanvasAssetRepository?,
) {
    suspend fun start(
        owner: PeerProfile,
        profileIds: Set<String>,
        initialDocument: CanvasDocument?,
        publish: suspend (NearbyHostedActivity) -> Unit,
    ) {
        val people = resolvePeople(owner.id, profileIds)
        validateDocument(initialDocument)
        val activity = NearbyHostedActivity(owner)
        // Group preparation rollback covers all failures; cancellation is preserved by rethrow or the explicit check below.
        @Suppress("TooGenericExceptionCaught")
        try {
            canvas.configureHost(activity.id, Participant(owner.id, owner.displayName), emptyMap(), CanvasDocument(id = activity.id))
            initialDocument?.let { canvas.restore(it) }
            canvas.finalizeHostedLineage(initialDocument)
            activity.studio.open()
            people.forEach { activity.studio.select(it.profile) }
            val delivered =
                withTimeoutOrNull(SEND_DEADLINE_MILLIS.milliseconds) {
                    people.forEach { person ->
                        offer(activity.id, person)
                        activity.studio.mark(person.profile.id, NearbyInvitationStatus.INVITED)
                    }
                    true
                } ?: false
            check(delivered) { "The invitations did not finish sending. Keep everyone nearby and try again." }
            currentCoroutineContext().ensureActive()
            publish(activity)
        } catch (error: Exception) {
            rollback(activity.id)
            throw error
        }
    }

    /** Seeds privately while all admitted guests still see the waiting studio. */
    suspend fun prepare(
        activity: NearbyHostedActivity,
        owner: PeerProfile,
        initialDocument: CanvasDocument?,
    ) {
        validateDocument(initialDocument)
        // Preparation rollback must leave accepted guests waiting; it never sends a canvas snapshot.
        @Suppress("TooGenericExceptionCaught")
        try {
            canvas.configureHost(activity.id, Participant(owner.id, owner.displayName), emptyMap(), CanvasDocument(id = activity.id))
            initialDocument?.let { canvas.restore(it) }
            canvas.finalizeHostedLineage(initialDocument)
            currentCoroutineContext().ensureActive()
        } catch (error: Exception) {
            canvas.discardUnopened()
            throw error
        }
    }

    private suspend fun validateDocument(initialDocument: CanvasDocument?) {
        initialDocument ?: return
        CanvasDocumentCodec.encode(initialDocument)
        require(initialDocument.assetIds.size <= MAX_SAVED_ASSETS) { "This saved board has too many media assets." }
        val photoIds = initialDocument.elements.mapNotNull { (it.content as? CanvasContent.Photo)?.assetId }.toSet()
        if (photoIds.isNotEmpty()) {
            requireNotNull(assets) { "Photos cannot be restored on this device." }.requirePhotosAvailable(photoIds).getOrThrow()
        }
    }

    private fun resolvePeople(
        ownerId: String,
        profileIds: Set<String>,
    ): List<NearbyPerson> {
        require(profileIds.size in 1 until NearbyLimits.MAX_PARTICIPANTS) { "Choose one to seven people for this huddle." }
        require(ownerId !in profileIds) { "You are already part of your own huddle." }
        return profileIds.sorted().map { id ->
            requireValidDrawingId(id)
            requireNotNull(directory.people.singleOrNull { it.profile.id == id }) { "A selected person is no longer nearby." }.also {
                require(it.endpointId in directory.connectedEndpoints) { "A selected person is no longer connected." }
            }
        }
    }

    private suspend fun offer(
        activityId: String,
        person: NearbyPerson,
    ) {
        val pending = NearbyInvitations.Pending(uuid4().toString(), person.endpointId, activityId, person)
        invitations.outbox.offer(pending)
        directory.send(person.endpointId, ActivityInviteRequest(pending.id, activityId))
        invitations.outbox.sent(pending.id)
    }

    internal suspend fun rollback(activityId: String) =
        withContext(NonCancellable) {
            val pending = invitations.outbox.pending.filter { it.activityId == activityId }
            try {
                withTimeoutOrNull(ROLLBACK_DEADLINE_MILLIS.milliseconds) {
                    pending.forEach { invitation ->
                        // A fast recipient may already be waiting for admission, even though its
                        // answer is still queued behind the host's operation lock.
                        sendRollback(invitation.endpointId, ActivityEndedResponse(activityId))
                        sendRollback(invitation.endpointId, InvitationCancelledResponse(invitation.id))
                    }
                }
            } finally {
                pending.forEach { invitations.outbox.remove(it.id) }
                canvas.discardUnopened()
            }
        }

    private suspend fun sendRollback(
        endpoint: String,
        message: NearbyMessage,
    ) {
        // Group preparation rollback covers all failures; cancellation is preserved by rethrow or the explicit check below.
        @Suppress("TooGenericExceptionCaught")
        try {
            directory.send(endpoint, message)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            // Cancellation/connection loss must not retain a half-created local authority.
        }
    }

    private companion object {
        const val SEND_DEADLINE_MILLIS = 20_000L
        const val ROLLBACK_DEADLINE_MILLIS = 3_000L
    }
}

private const val MAX_SAVED_ASSETS = 256
