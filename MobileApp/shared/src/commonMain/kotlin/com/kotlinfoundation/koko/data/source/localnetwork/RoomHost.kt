package com.kotlinfoundation.koko.data.source.localnetwork

import com.kotlinfoundation.koko.domain.model.drawing.RoomInvite
import kotlinx.coroutines.CoroutineDispatcher

/** The desktop host and unsupported-platform implementation share this capability boundary. */
interface RoomHost {
    val isSupported: Boolean

    suspend fun start(): HostedRoom

    suspend fun clearBoard()

    suspend fun stop()
}

/** Local loopback connection for the host, plus reachable invitations for its participants. */
data class HostedRoom(
    val roomId: String,
    val localInvite: RoomInvite,
    val invites: List<RoomInvite>,
)

/** Supplies the desktop server without placing JVM networking classes in common code. */
expect fun createRoomHost(dispatcher: CoroutineDispatcher): RoomHost

/** Other targets remain buildable and can join rooms without acquiring a server dependency. */
class UnavailableRoomHost : RoomHost {
    override val isSupported: Boolean = false

    override suspend fun start(): HostedRoom = error("Create the room on a desktop, then join it here.")

    override suspend fun clearBoard(): Unit = error("Only the desktop host can clear the board.")

    override suspend fun stop() = Unit
}
