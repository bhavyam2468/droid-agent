package dev.droidagent.core.live

import dev.droidagent.core.live.LiveProtocol.Event
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.TimeUnit

/**
 * One Gemini Live conversation over a WebSocket. Transparently reconnects with the
 * session-resumption handle when the server announces `goAway` (~10 min connection cap).
 * Callbacks arrive on OkHttp's reader thread.
 */
internal class LiveClient(
    private val voice: String,
    private val onEvent: (Event) -> Unit,
    private val onError: (String) -> Unit,
) {
    @Volatile private var socket: WebSocket? = null
    @Volatile private var resumeHandle: String? = null
    @Volatile private var ready = false
    @Volatile private var closed = false

    fun connect() {
        ready = false
        val url = "${LiveConfig.ENDPOINT}?key=${LiveConfig.apiKey}"
        socket = http.newWebSocket(Request.Builder().url(url).build(), Listener())
    }

    /** Drops audio silently until the session is ready; mic frames are disposable. */
    fun sendAudio(base64Pcm: String) {
        if (ready) socket?.send(LiveProtocol.audio(base64Pcm))
    }

    fun close() {
        closed = true
        socket?.close(NORMAL_CLOSE, null)
        socket = null
    }

    private inner class Listener : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send(LiveProtocol.setup(voice, resumeHandle))
        }

        override fun onMessage(webSocket: WebSocket, text: String) = handle(webSocket, text)

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) = handle(webSocket, bytes.utf8())

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(NORMAL_CLOSE, null)
            if (!closed && webSocket == socket) onError(reason.ifEmpty { "Connection closed ($code)" })
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (!closed && webSocket == socket) onError(t.message ?: "Connection failed")
        }
    }

    private fun handle(webSocket: WebSocket, raw: String) {
        if (closed || webSocket != socket) return
        val events = try {
            LiveProtocol.parse(raw)
        } catch (e: org.json.JSONException) {
            return
        }
        for (event in events) {
            when (event) {
                Event.Ready -> ready = true
                is Event.ResumeHandle -> resumeHandle = event.handle
                Event.GoAway -> {
                    // Swap connections: the old socket is ignored from here on.
                    webSocket.close(NORMAL_CLOSE, null)
                    connect()
                    continue
                }
                else -> Unit
            }
            onEvent(event)
        }
    }

    private companion object {
        const val NORMAL_CLOSE = 1000

        /** Shared across sessions so connection setup reuses the pool and TLS state. */
        val http: OkHttpClient = OkHttpClient.Builder()
            .pingInterval(20, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }
}
