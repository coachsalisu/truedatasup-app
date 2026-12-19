package com.truedata.mobile

import android.Manifest
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.view.View
import android.webkit.*
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.core.content.ContextCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var offlineLayout: LinearLayout
    private var lastGoodUrl: String? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null

    // Fingerprint purchases: the page waiting for the fingerprint result.
    private var payCallback: String? = null

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private val targetUrl by lazy {
        var path = (intent.getStringExtra("TARGET_PATH") ?: "").removePrefix("/")
        // Android may rebuild this screen from its first intent (e.g. "register/"
        // from the Welcome screen) after the app was closed in the background.
        // If quick login is set up on this phone, always go to the dashboard.
        if ((path.startsWith("login") || path.startsWith("register")) && pinStore.isPinSet()) {
            path = "home/"
        }
        "https://truedata.com.ng/mobile/$path"
    }
    private val offlineCache by lazy { OfflineCache(this) }
    private val pinStore by lazy { PinStore(this) }

    companion object {
        private const val LOCK_REQUEST_CODE = 1003
        private const val FILE_CHOOSER_REQUEST_CODE = 1004
        private const val PERMISSIONS_REQUEST_CODE = 1005
        private const val PAY_REQUEST_CODE = 1006
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        try {
            when (requestCode) {
                LOCK_REQUEST_CODE -> {
                    when (resultCode) {
                        RESULT_OK -> {
                            AppLockState.isUnlockedThisSession = true
                            // Unlocked with PIN/fingerprint while sitting on the login or
                            // register page -> go to the dashboard (the website logs the
                            // customer back in with this phone's quick-login key).
                            val cur = webView.url ?: ""
                            if (cur.contains("/mobile/login") || cur.contains("/mobile/register") ||
                                cur.trimEnd('/').endsWith("/mobile")) {
                                webView.loadUrl("https://truedata.com.ng/mobile/home/")
                            } else {
                                // 1.4: tell the page the customer just unlocked (Home shows the notice card)
                                webView.evaluateJavascript("window.tdOnUnlock && window.tdOnUnlock();", null)
                            }
                        }
                        RESULT_FIRST_USER -> {
                            // "Switch account" - PIN was cleared, send them to a fresh login.
                            AppLockState.isUnlockedThisSession = true
                            webView.loadUrl("https://truedata.com.ng/mobile/login")
                        }
                        else -> {
                            // Lock screen was somehow dismissed without success - stay
                            // locked, try again next time the app resumes.
                        }
                    }
                }
                PAY_REQUEST_CODE -> {
                    // Fingerprint check for a purchase finished
                    if (resultCode == RESULT_OK) {
                        val pin = pinStore.readPayPin()
                        if (pin == null) {
                            android.widget.Toast.makeText(this, "Please type your PIN this time", android.widget.Toast.LENGTH_SHORT).show()
                        }
                        answerPay(pin)
                    } else {
                        answerPay(null)
                    }
                }
                FILE_CHOOSER_REQUEST_CODE -> {
                    val results: Array<Uri>? = if (resultCode == RESULT_OK && data != null) {
                        if (data.clipData != null) {
                            val count = data.clipData!!.itemCount
                            Array(count) { i -> data.clipData!!.getItemAt(i).uri }
                        } else {
                            data.data?.let { arrayOf(it) }
                        }
                    } else null
                    filePathCallback?.onReceiveValue(results)
                    filePathCallback = null
                }
            }
        } catch (e: Throwable) {
            val sw = java.io.StringWriter()
            e.printStackTrace(java.io.PrintWriter(sw))
            android.app.AlertDialog.Builder(this)
                .setTitle("A screen result crashed")
                .setMessage(sw.toString())
                .setCancelable(false)
                .setPositiveButton("Close") { _, _ -> finishAffinity() }
                .show()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // Nothing to do either way - the site itself re-checks/re-requests
        // camera access if it's actually needed for a specific upload.
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            setContentView(R.layout.activity_main)

            webView = findViewById(R.id.webView)
            swipeRefresh = findViewById(R.id.swipeRefresh)
            offlineLayout = findViewById(R.id.offlineLayout)

            requestRuntimePermissions()
            setupWebView()
            setupSwipeRefresh()
            setupOfflineRetry()
            applyNetworkState(offlineCache.isOnline())

            // Always attempt to load - if we're offline, the OfflineCache (wired
            // into shouldInterceptRequest above) will serve a saved copy of the
            // dashboard if one exists from a previous visit. onReceivedError only
            // fires, and shows the full offline screen, when nothing is cached
            // yet for this page (e.g. first-ever launch with no internet).
            webView.loadUrl(targetUrl)
        } catch (e: Throwable) {
            val sw = java.io.StringWriter()
            e.printStackTrace(java.io.PrintWriter(sw))
            android.app.AlertDialog.Builder(this)
                .setTitle("Main screen crashed")
                .setMessage(sw.toString())
                .setCancelable(false)
                .setPositiveButton("Close") { _, _ -> finishAffinity() }
                .show()
        }
    }

    private fun requestRuntimePermissions() {
        val perms = mutableListOf(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val needed = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (needed.isNotEmpty()) {
            requestPermissions(needed.toTypedArray(), PERMISSIONS_REQUEST_CODE)
        }
    }

    @Suppress("SetJavaScriptEnabled")
    private fun setupWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            setSupportZoom(false)
            useWideViewPort = true
            loadWithOverviewMode = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            mediaPlaybackRequiresUserGesture = false
            textZoom = 100
            userAgentString = userAgentString + " TrueDataApp/1.4"
            // smoother scrolling: draw the parts of the page just off-screen in advance
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) offscreenPreRaster = true
        }
        // draw the page with the phone's graphics chip (smoother scrolling and animations)
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        // Lets the website hand a just-confirmed PIN to the app for secure
        // local storage (as a salted hash - see PinStore). The site only
        // calls this when it detects it's running inside our app.
        webView.addJavascriptInterface(WebAppInterface(this, pinStore, webView), "Android")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                // Route every request through the offline cache: it tries the
                // live network first and only falls back to a saved copy if
                // that fails. Returning null here means "handle normally".
                return try {
                    offlineCache.intercept(request)
                } catch (e: Throwable) {
                    // Never let a problem here crash the app - this runs on
                    // every single request the page makes, so it must fail
                    // safe. Falling back to null just means "load normally".
                    null
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                val host = request.url.host ?: ""
                val scheme = (request.url.scheme ?: "").lowercase()
                if (scheme == "about" || scheme == "data" || scheme == "blob" || scheme == "javascript") {
                    return false
                }
                // Our own site stays inside the app.
                if ((url.startsWith("https://") || url.startsWith("http://")) &&
                    (host == "truedata.com.ng" || host.endsWith(".truedata.com.ng"))) {
                    return false
                }
                openOutside(url)
                return true
            }

            override fun onPageFinished(view: WebView, url: String) {
                swipeRefresh.isRefreshing = false
                CookieManager.getInstance().flush()
                // remember the last real page, so Retry / reconnect returns here
                if (offlineLayout.visibility != View.VISIBLE && (url.startsWith("https://") || url.startsWith("http://"))) {
                    lastGoodUrl = url
                }
                // offline mode: keep a copy of this page (and the main pages) on the phone
                try { offlineCache.onPageLoaded(url, view.settings.userAgentString) } catch (e: Throwable) { }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame) {
                    swipeRefresh.isRefreshing = false
                    // 1.4: going Back to a page that was a sent form (receipt after buying)
                    // gives ERR_CACHE_MISS even with data ON - open Home instead of "You're offline".
                    val desc = (error.description ?: "").toString()
                    if (isOnline() && desc.contains("CACHE_MISS", ignoreCase = true)) {
                        view.loadUrl("https://truedata.com.ng/mobile/home/")
                        return
                    }
                    showOffline()
                }
            }

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                // Do not silently accept bad SSL certs - keep this cancel() as-is for security.
                handler.cancel()
            }
        }

        // Handles <input type="file"> for document/photo uploads on your site (e.g. KYC)
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                view: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                filePathCallback = callback
                val intent = params.createIntent()
                return try {
                    startActivityForResult(intent, FILE_CHOOSER_REQUEST_CODE)
                    true
                } catch (_: Exception) {
                    filePathCallback = null
                    false
                }
            }
        }

        // Handles file downloads (e.g. transaction receipts) via the system Download Manager
        webView.setDownloadListener { url, _, contentDisposition, mimeType, _ ->
            try {
                if (!url.startsWith("http")) {
                    // blob:/data: files (e.g. receipt images) can't go to Download Manager.
                    android.widget.Toast.makeText(this, "Use the Share or Save Image button on the page", android.widget.Toast.LENGTH_SHORT).show()
                    return@setDownloadListener
                }
                val request = DownloadManager.Request(Uri.parse(url))
                request.setMimeType(mimeType)
                request.addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url) ?: "")
                request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                val fileName = URLUtilGuessFileName(url, contentDisposition, mimeType)
                request.setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, fileName)
                val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                dm.enqueue(request)
                android.widget.Toast.makeText(this, "Downloading...", android.widget.Toast.LENGTH_SHORT).show()
            } catch (_: Throwable) {
                android.widget.Toast.makeText(this, "Download failed", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
