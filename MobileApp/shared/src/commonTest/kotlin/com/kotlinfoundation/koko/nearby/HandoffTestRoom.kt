package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Exercises actual admission, framing and canvas authority; no physical BLE assertion is implied. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class HandoffTestRoom(
    private val scope: TestScope,
    hostName: String = "mac",
    successorName: String = "phone",
) {
    val network = GroupNearbyFixture(StandardTestDispatcher(scope.testScheduler))
    val host = network.node(hostName)
    val successor = network.node(successorName)
    val member = network.node("member")
    val nodes = listOf(host, successor, member)

    suspend fun open() {
        nodes.forEach { it.discover() }
        scope.runCurrent()
        for (guest in listOf(successor, member)) {
            host.repository.invite(guest.endpoint).getOrThrow()
            scope.runCurrent()
            guest.repository.acceptInvitation(assertNotNull(guest.repository.peopleState.value.invitation).id).getOrThrow()
            scope.runCurrent()
        }
        val studio = assertNotNull(host.repository.peopleState.value.activity)
        host.repository.openHostedCanvas(studio.id, setOf(successor.id, member.id)).getOrThrow()
        settle()
        host.repository.submitCanvas(note("accepted-note", host.id)).getOrThrow()
        settle()
    }

    suspend fun offer(): String {
        host.repository.requestHostHandoff(successor.id).getOrThrow()
        scope.runCurrent()
        return assertNotNull(successor.repository.peopleState.value.hostHandoff).proposalId
    }

    suspend fun prepare(proposalId: String) {
        successor.repository.acceptHostHandoff(proposalId).getOrThrow()
        scope.runCurrent()
        for (guest in listOf(successor, member)) {
            assertTrue(assertNotNull(guest.repository.peopleState.value.hostHandoff).needsQuiesce)
            guest.repository.confirmHostHandoffQuiesced(proposalId).getOrThrow()
        }
        settle()
        for (guest in listOf(successor, member)) {
            assertTrue(assertNotNull(guest.repository.peopleState.value.hostHandoff).needsQuiesce)
            guest.repository.confirmHostHandoffQuiesced(proposalId).getOrThrow()
        }
        scope.runCurrent()
        assertTrue(assertNotNull(host.repository.peopleState.value.hostHandoff).needsCommit)
    }

    fun settle() {
        scope.advanceTimeBy(100)
        scope.runCurrent()
    }

    fun close() = network.close()
}

internal fun note(
    id: String,
    author: String,
): CanvasCommand = CanvasCommand.Add(CanvasElement(id, author, CanvasBounds(0.0, 0.0, 200.0, 100.0), CanvasContent.Note(id)))
