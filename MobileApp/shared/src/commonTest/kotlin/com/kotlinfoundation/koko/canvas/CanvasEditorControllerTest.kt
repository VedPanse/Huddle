package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplay
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasEditAction
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasExportScope
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPresenceUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTemplate
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasViewport
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanvasEditorControllerTest {
    @Test
    fun `leaving selection releases its reservations and ink color cannot recolor the old object`() {
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val editor = CanvasEditorController(effects::add)
        editor.updateShared(
            CanvasWorkspaceSharedState(
                document = CanvasDocument(revision = 1, elements = listOf(note())),
                userId = "host",
                isConnected = true,
            ),
        )
        editor.onUiEvent(CanvasWorkspaceUiEvent.SelectElement("note"))
        editor.onUiEvent(CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.DRAW))
        editor.onUiEvent(CanvasWorkspaceUiEvent.ColorSelected(0xFF93ACFF))
        assertEquals(emptySet(), editor.uiState.value.selection)
        assertEquals(CanvasPanel.NONE, editor.uiState.value.panel)
        assertEquals(
            listOf(CanvasCommand.ReleaseLease("note")),
            effects.filterIsInstance<CanvasWorkspaceEffect.Commit>().map { it.command },
        )
    }

    @Test
    fun `zoom preserves the world under its anchor and never submits a camera operation`() {
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val editor = CanvasEditorController(effects::add)
        val anchor = CanvasPoint(100.0, 220.0)
        val before =
            editor.uiState.value.viewport
                .worldAt(anchor)
        editor.onUiEvent(CanvasWorkspaceUiEvent.Navigate(zoomFactor = 2.0, anchor = anchor))
        val after =
            editor.uiState.value.viewport
                .worldAt(anchor)
        assertEquals(before.x, after.x, 0.00001)
        assertEquals(before.y, after.y, 0.00001)
        assertTrue(effects.none { it is CanvasWorkspaceEffect.Commit })
        editor.onUiEvent(CanvasWorkspaceUiEvent.Navigate(panX = 140.0, panY = -70.0))
        assertEquals(
            after.x - 100.0,
            editor.uiState.value.viewport
                .worldAt(anchor)
                .x,
            0.00001,
        )
        assertEquals(
            after.y + 50.0,
            editor.uiState.value.viewport
                .worldAt(anchor)
                .y,
            0.00001,
        )
    }

    @Test
    fun `live ink stays transient until one final accepted undoable stroke`() {
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val editor = CanvasEditorController(effects::add)
        editor.updateShared(CanvasWorkspaceSharedState(userId = "host", isConnected = true))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(20.0, 30.0)))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerMoved(CanvasPoint(120.0, 80.0)))
        assertTrue(effects.any { it is CanvasWorkspaceEffect.InkPreview && it.element != null })
        assertTrue(effects.none { it is CanvasWorkspaceEffect.Commit })
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        val command = assertIs<CanvasCommand.Add>(effects.filterIsInstance<CanvasWorkspaceEffect.Commit>().single().command)
        val ink = assertIs<CanvasContent.Ink>(command.element.content)
        assertEquals(CanvasPoint(20.0, 30.0), command.element.bounds.world(ink.points.first()))
        assertEquals(CanvasPoint(120.0, 80.0), command.element.bounds.world(ink.points.last()))
        assertNull(effects.filterIsInstance<CanvasWorkspaceEffect.InkPreview>().last().element)
        val host = CanvasHost("host")
        host.apply(CanvasOperation("stroke", 0, command), "host", 0)
        host.apply(CanvasOperation("undo", 0, CanvasCommand.Undo), "host", 0)
        assertTrue(host.document.elements.isEmpty())
    }

    @Test
    fun `navigation cancellation and resize cannot commit an unfinished stroke`() {
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val editor = CanvasEditorController(effects::add)
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(10.0, 10.0)))
        editor.onUiEvent(CanvasWorkspaceUiEvent.CancelGesture)
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(10.0, 10.0)))
        editor.onUiEvent(CanvasWorkspaceUiEvent.SizeChanged(390.0, 844.0))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        assertTrue(effects.none { it is CanvasWorkspaceEffect.Commit })
        assertNull(editor.uiState.value.draft)
        assertNull(effects.filterIsInstance<CanvasWorkspaceEffect.InkPreview>().last().element)
    }

    @Test
    fun `long gestures keep bounded live samples and preserve endpoints`() {
        var largest = 0
        var committed: CanvasElement? = null
        val editor =
            CanvasEditorController { effect ->
                if (effect is CanvasWorkspaceEffect.InkPreview) {
                    largest =
                        maxOf(largest, (effect.element?.content as? CanvasContent.Ink)?.points?.size ?: 0)
                }
                if (effect is CanvasWorkspaceEffect.Commit && effect.command is CanvasCommand.Add) committed = effect.command.element
            }
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(0.0, 0.0)))
        repeat(3000) { editor.onUiEvent(CanvasWorkspaceUiEvent.PointerMoved(CanvasPoint((it + 1) * 2.0, 20.0))) }
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        assertTrue(largest <= CanvasLimits.MAX_POINTS_PER_INK)
        val element = assertNotNull(committed)
        val ink = assertIs<CanvasContent.Ink>(element.content)
        assertEquals(CanvasPoint(0.0, 0.0), element.bounds.world(ink.points.first()))
        assertEquals(CanvasPoint(6000.0, 20.0), element.bounds.world(ink.points.last()))
    }

    @Test
    fun `selection move uses accepted versions and a canceled move never submits a transform`() {
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val editor = CanvasEditorController(effects::add)
        editor.updateShared(
            CanvasWorkspaceSharedState(
                document = CanvasDocument(revision = 3, elements = listOf(note())),
                userId = "host",
                isConnected = true,
            ),
        )
        editor.onUiEvent(CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.SELECT))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(150.0, 150.0)))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerMoved(CanvasPoint(190.0, 180.0)))
        editor.onUiEvent(CanvasWorkspaceUiEvent.CancelGesture)
        assertTrue(effects.filterIsInstance<CanvasWorkspaceEffect.Commit>().none { it.command is CanvasCommand.Transform })
        assertEquals(
            100.0,
            editor.uiState.value.elements
                .single()
                .bounds.x,
        )
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(150.0, 150.0)))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerMoved(CanvasPoint(190.0, 180.0)))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        val transform =
            assertIs<CanvasCommand.Transform>(
                effects
                    .filterIsInstance<CanvasWorkspaceEffect.Commit>()
                    .single {
                        it.command is CanvasCommand.Transform
                    }.command,
            )
        assertEquals(3L, transform.targets.single().version)
        assertEquals(40.0, transform.transform.translationX)
        assertEquals(30.0, transform.transform.translationY)
    }

    @Test
    fun `read only archive and another participant's lease reject edit intents`() {
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val editor = CanvasEditorController(effects::add)
        val shared =
            CanvasWorkspaceSharedState(
                document = CanvasDocument(revision = 3, elements = listOf(note())),
                userId = "host",
                isConnected = true,
                readOnly = true,
            )
        editor.updateShared(shared)
        editor.onUiEvent(CanvasWorkspaceUiEvent.Add(CanvasAddKind.DICE))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(1.0, 1.0)))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        assertTrue(effects.none { it is CanvasWorkspaceEffect.Commit })
        editor.updateShared(shared.copy(readOnly = false, leases = mapOf("note" to "guest")))
        editor.onUiEvent(CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.SELECT))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(150.0, 150.0)))
        editor.onUiEvent(CanvasWorkspaceUiEvent.EditSelection(CanvasEditAction.DELETE))
        assertTrue(effects.none { it is CanvasWorkspaceEffect.Commit })
    }

    @Test
    fun `following is local and a deliberate navigation releases it`() {
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val editor = CanvasEditorController(effects::add)
        val presence = CanvasPresenceUiState("guest", viewport = CanvasBounds(100.0, 200.0, 400.0, 300.0))
        editor.updateShared(CanvasWorkspaceSharedState(presence = listOf(presence)))
        editor.onUiEvent(CanvasWorkspaceUiEvent.FollowPerson("guest"))
        assertEquals("guest", editor.uiState.value.followPersonId)
        assertEquals(presence.viewport?.center, editor.uiState.value.viewport.center)
        editor.onUiEvent(CanvasWorkspaceUiEvent.Navigate(panX = 10.0))
        assertNull(editor.uiState.value.followPersonId)
        assertTrue(effects.none { it is CanvasWorkspaceEffect.Commit })
    }

    @Test
    fun `game watch does not join and only current artist emits game ink`() {
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val editor = CanvasEditorController(effects::add)
        val game = CanvasGameUiState("table", artistId = "guest", isStarted = true)
        val shared = CanvasWorkspaceSharedState(userId = "host", games = listOf(game), isConnected = true)
        editor.updateShared(shared)
        editor.onUiEvent(CanvasWorkspaceUiEvent.FocusGame("table"))
        assertTrue(effects.none { it is CanvasWorkspaceEffect.Game })
        assertFalse(editor.uiState.value.canEdit)
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(0.0, 0.0)))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        assertTrue(effects.none { it is CanvasWorkspaceEffect.Commit || it is CanvasWorkspaceEffect.Game })
        editor.updateShared(shared.copy(games = listOf(game.copy(artistId = "host"))))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(0.0, 0.0)))
        assertEquals("table", effects.filterIsInstance<CanvasWorkspaceEffect.InkPreview>().last().gameId)
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        assertEquals(1, effects.filterIsInstance<CanvasWorkspaceEffect.Game>().size)
        assertTrue(effects.none { it is CanvasWorkspaceEffect.Commit })
    }

    @Test
    fun `starter ideas template submits real editable frame and notes with unique identities`() {
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val editor = CanvasEditorController(effects::add)
        editor.onUiEvent(CanvasWorkspaceUiEvent.AddTemplate(CanvasTemplate.IDEAS, "Ideas", "A thought"))
        val elements = effects.filterIsInstance<CanvasWorkspaceEffect.Commit>().map { assertIs<CanvasCommand.Add>(it.command).element }
        assertEquals(4, elements.size)
        assertEquals(4, elements.map { it.id }.distinct().size)
        assertEquals(3, elements.count { it.content is CanvasContent.Note })
        assertEquals(1, elements.count { it.content is CanvasContent.Frame })
        assertEquals(
            elements.map { it.id }.toSet(),
            editor.uiState.value.elements
                .map { it.id }
                .toSet(),
        )
    }

    @Test
    fun `portrait and desktop camera transformations preserve world geometry`() {
        val world = CanvasPoint(200.0, -80.0)
        listOf(CanvasViewport(width = 390.0, height = 844.0), CanvasViewport(width = 1600.0, height = 900.0)).forEach { camera ->
            assertEquals(world.x, camera.worldAt(camera.screenAt(world)).x, 0.00001)
            assertEquals(world.y, camera.worldAt(camera.screenAt(world)).y, 0.00001)
        }
    }

    @Test
    fun `replay scrubbing is read only exports its visible frame and returns to canonical content`() {
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val editor = CanvasEditorController(effects::add)
        val current = CanvasDocument(revision = 3, elements = listOf(note()))
        val replay = CanvasReplay(CanvasDocument()).append(current)
        editor.updateShared(CanvasWorkspaceSharedState(document = current, replay = replay))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.REPLAY))
        assertFalse(editor.uiState.value.canEdit)
        editor.onUiEvent(CanvasWorkspaceUiEvent.ReplayPositionChanged(0))
        assertTrue(
            editor.uiState.value.document.elements
                .isEmpty(),
        )
        editor.onUiEvent(CanvasWorkspaceUiEvent.Add(CanvasAddKind.DICE))
        assertTrue(effects.none { it is CanvasWorkspaceEffect.Commit })
        editor.onUiEvent(CanvasWorkspaceUiEvent.Export(CanvasExportScope.ALL))
        assertEquals(
            0L,
            effects
                .filterIsInstance<CanvasWorkspaceEffect.Export>()
                .single()
                .document
                ?.revision,
        )
        editor.onUiEvent(CanvasWorkspaceUiEvent.ReplayPositionChanged(null))
        assertEquals(current, editor.uiState.value.document)
        assertEquals(current, editor.uiState.value.shared.document)
        assertTrue(editor.uiState.value.canEdit)
    }

    @Test
    fun `clear requires a current host confirmation and cancel never submits a clear`() {
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val editor = CanvasEditorController(effects::add)
        editor.onUiEvent(CanvasWorkspaceUiEvent.RequestClear)
        assertFalse(editor.uiState.value.clearRequested)
        editor.onUiEvent(CanvasWorkspaceUiEvent.ConfirmClear)
        assertTrue(effects.none { it is CanvasWorkspaceEffect.Commit })
        editor.updateShared(CanvasWorkspaceSharedState(isHost = true))
        editor.onUiEvent(CanvasWorkspaceUiEvent.RequestClear)
        assertTrue(editor.uiState.value.clearRequested)
        editor.onUiEvent(CanvasWorkspaceUiEvent.DismissClear)
        assertTrue(effects.none { it is CanvasWorkspaceEffect.Commit })
        editor.onUiEvent(CanvasWorkspaceUiEvent.RequestClear)
        editor.onUiEvent(CanvasWorkspaceUiEvent.ConfirmClear)
        assertEquals(CanvasCommand.Clear, effects.filterIsInstance<CanvasWorkspaceEffect.Commit>().single().command)
        assertFalse(editor.uiState.value.clearRequested)
    }

    @Test
    fun `switching documents exits replay and clears stale editor focus`() {
        val editor = CanvasEditorController()
        val current = CanvasDocument(revision = 3, elements = listOf(note()))
        editor.updateShared(CanvasWorkspaceSharedState(document = current, replay = CanvasReplay(CanvasDocument()).append(current)))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.REPLAY))
        editor.onUiEvent(CanvasWorkspaceUiEvent.ReplayPositionChanged(0))
        assertFalse(editor.uiState.value.canEdit)
        editor.updateShared(CanvasWorkspaceSharedState(document = CanvasDocument(id = "private-new"), isHost = true))
        assertNull(editor.uiState.value.replayIndex)
        assertNull(editor.uiState.value.editor)
        assertNull(editor.uiState.value.galleryRoundIndex)
        assertTrue(
            editor.uiState.value.selection
                .isEmpty(),
        )
        assertTrue(editor.uiState.value.canEdit)
    }

    private fun note() =
        CanvasElement("note", "host", CanvasBounds(100.0, 100.0, 100.0, 100.0), CanvasContent.Note("Keep this"), version = 3)
}
