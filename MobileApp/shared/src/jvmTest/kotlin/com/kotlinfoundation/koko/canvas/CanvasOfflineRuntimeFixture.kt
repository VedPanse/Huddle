package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasBranchRepository
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.source.local.AppDatabase
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationAckResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationRequest
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.nearby.GroupNearbyFixture
import com.kotlinfoundation.koko.presentation.canvas.HuddleCanvasRuntime
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import java.util.concurrent.Executors
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Real SQLite and actual native framing/admission, with every mutable app collaborator on one owned thread. */
internal class CanvasOfflineRuntimeFixture(
    val database: AppDatabase,
    val branches: CanvasBranchRepository,
    dispatcher: CoroutineDispatcher,
) {
    val network = GroupNearbyFixture(dispatcher)
    val host = network.node("mac")
    val guest = network.node("phone")
    val errors = mutableListOf<Throwable>()
    val modes = mutableListOf<Boolean>()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    val storage = CanvasStorageRepository(database.canvasSavedWorkDao(), BackgroundExecutor(dispatcher, reportError = errors::add))
    lateinit var runtime: HuddleCanvasRuntime
        private set

    val state get() = runtime.uiState.value
    val liveId get() = host.repository.canvasState.value.document.id

    suspend fun open() {
        host.discover()
        guest.discover()
        await {
            host.repository.peopleState.value.people
                .isNotEmpty()
        }
        host.repository.invite(guest.endpoint).getOrThrow()
        await { guest.repository.peopleState.value.invitation != null }
        guest.repository.acceptInvitation(assertNotNull(guest.repository.peopleState.value.invitation).id).getOrThrow()
        await { host.repository.state.value.participants.size == 2 }
        val studio = assertNotNull(host.repository.peopleState.value.activity)
        host.repository.openHostedCanvas(studio.id, setOf(guest.id)).getOrThrow()
        await { guest.repository.canvasState.value.ready && guest.repository.canvasState.value.document.id == studio.id }
        host.repository
            .submitCanvas(
                CanvasCommand.Add(
                    CanvasElement(NOTE_ID, host.id, CanvasBounds(0.0, 0.0, 200.0, 100.0), CanvasContent.Note("Accepted input")),
                ),
            ).getOrThrow()
        host.repository.submitCanvas(CanvasCommand.ReleaseLease(NOTE_ID)).getOrThrow()
        await {
            guest.repository.canvasState.value.document.elements
                .any { it.id == NOTE_ID }
        }
        runtime =
            HuddleCanvasRuntime(scope, guest.repository, guest.repository, storage, guest.assets, errors::add, {}, {})
        runtime.enableOfflineCopies(branches, onModeChanged = modes::add)
        await { state.offline.canCreate }
        runtime.flush().getOrThrow()
    }

    suspend fun createCopy(): CanvasSavedWork {
        runtime.onUiEvent(CanvasOfflineUiEvent.CreateCopy("Offline ideas"))
        await { state.offline.currentBranch != null && !state.offline.isWorking }
        return assertNotNull(storage.get(state.document.id).getOrThrow())
    }

    suspend fun editPrivateNote(text: String) {
        runtime.onUiEvent(CanvasWorkspaceUiEvent.SelectElement(NOTE_ID))
        runtime.onUiEvent(CanvasWorkspaceUiEvent.EditSelectedText)
        runtime.onUiEvent(CanvasWorkspaceUiEvent.EditorTextChanged(text))
        runtime.onUiEvent(CanvasWorkspaceUiEvent.SaveEditor)
        runtime.flush().getOrThrow()
        await {
            val note =
                state.shared.document.elements
                    .single { it.id == NOTE_ID }
                    .content as CanvasContent.Note
            note.text == text
        }
    }

    fun addPendingText(text: String) {
        runtime.onUiEvent(CanvasWorkspaceUiEvent.Add(CanvasAddKind.TEXT))
        runtime.onUiEvent(CanvasWorkspaceUiEvent.EditorTextChanged(text))
        runtime.onUiEvent(CanvasWorkspaceUiEvent.SaveEditor)
    }

    suspend fun returnLive() {
        await { state.offline.canReturnToShared && !state.offline.isWorking }
        runtime.onUiEvent(CanvasOfflineUiEvent.ReturnToShared)
        await { state.document.id == liveId && !state.offline.isWorking && modes.lastOrNull() == false }
    }

    suspend fun review(id: String) {
        runtime.onUiEvent(CanvasOfflineUiEvent.Review(id))
        await {
            state.offline.review
                ?.branch
                ?.id == id && !state.offline.isWorking
        }
    }

    suspend fun editRemoteNote(text: String) {
        val element =
            host.repository.canvasState.value.document.elements
                .single { it.id == NOTE_ID }
        host.repository
            .submitCanvas(
                CanvasCommand.Update(element.id, element.version, element.copy(content = CanvasContent.Note(text))),
            ).getOrThrow()
        val revision = host.repository.canvasState.value.document.revision
        await { guest.repository.canvasState.value.document.revision == revision }
    }

    fun mergeRequests(): List<CanvasOperationRequest> =
        network.packets.mapNotNull { packet ->
            val request = packet.message as? CanvasOperationRequest ?: return@mapNotNull null
            request.takeIf { CanvasDocumentCodec.decodeOperation(it.operation).command is CanvasCommand.Merge }
        }

    fun holdConfirmations() {
        network.packetDelivery = { it.to != guest.endpoint || it.message !is CanvasOperationAckResponse }
    }

    suspend fun deliverConfirmation() {
        val packet = network.packets.last { it.to == guest.endpoint && it.message is CanvasOperationAckResponse }
        network.packetDelivery = null
        network.send(packet.from, packet.to, packet.message)
        yield()
    }

    suspend fun applyWithoutConfirmation() {
        val previousRevision = guest.repository.canvasState.value.document.revision
        holdConfirmations()
        runtime.onUiEvent(CanvasOfflineUiEvent.Apply)
        await { network.packets.any { it.to == guest.endpoint && it.message is CanvasOperationAckResponse } }
        val receipt =
            network.packets
                .last { it.to == guest.endpoint && it.message is CanvasOperationAckResponse }
                .message as CanvasOperationAckResponse
        assertNull(receipt.error, "This scenario requires host acceptance before its acknowledgement is delivered.")
        assertTrue(host.repository.canvasState.value.document.revision > previousRevision)
        await { guest.repository.canvasState.value.document == host.repository.canvasState.value.document }
        await { state.shared.document == guest.repository.canvasState.value.document }
        runtime.flush().getOrThrow()
    }

    suspend fun close() {
        if (::runtime.isInitialized) {
            runtime.flush().getOrThrow()
            runtime.close()
        }
        scope.cancel()
        network.close()
        yield()
    }

    companion object {
        const val NOTE_ID = "accepted-note"
    }
}

internal suspend fun await(condition: suspend () -> Boolean) {
    withTimeout(5_000) {
        while (!condition()) delay(5)
    }
}

internal suspend fun withOfflineRuntime(block: suspend CanvasOfflineRuntimeFixture.() -> Unit) {
    Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { dispatcher ->
        withContext(dispatcher) {
            withBranchDatabase { database, branches, _ ->
                val fixture = CanvasOfflineRuntimeFixture(database, branches, dispatcher)
                try {
                    fixture.open()
                    fixture.block()
                } finally {
                    fixture.close()
                }
            }
        }
    }
}
