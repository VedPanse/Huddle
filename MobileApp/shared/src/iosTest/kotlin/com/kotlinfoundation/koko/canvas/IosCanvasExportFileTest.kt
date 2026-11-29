package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import com.kotlinfoundation.koko.util.canvas.withIosCanvasExportFile
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.exists
import io.github.vinceglb.filekit.readBytes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import platform.Foundation.NSURL
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class IosCanvasExportFileTest {
    @Test
    fun `export staging is populated before presentation and removed after success`() =
        runTest {
            val bytes = "the complete export".encodeToByteArray()
            var file: NSURL? = null
            val result =
                withIosCanvasExportFile(bytes, "board.png") { url ->
                    file = url
                    assertContentEquals(bytes, PlatformFile(url).readBytes())
                    true
                }
            assertTrue(result)
            assertFalse(PlatformFile(requireNotNull(file)).exists())
            assertFalse(PlatformFile(requireNotNull(file?.URLByDeletingLastPathComponent)).exists())
        }

    @Test
    fun `identical suggestions are isolated and cancellation cleans only its own staging`() =
        runTest {
            val entered = CompletableDeferred<NSURL>()
            var canceledFile: NSURL? = null
            val pending =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    withIosCanvasExportFile(byteArrayOf(1, 2, 3), "same.png") { url ->
                        canceledFile = url
                        entered.complete(url)
                        awaitCancellation()
                    }
                }
            val first = entered.await()
            withIosCanvasExportFile(byteArrayOf(4, 5, 6), "same.png") { second ->
                assertNotEquals(first.path, second.path)
                assertEquals(first.lastPathComponent, second.lastPathComponent)
                pending.cancel()
                pending.join()
                assertTrue(pending.isCancelled)
                assertFalse(PlatformFile(requireNotNull(canceledFile)).exists())
                assertContentEquals(byteArrayOf(4, 5, 6), PlatformFile(second).readBytes())
            }
        }

    @Test
    fun `export failure preserves the original error and removes staging`() =
        runTest {
            var file: NSURL? = null
            val failure =
                assertFailsWith<IllegalStateException> {
                    withIosCanvasExportFile(byteArrayOf(7), "../private/output.bin") { url ->
                        file = url
                        assertFalse(requireNotNull(url.lastPathComponent).contains('/'))
                        error("native export failed")
                    }
                }
            assertEquals("native export failed", failure.message)
            assertFalse(PlatformFile(requireNotNull(file)).exists())
            assertFalse(PlatformFile(requireNotNull(file?.URLByDeletingLastPathComponent)).exists())
        }

    @Test
    fun `empty and oversized exports are rejected before staging`() =
        runTest {
            var presented = false
            assertFailsWith<IllegalArgumentException> { withIosCanvasExportFile(byteArrayOf(), "file.bin") { presented = true } }
            assertFailsWith<IllegalArgumentException> {
                withIosCanvasExportFile(ByteArray(CanvasAssetLimits.MAX_EXPORT_BYTES + 1), "file.bin") {
                    presented =
                        true
                }
            }
            assertFalse(presented)
        }
}
