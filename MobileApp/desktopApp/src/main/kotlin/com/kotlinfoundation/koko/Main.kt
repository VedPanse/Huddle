package com.kotlinfoundation.koko

import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.kotlinfoundation.koko.root.App
import com.kotlinfoundation.koko.root.AppInitializer
import io.github.vinceglb.filekit.FileKit
import org.jetbrains.skia.Image
import java.awt.GraphicsEnvironment
import java.awt.Rectangle

fun main() {
    System.setProperty("java.util.logging.SimpleFormatter.format", $$"%5$s%6$s%n")
    val nearbyDemo = System.getenv("HUDDLE_NEARBY_DEMO") == "1"

    FileKit.init("com.kotlinfoundation.koko")
    AppInitializer.initialize {}
    application {
        val initialBounds = remember { initialWindowBounds() }
        val windowIcon =
            remember {
                val source =
                    checkNotNull(Thread.currentThread().contextClassLoader.getResourceAsStream("huddle-window-icon.png")) {
                        "The bundled Huddle window icon is missing."
                    }
                source.use { BitmapPainter(Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap()) }
            }
        Window(
            onCloseRequest = ::exitApplication,
            title = if (nearbyDemo) "Huddle · Nearby demo" else "Huddle",
            icon = windowIcon,
            state =
                rememberWindowState(
                    width = initialBounds.width.dp,
                    height = initialBounds.height.dp,
                    position = WindowPosition(initialBounds.x.dp, initialBounds.y.dp),
                ),
        ) {
            App(nearbyDemo = nearbyDemo)
        }
    }
}

/** Fits the first window inside the primary display's work area, including taskbar insets. */
private fun initialWindowBounds(): Rectangle {
    val available = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
    val width = minOf(1200, available.width).coerceAtLeast(1)
    val height = minOf(840, available.height).coerceAtLeast(1)
    return Rectangle(
        available.x + (available.width - width) / 2,
        available.y + (available.height - height) / 2,
        width,
        height,
    )
}
