package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.presentation.canvas.CanvasInputGate
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasInputGateTest {
    @Test
    fun `finishing an offline action cannot unfreeze a hosting transfer`() {
        val editor = CanvasEditorController({})
        var cancelledImports = 0
        val gate = CanvasInputGate(editor) { cancelledImports++ }
        gate.offline(true)
        gate.handoff(true)
        gate.handoff(true)
        assertEquals(1, cancelledImports)
        gate.offline(false)
        assertTrue(editor.uiState.value.inputPaused)
        gate.handoff(false)
        assertFalse(editor.uiState.value.inputPaused)
    }

    @Test
    fun `handoff cleanup preserves an independently owned offline pause`() {
        val editor = CanvasEditorController({})
        val gate = CanvasInputGate(editor) {}
        gate.handoff(true)
        gate.offline(true)
        gate.handoff(false)
        assertTrue(editor.uiState.value.inputPaused)
        gate.offline(false)
        assertFalse(editor.uiState.value.inputPaused)
    }

    @Test
    fun `offline copy cleanup cannot release a recovery fence`() {
        val editor = CanvasEditorController({})
        val gate = CanvasInputGate(editor) {}
        gate.recovery(true)
        gate.offline(true)
        gate.offline(false)
        assertTrue(editor.uiState.value.inputPaused)
        gate.recovery(false)
        assertFalse(editor.uiState.value.inputPaused)
    }

    @Test
    fun `recovery finishing does not release a handoff or an offline review`() {
        val editor = CanvasEditorController({})
        var cancelledImports = 0
        val gate = CanvasInputGate(editor) { cancelledImports++ }
        gate.handoff(true)
        gate.offline(true)
        gate.recovery(true)
        gate.recovery(false)
        assertTrue(editor.uiState.value.inputPaused)
        gate.handoff(false)
        assertTrue(editor.uiState.value.inputPaused)
        assertEquals(1, cancelledImports)
        gate.offline(false)
        assertFalse(editor.uiState.value.inputPaused)
    }
}
