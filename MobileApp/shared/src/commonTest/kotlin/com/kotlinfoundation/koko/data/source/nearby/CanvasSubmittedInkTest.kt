package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanvasSubmittedInkTest {
    @Test
    fun withdrawalAndCanonicalHandoffFenceLateSubmissionsWithinTheirDocument() {
        val ledger = CanvasSubmittedInk()
        val doc = CanvasDocument()
        val stroke = stroke("a")
        ledger.reconcile(doc)
        assertNull(ledger.withdraw("late", stroke.authorId))
        assertFalse(ledger.offer(doc, "late", stroke))
        assertTrue(ledger.offer(doc, "actual", stroke))
        assertEquals(listOf(stroke), ledger.displayWith(listOf(stroke)))
        ledger.reconcile(doc.copy(elements = listOf(stroke)))
        assertTrue(ledger.displayWith(emptyList()).isEmpty())
        assertFalse(ledger.offer(doc, "actual", stroke))
        val cleared = doc.copy(generation = doc.generation + 1, revision = doc.revision + 1)
        assertTrue(ledger.offer(cleared, "actual", stroke))
        assertNull(ledger.withdraw("actual", "different-author"))
        assertEquals(listOf(stroke), ledger.displayWith(emptyList()))
        ledger.removeActor(stroke.authorId)
        assertTrue(ledger.displayWith(emptyList()).isEmpty())
    }

    @Test
    fun aFullHandoffBufferKeepsExistingStrokesUntilTheirReplacementsArrive() {
        val ledger = CanvasSubmittedInk()
        val doc = CanvasDocument()
        val full = (1..32).map { stroke("s$it") }
        full.forEach { assertTrue(ledger.offer(doc, it.id, it)) }
        assertFalse(ledger.offer(doc, "extra", stroke("extra")))
        assertEquals(full, ledger.displayWith(emptyList()))
        val firstAccepted = doc.copy(elements = listOf(full.first()))
        ledger.reconcile(firstAccepted)
        assertTrue(ledger.offer(firstAccepted, "extra", stroke("extra")))
        assertEquals(full.drop(1) + stroke("extra"), ledger.displayWith(emptyList()))
    }

    @Test
    fun missingPayloadExpiresAndDuplicateOutlinesCannotDelayItOrOverwriteFullGeometry() {
        val ledger = CanvasSubmittedInk()
        val doc = CanvasDocument()
        val stroke = stroke("first")
        assertTrue(ledger.offer(doc, "op", stroke, expiresAt = 120_000))
        assertFalse(ledger.offer(doc, "op", stroke, expiresAt = 200_000))
        ledger.expire(120_000)
        assertTrue(ledger.displayWith(emptyList()).isEmpty())
        assertFalse(ledger.offer(doc, "op", stroke, expiresAt = 220_000))

        assertTrue(ledger.offer(doc, "second-op", stroke, expiresAt = 240_000))
        val full = stroke.copy(version = 1)
        assertTrue(ledger.offer(doc, "second-op", full))
        assertNull(ledger.nextExpiryAtMillis)
        assertFalse(ledger.offer(doc, "second-op", stroke, expiresAt = 250_000))
        ledger.expire(300_000)
        assertEquals(listOf(full), ledger.displayWith(emptyList()))
    }

    @Test
    fun compactInkRequiresCurrentPeerOptInAndAnOfferingHost() {
        val session = CanvasInkSession()
        val members = mapOf("endpoint" to Participant("writer", "Artist"))
        session.peers.host(members, mapOf("endpoint" to 1L))
        val (authority, connection) = session.peers.metadata("endpoint")
        assertNull(session.peers.submissionStream("endpoint"))
        session.peers.confirmSupport("endpoint", "stale")
        assertNull(session.peers.submissionStream("endpoint"))
        session.peers.confirmSupport("endpoint", connection)
        assertEquals(connection, session.peers.submissionStream("endpoint"))

        val client = CanvasInkSession()
        client.accept(CanvasSnapshotMetadataResponse(inkAuthority = authority.replaceRange(12, 13, "4"), inkConnection = connection))
        assertNull(client.clientSubmissionStream())
        client.accept(CanvasSnapshotMetadataResponse(inkAuthority = authority, inkConnection = connection))
        assertEquals(connection, client.clientSubmissionStream())

        session.peers.host(members, mapOf("endpoint" to 2L))
        session.peers.confirmSupport("endpoint", connection)
        assertNull(session.peers.submissionStream("endpoint"))
    }

    private fun stroke(id: String) =
        CanvasElement(
            id,
            "author",
            CanvasBounds(4.0, 4.0, 8.0, 8.0),
            CanvasContent.Ink(listOf(CanvasPoint(0.0, 0.0), CanvasPoint(1.0, 1.0)), 0xFFFFFFFF, 2.0),
        )
}
