package com.orubus.exchord

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The user lane's REST client — the same API the Discord web client talks to,
 * with the user's own token (raw Authorization header, no Bot prefix).
 * One worker thread, serial requests, 429 → surface retry_after.
 */
class ExApi {

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val pool = Executors.newSingleThreadExecutor()
    private val json = "application/json; charset=utf-8".toMediaType()

    class ApiErr(val code: Int, message: String) : Exception(message)

    private fun call(token: String, method: String, path: String, body: JSONObject? = null): String {
        val b = Request.Builder()
            .url("https://discord.com/api/v9$path")
            .header("Authorization", token)
            .header("User-Agent", WebLane.DESKTOP_UA)
            .header("Accept", "application/json")
        if (body != null) b.post(body.toString().toRequestBody(json))
        val resp = http.newCall(b.build()).execute()
        resp.use {
            val text = it.body?.string() ?: ""
            if (it.code == 429) {
                val retry = try { JSONObject(text).optDouble("retry_after", 1.0) } catch (_: Exception) { 1.0 }
                throw ApiErr(429, "rate limited — %.1fs".format(retry))
            }
            if (it.code !in 200..299) {
                val msg = try {
                    JSONObject(text).optString("message").ifBlank { "HTTP ${it.code}" }
                } catch (_: Exception) { "HTTP ${it.code}" }
                throw ApiErr(it.code, msg)
            }
            return text
        }
    }

    private fun getArray(token: String, path: String): JSONArray = JSONArray(call(token, "GET", path))
    private fun getObj(token: String, path: String): JSONObject = JSONObject(call(token, "GET", path))

    /** GET /users/@me — the logged-in identity. */
    fun me(token: String): JSONObject = getObj(token, "/users/@me")

    /** GET /users/@me/guilds — servers in common. */
    fun guilds(token: String): JSONArray = getArray(token, "/users/@me/guilds?limit=100")

    /** GET /guilds/{id}/channels — text channels of one server. */
    fun guildChannels(token: String, guildId: String): JSONArray =
        getArray(token, "/guilds/$guildId/channels")

    /** GET /channels/{id}/messages — newest first. */
    fun messages(token: String, channelId: String, limit: Int = 50): JSONArray =
        getArray(token, "/channels/$channelId/messages?limit=$limit")

    /** POST /channels/{id}/messages — send one text message. */
    fun send(token: String, channelId: String, content: String): JSONObject =
        JSONObject(call(token, "POST", "/channels/$channelId/messages",
            JSONObject().put("content", content)))

    fun shutdown() {
        pool.shutdownNow()
        http.dispatcher.executorService.shutdown()
    }
}
