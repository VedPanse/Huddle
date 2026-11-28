package com.kotlinfoundation.koko.util

import kotlinx.coroutines.CoroutineDispatcher

/** Platform build mode used by local diagnostic logging. */
internal expect val isDebug: Boolean

/** Background dispatcher supplied to repositories and native transport adapters through DI. */
expect val defaultAsyncDispatcher: CoroutineDispatcher
