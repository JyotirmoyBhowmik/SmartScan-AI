package com.example.core.security

import android.util.Base64
import java.security.spec.KeySpec
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import java.security.SecureRandom

object EncryptionService {

    private const val ALGORITHM = "AES"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val ITERATION_COUNT = 310000
    private const val KEY_LENGTH = 256
    private const val IV_LENGTH_BYTES = 12
    private const val TAG_LENGTH_BITS = 128

    // Fallback static salt if none exists
    private val DEFAULT_SALT = byteArrayOf(
        0x53.toByte(), 0x6d.toByte(), 0x61.toByte(), 0x72.toByte(),
        0x74.toByte(), 0x53.toByte(), 0x63.toByte(), 0x61.toByte(),
        0x6e.toByte(), 0x41.toByte(), 0x49.toByte(), 0x20.toByte(),
        0x53.toByte(), 0x61.toByte(), 0x6c.toByte(), 0x74.toByte()
    )

    /**
     * Derives an AES-256 secret key from the given PIN code and salt.
     */
    fun deriveKey(pin: String, salt: ByteArray = DEFAULT_SALT): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
        val spec: KeySpec = PBEKeySpec(pin.toCharArray(), salt, ITERATION_COUNT, KEY_LENGTH)
        val tmp = factory.generateSecret(spec)
        return SecretKeySpec(tmp.encoded, ALGORITHM)
    }

    /**
     * Encrypts the clean string using AES-256GCM.
     * Returns: Formatted string: "base64_iv:base64_ciphertext"
     */
    fun encrypt(plainText: String, secretKey: SecretKeySpec): String {
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val iv = ByteArray(IV_LENGTH_BYTES)
            SecureRandom().nextBytes(iv)
            val gcmSpec = GCMParameterSpec(TAG_LENGTH_BITS, iv)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, gcmSpec)
            
            val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            
            val ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val cipherTextBase64 = Base64.encodeToString(cipherText, Base64.NO_WRAP)
            
            return "$ivBase64:$cipherTextBase64"
        } catch (e: Exception) {
            throw RuntimeException("Encryption failed", e)
        }
    }

    /**
     * Decrypts the formatted string ("base64_iv:base64_ciphertext") using AES-256GCM.
     */
    fun decrypt(encryptedPayload: String, secretKey: SecretKeySpec): String {
        try {
            val parts = encryptedPayload.split(":")
            if (parts.size != 2) {
                throw IllegalArgumentException("Invalid encrypted payload format")
            }
            val iv = Base64.decode(parts[0], Base64.DEFAULT)
            val cipherText = Base64.decode(parts[1], Base64.DEFAULT)
            
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val gcmSpec = GCMParameterSpec(TAG_LENGTH_BITS, iv)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, gcmSpec)
            
            val decryptedBytes = cipher.doFinal(cipherText)
            return String(decryptedBytes, Charsets.UTF_8)
        } catch (e: Exception) {
            throw RuntimeException("Decryption failed", e)
        }
    }
}
