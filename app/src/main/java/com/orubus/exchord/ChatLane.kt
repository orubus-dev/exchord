package com.orubus.exchord

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * THE CHATS LANE — a real native Discord client, no webview.
 *
 * LOGIN: Discord remote-auth — a QR (and an "Open Discord" deep link) the
 * user approves inside their own official app; the token arrives encrypted.
 * The password never touches exchord. MotionCord proved the flow; exchord
 * implements it end to end (ExRemoteAuth) and keeps the session alive with
 * proper heartbeats so approval never hits "Can't find that device!".
 *
 * CHAT: REST for history/sends, the gateway for live events — servers,
 * channels, messages, composer. Same data the web client sees.
 */
class ChatLane(private val activity: Activity) : LinearLayout(activity) {

    private val pool = Executors.newSingleThreadExecutor()
    private val api = ExApi()
    private var remoteAuth: ExRemoteAuth? = null
    private var gateway: ExGateway? = null

    // login ui
    private lateinit var loginView: LinearLayout
    private lateinit var loginStatus: TextView
    private lateinit var qrImage: ImageView
    private lateinit var openBtn: Button
    private lateinit var retryBtn: Button

    // chat ui
    private lateinit var chatView: LinearLayout
    private lateinit var chatScroll: ScrollView
    private lateinit var chatList: LinearLayout
    private lateinit var meHeader: TextView
    private lateinit var msgInput: EditText

    // state
    private var viewState = "guilds" // guilds | channels | messages
    private var guilds: JSONArray = JSONArray()
    private var channels: JSONArray = JSONArray()
    private var messages: JSONArray = JSONArray()
    private var seenIds = HashSet<String>()
    private var channelId: String? = null
    private var channelName: String? = null

    private val token: String get() = Store.userToken(activity)

    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF14181F.toInt())
        buildLoginView()
        buildChatView()
        if (token.isNotBlank()) showChat() else showLogin()
    }

    // ---------- login ----------

    private fun buildLoginView() {
        loginView = LinearLayout(activity)
        loginView.orientation = VERTICAL
        loginView.setPadding(dp(20), dp(28), dp(20), dp(20))
        loginView.gravity = Gravity.CENTER_HORIZONTAL

        val mark = TextView(activity)
        mark.text = "exchord"
        mark.textSize = 24f
        mark.setTypeface(null, Typeface.BOLD)
        mark.setTextColor(0xFF5865F2.toInt())
        loginView.addView(mark)

        val tag = TextView(activity)
        tag.text = "Your servers. Your terms."
        tag.textSize = 13f
        tag.setTextColor(0xFF8A909C.toInt())
        tag.setPadding(0, dp(4), 0, dp(18))
        loginView.addView(tag)

        loginStatus = TextView(activity)
        loginStatus.text = "connecting to the login gateway…"
        loginStatus.textSize = 14f
        loginStatus.setTextColor(0xFFF2F3F5.toInt())
        loginStatus.gravity = Gravity.CENTER
        loginStatus.setPadding(0, 0, 0, dp(12))
        loginView.addView(loginStatus)

        qrImage = ImageView(activity)
        qrImage.visibility = View.GONE
        loginView.addView(qrImage)

        openBtn = Button(activity)
        openBtn.text = "Open Discord"
        openBtn.setAllCaps(false)
        openBtn.textSize = 15f
        openBtn.setTextColor(0xFF14181F.toInt())
        openBtn.background = round(0xFF5865F2, 12)
        openBtn.setPadding(dp(28), dp(14), dp(28), dp(14))
        openBtn.visibility = View.GONE
        val openLp = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        openLp.setMargins(0, dp(16), 0, 0)
        openBtn.layoutParams = openLp
        openBtn.setOnClickListener { fireDeepLink() }
        loginView.addView(openBtn)

        retryBtn = Button(activity)
        retryBtn.text = "regenerate session"
        retryBtn.setAllCaps(false)
        retryBtn.textSize = 13f
        retryBtn.setTextColor(0xFF8A909C.toInt())
        retryBtn.background = round(0xFF232936, 10)
        retryBtn.setPadding(dp(20), dp(10), dp(20), dp(10))
        retryBtn.visibility = View.GONE
        val rLp = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        rLp.setMargins(0, dp(10), 0, 0)
        retryBtn.layoutParams = rLp
        retryBtn.setOnClickListener { startLogin() }
        loginView.addView(retryBtn)

        val hint = TextView(activity)
        hint.text = "Keep this screen open. Tap Open Discord, accept the prompt in your Discord app, and exchord logs in — the password never touches this app. No Discord app on this phone? Scan the code from Discord on any logged-in device."
        hint.textSize = 12f
        hint.setTextColor(0xFF8A909C.toInt())
        hint.setPadding(0, dp(18), 0, dp(8))
        loginView.addView(hint)

        val tokenHead = TextView(activity)
        tokenHead.text = "advanced — paste a token"
        tokenHead.textSize = 12f
        tokenHead.setTextColor(0xFF5865F2.toInt())
        tokenHead.setPadding(0, dp(20), 0, dp(6))
        loginView.addView(tokenHead)

        val tokenInput = EditText(activity)
        tokenInput.hint = "account token"
        tokenInput.textSize = 12f
        tokenInput.transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
        tokenInput.setTextColor(0xFFF2F3F5.toInt())
        tokenInput.setHintTextColor(0xFF8A909C.toInt())
        tokenInput.background = round(0xFF1B1F27, 12)
        tokenInput.setPadding(dp(12), dp(12), dp(12), dp(12))
        tokenInput.id = View.generateViewId()
        loginView.addView(tokenInput)

        val pasteBtn = Button(activity)
        pasteBtn.text = "log in with token"
        pasteBtn.setAllCaps(false)
        pasteBtn.textSize = 13f
        pasteBtn.setTextColor(0xFFF2F3F5.toInt())
        pasteBtn.background = round(0xFF232936, 10)
        pasteBtn.setPadding(dp(20), dp(10), dp(20), dp(10))
        pasteBtn.setOnClickListener {
            val t = tokenInput.text.toString().trim()
            if (t.isNotBlank()) {
                pool.execute {
                    try {
                        val me = api.me(t)
                        post {
                            Store.setLoggedIn(activity, t,
                                me.optString("id"),
                                me.optString("username"),
                                me.optString("avatar", ""))
                            startGateway()
                            showChat()
                        }
                    } catch (e: Exception) {
                        post { loginStatus.text = "token rejected — ${e.message}" }
                    }
                }
            }
        }
        loginView.addView(pasteBtn)

        addView(loginView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun startLogin() {
        loginStatus.text = "connecting to the login gateway…"
        qrImage.visibility = View.GONE
        openBtn.visibility = View.GONE
        retryBtn.visibility = View.GONE
        remoteAuth?.stop()
        val ra = ExRemoteAuth { ev ->
            when (ev) {
                is ExRemoteAuth.Ev.Connecting -> loginStatus.text = "connecting to the login gateway…"
                is ExRemoteAuth.Ev.Ready -> {
                    loginStatus.text = "waiting for approval — tap Open Discord (or scan the QR)"
                    renderQr(ev.qrUrl)
                    qrImage.visibility = View.VISIBLE
                    openBtn.visibility = View.VISIBLE
                    retryBtn.visibility = View.VISIBLE
                }
                is ExRemoteAuth.Ev.Scanned -> loginStatus.text = "scanned — confirm in your Discord app (as ${ev.username})"
                is ExRemoteAuth.Ev.Token -> {
                    loginStatus.text = "approved — logged in as ${ev.username}"
                    Store.setLoggedIn(activity, ev.token, ev.userId, ev.username, ev.avatar)
                    startGateway()
                    showChat()
                }
                is ExRemoteAuth.Ev.Cancelled -> {
                    loginStatus.text = "cancelled in the Discord app — tap regenerate to try again"
                    retryBtn.visibility = View.VISIBLE
                }
                is ExRemoteAuth.Ev.Failed -> {
                    loginStatus.text = "login failed — ${ev.message}"
                    retryBtn.visibility = View.VISIBLE
                }
            }
        }
        remoteAuth = ra
        ra.start()
    }

    private fun renderQr(url: String) {
        try {
            val size = 560
            val matrix = QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, size, size)
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
            for (x in 0 until size) for (y in 0 until size) {
                bmp.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
            }
            qrImage.setImageBitmap(bmp)
            val lp = LinearLayout.LayoutParams(dp(240), dp(240))
            lp.setMargins(0, dp(8), 0, 0)
            qrImage.layoutParams = lp
        } catch (_: Exception) {
            qrImage.visibility = View.GONE
        }
    }

    /** Fire https://discord.com/ra/<fingerprint> — the Discord app handles it
     *  and shows the "log in on this device?" confirmation. */
    private fun fireDeepLink() {
        val url = currentLoginUrl ?: return
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
        } catch (_: Exception) {
            loginStatus.text = "no app handles the link — scan the QR from a logged-in Discord instead"
        }
    }

    private var currentLoginUrl: String? = null

    // ---------- chat ----------

    private fun buildChatView() {
        chatView = LinearLayout(activity)
        chatView.orientation = VERTICAL
        chatView.visibility = View.GONE

        val head = LinearLayout(activity)
        head.orientation = HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(14), dp(10), dp(14), dp(10))
        head.setBackgroundColor(0xFF1B1F27.toInt())

        meHeader = TextView(activity)
        meHeader.text = "…"
        meHeader.textSize = 15f
        meHeader.setTypeface(null, Typeface.BOLD)
        meHeader.setTextColor(0xFFF2F3F5.toInt())
        head.addView(meHeader)

        val spring = View(activity)
        head.addView(spring, LinearLayout.LayoutParams(0, 1, 1f))

        val out = TextView(activity)
        out.text = "log out"
        out.textSize = 12f
        out.setTextColor(0xFFF23F43.toInt())
        out.setPadding(dp(10), dp(6), 0, dp(6))
        out.setOnClickListener { logout() }
        head.addView(out)

        chatView.addView(head, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        chatScroll = ScrollView(activity)
        chatList = LinearLayout(activity)
        chatList.orientation = VERTICAL
        chatScroll.addView(chatList, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        chatView.addView(chatScroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        val composer = LinearLayout(activity)
        composer.orientation = HORIZONTAL
        composer.setPadding(dp(8), dp(6), dp(8), dp(8))
        msgInput = EditText(activity)
        msgInput.hint = "message…"
        msgInput.textSize = 14f
        msgInput.setTextColor(0xFFF2F3F5.toInt())
        msgInput.setHintTextColor(0xFF8A909C.toInt())
        msgInput.background = round(0xFF1B1F27, 12)
        msgInput.setPadding(dp(12), dp(10), dp(12), dp(10))
        msgInput.layoutParams = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        composer.addView(msgInput)
        val send = Button(activity)
        send.text = "send"
        send.setAllCaps(false)
        send.setTextColor(0xFFF2F3F5.toInt())
        send.background = round(0xFF5865F2, 12)
        send.setPadding(dp(16), dp(8), dp(16), dp(8))
        val lp = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        lp.setMargins(dp(8), 0, 0, 0)
        send.layoutParams = lp
        send.setOnClickListener { sendCurrent() }
        composer.addView(send)
        chatView.addView(composer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        addView(chatView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun sendCurrent() {
        val t = token
        val ch = channelId
        val text = msgInput.text.toString().trim()
        if (t.isBlank() || ch == null || text.isEmpty()) return
        msgInput.setText("")
        pool.execute {
            try {
                val m = api.send(t, ch, text)
                post { appendMessage(m) }
            } catch (e: Exception) {
                post { statusNote("send failed — ${e.message}") }
                msgInputPost(text)
            }
        }
    }

    private fun msgInputPost(text: String) = post { msgInput.setText(text) }

    private fun startGateway() {
        gateway?.stop()
        val gw = ExGateway({ Store.userToken(activity) }) { ev ->
            when (ev) {
                is ExGateway.Ev.Ready -> {
                    val name = if (ev.discriminator == "0" || ev.discriminator.isBlank()) ev.username
                    else "${ev.username}#${ev.discriminator}"
                    meHeader.text = "@$name"
                }
                is ExGateway.Ev.Connection -> if (!ev.connected && ev.detail.isNotBlank()) statusNote(ev.detail)
                is ExGateway.Ev.MessageCreate -> if (ev.channelId == channelId) appendLive(ev)
            }
        }
        gateway = gw
        gw.start()
    }

    private fun showChat() {
        loginView.visibility = View.GONE
        chatView.visibility = View.VISIBLE
        if (meHeader.text.toString() == "…") {
            val saved = Store.userName(activity)
            meHeader.text = if (saved.isNotBlank()) "@$saved" else "…"
        }
        loadGuilds()
    }

    private fun showLogin() {
        chatView.visibility = View.GONE
        loginView.visibility = View.VISIBLE
        currentLoginUrl = null
        startLogin()
    }

    private fun logout() {
        Store.setLoggedOut(activity)
        gateway?.stop(); gateway = null
        remoteAuth?.stop()
        channelId = null; channelName = null
        guilds = JSONArray(); channels = JSONArray(); messages = JSONArray()
        seenIds.clear()
        showLogin()
    }

    // ---------- data driving ----------

    private fun loadGuilds() {
        viewState = "guilds"
        channelId = null
        statusNote("loading servers…")
        pool.execute {
            try {
                val g = api.guilds(token)
                guilds = g
                post { renderGuilds() }
            } catch (e: Exception) {
                post { renderGuilds(); statusNote("servers failed — ${e.message}") }
            }
        }
    }

    private fun loadChannels(guildId: String) {
        viewState = "channels"
        statusNote("loading channels…")
        pool.execute {
            try {
                channels = api.guildChannels(token, guildId)
                post { renderChannels() }
            } catch (e: Exception) {
                post { renderChannels(); statusNote("channels failed — ${e.message}") }
            }
        }
    }

    private fun loadMessages(id: String) {
        pool.execute {
            try {
                val m = api.messages(token, id)
                messages = m
                post { renderMessages() }
            } catch (e: Exception) {
                post { statusNote("history failed — ${e.message}") }
            }
        }
    }

    private fun appendLive(ev: ExGateway.Ev.MessageCreate) {
        if (seenIds.contains(ev.messageId)) return
        seenIds.add(ev.messageId)
        val row = messageRow(ev.authorName, ev.content)
        chatList.addView(row)
        post { chatScroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun appendMessage(m: JSONObject) {
        val id = m.optString("id")
        if (seenIds.contains(id)) return
        seenIds.add(id)
        val author = m.optJSONObject("author")?.optString("username") ?: "?"
        val row = messageRow(author, m.optString("content", ""))
        chatList.addView(row)
        chatScroll.post { chatScroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    // ---------- rendering ----------

    private fun post(f: () -> Unit) = activity.runOnUiThread(f)

    private fun dp(v: Int) = Web.dp(activity, v)

    private fun round(color: Long, radius: Int) =
        android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(radius).toFloat()
            setColor(color.toInt())
        }

    private fun barButton(label: String, color: Long, onClick: () -> Unit): Button =
        Button(activity).apply {
            text = label
            setAllCaps(false)
            textSize = 14f
            setTextColor(0xFFF2F3F5.toInt())
            background = round(color, 12)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            val lp = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            lp.setMargins(dp(16), dp(6), dp(16), dp(6))
            layoutParams = lp
            setOnClickListener { onClick() }
        }

    private fun messageRow(author: String, content: String): LinearLayout {
        val row = LinearLayout(activity)
        row.orientation = VERTICAL
        row.setPadding(dp(14), dp(6), dp(14), dp(6))
        row.background = round(0xFF1B1F27, 10)
        val lp = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        lp.setMargins(dp(16), dp(3), dp(16), dp(3))
        row.layoutParams = lp
        val who = TextView(activity)
        who.text = author
        who.textSize = 12f
        who.setTextColor(0xFF5865F2.toInt())
        who.typeface = Typeface.DEFAULT_BOLD
        row.addView(who)
        val what = TextView(activity)
        what.text = if (content.isBlank()) "(attachment or embed)" else content
        what.textSize = 14f
        what.setTextColor(0xFFF2F3F5.toInt())
        row.addView(what)
        return row
    }

    private fun statusNote(text: String) {
        val old = if (chatList.childCount > 0) chatList.getChildAt(0) else null
        if (old is TextView && old.tag == "status") chatList.removeView(old)
        val t = TextView(activity)
        t.text = text
        t.textSize = 12f
        t.setTextColor(0xFF8A909C.toInt())
        t.tag = "status"
        t.setPadding(dp(16), dp(6), dp(16), dp(6))
        chatList.addView(t, 0)
    }

    private fun renderGuilds() {
        chatList.removeAllViews()
        val name = Store.userName(activity)
        val head = TextView(activity)
        head.text = if (name.isNotBlank()) "@$name — pick a server" else "pick a server"
        head.textSize = 15f
        head.setTypeface(null, Typeface.BOLD)
        head.setTextColor(0xFFF2F3F5.toInt())
        head.setPadding(dp(16), dp(10), dp(16), dp(4))
        chatList.addView(head)
        for (i in 0 until guilds.length()) {
            val g = guilds.optJSONObject(i) ?: continue
            chatList.addView(barButton(g.optString("name", "server"), 0xFF1B1F27) {
                loadChannels(g.optString("id"))
            })
        }
        if (guilds.length() == 0) {
            val none = TextView(activity)
            none.text = "no servers on this account yet"
            none.textSize = 13f
            none.setTextColor(0xFF8A909C.toInt())
            none.setPadding(dp(16), dp(8), dp(16), dp(8))
            chatList.addView(none)
        }
    }

    private fun renderChannels() {
        chatList.removeAllViews()
        val head = TextView(activity)
        head.text = "text channels"
        head.textSize = 15f
        head.setTypeface(null, Typeface.BOLD)
        head.setTextColor(0xFFF2F3F5.toInt())
        head.setPadding(dp(16), dp(10), dp(16), dp(4))
        chatList.addView(head)
        for (i in 0 until channels.length()) {
            val c = channels.optJSONObject(i) ?: continue
            val type = c.optInt("type")
            if (type != 0 && type != 5) continue
            chatList.addView(barButton("#" + c.optString("name", "?"), 0xFF1B1F27) {
                channelId = c.optString("id")
                channelName = c.optString("name")
                viewState = "messages"
                renderMessages()
                loadMessages(channelId!!)
            })
        }
        chatList.addView(barButton("← servers", 0xFF232936) { loadGuilds() })
    }

    private fun renderMessages() {
        chatList.removeAllViews()
        val head = TextView(activity)
        head.text = "#${channelName ?: "?"}"
        head.textSize = 15f
        head.setTypeface(null, Typeface.BOLD)
        head.setTextColor(0xFFF2F3F5.toInt())
        head.setPadding(dp(16), dp(10), dp(16), dp(4))
        chatList.addView(head)
        chatList.addView(barButton("← channels", 0xFF232936) { renderChannels() })
        seenIds.clear()
        for (i in messages.length() - 1 downTo 0) {
            val m = messages.optJSONObject(i) ?: continue
            val id = m.optString("id")
            if (id.isNotBlank()) seenIds.add(id)
            val author = m.optJSONObject("author")?.optString("username") ?: "?"
            chatList.addView(messageRow(author, m.optString("content", "")))
        }
        chatScroll.post { chatScroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    /** Internal back stack for the lane. Returns false when done. */
    fun back(): Boolean = when (viewState) {
        "messages" -> { renderChannels(); viewState = "channels"; true }
        "channels" -> { loadGuilds(); true }
        else -> false
    }

    override fun onDetachedFromWindow() {
        remoteAuth?.stop()
        gateway?.stop()
        super.onDetachedFromWindow()
    }
}
