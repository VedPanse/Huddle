package com.kotlinfoundation.koko.presentation.components.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasShapeKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget

internal fun canvasWorkspacePreviewElements(): List<CanvasElement> =
    listOf(
        previewFrame(),
        previewTitle(),
        previewNote(),
        previewInk(),
        previewEllipse(),
        previewDice(),
    )

private fun previewFrame(): CanvasElement =
    CanvasElement(
        "frame",
        "alex",
        CanvasBounds(
            x = 120.0,
            y = 140.0,
            width = 1000.0,
            height = 640.0,
        ),
        CanvasContent.Frame("SATURDAY, UNPLANNED"),
        zIndex = 0,
        version = 1,
    )

private fun previewTitle(): CanvasElement =
    CanvasElement(
        "title",
        "alex",
        CanvasBounds(
            x = 180.0,
            y = 180.0,
            width = 600.0,
            height = 80.0,
        ),
        CanvasContent.Text(
            "Good things start here.",
            colorArgb = 0xFFF2F1EB,
            fontSize = 32.0,
        ),
        zIndex = 1,
        version = 1,
    )

private fun previewNote(): CanvasElement =
    CanvasElement(
        "note",
        "mia",
        CanvasBounds(
            x = 190.0,
            y = 340.0,
            width = 250.0,
            height = 230.0,
        ),
        CanvasContent.Note("No agenda.\nJust us, a few ideas,\nand the whole afternoon."),
        rotationDegrees = -4.0,
        zIndex = 2,
        version = 1,
    )

private fun previewInk(): CanvasElement =
    CanvasElement(
        "ink",
        "alex",
        CanvasBounds(
            x = 530.0,
            y = 340.0,
            width = 370.0,
            height = 180.0,
        ),
        CanvasContent.Ink(
            listOf(
                CanvasPoint(
                    x = 0.0,
                    y = 0.65,
                ),
                CanvasPoint(
                    x = 0.15,
                    y = 0.3,
                ),
                CanvasPoint(
                    x = 0.3,
                    y = 0.7,
                ),
                CanvasPoint(
                    x = 0.5,
                    y = 0.15,
                ),
                CanvasPoint(
                    x = 0.7,
                    y = 0.8,
                ),
                CanvasPoint(
                    x = 0.85,
                    y = 0.25,
                ),
                CanvasPoint(
                    x = 1.0,
                    y = 0.6,
                ),
            ),
            colorArgb = 0xFFA9F4C5,
            width = 4.0,
        ),
        zIndex = 3,
        version = 1,
    )

private fun previewEllipse(): CanvasElement =
    CanvasElement(
        "ellipse",
        "mia",
        CanvasBounds(
            x = 750.0,
            y = 550.0,
            width = 190.0,
            height = 140.0,
        ),
        CanvasContent.Shape(
            CanvasShapeKind.ELLIPSE,
            fillArgb = 0x1239AE7C,
            strokeArgb = 0xFF93ACFF,
        ),
        rotationDegrees = -12.0,
        zIndex = 4,
        version = 1,
    )

private fun previewDice(): CanvasElement =
    CanvasElement(
        "dice",
        "sam",
        CanvasBounds(
            x = 510.0,
            y = 580.0,
            width = 160.0,
            height = 160.0,
        ),
        CanvasContent.Widget(CanvasWidget.Dice(value = 4)),
        zIndex = 5,
        version = 1,
    )
