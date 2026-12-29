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
    private var pendingWebRes: List<String>? = null

    private val viewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url
            if (!request.isForMainFrame) return false
            if (DiscordOrigin.accepts(url.scheme, url.host)) return false
            if (url.scheme != "https" && url.scheme != "http") return true
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, url))
            } catch (_: android.content.ActivityNotFoundException) {
                // No external browser is available.
            } catch (_: SecurityException) {
                // Browser disabled by device policy.
            }
            return true
        }
    }

    private val chrome = object : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) {
            // web-lane calls (voice AND video): grant exactly what the page
            // asked for, and only after the user allows it at the OS dialog
            post {
                val origin = request.origin
                if (!DiscordOrigin.accepts(origin.scheme, origin.host) || pendingPermission != null) {
                    request.deny()
                    return@post
                }
                val res = request.resources
                val wantMic = res.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                val wantCam = res.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
                if (!wantMic && !wantCam) { request.deny(); return@post }
                val webRes = ArrayList<String>()
                val osPerms = ArrayList<String>()
                if (wantMic) { webRes.add(PermissionRequest.RESOURCE_AUDIO_CAPTURE); osPerms.add(android.Manifest.permission.RECORD_AUDIO) }
                if (wantCam) { webRes.add(PermissionRequest.RESOURCE_VIDEO_CAPTURE); osPerms.add(android.Manifest.permission.CAMERA) }
                pendingPermission = request
                pendingWebRes = webRes
                activity.requestPermissions(osPerms.toTypedArray(), RC_MEDIA)
            }
        }

        override fun onPermissionRequestCanceled(request: PermissionRequest) {
            if (pendingPermission === request) {
                pendingPermission = null
                pendingWebRes = null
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
        if (Store.desktopMode(context)) s.userAgentString = DESKTOP_UA
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        CookieManager.getInstance().flush()
    }

    fun setDesktopMode(on: Boolean) {
        Store.setDesktopMode(context, on)
        web.settings.userAgentString = if (on) DESKTOP_UA else android.webkit.WebSettings.getDefaultUserAgent(context)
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

    fun onRequestPermissionsResult(osPerms: Array<out String>, results: IntArray) {
        val req = pendingPermission ?: return
        pendingPermission = null
        val grantedOs = HashSet<String>()
        for (i in osPerms.indices) {
            if (i < results.size && results[i] == 0) grantedOs.add(osPerms[i])
        }
        val approved = (pendingWebRes ?: emptyList()).filter { res ->
            val os = when (res) {
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> android.Manifest.permission.RECORD_AUDIO
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> android.Manifest.permission.CAMERA
                else -> null
            }
            os != null && grantedOs.contains(os)
        }
        pendingWebRes = null
        if (approved.isEmpty()) req.deny() else req.grant(approved.toTypedArray())
    }

    companion object {
        const val RC_FILE = 4001
        const val RC_MEDIA = 4002

        /** Desktop-mode UA — the "worm it" lever for pages that demand a laptop. */
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}

/** Small helpers kept out of the view class so the lane stays readable. */
object Web {
    fun getFileChooserUris(resultCode: Int, data: Intent?): Array<Uri>? {
        if (resultCode != Activity.RESULT_OK || data == null) return null
        val clip = data.clipData
        if (clip != null) {
            val out = ArrayList<Uri>()
            for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let(out::add)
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
