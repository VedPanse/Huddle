package com.kotlinfoundation.koko.presentation.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasLiveState
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPresenceUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState

/** Reuses canonical/roster/game projections when only disposable cursor or ink state changes. */
internal class CanvasLiveProjection {
    private var previous: CanvasLiveState? = null
    private var room: DrawingRoomState? = null
    private var people: NearbyPeopleState? = null
    private var shared: CanvasWorkspaceSharedState? = null

    fun project(
        live: CanvasLiveState,
        room: DrawingRoomState,
        people: NearbyPeopleState,
    ): CanvasWorkspaceSharedState {
        val old = previous
        val existing = shared
        val next =
            if (old != null && existing != null && matchesCanonicalInput(old, live, room, people)) {
                existing.copy(
                    presence =
                        if (old.presence === live.presence) {
                            existing.presence
                        } else {
                            live.presence.map {
                                CanvasPresenceUiState(it.personId, it.cursor, it.viewport)
                            }
                        },
                    previews = live.previews,
                    messages = live.messages,
                    games =
                        if (old.gamePreviews === live.gamePreviews) {
                            existing.games
                        } else {
                            existing.games.map {
                                it.copy(previews = live.gamePreviews[it.id].orEmpty())
                            }
                        },
                )
            } else {
                live.asWorkspace(room, people)
            }
        previous = live
        this.room = room
        this.people = people
        shared = next
        return next
    }

    private fun matchesCanonicalInput(
        old: CanvasLiveState,
        live: CanvasLiveState,
        room: DrawingRoomState,
        people: NearbyPeopleState,
    ): Boolean = this.room == room && this.people == people && sameCanonical(old, live)

    private fun sameCanonical(
        a: CanvasLiveState,
        b: CanvasLiveState,
    ): Boolean =
        a.document === b.document && a.assets === b.assets && a.leases === b.leases &&
            a.games === b.games && a.gameDocuments === b.gameDocuments && a.gameCanUndo === b.gameCanUndo &&
            a.gameCanRedo === b.gameCanRedo && a.canUndo == b.canUndo && a.canRedo == b.canRedo &&
            a.messagingAvailable == b.messagingAvailable && a.ready == b.ready && a.recoveryMessage == b.recoveryMessage &&
            (a.error == null) == (b.error == null)
}
