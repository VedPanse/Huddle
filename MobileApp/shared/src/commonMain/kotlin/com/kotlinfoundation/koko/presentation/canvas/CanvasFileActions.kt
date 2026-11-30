package com.kotlinfoundation.koko.presentation.canvas

import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferProgress
import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferStatus
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionStage
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns one file action and one bounded retry request. Controls are confined to [scope]; worker callbacks
 * marshal back to that context before inspecting the document or crossing an irreversible boundary.
 */
internal class CanvasFileActions(
    private val scope: CoroutineScope,
    private val currentContext: () -> CanvasFileContext,
    private val onState: (CanvasFileActionUiState?) -> Unit,
    private val execute: suspend Action.(CanvasWorkspaceEffect) -> CanvasFileOutcome,
) {
    private val ownerContext = scope.coroutineContext.minusKey(Job)
    private var nextId = 0L
    private var current: Entry? = null
    private var closed = false

    val isBusy: Boolean get() = current?.job != null

    // Platform picker/preparation failures become file-action state; cancellation is rethrown unchanged.
    @Suppress("TooGenericExceptionCaught")
    fun start(
        effect: CanvasWorkspaceEffect,
        context: CanvasFileContext,
    ): Boolean {
        if (closed || current?.job != null || context != currentContext()) return false
        val kind = effect.fileKind()
        val stage =
            when (kind) {
                CanvasFileActionKind.IMPORT_PHOTO, CanvasFileActionKind.IMPORT_FILE -> CanvasFileActionStage.CHOOSING
                else -> CanvasFileActionStage.PREPARING
            }
        val entry =
            Entry(
                ++nextId,
                effect,
                context,
                CanvasFileActionUiState(nextId, kind, stage, canCancel = stage != CanvasFileActionStage.CHOOSING),
            )
        val job =
            scope.launch(start = CoroutineStart.LAZY) {
                try {
                    entry.outcome = execute(Action(entry.id), effect)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    entry.failure = error
                }
            }
        entry.job = job
        current = entry
        job.invokeOnCompletion { cause -> scope.launch { complete(entry, cause) } }
        onState(entry.ui)
        job.start()
        return true
    }

    fun cancel(id: Long) {
        val entry = current?.takeIf { it.id == id && it.ui.canCancel && it.job?.isCompleted == false } ?: return
        cancel(entry)
    }

    fun retry(id: Long) {
        val entry = current?.takeIf { it.id == id && it.ui.canRetry && it.job == null } ?: return
        if (!entry.matches(currentContext())) {
            dismiss(id)
            return
        }
        start(entry.effect, currentContext())
    }

    fun dismiss(id: Long) {
        val entry = current?.takeIf { it.id == id && it.job == null } ?: return
        if (current === entry) {
            current = null
            onState(null)
        }
    }

    /** A clear, archive switch or game/view change cannot reuse a previous picker result or retry. */
    fun contextChanged() {
        val entry = current ?: return
        if (entry.matches(currentContext())) return
        if (entry.job == null) {
            current = null
            onState(null)
        } else {
            cancel(entry)
        }
    }

    fun close() {
        closed = true
        current?.job?.cancel()
        current = null
        onState(null)
    }

    private fun cancel(entry: Entry) {
        entry.cancelRequested = true
        entry.ui = entry.ui.copy(stage = CanvasFileActionStage.CANCELLING, canCancel = false, canRetry = false)
        onState(entry.ui)
        entry.job?.cancel()
    }

    private fun complete(
        entry: Entry,
        cause: Throwable?,
    ) {
        if (closed || current !== entry) return
        entry.job = null
        if (!entry.matches(currentContext())) {
            current = null
            onState(null)
            return
        }
        val cancelled = cause is CancellationException || entry.cancelRequested
        val confirmedCancellation = !cancelled && entry.failure == null && entry.outcome == CanvasFileOutcome.CANCELLED
        val failure = completionFailure(entry, cause, cancelled)
        val stage =
            when {
                failure != null -> CanvasFileActionStage.FAILED
                cancelled || confirmedCancellation -> CanvasFileActionStage.CANCELLED
                else -> CanvasFileActionStage.SUCCEEDED
            }
        entry.ui =
            entry.ui.copy(
                stage = stage,
                error = failure?.message?.take(MAX_FILE_ACTION_ERROR_LENGTH),
                canCancel = false,
                canRetry = stage != CanvasFileActionStage.SUCCEEDED && (!entry.irreversible || confirmedCancellation),
            )
        onState(entry.ui)
        entry.failure = null
    }

    private fun completionFailure(
        entry: Entry,
        cause: Throwable?,
        cancelled: Boolean,
    ): Throwable? =
        when {
            cancelled && !entry.irreversible -> {
                null
            }

            entry.failure != null -> {
                entry.failure
            }

            cause != null && cause !is CancellationException -> {
                cause
            }

            cancelled && entry.irreversible -> {
                IllegalStateException(
                    "The system may have received this file action. Check the destination before trying again.",
                )
            }

            else -> {
                null
            }
        }

    /** All mutating worker effects call [ensureCurrent] immediately before using their result. */
    inner class Action internal constructor(
        private val id: Long,
    ) {
        suspend fun ensureCurrent() =
            withContext(ownerContext) {
                requireCurrent()
                currentCoroutineContext().ensureActive()
            }

        suspend fun phase(
            stage: CanvasFileActionStage,
            fileName: String? = null,
        ) = withContext(ownerContext) {
            val entry = requireCurrent()
            check(!entry.irreversible) { "This file action was already handed off." }
            check(
                stage == CanvasFileActionStage.CHOOSING ||
                    stage == CanvasFileActionStage.PREPARING || stage == CanvasFileActionStage.WAITING_FOR_PEER,
            ) { "Only preparation and picker phases can be reported before handing off a file action." }
            entry.ui =
                entry.ui.copy(
                    stage = stage,
                    fileName = fileName?.take(MAX_FILE_ACTION_NAME_LENGTH) ?: entry.ui.fileName,
                    canCancel = stage != CanvasFileActionStage.CHOOSING,
                )
            onState(entry.ui)
        }

        /** Measured bytes come from the admitted transfer owner, never elapsed-time estimates. */
        suspend fun transfer(progress: CanvasAssetTransferProgress) =
            withContext(ownerContext) {
                val entry = requireCurrent()
                check(!entry.irreversible) { "This file action was already handed off." }
                val stage =
                    when (progress.status) {
                        CanvasAssetTransferStatus.RECEIVING -> CanvasFileActionStage.RECEIVING
                        CanvasAssetTransferStatus.PAUSED -> CanvasFileActionStage.PAUSED
                        CanvasAssetTransferStatus.VERIFYING -> CanvasFileActionStage.VERIFYING
                        CanvasAssetTransferStatus.COMPLETE -> CanvasFileActionStage.PREPARING
                        CanvasAssetTransferStatus.FAILED -> error(progress.error ?: "This file could not be received.")
                    }
                entry.ui =
                    entry.ui.copy(
                        stage = stage,
                        receivedBytes = progress.receivedBytes,
                        totalBytes = progress.totalBytes.takeIf { it > 0 },
                        error = progress.error,
                        canCancel = true,
                    )
                onState(entry.ui)
            }

        /** After a canonical command or external save begins, an ambiguous failure must not retry it. */
        suspend fun beginCommit() =
            withContext(ownerContext) {
                val entry = requireCurrent()
                entry.irreversible = true
                entry.ui = entry.ui.copy(stage = CanvasFileActionStage.SAVING, canCancel = false)
                onState(entry.ui)
            }

        private suspend fun requireCurrent(): Entry {
            currentCoroutineContext().ensureActive()
            val entry = current
            if (closed || entry == null) {
                throw CancellationException("The canvas changed before the file action finished.")
            }
            if (entry.id != id || entry.cancelRequested || !entry.matches(currentContext())) {
                throw CancellationException("The canvas changed before the file action finished.")
            }
            return entry
        }
    }

    private class Entry(
        val id: Long,
        val effect: CanvasWorkspaceEffect,
        val context: CanvasFileContext,
        var ui: CanvasFileActionUiState,
    ) {
        var job: Job? = null
        var outcome: CanvasFileOutcome = CanvasFileOutcome.COMPLETED
        var failure: Exception? = null
        var cancelRequested = false
        var irreversible = false

        fun matches(current: CanvasFileContext): Boolean {
            val resumableDownload =
                ui.kind == CanvasFileActionKind.DOWNLOAD && !context.privateMode &&
                    context.activityId != null && context.hostProfileId != null
            return if (resumableDownload) context.copy(connectionStatus = current.connectionStatus) == current else context == current
        }
    }
}

/** Revisions may change while drawing; generation, focused document and view ownership may not. */
internal data class CanvasFileContext(
    val documentId: String,
    val generation: Long,
    val actorId: String,
    val viewEpoch: Long,
    val privateMode: Boolean,
    val gameId: String?,
    val replayIndex: Int?,
    val connectionStatus: RoomConnectionStatus?,
    val activityId: String? = null,
    val hostProfileId: String? = null,
)

internal enum class CanvasFileOutcome { COMPLETED, CANCELLED }

internal fun CanvasWorkspaceEffect.fileKind(): CanvasFileActionKind =
    when (this) {
        is CanvasWorkspaceEffect.ImportPhoto -> CanvasFileActionKind.IMPORT_PHOTO
        is CanvasWorkspaceEffect.ImportFile -> CanvasFileActionKind.IMPORT_FILE
        is CanvasWorkspaceEffect.DownloadAsset -> CanvasFileActionKind.DOWNLOAD
        is CanvasWorkspaceEffect.Export -> CanvasFileActionKind.EXPORT
        else -> error("This editor effect is not a file action.")
    }

internal fun CanvasWorkspaceEffect.isFileAction(): Boolean =
    this is CanvasWorkspaceEffect.ImportPhoto || this is CanvasWorkspaceEffect.ImportFile ||
        this is CanvasWorkspaceEffect.DownloadAsset || this is CanvasWorkspaceEffect.Export

private const val MAX_FILE_ACTION_ERROR_LENGTH = 240
private const val MAX_FILE_ACTION_NAME_LENGTH = 160
