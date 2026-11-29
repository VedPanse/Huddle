package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.ActivityStrokeRequest
import com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity
import com.kotlinfoundation.koko.data.source.remote.request.drawing.asRequest
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomSnapshotResponse
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class NearbyHostedActivityTest {
    @Test
    fun `public channels cannot draw and admitted authors cannot extend someone elses stroke`() {
        val host = NearbyHostedActivity(PeerProfile("host", "Host"))
        host.studio.open()
        val stroke = stroke("same", "guest")
        val request = ActivityStrokeRequest(host.id, 0, stroke.asRequest())
        assertFailsWith<IllegalArgumentException> { host.update("public", request) }
        host.admit("channel-a", PeerProfile("guest-a", "Alex"))
        host.admit("channel-b", PeerProfile("guest-b", "Sam"))
        host.update("channel-a", request)
        assertEquals(
            "guest-a",
            host.board.strokes
                .single()
                .authorId,
        )
        assertFailsWith<IllegalArgumentException> { host.update("channel-b", request) }
    }

    @Test
    fun `clear generations and late join snapshots retain authoritative ordering`() {
        val host = NearbyHostedActivity(PeerProfile("host", "Host"))
        host.studio.open()
        host.admit("a", PeerProfile("alex", "Alex"))
        host.update("a", ActivityStrokeRequest(host.id, 0, stroke("first", "ignored").asRequest()))
        host.clear()
        assertFailsWith<IllegalArgumentException> {
            host.update(
                "a",
                ActivityStrokeRequest(host.id, 0, stroke("late", "ignored").asRequest()),
            )
        }
        host.update("a", ActivityStrokeRequest(host.id, 1, stroke("fresh", "ignored").asRequest()))
        host.admit("b", PeerProfile("sam", "Sam"))
        val snapshot = host.snapshot("b").message as RoomSnapshotResponse
        assertEquals(host.board, snapshot.board.asDomain())
        assertEquals(3, snapshot.participants.size)
        assertEquals(1L, snapshot.board.generation)
    }

    @Test
    fun `resume credentials are bound to admitted identities and revoked on explicit leave`() {
        val host = NearbyHostedActivity(PeerProfile("host", "Host"))
        host.studio.open()
        val alex = PeerProfile("alex", "Alex")
        host.admit("old", alex)
        val credential = host.snapshot("old").resumeCredential
        host.remove("old", revoke = false)
        assertFailsWith<IllegalArgumentException> { host.resume("attacker", PeerProfile("sam", "Sam"), credential) }
        val wrong = (if (credential.first() == '0') "1" else "0") + credential.drop(1)
        assertFailsWith<IllegalArgumentException> { host.resume("new", alex, wrong) }
        host.resume("new", alex, credential)
        host.remove("new", revoke = true)
        assertFailsWith<IllegalArgumentException> { host.resume("again", alex, credential) }
    }

    @Test
    fun `the activity admits at most eight people including the host`() {
        val host = NearbyHostedActivity(PeerProfile("host", "Host"))
        host.studio.open()
        repeat(7) { host.admit("endpoint-$it", PeerProfile("person-$it", "Person $it")) }
        assertEquals(8, host.asRoomState().participants.size)
        assertFailsWith<IllegalArgumentException> { host.admit("overflow", PeerProfile("overflow", "Overflow")) }
    }

    private fun stroke(
        id: String,
        author: String,
    ) = DrawingStroke(id, author, 0xffa9f4c5, 0.006f, listOf(DrawingPoint(0.5f, 0.5f)))
}
