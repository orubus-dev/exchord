package com.orubus.exchord

import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * THE MAIN GATEWAY — wss://gateway.discord.gg v10. IDENTIFY with the user
 * token (intents: GUILDS | GUILD_MESSAGES | MESSAGE_CONTENT — all fine for
 * user accounts), heartbeats per HELLO, live MESSAGE_CREATE dispatch.
 *
 * v1 reconnects with a fresh IDENTIFY (no RESUME) — the UI refetches the
 * open channel on reconnect; simple and unloseable.
 */
class ExGateway(
    private val token: () -> String,
    private val onEvent: (Ev) -> Unit
) {

    sealed class Ev {
        data class Ready(val userId: String, val username: String, val discriminator: String, val avatar: String) : Ev()
        data class MessageCreate(val channelId: String, val messageId: String,
                                 val authorName: String, val content: String) : Ev()
        data class Connection(val connected: Boolean, val detail: String = "") : Ev()
    }

    private val main = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var ws: WebSocket? = null
    private var heartbeat: Thread? = null
    @Volatile private var lastSeq: Int = -1
    @Volatile private var acksSinceBeat = 0
    @Volatile private var closedByUs = false
    @Volatile private var reconnecting = false
    @Volatile private var backoffMs = 1000L
    private val intents = (1 shl 0) or (1 shl 9) or (1 shl 15) // GUILDS | GUILD_MESSAGES | MESSAGE_CONTENT

    fun start() {
        closedByUs = false
        connect()
    }

    fun stop() {
        closedByUs = true
        stopHeartbeat()
        try { ws?.close(1000, "bye") } catch (_: Exception) {}
        ws = null
    }

    private fun connect() {
        if (closedByUs) return
        reconnecting = false
        main.post { onEvent(Ev.Connection(false, "connecting…")) }
        val req = Request.Builder()
            .url("wss://gateway.discord.gg/?v=10&encoding=json")
            .header("User-Agent", WebLane.DESKTOP_UA)
            .build()
        ws = http.newWebSocket(req, listener)
    }

    private fun reconnect(reason: String) {
        stopHeartbeat()
        if (closedByUs || reconnecting) return   // one reconnect in flight, ever
        reconnecting = true
        main.post { onEvent(Ev.Connection(false, "reconnecting ($reason)")) }
        Thread {
            try { Thread.sleep(backoffMs) } catch (_: InterruptedException) { return@Thread }
            backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
            connect()
        }.start()
    }

    private fun identify() {
        val d = JSONObject()
            .put("token", token())
            .put("intents", intents)
            .put("properties", JSONObject()
                .put("os", "android")
                .put("browser", "exchord")
                .put("device", "exchord"))
        ws?.send(JSONObject().put("op", 2).put("d", d).toString())
    }

    private fun stopHeartbeat() {
        heartbeat?.interrupt()
        heartbeat = null
    }

    private fun startHeartbeat(intervalMs: Long) {
        stopHeartbeat()
        heartbeat = Thread {
            while (!Thread.currentThread().isInterrupted && ws != null) {
                try {
                    acksSinceBeat = 0
                    val d = if (lastSeq >= 0) lastSeq else JSONObject.NULL
                    ws?.send(JSONObject().put("op", 1).put("d", d).toString())
                    Thread.sleep(intervalMs)
                    if (acksSinceBeat <= 0) {
                        try { ws?.close(4000, "zombie") } catch (_: Exception) {}
                        break
                    }
                } catch (_: InterruptedException) { break }
            }
        }.apply { isDaemon = true; start() }
    }

    private fun send(json: JSONObject) { ws?.send(json.toString()) }

    private val listener = object : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) {
            val msg = try { JSONObject(text) } catch (_: Exception) { return }
            // CRASH GUARD: exceptions from this callback are NOT caught by OkHttp
            // and would kill the process. A weird frame must never be fatal.
            try {
                handleFrame(msg)
            } catch (e: Exception) {
                main.post { onEvent(Ev.Connection(false, "gateway protocol error — kept alive")) }
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            reconnect(t.message ?: "network error")
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            reconnect("closed $code")
        }
    }

    private fun handleFrame(msg: JSONObject) {
        val op = msg.optInt("op", -1)
        val seq = msg.optInt("s", -1)
        if (seq >= 0) lastSeq = seq

        when (op) {
            10 -> { // HELLO
                val interval = msg.optJSONObject("d")?.optLong("heartbeat_interval", 41250L) ?: 41250L
                identify()
                startHeartbeat(interval)
            }
            11 -> acksSinceBeat++ // heartbeat ack
            0 -> { // dispatch
                val t = msg.optString("t")
                val d = msg.optJSONObject("d") ?: return
                when (t) {
                    "READY" -> {
                        backoffMs = 1000L
                        val u = d.optJSONObject("user") ?: JSONObject()
                        main.post {
                            onEvent(Ev.Ready(
                                u.optString("id"),
                                u.optString("username"),
                                u.optString("discriminator", "0"),
                                u.optString("avatar", "")))
                            onEvent(Ev.Connection(true))
                        }
                    }
                    "MESSAGE_CREATE" -> {
                        val author = d.optJSONObject("author") ?: JSONObject()
                        val e = Ev.MessageCreate(
                            d.optString("channel_id"),
                            d.optString("id"),
                            author.optString("username", "?"),
                            d.optString("content", ""))
                        main.post { onEvent(e) }
                    }
                }
            }
        }
    }
}
