package com.truedata.mobile

import android.app.Activity
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import org.json.JSONObject

class WebAppInterface(
    private val context: Context,
    private val pinStore: PinStore,
    private val webView: WebView? = null
) {

    /**
     * Called from the website's JavaScript as: Android.savePin("1234")
     * Only ever called right after the site itself has already confirmed
     * the PIN is correct - this just stores a local hash of it for
     * fast, offline unlocking.
     */
    @JavascriptInterface
    fun savePin(pin: String) {
        if (pin.length != 4 || !pin.all { it.isDigit() }) return
        pinStore.savePin(pin)
    }

    /** Lets the site check whether this device already has a PIN saved. */
    @JavascriptInterface
    fun isPinSaved(): Boolean = pinStore.isPinSet()

    /** Lets the site's own "log out" / "switch account" action also clear the local PIN. */
    @JavascriptInterface
    fun clearSavedPin() {
        pinStore.clear()
    }

    /** "Exit App" in the website's 3-dot menu: Android.exitApp() */
    @JavascriptInterface
    fun exitApp() {
        val activity = context as? Activity ?: return
        activity.runOnUiThread { activity.finishAffinity() }
    }

    /** "Minimize" (send app to background, stay logged in): Android.minimizeApp() */
    @JavascriptInterface
    fun minimizeApp() {
        val activity = context as? Activity ?: return
        activity.runOnUiThread { activity.moveTaskToBack(true) }
    }

    /* ---- Printing, saving and sharing (Nov 2026) - see AppTools.kt ---- */

    /** Lets the website know these tools exist: Android.hasTools() */
    @JavascriptInterface
    fun hasTools(): Boolean = true

    /** Print a page of our site with the phone's print menu: Android.printUrl(url) */
    @JavascriptInterface
    fun printUrl(url: String) {
        val activity = context as? Activity ?: return
        val u = android.net.Uri.parse(url)
        val host = u.host ?: ""
        if (u.scheme != "https" || !(host == "truedata.com.ng" || host.endsWith(".truedata.com.ng"))) return
        activity.runOnUiThread { AppTools.printUrl(activity, url, "TrueData cards") }
    }

    /** Print a small HTML page (thermal receipt picture): Android.printHtml(html, name) */
    @JavascriptInterface
    fun printHtml(html: String, name: String) {
        val activity = context as? Activity ?: return
        activity.runOnUiThread { AppTools.printHtml(activity, html, if (name.isBlank()) "TrueData" else name) }
    }

    /** Save a PNG (base64 or data: URL) to the Gallery: Android.saveImage(b64, "cards.png") */
    @JavascriptInterface
    fun saveImage(b64: String, fileName: String) {
        val activity = context as? Activity ?: return
        activity.runOnUiThread { AppTools.saveImage(activity, b64, fileName) }
    }

    /** Share a PNG with WhatsApp etc.: Android.shareImage(b64, "cards.png", "optional text") */
    @JavascriptInterface
    fun shareImage(b64: String, fileName: String, text: String) {
        val activity = context as? Activity ?: return
        activity.runOnUiThread { AppTools.shareImage(activity, b64, fileName, text) }
    }

    /* ---- Fingerprint purchases (Nov 2026) ----
       The PIN sheet on Buy Data / Buy Airtime shows a fingerprint key when
       Android.canUseFingerprintPay() is true. Tapping it calls
       Android.fingerprintPay("callbackName"); after a good fingerprint the app
       calls window.callbackName("1234"), or window.callbackName(null) if the
       customer cancels / it fails - then they just type the PIN as before. */

    private fun biometricReady(): Boolean =
        BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
                BiometricManager.BIOMETRIC_SUCCESS

    @JavascriptInterface
    fun canUseFingerprintPay(): Boolean = try {
        pinStore.hasPayPin() && biometricReady()
    } catch (_: Throwable) { false }

    @JavascriptInterface
    fun fingerprintPay(callback: String) {
        val activity = context as? FragmentActivity ?: return
        val view = webView ?: return
        if (!Regex("^[A-Za-z_$][A-Za-z0-9_$]{0,40}$").matches(callback)) return

        activity.runOnUiThread {
            fun answer(pin: String?) {
                val arg = if (pin == null) "null" else JSONObject.quote(pin)
                view.evaluateJavascript("window.$callback && window.$callback($arg);", null)
            }
            // Only ever hand the PIN to our own website.
            val host = try { android.net.Uri.parse(view.url ?: "").host ?: "" } catch (_: Throwable) { "" }
            if (!(host == "truedata.com.ng" || host.endsWith(".truedata.com.ng")) || !canUseFingerprintPay()) {
                answer(null); return@runOnUiThread
            }
            try {
                val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            answer(pinStore.readPayPin())
                        }
                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            answer(null)
                        }
                    })
                val info = BiometricPrompt.PromptInfo.Builder()
                    .setTitle("Confirm purchase")
                    .setSubtitle("Use your fingerprint to approve")
                    .setNegativeButtonText("Use PIN")
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                    .build()
                prompt.authenticate(info)
            } catch (_: Throwable) {
                answer(null)
            }
        }
    }
}
