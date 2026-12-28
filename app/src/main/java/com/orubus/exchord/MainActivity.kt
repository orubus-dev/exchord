package com.orubus.exchord

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView

/**
 * exchord — Discord on your terms. Three lanes, one app:
 *
 *   CHATS — the native client: remote-auth login (approve it in your own
 *           Discord app), the real API + gateway, live messages.
 *   WEB   — discord.com IS the endpoint: the full web client in a WebView,
 *           your session, voice/video, uploads.
 *   BOT   — the developer-portal route: official REST under your bot token.
 *
 * The website (and its app) is the endpoint — nothing rides through a
 * third party. Same philosophy as exwa: the client is yours.
 */
class MainActivity : Activity() {

    private lateinit var chatLane: ChatLane
    private lateinit var webLane: WebLane
    private lateinit var botLane: BotLane
    private lateinit var container: FrameLayout
    private lateinit var banner: TextView
    private var chips = HashMap<String, TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#14181F"))

        root.addView(buildTopBar(), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        container = FrameLayout(this)
        root.addView(container, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        banner = TextView(this)
        banner.text = getString(R.string.offline_banner)
        banner.textSize = 12f
        banner.setTextColor(Color.parseColor("#F23F43"))
        banner.gravity = Gravity.CENTER
        banner.setPadding(0, Web.dp(this, 6), 0, Web.dp(this, 6))
        banner.visibility = View.GONE
        root.addView(banner, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        setContentView(root)

        chatLane = ChatLane(this)
        container.addView(chatLane)
        webLane = WebLane(this)
        webLane.visibility = View.GONE
        container.addView(webLane)
        botLane = BotLane(this)
        botLane.visibility = View.GONE
        container.addView(botLane)

        showLane("CHATS")
        watchNetwork()
    }

    private fun buildTopBar(): View {
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(Web.dp(this, 14), Web.dp(this, 10), Web.dp(this, 14), Web.dp(this, 10))
        bar.setBackgroundColor(Color.parseColor("#1B1F27"))

        val mark = TextView(this)
        mark.text = getString(R.string.wordmark)
        mark.textSize = 18f
        mark.setTypeface(null, android.graphics.Typeface.BOLD)
        mark.setTextColor(Color.parseColor("#5865F2"))
        bar.addView(mark)

        val spring = View(this)
        bar.addView(spring, LinearLayout.LayoutParams(0, 1, 1f))

        bar.addView(chip("CHATS") { showLane("CHATS") })
        bar.addView(chip("WEB") { showLane("WEB") })
        bar.addView(chip("BOT") { showLane("BOT") })

        val menu = TextView(this)
        menu.text = "⋮"
        menu.textSize = 20f
        menu.setTextColor(Color.parseColor("#8A909C"))
        menu.setPadding(Web.dp(this, 12), Web.dp(this, 4), 0, Web.dp(this, 4))
        menu.setOnClickListener { v -> overflow(v) }
        bar.addView(menu)
        return bar
    }

    private fun chip(label: String, onClick: () -> Unit): TextView {
        val t = TextView(this)
        t.text = label
        t.textSize = 13f
        t.setAllCaps(false)
        t.setPadding(Web.dp(this, 12), Web.dp(this, 6), Web.dp(this, 12), Web.dp(this, 6))
        t.setOnClickListener { onClick() }
        chips[label] = t
        return t
    }

    private fun showLane(lane: String) {
        chatLane.visibility = if (lane == "CHATS") View.VISIBLE else View.GONE
        webLane.visibility = if (lane == "WEB") View.VISIBLE else View.GONE
        botLane.visibility = if (lane == "BOT") View.VISIBLE else View.GONE
        if (lane == "WEB" && webLane.web.url.isNullOrBlank()) webLane.home()
        for ((label, view) in chips) {
            val active = label == lane
            val bg = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = Web.dp(this@MainActivity, 16).toFloat()
                if (active) {
                    setColor(Color.parseColor("#5865F2"))
                } else {
                    setColor(Color.TRANSPARENT)
                    setStroke(1, Color.parseColor("#5865F2"))
                }
            }
            view.background = bg
            view.setTextColor(if (active) Color.WHITE else Color.parseColor("#F2F3F5"))
        }
    }

    private fun overflow(anchor: View) {
        val menu = PopupMenu(this, anchor)
        menu.menu.add("web lane: reload")
        menu.menu.add(if (Store.desktopMode(this)) "web lane: switch to mobile UA" else "web lane: desktop UA")
        menu.menu.add("web lane: open fresh login")
        menu.menu.add("web lane: wipe session")
        menu.setOnMenuItemClickListener { item ->
            when (item.title.toString()) {
                "web lane: reload" -> webLane.web.reload()
                "web lane: desktop UA" -> webLane.setDesktopMode(true)
                "web lane: switch to mobile UA" -> webLane.setDesktopMode(false)
                "web lane: open fresh login" -> webLane.login()
                "web lane: wipe session" -> {
                    Store.wipeWebSession(this)
                    webLane.home()
                }
            }
            true
        }
        menu.show()
    }

    private fun watchNetwork() {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return
        try {
            cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    runOnUiThread { banner.visibility = View.GONE }
                }

                override fun onLost(network: android.net.Network) {
                    runOnUiThread {
                        banner.visibility =
                            if (Web.online(this@MainActivity)) View.GONE else View.VISIBLE
                    }
                }
            })
        } catch (_: Exception) {}
    }

    override fun onBackPressed() {
        if (chatLane.visibility == View.VISIBLE && chatLane.back()) return
        if (webLane.visibility == View.VISIBLE && webLane.back()) return
        super.onBackPressed()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        webLane.forwardActivityResult(requestCode, resultCode, data)
        super.onActivityResult(requestCode, resultCode, data)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        if (requestCode == WebLane.RC_MEDIA) {
            webLane.onRequestPermissionsResult(permissions, grantResults)
        }
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    }

    override fun onPause() {
        super.onPause()
        android.webkit.CookieManager.getInstance().flush()
    }
}
