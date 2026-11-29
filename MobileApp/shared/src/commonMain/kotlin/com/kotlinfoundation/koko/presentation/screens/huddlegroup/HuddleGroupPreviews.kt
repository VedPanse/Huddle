package com.kotlinfoundation.koko.presentation.screens.huddlegroup

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkSummary
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleGroupPhonePreview() = HuddleGroupPreview(groupPreviewState())

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleGroupDesktopPreview() = HuddleGroupPreview(groupPreviewState(count = 6))

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleGroupEmptyPreview() = HuddleGroupPreview(groupPreviewState(count = 0))

@Preview(device = "spec:width=390dp,height=600dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleGroupLoadingPreview() = HuddleGroupPreview(groupPreviewState(count = 0).copy(isLoading = true))

@Composable
private fun HuddleGroupPreview(state: HuddleGroupUiState) {
    AppTheme { HuddleTheme { HuddleGroupScreen(state, {}) } }
}

/** Display fixtures only; real groups and their history are supplied by HuddleViewModel. */
private fun groupPreviewState(count: Int = 2): HuddleGroupUiState {
    val people =
        listOf(
            PeerProfile("preview-ved", "Ved"),
            PeerProfile("preview-alex", "Alex", orbColor = OrbColor.LAVA),
            PeerProfile("preview-mia", "Mia", orbColor = OrbColor.VIOLET),
        )
    val document = groupPreviewDocument()
    val titles = listOf("Weekend ideas", "A little sketch", "Our next adventure")
    return HuddleGroupUiState(
        people = people,
        history =
            List(count) { index ->
                CanvasSavedWorkSummary(
                    id = "preview-group-work-$index",
                    title = titles[index % titles.size],
                    kind = CanvasSavedWorkKind.HUDDLE,
                    ownerId = people.first().id,
                    participants = people.map { Participant(it.id, it.displayName) },
                    elementCount = document.elements.size,
                    startedAtEpochMillis = PREVIEW_WORK_EPOCH_MILLIS - index * PREVIEW_DAY_MILLIS,
                    updatedAtEpochMillis = PREVIEW_WORK_EPOCH_MILLIS - index * PREVIEW_DAY_MILLIS,
                    preview = document,
                )
            },
        canStart = true,
        canLoadMore = count > 2,
    )
}

private fun groupPreviewDocument(): CanvasDocument =
    CanvasDocument(
        elements =
            listOf(
                CanvasElement(
                    id = "preview-note",
                    authorId = "preview-ved",
                    bounds = CanvasBounds(0.0, 0.0, PREVIEW_NOTE_WIDTH, PREVIEW_NOTE_HEIGHT),
                    content = CanvasContent.Note("Make something\ntogether", colorArgb = PREVIEW_NOTE_ARGB),
                    rotationDegrees = PREVIEW_NOTE_ROTATION,
                ),
                CanvasElement(
                    id = "preview-ink",
                    authorId = "preview-alex",
                    bounds = CanvasBounds(PREVIEW_INK_X, PREVIEW_INK_Y, PREVIEW_INK_WIDTH, PREVIEW_INK_HEIGHT),
                    content =
                        CanvasContent.Ink(
                            points = PREVIEW_INK_POINTS,
                            colorArgb = PREVIEW_INK_ARGB,
                            width = PREVIEW_INK_STROKE_WIDTH,
                        ),
                    zIndex = 1,
                ),
            ),
    )

private const val PREVIEW_WORK_EPOCH_MILLIS = 1_795_737_600_000L
private const val PREVIEW_DAY_MILLIS = 86_400_000L
private const val PREVIEW_NOTE_WIDTH = 220.0
private const val PREVIEW_NOTE_HEIGHT = 180.0
private const val PREVIEW_NOTE_ARGB = 0xFFA9F4C5
private const val PREVIEW_NOTE_ROTATION = -4.0
private const val PREVIEW_INK_X = 250.0
private const val PREVIEW_INK_Y = 40.0
private const val PREVIEW_INK_WIDTH = 180.0
private const val PREVIEW_INK_HEIGHT = 120.0
private const val PREVIEW_INK_ARGB = 0xFFF7D28C
private const val PREVIEW_INK_STROKE_WIDTH = 5.0
private val PREVIEW_INK_POINTS =
    listOf(
        CanvasPoint(0.0, 0.5),
        CanvasPoint(0.2, 0.1),
        CanvasPoint(0.4, 0.8),
        CanvasPoint(0.6, 0.2),
        CanvasPoint(0.8, 0.6),
        CanvasPoint(1.0, 0.4),
    )
