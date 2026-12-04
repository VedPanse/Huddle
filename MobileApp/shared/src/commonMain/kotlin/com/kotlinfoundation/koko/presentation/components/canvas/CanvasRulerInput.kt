package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerType
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasRuler
import kotlin.math.hypot

/** Captures a ruler drag for the contact sequence so lifting a finger cannot start an ink stroke. */
internal class CanvasRulerInput(
    private var guide: CanvasRuler,
    private val density: Float,
    start: Offset,
    device: PointerType,
) {
    private fun Offset.point() = CanvasPoint(x / density.toDouble(), y / density.toDouble())

    var captured = guide.grabsBody(start.point())
        private set

    private val rotateWithMouse =
        device == PointerType.Mouse &&
            start.point().let {
                hypot(it.x - guide.center.x, it.y - guide.center.y) > MOUSE_MOVE_RADIUS_DP
            }
    private var usedTwoFingers = false

    fun move(
        event: PointerEvent,
        publish: (CanvasRuler) -> Unit,
    ): Boolean {
        val contacts = event.changes.filter { it.pressed }
        if (contacts.size == 2 && contacts.all { it.type == PointerType.Touch }) {
            if (!captured && contacts.none { guide.contains(it.position.point()) }) return false
            captured = true
            usedTwoFingers = true
            if (contacts.all { it.previousPressed }) {
                val from = event.calculateCentroid(useCurrent = false).point()
                val to = event.calculateCentroid(useCurrent = true).point()
                guide = guide.transformed(from, to, event.calculateRotation().toDouble())
                publish(guide)
            }
        } else if (captured && !usedTwoFingers && event.changes.size == 1) {
            val contact = event.changes.single()
            val from = contact.previousPosition.point()
            val to = contact.position.point()
            if (from != to) {
                guide = if (rotateWithMouse) guide.rotatedWithMouse(from, to) else guide.transformed(from, to, 0.0)
                publish(guide)
            }
        }
        return captured
    }

    private companion object {
        const val MOUSE_MOVE_RADIUS_DP = 72.0
    }
}
