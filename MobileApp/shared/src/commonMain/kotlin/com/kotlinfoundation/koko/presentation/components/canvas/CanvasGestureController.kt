package com.kotlinfoundation.koko.presentation.components.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasTransform
import com.kotlinfoundation.koko.domain.model.canvas.CanvasVersion
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.uuid.Uuid

/**
 * Owns a single local gesture and its transient geometry. Accepted commands and effects stay with
 * the editor owner; cancellation releases only this gesture's reservations and optimistic changes.
 */
internal class CanvasGestureController(
    private val currentState: () -> CanvasWorkspaceUiState,
    private val updateState: (CanvasWorkspaceUiState) -> Unit,
    private val commit: (CanvasCommand) -> Unit,
    private val onEffect: (CanvasWorkspaceEffect) -> Unit,
) {
    private var gesture: EditorGesture? = null
    private var gesturePoints = emptyList<CanvasPoint>()
    private var gestureId: String? = null
    private var selectedAtStart = emptyList<CanvasElement>()

    private val input = GestureInput(this)

    /** Interprets pointer input while the controller retains gesture lifecycle and transient state. */
    private class GestureInput(
        private val owner: CanvasGestureController,
    ) {
        fun pointerDown(event: CanvasWorkspaceUiEvent.PointerDown) {
            with(owner) {
                cancelGesture()
                val state = currentState()
                change { it.copy(followPersonId = null, panel = CanvasPanel.NONE) }
                val selectionBounds = unionBounds(currentState().selectedElements.map { it.bounds })
                if (beginSelectionResize(state, selectionBounds, event)) return
                val hit = hitTest(state.elements, event.point, 8.0 / state.viewport.zoom)
                when {
                    state.spacePressed || state.tool == CanvasTool.HAND -> {
                        gesture = EditorGesture.Pan(event.point)
                    }

                    state.tool == CanvasTool.SELECT -> {
                        selectAtPointer(state, event, hit)
                    }

                    !state.canEdit -> {}

                    state.tool == CanvasTool.ERASER -> {
                        gesture = EditorGesture.Erase
                        erase(event.point)
                    }

                    else -> {
                        if (state.elements.size >= CanvasLimits.MAX_ELEMENTS) return
                        gesture = EditorGesture.Ink
                        gesturePoints = listOf(event.point)
                        gestureId = Uuid.random().toString()
                        updateInk()
                    }
                }
                presence(event.point)
            }
        }

        private fun beginSelectionResize(
            state: CanvasWorkspaceUiState,
            selectionBounds: CanvasBounds?,
            event: CanvasWorkspaceUiEvent.PointerDown,
        ): Boolean {
            if (state.tool == CanvasTool.SELECT && state.canEdit && selectionBounds != null) {
                if (!state.spacePressed && state.selectedElements.none { owner.locked(it.id) }) {
                    val resize =
                        CanvasPoint(
                            x = selectionBounds.x + selectionBounds.width,
                            y = selectionBounds.y + selectionBounds.height,
                        )
                    val rotate = CanvasPoint(x = selectionBounds.center.x, y = selectionBounds.y - 26 / state.viewport.zoom)
                    val rotation =
                        hypot(event.point.x - rotate.x, event.point.y - rotate.y) <= RESIZE_HANDLE_RADIUS / state.viewport.zoom
                    if (rotation ||
                        hypot(event.point.x - resize.x, event.point.y - resize.y) <= RESIZE_HANDLE_RADIUS / state.viewport.zoom
                    ) {
                        owner.selectedAtStart = state.selectedElements
                        owner.selectedAtStart.forEach { owner.commit(CanvasCommand.AcquireLease(it.id)) }
                        owner.gesture = EditorGesture.Resize(event.point, selectionBounds, rotation)
                        return true
                    }
                }
            }
            return false
        }

        private fun selectAtPointer(
            state: CanvasWorkspaceUiState,
            event: CanvasWorkspaceUiEvent.PointerDown,
            hit: CanvasElement?,
        ) {
            with(owner) {
                if (hit == null) {
                    change { it.copy(selection = if (event.extendSelection) it.selection else emptySet()) }
                    gesture = EditorGesture.Box(event.point, currentState().selection)
                } else {
                    val group =
                        if (hit.groupId == null) {
                            setOf(hit.id)
                        } else {
                            state.elements
                                .filter { it.groupId == hit.groupId }
                                .map { it.id }
                                .toSet()
                        }
                    val ids =
                        if (event.extendSelection) {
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
        }

        fun pointerMoved(point: CanvasPoint) {
            with(owner) {
                val state = currentState()
                when (val active = gesture) {
                    is EditorGesture.Pan -> {
                        val dx = point.x - active.last.x
                        val dy = point.y - active.last.y
                        change {
                            it.copy(viewport = it.viewport.copy(center = point(it.viewport.center.x - dx, it.viewport.center.y - dy)))
                        }
                    }

                    is EditorGesture.Box -> {
                        change {
                            it.copy(
                                selectionBox = boundsOf(listOf(active.start, point)),
                                selection =
                                    active.previous +
                                        it.elements
                                            .filter { element -> boundsOf(listOf(active.start, point)).contains(element.bounds.center) }
                                            .map { element -> element.id },
                            )
                        }
                    }

                    is EditorGesture.Move -> {
                        dragSelection(active, point)
                    }

                    is EditorGesture.Resize -> {
                        resizeSelection(active, point)
                    }

                    EditorGesture.Ink -> {
                        drawInk(state, point)
                    }

                    EditorGesture.Erase -> {
                        erase(point)
                    }

                    null -> {}
                }
                presence(point)
            }
        }

        private fun dragSelection(
            active: EditorGesture.Move,
            point: CanvasPoint,
        ) {
            with(owner) {
                val dx = point.x - active.start.x
                val dy = point.y - active.start.y
                change {
                    it.copy(
                        optimistic =
                            it.optimistic +
                                selectedAtStart.associate { element ->
                                    element.id to
                                        element.copy(
                                            bounds =
                                                safeBounds(
                                                    element.bounds.x + dx,
                                                    element.bounds.y + dy,
                                                    element.bounds.width,
                                                    element.bounds.height,
                                                ),
                                        )
                                },
                    )
                }
            }
        }

        private fun resizeSelection(
            active: EditorGesture.Resize,
            point: CanvasPoint,
        ) {
            with(owner) {
                val pivot = active.bounds.center
                val originalDistance = hypot(active.start.x - pivot.x, active.start.y - pivot.y).coerceAtLeast(1.0)
                val scale =
                    if (active.rotation) {
                        1.0
                    } else {
                        (hypot(point.x - pivot.x, point.y - pivot.y) / originalDistance).coerceIn(0.05, 20.0)
                    }
                val rotation =
                    if (!active.rotation) {
                        0.0
                    } else {
                        val rotationRadians =
                            atan2(point.y - pivot.y, point.x - pivot.x) -
                                atan2(active.start.y - pivot.y, active.start.x - pivot.x)
                        rotationRadians * 180 / kotlin.math.PI
                    }
                val transform = CanvasTransform(scale = scale, rotationDegrees = rotation, pivot = pivot)
                val changes =
                    runCatching {
                        selectedAtStart.associate { element -> element.id to transformed(element, transform) }
                    }.getOrNull()
                if (changes != null) change { it.copy(optimistic = it.optimistic + changes) }
            }
        }

        private fun drawInk(
            state: CanvasWorkspaceUiState,
            point: CanvasPoint,
        ) {
            with(owner) {
                if (gesturePoints.lastOrNull()?.let {
                        hypot(it.x - point.x, it.y - point.y) >=
                            MIN_GESTURE_POINT_DISTANCE / state.viewport.zoom
                    } !=
                    false
                ) {
                    gesturePoints =
                        if (gesturePoints.size < CanvasLimits.MAX_POINTS_PER_INK) {
                            gesturePoints + point
                        } else {
                            gesturePoints.filterIndexed { index, _ -> index % 2 == 0 } + point
                        }
                    updateInk()
                }
            }
        }
    }

    fun pointerDown(event: CanvasWorkspaceUiEvent.PointerDown) = input.pointerDown(event)

    fun pointerMoved(point: CanvasPoint) = input.pointerMoved(point)

    fun finishGesture() {
        val state = currentState()
        when (val active = gesture) {
            EditorGesture.Ink -> {
                state.draft?.let {
                    commit(CanvasCommand.Add(it))
                    change { current -> current.copy(optimistic = current.optimistic + (it.id to it.copy(version = 1))) }
                }
            }

            is EditorGesture.Move -> {
                val first = selectedAtStart.firstOrNull()
                val moved = first?.let { state.optimistic[it.id] }
                if (first != null && moved != null && first.bounds != moved.bounds) {
                    commit(
                        CanvasCommand.Transform(
                            selectedAtStart.map { CanvasVersion(it.id, it.version) },
                            CanvasTransform(
                                translationX = moved.bounds.x - first.bounds.x,
                                translationY = moved.bounds.y - first.bounds.y,
                            ),
                        ),
                    )
                }
                finishSelectionTransform()
            }

            is EditorGesture.Resize -> {
                val before = selectedAtStart.firstOrNull()
                val after = before?.let { state.optimistic[it.id] }
                if (before != null && after != null && before != after) {
                    commit(
                        CanvasCommand.Transform(
                            selectedAtStart.map { CanvasVersion(it.id, it.version) },
                            CanvasTransform(
                                scale = after.bounds.width / before.bounds.width,
                                rotationDegrees = after.rotationDegrees - before.rotationDegrees,
                                pivot = active.bounds.center,
                            ),
                        ),
                    )
                }
                finishSelectionTransform()
            }

            is EditorGesture.Pan, is EditorGesture.Box, EditorGesture.Erase, null -> {}
        }
        clearGesture()
    }

    fun cancelGesture() {
        if (gesture is EditorGesture.Move || gesture is EditorGesture.Resize) {
            val ids = selectedAtStart.map { it.id }.toSet()
            change { it.copy(optimistic = it.optimistic.filterKeys { id -> id !in ids }) }
            selectedAtStart.forEach { commit(CanvasCommand.ReleaseLease(it.id)) }
        }
        clearGesture()
    }

    private fun finishSelectionTransform() {
        change { current ->
            current.copy(
                optimistic =
                    current.optimistic.mapValues { (id, element) ->
                        if (id in selectedAtStart.map { it.id } && element != null) element.copy(version = element.version + 1) else element
                    },
            )
        }
        selectedAtStart.forEach { commit(CanvasCommand.ReleaseLease(it.id)) }
    }

    private fun clearGesture() {
        if (gesture == EditorGesture.Ink) onEffect(CanvasWorkspaceEffect.InkPreview(null, currentState().activeGameId))
        gesture = null
        gesturePoints = emptyList()
        gestureId = null
        selectedAtStart = emptyList()
        change { it.copy(draft = null, selectionBox = null) }
    }

    private fun updateInk() {
        val state = currentState()
        val bounds = boundsOf(gesturePoints)
        val color = if (state.tool == CanvasTool.HIGHLIGHTER) (state.colorArgb and 0x00FFFFFF) or 0x55000000 else state.colorArgb
        val element =
            CanvasElement(
                gestureId ?: return,
                state.shared.userId,
                bounds,
                CanvasContent.Ink(
                    gesturePoints.map { bounds.local(it) },
                    color,
                    if (state.tool == CanvasTool.HIGHLIGHTER) state.strokeWidth * 5 else state.strokeWidth,
                ),
                zIndex = (currentState().elements.maxOfOrNull { it.zIndex } ?: -1) + 1,
            )
        change { it.copy(draft = element) }
        onEffect(CanvasWorkspaceEffect.InkPreview(element, state.activeGameId))
    }

    private fun erase(point: CanvasPoint) {
        val state = currentState()
        val hit = hitTest(state.elements, point, 12.0 / state.viewport.zoom) ?: return
        if (!locked(hit.id)) {
            commit(CanvasCommand.Delete(hit.id, hit.version))
            change { it.copy(optimistic = it.optimistic + (hit.id to null), selection = it.selection - hit.id) }
        }
    }

    private fun locked(id: String): Boolean = currentState().shared.leases[id]?.let { it != currentState().shared.userId } ?: false

    private fun presence(point: CanvasPoint?) {
        onEffect(CanvasWorkspaceEffect.PresenceChanged(point, currentState().viewport.bounds))
    }

    private inline fun change(block: (CanvasWorkspaceUiState) -> CanvasWorkspaceUiState) {
        updateState(block(currentState()))
    }

    private sealed interface EditorGesture {
        data object Ink : EditorGesture

        data object Erase : EditorGesture

        data class Pan(
            val last: CanvasPoint,
        ) : EditorGesture

        data class Move(
            val start: CanvasPoint,
        ) : EditorGesture

        data class Resize(
            val start: CanvasPoint,
            val bounds: CanvasBounds,
            val rotation: Boolean,
        ) : EditorGesture

        data class Box(
            val start: CanvasPoint,
            val previous: Set<String>,
        ) : EditorGesture
    }
}

private const val MIN_GESTURE_POINT_DISTANCE = 0.6
private const val RESIZE_HANDLE_RADIUS = 14
