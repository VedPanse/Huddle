package com.kotlinfoundation.koko.presentation.components.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasIntentRejection
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasTransform
import com.kotlinfoundation.koko.domain.model.nearby.HuddleTextMessage
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameAction
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasHostHandoffPresentation
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasMessageDraft
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPngRenderer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasRuler
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasViewport
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.min

/** Local editor state and deterministic intents. Networking and accepted history belong to the owner. */
class CanvasEditorController(
    private val onEffect: (CanvasWorkspaceEffect) -> Unit = {},
) {
    private val mutableState = MutableStateFlow(CanvasWorkspaceUiState())
    val uiState: StateFlow<CanvasWorkspaceUiState> = mutableState.asStateFlow()
    private var renderer: CanvasPngRenderer? = null
    private val intents = CanvasEditorIntents()
    private val gestures =
        CanvasGestureController(
            currentState = { mutableState.value },
            updateState = { mutableState.value = it },
            commit = ::commit,
            onEffect = onEffect,
        )

    private val view = EditorView(this)

    private val objects =
        CanvasObjectEditor(
            currentState = { mutableState.value },
            updateState = { mutableState.value = it },
            commit = ::commit,
            onEffect = onEffect,
            fitContent = view::fitContent,
        )

    private val photos =
        CanvasPhotoEditor(
            currentState = { mutableState.value },
            updateState = { mutableState.value = it },
            commit = ::commit,
            updateElement = objects::update,
        )

    fun updateShared(shared: CanvasWorkspaceSharedState) {
        val state = mutableState.value
        if (sharedStateInvalidatesGesture(state, shared)) gestures.cancelGesture()
        mutableState.value = reconcileCanvasShared(state, mutableState.value, shared)
        intents.reconcile(mutableState.value)
    }

    /** Delivery and lifecycle errors cannot identify or revoke another completed local intention. */
    fun reportError(
        message: String?,
        rejection: CanvasIntentRejection? = null,
    ) = change { state ->
        rejection?.let { intents.reject(state, it) }
            ?: state.copy(error = message, photoPreview = if (message == null) state.photoPreview else null)
    }

    /** Local effect status never changes canonical content or gesture/version authority. */
    fun reportStatus(
        fileAction: CanvasFileActionUiState? = mutableState.value.fileAction,
        offline: CanvasOfflineUiState = mutableState.value.offline,
        hostHandoff: CanvasHostHandoffPresentation? = mutableState.value.hostHandoff,
    ) = change { it.copy(fileAction = fileAction, offline = offline, hostHandoff = hostHandoff) }

    /** Complete an active gesture before the runtime drains its already queued canonical effects. */
    fun pauseInput(paused: Boolean) {
        if (paused && !mutableState.value.inputPaused) onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        photos.cancel()
        change { it.copy(inputPaused = paused) }
    }

    internal fun beginMessage(): CanvasMessageDraft? {
        val state = mutableState.value
        val draft = state.messageDraft
        val messageOpen = state.panel == CanvasPanel.MESSAGES && state.shared.messageActivityId != null
        if (!messageOpen || draft.sending || draft.text.isBlank()) {
            return null
        }
        val pending = draft.copy(sending = true, failed = false)
        change { it.copy(messageDraft = pending) }
        return pending
    }

    internal fun finishMessage(
        pending: CanvasMessageDraft,
        delivered: Boolean,
    ) = change { state ->
        if (state.messageDraft !== pending) {
            state
        } else {
            state.copy(
                messageSentRevision = if (delivered) state.messageSentRevision + 1 else state.messageSentRevision,
                messageDraft = if (delivered) CanvasMessageDraft() else pending.copy(sending = false, failed = true),
            )
        }
    }

    private val events = EditorEvents(this)

    fun onUiEvent(event: CanvasWorkspaceUiEvent) {
        if (!event.preservesPhotoPreview) photos.cancel()
        events.dispatch(event)
    }

    /** Coordinates local tool, viewport and panel transitions under the editor's state owner. */
    private class EditorView(
        private val owner: CanvasEditorController,
    ) {
        fun jump(
            personId: String,
            follow: Boolean,
        ) {
            with(owner) {
                val presence =
                    mutableState.value.shared.presence
                        .firstOrNull { it.personId == personId } ?: return
                val center = presence.viewport?.center ?: presence.cursor ?: return
                gestures.cancelGesture()
                change {
                    it.copy(
                        viewport = it.viewport.copy(center = center),
                        followPersonId = if (follow) personId else null,
                        panel = if (follow) CanvasPanel.NONE else it.panel,
                    )
                }
            }
        }

        fun fitContent() {
            with(owner) {
                val state = mutableState.value
                val elements = if (state.selection.isEmpty()) state.elements else state.selectedElements
                val bounds = unionBounds(elements.map { it.bounds }) ?: CanvasBounds(x = 0.0, y = 0.0, width = 1024.0, height = 768.0)
                change {
                    it.copy(
                        viewport =
                            it.viewport.copy(
                                center = bounds.center,
                                zoom =
                                    min(
                                        (it.viewport.width - FIT_HORIZONTAL_INSET).coerceAtLeast(MIN_FIT_VIEWPORT_EXTENT) / bounds.width,
                                        (it.viewport.height - FIT_VERTICAL_INSET).coerceAtLeast(MIN_FIT_VIEWPORT_EXTENT) / bounds.height,
                                    ).coerceIn(
                                        MIN_ZOOM,
                                        MAX_ZOOM,
                                    ),
                            ),
                        followPersonId = null,
                    )
                }
                presence(null)
            }
        }

        fun selectTool(
            tool: CanvasTool,
            drawModeEnabled: Boolean,
        ) {
            with(owner) {
                gestures.cancelGesture()
                if (tool == CanvasTool.RULER) {
                    change {
                        val guide = if (it.ruler == null) CanvasRuler(CanvasPoint(it.viewport.width / 2, it.viewport.height / 2)) else null
                        it.copy(ruler = guide, panel = CanvasPanel.NONE)
                    }
                    return
                }
                if (tool != CanvasTool.SELECT) objects.releaseSelection()
                change {
                    it.copy(
                        tool = tool,
                        drawModeEnabled = drawModeEnabled,
                        eraserMode = if (tool == CanvasTool.ERASER || tool == CanvasTool.PIXEL_ERASER) tool else it.eraserMode,
                        lastInstrument = if (tool.isTrayInstrument) tool else it.lastInstrument,
                        selection = if (tool == CanvasTool.SELECT) it.selection else emptySet(),
                        panel = CanvasPanel.NONE,
                        followPersonId = null,
                    )
                }
            }
        }

        fun navigate(event: CanvasWorkspaceUiEvent.Navigate) =
            with(owner) {
                gestures.cancelGesture()
                val state = mutableState.value
                val old = state.viewport
                val anchor = event.anchor ?: CanvasPoint(x = old.width / 2, y = old.height / 2)
                val before = old.worldAt(anchor)
                val zoom = (old.zoom * event.zoomFactor.coerceIn(MIN_ZOOM_STEP_FACTOR, MAX_ZOOM_STEP_FACTOR)).coerceIn(MIN_ZOOM, MAX_ZOOM)
                val centered =
                    old.copy(
                        zoom = zoom,
                        center = point(old.center.x - event.panX / old.zoom, old.center.y - event.panY / old.zoom),
                    )
                val after = centered.worldAt(anchor)
                change {
                    it.copy(
                        viewport =
                            centered.copy(
                                center =
                                    point(
                                        centered.center.x + before.x - after.x - event.panX / old.zoom,
                                        centered.center.y + before.y - after.y - event.panY / old.zoom,
                                    ),
                            ),
                        followPersonId = null,
                    )
                }
                presence(null)
            }

        fun selectPanel(event: CanvasWorkspaceUiEvent.PanelSelected) {
            with(owner) {
                if (!event.panel.canOpenIn(mutableState.value)) return@with
                if (event.panel == CanvasPanel.REPLAY) {
                    gestures.cancelGesture()
                    change {
                        it.copy(
                            panel = CanvasPanel.REPLAY,
                            activeGameId = null,
                            selection = emptySet(),
                            replayIndex =
                                it.shared.replay?.let { replay ->
                                    replay.frameCount - 1
                                },
                        )
                    }
                } else {
                    change { state ->
                        val panel = if (state.panel == event.panel) CanvasPanel.NONE else event.panel
                        state.copy(
                            panel = panel,
                            lastReadMessageId =
                                if (panel ==
                                    CanvasPanel.MESSAGES
                                ) {
                                    state.shared.messages
                                        .lastOrNull()
                                        ?.id
                                } else {
                                    state.lastReadMessageId
                                },
                        )
                    }
                }
            }
        }

        fun resize(event: CanvasWorkspaceUiEvent.SizeChanged) {
            with(owner) {
                val viewport = mutableState.value.viewport
                val positiveSize = event.width > 0 && event.height > 0
                if (positiveSize && (event.width != viewport.width || event.height != viewport.height)) {
                    gestures.cancelGesture()
                    change {
                        val guide =
                            it.ruler?.let { ruler ->
                                ruler.copy(
                                    center =
                                        CanvasPoint(
                                            ruler.center.x * event.width / viewport.width,
                                            ruler.center.y * event.height / viewport.height,
                                        ),
                                )
                            }
                        it.copy(viewport = it.viewport.copy(width = event.width, height = event.height), ruler = guide)
                    }
                }
            }
        }

        fun moveRuler(event: CanvasWorkspaceUiEvent.RulerPositionChanged) {
            with(owner) {
                change {
                    if (it.ruler != null && it.drawModeEnabled) it.copy(ruler = event.ruler) else it
                }
            }
        }

        fun style(event: CanvasWorkspaceUiEvent) {
            with(owner) {
                when (event) {
                    is CanvasWorkspaceUiEvent.ColorSelected -> {
                        change { it.copy(colorArgb = event.argb) }
                        objects.editColor(event.argb)
                    }

                    is CanvasWorkspaceUiEvent.EraserSizeSelected -> {
                        change { it.copy(eraserSize = event.size) }
                    }

                    is CanvasWorkspaceUiEvent.WidthSelected -> {
                        change { it.copy(strokeWidth = event.width.coerceIn(1.0, MAX_TOOL_STROKE_WIDTH)) }
                    }

                    else -> {}
                }
            }
        }
    }

    /** Cohesive input groups share the controller's private owner; no second mutable state is exposed. */
    private class EditorEvents(
        private val owner: CanvasEditorController,
    ) {
        private val snapshots = EditorSnapshots(owner)

        fun dispatch(event: CanvasWorkspaceUiEvent) {
            when (event) {
                is CanvasWorkspaceUiEvent.HostHandoff, CanvasWorkspaceUiEvent.SendMessage -> Unit

                is CanvasWorkspaceUiEvent.MessageChanged -> messageChanged(event)

                // Consumed by Huddle's lifecycle owner.
                is CanvasOfflineUiEvent -> owner.onEffect(CanvasWorkspaceEffect.Offline(event))

                is CanvasWorkspaceUiEvent.CancelFileAction, is CanvasWorkspaceUiEvent.RetryFileAction,
                is CanvasWorkspaceUiEvent.DismissFileAction, is CanvasWorkspaceUiEvent.RendererReady,
                is CanvasWorkspaceUiEvent.SelectElement,
                -> lifecycleAndSelection(event)

                is CanvasWorkspaceUiEvent.ToolSelected, is CanvasWorkspaceUiEvent.PanelSelected,
                CanvasWorkspaceUiEvent.ToggleDrawMode, is CanvasWorkspaceUiEvent.SizeChanged,
                -> toolMode(event)

                is CanvasWorkspaceUiEvent.BeginRotation, is CanvasWorkspaceUiEvent.RotationChanged,
                is CanvasWorkspaceUiEvent.RulerPositionChanged,
                is CanvasWorkspaceUiEvent.Navigate, is CanvasWorkspaceUiEvent.PointerDown,
                is CanvasWorkspaceUiEvent.PointerMoved, is CanvasWorkspaceUiEvent.PointerSamples, CanvasWorkspaceUiEvent.PointerUp,
                CanvasWorkspaceUiEvent.CancelGesture, is CanvasWorkspaceUiEvent.Hover,
                is CanvasWorkspaceUiEvent.ColorSelected, is CanvasWorkspaceUiEvent.WidthSelected,
                is CanvasWorkspaceUiEvent.EraserSizeSelected,
                -> pointer(event)

                is CanvasWorkspaceUiEvent.Add, is CanvasWorkspaceUiEvent.AddTemplate,
                is CanvasWorkspaceUiEvent.EditorTextChanged, CanvasWorkspaceUiEvent.SaveEditor,
                CanvasWorkspaceUiEvent.DismissEditor, CanvasWorkspaceUiEvent.EditSelectedText,
                is CanvasWorkspaceUiEvent.EditSelection, is CanvasWorkspaceUiEvent.FontSizeChanged,
                -> textEditing(event)

                is CanvasWorkspaceUiEvent.TransformSelection, is CanvasWorkspaceUiEvent.ShapeSelected,
                is CanvasWorkspaceUiEvent.WidgetAction, is CanvasWorkspaceUiEvent.DownloadAsset,
                -> objectEditing(event)

                is CanvasWorkspaceUiEvent.PhotoAdjustmentsPreviewed, CanvasWorkspaceUiEvent.PhotoAdjustmentFinished,
                is CanvasWorkspaceUiEvent.PhotoFilterSelected, CanvasWorkspaceUiEvent.ResetPhotoAdjustments,
                -> owner.photos.handle(event)

                is CanvasWorkspaceUiEvent.RenameHuddle, CanvasWorkspaceUiEvent.RequestClear, CanvasWorkspaceUiEvent.ConfirmClear,
                CanvasWorkspaceUiEvent.DismissClear, CanvasWorkspaceUiEvent.SelectAll,
                CanvasWorkspaceUiEvent.Escape, is CanvasWorkspaceUiEvent.SpacePressed,
                -> history(event)

                is CanvasWorkspaceUiEvent.JumpToPerson, is CanvasWorkspaceUiEvent.FollowPerson,
                is CanvasWorkspaceUiEvent.ShowGameGallery, is CanvasWorkspaceUiEvent.ReplayPositionChanged,
                -> presenceAndReplay(event)

                is CanvasWorkspaceUiEvent.FocusGame, is CanvasWorkspaceUiEvent.GameAction,
                is CanvasWorkspaceUiEvent.GuessChanged, CanvasWorkspaceUiEvent.SubmitGuess,
                -> games(event)

                is CanvasWorkspaceUiEvent.Export, CanvasWorkspaceUiEvent.SavePrivateDraft,
                CanvasWorkspaceUiEvent.OpenHistory, CanvasWorkspaceUiEvent.Leave,
                CanvasWorkspaceUiEvent.FitContent, CanvasWorkspaceUiEvent.DismissError,
                CanvasWorkspaceUiEvent.Undo, CanvasWorkspaceUiEvent.Redo,
                -> fileNavigation(event)
            }
        }

        private fun messageChanged(event: CanvasWorkspaceUiEvent.MessageChanged) {
            owner.change { state ->
                val messageOpen = state.panel == CanvasPanel.MESSAGES && state.shared.messageActivityId != null
                if (!messageOpen || state.messageDraft.sending || event.text.length > HuddleTextMessage.MAX_LENGTH) {
                    state
                } else {
                    state.copy(messageDraft = CanvasMessageDraft(text = event.text))
                }
            }
        }

        private fun lifecycleAndSelection(event: CanvasWorkspaceUiEvent): Boolean =
            with(owner) {
                when (event) {
                    // Consumed by HuddleCanvasRuntime before ordinary editor input is delegated here.
                    is CanvasWorkspaceUiEvent.CancelFileAction,
                    is CanvasWorkspaceUiEvent.RetryFileAction,
                    is CanvasWorkspaceUiEvent.DismissFileAction,
                    -> {
                    }

                    is CanvasWorkspaceUiEvent.RendererReady -> {
                        renderer = event.renderer
                    }

                    is CanvasWorkspaceUiEvent.SelectElement -> {
                        gestures.cancelGesture()
                        if (mutableState.value.elements.any { it.id == event.id }) {
                            change {
                                it.copy(
                                    tool = CanvasTool.SELECT,
                                    selection = setOf(event.id),
                                    panel = CanvasPanel.NONE,
                                    followPersonId = null,
                                )
                            }
                        }
                    }

                    else -> {
                        return@with false
                    }
                }
                true
            }

        private fun toolMode(event: CanvasWorkspaceUiEvent): Boolean =
            with(owner) {
                when (event) {
                    CanvasWorkspaceUiEvent.ToggleDrawMode -> {
                        val state = mutableState.value
                        val enable = !state.drawModeEnabled
                        val tool = if (enable && state.canEdit && state.shared.isConnected) state.lastInstrument else CanvasTool.SELECT
                        view.selectTool(tool, enable)
                    }

                    is CanvasWorkspaceUiEvent.ToolSelected -> {
                        view.selectTool(event.tool, event.tool.isTrayInstrument || mutableState.value.drawModeEnabled)
                    }

                    is CanvasWorkspaceUiEvent.PanelSelected -> {
                        view.selectPanel(event)
                    }

                    is CanvasWorkspaceUiEvent.SizeChanged -> {
                        view.resize(event)
                    }

                    else -> {
                        return@with false
                    }
                }
                true
            }

        private fun pointer(event: CanvasWorkspaceUiEvent): Boolean =
            with(owner) {
                when (event) {
                    is CanvasWorkspaceUiEvent.Navigate -> {
                        view.navigate(event)
                    }

                    is CanvasWorkspaceUiEvent.RulerPositionChanged -> {
                        view.moveRuler(event)
                    }

                    is CanvasWorkspaceUiEvent.BeginRotation -> {
                        gestures.beginRotation(event.targetIds)
                    }

                    is CanvasWorkspaceUiEvent.RotationChanged -> {
                        gestures.rotateTo(event.degrees)
                    }

                    is CanvasWorkspaceUiEvent.PointerDown -> {
                        gestures.pointerDown(event)
                    }

                    is CanvasWorkspaceUiEvent.PointerMoved -> {
                        gestures.pointerMoved(event.point)
                    }

                    is CanvasWorkspaceUiEvent.PointerSamples -> {
                        gestures.pointerSamples(event.points)
                    }

                    CanvasWorkspaceUiEvent.PointerUp -> {
                        gestures.finishGesture()
                    }

                    CanvasWorkspaceUiEvent.CancelGesture -> {
                        gestures.cancelGesture()
                    }

                    is CanvasWorkspaceUiEvent.Hover -> {
                        presence(event.point)
                    }

                    is CanvasWorkspaceUiEvent.ColorSelected,
                    is CanvasWorkspaceUiEvent.EraserSizeSelected,
                    is CanvasWorkspaceUiEvent.WidthSelected,
                    -> {
                        view.style(event)
                    }

                    else -> {
                        return@with false
                    }
                }
                true
            }

        private fun textEditing(event: CanvasWorkspaceUiEvent): Boolean =
            with(owner) {
                when (event) {
                    is CanvasWorkspaceUiEvent.Add -> {
                        objects.add(event.kind)
                    }

                    is CanvasWorkspaceUiEvent.AddTemplate -> {
                        objects.addTemplate(event)
                    }

                    is CanvasWorkspaceUiEvent.EditorTextChanged -> {
                        change { it.copy(editor = it.editor?.copy(text = event.text.take(CanvasLimits.MAX_TEXT_LENGTH))) }
                    }

                    CanvasWorkspaceUiEvent.SaveEditor -> {
                        objects.saveEditor()
                    }

                    CanvasWorkspaceUiEvent.DismissEditor -> {
                        objects.releaseSelection()
                        change { it.copy(editor = null) }
                    }

                    CanvasWorkspaceUiEvent.EditSelectedText -> {
                        objects.editText()
                    }

                    is CanvasWorkspaceUiEvent.EditSelection -> {
                        objects.editSelection(event.action)
                    }

                    is CanvasWorkspaceUiEvent.FontSizeChanged -> {
                        objects.mutateSelected { element ->
                            element.copy(
                                content =
                                    (element.content as? CanvasContent.Text)?.copy(
                                        fontSize =
                                            event.size.coerceIn(
                                                MIN_TEXT_FONT_SIZE,
                                                MAX_TEXT_FONT_SIZE,
                                            ),
                                    ) ?: element.content,
                            )
                        }
                    }

                    else -> {
                        return@with false
                    }
                }
                true
            }

        private fun objectEditing(event: CanvasWorkspaceUiEvent): Boolean =
            with(owner) {
                when (event) {
                    is CanvasWorkspaceUiEvent.TransformSelection -> {
                        objects.transformSelection(
                            CanvasTransform(
                                event.translationX,
                                event.translationY,
                                event.scale.coerceIn(
                                    MIN_SELECTION_SCALE,
                                    MAX_SELECTION_SCALE,
                                ),
                                event.rotationDegrees,
                                selectionBounds()?.center ?: CanvasPoint(
                                    x = 0.0,
                                    y = 0.0,
                                ),
                            ),
                        )
                    }

                    is CanvasWorkspaceUiEvent.ShapeSelected -> {
                        objects.mutateSelected {
                            it.copy(content = (it.content as? CanvasContent.Shape)?.copy(kind = event.kind) ?: it.content)
                        }
                    }

                    is CanvasWorkspaceUiEvent.WidgetAction -> {
                        mutableState.value.elements.firstOrNull { it.id == event.elementId }?.let {
                            commit(
                                CanvasCommand.WidgetAction(
                                    it.id,
                                    event.expectedVersion ?: it.version,
                                    event.action,
                                ),
                            )
                        }
                    }

                    is CanvasWorkspaceUiEvent.DownloadAsset -> {
                        onEffect(CanvasWorkspaceEffect.DownloadAsset(event.assetId, event.name))
                    }

                    else -> {
                        return@with false
                    }
                }
                true
            }

        private fun history(event: CanvasWorkspaceUiEvent): Boolean =
            with(owner) {
                when (event) {
                    is CanvasWorkspaceUiEvent.RenameHuddle -> {
                        snapshots.rename(event)
                    }

                    CanvasWorkspaceUiEvent.RequestClear -> {
                        if (canClear) change { it.copy(clearRequested = true, panel = CanvasPanel.NONE) }
                    }

                    CanvasWorkspaceUiEvent.ConfirmClear -> {
                        if (mutableState.value.clearRequested && canClear) {
                            gestures.cancelGesture()
                            commit(CanvasCommand.Clear)
                        }
                        change { it.copy(clearRequested = false, selection = emptySet(), optimistic = emptyMap()) }
                    }

                    CanvasWorkspaceUiEvent.DismissClear -> {
                        change { it.copy(clearRequested = false) }
                    }

                    CanvasWorkspaceUiEvent.SelectAll -> {
                        change {
                            it.copy(
                                tool = CanvasTool.SELECT,
                                selection =
                                    it.elements
                                        .map { element ->
                                            element.id
                                        }.toSet(),
                            )
                        }
                    }

                    CanvasWorkspaceUiEvent.Escape -> {
                        gestures.cancelGesture()
                        objects.releaseSelection()
                        change { it.copy(panel = CanvasPanel.NONE, editor = null, selection = emptySet(), followPersonId = null) }
                    }

                    is CanvasWorkspaceUiEvent.SpacePressed -> {
                        change { it.copy(spacePressed = event.pressed) }
                    }

                    else -> {
                        return@with false
                    }
                }
                true
            }

        private fun presenceAndReplay(event: CanvasWorkspaceUiEvent): Boolean =
            with(owner) {
                when (event) {
                    is CanvasWorkspaceUiEvent.JumpToPerson -> {
                        view.jump(event.personId, false)
                    }

                    is CanvasWorkspaceUiEvent.FollowPerson -> {
                        if (event.personId == null) {
                            change { it.copy(followPersonId = null) }
                        } else {
                            view.jump(
                                event.personId,
                                true,
                            )
                        }
                    }

                    is CanvasWorkspaceUiEvent.ShowGameGallery -> {
                        change { it.copy(galleryRoundIndex = event.roundIndex) }
                    }

                    is CanvasWorkspaceUiEvent.ReplayPositionChanged -> {
                        gestures.cancelGesture()
                        change {
                            it.copy(
                                replayIndex =
                                    event.index?.coerceIn(
                                        0,
                                        (it.shared.replay?.frameCount ?: 1) - 1,
                                    ),
                                panel = if (event.index == null) CanvasPanel.NONE else CanvasPanel.REPLAY,
                                selection = emptySet(),
                                optimistic = emptyMap(),
                            )
                        }
                    }

                    else -> {
                        return@with false
                    }
                }
                true
            }

        private fun games(event: CanvasWorkspaceUiEvent): Boolean =
            with(owner) {
                when (event) {
                    is CanvasWorkspaceUiEvent.FocusGame -> {
                        gestures.cancelGesture()
                        change {
                            it.copy(
                                activeGameId = event.gameId,
                                replayIndex = null,
                                galleryRoundIndex = null,
                                selection = emptySet(),
                                optimistic = emptyMap(),
                                panel = CanvasPanel.NONE,
                                guess = "",
                                viewport =
                                    CanvasViewport(
                                        width = it.viewport.width,
                                        height = it.viewport.height,
                                    ),
                            )
                        }
                    }

                    is CanvasWorkspaceUiEvent.GameAction -> {
                        onEffect(CanvasWorkspaceEffect.Game(event.action))
                    }

                    is CanvasWorkspaceUiEvent.GuessChanged -> {
                        change { it.copy(guess = event.guess.take(MAX_GUESS_LENGTH)) }
                    }

                    CanvasWorkspaceUiEvent.SubmitGuess -> {
                        mutableState.value.let { state ->
                            if (state.guess.isNotBlank() && state.activeGameId != null) {
                                onEffect(CanvasWorkspaceEffect.Game(CanvasGameAction.Guess(state.activeGameId, state.guess.trim())))
                                change { it.copy(guess = "") }
                            }
                        }
                    }

                    else -> {
                        return@with false
                    }
                }
                true
            }

        private fun fileNavigation(event: CanvasWorkspaceUiEvent): Boolean =
            with(owner) {
                when (event) {
                    is CanvasWorkspaceUiEvent.Export -> {
                        snapshots.export(event)
                    }

                    CanvasWorkspaceUiEvent.SavePrivateDraft -> {
                        snapshots.savePrivateDraft()
                    }

                    CanvasWorkspaceUiEvent.OpenHistory -> {
                        onEffect(CanvasWorkspaceEffect.OpenHistory)
                    }

                    CanvasWorkspaceUiEvent.Leave -> {
                        gestures.cancelGesture()
                        onEffect(CanvasWorkspaceEffect.Leave)
                    }

                    CanvasWorkspaceUiEvent.FitContent -> {
                        view.fitContent()
                    }

                    CanvasWorkspaceUiEvent.DismissError -> {
                        change { it.copy(error = null) }
                    }

                    CanvasWorkspaceUiEvent.Undo -> {
                        if (mutableState.value.canUndo) commit(CanvasCommand.Undo)
                    }

                    CanvasWorkspaceUiEvent.Redo -> {
                        if (mutableState.value.canRedo) commit(CanvasCommand.Redo)
                    }

                    else -> {
                        return@with false
                    }
                }
                true
            }
    }

    private fun commit(command: CanvasCommand) {
        val state = mutableState.value
        if (!state.canEdit && command !is CanvasCommand.ReleaseLease) return
        val game = state.activeGameId
        if (game != null) {
            onEffect(
                CanvasWorkspaceEffect.Game(
                    CanvasGameAction.Draw(
                        game,
                        command,
                    ),
                ),
            )
        } else {
            onEffect(CanvasWorkspaceEffect.Commit(command, intents.begin(command, state)))
        }
    }

    /** Captures one completed local view without discarding pending edits when concurrent acceptance exceeds a budget. */
    private class EditorSnapshots(
        private val owner: CanvasEditorController,
    ) {
        fun rename(event: CanvasWorkspaceUiEvent.RenameHuddle) {
            with(owner) {
                val state = mutableState.value
                val title = event.title.trim()
                val canRename = state.canEdit && state.activeGameId == null && title != state.document.title
                if (canRename && CanvasDocument.isValidTitle(title)) {
                    commit(CanvasCommand.Rename(event.expectedTitle ?: state.document.title, title))
                    change { it.copy(panel = CanvasPanel.NONE) }
                }
            }
        }

        fun export(event: CanvasWorkspaceUiEvent.Export) =
            with(owner) {
                val state = mutableState.value
                prepare(state)?.let { document ->
                    onEffect(
                        CanvasWorkspaceEffect.Export(event.scope, state.selection, state.viewport.bounds, renderer, document),
                    )
                    change { it.copy(panel = CanvasPanel.NONE) }
                }
            }

        fun savePrivateDraft() =
            with(owner) {
                prepare(mutableState.value)?.let { document ->
                    onEffect(CanvasWorkspaceEffect.SavePrivateDraft(document))
                    change { it.copy(panel = CanvasPanel.NONE) }
                }
            }

        private fun prepare(state: CanvasWorkspaceUiState): CanvasDocument? =
            try {
                state.document.copy(elements = state.elements)
            } catch (error: IllegalArgumentException) {
                owner.change { it.copy(error = error.message) }
                null
            }
    }

    private val canClear: Boolean get() = mutableState.value.let { it.shared.isHost && it.canEdit && it.activeGameId == null }

    private fun selectionBounds(): CanvasBounds? = unionBounds(mutableState.value.selectedElements.map { it.bounds })

    private fun presence(point: CanvasPoint?) {
        onEffect(CanvasWorkspaceEffect.PresenceChanged(point, mutableState.value.viewport.bounds))
    }

    private inline fun change(block: (CanvasWorkspaceUiState) -> CanvasWorkspaceUiState) {
        mutableState.value = block(mutableState.value)
    }

    companion object {
        const val MIN_ZOOM = MIN_ZOOM_STEP_FACTOR
        const val MAX_ZOOM = 8.0
    }
}

private val CanvasWorkspaceUiEvent.preservesPhotoPreview: Boolean
    get() =
        when (this) {
            is CanvasWorkspaceUiEvent.PhotoAdjustmentsPreviewed, CanvasWorkspaceUiEvent.PhotoAdjustmentFinished,
            is CanvasWorkspaceUiEvent.PhotoFilterSelected, CanvasWorkspaceUiEvent.ResetPhotoAdjustments,
            is CanvasWorkspaceUiEvent.Hover, is CanvasWorkspaceUiEvent.RendererReady,
            -> true

            else -> false
        }

private fun CanvasPanel.canOpenIn(state: CanvasWorkspaceUiState): Boolean =
    when (this) {
        CanvasPanel.PHOTO -> editablePhoto(state) != null
        CanvasPanel.MESSAGES -> state.shared.messageActivityId != null
        else -> true
    }

private fun CanvasPhotoEditor.handle(event: CanvasWorkspaceUiEvent) {
    when (event) {
        is CanvasWorkspaceUiEvent.PhotoAdjustmentsPreviewed -> {
            preview(event.adjustments)
        }

        CanvasWorkspaceUiEvent.PhotoAdjustmentFinished -> {
            finish()
        }

        is CanvasWorkspaceUiEvent.PhotoFilterSelected -> {
            filter(event.filter)
        }

        CanvasWorkspaceUiEvent.ResetPhotoAdjustments -> {
            reset()
        }

        else -> {}
    }
}

private const val MAX_TOOL_STROKE_WIDTH = 32.0

private const val MIN_TEXT_FONT_SIZE = 4.0

private const val MAX_TEXT_FONT_SIZE = 512.0

private const val MIN_SELECTION_SCALE = 0.05

private const val MAX_SELECTION_SCALE = 20.0

private const val MAX_GUESS_LENGTH = 80

private const val MIN_ZOOM_STEP_FACTOR = 0.1

private const val MAX_ZOOM_STEP_FACTOR = 10.0

private const val MIN_FIT_VIEWPORT_EXTENT = 96.0
private const val FIT_VERTICAL_INSET = 200
private const val FIT_HORIZONTAL_INSET = 96
