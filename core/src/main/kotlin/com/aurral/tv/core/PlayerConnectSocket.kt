package com.aurral.tv.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Aurral's live socket as one signed-in session, for remote playback. Both
 * callbacks arrive on the socket's own thread.
 */
class PlayerConnectSocket(
    http: OkHttpClient,
    private val session: Session,
    /** Each time the socket is signed in and subscribed, the first time and after a drop. */
    private val onConnected: () -> Unit,
    private val onMessage: (ConnectMessage) -> Unit,
    private val retryBaseMs: Long = 1_000,
) {
    // A connection that dies without a close, as on a network change, only
    // shows up as a ping without an answer.
    private val client = http.newBuilder().pingInterval(30, TimeUnit.SECONDS).build()

    @Volatile private var live: WebSocket? = null
    @Volatile private var attempts = 0

    /** Sends [message], or returns false while the socket is down. */
    fun send(message: String): Boolean = live?.send(message) == true

    /** Stays connected until cancelled, or until the server refuses the session. */
    suspend fun run() {
        val request = request() ?: return
        while (true) {
            if (connect(request) in REFUSED) return
            delay((retryBaseMs shl attempts.coerceAtMost(5)).coerceAtMost(RETRY_MAX_MS))
            attempts += 1
        }
    }

    private fun request(): Request? {
        val url = "${session.serverUrl.trimEnd('/')}/ws".toHttpUrlOrNull() ?: return null
        return Request.Builder()
            // Aurral takes the token for its socket only here, not in a header.
            .url(url.newBuilder().apply { session.token?.let { addQueryParameter("token", it) } }.build())
            // OkHttp leaves network interceptors, which add these elsewhere, out of sockets.
            .apply { session.headers.forEach { (name, value) -> header(name, value) } }
            .build()
    }

    /** One connection, start to end. Returns the code it closed with, if it got that far. */
    private suspend fun connect(request: Request): Int? = suspendCancellableCoroutine { done ->
        val socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val message = runCatching { AurralJson.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return
                if ((message["type"] as? JsonPrimitive)?.content == "connected") {
                    if (!done.isActive) return
                    attempts = 0
                    live = webSocket
                    webSocket.send(ConnectMessages.subscribe())
                    onConnected()
                    return
                }
                ConnectMessages.read(message)?.let(onMessage)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                end(webSocket, code)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = end(webSocket, code)

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = end(webSocket, null)

            private fun end(webSocket: WebSocket, code: Int?) {
                if (live === webSocket) live = null
                if (done.isActive) done.resume(code)
            }
        })
        done.invokeOnCancellation {
            if (live === socket) live = null
            // Says goodbye if it can, so the TV leaves the others' lists at once.
            if (!socket.close(1000, null)) socket.cancel()
        }
    }

    private companion object {
        const val RETRY_MAX_MS = 30_000L
        /** A token the server doesn't know, and a suspended account. Trying again won't change either. */
        val REFUSED = setOf(4401, 4403)
    }
}
