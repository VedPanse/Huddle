package com.kotlinfoundation.koko.presentation.components.canvas

import com.kotlinfoundation.koko.data.repository.NearbySessionTrace
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkEmission
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasTransform
import com.kotlinfoundation.koko.domain.model.canvas.CanvasVersion
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasInkDraft
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasInkSamples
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
    private var gesturePoints: CanvasInkSamples? = null
    private var gestureId: String? = null
    private var gestureOrdinal = 0L
    private var rulerEdge: Double? = null
    private var inkSequence = 0L
    private var inkContext: InkGestureContext? = null
    private var selectedAtStart = emptyList<CanvasElement>()
    private var priorSelectionEdits: Map<String, CanvasElement?> = emptyMap()
    private var inkDocument: CanvasDocument? = null
    private var inkOptimistic: Map<String, CanvasElement?>? = null
    private var inkZIndex = 0
    private val eraseSources = mutableMapOf<String, CanvasElement>()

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
                val selectionBounds = if (state.selection.isEmpty()) null else unionBounds(currentState().selectedElements.map { it.bounds })
                if (beginSelectionResize(state, selectionBounds, event)) return
                val hit = if (state.tool == CanvasTool.SELECT) hitTest(state.elements, event.point, 8.0 / state.viewport.zoom) else null
                when {
                    state.spacePressed || state.tool == CanvasTool.HAND -> {
                        gesture = EditorGesture.Pan(event.point)
                    }

                    state.tool == CanvasTool.SELECT -> {
                        selectAtPointer(state, event, hit)
                    }

                    state.tool == CanvasTool.REGION_SELECT -> {
                        gesture = EditorGesture.Region
                        gesturePoints = CanvasInkSamples.start(event.point)
                        change { it.copy(lassoPoints = listOf(event.point)) }
                    }

                    !state.canEdit -> {}

                    state.tool == CanvasTool.PIXEL_ERASER -> {
                        gesture = EditorGesture.PixelErase(event.point)
                        erasePixels(event.point, event.point)
                    }

                    state.tool == CanvasTool.ERASER -> {
                        gesture = EditorGesture.Erase
                        erase(event.point)
                    }

                    else -> {
                        if (state.elements.size >= CanvasLimits.MAX_ELEMENTS) return
                        gesture = EditorGesture.Ink
                        rulerEdge = state.ruler?.takeIf { state.drawModeEnabled }?.nearbyEdge(state.viewport.screenAt(event.point))
                        gesturePoints = CanvasInkSamples.start(guidedPoint(state, event.point))
                        gestureId = Uuid.random().toString()
                        gestureOrdinal = if (gestureOrdinal == Long.MAX_VALUE) 1 else gestureOrdinal + 1
                        inkSequence = 0
                        inkContext = InkGestureContext(state.document.id, state.document.generation, state.activeGameId, state.activeGame?.turn)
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
                        owner.priorSelectionEdits = state.optimistic.filterKeys { it in state.selection }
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
                    priorSelectionEdits = state.optimistic.filterKeys { it in ids }
                    selectedAtStart = state.elements.filter { it.id in ids }
                    if (state.canEdit && selectedAtStart.none { locked(it.id) }) {
                        selectedAtStart.forEach { commit(CanvasCommand.AcquireLease(it.id)) }
                        gesture = EditorGesture.Move(event.point)
                    }
                }
            }
        }

        fun pointerMoved(point: CanvasPoint, publishPresence: Boolean = true) {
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
                            val box = boundsOf(listOf(active.start, point))
                            val enclosed = it.elements.filter { element -> box.contains(element.bounds.center) }
                            val enclosedIds = enclosed.map { element -> element.id }
                            it.copy(
                                selectionBox = box,
                                selection = active.previous + enclosedIds,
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

                    EditorGesture.Region -> {
                        val samples = gesturePoints ?: return
                        if (hypot(point.x - samples.last().x, point.y - samples.last().y) >= 2.0 / state.viewport.zoom) {
                            gesturePoints = samples.append(point)
                            change { it.copy(lassoPoints = gesturePoints.orEmpty()) }
                        }
                    }

                    is EditorGesture.PixelErase -> {
                        if (active.last != point) {
                            erasePixels(active.last, point)
                            gesture = EditorGesture.PixelErase(point)
                        }
                    }

                    EditorGesture.Erase -> {
                        erase(point)
                    }

                    is EditorGesture.Twist, null -> {}
                }
                if (publishPresence) presence(point)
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
            sample: CanvasPoint,
            publish: Boolean = true,
        ) {
            with(owner) {
                val samples = gesturePoints ?: return
                val point = guidedPoint(state, sample)
                if (samples.lastOrNull()?.let {
                        hypot(it.x - point.x, it.y - point.y) >=
                            MIN_GESTURE_POINT_DISTANCE / state.viewport.zoom
                    } !=
                    false
                ) {
                    gesturePoints = samples.append(point)
                    if (publish) updateInk()
                }
            }
        }

        fun pointerSamples(points: List<CanvasPoint>) {
            if (points.isEmpty()) return
            with(owner) {
                if (gesture == EditorGesture.Ink) {
                    val state = currentState()
                    val before = gesturePoints
                    points.forEach { drawInk(state, it, publish = false) }
                    if (gesturePoints !== before) updateInk()
                    presence(points.last())
                } else if (gesture == EditorGesture.Region || gesture is EditorGesture.PixelErase) {
                    points.forEach { pointerMoved(it, publishPresence = false) }
                    presence(points.last())
                } else {
                    pointerMoved(points.last())
                }
            }
        }
    }

    private fun guidedPoint(state: CanvasWorkspaceUiState, point: CanvasPoint): CanvasPoint {
        val edge = rulerEdge ?: return point
        val ruler = state.ruler ?: return point
        return state.viewport.worldAt(ruler.project(state.viewport.screenAt(point), edge))
    }

    fun pointerDown(event: CanvasWorkspaceUiEvent.PointerDown) = input.pointerDown(event)

    fun pointerMoved(point: CanvasPoint) = input.pointerMoved(point)

    fun pointerSamples(points: List<CanvasPoint>) = input.pointerSamples(points)

    fun beginRotation(targetIds: Set<String>) {
        val continuing = (gesture is EditorGesture.Move || gesture is EditorGesture.Resize) &&
            selectedAtStart.map { it.id }.toSet() == targetIds
        if (!continuing) cancelGesture()
        val state = currentState()
        val targets = if (continuing) selectedAtStart else state.elements.filter { it.id in targetIds }
        if (state.tool != CanvasTool.SELECT || !state.canEdit || !state.shared.isConnected ||
            targets.size != targetIds.size || targets.any { locked(it.id) }
        ) {
            cancelGesture()
            return
        }
        val pivot = unionBounds(targets.map { it.bounds })?.center ?: return
        selectedAtStart = targets
        gesture = EditorGesture.Twist(pivot)
        change { it.copy(selection = targetIds, selectionBox = null) }
        if (!continuing) {
            priorSelectionEdits = state.optimistic.filterKeys { it in targetIds }
            targets.forEach { commit(CanvasCommand.AcquireLease(it.id)) }
        }
    }

    fun rotateTo(degrees: Double) {
        val active = gesture as? EditorGesture.Twist ?: return
        if (!degrees.isFinite()) return
        val transform = CanvasTransform(pivot = active.pivot, rotationDegrees = degrees % 360.0)
        val preview = runCatching {
            selectedAtStart.associate { it.id to transformed(it, transform) }
        }.getOrNull() ?: return
        gesture = active.copy(transform = transform)
        change { it.copy(optimistic = it.optimistic + preview) }
    }

    fun finishGesture() {
        val state = currentState()
        when (val active = gesture) {
            EditorGesture.Ink -> {
                gestureId?.let { NearbySessionTrace.strokeMark("local_pen_up", it) }
                (state.inkDraft?.element() ?: state.draft)?.let {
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

            is EditorGesture.Twist -> {
                val transform = active.transform
                if (transform == null || transform.rotationDegrees == 0.0 ||
                    !state.canEdit || !state.shared.isConnected || selectedAtStart.any { locked(it.id) }
                ) {
                    cancelGesture()
                    return
                }
                commit(CanvasCommand.Transform(selectedAtStart.map { CanvasVersion(it.id, it.version) }, transform))
                finishSelectionTransform()
            }

            EditorGesture.Region -> {
                val ids = regionSelection(state.elements, state.lassoPoints)
                change { it.copy(selection = ids, tool = if (ids.isEmpty()) it.tool else CanvasTool.SELECT) }
            }

            is EditorGesture.PixelErase -> finishPixelErase(state)

            is EditorGesture.Pan, is EditorGesture.Box, EditorGesture.Erase, null -> {}
        }
        clearGesture(finished = true)
    }

    fun cancelGesture() {
        val active = gesture
        if (active is EditorGesture.Move || active is EditorGesture.Resize || active is EditorGesture.Twist) {
            val ids = selectedAtStart.map { it.id }.toSet()
            change { state ->
                val pending = priorSelectionEdits.toMutableMap()
                if (pending.isNotEmpty()) {
                    state.document.elements.forEach { accepted ->
                        pending[accepted.id]?.let { if (accepted.version >= it.version) pending.remove(accepted.id) }
                    }
                }
                state.copy(optimistic = state.optimistic.filterKeys { it !in ids } + pending)
            }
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

    private fun clearGesture(finished: Boolean = false) {
        if (gesture == EditorGesture.Ink) emitInk(null, if (finished) CanvasInkPhase.FINISHED else CanvasInkPhase.CANCELLED)
        gesture = null
        gesturePoints = null
        gestureId = null
        inkContext = null
        selectedAtStart = emptyList()
        priorSelectionEdits = emptyMap()
        inkDocument = null
        inkOptimistic = null
        eraseSources.clear()
        change { it.copy(draft = null, inkDraft = null, selectionBox = null, lassoPoints = emptyList(), erasePreview = emptyMap()) }
    }

    private fun updateInk() {
        val state = currentState()
        val samples = gesturePoints ?: return
        val bounds = safeBounds(samples.minimumX, samples.minimumY, samples.maximumX - samples.minimumX, samples.maximumY - samples.minimumY)
        val nib = state.tool.inkNib()
        val draft =
            CanvasInkDraft(
                gestureId ?: return,
                state.shared.userId,
                bounds,
                nib.color(state.colorArgb),
                nib.width(state.strokeWidth),
                nextInkZIndex(state),
                samples,
                nib = nib,
            )
        change { it.copy(draft = null, inkDraft = draft) }
        inkSequence++
        emitInk(draft.element(preview = true), CanvasInkPhase.UPDATE)
    }

    private fun emitInk(element: CanvasElement?, phase: CanvasInkPhase) {
        val context = inkContext ?: return
        val id = gestureId ?: return
        val emission = CanvasInkEmission(
            context.documentId,
            context.generation,
            id,
            gestureOrdinal,
            inkSequence,
            phase,
            element,
            context.gameId,
            context.turnIndex,
        )
        onEffect(CanvasWorkspaceEffect.InkPreview(element, context.gameId, emission))
    }

    private fun nextInkZIndex(state: CanvasWorkspaceUiState): Int {
        val document = state.document
        if (inkDocument !== document || inkOptimistic !== state.optimistic) {
            val accepted = document.elements.asSequence().filterNot { state.optimistic.containsKey(it.id) }.map { it.zIndex }
            val optimistic = state.optimistic.values.asSequence().filterNotNull().map { it.zIndex }
            inkZIndex = ((accepted + optimistic).maxOrNull() ?: -1) + 1
            inkDocument = document
            inkOptimistic = state.optimistic
        }
        return inkZIndex
    }

    private fun erasePixels(from: CanvasPoint, to: CanvasPoint) {
        val state = currentState()
        val updates = mutableMapOf<String, CanvasElement?>()
        for (element in state.elements) {
            if (locked(element.id)) continue
            val trimmed = eraseInkBetween(element, from, to, state.eraserSize.radiusDp / state.viewport.zoom)
            if (trimmed !== element) {
                eraseSources.getOrPut(element.id) { element }
                updates[element.id] = trimmed
            }
        }
        if (updates.isNotEmpty()) change { it.copy(erasePreview = it.erasePreview + updates) }
    }

    private fun finishPixelErase(state: CanvasWorkspaceUiState) {
        if (!state.canEdit || !state.shared.isConnected || eraseSources.isEmpty()) return
        val latest = state.copy(erasePreview = emptyMap()).elements.associateBy { it.id }
        for ((id, source) in eraseSources.toMap()) {
            if (latest[id] != source || locked(id)) continue
            val trimmed = state.erasePreview[id]
            val next = trimmed?.copy(version = source.version + 1)
            change { it.copy(optimistic = it.optimistic + (id to next)) }
            commit(if (trimmed == null) CanvasCommand.Delete(id, source.version) else CanvasCommand.Update(id, source.version, trimmed))
        }
    }

    private fun erase(point: CanvasPoint) {
        val state = currentState()
        val hit = hitTest(state.elements, point, state.eraserSize.radiusDp / state.viewport.zoom, erasing = true) ?: return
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

        data object Region : EditorGesture

        data class PixelErase(val last: CanvasPoint) : EditorGesture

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

        data class Twist(
            val pivot: CanvasPoint,
            val transform: CanvasTransform? = null,
        ) : EditorGesture

        data class Box(
            val start: CanvasPoint,
            val previous: Set<String>,
        ) : EditorGesture
    }

    private data class InkGestureContext(
        val documentId: String,
        val generation: Long,
        val gameId: String?,
        val turnIndex: Int?,
    )
}

private const val MIN_GESTURE_POINT_DISTANCE = 0.6
private const val RESIZE_HANDLE_RADIUS = 14
