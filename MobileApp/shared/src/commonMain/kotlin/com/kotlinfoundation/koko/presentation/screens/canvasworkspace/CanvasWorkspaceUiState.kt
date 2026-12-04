package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoAdjustments
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplay
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessRoundGallery
import com.kotlinfoundation.koko.domain.model.nearby.HuddleTextMessage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyHostHandoffState
import kotlin.math.max

/** Private camera measured in logical pixels. It never enters a shared operation. */
data class CanvasViewport(
    val center: CanvasPoint = CanvasPoint(DEFAULT_CAMERA_CENTER_X, DEFAULT_CAMERA_CENTER_Y),
    val zoom: Double = 0.7,
    val width: Double = 1000.0,
    val height: Double = 700.0,
) {
    fun worldAt(point: CanvasPoint): CanvasPoint =
        CanvasPoint(
            (center.x + (point.x - width / 2) / zoom).coerceIn(-CAMERA_WORLD_LIMIT, CAMERA_WORLD_LIMIT),
            (center.y + (point.y - height / 2) / zoom).coerceIn(-CAMERA_WORLD_LIMIT, CAMERA_WORLD_LIMIT),
        )

    fun screenAt(point: CanvasPoint): CanvasPoint =
        CanvasPoint(
            (point.x - center.x) * zoom + width / 2,
            (point.y - center.y) * zoom + height / 2,
        )

    val bounds: CanvasBounds
        get() =
            CanvasBounds(
                center.x - width / zoom / 2,
                center.y - height / zoom / 2,
                max(1.0, width / zoom),
                max(
                    1.0,
                    height / zoom,
                ),
            )
}

data class CanvasPersonUiState(
    val id: String,
    val name: String,
    val orbColor: OrbColor = OrbColor.EMERALD,
    val photoBytes: List<Byte> = emptyList(),
)

data class CanvasPresenceUiState(
    val personId: String,
    val cursor: CanvasPoint? = null,
    val viewport: CanvasBounds? = null,
    val editingElementId: String? = null,
)

data class CanvasGameScoreUiState(
    val personId: String,
    val name: String,
    val score: Int = 0,
)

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
    val canPassHosting: Boolean = false,
    val replay: CanvasReplay? = null,
    val recoveryMessage: String? = null,
    val isOpening: Boolean = false,
    val messageActivityId: String? = null,
    val messages: List<HuddleTextMessage> = emptyList(),
)

enum class CanvasTool {
    DRAW,
    PEN,
    FOUNTAIN_PEN,
    BRUSH,
    HIGHLIGHTER,
    ERASER,
    PIXEL_ERASER,
    REGION_SELECT,
    RULER,
    SELECT,
    HAND,
    ;

    val isTrayInstrument: Boolean
        get() = this != SELECT && this != HAND
}

enum class CanvasPanel { NONE, DRAW, ADD, SHAPES, MEDIA, GAMES, PEOPLE, EXPORT, MORE, REPLAY, PHOTO, OFFLINE, MESSAGES }

enum class CanvasAddKind {
    TEXT,
    NOTE,
    PHOTO,
    FILE,
    RECTANGLE,
    ELLIPSE,
    LINE,
    ARROW,
    FRAME,
    VOTE,
    TIMER,
    DICE,
    STICKER,
    DRAW_GUESS,
    CONNECT_FOUR,
}

enum class CanvasTemplate { DRAWING, PHOTO_ANNOTATION, IDEAS }

enum class CanvasExportScope { VIEWPORT, SELECTION, ALL }

enum class CanvasEditAction {
    DUPLICATE,
    DELETE,
    GROUP,
    UNGROUP,
    FRONT,
    BACK,
    ROTATE_LEFT,
    ROTATE_RIGHT,
    GROW,
    SHRINK,
    CROP_SQUARE,
    CROP_RESET,
}

data class CanvasTextEditor(
    val kind: CanvasAddKind,
    val text: String = "",
    val elementId: String? = null,
    val insertionCenter: CanvasPoint? = null,
)

data class CanvasMessageDraft(
    val text: String = "",
    val sending: Boolean = false,
    val failed: Boolean = false,
)

data class CanvasWorkspaceUiState(
    val shared: CanvasWorkspaceSharedState = CanvasWorkspaceSharedState(),
    val viewport: CanvasViewport = CanvasViewport(),
    val tool: CanvasTool = CanvasTool.DRAW,
    val drawModeEnabled: Boolean = true,
    val ruler: CanvasRuler? = null,
    val eraserMode: CanvasTool = CanvasTool.ERASER,
    val lastInstrument: CanvasTool = CanvasTool.DRAW,
    val panel: CanvasPanel = CanvasPanel.NONE,
    val colorArgb: Long = 0xFFFFFFFF,
    val strokeWidth: Double = 3.0,
    val eraserSize: CanvasEraserSize = CanvasEraserSize.SMALL,
    val selection: Set<String> = emptySet(),
    val draft: CanvasElement? = null,
    val inkDraft: CanvasInkDraft? = null,
    val optimistic: Map<String, CanvasElement?> = emptyMap(),
    val erasePreview: Map<String, CanvasElement?> = emptyMap(),
    val selectionBox: CanvasBounds? = null,
    val lassoPoints: List<CanvasPoint> = emptyList(),
    val editor: CanvasTextEditor? = null,
    val followPersonId: String? = null,
    val activeGameId: String? = null,
    val galleryRoundIndex: Int? = null,
    val replayIndex: Int? = null,
    val guess: String = "",
    val lastReadMessageId: String? = null,
    val messageSentRevision: Long = 0,
    val messageDraft: CanvasMessageDraft = CanvasMessageDraft(),
    val spacePressed: Boolean = false,
    val error: String? = null,
    val clearRequested: Boolean = false,
    val fileAction: CanvasFileActionUiState? = null,
    val photoPreview: CanvasPhotoPreview? = null,
    val offline: CanvasOfflineUiState = CanvasOfflineUiState(),
    val inputPaused: Boolean = false,
    val hostHandoff: CanvasHostHandoffPresentation? = null,
) {
    val unreadMessageCount: Int
        get() {
            if (shared.messageActivityId == null || panel == CanvasPanel.MESSAGES) return 0
            return shared.messages
                .asReversed()
                .asSequence()
                .takeWhile { it.id != lastReadMessageId }
                .count { it.authorId != shared.userId }
        }

    val activeGame: CanvasGameUiState? get() = shared.games.firstOrNull { it.id == activeGameId }
    val document: CanvasDocument
        get() =
            replayIndex?.let { index -> shared.replay?.let { it.frame(index.coerceIn(0, it.frameCount - 1)) } }
                ?: activeGame?.document
                ?: shared.document
    val elements: List<CanvasElement>
        get() {
            if (replayIndex != null) return document.elements.sortedBy { it.zIndex }
            val visible = document.elements.filterNot { it.id in optimistic } + optimistic.values.filterNotNull()
            val preview =
                if (erasePreview.isEmpty()) {
                    visible
                } else {
                    visible.mapNotNull { element ->
                        if (element.id in erasePreview) erasePreview[element.id] else element
                    }
                }
            return preview.sortedBy { it.zIndex }
        }
    val selectedElements: List<CanvasElement> get() = elements.filter { it.id in selection }
    val selectedPhotoAdjustments: CanvasPhotoAdjustments?
        get() {
            val element = selectedElements.singleOrNull() ?: return null
            val photo = element.content as? CanvasContent.Photo ?: return null
            return photoPreview?.takeIf { it.matches(this, element) }?.adjustments ?: photo.adjustments
        }
    val canUndo: Boolean get() = activeGame?.canUndo ?: shared.canUndo
    val canRedo: Boolean get() = activeGame?.canRedo ?: shared.canRedo
    val canEdit: Boolean
        get() {
            if (shared.readOnly || replayIndex != null || inputPaused) return false
            val game = activeGame
            return game == null || (game.artistId == shared.userId && game.isStarted && !game.isFinished)
        }
}

data class CanvasHostHandoffPresentation(
    val state: NearbyHostHandoffState,
    val sourceHostName: String,
    val successorName: String,
)

typealias CanvasPngRenderer = suspend (CanvasDocument, Map<String, ByteArray>, CanvasBounds, Int) -> ByteArray

private const val DEFAULT_CAMERA_CENTER_X = 512.0
private const val DEFAULT_CAMERA_CENTER_Y = 384.0
private const val CAMERA_WORLD_LIMIT = 900_000.0
