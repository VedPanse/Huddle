package com.kotlinfoundation.koko.util

import kotlinx.coroutines.CoroutineDispatcher

/** Platform build mode used by local diagnostic logging. */
internal expect val isDebug: Boolean

/** Desktop keeps its window-oriented gallery even when its window is narrow. */
internal expect val isDesktopPlatform: Boolean

/** Background dispatcher supplied to repositories and native transport adapters through DI. */
expect val defaultAsyncDispatcher: CoroutineDispatcher
