package com.kotlinfoundation.koko.data.source.remote

import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.WebSockets

/** WebSocket client for the retained internal LAN transport and its integration tests. */
object HttpClientFactory {
    fun localRoom() =
        HttpClient {
            // OkHttp cannot change its WebSocket frame limit through this plugin. The local API
            // validates incoming/outgoing payload sizes, and the host enforces the wire-frame bound.
            install(WebSockets)
        }
}
