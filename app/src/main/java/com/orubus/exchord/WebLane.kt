package com.orubus.exchord

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.view.View
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * THE WEB LANE — discord.com IS the endpoint. The real web client rides in a
 * WebView with the user's own session: servers, DMs, voice, everything the
 * browser shows, persisted across restarts (cookies + DOM storage). Nothing
 * is intercepted; it is the user browsing their own Discord inside the app.
 */
class WebLane(private val activity: Activity) : FrameLayout(activity) {

    val web = WebView(activity)
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingPermission: PermissionRequest? = null

    /** Desktop-mode UA — the "worm it" lever for pages that demand a laptop. */
    val desktopUa =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val viewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            // keep Discord in-house; everything else goes to the system browser
            val host = request.url.host ?: return false
            if (host.endsWith("discord.com") || host.endsWith("discordapp.com") ||
                host.endsWith("discord.gg") || host.endsWith("discordcdn.com")
            ) return false
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: Exception) {}
            return true
        }
    }

    private val chrome = object : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) {
            // web-lane voice calls: grant mic only, and only after the user
            // allows it at the OS dialog — camera is out of scope by design
            post {
                val wantsMic = request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                val wantsVideo = request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
                if (wantsVideo) { request.deny(); return@post }
                if (!wantsMic) { request.deny(); return@post }
                pendingPermission = request
                activity.requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), RC_MIC)
            }
        }

        override fun onShowFileChooser(
            webView: WebView,
            callback: ValueCallback<Array<Uri>>,
            params: FileChooserParams
        ): Boolean {
            // uploads from the web client (photos, files) — the real picker
            fileCallback?.onReceiveValue(null)
            fileCallback = callback
            try {
                val intent = params.createIntent()
                activity.startActivityForResult(intent, RC_FILE)
            } catch (_: Exception) {
                fileCallback = null
                callback.onReceiveValue(null)
                return false
            }
            return true
        }
    }

    init {
        addView(web, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        configure()
        web.webChromeClient = chrome
        web.webViewClient = viewClient
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure() {
        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.mediaPlaybackRequiresUserGesture = false
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.setSupportMultipleWindows(false)
        if (Store.desktopMode(context)) s.userAgentString = desktopUa
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        CookieManager.getInstance().flush()
    }

    fun setDesktopMode(on: Boolean) {
        Store.setDesktopMode(context, on)
        web.settings.userAgentString = if (on) desktopUa else WebView(context).settings.userAgentString
        web.reload()
    }

    fun home() {
        web.loadUrl("https://discord.com/channels/@me")
    }

    fun login() {
        web.loadUrl("https://discord.com/login")
    }

    fun back(): Boolean = if (web.canGoBack()) { web.goBack(); true } else false

    fun forwardActivityResult(rc: Int, resultCode: Int, data: Intent?) {
        if (rc != RC_FILE) return
        val cb = fileCallback ?: return
        fileCallback = null
        val uris = Web.getFileChooserUris(resultCode, data)
        cb.onReceiveValue(uris)
    }

    fun onRequestPermissionsResult(granted: Boolean) {
        val req = pendingPermission ?: return
        pendingPermission = null
        if (granted) req.grant(req.resources) else req.deny()
    }

    companion object {
        const val RC_FILE = 4001
        const val RC_MIC = 4002
    }
}

/** Small helpers kept out of the view class so the lane stays readable. */
object Web {
    fun getFileChooserUris(resultCode: Int, data: Intent?): Array<Uri>? {
        if (resultCode != Activity.RESULT_OK || data == null) return null
        val clip = data.clipData
        if (clip != null) {
            val out = ArrayList<Uri>()
            for (i in 0 until clip.itemCount) out.add(clip.getItemAt(i).uri)
            if (out.isNotEmpty()) return out.toTypedArray()
        }
        val single = data.data ?: return null
        return arrayOf(single)
    }

    /** Network banner visibility helper. */
    fun online(activity: Activity): Boolean {
        val cm = activity.getSystemService(android.net.ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** Chips helper for the shell's lane switcher. */
    fun chip(activity: Activity, label: String, onClick: (View) -> Unit): LinearLayout {
        val b = android.widget.Button(activity)
        b.text = label
        b.setAllCaps(false)
        b.textSize = 13f
        b.setPadding(dp(activity, 16), dp(activity, 8), dp(activity, 16), dp(activity, 8))
        b.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(activity, 18).toFloat()
            setColor(0x00000000)
            setStroke(dp(activity, 1), 0xFF5865F2.toInt())
        }
        b.setTextColor(0xFFF2F3F5.toInt())
        b.setOnClickListener(onClick)
        val wrap = LinearLayout(activity)
        wrap.addView(b)
        return wrap
    }

    fun dp(ctx: android.content.Context, v: Int): Int =
        (v * ctx.resources.displayMetrics.density + 0.5f).toInt()
}
