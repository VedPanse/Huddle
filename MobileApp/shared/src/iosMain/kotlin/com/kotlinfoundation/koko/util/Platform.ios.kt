package com.kotlinfoundation.koko.util

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlin.experimental.ExperimentalNativeApi

@OptIn(ExperimentalNativeApi::class)
internal actual val isDebug: Boolean = Platform.isDebugBinary
actual val defaultAsyncDispatcher: CoroutineDispatcher = Dispatchers.IO
internal actual val isDesktopPlatform: Boolean = false
