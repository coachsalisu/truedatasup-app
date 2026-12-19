package com.truedata.mobile

import android.app.Activity
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.biometric.BiometricManager

class WebAppInterface(
    private val context: Context,
    private val pinStore: PinStore,
    private val webView: WebView? = null
) {

    @JavascriptInterface
    fun savePin(pin: String) {
        if (pin.length != 4 || !pin.all { it.isDigit() }) return
        pinStore.savePin(pin)
    }

    @JavascriptInterface
    fun isPinSaved(): Boolean = pinStore.isPinSet()

    @JavascriptInterface
    fun clearSavedPin() {
        pinStore.clear()
    }

    @JavascriptInterface
    fun exitApp() {
        val activity = context as? Activity ?: return
        activity.runOnUiThread { activity.finishAffinity() }
    }

    @JavascriptInterface
    fun minimizeApp() {
        val activity = context as? Activity ?: return
        activity.runOnUiThread { activity.moveTaskToBack(true) }
    }

    @JavascriptInterface
    fun hasTools(): Boolean = true

    @JavascriptInterface
    fun printUrl(url: String) {
        val activity = context as? Activity ?: return
        val u = android.net.Uri.parse(url)
        val host = u.host ?: ""
        if (u.scheme != "https" || !(host == "truedata.com.ng" || host.endsWith(".truedata.com.ng"))) return
        activity.runOnUiThread { AppTools.printUrl(activity, url, "TrueData cards") }
    }

    @JavascriptInterface
    fun printHtml(html: String, name: String) {
        val activity = context as? Activity ?: return
        activity.runOnUiThread { AppTools.printHtml(activity, html, if (name.isBlank()) "TrueData" else name) }
    }

    @JavascriptInterface
    fun saveImage(b64: String, fileName: String) {
        val activity = context as? Activity ?: return
        activity.runOnUiThread { AppTools.saveImage(activity, b64, fileName) }
    }

    @JavascriptInterface
    fun shareImage(b64: String, fileName: String, text: String) {
        val activity = context as? Activity ?: return
        activity.runOnUiThread { AppTools.shareImage(activity, b64, fileName, text) }
    }

    private fun biometricReady(): Boolean =
        BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
                BiometricManager.BIOMETRIC_SUCCESS

    @JavascriptInterface
    fun canUseFingerprintPay(): Boolean = try {
        pinStore.hasPayPin() && biometricReady()
    } catch (_: Throwable) { false }

    @JavascriptInterface
    fun fingerprintPay(callback: String) {
        if (!Regex("^[A-Za-z_][A-Za-z0-9_]{0,40}$").matches(callback)) return
        (context as? MainActivity)?.startFingerprintPay(callback)
    }
    @JavascriptInterface
    fun pickContact(callback: String) {
        if (!Regex("^[A-Za-z_][A-Za-z0-9_]{0,40}$").matches(callback)) return
        val activity = context as? Activity ?: return
        activity.runOnUiThread {
            if (ContactPickActivity.active) return@runOnUiThread
            ContactPickActivity.onPicked = { number ->
                val clean = number?.replace(Regex("[^0-9+]"), "")
                val js = if (clean.isNullOrEmpty()) "null" else "\"" + clean + "\""
                webView?.let { w ->
                    w.post { w.evaluateJavascript("window.$callback && window.$callback($js);", null) }
                }
            }
            try {
                activity.startActivity(android.content.Intent(activity, ContactPickActivity::class.java))
                activity.overridePendingTransition(0, 0)
            } catch (e: Throwable) {
                ContactPickActivity.onPicked = null
            }
        }
    }

    @JavascriptInterface
    fun canReview(): Boolean = true

    @JavascriptInterface
    fun requestReview() {
        val activity = context as? Activity ?: return
        activity.runOnUiThread {
            try {
                val manager = com.google.android.play.core.review.ReviewManagerFactory.create(activity)
                manager.requestReviewFlow().addOnCompleteListener { task ->
                    if (task.isSuccessful) {
                        try { manager.launchReviewFlow(activity, task.result) } catch (_: Throwable) { }
                    }
                }
            } catch (_: Throwable) { }
        }
    }

    @JavascriptInterface
    fun openRateUs() {
        val activity = context as? Activity ?: return
        activity.runOnUiThread {
            val pkg = activity.packageName
            try {
                activity.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("market://details?id=$pkg")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Throwable) {
                try {
                    activity.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://play.google.com/store/apps/details?id=$pkg")))
                } catch (_: Throwable) { }
            }
        }
    }
    @JavascriptInterface
    fun getPushToken(): String {
        val t = TdPushService.savedToken(context)
        if (t.isEmpty()) TdPushService.refreshToken(context)
        return t
    }
}
