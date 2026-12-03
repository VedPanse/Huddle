package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasIntentRejection
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasEditAction
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanvasIntentRejectionTest {
    @Test
    fun `a delivery advisory preserves completed input and a definitive rejection rolls back only its own emission`() {
        val fixture = RejectedIntentEditor()
        val first = fixture.addNote("Rejected first")
        val second = fixture.addNote("Still pending second")
        val pending = fixture.state.optimistic
        fixture.editor.reportError("The edit was accepted, but delivery stopped.")
        assertEquals(pending, fixture.state.optimistic)
        fixture.reject(first)
        val secondId = (second.command as CanvasCommand.Add).element.id
        assertEquals(setOf(secondId), fixture.state.optimistic.keys)
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.DismissError)
        fixture.reject(first)
        assertEquals(setOf(secondId), fixture.state.optimistic.keys)
        assertNull(fixture.state.error)
    }

    @Test
    fun `a later identical edit has distinct identity and survives the earlier rejection`() {
        val fixture = RejectedIntentEditor()
        val first = fixture.editNote("Same desired value")
        val second = fixture.editNote("Same desired value")
        val pending = fixture.state.optimistic
        assertTrue(first.intentId != second.intentId)
        fixture.reject(first)
        assertEquals(pending, fixture.state.optimistic)
        fixture.reject(second)
        assertTrue(fixture.state.optimistic.isEmpty())
    }

    @Test
    fun `repeated null deletions cannot be confused with a replayed rejection`() {
        val fixture = RejectedIntentEditor()
        val first = fixture.deleteNote()
        fixture.reject(first)
        val second = fixture.deleteNote()
        assertEquals(mapOf("note" to null), fixture.state.optimistic)
        fixture.reject(first)
        assertEquals(mapOf("note" to null), fixture.state.optimistic)
        fixture.reject(second)
        assertTrue(fixture.state.optimistic.isEmpty())
    }

    @Test
    fun `an old shared rejection cannot revoke input in a different private document or after Clear`() {
        for (replacement in listOf(CanvasDocument("private"), CanvasDocument("shared", generation = 1, revision = 1))) {
            val fixture = RejectedIntentEditor()
            val stale = fixture.addNote("Old shared intention")
            fixture.editor.updateShared(fixture.shared.copy(document = replacement))
            fixture.addNote("New context intention")
            val pending = fixture.state.optimistic
            fixture.reject(stale)
            assertEquals(pending, fixture.state.optimistic)
        }
    }
}

private class RejectedIntentEditor {
    private val effects = mutableListOf<CanvasWorkspaceEffect>()
    val editor = CanvasEditorController(effects::add)
    val shared =
        CanvasWorkspaceSharedState(
            document =
                CanvasDocument(
                    "shared",
                    revision = 1,
                    elements = listOf(CanvasElement("note", "owner", CanvasBounds(0.0, 0.0, 100.0, 100.0), CanvasContent.Note("Accepted"))),
                ),
            userId = "owner",
            isConnected = true,
        )
    val state get() = editor.uiState.value

    init {
        editor.updateShared(shared)
    }

    fun addNote(text: String): CanvasWorkspaceEffect.Commit {
        editor.onUiEvent(CanvasWorkspaceUiEvent.Add(CanvasAddKind.NOTE))
        return save(text)
    }

    fun editNote(text: String): CanvasWorkspaceEffect.Commit {
        editor.onUiEvent(CanvasWorkspaceUiEvent.SelectElement("note"))
        editor.onUiEvent(CanvasWorkspaceUiEvent.EditSelectedText)
        return save(text)
    }

    fun deleteNote(): CanvasWorkspaceEffect.Commit {
        editor.onUiEvent(CanvasWorkspaceUiEvent.SelectElement("note"))
        editor.onUiEvent(CanvasWorkspaceUiEvent.EditSelection(CanvasEditAction.DELETE))
        return effects.filterIsInstance<CanvasWorkspaceEffect.Commit>().last { it.command is CanvasCommand.Delete }
    }

    fun reject(effect: CanvasWorkspaceEffect.Commit) {
        editor.reportError("Rejected", CanvasIntentRejection("operation", assertNotNull(effect.intentId), "shared", 0, "Rejected"))
    }

    private fun save(text: String): CanvasWorkspaceEffect.Commit {
        editor.onUiEvent(CanvasWorkspaceUiEvent.EditorTextChanged(text))
        editor.onUiEvent(CanvasWorkspaceUiEvent.SaveEditor)
        return effects.filterIsInstance<CanvasWorkspaceEffect.Commit>().last {
            it.command is CanvasCommand.Add || it.command is CanvasCommand.Update
        }
    }
}
