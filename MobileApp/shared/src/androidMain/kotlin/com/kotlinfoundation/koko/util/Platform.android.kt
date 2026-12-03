package com.kotlinfoundation.koko.util

import com.kotlinfoundation.koko.common.BuildConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

internal actual val isDebug: Boolean = BuildConfig.DEBUG
actual val defaultAsyncDispatcher: CoroutineDispatcher = Dispatchers.IO
internal actual val isDesktopPlatform: Boolean = false
