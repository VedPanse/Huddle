package com.kotlinfoundation.koko.presentation.components.huddle

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.drawing.DrawingLimits
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState

/** Explicit demo data never enters a repository or native transport. */
internal fun nearbyDemoState() =
    HuddleUiState(
        stage = HuddleStage.NEARBY,
        displayName = "Ved",
        nearby =
            NearbyPeopleState(
                profile = PeerProfile("demo-self", "Ved"),
                isLoadingProfile = false,
                people =
                    listOf(
                        "Alex" to OrbColor.LAVA,
                        "Mia" to OrbColor.GLACIER,
                        "Sam" to OrbColor.VIOLET,
                        "Zara" to OrbColor.ROSE,
                        "Noah" to OrbColor.AMBER,
                    ).mapIndexed { index, (name, color) ->
                        NearbyPerson("demo-endpoint-$index", PeerProfile("demo-person-$index", name, orbColor = color))
                    },
            ),
    )

/** Local demonstration actions. Canvas state stays in memory and never admits simulated invitees. */
internal fun HuddleUiState.withNearbyDemoEvent(event: HuddleUiEvent): HuddleUiState {
    val people = nearby ?: return this
    return demoSessionEvent(event, people)
        ?: demoNavigationEvent(event)
        ?: demoDrawingEvent(event)
        ?: demoProfileEvent(event, people)
        ?: this
}

private fun HuddleUiState.finishDemoStroke(): HuddleUiState {
    val stroke = draftStroke ?: return this
    return if (room.board.strokes.size >= DrawingLimits.MAX_STROKES &&
        room.board.strokes.none { it.id == stroke.id }
    ) {
        copy(draftStroke = null)
    } else {
        copy(room = room.copy(board = room.board.update(stroke)), draftStroke = null)
    }
}

private fun HuddleUiState.demoSessionEvent(
    event: HuddleUiEvent,
    people: NearbyPeopleState,
): HuddleUiState? =
    when (event) {
        is HuddleUiEvent.PeerSelected -> {
            if (people.people.any { it.endpointId == event.endpointId }) {
                copy(nearby = people.copy(outgoingInvitations = people.outgoingInvitations + event.endpointId))
            } else {
                this
            }
        }

        HuddleUiEvent.CreateHuddle -> {
            createDemoHuddle(people)
        }

        HuddleUiEvent.Leave -> {
            copy(
                stage = HuddleStage.NEARBY,
                room = DrawingRoomState(),
                draftStroke = null,
                nearby = people.copy(outgoingInvitations = emptySet(), activity = null),
            )
        }

        else -> {
            null
        }
    }

private fun HuddleUiState.demoNavigationEvent(event: HuddleUiEvent): HuddleUiState? =
    when (event) {
        HuddleUiEvent.OpenCanvas -> {
            if (hasRoom) finishDemoStroke().copy(stage = HuddleStage.CANVAS) else this
        }

        HuddleUiEvent.OpenRoom -> {
            if (hasRoom) finishDemoStroke().copy(stage = HuddleStage.ROOM) else this
        }

        HuddleUiEvent.OpenTools -> {
            if (hasRoom) finishDemoStroke().copy(stage = HuddleStage.TOOLS) else this
        }

        HuddleUiEvent.OpenNearby -> {
            finishDemoStroke().copy(stage = HuddleStage.NEARBY)
        }

        HuddleUiEvent.Back -> {
            finishDemoStroke().copy(
                stage =
                    if (stage == HuddleStage.TOOLS ||
                        stage == HuddleStage.ROOM
                    ) {
                        HuddleStage.CANVAS
                    } else {
                        HuddleStage.NEARBY
                    },
            )
        }

        else -> {
            null
        }
    }

private fun HuddleUiState.demoDrawingEvent(event: HuddleUiEvent): HuddleUiState? =
    when (event) {
        is HuddleUiEvent.ColorSelected -> {
            if (event.argb in HuddleUiState.BRUSH_COLORS) copy(selectedColor = event.argb) else this
        }

        is HuddleUiEvent.BrushWidthChanged -> {
            if (event.value.isFinite()) {
                copy(
                    brushWidth = event.value.coerceIn(HuddleUiState.MIN_BRUSH_WIDTH, HuddleUiState.MAX_BRUSH_WIDTH),
                )
            } else {
                this
            }
        }

        is HuddleUiEvent.StrokeStarted -> {
            if (canDraw && room.board.strokes.size < DrawingLimits.MAX_STROKES) {
                finishDemoStroke().copy(
                    draftStroke = DrawingStroke(uuid4().toString(), room.participantId, selectedColor, brushWidth, listOf(event.point)),
                )
            } else {
                this
            }
        }

        is HuddleUiEvent.StrokeMoved -> {
            appendDemoStroke(event.point)
        }

        HuddleUiEvent.StrokeEnded -> {
            finishDemoStroke()
        }

        HuddleUiEvent.ClearBoard -> {
            if (isConnected && room.isHost) copy(room = room.copy(board = room.board.clear()), draftStroke = null) else this
        }

        else -> {
            null
        }
    }

private fun HuddleUiState.demoProfileEvent(
    event: HuddleUiEvent,
    people: NearbyPeopleState,
): HuddleUiState? =
    when (event) {
        HuddleUiEvent.EditProfile -> {
            copy(isEditingProfile = true)
        }

        HuddleUiEvent.DismissProfile -> {
            copy(
                isEditingProfile = false,
                displayName = people.profile?.displayName.orEmpty(),
                profileOrbColor =
                    people.profile?.orbColor ?: OrbColor.EMERALD,
            )
        }

        is HuddleUiEvent.NameChanged -> {
            copy(displayName = event.value.filter { it >= ' ' && it != '\u007f' }.take(DrawingLimits.MAX_NAME_LENGTH))
        }

        is HuddleUiEvent.ProfileOrbColorSelected -> {
            copy(profileOrbColor = event.color)
        }

        HuddleUiEvent.SaveProfile -> {
            if (displayName.trim().isNotEmpty()) {
                copy(
                    isEditingProfile = false,
                    nearby = people.copy(profile = people.profile?.copy(displayName = displayName.trim(), orbColor = profileOrbColor)),
                )
            } else {
                this
            }
        }

        else -> {
            null
        }
    }

private fun HuddleUiState.createDemoHuddle(people: NearbyPeopleState): HuddleUiState {
    return when {
        !canCreateHuddle -> {
            this
        }

        hasRoom -> {
            finishDemoStroke().copy(stage = HuddleStage.CANVAS)
        }

        else -> {
            val profile = people.profile ?: return this
            copy(
                stage = HuddleStage.CANVAS,
                workspace = workspace.copy(shared = workspace.shared.copy(isConnected = true)),
                nearby = people.copy(activity = NearbyActivityState("demo-canvas", profile.id, NearbyActivityPhase.CANVAS)),
                room =
                    DrawingRoomState(
                        status = RoomConnectionStatus.CONNECTED,
                        participantId = profile.id,
                        participants = listOf(Participant(profile.id, profile.displayName)),
                        isHost = true,
                    ),
            )
        }
    }
}

private fun HuddleUiState.appendDemoStroke(point: DrawingPoint): HuddleUiState =
    if (canDraw && draftStroke != null) {
        if (draftStroke.points.size < DrawingLimits.MAX_POINTS_PER_STROKE && draftStroke.points.last() != point) {
            copy(draftStroke = draftStroke.copy(points = draftStroke.points + point))
        } else {
            this
        }
    } else {
        this
    }
