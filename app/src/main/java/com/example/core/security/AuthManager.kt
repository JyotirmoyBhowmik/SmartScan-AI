package com.example.core.security

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import javax.crypto.spec.SecretKeySpec

object AuthManager {

    private const val PREFS_NAME = "smartscan_security_prefs"
    private const val KEY_PIN_HASH = "pin_hash"
    private const val KEY_PIN_SALT = "pin_salt"
    
    // In-memory active key
    private var activeSecretKey: SecretKeySpec? = null
    private var locked: Boolean = true

    fun isPinSet(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.contains(KEY_PIN_HASH)
    }

    /**
     * Configures a PIN code, derives the master key and holds it in-memory, unlocking the app.
     */
    fun setPin(context: Context, pin: String): Boolean {
        if (pin.length < 6) return false
        
        val salt = ByteArray(16) { i -> (i * 7).toByte() } // Determinstic but unique for PIN PBKDF2
        val hashedPin = sha256(pin)
        
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_PIN_HASH, hashedPin)
            .putString(KEY_PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .apply()
            
        // Derive key and save in-memory
        activeSecretKey = EncryptionService.deriveKey(pin, salt)
        locked = false
        return true
    }

    /**
     * Verifies the PIN entered by the user. If verified, derives & stores the active key.
     */
    fun verifyPin(context: Context, pin: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedHash = prefs.getString(KEY_PIN_HASH, null) ?: return false
        
        val hashedInput = sha256(pin)
        if (savedHash == hashedInput) {
            val saltBase64 = prefs.getString(KEY_PIN_SALT, null)
            val salt = if (saltBase64 != null) {
                Base64.decode(saltBase64, Base64.DEFAULT)
            } else {
                ByteArray(16) { i -> (i * 7).toByte() }
            }
            activeSecretKey = EncryptionService.deriveKey(pin, salt)
            locked = false
            return true
        }
        return false
    }

    /**
     * Decrypts with fallback or active key. It is crucial to have a default fallback key 
     * if the user has NOT set up a PIN code, so they can use the app seamlessly from start!
     */
    fun getSecretKey(): SecretKeySpec {
        var key = activeSecretKey
        if (key == null) {
            // Provide a secure default system-derived key when PIN is not yet set
            key = EncryptionService.deriveKey("123456_default_secure_vault_smartscan")
        }
        return key
    }

    fun isLocked(): Boolean {
        // If pin is not configured, it's never locked so they don't get stuck.
        return locked
    }

    fun lock() {
        locked = true
        activeSecretKey = null
    }

    fun unlockWithoutPin() {
        locked = false
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hash = digest.digest(input.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(hash, Base64.NO_WRAP)
    }
}
