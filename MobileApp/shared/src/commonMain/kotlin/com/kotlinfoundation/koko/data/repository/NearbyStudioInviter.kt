package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitationStatus

/** Opens the private waiting studio and offers one invitation under the operation lock. */
internal class NearbyStudioInviter(
    private val directory: NearbyPeerDirectory,
    private val membership: NearbyStudioMembership,
    private val canvasBridge: CanvasRoomBridge,
    private val history: NearbyHistoryCheckpoint,
    private val ownProfile: () -> PeerProfile,
    private val preparingGroup: () -> Boolean,
    private val transferringHost: () -> Boolean,
    private val isGuest: () -> Boolean,
    private val canDiscover: () -> Boolean,
    private val hosted: () -> NearbyHostedActivity?,
    private val installHost: (NearbyHostedActivity) -> Unit,
    private val publishHostedState: suspend () -> Unit,
) {
    suspend fun invite(endpointId: String) {
        require(!preparingGroup()) { "Finish creating the selected group first." }
        require(!transferringHost()) { "Finish hosting transfer before inviting more people." }
        require(!isGuest()) { "Only the activity host can invite more people." }
        require(canDiscover()) { "Start nearby discovery before inviting people." }
        val person = requireNotNull(directory[endpointId]) { "This person is no longer nearby." }
        require(person.profile.id != ownProfile().id) { "Choose another person for this huddle." }
        require(endpointId in directory.connectedEndpoints) { "This person is no longer connected." }
        val current = hosted()
        history.requireCapacity(current?.id)
        val host =
            current ?: run {
                canvasBridge.discardUnopened()
                NearbyHostedActivity(ownProfile()).also(installHost)
            }
        if (host.studio.status(person.profile.id) in setOf(NearbyInvitationStatus.INVITED, NearbyInvitationStatus.JOINED)) return
        host.studio.select(person.profile)
        publishHostedState()
        membership.offer(host, person)
    }
}
