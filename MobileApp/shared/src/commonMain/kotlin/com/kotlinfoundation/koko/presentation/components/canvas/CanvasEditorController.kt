package com.kotlinfoundation.koko.presentation.components.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasTransform
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameAction
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPngRenderer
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
    private val gestures =
        CanvasGestureController(
            currentState = { mutableState.value },
            updateState = { mutableState.value = it },
            commit = ::commit,
            onEffect = onEffect,
        )

    private val objects =
        CanvasObjectEditor(
            currentState = { mutableState.value },
            updateState = { mutableState.value = it },
            commit = ::commit,
            onEffect = onEffect,
            fitContent = ::fitContent,
        )

    fun updateShared(shared: CanvasWorkspaceSharedState) {
        val state = mutableState.value
        if (sharedStateInvalidatesGesture(state, shared)) gestures.cancelGesture()
        mutableState.value = reconcileCanvasShared(state, mutableState.value, shared)
    }

    fun reportError(message: String?) {
        mutableState.value =
            mutableState.value.copy(
                error = message,
                optimistic = if (message == null) mutableState.value.optimistic else emptyMap(),
            )
    }

    /** File effects belong to the runtime; only their bounded presentation state enters this controller. */
    fun reportFileAction(action: CanvasFileActionUiState?) {
        change { it.copy(fileAction = action) }
    }

    fun onUiEvent(event: CanvasWorkspaceUiEvent) {
        when (event) {
            // Consumed by HuddleCanvasRuntime before ordinary editor input is delegated here.
            is CanvasWorkspaceUiEvent.CancelFileAction,
            is CanvasWorkspaceUiEvent.RetryFileAction,
            is CanvasWorkspaceUiEvent.DismissFileAction,
            -> {}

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

            is CanvasWorkspaceUiEvent.SidebarVisibilityChanged -> {
                change { it.copy(sidebarVisible = event.visible) }
            }

            is CanvasWorkspaceUiEvent.ToolSelected -> {
                gestures.cancelGesture()
                if (event.tool != CanvasTool.SELECT) objects.releaseSelection()
                change {
                    it.copy(
                        tool = event.tool,
                        selection = if (event.tool == CanvasTool.SELECT) it.selection else emptySet(),
                        panel = CanvasPanel.NONE,
                        followPersonId = null,
                    )
                }
            }

            is CanvasWorkspaceUiEvent.PanelSelected -> {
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
                    change { it.copy(panel = if (it.panel == event.panel) CanvasPanel.NONE else event.panel) }
                }
            }

            is CanvasWorkspaceUiEvent.SizeChanged -> {
                if (event.width > 0 && event.height > 0) {
                    gestures.cancelGesture()
                    change { it.copy(viewport = it.viewport.copy(width = event.width, height = event.height)) }
                }
            }

            is CanvasWorkspaceUiEvent.Navigate -> {
                navigate(event)
            }

            is CanvasWorkspaceUiEvent.PointerDown -> {
                gestures.pointerDown(event)
            }

            is CanvasWorkspaceUiEvent.PointerMoved -> {
                gestures.pointerMoved(event.point)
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

            is CanvasWorkspaceUiEvent.ColorSelected -> {
                change { it.copy(colorArgb = event.argb) }
                objects.editColor(event.argb)
            }

            is CanvasWorkspaceUiEvent.WidthSelected -> {
                change { it.copy(strokeWidth = event.width.coerceIn(1.0, 32.0)) }
            }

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
                                        4.0,
                                        512.0,
                                    ),
                            ) ?: element.content,
                    )
                }
            }

            is CanvasWorkspaceUiEvent.TransformSelection -> {
                objects.transformSelection(
                    CanvasTransform(
                        event.translationX,
                        event.translationY,
                        event.scale.coerceIn(
                            0.05,
                            20.0,
                        ),
                        event.rotationDegrees,
                        selectionBounds()?.center ?: CanvasPoint(
                            0.0,
                            0.0,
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
                            it.version,
                            event.action,
                        ),
                    )
                }
            }

            is CanvasWorkspaceUiEvent.DownloadAsset -> {
                onEffect(CanvasWorkspaceEffect.DownloadAsset(event.assetId, event.name))
            }

            CanvasWorkspaceUiEvent.RequestClear -> {
                if (canClear()) change { it.copy(clearRequested = true, panel = CanvasPanel.NONE) }
            }

            CanvasWorkspaceUiEvent.ConfirmClear -> {
                if (mutableState.value.clearRequested && canClear()) {
                    gestures.cancelGesture()
                    commit(CanvasCommand.Clear)
                }
                change { it.copy(clearRequested = false, selection = emptySet(), optimistic = emptyMap()) }
            }

            CanvasWorkspaceUiEvent.DismissClear -> {
                change { it.copy(clearRequested = false) }
            }

            CanvasWorkspaceUiEvent.Undo -> {
                if (mutableState.value.canUndo) commit(CanvasCommand.Undo)
            }

            CanvasWorkspaceUiEvent.Redo -> {
                if (mutableState.value.canRedo) commit(CanvasCommand.Redo)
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

            is CanvasWorkspaceUiEvent.JumpToPerson -> {
                jump(event.personId, false)
            }

            is CanvasWorkspaceUiEvent.FollowPerson -> {
                if (event.personId == null) {
                    change { it.copy(followPersonId = null) }
                } else {
                    jump(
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
                change { it.copy(guess = event.guess.take(80)) }
            }

            CanvasWorkspaceUiEvent.SubmitGuess -> {
                mutableState.value.let { state ->
                    if (state.guess.isNotBlank() && state.activeGameId != null) {
                        onEffect(CanvasWorkspaceEffect.Game(CanvasGameAction.Guess(state.activeGameId, state.guess.trim())))
                        change { it.copy(guess = "") }
                    }
                }
            }

            is CanvasWorkspaceUiEvent.Export -> {
                onEffect(
                    CanvasWorkspaceEffect.Export(
                        event.scope,
                        mutableState.value.selection,
                        mutableState.value.viewport.bounds,
                        renderer,
                        mutableState.value.document,
                    ),
                )
                change { it.copy(panel = CanvasPanel.NONE) }
            }

            CanvasWorkspaceUiEvent.SavePrivateDraft -> {
                val state = mutableState.value
                onEffect(CanvasWorkspaceEffect.SavePrivateDraft(state.document.copy(elements = state.elements)))
                change { it.copy(panel = CanvasPanel.NONE) }
            }

            CanvasWorkspaceUiEvent.OpenHistory -> {
                onEffect(CanvasWorkspaceEffect.OpenHistory)
            }

            CanvasWorkspaceUiEvent.Leave -> {
                gestures.cancelGesture()
                onEffect(CanvasWorkspaceEffect.Leave)
            }

            CanvasWorkspaceUiEvent.FitContent -> {
                fitContent()
            }

            CanvasWorkspaceUiEvent.DismissError -> {
                change { it.copy(error = null) }
            }
        }
    }

    private fun navigate(event: CanvasWorkspaceUiEvent.Navigate) {
        gestures.cancelGesture()
        val state = mutableState.value
        val old = state.viewport
        val anchor = event.anchor ?: CanvasPoint(old.width / 2, old.height / 2)
        val before = old.worldAt(anchor)
        val zoom = (old.zoom * event.zoomFactor.coerceIn(0.1, 10.0)).coerceIn(MIN_ZOOM, MAX_ZOOM)
        val centered = old.copy(zoom = zoom, center = point(old.center.x - event.panX / old.zoom, old.center.y - event.panY / old.zoom))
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
            onEffect(CanvasWorkspaceEffect.Commit(command))
        }
    }

    private fun jump(
        personId: String,
        follow: Boolean,
    ) {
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

    private fun fitContent() {
        val state = mutableState.value
        val elements = if (state.selection.isEmpty()) state.elements else state.selectedElements
        val bounds = unionBounds(elements.map { it.bounds }) ?: CanvasBounds(0.0, 0.0, 1024.0, 768.0)
        change {
            it.copy(
                viewport =
                    it.viewport.copy(
                        center = bounds.center,
                        zoom =
                            min(
                                (it.viewport.width - 96).coerceAtLeast(96.0) / bounds.width,
                                (it.viewport.height - 200).coerceAtLeast(96.0) / bounds.height,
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

    private fun canClear(): Boolean = mutableState.value.let { it.shared.isHost && it.canEdit && it.activeGameId == null }

    private fun selectionBounds(): CanvasBounds? = unionBounds(mutableState.value.selectedElements.map { it.bounds })

    private fun presence(point: CanvasPoint?) {
        onEffect(CanvasWorkspaceEffect.PresenceChanged(point, mutableState.value.viewport.bounds))
    }

    private inline fun change(block: (CanvasWorkspaceUiState) -> CanvasWorkspaceUiState) {
        mutableState.value = block(mutableState.value)
    }

    companion object {
        const val MIN_ZOOM = 0.1
        const val MAX_ZOOM = 8.0
    }
}
