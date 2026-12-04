package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.CanvasInkPreviewCodec
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationRequest
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.canvas.HuddleCanvasRuntime
import com.kotlinfoundation.koko.presentation.components.canvas.element
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Exercises the same pointer, effect queues, live projections and reliable Add path as the device editor. */
@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun TestScope.checkDelayedHandwriting() {
    val room = CrashRecoveryTestRoom(this)
    val errors = mutableListOf<Throwable>()
    val runtimes = room.nodes.associateWith { editor(it, errors) }
    try {
        room.open()
        runtimes.values.forEach { it.openLive() }
        val writer = room.guests.first()
        val artist = runtimes.getValue(writer)
        val histories = listOf(room.host, room.guests.last()).associateWith { RenderedHandwriting() }
        for ((peer, history) in histories) {
            backgroundScope.launch {
                runtimes.getValue(peer).uiState.collect { history.record(testScheduler.currentTime, it) }
            }
        }
        room.settle()
        val word = mutableListOf(room.drawStroke(artist, 0))
        room.settle(400)
        val delayed = mutableListOf<GroupNearbyFixture.Packet>()
        room.network.packetDelivery = { packet ->
            val isFullAdd = packet.from == writer.endpoint && packet.to == room.host.endpoint && packet.fullInkAdd() != null
            if (isFullAdd) delayed += packet
            !isFullAdd
        }
        repeat(5) { index -> word += room.drawStroke(artist, index + 1) }
        val ids = word.map { it.id }
        assertEquals(ids.drop(1), delayed.map { requireNotNull(it.fullInkAdd()).id }, "Delay exactly five full-precision Adds")
        histories.forEach { (peer, history) ->
            assertEquals(ids, history.latest.map { it.id }, "Original live pencil word on ${peer.endpoint}")
        }
        room.settle(6_500)
        assertReliablePenUpOutlines(room, writer, ids)
        for ((peer, history) in histories) {
            assertEquals(
                listOf(ids.first()),
                peer.repository.canvasState.value.document.elements
                    .map { it.id },
                peer.endpoint,
            )
            assertEquals(ids, history.latest.map { it.id }, "Visible after 6.5 seconds without a full Add on ${peer.endpoint}")
        }
        room.network.packetDelivery = null
        for (packet in delayed) {
            room.network.send(packet.from, packet.to, packet.message)
            room.settle(150)
        }
        room.settle(1_000)
        assertConfirmedHandwriting(histories, ids, word)
        assertTrue(errors.isEmpty(), errors.joinToString())
    } finally {
        runtimes.values.forEach { it.close() }
        room.close()
    }
}

private fun assertReliablePenUpOutlines(
    room: CrashRecoveryTestRoom,
    writer: GroupNearbyFixture.Node,
    ids: List<String>,
) {
    val submittedOutlines =
        room.network.packets
            .filter { it.from == writer.endpoint && it.to == room.host.endpoint }
            .mapNotNull { (it.message as? CanvasOperationRequest)?.takeIf { request -> request.submittedInk?.origin == true } }
            .map { (CanvasDocumentCodec.decodeOperation(it.operation).command as CanvasCommand.Add).element }
    assertTrue(submittedOutlines.map { it.id }.containsAll(ids.drop(1)), "Each delayed Add needs a reliable pen-up outline")
    assertTrue(submittedOutlines.all { (it.content as CanvasContent.Ink).points.size <= CanvasInkPreviewCodec.MAX_POINTS })
}

private fun assertConfirmedHandwriting(
    histories: Map<GroupNearbyFixture.Node, RenderedHandwriting>,
    ids: List<String>,
    word: List<CanvasElement>,
) {
    for ((peer, history) in histories) {
        val canonical = peer.repository.canvasState.value.document.elements
        assertEquals(ids, canonical.map { it.id }, "Confirmed ordering on ${peer.endpoint}")
        assertEquals(word.map { it.content }, canonical.map { it.content }, "Full-precision geometry on ${peer.endpoint}")
        history.assertContinuous(word, peer.endpoint)
    }
}

/** No packet is withheld here. The full operation competes with real foreground messages at frame boundaries. */
@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun TestScope.checkSlowStrokeFrames() {
    val room = CrashRecoveryTestRoom(this, nativeBytesPerSecond = 30_000, nativeFrameOverheadMillis = 10)
    val errors = mutableListOf<Throwable>()
    val runtimes = room.nodes.associateWith { editor(it, errors) }
    try {
        room.open()
        runtimes.values.forEach { it.openLive() }
        val writer = room.guests.first()
        val artist = runtimes.getValue(writer)
        val histories = listOf(room.host, room.guests.last()).associateWith { RenderedHandwriting() }
        for ((peer, history) in histories) {
            backgroundScope.launch {
                runtimes.getValue(peer).uiState.collect { history.record(testScheduler.currentTime, it) }
            }
        }
        room.settle()
        var fullReceived = 0L
        var largeStrokeId: String? = null
        room.network.frameDelay = { bytes -> delay(60 + bytes * 1_000L / 1_500) }
        room.network.afterDelivery = { packet ->
            val full = if (packet.from == writer.endpoint && packet.to == room.host.endpoint) packet.fullInkAdd() else null
            if (full != null && full.id == largeStrokeId) {
                fullReceived = testScheduler.currentTime
                // Isolate the author-to-host leg. Voting and publication can now use the ordinary fast link.
                room.network.frameDelay = null
            }
        }
        val points =
            List(1_600) { index ->
                CanvasPoint(index * 0.61 + sin(index * 0.007) * 0.1, 100.0 + 55.0 * sin(index * 0.041753))
            }
        artist.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(points.first()))
        points.drop(1).chunked(80).forEach { batch ->
            artist.onUiEvent(CanvasWorkspaceUiEvent.PointerSamples(batch))
            room.settle(130)
        }
        val stroke = requireNotNull(artist.uiState.value.inkDraft).element()
        largeStrokeId = stroke.id
        val lift = testScheduler.currentTime
        artist.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        val word = listOf(stroke, room.drawStroke(artist, 1), room.drawStroke(artist, 2))
        for (step in 1..1_200) {
            room.settle(100)
            if (histories.keys.all { it.repository.canvasState.value.document.elements.size == word.size }) break
        }
        assertTrue(fullReceived - lift > 5_000, "Native full Add arrived ${fullReceived - lift}ms after lift")
        for ((peer, history) in histories) {
            val canonical = peer.repository.canvasState.value.document.elements
            assertEquals(word.map { it.content }, canonical.map { it.content }, peer.endpoint)
            for (letter in word) {
                assertTrue(history.appearedBefore(letter.id, fullReceived), "Live ink was blocked behind the long Add on ${peer.endpoint}")
            }
            history.assertContinuous(word, peer.endpoint)
        }
        assertTrue(errors.isEmpty(), errors.joinToString())
    } finally {
        runtimes.values.forEach { it.close() }
        room.close()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun TestScope.editor(
    peer: GroupNearbyFixture.Node,
    errors: MutableList<Throwable>,
) = HuddleCanvasRuntime(
    backgroundScope,
    peer.repository,
    peer.repository,
    null,
    peer.assets,
    errors::add,
    {},
    {},
    inkClock = { testScheduler.currentTime },
)

/** Ordinary full ink is delayed, while compact pen-up outlines and host display receipts can be delivered normally. */
private fun GroupNearbyFixture.Packet.fullInkAdd(): CanvasElement? {
    val request = (message as? CanvasOperationRequest)?.takeIf { it.submittedInk == null } ?: return null
    val add = CanvasDocumentCodec.decodeOperation(request.operation).command as? CanvasCommand.Add
    return add?.element?.takeIf { element ->
        val ink = element.content as? CanvasContent.Ink
        ink != null && ink.points.size > CanvasInkPreviewCodec.MAX_POINTS
    }
}

private fun CrashRecoveryTestRoom.drawStroke(
    artist: HuddleCanvasRuntime,
    index: Int,
): CanvasElement {
    val samples =
        List(57) { sample ->
            CanvasPoint(index * 90.0 + sample, 30.0 + 17 * sin(sample * (0.08 + index * 0.01)))
        }
    artist.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(samples.first()))
    settle(80)
    samples.drop(1).chunked(14).forEach { points ->
        artist.onUiEvent(CanvasWorkspaceUiEvent.PointerSamples(points))
        settle(50)
    }
    val finished = requireNotNull(artist.uiState.value.inkDraft).element()
    artist.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
    settle(220)
    return finished
}

private class RenderedHandwriting {
    private data class Frame(
        val time: Long,
        val ink: List<CanvasElement>,
    )

    private val frames = mutableListOf<Frame>()
    val latest: List<CanvasElement> get() = frames.last().ink

    fun appearedBefore(
        id: String,
        time: Long,
    ): Boolean = frames.any { frame -> frame.time < time && frame.ink.any { it.id == id } }

    fun record(
        time: Long,
        ui: CanvasWorkspaceUiState,
    ) {
        val objects = ui.elements
        val ids = objects.mapTo(mutableSetOf()) { it.id }
        // CanvasWorkspaceObjects paints canonical objects and then only other artists' unmatched previews.
        val visible = objects + ui.shared.previews.filter { it.authorId != ui.shared.userId && it.id !in ids }
        if (frames.lastOrNull()?.ink != visible) frames += Frame(time, visible)
    }

    fun assertContinuous(
        word: List<CanvasElement>,
        peer: String,
    ) {
        val ordered = word.map { it.id }
        val seen = mutableSetOf<String>()
        val complete = mutableSetOf<String>()
        for ((time, ink) in frames) {
            val visible = ink.map { it.id }
            assertEquals(ordered.filter { it in visible }, visible, "Duplicate or reordered strokes on $peer at ${time}ms")
            assertTrue(visible.containsAll(seen), "Strokes ${seen - visible.toSet()} vanished on $peer at ${time}ms")
            seen += visible
            for (stroke in ink) {
                val original = word.single { it.id == stroke.id }
                val samples = (stroke.content as CanvasContent.Ink).points
                val tip = stroke.bounds.world(samples.last())
                val originalTip = original.bounds.world((original.content as CanvasContent.Ink).points.last())
                val atLift = abs(tip.x - originalTip.x) < 0.2 && abs(tip.y - originalTip.y) < 0.2
                if (atLift) complete += stroke.id
                assertTrue(atLift || stroke.id !in complete, "Pen-up geometry shortened on $peer at ${time}ms for ${stroke.id}")
            }
        }
        assertEquals(ordered.toSet(), complete, "Each pen-up must appear on $peer")
    }
}
