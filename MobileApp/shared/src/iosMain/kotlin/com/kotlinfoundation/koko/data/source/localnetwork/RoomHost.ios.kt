package com.kotlinfoundation.koko.data.source.localnetwork

import kotlinx.coroutines.CoroutineDispatcher

actual fun createRoomHost(dispatcher: CoroutineDispatcher): RoomHost = UnavailableRoomHost()
