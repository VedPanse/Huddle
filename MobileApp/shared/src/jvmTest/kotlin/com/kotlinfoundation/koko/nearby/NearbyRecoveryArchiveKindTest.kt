package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryValue
import com.kotlinfoundation.koko.data.repository.NearbyRecoveryArchive
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

@OptIn(ExperimentalCoroutinesApi::class)
class NearbyRecoveryArchiveKindTest {
    @Test
    fun `startup salvage of a committed solo voting value remains a private draft`() =
        runTest {
            val executor = BackgroundExecutor(StandardTestDispatcher(testScheduler), {})
            val storage = CanvasStorageRepository(RuntimeCanvasWorkDao(), executor) { 100 }
            val archive = NearbyRecoveryArchive(storage, null, { PeerProfile("owner", "Owner") }) { 100 }
            val value = NearbyCrashRecoveryValue(CanvasDocument("solo"), "owner", "initial", "owner")
            archive.salvage(value, listOf(Participant("owner", "Owner")))
            val retained = assertNotNull(storage.get(value.document.id).getOrThrow())
            assertEquals(CanvasSavedWorkKind.DRAFT, retained.kind)
            assertEquals(value.document, CanvasDocumentCodec.decode(retained.documentJson))
        }

    @Test
    fun `a formerly shared one-member value retains its accepted archive and historical people`() =
        runTest {
            val executor = BackgroundExecutor(StandardTestDispatcher(testScheduler), {})
            val storage = CanvasStorageRepository(RuntimeCanvasWorkDao(), executor) { 100 }
            val members = listOf(Participant("owner", "Owner"), Participant("guest", "Guest"))
            val document = CanvasDocument("shared")
            storage
                .save(
                    CanvasSavedWork(
                        document.id,
                        "Accepted",
                        CanvasSavedWorkKind.HUDDLE,
                        "owner",
                        members,
                        CanvasDocumentCodec.encode(document),
                        0,
                        0,
                    ),
                ).getOrThrow()
            val archive = NearbyRecoveryArchive(storage, null, { PeerProfile("owner", "Owner") }) { 100 }
            archive.salvage(NearbyCrashRecoveryValue(document, "owner", "renewed", "owner"), members.take(1))
            val retained = assertNotNull(storage.get(document.id).getOrThrow())
            assertEquals(CanvasSavedWorkKind.HUDDLE, retained.kind)
            assertEquals(members.map { it.id }.toSet(), retained.participants.map { it.id }.toSet())
        }
}
