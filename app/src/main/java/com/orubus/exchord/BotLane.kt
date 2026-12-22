package com.orubus.exchord

import android.app.Activity
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * THE BOT LANE — the developer-portal route. Paste a bot token (created on
 * discord.com/developers/applications) and this lane drives the official
 * REST API natively: identity, servers, channels, messages, sending. It is
 * a separate lane from the web session — two doors into Discord, one app.
 */
class BotLane(private val activity: Activity) : LinearLayout(activity) {

    private val pool = Executors.newSingleThreadExecutor()
    private var token: String = Store.botToken(activity)
    private var me: JSONObject? = null
    private var guilds: JSONArray = JSONArray()
    private var channels: JSONArray = JSONArray()
    private var channelId: String? = null
    private var channelName: String? = null
    private var messages: JSONArray = JSONArray()
    private var status: String = ""

    private val scroll = ScrollView(activity)
    private val list = LinearLayout(activity)
    private val composer: LinearLayout

    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF14181F.toInt())

        scroll.addView(list, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        composer = LinearLayout(activity)
        composer.orientation = HORIZONTAL
        composer.setPadding(dp(8), dp(6), dp(8), dp(8))
        val input = EditText(activity)
        input.hint = activity.getString(R.string.send_hint)
        input.textSize = 14f
        input.setTextColor(0xFFF2F3F5.toInt())
        input.setHintTextColor(0xFF8A909C.toInt())
        input.background = round(0xFF1B1F27, 12)
        input.setPadding(dp(12), dp(10), dp(12), dp(10))
        input.id = View.generateViewId()
        input.layoutParams = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        composer.addView(input)
        val send = Button(activity)
        send.text = activity.getString(R.string.send)
        send.setAllCaps(false)
        send.setTextColor(0xFFF2F3F5.toInt())
        send.background = round(0xFF5865F2, 12)
        send.setPadding(dp(16), dp(8), dp(16), dp(8))
        val lp = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        lp.setMargins(dp(8), 0, 0, 0)
        send.layoutParams = lp
        send.setOnClickListener {
            val text = input.text.toString().trim()
            val ch = channelId
            if (text.isNotEmpty() && ch != null && token.isNotBlank()) {
                input.setText("")
                pool.execute {
                    try {
                        BotApi.send(token, ch, text)
                        loadMessages(ch)
                    } catch (e: Exception) {
                        flash("send failed — ${e.message}")
                    }
                }
            }
        }
        composer.addView(send)
        addView(composer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        if (token.isBlank()) renderTokenEntry() else verify()
    }

    // ---------- state transitions ----------

    private fun verify() {
        flash("verifying token…")
        pool.execute {
            try {
                val identity = BotApi.verify(token)
                me = identity
                Store.setBotToken(activity, token)
                flash("verified — @${identity.optString("username")}")
                post { renderGuilds() }
                pool.execute {
                    try {
                        guilds = BotApi.guilds(token)
                        post { renderGuilds() }
                    } catch (e: Exception) {
                        flash("guilds failed — ${e.message}")
                    }
                }
            } catch (e: Exception) {
                me = null
                flash("token rejected — ${e.message}")
                post { renderTokenEntry() }
            }
        }
    }

    private fun loadChannels(guildId: String) {
        flash("loading channels…")
        pool.execute {
            try {
                channels = BotApi.guildChannels(token, guildId)
                post { renderChannels() }
            } catch (e: Exception) {
                flash("channels failed — ${e.message}")
            }
        }
    }

    private fun loadMessages(id: String) {
        pool.execute {
            try {
                val msgs = BotApi.messages(token, id)
                messages = msgs
                post { renderMessages() }
            } catch (e: Exception) {
                flash("messages failed — ${e.message}")
            }
        }
    }

    // ---------- rendering ----------

    private fun post(f: () -> Unit) = activity.runOnUiThread(f)

    private fun flash(text: String) = post {
        status = text
        renderTop()
    }

    private fun dp(v: Int): Int = Web.dp(activity, v)

    private fun round(color: Long, radius: Int) =
        android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(radius).toFloat()
            setColor(color.toInt())
        }

    private fun rowLabel(text: String, size: Float = 13f, color: Int = 0xFF8A909C.toInt()): TextView =
        TextView(activity).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            setPadding(dp(16), dp(8), dp(16), dp(4))
        }

    private fun clearTop() {
        list.removeAllViews()
    }

    private fun renderTop() {
        val old = if (list.childCount > 0) list.getChildAt(0) else null
        if (old is TextView && old.tag == "status") {
            list.removeView(old)
        }
        if (status.isNotBlank()) {
            val t = rowLabel(status, 12f)
            t.tag = "status"
            list.addView(t, 0)
        }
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

    private fun renderTokenEntry() {
        post {
            clearTop()
            list.addView(rowLabel("BOT LANE — official developer-portal API", 15f, 0xFFF2F3F5.toInt()))
            list.addView(rowLabel("Create an application on discord.com/developers, add a bot, copy its token. This lane rides the official API — the web lane keeps your personal session untouched."))
            val input = EditText(activity)
            input.hint = activity.getString(R.string.bot_hint)
            input.textSize = 13f
            input.transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
            input.setTextColor(0xFFF2F3F5.toInt())
            input.setHintTextColor(0xFF8A909C.toInt())
            input.background = round(0xFF1B1F27, 12)
            input.setPadding(dp(12), dp(12), dp(12), dp(12))
            val lp = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            lp.setMargins(dp(16), dp(8), dp(16), dp(4))
            input.layoutParams = lp
            list.addView(input)
            list.addView(barButton(activity.getString(R.string.bot_save_verify), 0xFF5865F2) {
                val t = input.text.toString().trim()
                if (t.isNotBlank()) { token = t; verify() }
            })
        }
    }

    private fun renderGuilds() {
        post {
            clearTop()
            renderTop()
            val name = me?.optString("username") ?: ""
            if (name.isNotBlank()) {
                val head = rowLabel("@$name — pick a server", 15f, 0xFFF2F3F5.toInt())
                head.typeface = Typeface.DEFAULT_BOLD
                list.addView(head)
            }
            if (channelId != null) {
                list.addView(barButton("← back to servers", 0xFF232936) {
                    channelId = null; channelName = null
                    if (guilds.length() > 0) renderGuilds() else renderTokenEntry()
                })
                return@post
            }
            for (i in 0 until guilds.length()) {
                val g = guilds.optJSONObject(i) ?: continue
                list.addView(barButton(g.optString("name", "server"), 0xFF1B1F27) {
                    loadChannels(g.optString("id"))
                })
            }
            if (guilds.length() == 0) {
                list.addView(rowLabel("no servers yet — invite your bot from the developer portal (OAuth2 → URL generator → bot → Send Messages)"))
            }
            list.addView(barButton(activity.getString(R.string.bot_forget), 0xFF3A2327) {
                token = ""; Store.setBotToken(activity, "")
                me = null; guilds = JSONArray()
                renderTokenEntry()
            })
        }
    }

    private fun renderChannels() {
        post {
            clearTop()
            renderTop()
            val head = rowLabel("text channels", 15f, 0xFFF2F3F5.toInt())
            head.typeface = Typeface.DEFAULT_BOLD
            list.addView(head)
            for (i in 0 until channels.length()) {
                val c = channels.optJSONObject(i) ?: continue
                val type = c.optInt("type")
                if (type != 0 && type != 5) continue
                list.addView(barButton("#" + c.optString("name", "?"), 0xFF1B1F27) {
                    channelId = c.optString("id")
                    channelName = c.optString("name")
                    loadMessages(channelId!!)
                })
            }
            list.addView(barButton("← back to servers", 0xFF232936) { renderGuilds() })
        }
    }

    private fun renderMessages() {
        post {
            clearTop()
            renderTop()
            val head = rowLabel("#${channelName ?: "?"}", 15f, 0xFFF2F3F5.toInt())
            head.typeface = Typeface.DEFAULT_BOLD
            list.addView(head)
            list.addView(barButton("← back to channels", 0xFF232936) {
                channelId = null
                renderChannels()
            })
            // API returns newest-first; show oldest at the top like a chat
            for (i in messages.length() - 1 downTo 0) {
                val m = messages.optJSONObject(i) ?: continue
                val author = m.optJSONObject("author")?.optString("username") ?: "?"
                val content = m.optString("content", "")
                val row = LinearLayout(activity)
                row.orientation = VERTICAL
                row.setPadding(dp(16), dp(6), dp(16), dp(6))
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
                list.addView(row)
            }
            val foot = TextView(activity)
            foot.text = activity.getString(R.string.load_more)
            foot.textSize = 12f
            foot.setTextColor(0xFF8A909C.toInt())
            foot.gravity = Gravity.CENTER
            foot.setPadding(0, dp(10), 0, dp(16))
            foot.setOnClickListener { channelId?.let { loadMessages(it) } }
            list.addView(foot)
            // keep the composer working while messages are shown
            composer.visibility = VISIBLE
        }
    }

    override fun onDetachedFromWindow() {
        pool.shutdownNow()
        super.onDetachedFromWindow()
    }
}
