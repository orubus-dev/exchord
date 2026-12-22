package com.orubus.exchord

import android.content.Context
import org.json.JSONObject
import java.io.File

/** App-private persistence: the bot token, the web lane's desktop-mode flag. */
object Store {
    private fun file(ctx: Context): File = File(ctx.filesDir, "exchord.json")

    @Synchronized
    fun read(ctx: Context): JSONObject = try {
        JSONObject(file(ctx).readText())
    } catch (_: Exception) {
        JSONObject()
    }

    @Synchronized
    fun write(ctx: Context, obj: JSONObject) {
        file(ctx).writeText(obj.toString())
    }

    fun botToken(ctx: Context): String = read(ctx).optString("botToken", "")
    fun setBotToken(ctx: Context, token: String) {
        val o = read(ctx); o.put("botToken", token); write(ctx, o)
    }

    fun desktopMode(ctx: Context): Boolean = read(ctx).optBoolean("desktopMode", false)
    fun setDesktopMode(ctx: Context, on: Boolean) {
        val o = read(ctx); o.put("desktopMode", on); write(ctx, o)
    }

    /** Wipe the web session: cookies + DOM storage + cache. */
    fun wipeWebSession(ctx: Context) {
        android.webkit.CookieManager.getInstance().removeAllCookies(null)
        android.webkit.CookieManager.getInstance().flush()
        File(ctx.cacheDir, "WebView").deleteRecursively()
        File(ctx.filesDir, "app_webview").deleteRecursively()
    }
}
