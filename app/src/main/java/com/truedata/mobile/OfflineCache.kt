package com.truedata.mobile

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Offline mode (Nov 2026) - like IBGlobal.
 *
 * While the phone has internet, the main pages (Home, Buy Data, Buy Airtime,
 * History, Me ...) are quietly saved on the phone. With data OFF, the app opens
 * those saved copies, so customers still see their balance and the data /
 * airtime price lists. Buying still needs internet (the website shows
 * "No internet connection" if they try).
 *
 * - Only a fixed list of safe pages is ever saved (never logout, delete, etc).
 * - Online, every page loads normally from the server (nothing changes).
 * - Saved pages are deleted on logout / when the login expires.
 */
class OfflineCache(context: Context) {

    private val app = context.applicationContext
    private val dir = File(app.filesDir, "offline_pages").apply { mkdirs() }
    private val worker = Executors.newSingleThreadExecutor()
    private val lastSaved = HashMap<String, Long>()
    private var lastWarm = 0L

    /** True after a saved copy was shown, so the app reloads the fresh page when internet returns. */
    @Volatile var servedSaved = false

    companion object {
        private const val SITE = "https://truedata.com.ng"
        private const val HOME = "/mobile/home"
        /** Pages that are safe to save (they only show information). */
        private val SAFE_PAGES = listOf(
            "", "buy-data", "buy-airtime", "transactions", "profile", "fund-wallet",
            "cable-tv", "electricity", "exam-pins", "recharge-pin", "notifications",
            "more-services", "pricing", "airtime-to-cash", "cashback"
        )
        private const val PAGE_REFRESH_MS = 3 * 60 * 1000L     // re-save the same page at most every 3 min
        private const val WARM_EVERY_MS = 30 * 60 * 1000L      // save all main pages at most every 30 min
    }

    fun isOnline(): Boolean = try {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    } catch (e: Throwable) { true }

    /** "buy-data" for https://truedata.com.ng/mobile/home/buy-data, "" for Home, null if not a saveable page. */
    private fun pageName(uri: Uri): String? {
        val host = uri.host ?: return null
        if (!(host == "truedata.com.ng" || host == "www.truedata.com.ng")) return null
        var path = (uri.path ?: "").trimEnd('/')
        if (path.endsWith("/index.php")) path = path.removeSuffix("/index.php")
        if (!path.startsWith(HOME)) return null
        val name = path.removePrefix(HOME).trim('/')
        if (!uri.query.isNullOrEmpty()) return null
        return if (name in SAFE_PAGES) name else null
    }

    private fun fileFor(name: String): File {
        val md = MessageDigest.getInstance("SHA-1").digest(name.toByteArray())
        return File(dir, md.joinToString("") { "%02x".format(it) } + ".html")
    }

    /** Called for every request. Only acts on page loads while OFFLINE. */
    fun intercept(request: WebResourceRequest): WebResourceResponse? {
        if (!request.isForMainFrame || request.method != "GET") return null
        val uri = request.url
        val host = uri.host ?: ""
        if (!(host == "truedata.com.ng" || host.endsWith(".truedata.com.ng"))) return null
        if (isOnline()) return null

        val name = pageName(uri)
        val file = if (name != null) fileFor(name) else null
        if (file != null && file.exists()) {
            servedSaved = true
            return WebResourceResponse("text/html", "utf-8", 200, "OK",
                mapOf("Cache-Control" to "no-store"), FileInputStream(file))
        }
        // Page not saved yet (or never saveable): only answer for our dashboard pages.
        if ((uri.path ?: "").startsWith(HOME) && fileFor("").exists()) {
            servedSaved = true
            return html(notSavedPage())
        }
        return null   // nothing saved at all -> the app's normal "You're offline" screen
    }

    /** Called when a page finished loading online: save it (and the main pages) in the background. */
    fun onPageLoaded(url: String, userAgent: String) {
        val uri = try { Uri.parse(url) } catch (e: Throwable) { return }
        val path = uri.path ?: ""
        if (!isOnline()) return
        if (path.contains("/mobile/login") || path.contains("/mobile/register") || path.contains("logout")) {
            clear(); return
        }
        val name = pageName(uri) ?: return
        val now = System.currentTimeMillis()
        val toSave = ArrayList<String>()
        synchronized(lastSaved) {
            if (now - (lastSaved[name] ?: 0L) > PAGE_REFRESH_MS) { toSave.add(name); lastSaved[name] = now }
            if (now - lastWarm > WARM_EVERY_MS) {
                lastWarm = now
                SAFE_PAGES.forEach { if (it !in toSave && now - (lastSaved[it] ?: 0L) > PAGE_REFRESH_MS) { toSave.add(it); lastSaved[it] = now } }
            }
        }
        if (toSave.isEmpty()) return
        worker.execute {
            for (n in toSave) {
                if (!isOnline()) break
                if (!savePage(n, userAgent)) break      // logged out -> stop
                try { Thread.sleep(400) } catch (e: Throwable) { }
            }
        }
    }

    /** Fetch one page exactly like the app would (same login cookies), and keep it. Returns false if logged out. */
    private fun savePage(name: String, userAgent: String): Boolean {
        val url = if (name.isEmpty()) "$SITE$HOME/" else "$SITE$HOME/$name"
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15000
                readTimeout = 20000
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "text/html")
                CookieManager.getInstance().getCookie(url)?.let { setRequestProperty("Cookie", it) }
            }
            conn = c
            val code = c.responseCode
            // keep the app's login cookies up to date with anything the server sends back
            c.headerFields?.forEach { (k, v) ->
                if (k != null && k.equals("Set-Cookie", ignoreCase = true)) v?.forEach { ck -> CookieManager.getInstance().setCookie(url, ck) }
            }
            CookieManager.getInstance().flush()
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: ""
                if (loc.contains("login") || loc.contains("register")) { clear(); return false }
                return true
            }
            val type = c.contentType ?: ""
            if (code == 200 && type.contains("text/html")) {
                val body = c.inputStream.use { it.readBytes() }
                if (body.size > 500) {
                    val tmp = File(dir, "tmp_" + System.nanoTime())
                    tmp.writeBytes(body)
                    tmp.renameTo(fileFor(name))
                }
            }
            true
        } catch (e: Throwable) {
            true
        } finally {
            try { conn?.disconnect() } catch (e: Throwable) { }
        }
    }

    fun clear() {
        synchronized(lastSaved) { lastSaved.clear(); lastWarm = 0L }
        try { dir.listFiles()?.forEach { it.delete() } } catch (e: Throwable) { }
    }

    private fun html(s: String) = WebResourceResponse("text/html", "utf-8", 200, "OK",
        mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(s.toByteArray(Charsets.UTF_8)))

    private fun notSavedPage() = """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>body{margin:0;font-family:sans-serif;background:#f6f6fb;color:#1a1a2e;display:flex;min-height:100vh;
align-items:center;justify-content:center;text-align:center;padding:24px;box-sizing:border-box}
.c{max-width:340px}.i{width:76px;height:76px;border-radius:50%;background:#e8e8fb;display:flex;align-items:center;
justify-content:center;margin:0 auto 18px;font-size:34px}h2{margin:0 0 8px;font-size:20px}
p{color:#666;font-size:14px;line-height:1.5;margin:0 0 22px}a{display:block;background:#5A55D2;color:#fff;
text-decoration:none;padding:14px;border-radius:14px;font-weight:600;margin-bottom:10px}
a.s{background:#fff;color:#5A55D2;border:1.5px solid #5A55D2}</style></head><body><div class="c">
<div class="i">📶</div><h2>You're offline</h2>
<p>This page isn't saved on your phone yet. Turn on your data or Wi-Fi to open it.</p>
<a href="$SITE$HOME/">Go to Home</a><a class="s" href="javascript:history.back()">Go back</a>
</div></body></html>"""
}
