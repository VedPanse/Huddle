package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryValue
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryCodec
import com.kotlinfoundation.koko.domain.model.CanvasHuddleAncestor
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NearbyRecoveryWireMetadataTest {
    private val value = NearbyCrashRecoveryValue(CanvasDocument("board"), "host", "stroke", "author")

    @Test
    fun `sparse proposal metadata recovers the exact HDL12 checkpoint and still accepts the earlier header`() {
        val compact = NearbyCrashRecoveryCodec.metadata(value)
        val expanded =
            """
            {"document":null,"leader_profile_id":"host","operation_id":"stroke","actor_id":"author",
             "ancestors":[],"terminal":null,"document_host_profile_id":"host","pending_sources":[]}
            """.trimIndent()

        assertEquals("""{"document":null,"leader_profile_id":"host","operation_id":"stroke","actor_id":"author"}""", compact)
        assertEquals(value, NearbyCrashRecoveryCodec.withDocument(compact, value.document))
        assertEquals(value, NearbyCrashRecoveryCodec.withDocument(expanded, value.document))
        assertEquals("193383ed0465a799f3e7e19ae26b28b7f2a497c9401ffd301ef8f24ff1ff30e8", NearbyCrashRecoveryCodec.hash(value))
    }

    @Test
    fun `wire omission retains historical host and ancestors when they differ from defaults`() {
        val recovered =
            value.copy(
                documentHostProfileId = "original-host",
                ancestors = listOf(CanvasHuddleAncestor("parent", 0, 0, "a".repeat(64))),
            )
        val metadata = NearbyCrashRecoveryCodec.metadata(recovered)

        assertTrue("original-host" in metadata)
        assertEquals(recovered, NearbyCrashRecoveryCodec.withDocument(metadata, recovered.document))
    }
}
