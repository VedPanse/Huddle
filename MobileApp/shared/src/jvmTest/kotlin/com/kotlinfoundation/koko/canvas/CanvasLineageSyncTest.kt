package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.repository.CanvasHuddleLineageRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasHuddleLineageCodec
import com.kotlinfoundation.koko.data.source.local.entity.toEntity
import com.kotlinfoundation.koko.data.source.nearby.CanvasLineageSync
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomContext
import com.kotlinfoundation.koko.data.source.nearby.CanvasSnapshotMetadataResponse
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineageLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanvasLineageSyncTest {
    @Test
    fun `snapshot waits for its matching body and durable ancestry exists before delivery`() =
        runTest {
            withBranchDatabase { database, _, _ ->
                val source = mergeTestBase()
                val client = LineageSyncClient(lineageRepository(database))
                val document = source.copy(id = client.room.activityId)
                val bytes = CanvasHuddleLineageCodec.encode(listOf(lineageAncestor(source))).encodeToByteArray()
                assertFalse(client.sync.receiveSnapshot(document, lineageMetadata(bytes)))
                assertFalse(client.sync.ready)
                assertTrue(client.delivered.isEmpty())
                assertNull(database.canvasHuddleLineageDao().getById(document.id))
                client.sync.receiveLineage(bytes)
                assertTrue(client.sync.ready)
                assertEquals(listOf(document), client.delivered)
                assertEquals(
                    listOf(lineageAncestor(source)),
                    client.repository
                        ?.get(document.id, "owner")
                        ?.getOrThrow()
                        ?.ancestors,
                )
            }
        }

    @Test
    fun `only the newest pending snapshot is retained and unrelated body cannot release it`() =
        runTest {
            withBranchDatabase { database, _, _ ->
                val source = mergeTestBase()
                val client = LineageSyncClient(lineageRepository(database))
                val bytes = CanvasHuddleLineageCodec.encode(listOf(lineageAncestor(source))).encodeToByteArray()
                val first = source.copy(id = client.room.activityId, revision = 11)
                val latest = first.copy(revision = 12)
                client.sync.receiveSnapshot(first, lineageMetadata(bytes))
                client.sync.receiveSnapshot(latest, lineageMetadata(bytes))
                client.sync.receiveSnapshot(first, lineageMetadata(bytes))
                client.sync.receiveLineage(CanvasHuddleLineageCodec.encode(emptyList()).encodeToByteArray())
                assertTrue(client.delivered.isEmpty())
                client.sync.receiveLineage(bytes)
                assertEquals(listOf(latest), client.delivered)
            }
        }

    @Test
    fun `missing hashes wrong activity false checkpoint and oversized bodies cannot become ready`() =
        runTest {
            withBranchDatabase { database, _, _ ->
                val source = mergeTestBase()
                val client = LineageSyncClient(lineageRepository(database))
                val document = source.copy(id = client.room.activityId)
                assertFailsWith<IllegalArgumentException> { client.sync.receiveSnapshot(document, CanvasSnapshotMetadataResponse()) }
                val bytes = CanvasHuddleLineageCodec.encode(listOf(lineageAncestor(source))).encodeToByteArray()
                assertFailsWith<IllegalArgumentException> { client.sync.receiveSnapshot(source, lineageMetadata(bytes)) }
                val falseBytes =
                    CanvasHuddleLineageCodec
                        .encode(listOf(lineageAncestor(source).copy(checkpointSha256 = "a".repeat(64))))
                        .encodeToByteArray()
                client.sync.receiveLineage(falseBytes)
                assertFailsWith<IllegalArgumentException> { client.sync.receiveSnapshot(document, lineageMetadata(falseBytes)) }
                assertFailsWith<IllegalArgumentException> {
                    client.sync.receiveLineage(ByteArray(CanvasHuddleLineageLimits.MAX_ENCODED_BYTES + 1))
                }
                assertFalse(client.sync.ready)
                assertTrue(client.delivered.isEmpty())
                assertNull(database.canvasHuddleLineageDao().getById(document.id))
            }
        }

    @Test
    fun `reset discards old snapshot and a changed admitted context cannot reuse pending state`() =
        runTest {
            withBranchDatabase { database, _, _ ->
                val source = mergeTestBase()
                val client = LineageSyncClient(lineageRepository(database))
                val bytes = CanvasHuddleLineageCodec.encode(listOf(lineageAncestor(source))).encodeToByteArray()
                client.sync.receiveSnapshot(source.copy(id = client.room.activityId), lineageMetadata(bytes))
                client.room = client.room.copy(activityId = "replacement", hostEndpoint = "new-host-endpoint")
                assertFailsWith<IllegalArgumentException> { client.sync.receiveLineage(bytes) }
                client.sync.reset()
                client.sync.receiveLineage(bytes)
                assertTrue(client.delivered.isEmpty())
                val replacement = source.copy(id = client.room.activityId)
                assertTrue(client.sync.receiveSnapshot(replacement, lineageMetadata(bytes)))
                assertEquals(listOf(replacement), client.delivered)
            }
        }

    @Test
    fun `failed persistence never publishes ready and an unchanged snapshot can safely retry`() =
        runTest {
            withBranchDatabase { database, _, path ->
                val source = mergeTestBase()
                val client = LineageSyncClient(lineageRepository(database))
                val bytes = CanvasHuddleLineageCodec.encode(listOf(lineageAncestor(source))).encodeToByteArray()
                val document = source.copy(id = client.room.activityId)
                database.canvasHuddleLineageDao().getById("initialize")
                branchExecute(
                    path,
                    """
                    CREATE TRIGGER reject_lineage BEFORE INSERT ON canvas_huddle_lineage
                    BEGIN SELECT RAISE(ABORT, 'Injected admitted ancestry failure'); END
                    """.trimIndent(),
                )
                client.sync.receiveLineage(bytes)
                assertTrue(runCatching { client.sync.receiveSnapshot(document, lineageMetadata(bytes)) }.isFailure)
                assertFalse(client.sync.ready)
                assertTrue(client.delivered.isEmpty())
                branchExecute(path, "DROP TRIGGER reject_lineage")
                assertTrue(client.sync.receiveSnapshot(document, lineageMetadata(bytes)))
                assertEquals(listOf(document), client.delivered)
            }
        }

    @Test
    fun `accepted ancestry is immutable for subsequent snapshots in the same admitted session`() =
        runTest {
            withBranchDatabase { database, _, _ ->
                val source = mergeTestBase()
                val client = LineageSyncClient(lineageRepository(database))
                val bytes = CanvasHuddleLineageCodec.encode(listOf(lineageAncestor(source))).encodeToByteArray()
                client.sync.receiveLineage(bytes)
                client.sync.receiveSnapshot(source.copy(id = client.room.activityId), lineageMetadata(bytes))
                assertFailsWith<IllegalArgumentException> {
                    client.sync.receiveLineage(CanvasHuddleLineageCodec.encode(emptyList()).encodeToByteArray())
                }
                assertEquals(1, client.delivered.size)
            }
        }

    @Test
    fun `host preparation binds the actual stored archive before producing a hash-bound body`() =
        runTest {
            withBranchDatabase { database, _, _ ->
                val source = mergeTestBase(mergeTestElement("note", "Accepted source"))
                database.canvasSavedWorkDao().upsert(lineageArchive(source).toEntity(source.revision, source.elements.size))
                val client = LineageSyncClient(lineageRepository(database))
                client.room = client.room.copy(isHost = true, hostEndpoint = null, hostProfileId = "owner")
                val prepared = client.sync.prepare(source, client.room.activityId, "owner", "owner")
                client.sync.installHost(source.copy(id = client.room.activityId), prepared)
                val payload = assertNotNull(client.sync.payload())
                assertEquals(canvasSha256(payload.bytes), payload.sha256)
                assertEquals(listOf(lineageAncestor(source)), CanvasHuddleLineageCodec.decode(payload.bytes.decodeToString()))
                val modified = source.copy(elements = listOf(source.elements.single().copy(content = CanvasContent.Note("Not stored"))))
                assertFailsWith<IllegalArgumentException> { client.sync.prepare(modified, "another", "owner", "owner") }
            }
        }

    @Test
    fun `fresh hosts publish an explicit empty lineage and repository-free test doubles retain direct snapshots`() =
        runTest {
            withBranchDatabase { database, _, _ ->
                val client = LineageSyncClient(lineageRepository(database))
                client.room = client.room.copy(isHost = true, hostEndpoint = null, hostProfileId = "owner")
                val prepared = client.sync.prepare(null, client.room.activityId, "owner", "owner")
                client.sync.installHost(CanvasDocument(id = client.room.activityId), prepared)
                assertTrue(client.sync.ready)
                assertEquals(emptyList(), CanvasHuddleLineageCodec.decode(assertNotNull(client.sync.payload()).bytes.decodeToString()))
                val legacy = LineageSyncClient(null)
                val document = CanvasDocument(id = legacy.room.activityId)
                assertTrue(legacy.sync.receiveSnapshot(document, CanvasSnapshotMetadataResponse()))
                assertEquals(listOf(document), legacy.delivered)
            }
        }
}

private class LineageSyncClient(
    val repository: CanvasHuddleLineageRepository?,
) {
    var room = CanvasRoomContext("restart", "owner", Participant("owner", "Owner"), emptyMap(), "host-endpoint", false, "host")
    val delivered = mutableListOf<CanvasDocument>()
    val sync =
        CanvasLineageSync(repository, { room }) { document, _ ->
            repository?.let { assertNotNull(it.get(document.id, room.selfId).getOrThrow()) }
            delivered += document
        }
}

private fun lineageMetadata(bytes: ByteArray): CanvasSnapshotMetadataResponse =
    CanvasSnapshotMetadataResponse(lineageSha256 = canvasSha256(bytes))
