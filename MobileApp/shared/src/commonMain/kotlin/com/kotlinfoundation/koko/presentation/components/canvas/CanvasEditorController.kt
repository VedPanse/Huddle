@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package com.kotlinfoundation.koko.presentation.components.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasShapeKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasTransform
import com.kotlinfoundation.koko.domain.model.canvas.CanvasVersion
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasEditAction
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameAction
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPngRenderer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTemplate
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTextEditor
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasViewport
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.uuid.Uuid

/** Local editor state and deterministic intents. Networking and accepted history belong to the owner. */
class CanvasEditorController(
    private val onEffect: (CanvasWorkspaceEffect) -> Unit = {},
) {
    private val mutableState = MutableStateFlow(CanvasWorkspaceUiState())
    val uiState: StateFlow<CanvasWorkspaceUiState> = mutableState.asStateFlow()
    private var renderer: CanvasPngRenderer? = null
    private var gesture: EditorGesture? = null
    private var gesturePoints = emptyList<CanvasPoint>()
    private var gestureId: String? = null
    private var selectedAtStart = emptyList<CanvasElement>()

    fun updateShared(shared: CanvasWorkspaceSharedState) {
        val state = mutableState.value
        val changedDocument = shared.document.id != state.shared.document.id || shared.document.generation != state.shared.document.generation
        val oldGame = state.activeGame
        val newGame = shared.games.firstOrNull { it.id == state.activeGameId }
        if (changedDocument || shared.readOnly != state.shared.readOnly || oldGame?.artistId != newGame?.artistId || oldGame?.document?.generation != newGame?.document?.generation) cancelGesture()
        val accepted = (state.activeGame?.let { game -> shared.games.firstOrNull { it.id == game.id }?.document } ?: shared.document).elements.associateBy { it.id }
        val remaining = if (changedDocument) {
            emptyMap()
        } else {
            mutableState.value.optimistic.filter { (id, local) ->
                if (local == null) accepted.containsKey(id) else accepted[id]?.let { it.content != local.content || it.bounds != local.bounds || it.rotationDegrees != local.rotationDegrees || it.groupId != local.groupId || it.zIndex != local.zIndex } ?: true
            }
        }
        var next = mutableState.value.copy(
            shared = shared,
            optimistic = remaining,
            selection = if (changedDocument) emptySet() else state.selection,
            replayIndex = if (changedDocument) null else state.replayIndex,
            galleryRoundIndex = if (changedDocument) null else state.galleryRoundIndex,
            editor = if (changedDocument) null else state.editor,
            activeGameId = if (changedDocument) null else state.activeGameId,
            panel = if (changedDocument) CanvasPanel.NONE else state.panel,
        )
        val following = shared.presence.firstOrNull { it.personId == next.followPersonId }?.viewport
        if (following != null) next = next.copy(viewport = next.viewport.copy(center = following.center, zoom = min(next.viewport.width / following.width, next.viewport.height / following.height).coerceIn(MIN_ZOOM, MAX_ZOOM)))
        if (next.activeGameId != null && shared.games.none { it.id == next.activeGameId }) next = next.copy(activeGameId = null, selection = emptySet(), optimistic = emptyMap())
        mutableState.value = next
    }

    fun reportError(message: String?) {
        mutableState.value = mutableState.value.copy(error = message, optimistic = if (message == null) mutableState.value.optimistic else emptyMap())
    }

    fun onUiEvent(event: CanvasWorkspaceUiEvent) {
        when (event) {
            is CanvasWorkspaceUiEvent.RendererReady -> renderer = event.renderer

            is CanvasWorkspaceUiEvent.SelectElement -> {
                cancelGesture()
                if (mutableState.value.elements.any { it.id == event.id }) change { it.copy(tool = CanvasTool.SELECT, selection = setOf(event.id), panel = CanvasPanel.NONE, followPersonId = null) }
            }

            is CanvasWorkspaceUiEvent.ToolSelected -> {
                cancelGesture()
                change { it.copy(tool = event.tool, panel = if (event.tool == CanvasTool.DRAW || event.tool == CanvasTool.ERASER || event.tool == CanvasTool.HIGHLIGHTER) CanvasPanel.DRAW else CanvasPanel.NONE, followPersonId = null) }
            }

            is CanvasWorkspaceUiEvent.PanelSelected -> {
                if (event.panel == CanvasPanel.REPLAY) {
                    cancelGesture()
                    change { it.copy(panel = CanvasPanel.REPLAY, activeGameId = null, selection = emptySet(), replayIndex = it.shared.replay?.let { replay -> replay.frameCount - 1 }) }
                } else {
                    change { it.copy(panel = if (it.panel == event.panel) CanvasPanel.NONE else event.panel) }
                }
            }

            is CanvasWorkspaceUiEvent.SizeChanged -> if (event.width > 0 && event.height > 0) {
                cancelGesture()
                change { it.copy(viewport = it.viewport.copy(width = event.width, height = event.height)) }
            }

            is CanvasWorkspaceUiEvent.Navigate -> navigate(event)

            is CanvasWorkspaceUiEvent.PointerDown -> pointerDown(event)

            is CanvasWorkspaceUiEvent.PointerMoved -> pointerMoved(event.point)

            CanvasWorkspaceUiEvent.PointerUp -> finishGesture()

            CanvasWorkspaceUiEvent.CancelGesture -> cancelGesture()

            is CanvasWorkspaceUiEvent.Hover -> presence(event.point)

            is CanvasWorkspaceUiEvent.ColorSelected -> {
                change { it.copy(colorArgb = event.argb) }
                editColor(event.argb)
            }

            is CanvasWorkspaceUiEvent.WidthSelected -> change { it.copy(strokeWidth = event.width.coerceIn(1.0, 32.0)) }

            is CanvasWorkspaceUiEvent.Add -> add(event.kind)

            is CanvasWorkspaceUiEvent.AddTemplate -> addTemplate(event)

            is CanvasWorkspaceUiEvent.EditorTextChanged -> change { it.copy(editor = it.editor?.copy(text = event.text.take(CanvasLimits.MAX_TEXT_LENGTH))) }

            CanvasWorkspaceUiEvent.SaveEditor -> saveEditor()

            CanvasWorkspaceUiEvent.DismissEditor -> {
                releaseSelection()
                change { it.copy(editor = null) }
            }

            CanvasWorkspaceUiEvent.EditSelectedText -> editText()

            is CanvasWorkspaceUiEvent.EditSelection -> editSelection(event.action)

            is CanvasWorkspaceUiEvent.FontSizeChanged -> mutateSelected { element -> element.copy(content = (element.content as? CanvasContent.Text)?.copy(fontSize = event.size.coerceIn(4.0, 512.0)) ?: element.content) }

            is CanvasWorkspaceUiEvent.TransformSelection -> transformSelection(CanvasTransform(event.translationX, event.translationY, event.scale.coerceIn(0.05, 20.0), event.rotationDegrees, selectionBounds()?.center ?: CanvasPoint(0.0, 0.0)))

            is CanvasWorkspaceUiEvent.ShapeSelected -> mutateSelected { it.copy(content = (it.content as? CanvasContent.Shape)?.copy(kind = event.kind) ?: it.content) }

            is CanvasWorkspaceUiEvent.WidgetAction -> mutableState.value.elements.firstOrNull { it.id == event.elementId }?.let { commit(CanvasCommand.WidgetAction(it.id, it.version, event.action)) }

            is CanvasWorkspaceUiEvent.DownloadAsset -> onEffect(CanvasWorkspaceEffect.DownloadAsset(event.assetId, event.name))

            CanvasWorkspaceUiEvent.RequestClear -> if (canClear()) change { it.copy(clearRequested = true, panel = CanvasPanel.NONE) }

            CanvasWorkspaceUiEvent.ConfirmClear -> {
                if (mutableState.value.clearRequested && canClear()) {
                    cancelGesture()
                    commit(CanvasCommand.Clear)
                }
                change { it.copy(clearRequested = false, selection = emptySet(), optimistic = emptyMap()) }
            }

            CanvasWorkspaceUiEvent.DismissClear -> change { it.copy(clearRequested = false) }

            CanvasWorkspaceUiEvent.Undo -> if (mutableState.value.canUndo) commit(CanvasCommand.Undo)

            CanvasWorkspaceUiEvent.Redo -> if (mutableState.value.canRedo) commit(CanvasCommand.Redo)

            CanvasWorkspaceUiEvent.SelectAll -> change { it.copy(tool = CanvasTool.SELECT, selection = it.elements.map { element -> element.id }.toSet()) }

            CanvasWorkspaceUiEvent.Escape -> {
                cancelGesture()
                releaseSelection()
                change { it.copy(panel = CanvasPanel.NONE, editor = null, selection = emptySet(), followPersonId = null) }
            }

            is CanvasWorkspaceUiEvent.SpacePressed -> change { it.copy(spacePressed = event.pressed) }

            is CanvasWorkspaceUiEvent.JumpToPerson -> jump(event.personId, false)

            is CanvasWorkspaceUiEvent.FollowPerson -> if (event.personId == null) change { it.copy(followPersonId = null) } else jump(event.personId, true)

            is CanvasWorkspaceUiEvent.ShowGameGallery -> change { it.copy(galleryRoundIndex = event.roundIndex) }

            is CanvasWorkspaceUiEvent.ReplayPositionChanged -> {
                cancelGesture()
                change { it.copy(replayIndex = event.index?.coerceIn(0, (it.shared.replay?.frameCount ?: 1) - 1), panel = if (event.index == null) CanvasPanel.NONE else CanvasPanel.REPLAY, selection = emptySet(), optimistic = emptyMap()) }
            }

            is CanvasWorkspaceUiEvent.FocusGame -> {
                cancelGesture()
                change { it.copy(activeGameId = event.gameId, replayIndex = null, galleryRoundIndex = null, selection = emptySet(), optimistic = emptyMap(), panel = CanvasPanel.NONE, guess = "", viewport = CanvasViewport(width = it.viewport.width, height = it.viewport.height)) }
            }

            is CanvasWorkspaceUiEvent.GameAction -> onEffect(CanvasWorkspaceEffect.Game(event.action))

            is CanvasWorkspaceUiEvent.GuessChanged -> change { it.copy(guess = event.guess.take(80)) }

            CanvasWorkspaceUiEvent.SubmitGuess -> mutableState.value.let { state ->
                if (state.guess.isNotBlank() && state.activeGameId != null) {
                    onEffect(CanvasWorkspaceEffect.Game(CanvasGameAction.Guess(state.activeGameId, state.guess.trim())))
                    change { it.copy(guess = "") }
                }
            }

            is CanvasWorkspaceUiEvent.Export -> {
                onEffect(CanvasWorkspaceEffect.Export(event.scope, mutableState.value.selection, mutableState.value.viewport.bounds, renderer, mutableState.value.document))
                change { it.copy(panel = CanvasPanel.NONE) }
            }

            CanvasWorkspaceUiEvent.SavePrivateDraft -> {
                val state = mutableState.value
                onEffect(CanvasWorkspaceEffect.SavePrivateDraft(state.document.copy(elements = state.elements)))
                change { it.copy(panel = CanvasPanel.NONE) }
            }

            CanvasWorkspaceUiEvent.OpenHistory -> onEffect(CanvasWorkspaceEffect.OpenHistory)

            CanvasWorkspaceUiEvent.Leave -> {
                cancelGesture()
                onEffect(CanvasWorkspaceEffect.Leave)
            }

            CanvasWorkspaceUiEvent.FitContent -> fitContent()

            CanvasWorkspaceUiEvent.DismissError -> change { it.copy(error = null) }
        }
    }

    private fun navigate(event: CanvasWorkspaceUiEvent.Navigate) {
        cancelGesture()
        val state = mutableState.value
        val old = state.viewport
        val anchor = event.anchor ?: CanvasPoint(old.width / 2, old.height / 2)
        val before = old.worldAt(anchor)
        val zoom = (old.zoom * event.zoomFactor.coerceIn(0.1, 10.0)).coerceIn(MIN_ZOOM, MAX_ZOOM)
        val centered = old.copy(zoom = zoom, center = point(old.center.x - event.panX / old.zoom, old.center.y - event.panY / old.zoom))
        val after = centered.worldAt(anchor)
        change { it.copy(viewport = centered.copy(center = point(centered.center.x + before.x - after.x - event.panX / old.zoom, centered.center.y + before.y - after.y - event.panY / old.zoom)), followPersonId = null) }
        presence(null)
    }

    private fun pointerDown(event: CanvasWorkspaceUiEvent.PointerDown) {
        cancelGesture()
        val state = mutableState.value
        change { it.copy(followPersonId = null, panel = CanvasPanel.NONE) }
        val selectionBounds = selectionBounds()
        if (state.tool == CanvasTool.SELECT && state.canEdit && selectionBounds != null && !state.spacePressed && state.selectedElements.none { locked(it.id) }) {
            val resize = CanvasPoint(selectionBounds.x + selectionBounds.width, selectionBounds.y + selectionBounds.height)
            val rotate = CanvasPoint(selectionBounds.center.x, selectionBounds.y - 26 / state.viewport.zoom)
            val rotation = hypot(event.point.x - rotate.x, event.point.y - rotate.y) <= 14 / state.viewport.zoom
            if (rotation || hypot(event.point.x - resize.x, event.point.y - resize.y) <= 14 / state.viewport.zoom) {
                selectedAtStart = state.selectedElements
                selectedAtStart.forEach { commit(CanvasCommand.AcquireLease(it.id)) }
                gesture = EditorGesture.Resize(event.point, selectionBounds, rotation)
                return
            }
        }
        val hit = hitTest(state.elements, event.point, 8.0 / state.viewport.zoom)
        when {
            state.spacePressed || state.tool == CanvasTool.HAND -> gesture = EditorGesture.Pan(event.point)

            state.tool == CanvasTool.SELECT -> {
                if (hit == null) {
                    change { it.copy(selection = if (event.extendSelection) it.selection else emptySet()) }
                    gesture = EditorGesture.Box(event.point, mutableState.value.selection)
                } else {
                    val group = if (hit.groupId == null) setOf(hit.id) else state.elements.filter { it.groupId == hit.groupId }.map { it.id }.toSet()
                    val ids = if (event.extendSelection) {
                        state.selection + group
                    } else if (hit.id in state.selection) {
                        state.selection
                    } else {
                        group
                    }
                    change { it.copy(selection = ids) }
                    selectedAtStart = state.elements.filter { it.id in ids }
                    if (state.canEdit && selectedAtStart.none { locked(it.id) }) {
                        selectedAtStart.forEach { commit(CanvasCommand.AcquireLease(it.id)) }
                        gesture = EditorGesture.Move(event.point)
                    }
                }
            }

            !state.canEdit -> Unit

            state.tool == CanvasTool.ERASER -> {
                gesture = EditorGesture.Erase
                erase(event.point)
            }

            else -> {
                if (state.elements.size >= CanvasLimits.MAX_ELEMENTS) return
                gesture = EditorGesture.Ink
                gesturePoints = listOf(event.point)
                gestureId = newId()
                updateInk()
            }
        }
        presence(event.point)
    }

    private fun pointerMoved(point: CanvasPoint) {
        val state = mutableState.value
        when (val active = gesture) {
            is EditorGesture.Pan -> {
                val dx = point.x - active.last.x
                val dy = point.y - active.last.y
                change { it.copy(viewport = it.viewport.copy(center = point(it.viewport.center.x - dx, it.viewport.center.y - dy))) }
            }

            is EditorGesture.Box -> change { it.copy(selectionBox = boundsOf(listOf(active.start, point)), selection = active.previous + it.elements.filter { element -> boundsOf(listOf(active.start, point)).contains(element.bounds.center) }.map { element -> element.id }) }

            is EditorGesture.Move -> {
                val dx = point.x - active.start.x
                val dy = point.y - active.start.y
                change { it.copy(optimistic = it.optimistic + selectedAtStart.associate { element -> element.id to element.copy(bounds = safeBounds(element.bounds.x + dx, element.bounds.y + dy, element.bounds.width, element.bounds.height)) }) }
            }

            is EditorGesture.Resize -> {
                val pivot = active.bounds.center
                val originalDistance = hypot(active.start.x - pivot.x, active.start.y - pivot.y).coerceAtLeast(1.0)
                val scale = if (active.rotation) 1.0 else (hypot(point.x - pivot.x, point.y - pivot.y) / originalDistance).coerceIn(0.05, 20.0)
                val rotation = if (!active.rotation) 0.0 else (atan2(point.y - pivot.y, point.x - pivot.x) - atan2(active.start.y - pivot.y, active.start.x - pivot.x)) * 180 / kotlin.math.PI
                val transform = CanvasTransform(scale = scale, rotationDegrees = rotation, pivot = pivot)
                val changes = runCatching { selectedAtStart.associate { element -> element.id to transformed(element, transform) } }.getOrNull()
                if (changes != null) change { it.copy(optimistic = it.optimistic + changes) }
            }

            EditorGesture.Ink -> if (gesturePoints.lastOrNull()?.let { hypot(it.x - point.x, it.y - point.y) >= 0.6 / state.viewport.zoom } != false) {
                gesturePoints = if (gesturePoints.size < CanvasLimits.MAX_POINTS_PER_INK) gesturePoints + point else gesturePoints.filterIndexed { index, _ -> index % 2 == 0 } + point
                updateInk()
            }

            EditorGesture.Erase -> erase(point)

            null -> Unit
        }
        presence(point)
    }

    private fun finishGesture() {
        val state = mutableState.value
        when (val active = gesture) {
            EditorGesture.Ink -> state.draft?.let {
                commit(CanvasCommand.Add(it))
                change { current -> current.copy(optimistic = current.optimistic + (it.id to it.copy(version = 1))) }
            }

            is EditorGesture.Move -> {
                val first = selectedAtStart.firstOrNull()
                val moved = first?.let { state.optimistic[it.id] }
                if (first != null && moved != null && first.bounds != moved.bounds) commit(CanvasCommand.Transform(selectedAtStart.map { CanvasVersion(it.id, it.version) }, CanvasTransform(translationX = moved.bounds.x - first.bounds.x, translationY = moved.bounds.y - first.bounds.y)))
                change { current -> current.copy(optimistic = current.optimistic.mapValues { (id, element) -> if (id in selectedAtStart.map { it.id } && element != null) element.copy(version = element.version + 1) else element }) }
                selectedAtStart.forEach { commit(CanvasCommand.ReleaseLease(it.id)) }
            }

            is EditorGesture.Resize -> {
                val before = selectedAtStart.firstOrNull()
                val after = before?.let { state.optimistic[it.id] }
                if (before != null && after != null && before != after) {
                    commit(CanvasCommand.Transform(selectedAtStart.map { CanvasVersion(it.id, it.version) }, CanvasTransform(scale = after.bounds.width / before.bounds.width, rotationDegrees = after.rotationDegrees - before.rotationDegrees, pivot = active.bounds.center)))
                }
                change { current -> current.copy(optimistic = current.optimistic.mapValues { (id, element) -> if (id in selectedAtStart.map { it.id } && element != null) element.copy(version = element.version + 1) else element }) }
                selectedAtStart.forEach { commit(CanvasCommand.ReleaseLease(it.id)) }
            }

            is EditorGesture.Pan, is EditorGesture.Box, EditorGesture.Erase, null -> Unit
        }
        clearGesture()
    }

    private fun cancelGesture() {
        if (gesture is EditorGesture.Move || gesture is EditorGesture.Resize) {
            val ids = selectedAtStart.map { it.id }.toSet()
            change { it.copy(optimistic = it.optimistic.filterKeys { id -> id !in ids }) }
            selectedAtStart.forEach { commit(CanvasCommand.ReleaseLease(it.id)) }
        }
        clearGesture()
    }

    private fun clearGesture() {
        if (gesture == EditorGesture.Ink) onEffect(CanvasWorkspaceEffect.InkPreview(null, mutableState.value.activeGameId))
        gesture = null
        gesturePoints = emptyList()
        gestureId = null
        selectedAtStart = emptyList()
        change { it.copy(draft = null, selectionBox = null) }
    }

    private fun updateInk() {
        val state = mutableState.value
        val bounds = boundsOf(gesturePoints)
        val color = if (state.tool == CanvasTool.HIGHLIGHTER) (state.colorArgb and 0x00FFFFFF) or 0x55000000 else state.colorArgb
        val element = CanvasElement(gestureId ?: return, state.shared.userId, bounds, CanvasContent.Ink(gesturePoints.map { bounds.local(it) }, color, if (state.tool == CanvasTool.HIGHLIGHTER) state.strokeWidth * 5 else state.strokeWidth), zIndex = nextZ())
        change { it.copy(draft = element) }
        onEffect(CanvasWorkspaceEffect.InkPreview(element, state.activeGameId))
    }

    private fun erase(point: CanvasPoint) {
        val state = mutableState.value
        val hit = hitTest(state.elements, point, 12.0 / state.viewport.zoom) ?: return
        if (!locked(hit.id)) {
            commit(CanvasCommand.Delete(hit.id, hit.version))
            change { it.copy(optimistic = it.optimistic + (hit.id to null), selection = it.selection - hit.id) }
        }
    }

    private fun addTemplate(event: CanvasWorkspaceUiEvent.AddTemplate) {
        val state = mutableState.value
        if (!state.canEdit || state.elements.size > CanvasLimits.MAX_ELEMENTS - 6) return
        val center = state.viewport.center
        val group = newId()
        val left = center.x - 500
        val top = center.y - 320
        val specifications = mutableListOf<Pair<CanvasBounds, CanvasContent>>(CanvasBounds(left, top, 1000.0, 640.0) to CanvasContent.Frame(event.title.take(160)))
        when (event.template) {
            CanvasTemplate.DRAWING -> specifications += CanvasBounds(left + 32, top + 28, 700.0, 60.0) to CanvasContent.Text(event.caption, 0xFF82958B, 18.0)

            CanvasTemplate.IDEAS -> repeat(3) { index -> specifications += CanvasBounds(left + 40 + index * 312, top + 140, 280.0, 280.0) to CanvasContent.Note(event.caption, listOf(0xFFF7D28C, 0xFFA9F4C5, 0xFF93ACFF)[index]) }

            CanvasTemplate.PHOTO_ANNOTATION -> {
                specifications += CanvasBounds(left + 730, top + 120, 230.0, 320.0) to CanvasContent.Note(event.caption)
                onEffect(CanvasWorkspaceEffect.ImportPhoto(CanvasPoint(center.x - 160, center.y)))
            }
        }
        val elements = specifications.mapIndexed { index, (bounds, content) -> CanvasElement(newId(), state.shared.userId, bounds, content, zIndex = nextZ() + index, groupId = if (content is CanvasContent.Frame) null else group) }
        elements.forEach { commit(CanvasCommand.Add(it)) }
        change { it.copy(optimistic = it.optimistic + elements.associate { element -> element.id to element.copy(version = 1) }, panel = CanvasPanel.NONE, selection = emptySet(), tool = CanvasTool.DRAW) }
        fitContent()
    }

    private fun add(kind: CanvasAddKind) {
        if (!mutableState.value.canEdit || mutableState.value.activeGameId != null) return
        change { it.copy(panel = CanvasPanel.NONE) }
        when (kind) {
            CanvasAddKind.PHOTO -> onEffect(CanvasWorkspaceEffect.ImportPhoto(mutableState.value.viewport.center))

            CanvasAddKind.FILE -> onEffect(CanvasWorkspaceEffect.ImportFile(mutableState.value.viewport.center))

            CanvasAddKind.TEXT, CanvasAddKind.NOTE, CanvasAddKind.FRAME, CanvasAddKind.VOTE, CanvasAddKind.STICKER -> change { it.copy(editor = CanvasTextEditor(kind)) }

            CanvasAddKind.DRAW_GUESS -> if (mutableState.value.shared.canStartGame) onEffect(CanvasWorkspaceEffect.Game(CanvasGameAction.Create(mutableState.value.viewport.center)))

            CanvasAddKind.TIMER -> addElement(CanvasContent.Widget(CanvasWidget.Timer()), 240.0, 160.0)

            CanvasAddKind.DICE -> addElement(CanvasContent.Widget(CanvasWidget.Dice()), 160.0, 160.0)

            else -> addElement(
                CanvasContent.Shape(
                    when (kind) {
                        CanvasAddKind.ELLIPSE -> CanvasShapeKind.ELLIPSE
                        CanvasAddKind.LINE -> CanvasShapeKind.LINE
                        CanvasAddKind.ARROW -> CanvasShapeKind.ARROW
                        else -> CanvasShapeKind.RECTANGLE
                    },
                    strokeArgb = mutableState.value.colorArgb,
                ),
                260.0,
                180.0,
            )
        }
    }

    private fun saveEditor() {
        val state = mutableState.value
        val editor = state.editor ?: return
        val existing = state.elements.firstOrNull { it.id == editor.elementId }
        val text = editor.text.trim()
        if (text.isEmpty()) return
        val content = when (editor.kind) {
            CanvasAddKind.NOTE -> CanvasContent.Note(text, (existing?.content as? CanvasContent.Note)?.colorArgb ?: 0xFFF7D28C)

            CanvasAddKind.FRAME -> CanvasContent.Frame(text.take(160))

            CanvasAddKind.VOTE -> {
                val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }
                if (lines.size < 3) return
                CanvasContent.Widget(CanvasWidget.Vote(lines.first().take(240), lines.drop(1).take(8).map { it.take(120) }))
            }

            CanvasAddKind.STICKER -> CanvasContent.Widget(CanvasWidget.Sticker(text.take(32)))

            else -> CanvasContent.Text(text, (existing?.content as? CanvasContent.Text)?.colorArgb ?: state.colorArgb, (existing?.content as? CanvasContent.Text)?.fontSize ?: 28.0)
        }
        if (existing != null) {
            update(existing.copy(content = content))
        } else {
            when (editor.kind) {
                CanvasAddKind.FRAME -> addElement(content, 720.0, 480.0)
                CanvasAddKind.STICKER -> addElement(content, 120.0, 120.0)
                CanvasAddKind.VOTE -> addElement(content, 320.0, 280.0)
                CanvasAddKind.NOTE -> addElement(content, 240.0, 220.0)
                else -> addElement(content, 360.0, 120.0)
            }
        }
        releaseSelection()
        change { it.copy(editor = null) }
    }

    private fun editText() {
        val element = mutableState.value.selectedElements.singleOrNull() ?: return
        if (locked(element.id) || !mutableState.value.canEdit) return
        val editor = when (val content = element.content) {
            is CanvasContent.Text -> CanvasTextEditor(CanvasAddKind.TEXT, content.text, element.id)
            is CanvasContent.Note -> CanvasTextEditor(CanvasAddKind.NOTE, content.text, element.id)
            is CanvasContent.Frame -> CanvasTextEditor(CanvasAddKind.FRAME, content.title, element.id)
            else -> null
        }
        if (editor != null) {
            commit(CanvasCommand.AcquireLease(element.id))
            change { it.copy(editor = editor) }
        }
    }

    private fun editSelection(action: CanvasEditAction) {
        val state = mutableState.value
        if (!state.canEdit || state.selectedElements.any { locked(it.id) }) return
        when (action) {
            CanvasEditAction.DELETE -> state.selectedElements.forEach {
                commit(CanvasCommand.Delete(it.id, it.version))
                change { current -> current.copy(optimistic = current.optimistic + (it.id to null), selection = current.selection - it.id) }
            }

            CanvasEditAction.DUPLICATE -> {
                val group = if (state.selectedElements.size > 1) newId() else null
                val copies = state.selectedElements.mapIndexed { index, element -> element.copy(id = newId(), authorId = state.shared.userId, bounds = element.bounds.copy(x = element.bounds.x + 24, y = element.bounds.y + 24), version = 0, groupId = group, zIndex = nextZ() + index) }
                copies.forEach { commit(CanvasCommand.Add(it)) }
                change { it.copy(optimistic = it.optimistic + copies.associate { element -> element.id to element.copy(version = 1) }, selection = copies.map { element -> element.id }.toSet()) }
            }

            CanvasEditAction.GROUP -> {
                val id = newId()
                mutateSelected { it.copy(groupId = id) }
            }

            CanvasEditAction.UNGROUP -> mutateSelected { it.copy(groupId = null) }

            CanvasEditAction.FRONT -> {
                var z = nextZ()
                mutateSelected { it.copy(zIndex = z++) }
            }

            CanvasEditAction.BACK -> {
                var z = (state.elements.minOfOrNull { it.zIndex } ?: 0) - state.selection.size
                mutateSelected { it.copy(zIndex = z++) }
            }

            CanvasEditAction.ROTATE_LEFT -> transformSelection(CanvasTransform(rotationDegrees = -15.0, pivot = selectionBounds()?.center ?: return))

            CanvasEditAction.ROTATE_RIGHT -> transformSelection(CanvasTransform(rotationDegrees = 15.0, pivot = selectionBounds()?.center ?: return))

            CanvasEditAction.GROW -> transformSelection(CanvasTransform(scale = 1.1, pivot = selectionBounds()?.center ?: return))

            CanvasEditAction.SHRINK -> transformSelection(CanvasTransform(scale = 1 / 1.1, pivot = selectionBounds()?.center ?: return))

            CanvasEditAction.CROP_SQUARE -> mutateSelected { element ->
                val photo = element.content as? CanvasContent.Photo
                if (photo == null) element else element.copy(content = photo.copy(crop = com.kotlinfoundation.koko.domain.model.canvas.CanvasCrop(0.15, 0.15, 0.85, 0.85)))
            }

            CanvasEditAction.CROP_RESET -> mutateSelected { element ->
                val photo = element.content as? CanvasContent.Photo
                if (photo == null) element else element.copy(content = photo.copy(crop = com.kotlinfoundation.koko.domain.model.canvas.CanvasCrop()))
            }
        }
    }

    private fun transformSelection(transform: CanvasTransform) {
        val state = mutableState.value
        if (!state.canEdit || state.selectedElements.isEmpty() || state.selectedElements.any { locked(it.id) }) return
        val changed = runCatching { state.selectedElements.associate { it.id to transformed(it, transform) } }.getOrNull() ?: return
        commit(CanvasCommand.Transform(state.selectedElements.map { CanvasVersion(it.id, it.version) }, transform))
        change { it.copy(optimistic = it.optimistic + changed.mapValues { (_, element) -> element.copy(version = element.version + 1) }) }
    }

    private fun editColor(argb: Long) = mutateSelected { element ->
        element.copy(
            content = when (val content = element.content) {
                is CanvasContent.Ink -> content.copy(colorArgb = argb)
                is CanvasContent.Text -> content.copy(colorArgb = argb)
                is CanvasContent.Note -> content.copy(colorArgb = argb)
                is CanvasContent.Shape -> content.copy(strokeArgb = argb)
                else -> content
            },
        )
    }

    private fun mutateSelected(transform: (CanvasElement) -> CanvasElement) {
        val state = mutableState.value
        if (state.canEdit) {
            state.selectedElements.filterNot { locked(it.id) }.forEach { element ->
                val next = transform(element)
                if (next != element) update(next)
            }
        }
    }

    private fun update(element: CanvasElement) {
        commit(CanvasCommand.Update(element.id, element.version, element))
        change { it.copy(optimistic = it.optimistic + (element.id to element.copy(version = element.version + 1))) }
    }

    private fun addElement(content: CanvasContent, width: Double, height: Double) {
        val state = mutableState.value
        if (state.elements.size >= CanvasLimits.MAX_ELEMENTS) return
        val element = CanvasElement(newId(), state.shared.userId, safeBounds(state.viewport.center.x - width / 2, state.viewport.center.y - height / 2, width, height), content, zIndex = nextZ())
        commit(CanvasCommand.Add(element))
        change { it.copy(tool = CanvasTool.SELECT, selection = setOf(element.id), optimistic = it.optimistic + (element.id to element.copy(version = 1))) }
    }

    private fun commit(command: CanvasCommand) {
        val state = mutableState.value
        if (!state.canEdit && command !is CanvasCommand.ReleaseLease) return
        val game = state.activeGameId
        if (game != null) onEffect(CanvasWorkspaceEffect.Game(CanvasGameAction.Draw(game, command))) else onEffect(CanvasWorkspaceEffect.Commit(command))
    }

    private fun jump(personId: String, follow: Boolean) {
        val presence = mutableState.value.shared.presence.firstOrNull { it.personId == personId } ?: return
        val center = presence.viewport?.center ?: presence.cursor ?: return
        cancelGesture()
        change { it.copy(viewport = it.viewport.copy(center = center), followPersonId = if (follow) personId else null, panel = if (follow) CanvasPanel.NONE else it.panel) }
    }

    private fun fitContent() {
        val state = mutableState.value
        val elements = if (state.selection.isEmpty()) state.elements else state.selectedElements
        val bounds = unionBounds(elements.map { it.bounds }) ?: CanvasBounds(0.0, 0.0, 1024.0, 768.0)
        change { it.copy(viewport = it.viewport.copy(center = bounds.center, zoom = min((it.viewport.width - 96).coerceAtLeast(96.0) / bounds.width, (it.viewport.height - 200).coerceAtLeast(96.0) / bounds.height).coerceIn(MIN_ZOOM, MAX_ZOOM)), followPersonId = null) }
        presence(null)
    }

    private fun canClear(): Boolean = mutableState.value.let { it.shared.isHost && it.canEdit && it.activeGameId == null }
    private fun releaseSelection() {
        mutableState.value.selection.forEach { commit(CanvasCommand.ReleaseLease(it)) }
    }
    private fun locked(id: String): Boolean = mutableState.value.shared.leases[id]?.let { it != mutableState.value.shared.userId } ?: false
    private fun selectionBounds(): CanvasBounds? = unionBounds(mutableState.value.selectedElements.map { it.bounds })
    private fun nextZ(): Int = (mutableState.value.elements.maxOfOrNull { it.zIndex } ?: -1) + 1
    private fun presence(point: CanvasPoint?) {
        onEffect(CanvasWorkspaceEffect.PresenceChanged(point, mutableState.value.viewport.bounds))
    }
    private inline fun change(block: (CanvasWorkspaceUiState) -> CanvasWorkspaceUiState) {
        mutableState.value = block(mutableState.value)
    }

    private sealed interface EditorGesture {
        data object Ink : EditorGesture
        data object Erase : EditorGesture
        data class Pan(val last: CanvasPoint) : EditorGesture
        data class Move(val start: CanvasPoint) : EditorGesture
        data class Resize(val start: CanvasPoint, val bounds: CanvasBounds, val rotation: Boolean) : EditorGesture
        data class Box(val start: CanvasPoint, val previous: Set<String>) : EditorGesture
    }

    companion object {
        const val MIN_ZOOM = 0.1
        const val MAX_ZOOM = 8.0
    }
}

internal fun hitTest(elements: List<CanvasElement>, point: CanvasPoint, tolerance: Double): CanvasElement? = elements.sortedByDescending { it.zIndex }.firstOrNull { element ->
    val radians = -element.rotationDegrees * kotlin.math.PI / 180
    val dx = point.x - element.bounds.center.x
    val dy = point.y - element.bounds.center.y
    val local = point(element.bounds.center.x + dx * cos(radians) - dy * sin(radians), element.bounds.center.y + dx * sin(radians) + dy * cos(radians))
    when (val content = element.content) {
        is CanvasContent.Ink -> {
            val points = content.points.map { element.bounds.world(it) }
            val radius = content.width / 2 + tolerance
            if (points.size == 1) hypot(local.x - points[0].x, local.y - points[0].y) <= radius else points.zipWithNext().any { (a, b) -> segmentDistance(local, a, b) <= radius }
        }

        is CanvasContent.Frame -> element.bounds.contains(local) && minOf(abs(local.x - element.bounds.x), abs(local.x - element.bounds.x - element.bounds.width), abs(local.y - element.bounds.y), abs(local.y - element.bounds.y - element.bounds.height)) <= tolerance * 2

        else -> element.bounds.contains(local)
    }
}

private fun segmentDistance(p: CanvasPoint, a: CanvasPoint, b: CanvasPoint): Double {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val length = dx * dx + dy * dy
    val t = if (length == 0.0) 0.0 else (((p.x - a.x) * dx + (p.y - a.y) * dy) / length).coerceIn(0.0, 1.0)
    return hypot(p.x - a.x - t * dx, p.y - a.y - t * dy)
}

internal fun unionBounds(bounds: List<CanvasBounds>): CanvasBounds? = if (bounds.isEmpty()) null else safeBounds(bounds.minOf { it.x }, bounds.minOf { it.y }, bounds.maxOf { it.x + it.width } - bounds.minOf { it.x }, bounds.maxOf { it.y + it.height } - bounds.minOf { it.y })
private fun transformed(element: CanvasElement, transform: CanvasTransform): CanvasElement = element.copy(
    bounds = transform.apply(element.bounds),
    rotationDegrees = (element.rotationDegrees + transform.rotationDegrees) % 360,
    content = (element.content as? CanvasContent.Ink)?.let { it.copy(width = it.width * transform.scale) } ?: element.content,
)
private fun boundsOf(points: List<CanvasPoint>): CanvasBounds = safeBounds(points.minOf { it.x }, points.minOf { it.y }, max(0.01, points.maxOf { it.x } - points.minOf { it.x }), max(0.01, points.maxOf { it.y } - points.minOf { it.y }))
private fun safeBounds(x: Double, y: Double, width: Double, height: Double): CanvasBounds {
    val w = width.coerceIn(0.01, CanvasLimits.WORLD_LIMIT)
    val h = height.coerceIn(0.01, CanvasLimits.WORLD_LIMIT)
    return CanvasBounds(x.coerceIn(-CanvasLimits.WORLD_LIMIT, CanvasLimits.WORLD_LIMIT - w), y.coerceIn(-CanvasLimits.WORLD_LIMIT, CanvasLimits.WORLD_LIMIT - h), w, h)
}
private fun point(x: Double, y: Double): CanvasPoint = CanvasPoint(x.coerceIn(-900_000.0, 900_000.0), y.coerceIn(-900_000.0, 900_000.0))
private fun newId(): String = Uuid.random().toString()
