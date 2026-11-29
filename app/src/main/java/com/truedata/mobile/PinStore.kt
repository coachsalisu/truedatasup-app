package com.truedata.mobile

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Lock screen: stores a salted hash of the PIN, so the lock screen can check
 * a PIN completely offline.
 *
 * Fingerprint purchases (Nov 2026): the website needs the real PIN to approve
 * a purchase, so a copy is also kept ENCRYPTED with a key that lives inside the
 * phone's secure hardware (Android Keystore - the key can never be read out of
 * the phone). The app only decrypts it after the customer passes the
 * fingerprint check, and only hands it to truedata.com.ng.
 */
class PinStore(context: Context) {

    private val prefs = context.getSharedPreferences("truedata_lock", Context.MODE_PRIVATE)

    fun isPinSet(): Boolean = prefs.contains("pin_hash")

    fun savePin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = hash(pin, salt)
        prefs.edit()
            .putString("pin_hash", hash)
            .putString("pin_salt", bytesToHex(salt))
            .apply()
        rememberForPay(pin)
    }

    fun verifyPin(pin: String): Boolean {
        val storedHash = prefs.getString("pin_hash", null) ?: return false
        val saltHex = prefs.getString("pin_salt", null) ?: return false
        val salt = hexToBytes(saltHex)
        return hash(pin, salt) == storedHash
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    /* ---------------- Fingerprint purchases ---------------- */

    /** True when a fingerprint can fill the PIN for purchases on this phone. */
    fun hasPayPin(): Boolean = isPinSet() && prefs.contains("pay_pin")

    /** Keep an encrypted copy of a PIN we know is right (lock screen / website confirmed it). */
    fun rememberForPay(pin: String) {
        if (pin.length != 4 || !pin.all { it.isDigit() }) return
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, payKey())
            val enc = cipher.doFinal(pin.toByteArray(Charsets.UTF_8))
            val packed = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
                    Base64.encodeToString(enc, Base64.NO_WRAP)
            prefs.edit().putString("pay_pin", packed).apply()
        } catch (_: Throwable) {
            // Phone's secure storage not available - fingerprint purchases just stay off.
            prefs.edit().remove("pay_pin").apply()
        }
    }

    /** Only call AFTER a successful fingerprint check. */
    fun readPayPin(): String? {
        val packed = prefs.getString("pay_pin", null) ?: return null
        return try {
            val iv = Base64.decode(packed.substringBefore(":"), Base64.NO_WRAP)
            val enc = Base64.decode(packed.substringAfter(":"), Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, payKey(), GCMParameterSpec(128, iv))
            val pin = String(cipher.doFinal(enc), Charsets.UTF_8)
            if (pin.length == 4 && pin.all { it.isDigit() } && verifyPin(pin)) pin else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun payKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun hash(pin: String, salt: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        val bytes = digest.digest(pin.toByteArray(Charsets.UTF_8))
        return bytesToHex(bytes)
    }

    private fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> ((Character.digit(hex[i * 2], 16) shl 4) + Character.digit(hex[i * 2 + 1], 16)).toByte() }

    companion object {
        private const val KEY_ALIAS = "truedata_pay_pin"
    }
}
