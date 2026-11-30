package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoAdjustments
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoFilter
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasViewport
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import com.kotlinfoundation.koko.util.canvas.encodeCanvasPng

/** A synthetic local color fixture for previewing actual photo decoding and color transforms. */
@Suppress("MagicNumber") // These authored pixel coordinates and colors define a synthetic illustration, not application behavior.
internal fun canvasPhotoPreviewBytes(): ByteArray {
    val bitmap = ImageBitmap(PREVIEW_PHOTO_WIDTH, PREVIEW_PHOTO_HEIGHT)
    CanvasDrawScope().draw(
        Density(1f),
        LayoutDirection.Ltr,
        Canvas(bitmap),
        Size(PREVIEW_PHOTO_WIDTH.toFloat(), PREVIEW_PHOTO_HEIGHT.toFloat()),
    ) {
        drawRect(Brush.linearGradient(listOf(Color(0xFF142946), Color(0xFF805B70), Color(0xFFD79D79)), end = Offset(320f, 200f)))
        drawCircle(Color(0xFFF4C7A0), radius = 29f, center = Offset(240f, 55f))
        drawPath(
            Path().apply {
                moveTo(0f, 160f)
                lineTo(120f, 72f)
                lineTo(210f, 156f)
                lineTo(270f, 108f)
                lineTo(320f, 160f)
                lineTo(320f, 200f)
                lineTo(0f, 200f)
                close()
            },
            Color(0xFF243348),
        )
        drawRect(
            Brush.verticalGradient(listOf(Color(0xFF4D647A), Color(0xFF122536)), startY = 168f, endY = 200f),
            topLeft = Offset(0f, 168f),
            size = Size(320f, 32f),
        )
    }
    return encodeCanvasPng(bitmap)
}

/** Fictional preview content remains separate from real profiles, assets and persistent drafts. */
internal fun canvasPhotoPreviewState(
    compact: Boolean,
    bytes: ByteArray,
): CanvasWorkspaceUiState {
    val photo =
        CanvasElement(
            "photo-preview",
            "alex",
            CanvasBounds(100.0, 100.0, 700.0, 438.0),
            CanvasContent.Photo(
                "photo-colors",
                adjustments =
                    CanvasPhotoAdjustments(
                        brightness = 0.06,
                        contrast = 1.1,
                        saturation = 0.9,
                        warmth = 0.3,
                        filter = CanvasPhotoFilter.WARM,
                    ),
            ),
            version = 1,
        )
    return CanvasWorkspaceUiState(
        shared =
            CanvasWorkspaceSharedState(
                document = CanvasDocument(id = "photo-preview", revision = 1, elements = listOf(photo)),
                userId = "alex",
                assets = mapOf("photo-colors" to bytes),
                isConnected = true,
                isHost = true,
            ),
        viewport =
            CanvasViewport(
                center =
                    CanvasPoint(
                        if (compact) PHOTO_PHONE_CENTER_X else PHOTO_DESKTOP_CENTER_X,
                        if (compact) PHOTO_PHONE_CENTER_Y else PHOTO_DESKTOP_CENTER_Y,
                    ),
                zoom = if (compact) 0.46 else 0.9,
                width = if (compact) 390.0 else 1280.0,
                height = if (compact) 844.0 else 860.0,
            ),
        tool = CanvasTool.SELECT,
        sidebarVisible = false,
        panel = CanvasPanel.PHOTO,
        selection = setOf(photo.id),
    )
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasPhotoPhonePreview() {
    val bytes = remember { canvasPhotoPreviewBytes() }
    CanvasWorkspaceScreen(canvasPhotoPreviewState(compact = true, bytes = bytes), {})
}

@Preview(device = "spec:width=1280dp,height=860dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasPhotoDesktopPreview() {
    val bytes = remember { canvasPhotoPreviewBytes() }
    CanvasWorkspaceScreen(canvasPhotoPreviewState(compact = false, bytes = bytes), {})
}

private const val PREVIEW_PHOTO_WIDTH = 320
private const val PREVIEW_PHOTO_HEIGHT = 200
private const val PHOTO_PHONE_CENTER_X = 450.0
private const val PHOTO_PHONE_CENTER_Y = 730.0
private const val PHOTO_DESKTOP_CENTER_X = 650.0
private const val PHOTO_DESKTOP_CENTER_Y = 410.0
