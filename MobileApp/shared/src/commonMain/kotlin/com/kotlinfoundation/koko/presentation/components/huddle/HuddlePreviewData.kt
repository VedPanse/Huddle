package com.kotlinfoundation.koko.presentation.components.huddle

import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Display-only fixtures for previews; these never initialize a room or enter production state. */
internal object HuddlePreviewData {
    fun connected(isHost: Boolean = false): HuddleUiState =
        HuddleUiState(
            stage = HuddleStage.CANVAS,
            canHost = isHost,
            displayName = "Alex",
            room =
                DrawingRoomState(
                    status = RoomConnectionStatus.CONNECTED,
                    participantId = "alex",
                    participants = listOf(Participant("alex", "Alex"), Participant("sam", "Sam"), Participant("mia", "Mia")),
                    inviteLinks = if (isHost) listOf("huddle://192.168.1.42:49152/0123456789abcdef0123456789abcdef") else emptyList(),
                    isHost = isHost,
                    board = DrawingBoard(revision = 3, strokes = sketch()),
                ),
        )

    fun disconnected(): HuddleUiState {
        val connected = connected()
        return connected.copy(room = connected.room.copy(status = RoomConnectionStatus.DISCONNECTED))
    }

    private fun sketch(): List<DrawingStroke> = listOf(previewSun(), previewHills(), previewGround())

    private fun previewSun(): DrawingStroke =
        DrawingStroke(
            id = "preview-sun",
            authorId = "alex",
            colorArgb = 0xFFF7D28C,
            width = 0.0036f,
            points =
                (0..SUN_SEGMENTS).map { index ->
                    val angle = index * PI * 2 / 64 - PI / 2
                    val hand = 1 + 0.013 * sin(angle * 3) + 0.009 * cos(angle * 5)
                    DrawingPoint(
                        x = (0.672 + cos(angle) * 0.059 * hand).toFloat(),
                        y = (0.31 + sin(angle) * 0.0787 * hand).toFloat(),
                    )
                },
        )

    private fun previewHills(): DrawingStroke =
        DrawingStroke(
            id = "preview-hills",
            authorId = "sam",
            colorArgb = 0xFFF2F1EB,
            width = 0.0032f,
            points =
                buildList {
                    addAll(
                        cubic(
                            DrawingPoint(x = 0.16f, y = 0.65f),
                            DrawingPoint(x = 0.26f, y = 0.65f),
                            DrawingPoint(x = 0.35f, y = 0.365f),
                            DrawingPoint(x = 0.43f, y = 0.43f),
                        ),
                    )
                    addAll(
                        cubic(
                            DrawingPoint(x = 0.43f, y = 0.43f),
                            DrawingPoint(x = 0.51f, y = 0.51f),
                            DrawingPoint(x = 0.56f, y = 0.58f),
                            DrawingPoint(x = 0.64f, y = 0.50f),
                        ).drop(1),
                    )
                    addAll(
                        cubic(
                            DrawingPoint(x = 0.64f, y = 0.50f),
                            DrawingPoint(x = 0.71f, y = 0.43f),
                            DrawingPoint(x = 0.77f, y = 0.565f),
                            DrawingPoint(x = 0.84f, y = 0.61f),
                        ).drop(1),
                    )
                },
        )

    private fun previewGround(): DrawingStroke =
        DrawingStroke(
            id = "preview-ground",
            authorId = "mia",
            colorArgb = 0xFFA9F4C5,
            width = 0.0028f,
            points =
                buildList {
                    addAll(
                        cubic(
                            DrawingPoint(x = 0.21f, y = 0.73f),
                            DrawingPoint(x = 0.35f, y = 0.705f),
                            DrawingPoint(x = 0.45f, y = 0.76f),
                            DrawingPoint(x = 0.57f, y = 0.73f),
                        ),
                    )
                    addAll(
                        cubic(
                            DrawingPoint(x = 0.57f, y = 0.73f),
                            DrawingPoint(x = 0.66f, y = 0.71f),
                            DrawingPoint(x = 0.73f, y = 0.73f),
                            DrawingPoint(x = 0.79f, y = 0.715f),
                        ).drop(1),
                    )
                },
        )

    private fun cubic(
        start: DrawingPoint,
        first: DrawingPoint,
        second: DrawingPoint,
        end: DrawingPoint,
    ): List<DrawingPoint> =
        (0..CURVE_SEGMENTS).map { step ->
            val t = step / 24f
            val u = 1f - t
            DrawingPoint(
                x = u * u * u * start.x + 3 * u * u * t * first.x + 3 * u * t * t * second.x + t * t * t * end.x,
                y = u * u * u * start.y + 3 * u * u * t * first.y + 3 * u * t * t * second.y + t * t * t * end.y,
            )
        }
}

private const val SUN_SEGMENTS = 64
private const val CURVE_SEGMENTS = 24
