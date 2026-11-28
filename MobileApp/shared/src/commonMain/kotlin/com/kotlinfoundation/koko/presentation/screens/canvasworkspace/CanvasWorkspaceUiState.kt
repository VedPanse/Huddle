package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplay
import com.kotlinfoundation.koko.domain.model.canvas.CanvasShapeKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidgetAction
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessRoundGallery
import kotlin.math.max

/** Private camera measured in logical pixels. It never enters a shared operation. */
data class CanvasViewport(
    val center: CanvasPoint = CanvasPoint(512.0, 384.0),
    val zoom: Double = 0.7,
    val width: Double = 1000.0,
    val height: Double = 700.0,
) {
    fun worldAt(point: CanvasPoint): CanvasPoint = CanvasPoint(
        (center.x + (point.x - width / 2) / zoom).coerceIn(-900_000.0, 900_000.0),
        (center.y + (point.y - height / 2) / zoom).coerceIn(-900_000.0, 900_000.0),
    )
    fun screenAt(point: CanvasPoint): CanvasPoint = CanvasPoint((point.x - center.x) * zoom + width / 2, (point.y - center.y) * zoom + height / 2)
    val bounds: CanvasBounds get() = CanvasBounds(center.x - width / zoom / 2, center.y - height / zoom / 2, max(1.0, width / zoom), max(1.0, height / zoom))
}

data class CanvasPersonUiState(val id: String, val name: String, val orbColor: OrbColor = OrbColor.EMERALD, val photoBytes: List<Byte> = emptyList())
data class CanvasPresenceUiState(val personId: String, val cursor: CanvasPoint? = null, val viewport: CanvasBounds? = null, val editingElementId: String? = null)
data class CanvasGameScoreUiState(val personId: String, val name: String, val score: Int = 0)

/** Already redacted by the host for this participant; secretWord must never be inferred here. */
data class CanvasGameUiState(
    val id: String,
    val title: String = "Draw & guess",
    val document: CanvasDocument = CanvasDocument(id = "game"),
    val previews: List<CanvasElement> = emptyList(),
    val artistId: String? = null,
    val secretWord: String? = null,
    val turn: Int = 0,
    val deadlineEpochMillis: Long? = null,
    val scores: List<CanvasGameScoreUiState> = emptyList(),
    val guessedPersonIds: Set<String> = emptySet(),
    val isStarted: Boolean = false,
    val isFinished: Boolean = false,
    val gallery: List<DrawGuessRoundGallery> = emptyList(),
    val joinedPersonIds: Set<String> = emptySet(),
    val guesses: List<String> = emptyList(),
    val lastRevealedWord: String? = null,
    val canStart: Boolean = false,
    val canAdvance: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
)

data class CanvasWorkspaceSharedState(
    val document: CanvasDocument = CanvasDocument(),
    val userId: String = "local",
    val people: List<CanvasPersonUiState> = emptyList(),
    val assets: Map<String, ByteArray> = emptyMap(),
    val presence: List<CanvasPresenceUiState> = emptyList(),
    val previews: List<CanvasElement> = emptyList(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isConnected: Boolean = false,
    val isHost: Boolean = false,
    val readOnly: Boolean = false,
    val leases: Map<String, String> = emptyMap(),
    val games: List<CanvasGameUiState> = emptyList(),
    val canStartGame: Boolean = false,
    val replay: CanvasReplay? = null,
)

enum class CanvasTool { DRAW, SELECT, HAND, ERASER, HIGHLIGHTER }
enum class CanvasPanel { NONE, DRAW, ADD, PEOPLE, EXPORT, MORE, REPLAY }
enum class CanvasAddKind { TEXT, NOTE, PHOTO, FILE, RECTANGLE, ELLIPSE, LINE, ARROW, FRAME, VOTE, TIMER, DICE, STICKER, DRAW_GUESS }
enum class CanvasTemplate { DRAWING, PHOTO_ANNOTATION, IDEAS }
enum class CanvasExportScope { VIEWPORT, SELECTION, ALL }
enum class CanvasEditAction { DUPLICATE, DELETE, GROUP, UNGROUP, FRONT, BACK, ROTATE_LEFT, ROTATE_RIGHT, GROW, SHRINK, CROP_SQUARE, CROP_RESET }

data class CanvasTextEditor(val kind: CanvasAddKind, val text: String = "", val elementId: String? = null)

data class CanvasWorkspaceUiState(
    val shared: CanvasWorkspaceSharedState = CanvasWorkspaceSharedState(),
    val viewport: CanvasViewport = CanvasViewport(),
    val tool: CanvasTool = CanvasTool.DRAW,
    val panel: CanvasPanel = CanvasPanel.NONE,
    val colorArgb: Long = 0xFFA9F4C5,
    val strokeWidth: Double = 3.0,
    val selection: Set<String> = emptySet(),
    val draft: CanvasElement? = null,
    val optimistic: Map<String, CanvasElement?> = emptyMap(),
    val selectionBox: CanvasBounds? = null,
    val editor: CanvasTextEditor? = null,
    val followPersonId: String? = null,
    val activeGameId: String? = null,
    val galleryRoundIndex: Int? = null,
    val replayIndex: Int? = null,
    val guess: String = "",
    val spacePressed: Boolean = false,
    val error: String? = null,
    val clearRequested: Boolean = false,
) {
    val activeGame: CanvasGameUiState? get() = shared.games.firstOrNull { it.id == activeGameId }
    val document: CanvasDocument get() = replayIndex?.let { index -> shared.replay?.let { it.frame(index.coerceIn(0, it.frameCount - 1)) } } ?: activeGame?.document ?: shared.document
    val elements: List<CanvasElement> get() = if (replayIndex != null) document.elements.sortedBy { it.zIndex } else (document.elements.filterNot { optimistic.containsKey(it.id) } + optimistic.values.filterNotNull()).sortedBy { it.zIndex }
    val selectedElements: List<CanvasElement> get() = elements.filter { it.id in selection }
    val canUndo: Boolean get() = activeGame?.canUndo ?: shared.canUndo
    val canRedo: Boolean get() = activeGame?.canRedo ?: shared.canRedo
    val canEdit: Boolean get() = !shared.readOnly && replayIndex == null && (activeGame == null || (activeGame?.artistId == shared.userId && activeGame?.isStarted == true && activeGame?.isFinished == false))
}

typealias CanvasPngRenderer = suspend (CanvasDocument, Map<String, ByteArray>, CanvasBounds, Int) -> ByteArray

sealed interface CanvasWorkspaceUiEvent {
    data class RendererReady(val renderer: CanvasPngRenderer) : CanvasWorkspaceUiEvent
    data class SelectElement(val id: String) : CanvasWorkspaceUiEvent
    data class ToolSelected(val tool: CanvasTool) : CanvasWorkspaceUiEvent
    data class PanelSelected(val panel: CanvasPanel) : CanvasWorkspaceUiEvent
    data class SizeChanged(val width: Double, val height: Double) : CanvasWorkspaceUiEvent
    data class Navigate(val panX: Double = 0.0, val panY: Double = 0.0, val zoomFactor: Double = 1.0, val anchor: CanvasPoint? = null) : CanvasWorkspaceUiEvent
    data class PointerDown(val point: CanvasPoint, val extendSelection: Boolean = false) : CanvasWorkspaceUiEvent
    data class PointerMoved(val point: CanvasPoint) : CanvasWorkspaceUiEvent
    data object PointerUp : CanvasWorkspaceUiEvent
    data object CancelGesture : CanvasWorkspaceUiEvent
    data class Hover(val point: CanvasPoint?) : CanvasWorkspaceUiEvent
    data class ColorSelected(val argb: Long) : CanvasWorkspaceUiEvent
    data class WidthSelected(val width: Double) : CanvasWorkspaceUiEvent
    data class AddTemplate(val template: CanvasTemplate, val title: String, val caption: String) : CanvasWorkspaceUiEvent
    data class Add(val kind: CanvasAddKind) : CanvasWorkspaceUiEvent
    data class EditorTextChanged(val text: String) : CanvasWorkspaceUiEvent
    data object SaveEditor : CanvasWorkspaceUiEvent
    data object DismissEditor : CanvasWorkspaceUiEvent
    data object EditSelectedText : CanvasWorkspaceUiEvent
    data class EditSelection(val action: CanvasEditAction) : CanvasWorkspaceUiEvent
    data class FontSizeChanged(val size: Double) : CanvasWorkspaceUiEvent
    data class TransformSelection(val scale: Double = 1.0, val rotationDegrees: Double = 0.0, val translationX: Double = 0.0, val translationY: Double = 0.0) : CanvasWorkspaceUiEvent
    data class ShapeSelected(val kind: CanvasShapeKind) : CanvasWorkspaceUiEvent
    data class WidgetAction(val elementId: String, val action: CanvasWidgetAction) : CanvasWorkspaceUiEvent
    data class DownloadAsset(val assetId: String, val name: String) : CanvasWorkspaceUiEvent
    data object RequestClear : CanvasWorkspaceUiEvent
    data object ConfirmClear : CanvasWorkspaceUiEvent
    data object DismissClear : CanvasWorkspaceUiEvent
    data object Undo : CanvasWorkspaceUiEvent
    data object Redo : CanvasWorkspaceUiEvent
    data object SelectAll : CanvasWorkspaceUiEvent
    data object Escape : CanvasWorkspaceUiEvent
    data class SpacePressed(val pressed: Boolean) : CanvasWorkspaceUiEvent
    data class JumpToPerson(val personId: String) : CanvasWorkspaceUiEvent
    data class FollowPerson(val personId: String?) : CanvasWorkspaceUiEvent
    data class ReplayPositionChanged(val index: Int?) : CanvasWorkspaceUiEvent
    data class ShowGameGallery(val roundIndex: Int?) : CanvasWorkspaceUiEvent
    data class FocusGame(val gameId: String?) : CanvasWorkspaceUiEvent
    data class GameAction(val action: CanvasGameAction) : CanvasWorkspaceUiEvent
    data class GuessChanged(val guess: String) : CanvasWorkspaceUiEvent
    data object SubmitGuess : CanvasWorkspaceUiEvent
    data class Export(val scope: CanvasExportScope) : CanvasWorkspaceUiEvent
    data object SavePrivateDraft : CanvasWorkspaceUiEvent
    data object OpenHistory : CanvasWorkspaceUiEvent
    data object Leave : CanvasWorkspaceUiEvent
    data object FitContent : CanvasWorkspaceUiEvent
    data object DismissError : CanvasWorkspaceUiEvent
}

sealed interface CanvasGameAction {
    data class Create(val center: CanvasPoint) : CanvasGameAction
    data class Start(val activityId: String) : CanvasGameAction
    data class Join(val activityId: String) : CanvasGameAction
    data class Guess(val activityId: String, val text: String) : CanvasGameAction
    data class Advance(val activityId: String) : CanvasGameAction
    data class Draw(val activityId: String, val command: CanvasCommand) : CanvasGameAction
    data class Leave(val activityId: String) : CanvasGameAction
}

sealed interface CanvasWorkspaceEffect {
    data class Commit(val command: CanvasCommand) : CanvasWorkspaceEffect
    data class InkPreview(val element: CanvasElement?, val gameId: String? = null) : CanvasWorkspaceEffect
    data class ImportPhoto(val center: CanvasPoint) : CanvasWorkspaceEffect
    data class ImportFile(val center: CanvasPoint) : CanvasWorkspaceEffect
    data class DownloadAsset(val assetId: String, val name: String) : CanvasWorkspaceEffect
    data class Export(val scope: CanvasExportScope, val selection: Set<String>, val viewport: CanvasBounds, val renderer: CanvasPngRenderer? = null, val document: CanvasDocument? = null) : CanvasWorkspaceEffect
    data class SavePrivateDraft(val document: CanvasDocument) : CanvasWorkspaceEffect
    data object OpenHistory : CanvasWorkspaceEffect
    data object Leave : CanvasWorkspaceEffect
    data class PresenceChanged(val cursor: CanvasPoint?, val viewport: CanvasBounds) : CanvasWorkspaceEffect
    data class Game(val action: CanvasGameAction) : CanvasWorkspaceEffect
}
