package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.presentation.canvas.resolveCanvasExportAssets
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CanvasExportAssetsTest {
    @Test
    fun `export includes photos outside the display cache and waits for missing requested assets`() =
        runTest {
            val document =
                CanvasDocument(
                    elements =
                        (0..32).map { index ->
                            CanvasElement("photo-$index", "self", CanvasBounds(0.0, 0.0, 100.0, 100.0), CanvasContent.Photo("asset-$index"))
                        },
                )
            val available = (0..31).associate { "asset-$it" to asset("asset-$it") }.toMutableMap()
            val requests = mutableListOf<String>()
            val resolved =
                resolveCanvasExportAssets(
                    document,
                    load = { available[it] },
                    request = {
                        requests += it
                        available[it] = asset(it)
                    },
                )
            assertEquals(33, resolved.size)
            assertEquals(listOf("asset-32"), requests)
        }

    @Test
    fun `missing photos fail export rather than producing an incomplete image`() =
        runTest {
            val document =
                CanvasDocument(
                    elements = listOf(CanvasElement("photo", "self", CanvasBounds(0.0, 0.0, 100.0, 100.0), CanvasContent.Photo("missing"))),
                )
            var requests = 0
            assertFailsWith<IllegalStateException> {
                resolveCanvasExportAssets(document, load = { null }, request = { requests++ }, timeoutMillis = 200)
            }
            assertEquals(1, requests)
        }

    private fun asset(id: String) = CanvasAsset(id, "photo.jpg", "image/jpeg", 100, 100, "0".repeat(64), listOf(1, 2, 3).map(Int::toByte))
}
