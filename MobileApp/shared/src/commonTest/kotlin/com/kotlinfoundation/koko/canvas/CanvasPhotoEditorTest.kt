package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoAdjustments
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoFilter
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanvasPhotoEditorTest {
    @Test
    fun `dragging previews locally and releases one undoable update with the original asset`() {
        val fixture = PhotoEditorFixture()
        fixture.preview(0.1)
        fixture.preview(0.2)
        fixture.preview(0.35)
        assertTrue(fixture.updates.isEmpty())
        assertEquals(
            0.35,
            fixture.editor.uiState.value.selectedPhotoAdjustments
                ?.brightness,
        )
        assertEquals(
            CanvasPhotoAdjustments(),
            assertIs<CanvasContent.Photo>(
                fixture.editor.uiState.value.elements
                    .single()
                    .content,
            ).adjustments,
        )
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoAdjustmentFinished)
        val update = fixture.updates.single()
        assertEquals(3L, update.expectedVersion)
        val photo = assertIs<CanvasContent.Photo>(update.element.content)
        assertEquals("asset", photo.assetId)
        assertEquals(0.35, photo.adjustments.brightness)
        assertNull(fixture.editor.uiState.value.photoPreview)
        assertEquals(1, fixture.commands.filterIsInstance<CanvasCommand.AcquireLease>().size)
        assertEquals(1, fixture.commands.filterIsInstance<CanvasCommand.ReleaseLease>().size)

        val host = CanvasHost("host", fixture.shared.document)
        fixture.commands.forEachIndexed { index, command -> host.apply(CanvasOperation("photo-$index", 0, command), "host", 0) }
        host.apply(CanvasOperation("undo-photo", 0, CanvasCommand.Undo), "host", 0)
        assertEquals(
            CanvasPhotoAdjustments(),
            assertIs<CanvasContent.Photo>(
                host.document.elements
                    .single()
                    .content,
            ).adjustments,
        )
        host.apply(CanvasOperation("redo-photo", 0, CanvasCommand.Redo), "host", 0)
        assertEquals(
            photo,
            host.document.elements
                .single()
                .content,
        )
    }

    @Test
    fun `a private slider preview is discarded before saving or leaving`() {
        val fixture = PhotoEditorFixture()
        fixture.preview(0.4)
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.SavePrivateDraft)
        val saved = fixture.effects.filterIsInstance<CanvasWorkspaceEffect.SavePrivateDraft>().single()
        assertEquals(
            CanvasPhotoAdjustments(),
            assertIs<CanvasContent.Photo>(
                saved.document.elements
                    .single()
                    .content,
            ).adjustments,
        )
        assertNull(fixture.editor.uiState.value.photoPreview)
        assertTrue(fixture.updates.isEmpty())
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.PHOTO))
        fixture.preview(0.7)
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.Leave)
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoAdjustmentFinished)
        assertNull(fixture.editor.uiState.value.photoPreview)
        assertTrue(fixture.updates.isEmpty())
    }

    @Test
    fun `peer changes invalidate a draft instead of overwriting their accepted photo`() {
        val fixture = PhotoEditorFixture()
        fixture.preview(0.4)
        val changed =
            fixture.photo.copy(
                version = 4,
                content = CanvasContent.Photo("asset", adjustments = CanvasPhotoAdjustments(contrast = 1.5)),
            )
        fixture.editor.updateShared(fixture.shared.copy(document = fixture.shared.document.copy(revision = 4, elements = listOf(changed))))
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoAdjustmentFinished)
        assertNull(fixture.editor.uiState.value.photoPreview)
        assertEquals(
            1.5,
            fixture.editor.uiState.value.selectedPhotoAdjustments
                ?.contrast,
        )
        assertTrue(fixture.updates.isEmpty())
    }

    @Test
    fun `a peer revision cannot hide behind an optimistic preset with the same version`() {
        val fixture = PhotoEditorFixture()
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoFilterSelected(CanvasPhotoFilter.WARM))
        fixture.preview(0.2)
        assertNotNull(fixture.editor.uiState.value.photoPreview)
        val peer =
            fixture.photo.copy(
                version = 4,
                content = CanvasContent.Photo("asset", adjustments = CanvasPhotoAdjustments(filter = CanvasPhotoFilter.MONO)),
            )
        fixture.editor.updateShared(fixture.shared.copy(document = fixture.shared.document.copy(revision = 4, elements = listOf(peer))))
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoAdjustmentFinished)
        assertNull(fixture.editor.uiState.value.photoPreview)
        assertEquals(CanvasPanel.NONE, fixture.editor.uiState.value.panel)
        assertEquals(1, fixture.updates.size)
    }

    @Test
    fun `an accepted echo of the pending preset preserves the next slider draft`() {
        val fixture = PhotoEditorFixture()
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoFilterSelected(CanvasPhotoFilter.WARM))
        val echo =
            fixture.updates
                .single()
                .element
                .copy(version = 4)
        fixture.preview(0.2)
        fixture.editor.updateShared(fixture.shared.copy(document = fixture.shared.document.copy(revision = 4, elements = listOf(echo))))
        assertNotNull(fixture.editor.uiState.value.photoPreview)
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoAdjustmentFinished)
        assertEquals(2, fixture.updates.size)
        assertEquals(4L, fixture.updates.last().expectedVersion)
        assertEquals(
            CanvasPhotoFilter.WARM,
            assertIs<CanvasContent.Photo>(
                fixture.updates
                    .last()
                    .element.content,
            ).adjustments.filter,
        )
    }

    @Test
    fun `disconnection readonly ownership and document changes discard unfinished adjustments`() {
        val base = PhotoEditorFixture().shared
        val changedStates =
            listOf(
                base.copy(isConnected = false),
                base.copy(readOnly = true),
                base.copy(userId = "someone-else"),
                base.copy(leases = mapOf("photo" to "peer")),
                base.copy(document = base.document.copy(id = "another-document")),
                base.copy(document = base.document.copy(generation = 1)),
                base.copy(document = base.document.copy(elements = emptyList())),
            )
        changedStates.forEach { next ->
            val fixture = PhotoEditorFixture()
            fixture.preview(0.5)
            fixture.editor.updateShared(next)
            fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoAdjustmentFinished)
            assertNull(fixture.editor.uiState.value.photoPreview)
            assertTrue(fixture.updates.isEmpty())
        }
    }

    @Test
    fun `presets and reset each create one edit and readonly photos reject both`() {
        val fixture = PhotoEditorFixture()
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoFilterSelected(CanvasPhotoFilter.SEPIA))
        assertEquals(1, fixture.updates.size)
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.ResetPhotoAdjustments)
        assertEquals(2, fixture.updates.size)
        assertEquals(
            CanvasPhotoAdjustments(),
            assertIs<CanvasContent.Photo>(
                fixture.updates
                    .last()
                    .element.content,
            ).adjustments,
        )
        fixture.editor.updateShared(fixture.shared.copy(readOnly = true))
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoFilterSelected(CanvasPhotoFilter.MONO))
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.ResetPhotoAdjustments)
        fixture.preview(0.3)
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoAdjustmentFinished)
        assertEquals(2, fixture.updates.size)
        assertNull(fixture.editor.uiState.value.photoPreview)
    }
}

private class PhotoEditorFixture {
    val photo = CanvasElement("photo", "host", CanvasBounds(100.0, 100.0, 320.0, 200.0), CanvasContent.Photo("asset"), version = 3)
    val effects = mutableListOf<CanvasWorkspaceEffect>()
    val shared =
        CanvasWorkspaceSharedState(document = CanvasDocument(revision = 3, elements = listOf(photo)), userId = "host", isConnected = true)
    val editor =
        CanvasEditorController(effects::add).apply {
            updateShared(shared)
            onUiEvent(CanvasWorkspaceUiEvent.SelectElement("photo"))
            onUiEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.PHOTO))
        }
    val commands: List<CanvasCommand> get() = effects.filterIsInstance<CanvasWorkspaceEffect.Commit>().map { it.command }
    val updates: List<CanvasCommand.Update> get() = commands.filterIsInstance<CanvasCommand.Update>()

    fun preview(brightness: Double) {
        editor.onUiEvent(
            CanvasWorkspaceUiEvent.PhotoAdjustmentsPreviewed(
                requireNotNull(editor.uiState.value.selectedPhotoAdjustments).copy(brightness = brightness),
            ),
        )
    }
}
