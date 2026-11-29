package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.util.canvas.IosCanvasExportDestination
import com.kotlinfoundation.koko.util.canvas.classifyIosCanvasExportDestination
import com.kotlinfoundation.koko.util.canvas.iosCanvasExportResult
import platform.Foundation.NSURL
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class IosCanvasExportDestinationTest {
    private val source = NSURL.fileURLWithPath("/tmp/huddle-export-fixture/drawing.txt")

    @Test
    fun `a new destination outside staging confirms the exported copy`() {
        val destination = NSURL.fileURLWithPath("/tmp/Files/drawing.txt")
        assertEquals(IosCanvasExportDestination.DESTINATION, classifyIosCanvasExportDestination(source, listOf(destination)))
        assertTrue(iosCanvasExportResult(source, listOf(destination)).getOrThrow())
    }

    @Test
    fun `source and equivalent normalized paths never confirm a successful export`() {
        val equivalent = NSURL.fileURLWithPath("/tmp/huddle-export-fixture/../huddle-export-fixture/./drawing.txt")
        for (url in listOf(source, equivalent)) {
            assertEquals(IosCanvasExportDestination.SOURCE, classifyIosCanvasExportDestination(source, listOf(url)))
            assertIs<IllegalStateException>(iosCanvasExportResult(source, listOf(url)).exceptionOrNull())
        }
    }

    @Test
    fun `the private staging directory and its descendants are rejected`() {
        val privatePaths =
            listOf(
                "/tmp/huddle-export-fixture",
                "/tmp/huddle-export-fixture/other.txt",
                "/tmp/huddle-export-fixture/subfolder/copy.txt",
            )
        for (path in privatePaths) {
            val url = NSURL.fileURLWithPath(path)
            assertEquals(IosCanvasExportDestination.STAGING, classifyIosCanvasExportDestination(source, listOf(url)))
            assertTrue(iosCanvasExportResult(source, listOf(url)).isFailure)
        }
    }

    @Test
    fun `a different directory sharing the staging prefix is a valid destination`() {
        val destination = NSURL.fileURLWithPath("/tmp/huddle-export-fixture-copy/drawing.txt")
        assertEquals(IosCanvasExportDestination.DESTINATION, classifyIosCanvasExportDestination(source, listOf(destination)))
        assertTrue(iosCanvasExportResult(source, listOf(destination)).getOrThrow())
    }

    @Test
    fun `explicit cancellation stays distinct from an empty selection callback`() {
        assertFalse(iosCanvasExportResult(source, null).getOrThrow())
        assertEquals(IosCanvasExportDestination.MISSING, classifyIosCanvasExportDestination(source, emptyList<NSURL>()))
        assertIs<IllegalStateException>(iosCanvasExportResult(source, emptyList<NSURL>()).exceptionOrNull())
    }

    @Test
    fun `malformed nonfile and multiple destination callbacks fail without throwing`() {
        val destination = NSURL.fileURLWithPath("/tmp/Files/drawing.txt")
        val invalidSelections =
            listOf(
                listOf(null),
                listOf("file:///tmp/Files/drawing.txt"),
                listOf(NSURL.URLWithString("https://example.invalid/drawing.txt")),
                listOf(destination, destination),
            )
        for (selection in invalidSelections) {
            assertEquals(IosCanvasExportDestination.INVALID, classifyIosCanvasExportDestination(source, selection))
            assertIs<IllegalStateException>(iosCanvasExportResult(source, selection).exceptionOrNull())
        }
    }
}
