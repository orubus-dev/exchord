package com.orubus.exchord

import android.content.Context
import org.json.JSONObject
import java.io.File

/** App-private persistence: native-lane session + bot token + web lane prefs. */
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

    // ----- native client session (remote-auth / pasted token) -----

    fun userToken(ctx: Context): String = read(ctx).optString("userToken", "")
    fun userId(ctx: Context): String = read(ctx).optString("userId", "")
    fun userName(ctx: Context): String = read(ctx).optString("userName", "")
    fun userAvatar(ctx: Context): String = read(ctx).optString("userAvatar", "")

    fun setLoggedIn(ctx: Context, token: String, id: String, name: String, avatar: String) {
        val o = read(ctx)
        o.put("userToken", token)
        o.put("userId", id)
        o.put("userName", name)
        o.put("userAvatar", avatar)
        write(ctx, o)
    }

    fun setLoggedOut(ctx: Context) {
        val o = read(ctx)
        o.remove("userToken")
        o.remove("userId")
        o.remove("userName")
        o.remove("userAvatar")
        write(ctx, o)
    }

    // ----- bot lane -----

    fun botToken(ctx: Context): String = read(ctx).optString("botToken", "")
    fun setBotToken(ctx: Context, token: String) {
        val o = read(ctx); o.put("botToken", token); write(ctx, o)
    }

    // ----- web lane -----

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
