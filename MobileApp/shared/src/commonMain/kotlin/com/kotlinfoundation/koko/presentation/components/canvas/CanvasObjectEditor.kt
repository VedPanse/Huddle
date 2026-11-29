@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package com.kotlinfoundation.koko.presentation.components.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCrop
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
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTemplate
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTextEditor
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlin.uuid.Uuid

/**
 * Converts object insertion and editing into versioned commands and matching optimistic content. The owner
 * retains admission, accepted history and effect routing; remote reservations remain authoritative.
 */
internal class CanvasObjectEditor(
    private val currentState: () -> CanvasWorkspaceUiState,
    private val updateState: (CanvasWorkspaceUiState) -> Unit,
    private val commit: (CanvasCommand) -> Unit,
    private val onEffect: (CanvasWorkspaceEffect) -> Unit,
    private val fitContent: () -> Unit,
) {
    fun addTemplate(event: CanvasWorkspaceUiEvent.AddTemplate) {
        val state = currentState()
        if (!state.canEdit || state.elements.size > CanvasLimits.MAX_ELEMENTS - 6) return
        val center = state.viewport.center
        val group = Uuid.random().toString()
        val specifications = canvasTemplateContent(event, center)
        if (event.template == CanvasTemplate.PHOTO_ANNOTATION) {
            onEffect(CanvasWorkspaceEffect.ImportPhoto(CanvasPoint(center.x - 160, center.y)))
        }
        val elements =
            specifications.mapIndexed {
                index,
                (
                    bounds,
                    content,
                ),
                ->
                CanvasElement(
                    Uuid.random().toString(),
                    state.shared.userId,
                    bounds,
                    content,
                    zIndex = nextZ() + index,
                    groupId = if (content is CanvasContent.Frame) null else group,
                )
            }
        elements.forEach { commit(CanvasCommand.Add(it)) }
        change {
            it.copy(
                optimistic =
                    it.optimistic +
                        elements.associate { element ->
                            element.id to element.copy(version = 1)
                        },
                panel = CanvasPanel.NONE,
                selection = emptySet(),
                tool = CanvasTool.DRAW,
            )
        }
        fitContent()
    }

    fun add(kind: CanvasAddKind) {
        if (!currentState().canEdit || currentState().activeGameId != null) return
        change { it.copy(panel = CanvasPanel.NONE) }
        when (kind) {
            CanvasAddKind.PHOTO -> {
                onEffect(CanvasWorkspaceEffect.ImportPhoto(currentState().viewport.center))
            }

            CanvasAddKind.FILE -> {
                onEffect(CanvasWorkspaceEffect.ImportFile(currentState().viewport.center))
            }

            CanvasAddKind.TEXT,
            CanvasAddKind.NOTE,
            CanvasAddKind.FRAME,
            CanvasAddKind.VOTE,
            CanvasAddKind.STICKER,
            -> {
                change { it.copy(editor = CanvasTextEditor(kind)) }
            }

            CanvasAddKind.DRAW_GUESS -> {
                if (currentState().shared.canStartGame) {
                    onEffect(CanvasWorkspaceEffect.Game(CanvasGameAction.Create(currentState().viewport.center)))
                }
            }

            CanvasAddKind.TIMER -> {
                addElement(CanvasContent.Widget(CanvasWidget.Timer()), 240.0, 160.0)
            }

            CanvasAddKind.DICE -> {
                addElement(CanvasContent.Widget(CanvasWidget.Dice()), 160.0, 160.0)
            }

            else -> {
                addElement(
                    CanvasContent.Shape(
                        when (kind) {
                            CanvasAddKind.ELLIPSE -> CanvasShapeKind.ELLIPSE
                            CanvasAddKind.LINE -> CanvasShapeKind.LINE
                            CanvasAddKind.ARROW -> CanvasShapeKind.ARROW
                            else -> CanvasShapeKind.RECTANGLE
                        },
                        strokeArgb = currentState().colorArgb,
                    ),
                    260.0,
                    180.0,
                )
            }
        }
    }

    fun saveEditor() {
        val state = currentState()
        val editor = state.editor ?: return
        val existing = state.elements.firstOrNull { it.id == editor.elementId }
        val content = canvasTextContent(editor, existing, state.colorArgb) ?: return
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

    fun editText() {
        val element = currentState().selectedElements.singleOrNull() ?: return
        if (locked(element.id) || !currentState().canEdit) return
        val editor =
            when (val content = element.content) {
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

    private fun addElement(
        content: CanvasContent,
        width: Double,
        height: Double,
    ) {
        val state = currentState()
        if (state.elements.size >= CanvasLimits.MAX_ELEMENTS) return
        val element =
            CanvasElement(
                Uuid.random().toString(),
                state.shared.userId,
                safeBounds(
                    state.viewport.center.x - width / 2,
                    state.viewport.center.y - height / 2,
                    width,
                    height,
                ),
                content,
                zIndex = nextZ(),
            )
        commit(CanvasCommand.Add(element))
        change {
            it.copy(
                tool = CanvasTool.SELECT,
                selection = setOf(element.id),
                optimistic = it.optimistic + (element.id to element.copy(version = 1)),
            )
        }
    }

    fun editSelection(action: CanvasEditAction) {
        val state = currentState()
        if (!state.canEdit || state.selectedElements.any { locked(it.id) }) return
        when (action) {
            CanvasEditAction.DELETE -> {
                state.selectedElements.forEach {
                    commit(CanvasCommand.Delete(it.id, it.version))
                    change { current ->
                        current.copy(
                            optimistic = current.optimistic + (it.id to null),
                            selection =
                                current.selection - it.id,
                        )
                    }
                }
            }

            CanvasEditAction.DUPLICATE -> {
                val group = if (state.selectedElements.size > 1) Uuid.random().toString() else null
                val copies =
                    state.selectedElements.mapIndexed { index, element ->
                        element.copy(
                            id = Uuid.random().toString(),
                            authorId = state.shared.userId,
                            bounds = element.bounds.copy(x = element.bounds.x + 24, y = element.bounds.y + 24),
                            version = 0,
                            groupId = group,
                            zIndex = nextZ() + index,
                        )
                    }
                copies.forEach { commit(CanvasCommand.Add(it)) }
                change {
                    it.copy(
                        optimistic = it.optimistic + copies.associate { element -> element.id to element.copy(version = 1) },
                        selection = copies.map { element -> element.id }.toSet(),
                    )
                }
            }

            CanvasEditAction.GROUP -> {
                val id = Uuid.random().toString()
                mutateSelected { it.copy(groupId = id) }
            }

            CanvasEditAction.UNGROUP -> {
                mutateSelected { it.copy(groupId = null) }
            }

            CanvasEditAction.FRONT -> {
                var z = nextZ()
                mutateSelected { it.copy(zIndex = z++) }
            }

            CanvasEditAction.BACK -> {
                var z = (state.elements.minOfOrNull { it.zIndex } ?: 0) - state.selection.size
                mutateSelected { it.copy(zIndex = z++) }
            }

            CanvasEditAction.ROTATE_LEFT -> {
                transformSelection(
                    CanvasTransform(rotationDegrees = -15.0, pivot = selectionBounds()?.center ?: return),
                )
            }

            CanvasEditAction.ROTATE_RIGHT -> {
                transformSelection(
                    CanvasTransform(rotationDegrees = 15.0, pivot = selectionBounds()?.center ?: return),
                )
            }

            CanvasEditAction.GROW -> {
                transformSelection(CanvasTransform(scale = 1.1, pivot = selectionBounds()?.center ?: return))
            }

            CanvasEditAction.SHRINK -> {
                transformSelection(CanvasTransform(scale = 1 / 1.1, pivot = selectionBounds()?.center ?: return))
            }

            CanvasEditAction.CROP_SQUARE -> {
                mutateSelected { element ->
                    val photo = element.content as? CanvasContent.Photo
                    if (photo == null) element else element.copy(content = photo.copy(crop = CanvasCrop(0.15, 0.15, 0.85, 0.85)))
                }
            }

            CanvasEditAction.CROP_RESET -> {
                mutateSelected { element ->
                    val photo = element.content as? CanvasContent.Photo
                    if (photo == null) element else element.copy(content = photo.copy(crop = CanvasCrop()))
                }
            }
        }
    }

    fun transformSelection(transform: CanvasTransform) {
        val state = currentState()
        if (!state.canEdit || state.selectedElements.isEmpty() || state.selectedElements.any { locked(it.id) }) return
        val changed = runCatching { state.selectedElements.associate { it.id to transformed(it, transform) } }.getOrNull() ?: return
        commit(CanvasCommand.Transform(state.selectedElements.map { CanvasVersion(it.id, it.version) }, transform))
        change { it.copy(optimistic = it.optimistic + changed.mapValues { (_, element) -> element.copy(version = element.version + 1) }) }
    }

    fun editColor(argb: Long) =
        mutateSelected { element ->
            element.copy(
                content =
                    when (val content = element.content) {
                        is CanvasContent.Ink -> content.copy(colorArgb = argb)
                        is CanvasContent.Text -> content.copy(colorArgb = argb)
                        is CanvasContent.Note -> content.copy(colorArgb = argb)
                        is CanvasContent.Shape -> content.copy(strokeArgb = argb)
                        else -> content
                    },
            )
        }

    fun mutateSelected(transform: (CanvasElement) -> CanvasElement) {
        val state = currentState()
        if (state.canEdit) {
            state.selectedElements.filterNot { locked(it.id) }.forEach { element ->
                val next = transform(element)
                if (next != element) update(next)
            }
        }
    }

    fun update(element: CanvasElement) {
        commit(CanvasCommand.Update(element.id, element.version, element))
        change { it.copy(optimistic = it.optimistic + (element.id to element.copy(version = element.version + 1))) }
    }

    fun releaseSelection() {
        currentState().selection.forEach { commit(CanvasCommand.ReleaseLease(it)) }
    }

    private fun selectionBounds() = unionBounds(currentState().selectedElements.map { it.bounds })

    private fun locked(id: String): Boolean = currentState().shared.leases[id]?.let { it != currentState().shared.userId } ?: false

    private fun nextZ(): Int = (currentState().elements.maxOfOrNull { it.zIndex } ?: -1) + 1

    private inline fun change(block: (CanvasWorkspaceUiState) -> CanvasWorkspaceUiState) {
        updateState(block(currentState()))
    }
}
