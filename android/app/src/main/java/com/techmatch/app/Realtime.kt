package com.techmatch.app

import io.socket.client.IO
import io.socket.client.Socket

class Realtime(private val prefs: Prefs) {
    private var socket: Socket? = null

    fun connect(onEvent: (String, String) -> Unit) {
        disconnect()
        val options = IO.Options().apply {
            auth = mapOf("token" to prefs.token)
            reconnection = true
            reconnectionAttempts = 10
        }
        socket = IO.socket(Api.SOCKET_URL, options)
        val events = listOf(
            "notification", "bid:new", "bid:accepted",
            "request:updated", "job:created", "job:updated",
        )
        for (event in events) {
            socket?.on(event) { args ->
                onEvent(event, args.firstOrNull()?.toString().orEmpty())
            }
        }
        socket?.connect()
    }

    fun joinRequest(requestId: String) {
        socket?.emit("join-request", requestId)
    }

    fun disconnect() {
        socket?.off()
        socket?.disconnect()
        socket = null
    }
}
