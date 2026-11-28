package com.kotlinfoundation.koko.root

import com.kotlinfoundation.koko.util.isDebug
import com.kotlinfoundation.koko.util.logging.AppLogger
import org.koin.core.KoinApplication
import org.koin.core.context.startKoin

/** Each platform starts local dependencies once. Radio discovery belongs to foreground UI consent. */
object AppInitializer {
    fun initialize(onKoinStart: KoinApplication.() -> Unit) {
        startKoin {
            onKoinStart()
            modules(appModules)
            AppLogger.initialize(isDebug)
        }
    }
}
