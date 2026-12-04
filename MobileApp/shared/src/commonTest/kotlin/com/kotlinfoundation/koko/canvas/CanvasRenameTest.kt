package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasReplayCodec
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class CanvasRenameTest {
    @Test
    fun `an admitted rename reaches everyone and persists in a reconnect snapshot`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            network.alice.submit(CanvasCommand.Rename("", "Mural study"))
            network.deliver()
            val accepted = network.host.state.value.document
            assertEquals("Mural study", accepted.title)
            assertEquals(accepted, network.bob.state.value.document)
            network.host.submit(CanvasCommand.Clear)
            network.deliver()
            assertEquals(accepted.title, network.bob.state.value.document.title)
            network.replaceAlice()
            assertEquals(network.host.state.value.document, network.alice.state.value.document)
        }

    @Test
    fun `old documents remain byte stable and renamed checkpoints survive replay`() {
        val old = CanvasDocument()
        val encoded = CanvasDocumentCodec.encode(old)
        assertFalse("\"title\"" in encoded)
        assertEquals(old, CanvasDocumentCodec.decode(encoded))
        val host = CanvasHost("host", old)
        val renamed = host.apply(CanvasOperation("rename", 0, CanvasCommand.Rename("", "Garden")), "host", 10)
        val cleared = host.apply(CanvasOperation("clear", 0, CanvasCommand.Clear), "host", 11)
        assertEquals("Garden", cleared.title)
        val replay = CanvasReplay(old).append(renamed).append(cleared)
        val restored = CanvasReplayCodec.decode(CanvasReplayCodec.encode(replay))
        assertEquals(old, restored.frame(0))
        assertEquals(renamed, restored.frame(1))
        assertEquals(cleared, restored.frame(2))
        assertEquals(cleared, CanvasDocumentCodec.decode(CanvasDocumentCodec.encode(cleared)))
    }

    @Test
    fun `a stale rename cannot silently replace the current name`() {
        val host = CanvasHost("host")
        val accepted = host.apply(CanvasOperation("first", 0, CanvasCommand.Rename("", "First")), "host", 1)
        assertFailsWith<IllegalArgumentException> {
            host.apply(CanvasOperation("late", 0, CanvasCommand.Rename("", "Second")), "host", 2)
        }
        assertFailsWith<IllegalArgumentException> { CanvasCommand.Rename("First", "  ") }
        assertFailsWith<IllegalArgumentException> { CanvasCommand.Rename("First", "Two\nlines") }
        assertEquals(accepted, host.document)
    }
}
