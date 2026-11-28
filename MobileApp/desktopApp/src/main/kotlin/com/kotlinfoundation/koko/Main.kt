package com.kotlinfoundation.koko

import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.kotlinfoundation.koko.root.App
import com.kotlinfoundation.koko.root.AppConfiguration
import com.kotlinfoundation.koko.root.AppInitializer
import io.github.vinceglb.filekit.FileKit

fun main() {
    System.setProperty("java.util.logging.SimpleFormatter.format", $$"%5$s%6$s%n")
    val nearbyDemo = System.getenv("HUDDLE_NEARBY_DEMO") == "1"

    if (AppConfiguration.LOCAL_DRAWING_PROTOTYPE) FileKit.init("com.kotlinfoundation.koko")
    AppInitializer.initialize {}
    application {
        val windowIcon = remember {
            val source = checkNotNull(Thread.currentThread().contextClassLoader.getResourceAsStream("huddle-window-icon.png")) {
                "The bundled Huddle window icon is missing."
            }
            source.use { BitmapPainter(loadImageBitmap(it)) }
        }
        Window(
            onCloseRequest = ::exitApplication,
            title = if (nearbyDemo) "Huddle · Nearby demo" else "Huddle",
            icon = windowIcon,
            state = rememberWindowState(width = 1200.dp, height = 840.dp),
        ) {
            App(nearbyDemo = nearbyDemo)
        }
    }
}
