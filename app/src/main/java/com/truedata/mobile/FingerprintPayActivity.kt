package com.truedata.mobile

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat

/**
 * Fingerprint check for purchases (Buy Data / Buy Airtime), Dec 2026.
 * Works exactly like the lock screen's fingerprint (which works on every phone):
 * an invisible screen opens, shows the fingerprint box, and tells MainActivity
 * whether the finger was good. MainActivity then fills in the PIN on the page.
 */
class FingerprintPayActivity : AppCompatActivity() {

    companion object {
        /** True while the fingerprint box is open, so the app doesn't ask for the lock screen again. */
        @Volatile var active = false
    }

    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        active = true
        try {
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window.setDimAmount(0f)
        } catch (e: Throwable) { }

        try {
            val ok = BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            if (ok != BiometricManager.BIOMETRIC_SUCCESS) {
                Toast.makeText(this, "Fingerprint is not available on this phone", Toast.LENGTH_SHORT).show()
                finishWith(RESULT_CANCELED)
                return
            }
            val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        finishWith(RESULT_OK)
                    }
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        if (errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                            errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                            errorCode != BiometricPrompt.ERROR_CANCELED) {
                            Toast.makeText(this@FingerprintPayActivity, errString, Toast.LENGTH_SHORT).show()
                        }
                        finishWith(RESULT_CANCELED)
                    }
                })
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle("Confirm purchase")
                .setSubtitle("Use your fingerprint to approve")
                .setNegativeButtonText("Use PIN")
                .build()
            prompt.authenticate(info)
        } catch (e: Throwable) {
            Toast.makeText(this, "Fingerprint error: " + (e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
            finishWith(RESULT_CANCELED)
        }
    }

    private fun finishWith(code: Int) {
        if (done) return
        done = true
        setResult(code)
        finish()
        overridePendingTransition(0, 0)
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
