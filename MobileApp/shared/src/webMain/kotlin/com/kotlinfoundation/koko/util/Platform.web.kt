package com.kotlinfoundation.koko.util

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

internal actual val isDebug: Boolean = false
actual val defaultAsyncDispatcher: CoroutineDispatcher = Dispatchers.Default
