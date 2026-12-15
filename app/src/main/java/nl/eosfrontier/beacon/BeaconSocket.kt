package nl.eosfrontier.beacon

import android.os.Handler
import android.os.Looper
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * A minimal, listen-only Socket.IO client for Beacon (Socket.IO v4 server, Engine.IO protocol 4).
 *
 * It speaks the wire protocol directly over an OkHttp WebSocket instead of using
 * socket.io-client-java, whose 2.x line still ships OkHttp 3 and has a reported Android 14 problem.
 * A listen-only client only needs a handful of packet types:
 *
 * - `0{json}` open (carries pingInterval / pingTimeout), answered with `40` to join the default namespace
 * - `40{json}` namespace joined
 * - `2` ping from the server, answered with `3`
 * - `42[...]` an event: `["eventName", arg1, ...]`
 * - `41` / `1` disconnect / close
 *
 * Callbacks arrive on the main thread. One instance is one connection attempt; make a new one to reconnect.
 */
class BeaconSocket(private val baseUrl: String, private val listener: Listener) {

    /** Receives connection changes and Beacon events, on the main thread. */
    interface Listener {
        fun onConnected()
        fun onDisconnected(reason: String)
        fun onEvent(name: String, args: JSONArray)
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var webSocket: WebSocket
    private var closed = false
    private var pingIntervalMs = 25_000L
    private var pingTimeoutMs = 20_000L

    /** When the server last pinged us (elapsed wall-clock millis), or 0 before the first ping. */
    @Volatile
    var lastPingAt = 0L
        private set

    private val watchdog = Runnable { fail("no ping for ${(pingIntervalMs + pingTimeoutMs) / 1000} s") }

    /** Opens the connection. Throws [IllegalArgumentException] for an address that isn't http(s). */
    fun connect() {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("socket.io/")
            .addQueryParameter("EIO", "4")
            .addQueryParameter("transport", "websocket")
            .build()
        val request = Request.Builder().url(url).build()
        webSocket = client.newWebSocket(request, socketListener)
    }

    /** Sends an event without arguments, e.g. `emit("requestDynamicData")`. */
    fun emit(event: String) {
        if (!closed) {
            webSocket.send("42" + JSONArray().put(event).toString())
        }
    }

    /** Closes the connection without reporting a disconnect. Call on the main thread. */
    fun close() {
        closed = true
        main.removeCallbacks(watchdog)
        if (::webSocket.isInitialized) {
            webSocket.close(1000, "client closed")
        }
    }

    private val socketListener = object : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) {
            main.post { handlePacket(text) }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            main.post { fail("server closed ($code $reason)") }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            main.post { fail("closed ($code $reason)") }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            val status = if (response != null) " HTTP ${response.code}" else ""
            main.post { fail("${t.javaClass.simpleName}: ${t.message}$status") }
        }
    }

    private fun handlePacket(text: String) {
        if (closed || text.isEmpty()) {
            return
        }
        when (text[0]) {
            '0' -> onOpen(text.substring(1))
            '2' -> onPing()
            '4' -> handleSocketIo(text.substring(1))
            '1' -> fail("engine close packet")
            else -> Unit
        }
    }

    private fun onOpen(json: String) {
        val open = JSONObject(json)
        pingIntervalMs = open.optLong("pingInterval", pingIntervalMs)
        pingTimeoutMs = open.optLong("pingTimeout", pingTimeoutMs)
        AppLog.log("socket", "engine open, ping every ${pingIntervalMs / 1000} s, timeout ${pingTimeoutMs / 1000} s")
        webSocket.send("40")
        armWatchdog()
    }

    private fun onPing() {
        lastPingAt = System.currentTimeMillis()
        webSocket.send("3")
        armWatchdog()
    }

    private fun handleSocketIo(packet: String) {
        if (packet.isEmpty()) {
            return
        }
        when (packet[0]) {
            '0' -> listener.onConnected()
            '1' -> fail("server disconnected this client")
            '2' -> onEventPacket(packet.substring(1))
            '4' -> fail("connect error: ${packet.substring(1)}")
            else -> Unit
        }
    }

    private fun onEventPacket(body: String) {
        // Default namespace, so no "/ns," prefix; skip an optional numeric ack id before the array.
        val start = body.indexOf('[')
        if (start < 0) {
            return
        }
        val array = JSONArray(body.substring(start))
        val name = array.optString(0, "")
        val args = JSONArray()
        for (i in 1 until array.length()) {
            args.put(array.get(i))
        }
        listener.onEvent(name, args)
    }

    private fun armWatchdog() {
        main.removeCallbacks(watchdog)
        main.postDelayed(watchdog, pingIntervalMs + pingTimeoutMs)
    }

    private fun fail(reason: String) {
        if (closed) {
            return
        }
        closed = true
        main.removeCallbacks(watchdog)
        if (::webSocket.isInitialized) {
            webSocket.cancel()
        }
        listener.onDisconnected(reason)
    }

    private companion object {
        /** No read timeout: liveness is checked with Engine.IO pings instead. */
        val client: OkHttpClient = OkHttpClient.Builder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .connectTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
