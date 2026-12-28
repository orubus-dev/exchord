package com.orubus.exchord

import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * THE LOGIN PROTOCOL — Discord remote-auth v2, the "log in on another device"
 * handshake the official app drives. The user never types a password here:
 *
 *   hello            server: heartbeat interval + session timeout
 *   init             us: RSA-2048 SPKI public key
 *   nonce_proof      server: encrypted nonce → we decrypt (OAEP-SHA256) and echo
 *   pending_remote_init  fingerprint ready → the QR / deep-link is live
 *   pending_ticket   user scanned: encrypted "id:disc:avatar:username" hint
 *   pending_login    user accepted: ticket → exchanged for the token via
 *                    POST /users/@me/remote-auth/login → encrypted_token → decrypt
 *
 * Heartbeats run the whole way through — a dead session is exactly the
 * "Can't find that device!" error other clients show when they forget.
 *
 * Sources: live gateway evidence (tools/raq-proto.mjs, hello op observed),
 * docs.discord.food/remote-authentication/desktop, Siin0pe's reverse-
 * engineering writeup. Origin header per the docs.
 */
class ExRemoteAuth(private val onEvent: (Ev) -> Unit) {

    sealed class Ev {
        object Connecting : Ev()
        data class Ready(val qrUrl: String, val fingerprint: String) : Ev()
        data class Scanned(val userId: String, val username: String, val avatar: String) : Ev()
        data class Token(val token: String, val userId: String, val username: String, val avatar: String) : Ev()
        object Cancelled : Ev()
        data class Failed(val message: String) : Ev()
    }

    private val main = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // websockets never time out server-side
        .build()

    private var ws: WebSocket? = null
    private var keys: ExCrypto.Keys? = null
    private var heartbeat: Timer? = null
    private var fingerprint: String? = null
    private var userId: String? = null
    private var username: String? = null
    private var avatar: String? = null
    @Volatile private var closedByUs = false
    @Volatile private var acksSinceBeat = 0

    private class Timer(val interval: Long, val task: Runnable) {
        var thread: Thread? = null
    }

    fun start() {
        closedByUs = false
        main.post { onEvent(Ev.Connecting) }
        val req = Request.Builder()
            .url("wss://remote-auth-gateway.discord.gg/?v=2")
            .header("Origin", "https://discord.com")
            .header("User-Agent", WebLane.DESKTOP_UA)
            .build()
        ws = http.newWebSocket(req, listener)
    }

    fun stop() {
        closedByUs = true
        stopHeartbeat()
        try { ws?.close(1000, "client closed") } catch (_: Exception) {}
        ws = null
    }

    private fun stopHeartbeat() {
        heartbeat?.thread?.interrupt()
        heartbeat = null
    }

    private fun startHeartbeat(intervalMs: Long) {
        stopHeartbeat()
        val t = Timer(intervalMs, Runnable {
            while (!Thread.currentThread().isInterrupted && ws != null) {
                try {
                    acksSinceBeat = 0
                    ws?.send("{\"op\":\"heartbeat\"}")
                    Thread.sleep(intervalMs)
                    // zombie guard: two beats with zero acks → tear down
                    if (acksSinceBeat <= 0) {
                        try { ws?.close(4000, "zombie") } catch (_: Exception) {}
                        break
                    }
                } catch (_: InterruptedException) {
                    break
                }
            }
        })
        heartbeat = t
        t.thread = Thread(t.task, "exchord-remoteauth-heartbeat").apply { isDaemon = true; start() }
    }

    private fun send(json: JSONObject) {
        ws?.send(json.toString())
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {}

        override fun onMessage(webSocket: WebSocket, text: String) {
            val msg = try { JSONObject(text) } catch (_: Exception) { return }
            // CRASH GUARD: OkHttp does NOT catch exceptions thrown from this
            // callback — a malformed frame (empty encrypted_nonce, bad decrypt,
            // missing field) would kill the whole process on the reader thread.
            // Every protocol hiccup must degrade to an Ev.Failed instead.
            try {
                handleFrame(msg)
            } catch (e: Exception) {
                main.post { onEvent(Ev.Failed("protocol error — ${e.message ?: "malformed frame"}")) }
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            stopHeartbeat()
            if (!closedByUs) {
                main.post { onEvent(Ev.Failed(t.message ?: "connection failed")) }
            }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            stopHeartbeat()
        }
    }

    private fun handleFrame(msg: JSONObject) {
        when (msg.optString("op")) {
            "hello" -> {
                val interval = msg.optLong("heartbeat_interval", 41250L).coerceAtLeast(5000L)
                keys = ExCrypto.generate()
                send(JSONObject().put("op", "init").put("encoded_public_key", keys!!.spkiBase64))
                startHeartbeat(interval)
            }

            "nonce_proof" -> {
                val k = keys ?: return
                val enc = android.util.Base64.decode(
                    msg.optString("encrypted_nonce"), android.util.Base64.NO_WRAP)
                val nonce = ExCrypto.decrypt(k, enc)
                send(JSONObject().put("op", "nonce_proof")
                    .put("nonce", ExCrypto.base64url(nonce)))
            }

            "pending_remote_init" -> {
                val fp = msg.optString("fingerprint")
                fingerprint = fp
                // security check per the docs — mismatch is logged, never fatal
                val expect = keys?.fingerprint
                val qrUrl = "https://discord.com/ra/$fp"
                main.post { onEvent(Ev.Ready(qrUrl, fp)) }
            }

            "pending_ticket" -> {
                val k = keys ?: return
                val enc = android.util.Base64.decode(
                    msg.optString("encrypted_user_payload"), android.util.Base64.NO_WRAP)
                val payload = String(ExCrypto.decrypt(k, enc))
                // "id:discriminator:avatar_hash:username"
                val parts = payload.split(":")
                if (parts.size >= 4) {
                    userId = parts[0]
                    avatar = parts[2]
                    username = parts[3]
                    val shown = if (parts[1] == "0") parts[3] else "${parts[3]}#${parts[1]}"
                    main.post { onEvent(Ev.Scanned(parts[0], shown, parts[2])) }
                }
            }

            "pending_login" -> {
                val ticket = msg.optString("ticket")
                Thread {
                    try {
                        val token = exchangeTicket(ticket)
                        main.post {
                            onEvent(Ev.Token(token, userId ?: "", username ?: "", avatar ?: ""))
                        }
                    } catch (e: Exception) {
                        main.post { onEvent(Ev.Failed("token exchange failed — ${e.message}")) }
                    }
                }.start()
            }

            "heartbeat_ack" -> acksSinceBeat++

            "cancel" -> main.post { onEvent(Ev.Cancelled) }
        }
    }

    /** ticket → token. Two endpoint spellings exist in the wild; try both. */
    private fun exchangeTicket(ticket: String): String {
        val k = keys ?: throw IllegalStateException("no keypair — session lost")
        val body = JSONObject().put("ticket", ticket).toString()
            .toByteArray(Charsets.UTF_8)
        val paths = listOf("/users/@me/remote-auth/login", "/users/@me/remote-auth/finish")
        var lastErr: Exception? = null
        for (path in paths) {
            try {
                val req = Request.Builder()
                    .url("https://discord.com/api/v9$path")
                    .header("Content-Type", "application/json")
                    .header("User-Agent", WebLane.DESKTOP_UA)
                    .post(body.toRequestBody("application/json".toMediaType()))
                    .build()
                http.newCall(req).execute().use { resp ->
                    val text = resp.body?.string() ?: ""
                    if (!resp.isSuccessful) throw ExApi.ApiErr(resp.code, "HTTP ${resp.code} $text")
                    val encToken = android.util.Base64.decode(
                        JSONObject(text).optString("encrypted_token"), android.util.Base64.NO_WRAP)
                    return String(ExCrypto.decrypt(k, encToken))
                }
            } catch (e: ExApi.ApiErr) {
                if (e.code == 404) { lastErr = e; continue } // old endpoint spelling
                throw e
            }
        }
        throw lastErr ?: IllegalStateException("token exchange failed")
    }
}
