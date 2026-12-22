package com.orubus.exchord

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Discord REST (v10) — the developer-portal lane. Bot-token auth only:
 *  everything here is official-API territory; the user session never touches it. */
object BotApi {
    const val BASE = "https://discord.com/api/v10"
    const val UA = "DiscordBot (https://github.com/orubus-dev/exchord, 0.1.0)"

    class ApiErr(val code: Int, message: String) : Exception(message)

    private fun call(token: String, method: String, path: String, body: JSONObject? = null): JSONObject {
        val conn = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.setRequestProperty("Authorization", "Bot $token")
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", "application/json")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code == 429) {
                val retry = try { JSONObject(text).optDouble("retry_after", 1.0) } catch (_: Exception) { 1.0 }
                throw ApiErr(429, "rate limited — retry in %.1fs".format(retry))
            }
            if (code !in 200..299) {
                val msg = try {
                    val o = JSONObject(text)
                    o.optString("message").ifBlank { o.optString("error", "HTTP $code") }
                } catch (_: Exception) { "HTTP $code" }
                throw ApiErr(code, msg)
            }
            if (text.isBlank() || text.trim().startsWith("[")) {
                val arr = if (text.isBlank()) JSONArray() else JSONArray(text)
                return JSONObject().put("array", arr)
            }
            return JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }

    /** GET /users/@me — identity of the bot. */
    fun verify(token: String): JSONObject = call(token, "GET", "/users/@me")

    /** GET /users/@me/guilds — servers the bot is in. */
    fun guilds(token: String): JSONArray = call(token, "GET", "/users/@me/guilds?limit=100").getJSONArray("array")

    /** GET /guilds/{id}/channels — text channels of one server. */
    fun guildChannels(token: String, guildId: String): JSONArray =
        call(token, "GET", "/guilds/$guildId/channels").getJSONArray("array")

    /** GET /channels/{id}/messages — newest first. */
    fun messages(token: String, channelId: String, limit: Int = 25): JSONArray =
        call(token, "GET", "/channels/$channelId/messages?limit=$limit").getJSONArray("array")

    /** POST /channels/{id}/messages — one text message. */
    fun send(token: String, channelId: String, content: String): JSONObject =
        call(token, "POST", "/channels/$channelId/messages", JSONObject().put("content", content))
}
