package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasIntentRejection
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoAdjustments
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoFilter
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplay
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasExportScope
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPngRenderer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Verifies the real click-to-worker boundary rather than painting a manually adjusted document. */
class CanvasPhotoExportSnapshotTest {
    @Test
    fun `a finished preset is captured before its host echo without replacing the source asset`() {
        val fixture = PhotoExportFixture()
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoFilterSelected(CanvasPhotoFilter.MONO))
        assertEquals(CanvasPhotoFilter.ORIGINAL, exportedPhoto(fixture.editor.uiState.value.document).adjustments.filter)
        val effect = fixture.export()
        val photo = exportedPhoto(assertNotNull(effect.document))
        assertEquals(CanvasPhotoFilter.MONO, photo.adjustments.filter)
        assertEquals("original-asset", photo.assetId)
        assertEquals(1, fixture.commands.filterIsInstance<CanvasCommand.Update>().size)
    }

    @Test
    fun `releasing a slider freezes its completed adjustments before canonical delivery`() {
        val fixture = PhotoExportFixture()
        val adjustments = CanvasPhotoAdjustments(brightness = 0.3, contrast = 1.2, saturation = 0.8, warmth = -0.2)
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoAdjustmentsPreviewed(adjustments))
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoAdjustmentFinished)
        assertEquals(CanvasPhotoAdjustments(), exportedPhoto(fixture.editor.uiState.value.document).adjustments)
        val snapshot = assertNotNull(fixture.export().document)
        assertEquals(adjustments, exportedPhoto(snapshot).adjustments)
        assertNull(fixture.editor.uiState.value.photoPreview)
        assertEquals(1, fixture.commands.filterIsInstance<CanvasCommand.Update>().size)
    }

    @Test
    fun `an export clicked before private queued commits run retains the completed view through later undo`() {
        val fixture = PhotoExportFixture()
        val host = CanvasHost("host", fixture.shared.document)
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoFilterSelected(CanvasPhotoFilter.SEPIA))
        val snapshot = assertNotNull(fixture.export().document)
        assertEquals(CanvasPhotoFilter.ORIGINAL, exportedPhoto(host.document).adjustments.filter)
        fixture.commands.forEachIndexed { index, command ->
            host.apply(CanvasOperation("queued-$index", 0, command), "host", 0)
        }
        fixture.editor.updateShared(fixture.shared.copy(document = host.document))
        assertEquals(CanvasPhotoFilter.SEPIA, exportedPhoto(host.document).adjustments.filter)
        host.apply(CanvasOperation("undo-private", 0, CanvasCommand.Undo), "host", 0)
        fixture.editor.updateShared(fixture.shared.copy(document = host.document))
        assertEquals(CanvasPhotoFilter.ORIGINAL, exportedPhoto(fixture.editor.uiState.value.document).adjustments.filter)
        assertEquals(CanvasPhotoFilter.SEPIA, exportedPhoto(snapshot).adjustments.filter)
    }

    @Test
    fun `an unfinished slider preview is cancelled and never enters an export snapshot`() {
        val fixture = PhotoExportFixture()
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoAdjustmentsPreviewed(CanvasPhotoAdjustments(brightness = 0.7)))
        assertEquals(
            0.7,
            fixture.editor.uiState.value.selectedPhotoAdjustments
                ?.brightness,
        )
        val snapshot = assertNotNull(fixture.export().document)
        assertEquals(CanvasPhotoAdjustments(), exportedPhoto(snapshot).adjustments)
        assertNull(fixture.editor.uiState.value.photoPreview)
        assertTrue(fixture.commands.filterIsInstance<CanvasCommand.Update>().isEmpty())
        assertEquals(1, fixture.commands.filterIsInstance<CanvasCommand.ReleaseLease>().size)
    }

    @Test
    fun `cancelling an unfinished slider for export retains the previously completed optimistic preset`() {
        val fixture = PhotoExportFixture()
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoFilterSelected(CanvasPhotoFilter.MONO))
        fixture.editor.onUiEvent(
            CanvasWorkspaceUiEvent.PhotoAdjustmentsPreviewed(
                CanvasPhotoAdjustments(brightness = 0.7, filter = CanvasPhotoFilter.MONO),
            ),
        )
        val snapshot = assertNotNull(fixture.export().document)
        assertEquals(CanvasPhotoAdjustments(filter = CanvasPhotoFilter.MONO), exportedPhoto(snapshot).adjustments)
        assertEquals(1, fixture.commands.filterIsInstance<CanvasCommand.Update>().size)
        assertNull(fixture.editor.uiState.value.photoPreview)
    }

    @Test
    fun `later presets and accepted changes cannot mutate the snapshot captured at the first click`() {
        val fixture = PhotoExportFixture()
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoFilterSelected(CanvasPhotoFilter.MONO))
        val first = assertNotNull(fixture.export().document)
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.PHOTO))
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoFilterSelected(CanvasPhotoFilter.WARM))
        val second = assertNotNull(fixture.export().document)
        assertEquals(CanvasPhotoFilter.MONO, exportedPhoto(first).adjustments.filter)
        assertEquals(CanvasPhotoFilter.WARM, exportedPhoto(second).adjustments.filter)
        val accepted = second.copy(revision = 8)
        fixture.editor.updateShared(fixture.shared.copy(document = accepted))
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.Navigate(panX = 100.0, zoomFactor = 1.5))
        assertEquals(CanvasPhotoFilter.MONO, exportedPhoto(first).adjustments.filter)
        assertEquals(3L, first.revision)
        assertEquals(setOf("photo", "note"), first.elements.map { it.id }.toSet())
    }

    @Test
    fun `selection viewport and renderer remain the clicked export's independent scope`() {
        val fixture = PhotoExportFixture()
        val renderer: CanvasPngRenderer = { _, _, _, _ -> byteArrayOf(1) }
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.RendererReady(renderer))
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoFilterSelected(CanvasPhotoFilter.VIVID))
        val viewport = fixture.editor.uiState.value.viewport.bounds
        val effect = fixture.export(CanvasExportScope.SELECTION)
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.SelectElement("note"))
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.Navigate(panX = 200.0))
        assertEquals(CanvasExportScope.SELECTION, effect.scope)
        assertEquals(setOf("photo"), effect.selection)
        assertEquals(viewport, effect.viewport)
        assertSame(renderer, effect.renderer)
        assertEquals(CanvasPhotoFilter.VIVID, exportedPhoto(assertNotNull(effect.document)).adjustments.filter)
    }

    @Test
    fun `replay export uses the selected historical frame and excludes pending current edits`() {
        val fixture = PhotoExportFixture()
        val base = fixture.shared.document
        val changed =
            base.copy(
                revision = 4,
                elements =
                    base.elements.map {
                        if (it.id == "photo") {
                            it.copy(
                                content =
                                    CanvasContent.Photo(
                                        "original-asset",
                                        adjustments =
                                            CanvasPhotoAdjustments(
                                                filter = CanvasPhotoFilter.MONO,
                                            ),
                                    ),
                                version = 4,
                            )
                        } else {
                            it
                        }
                    },
            )
        fixture.editor.updateShared(fixture.shared.copy(document = changed, replay = CanvasReplay(base).append(changed)))
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoFilterSelected(CanvasPhotoFilter.WARM))
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.REPLAY))
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.ReplayPositionChanged(0))
        val snapshot = assertNotNull(fixture.export().document)
        assertEquals(base, snapshot)
        assertEquals(CanvasPhotoFilter.ORIGINAL, exportedPhoto(snapshot).adjustments.filter)
    }

    @Test
    fun `a focused game exports its visible drawing document without the shared board or private clue`() {
        val fixture = PhotoExportFixture()
        val ink =
            CanvasElement(
                "game-ink",
                "host",
                CanvasBounds(0.0, 0.0, 100.0, 100.0),
                CanvasContent.Ink(listOf(CanvasPoint(0.0, 0.0), CanvasPoint(1.0, 1.0)), 0xFFA9F4C5, 3.0),
                version = 1,
            )
        val drawing = CanvasDocument("game-drawing", revision = 1, elements = listOf(ink))
        val game = CanvasGameUiState("game", document = drawing, artistId = "host", secretWord = "PRIVATE", isStarted = true)
        fixture.editor.updateShared(fixture.shared.copy(games = listOf(game)))
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.FocusGame("game"))
        val snapshot = assertNotNull(fixture.export().document)
        assertEquals(drawing, snapshot)
        assertEquals(listOf("game-ink"), snapshot.elements.map { it.id })
    }

    @Test
    fun `an over-budget optimistic union reports export preparation failure without discarding pending edits`() {
        val fixture = CrowdedExportFixture()
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.Export(CanvasExportScope.ALL))
        assertNotNull(fixture.editor.uiState.value.error)
        assertTrue(fixture.effects.none { it is CanvasWorkspaceEffect.Export })
        assertEquals(CanvasLimits.MAX_ELEMENTS + 1, fixture.editor.uiState.value.elements.size)
        assertEquals(fixture.canonical, fixture.editor.uiState.value.document)
    }

    @Test
    fun `a private draft cannot emit an invalid over-budget snapshot during concurrent acceptance`() {
        val fixture = CrowdedExportFixture()
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.SavePrivateDraft)
        assertNotNull(fixture.editor.uiState.value.error)
        assertTrue(fixture.effects.none { it is CanvasWorkspaceEffect.SavePrivateDraft })
        assertEquals(CanvasLimits.MAX_ELEMENTS + 1, fixture.editor.uiState.value.elements.size)
        assertEquals(fixture.canonical, fixture.editor.uiState.value.document)
    }

    @Test
    fun `export and private save recover after the host rejects a competing pending addition`() {
        val fixture = CrowdedExportFixture()
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.Export(CanvasExportScope.ALL))
        val host = CanvasHost("host", fixture.canonical)
        val rejection =
            assertFailsWith<IllegalArgumentException> {
                host.apply(CanvasOperation("pending-add", 0, fixture.pending), "host", 0)
            }
        val intent = fixture.effects.filterIsInstance<CanvasWorkspaceEffect.Commit>().single { it.command == fixture.pending }
        fixture.editor.reportError(
            rejection.message,
            CanvasIntentRejection(
                "pending-add",
                assertNotNull(intent.intentId),
                fixture.canonical.id,
                fixture.canonical.generation,
                assertNotNull(rejection.message),
            ),
        )
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.DismissError)
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.Export(CanvasExportScope.ALL))
        fixture.editor.onUiEvent(CanvasWorkspaceUiEvent.SavePrivateDraft)
        assertNull(fixture.editor.uiState.value.error)
        assertEquals(
            fixture.canonical,
            fixture.effects
                .filterIsInstance<CanvasWorkspaceEffect.Export>()
                .single()
                .document,
        )
        assertEquals(
            fixture.canonical,
            fixture.effects
                .filterIsInstance<CanvasWorkspaceEffect.SavePrivateDraft>()
                .single()
                .document,
        )
    }

    @Test
    fun `an optimistic photo retained after a concurrent deletion cannot overflow the export asset budget`() {
        val initial = CanvasDocument("photos", revision = 3, elements = List(CanvasLimits.MAX_ASSETS - 1, ::exportBudgetPhoto))
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val shared = CanvasWorkspaceSharedState(document = initial, userId = "host", isConnected = true)
        val editor = CanvasEditorController(effects::add)
        editor.updateShared(shared)
        editor.onUiEvent(CanvasWorkspaceUiEvent.SelectElement("photo-0"))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PhotoFilterSelected(CanvasPhotoFilter.MONO))
        val canonical =
            initial.copy(
                revision = 6,
                elements =
                    initial.elements.drop(1) +
                        listOf(
                            exportBudgetPhoto(CanvasLimits.MAX_ASSETS),
                            exportBudgetPhoto(CanvasLimits.MAX_ASSETS + 1),
                        ),
            )
        editor.updateShared(shared.copy(document = canonical))
        assertEquals(CanvasLimits.MAX_ASSETS, canonical.assetIds.size)
        assertEquals(CanvasLimits.MAX_ASSETS + 1, editor.uiState.value.elements.size)
        editor.onUiEvent(CanvasWorkspaceUiEvent.Export(CanvasExportScope.ALL))
        assertTrue(effects.none { it is CanvasWorkspaceEffect.Export })
        assertTrue(
            editor.uiState.value.error
                ?.contains(CanvasLimits.MAX_ASSETS.toString()) == true,
        )
    }
}

private class PhotoExportFixture {
    private val photo =
        CanvasElement(
            "photo",
            "host",
            CanvasBounds(100.0, 100.0, 320.0, 200.0),
            CanvasContent.Photo("original-asset"),
            version = 3,
        )
    private val note =
        CanvasElement(
            "note",
            "host",
            CanvasBounds(500.0, 100.0, 200.0, 100.0),
            CanvasContent.Note("Other object"),
            zIndex = 1,
        )
    val shared =
        CanvasWorkspaceSharedState(
            document = CanvasDocument("shared", revision = 3, elements = listOf(photo, note)),
            userId = "host",
            isConnected = true,
        )
    val effects = mutableListOf<CanvasWorkspaceEffect>()
    val editor =
        CanvasEditorController(effects::add).apply {
            updateShared(shared)
            onUiEvent(CanvasWorkspaceUiEvent.SelectElement("photo"))
            onUiEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.PHOTO))
        }
    val commands: List<CanvasCommand> get() = effects.filterIsInstance<CanvasWorkspaceEffect.Commit>().map { it.command }

    fun export(scope: CanvasExportScope = CanvasExportScope.ALL): CanvasWorkspaceEffect.Export {
        editor.onUiEvent(CanvasWorkspaceUiEvent.Export(scope))
        return effects.filterIsInstance<CanvasWorkspaceEffect.Export>().last()
    }
}

private fun exportedPhoto(document: CanvasDocument): CanvasContent.Photo =
    document.elements.first { it.id == "photo" }.content as CanvasContent.Photo

/** Delays a local Add while an admitted peer fills the final accepted object slot. */
private class CrowdedExportFixture {
    val effects = mutableListOf<CanvasWorkspaceEffect>()
    val editor = CanvasEditorController(effects::add)
    val canonical: CanvasDocument
    val pending: CanvasCommand.Add

    init {
        val initial =
            CanvasDocument(
                "crowded",
                revision = 10,
                elements =
                    List(CanvasLimits.MAX_ELEMENTS - 1) { index ->
                        CanvasElement(
                            "note-$index",
                            "host",
                            CanvasBounds(0.0, 0.0, 100.0, 100.0),
                            CanvasContent.Note("Existing $index"),
                            version = 1,
                        )
                    },
            )
        val shared = CanvasWorkspaceSharedState(document = initial, userId = "host", isConnected = true)
        editor.updateShared(shared)
        editor.onUiEvent(CanvasWorkspaceUiEvent.Add(CanvasAddKind.NOTE))
        editor.onUiEvent(CanvasWorkspaceUiEvent.EditorTextChanged("Local pending note"))
        editor.onUiEvent(CanvasWorkspaceUiEvent.SaveEditor)
        pending =
            effects
                .filterIsInstance<CanvasWorkspaceEffect.Commit>()
                .map { it.command }
                .filterIsInstance<CanvasCommand.Add>()
                .single()
        val foreign = CanvasElement("foreign", "peer", CanvasBounds(0.0, 0.0, 100.0, 100.0), CanvasContent.Note("Peer"), version = 1)
        canonical = initial.copy(revision = 11, elements = initial.elements + foreign)
        editor.updateShared(shared.copy(document = canonical))
        check(editor.uiState.value.elements.size == CanvasLimits.MAX_ELEMENTS + 1)
    }
}

private fun exportBudgetPhoto(index: Int): CanvasElement =
    CanvasElement("photo-$index", "host", CanvasBounds(0.0, 0.0, 100.0, 100.0), CanvasContent.Photo("asset-$index"), version = 3)
