package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.math.min

/** Small, input-free document renderer for real archives and completed game drawings. */
@Composable
fun CanvasDocumentThumbnail(
    document: CanvasDocument,
    modifier: Modifier = Modifier,
    assets: Map<String, ByteArray> = emptyMap(),
    backgroundColor: Color = CanvasWorkspaceBackground,
) {
    val measurer = rememberTextMeasurer()
    val bounds =
        remember(document) {
            unionBounds(document.elements.map { it.bounds })
                ?: CanvasBounds(x = 0.0, y = 0.0, width = 1024.0, height = 768.0)
        }
    val images =
        remember(document.assetIds, assets) {
            document.elements
                .mapNotNull { (it.content as? CanvasContent.Photo)?.assetId }
                .distinct()
                .mapNotNull { id -> assets[id]?.let { bytes -> runCatching { id to bytes.decodeToImageBitmap() }.getOrNull() } }
                .toMap()
        }
    Canvas(modifier.clipToBounds()) {
        drawRect(backgroundColor)
        val padding = 14.dp.toPx()
        val factor =
            min(
                (size.width - padding * 2).coerceAtLeast(1f) / bounds.width.toFloat(),
                (size.height - padding * 2).coerceAtLeast(1f) / bounds.height.toFloat(),
            )
        translate((size.width - bounds.width.toFloat() * factor) / 2, (size.height - bounds.height.toFloat() * factor) / 2) {
            scale(factor, pivot = Offset.Zero) {
                translate(-bounds.x.toFloat(), -bounds.y.toFloat()) {
                    document.elements.sortedBy { it.zIndex }.forEach { element ->
                        translate(element.bounds.x.toFloat(), element.bounds.y.toFloat()) {
                            rotate(
                                element.rotationDegrees.toFloat(),
                                Offset(
                                    x = element.bounds.width.toFloat() / 2,
                                    y = element.bounds.height.toFloat() / 2,
                                ),
                            ) { drawExportObject(element, images, measurer) }
                        }
                    }
                }
            }
        }
    }
}
