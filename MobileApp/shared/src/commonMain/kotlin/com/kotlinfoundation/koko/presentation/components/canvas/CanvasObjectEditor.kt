package com.kotlinfoundation.koko.presentation.components.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour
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
    private val operations = ElementOperations(this)

    /** Versioned object construction and state access stay private to this editor owner. */
    private class ElementOperations(
        private val owner: CanvasObjectEditor,
    ) {
        fun addElement(
            content: CanvasContent,
            width: Double,
            height: Double,
            center: CanvasPoint? = null,
        ) = with(owner) {
            val state = currentState()
            if (state.elements.size >= CanvasLimits.MAX_ELEMENTS) return@with
            val element =
                CanvasElement(
                    Uuid.random().toString(),
                    state.shared.userId,
                    safeBounds(
                        (center ?: state.viewport.center).x - width / 2,
                        (center ?: state.viewport.center).y - height / 2,
                        width,
                        height,
                    ),
                    content,
                    zIndex = operations.nextZ(),
                )
            commit(CanvasCommand.Add(element))
            operations.change {
                it.copy(
                    tool = CanvasTool.SELECT,
                    selection = setOf(element.id),
                    optimistic = it.optimistic + (element.id to element.copy(version = 1)),
                )
            }
        }

        fun selectionBounds() =
            with(owner) {
                unionBounds(currentState().selectedElements.map { it.bounds })
            }

        fun locked(id: String): Boolean =
            with(owner) {
                currentState().shared.leases[id]?.let { it != currentState().shared.userId } ?: false
            }

        fun nextZ(): Int =
            with(owner) {
                (currentState().elements.maxOfOrNull { it.zIndex } ?: -1) + 1
            }

        inline fun change(block: (CanvasWorkspaceUiState) -> CanvasWorkspaceUiState) =
            with(owner) {
                updateState(block(currentState()))
            }

        fun addShape(kind: CanvasAddKind) =
            with(owner) {
                operations.addElement(
                    CanvasContent.Shape(
                        when (kind) {
                            CanvasAddKind.ELLIPSE -> CanvasShapeKind.ELLIPSE
                            CanvasAddKind.LINE -> CanvasShapeKind.LINE
                            CanvasAddKind.ARROW -> CanvasShapeKind.ARROW
                            else -> CanvasShapeKind.RECTANGLE
                        },
                        strokeArgb = currentState().colorArgb,
                    ),
                    width = 260.0,
                    height = 180.0,
                )
            }
    }

    fun addTemplate(event: CanvasWorkspaceUiEvent.AddTemplate) {
        val state = currentState()
        if (!state.canEdit || state.elements.size > CanvasLimits.MAX_ELEMENTS - TEMPLATE_ELEMENT_RESERVATION) return
        val center = state.viewport.center
        val group = Uuid.random().toString()
        val specifications = canvasTemplateContent(event, center)
        if (event.template == CanvasTemplate.PHOTO_ANNOTATION) {
            onEffect(CanvasWorkspaceEffect.ImportPhoto(CanvasPoint(x = center.x - 160, y = center.y)))
        }
        val elements =
            specifications.mapIndexed { index, (bounds, content) ->
                CanvasElement(
                    Uuid.random().toString(),
                    state.shared.userId,
                    bounds,
                    content,
                    zIndex = operations.nextZ() + index,
                    groupId = if (content is CanvasContent.Frame) null else group,
                )
            }
        elements.forEach { commit(CanvasCommand.Add(it)) }
        operations.change {
            it.copy(
                optimistic =
                    it.optimistic +
                        elements.associate { element ->
                            element.id to element.copy(version = 1)
                        },
                panel = CanvasPanel.NONE,
                selection = emptySet(),
                tool = if (it.drawModeEnabled) it.lastInstrument else CanvasTool.SELECT,
            )
        }
        fitContent()
    }

    fun add(kind: CanvasAddKind) {
        if (!currentState().canEdit || currentState().activeGameId != null) return
        operations.change { it.copy(panel = CanvasPanel.NONE) }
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
                operations.change { it.copy(editor = CanvasTextEditor(kind, insertionCenter = it.viewport.center)) }
            }

            CanvasAddKind.DRAW_GUESS -> {
                if (currentState().shared.canStartGame) {
                    onEffect(CanvasWorkspaceEffect.Game(CanvasGameAction.Create(currentState().viewport.center)))
                }
            }

            CanvasAddKind.TIMER -> {
                operations.addElement(CanvasContent.Widget(CanvasWidget.Timer()), width = 240.0, height = 160.0)
            }

            CanvasAddKind.DICE -> {
                operations.addElement(CanvasContent.Widget(CanvasWidget.Dice()), width = 160.0, height = 160.0)
            }

            CanvasAddKind.CONNECT_FOUR -> {
                operations.addElement(CanvasContent.Widget(CanvasConnectFour()), width = 420.0, height = 560.0)
            }

            else -> {
                operations.addShape(kind)
            }
        }
    }

    fun saveEditor() {
        val state = currentState()
        val editor = state.editor ?: return
        val existing = state.elements.firstOrNull { it.id == editor.elementId }
        if (editor.elementId != null && (existing == null || operations.locked(editor.elementId))) return
        val content = canvasTextContent(editor, existing, state.colorArgb)
        if (content != null) {
            if (existing != null) {
                update(existing.copy(content = content))
            } else {
                when (editor.kind) {
                    CanvasAddKind.FRAME -> {
                        operations.addElement(content, width = 720.0, height = 480.0)
                    }

                    CanvasAddKind.STICKER -> {
                        operations.addElement(content, width = 120.0, height = 120.0)
                    }

                    CanvasAddKind.VOTE -> {
                        operations.addElement(content, width = 320.0, height = 280.0)
                    }

                    CanvasAddKind.NOTE -> {
                        operations.addElement(
                            content,
                            width = STICKY_NOTE_WIDTH,
                            height = STICKY_NOTE_HEIGHT,
                            center = editor.insertionCenter,
                        )
                    }

                    else -> {
                        operations.addElement(
                            content,
                            width = TEXT_BOX_WIDTH,
                            height = TEXT_BOX_HEIGHT,
                            center = editor.insertionCenter,
                        )
                    }
                }
            }
            releaseSelection()
            operations.change { it.copy(editor = null) }
        }
    }

    fun editText() {
        val element = currentState().selectedElements.singleOrNull() ?: return
        if (operations.locked(element.id) || !currentState().canEdit) return
        val editor =
            when (val content = element.content) {
                is CanvasContent.Text -> CanvasTextEditor(CanvasAddKind.TEXT, content.text, element.id)
                is CanvasContent.Note -> CanvasTextEditor(CanvasAddKind.NOTE, content.text, element.id)
                is CanvasContent.Frame -> CanvasTextEditor(CanvasAddKind.FRAME, content.title, element.id)
                else -> null
            }
        if (editor != null) {
            commit(CanvasCommand.AcquireLease(element.id))
            operations.change { it.copy(editor = editor) }
        }
    }

    private val selectionActions = SelectionActions(this)

    fun editSelection(action: CanvasEditAction) {
        selectionActions.apply(action)
    }

    /** Selection actions retain the caller's admission snapshot and the same optimistic command order. */
    private class SelectionActions(
        private val owner: CanvasObjectEditor,
    ) {
        fun apply(action: CanvasEditAction) =
            with(owner) {
                val state = currentState()
                if (!state.canEdit || state.selectedElements.any { operations.locked(it.id) }) return@with
                when (action) {
                    CanvasEditAction.DELETE, CanvasEditAction.DUPLICATE, CanvasEditAction.GROUP,
                    CanvasEditAction.UNGROUP, CanvasEditAction.FRONT, CanvasEditAction.BACK,
                    -> structure(state, action)

                    CanvasEditAction.ROTATE_LEFT, CanvasEditAction.ROTATE_RIGHT,
                    CanvasEditAction.GROW, CanvasEditAction.SHRINK,
                    -> geometry(action)

                    CanvasEditAction.CROP_SQUARE, CanvasEditAction.CROP_RESET -> crop(action)
                }
            }

        private fun structure(
            state: CanvasWorkspaceUiState,
            action: CanvasEditAction,
        ) = with(owner) {
            when (action) {
                CanvasEditAction.DELETE -> {
                    state.selectedElements.forEach {
                        commit(CanvasCommand.Delete(it.id, it.version))
                        operations.change { current ->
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
                                zIndex = operations.nextZ() + index,
                            )
                        }
                    copies.forEach { commit(CanvasCommand.Add(it)) }
                    operations.change {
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
                    var z = operations.nextZ()
                    mutateSelected { it.copy(zIndex = z++) }
                }

                CanvasEditAction.BACK -> {
                    var z = (state.elements.minOfOrNull { it.zIndex } ?: 0) - state.selection.size
                    mutateSelected { it.copy(zIndex = z++) }
                }

                else -> {
                    Unit
                }
            }
        }

        private fun geometry(action: CanvasEditAction) =
            with(owner) {
                val pivot = operations.selectionBounds()?.center ?: return@with
                val transform =
                    when (action) {
                        CanvasEditAction.ROTATE_LEFT -> CanvasTransform(rotationDegrees = -15.0, pivot = pivot)
                        CanvasEditAction.ROTATE_RIGHT -> CanvasTransform(rotationDegrees = 15.0, pivot = pivot)
                        CanvasEditAction.GROW -> CanvasTransform(scale = 1.1, pivot = pivot)
                        CanvasEditAction.SHRINK -> CanvasTransform(scale = 1 / 1.1, pivot = pivot)
                        else -> return@with
                    }
                transformSelection(transform)
            }

        private fun crop(action: CanvasEditAction) =
            with(owner) {
                when (action) {
                    CanvasEditAction.CROP_SQUARE -> {
                        mutateSelected { element ->
                            val photo = element.content as? CanvasContent.Photo
                            if (photo ==
                                null
                            ) {
                                element
                            } else {
                                element.copy(content = photo.copy(crop = CanvasCrop(left = 0.15, top = 0.15, right = 0.85, bottom = 0.85)))
                            }
                        }
                    }

                    CanvasEditAction.CROP_RESET -> {
                        mutateSelected { element ->
                            val photo = element.content as? CanvasContent.Photo
                            if (photo == null) element else element.copy(content = photo.copy(crop = CanvasCrop()))
                        }
                    }

                    else -> {
                        Unit
                    }
                }
            }
    }

    fun transformSelection(transform: CanvasTransform) {
        val state = currentState()
        if (!state.canEdit || state.selectedElements.isEmpty() || state.selectedElements.any { operations.locked(it.id) }) return
        val changed = runCatching { state.selectedElements.associate { it.id to transformed(it, transform) } }.getOrNull() ?: return
        commit(CanvasCommand.Transform(state.selectedElements.map { CanvasVersion(it.id, it.version) }, transform))
        operations.change {
            it.copy(
                optimistic = it.optimistic + changed.mapValues { (_, element) -> element.copy(version = element.version + 1) },
            )
        }
    }

    fun editColor(argb: Long) =
        mutateSelected { element ->
            element.copy(
                content =
                    when (val content = element.content) {
                        is CanvasContent.Ink -> content.copy(colorArgb = content.nib.color(argb))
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
            state.selectedElements.filterNot { operations.locked(it.id) }.forEach { element ->
                val next = transform(element)
                if (next != element) update(next)
            }
        }
    }

    fun update(element: CanvasElement) {
        commit(CanvasCommand.Update(element.id, element.version, element))
        operations.change { it.copy(optimistic = it.optimistic + (element.id to element.copy(version = element.version + 1))) }
    }

    fun releaseSelection() {
        currentState().selection.forEach { commit(CanvasCommand.ReleaseLease(it)) }
    }
}

private const val TEMPLATE_ELEMENT_RESERVATION = 6
