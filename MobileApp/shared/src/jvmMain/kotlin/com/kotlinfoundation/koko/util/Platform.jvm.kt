package com.kotlinfoundation.koko.util

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

internal actual val isDebug: Boolean
    get() = System.getProperty("app.debug") == "true" || System.getenv("APP_DEBUG") == "true"
actual val defaultAsyncDispatcher: CoroutineDispatcher = Dispatchers.IO
internal actual val isDesktopPlatform: Boolean = true
