package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoAdjustments
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoFilter
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasShapeKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidgetAction

/** User input; it carries no transport, persistence or file-picker work. */
sealed interface CanvasWorkspaceUiEvent {
    /** Hosting changes are lifecycle actions, routed by HuddleViewModel before editor input. */
    data class HostHandoff(
        val event: CanvasHostHandoffUiEvent,
    ) : CanvasWorkspaceUiEvent

    data class RendererReady(
        val renderer: CanvasPngRenderer,
    ) : CanvasWorkspaceUiEvent

    data class SelectElement(
        val id: String,
    ) : CanvasWorkspaceUiEvent

    data class MessageChanged(
        val text: String,
    ) : CanvasWorkspaceUiEvent

    data object SendMessage : CanvasWorkspaceUiEvent

    data object ToggleDrawMode : CanvasWorkspaceUiEvent

    data class ToolSelected(
        val tool: CanvasTool,
    ) : CanvasWorkspaceUiEvent

    data class PanelSelected(
        val panel: CanvasPanel,
    ) : CanvasWorkspaceUiEvent

    data class SizeChanged(
        val width: Double,
        val height: Double,
    ) : CanvasWorkspaceUiEvent

    data class Navigate(
        val panX: Double = 0.0,
        val panY: Double = 0.0,
        val zoomFactor: Double = 1.0,
        val anchor: CanvasPoint? = null,
    ) : CanvasWorkspaceUiEvent

    data class RulerPositionChanged(
        val ruler: CanvasRuler,
    ) : CanvasWorkspaceUiEvent

    data class PointerDown(
        val point: CanvasPoint,
        val extendSelection: Boolean = false,
    ) : CanvasWorkspaceUiEvent

    data class PointerMoved(
        val point: CanvasPoint,
    ) : CanvasWorkspaceUiEvent

    /** Chronological coalesced native samples followed by the current/release position. */
    data class PointerSamples(
        val points: List<CanvasPoint>,
    ) : CanvasWorkspaceUiEvent

    data class BeginRotation(
        val targetIds: Set<String>,
    ) : CanvasWorkspaceUiEvent

    /** Total twist from finger placement, in clockwise screen degrees. */
    data class RotationChanged(
        val degrees: Double,
    ) : CanvasWorkspaceUiEvent

    data object PointerUp : CanvasWorkspaceUiEvent

    data object CancelGesture : CanvasWorkspaceUiEvent

    data class Hover(
        val point: CanvasPoint?,
    ) : CanvasWorkspaceUiEvent

    data class ColorSelected(
        val argb: Long,
    ) : CanvasWorkspaceUiEvent

    data class EraserSizeSelected(
        val size: CanvasEraserSize,
    ) : CanvasWorkspaceUiEvent

    data class WidthSelected(
        val width: Double,
    ) : CanvasWorkspaceUiEvent

    data class AddTemplate(
        val template: CanvasTemplate,
        val title: String,
        val caption: String,
    ) : CanvasWorkspaceUiEvent

    data class Add(
        val kind: CanvasAddKind,
    ) : CanvasWorkspaceUiEvent

    data class EditorTextChanged(
        val text: String,
    ) : CanvasWorkspaceUiEvent

    data object SaveEditor : CanvasWorkspaceUiEvent

    data object DismissEditor : CanvasWorkspaceUiEvent

    data object EditSelectedText : CanvasWorkspaceUiEvent

    data class EditSelection(
        val action: CanvasEditAction,
    ) : CanvasWorkspaceUiEvent

    data class FontSizeChanged(
        val size: Double,
    ) : CanvasWorkspaceUiEvent

    data class PhotoAdjustmentsPreviewed(
        val adjustments: CanvasPhotoAdjustments,
    ) : CanvasWorkspaceUiEvent

    data object PhotoAdjustmentFinished : CanvasWorkspaceUiEvent

    data class PhotoFilterSelected(
        val filter: CanvasPhotoFilter,
    ) : CanvasWorkspaceUiEvent

    data object ResetPhotoAdjustments : CanvasWorkspaceUiEvent

    data class TransformSelection(
        val scale: Double = 1.0,
        val rotationDegrees: Double = 0.0,
        val translationX: Double = 0.0,
        val translationY: Double = 0.0,
    ) : CanvasWorkspaceUiEvent

    data class ShapeSelected(
        val kind: CanvasShapeKind,
    ) : CanvasWorkspaceUiEvent

    data class WidgetAction(
        val elementId: String,
        val action: CanvasWidgetAction,
        val expectedVersion: Long? = null,
    ) : CanvasWorkspaceUiEvent

    data class DownloadAsset(
        val assetId: String,
        val name: String,
    ) : CanvasWorkspaceUiEvent

    data class CancelFileAction(
        val id: Long,
    ) : CanvasWorkspaceUiEvent

    data class RetryFileAction(
        val id: Long,
    ) : CanvasWorkspaceUiEvent

    data class DismissFileAction(
        val id: Long,
    ) : CanvasWorkspaceUiEvent

    data class RenameHuddle(
        val title: String,
        val expectedTitle: String? = null,
    ) : CanvasWorkspaceUiEvent

    data object RequestClear : CanvasWorkspaceUiEvent

    data object ConfirmClear : CanvasWorkspaceUiEvent

    data object DismissClear : CanvasWorkspaceUiEvent

    data object Undo : CanvasWorkspaceUiEvent

    data object Redo : CanvasWorkspaceUiEvent

    data object SelectAll : CanvasWorkspaceUiEvent

    data object Escape : CanvasWorkspaceUiEvent

    data class SpacePressed(
        val pressed: Boolean,
    ) : CanvasWorkspaceUiEvent

    data class JumpToPerson(
        val personId: String,
    ) : CanvasWorkspaceUiEvent

    data class FollowPerson(
        val personId: String?,
    ) : CanvasWorkspaceUiEvent

    data class ReplayPositionChanged(
        val index: Int?,
    ) : CanvasWorkspaceUiEvent

    data class ShowGameGallery(
        val roundIndex: Int?,
    ) : CanvasWorkspaceUiEvent

    data class FocusGame(
        val gameId: String?,
    ) : CanvasWorkspaceUiEvent

    data class GameAction(
        val action: CanvasGameAction,
    ) : CanvasWorkspaceUiEvent

    data class GuessChanged(
        val guess: String,
    ) : CanvasWorkspaceUiEvent

    data object SubmitGuess : CanvasWorkspaceUiEvent

    data class Export(
        val scope: CanvasExportScope,
    ) : CanvasWorkspaceUiEvent

    data object SavePrivateDraft : CanvasWorkspaceUiEvent

    data object OpenHistory : CanvasWorkspaceUiEvent

    data object Leave : CanvasWorkspaceUiEvent

    data object FitContent : CanvasWorkspaceUiEvent

    data object DismissError : CanvasWorkspaceUiEvent
}
