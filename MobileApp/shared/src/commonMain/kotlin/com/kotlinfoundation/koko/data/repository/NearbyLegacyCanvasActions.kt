package com.kotlinfoundation.koko.data.repository

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.ActivityStrokeRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Legacy callers enter the same canonical queue; no raw legacy mutation can bypass the durable majority. */
internal class NearbyLegacyCanvasActions(
    private val backgroundExecutor: BackgroundExecutor,
    private val operations: Mutex,
    private val requireConnected: () -> Unit,
    private val ownProfile: () -> PeerProfile,
    private val isHost: () -> Boolean,
    private val hosted: () -> NearbyHostedActivity?,
    private val currentDocument: () -> CanvasDocument,
    private val directory: NearbyPeerDirectory,
    private val bridge: CanvasRoomBridge,
    private val submission: NearbyCanvasSubmission,
) {
    suspend fun send(
        stroke: DrawingStroke,
        generation: Long,
    ): Result<Unit> =
        run {
            backgroundExecutor.execute {
                val command =
                    operations.withLock {
                        requireConnected()
                        require(stroke.authorId == ownProfile().id)
                        command(stroke, generation)
                    }
                submission.submit(command).getOrThrow()
                Result.success(Unit)
            }
        }

    suspend fun clear(): Result<Unit> =
        run {
            backgroundExecutor.execute {
                operations.withLock { require(isHost()) { "Only the host may clear this huddle." } }
                submission.submit(CanvasCommand.Clear).getOrThrow()
                Result.success(Unit)
            }
        }

    suspend fun receive(
        endpoint: String,
        request: ActivityStrokeRequest,
    ) = run {
        val host = requireNotNull(hosted()?.takeIf { it.id == request.activityId })
        require(endpoint in host.endpoints) { "Accept an activity invitation before drawing." }
        val actor = requireNotNull(directory[endpoint]).profile.id
        val intent = command(request.stroke.asDomain(actor), request.generation)
        val operation = CanvasOperation(uuid4().toString(), request.generation, intent)
        bridge.receive(endpoint, CanvasOperationRequest(request.activityId, CanvasDocumentCodec.encodeOperation(operation)))
    }

    private fun command(
        stroke: DrawingStroke,
        generation: Long,
    ): CanvasCommand =
        run {
            val document = currentDocument()
            require(generation == document.generation) { "The canvas was cleared; start a new stroke." }
            val previous = document.elements.singleOrNull { it.id == stroke.id }
            val element = CanvasDocument.fromLegacy(DrawingBoard(strokes = listOf(stroke)), document.id).elements.single()
            if (previous == null) {
                CanvasCommand.Add(element.copy(version = 0))
            } else {
                require(previous.authorId == stroke.authorId && previous.content is CanvasContent.Ink)
                val old = previous.content
                val next = element.content as CanvasContent.Ink
                require(old.colorArgb == next.colorArgb && old.width == next.width && next.points.take(old.points.size) == old.points) {
                    "A legacy stroke may only extend its accepted prefix."
                }
                CanvasCommand.Update(previous.id, previous.version, element.copy(version = previous.version, zIndex = previous.zIndex))
            }
        }
}
