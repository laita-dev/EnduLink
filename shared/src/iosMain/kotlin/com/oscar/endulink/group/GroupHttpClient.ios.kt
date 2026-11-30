package com.oscar.endulink.group

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.websocket.WebSockets

actual fun createGroupHttpClient(): HttpClient {
    return HttpClient(Darwin) {
        install(WebSockets) {
            pingInterval = 30_000L
        }
    }
}

actual fun createInternetHttpClient(
    connectTimeoutSec: Long,
    readTimeoutSec: Long
): HttpClient {
    return HttpClient(Darwin) {
        engine {
            configureRequest {
                setTimeoutInterval(readTimeoutSec.coerceIn(3, 30).toDouble())
                setAllowsCellularAccess(true)
            }
        }
    }
}
