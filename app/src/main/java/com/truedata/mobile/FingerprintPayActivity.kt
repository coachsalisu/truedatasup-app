package com.truedata.mobile

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat

/**
 * Fingerprint check for purchases (Buy Data / Buy Airtime), Dec 2026.
 * A normal full screen, exactly like the lock screen (whose fingerprint works on
 * every phone). Shows "Confirm purchase" and the fingerprint box; tells
 * MainActivity whether the finger was good. MainActivity then fills in the PIN.
 */
class FingerprintPayActivity : AppCompatActivity() {

    companion object {
        /** True while this screen is open, so the app doesn't ask for the lock screen again. */
        @Volatile var active = false
    }

    private var done = false
    private var prompt: BiometricPrompt? = null

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        active = true
        try {
            setContentView(buildScreen())

            val ok = BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            if (ok != BiometricManager.BIOMETRIC_SUCCESS) {
                Toast.makeText(this, "Fingerprint is not available on this phone", Toast.LENGTH_SHORT).show()
                finishWith(RESULT_CANCELED)
                return
            }
            // created in onCreate, same as the lock screen
            prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        finishWith(RESULT_OK)
                    }
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        if (errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON) {
                            finishWith(RESULT_CANCELED)      // "Use PIN" in the fingerprint box
                        } else if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                                   errorCode != BiometricPrompt.ERROR_CANCELED) {
                            Toast.makeText(this@FingerprintPayActivity, errString, Toast.LENGTH_SHORT).show()
                        }
                        // otherwise stay on this screen: they can tap "Try fingerprint again" or "Use PIN"
                    }
                })
            showPrompt()
        } catch (e: Throwable) {
            Toast.makeText(this, "Fingerprint error: " + (e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
            finishWith(RESULT_CANCELED)
        }
    }

    private fun showPrompt() {
        try {
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle("Confirm purchase")
                .setSubtitle("Use your fingerprint to approve")
                .setNegativeButtonText("Use PIN")
                .build()
            prompt?.authenticate(info)
        } catch (e: Throwable) {
            Toast.makeText(this, "Fingerprint error: " + (e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
        }
    }

    /** Simple screen in TrueData colours (built in code, no extra layout file needed). */
    private fun buildScreen(): LinearLayout {
        val purple = Color.parseColor("#5A55D2")
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#F6F6FB"))
            setPadding(dp(32), dp(32), dp(32), dp(32))
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

            addView(TextView(context).apply {
                text = "🔒"    // lock emoji
                textSize = 40f
                gravity = Gravity.CENTER
            })
            addView(TextView(context).apply {
                text = "Confirm purchase"
                textSize = 22f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor("#1A1A2E"))
                gravity = Gravity.CENTER
                setPadding(0, dp(16), 0, dp(8))
            })
            addView(TextView(context).apply {
                text = "Place your finger on the fingerprint sensor"
                textSize = 15f
                setTextColor(Color.parseColor("#666666"))
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, dp(32))
            })
            addView(Button(context).apply {
                text = "Try fingerprint again"
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(purple) }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply { bottomMargin = dp(12) }
                setOnClickListener { showPrompt() }
            })
            addView(Button(context).apply {
                text = "Use PIN instead"
                isAllCaps = false
                setTextColor(purple)
                background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(Color.WHITE); setStroke(dp(2), purple) }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52))
                setOnClickListener { finishWith(RESULT_CANCELED) }
            })
        }
    }

    private fun finishWith(code: Int) {
        if (done) return
        done = true
        try { prompt?.cancelAuthentication() } catch (e: Throwable) { }
        setResult(code)
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        finishWith(RESULT_CANCELED)
    }

    override fun onDestroy() {
        active = false
        super.onDestroy()
    }
}
