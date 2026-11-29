package com.example.license

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Persists server-issued Bearer session tokens encrypted with an Android Keystore AES-256-GCM key.
 */
class ZoyaSessionManager(private val appContext: Context) {

    private val prefs by lazy {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    @Synchronized
    fun saveSession(
        sessionToken: String,
        expiresAt: String?,
        email: String,
        licenseKey: String? = null
    ) {
        val encryptedToken = encryptString(sessionToken)
        val encryptedKey = licenseKey?.takeIf { it.isNotBlank() }?.let { encryptString(it) }
        prefs.edit()
            .putString(KEY_SESSION_TOKEN, encryptedToken)
            .putString(KEY_SESSION_EXPIRES_AT, expiresAt.orEmpty())
            .putString(KEY_USER_EMAIL, email.trim().lowercase())
            .apply {
                if (encryptedKey != null) {
                    putString(KEY_LICENSE_KEY, encryptedKey)
                }
            }
            .apply()
    }

    @Synchronized
    fun getSessionToken(): String? {
        val stored = prefs.getString(KEY_SESSION_TOKEN, null) ?: return null
        return decryptString(stored)?.takeIf { it.isNotBlank() }
    }

    @Synchronized
    fun getSessionExpiresAt(): String? {
        return prefs.getString(KEY_SESSION_EXPIRES_AT, null)?.takeIf { it.isNotBlank() }
    }

    @Synchronized
    fun getUserEmail(): String {
        return prefs.getString(KEY_USER_EMAIL, "").orEmpty()
    }

    @Synchronized
    fun getMaskedLicenseKey(): String? {
        val stored = prefs.getString(KEY_LICENSE_KEY, null) ?: return null
        val plain = decryptString(stored)?.trim().orEmpty()
        if (plain.isBlank()) return null
        return if (plain.length <= 8) {
            "****${plain.takeLast(4)}"
        } else {
            "${plain.take(4)}••••${plain.takeLast(4)}"
        }
    }

    @Synchronized
    fun hasStoredSession(): Boolean {
        return !getSessionToken().isNullOrBlank()
    }

    @Synchronized
    fun clearSession(preserveEmail: Boolean = true) {
        val savedEmail = if (preserveEmail) getUserEmail() else ""
        prefs.edit()
            .remove(KEY_SESSION_TOKEN)
            .remove(KEY_SESSION_EXPIRES_AT)
            .remove(KEY_LICENSE_KEY)
            .apply {
                if (preserveEmail && savedEmail.isNotBlank()) {
                    putString(KEY_USER_EMAIL, savedEmail)
                } else {
                    remove(KEY_USER_EMAIL)
                }
            }
            .apply()
    }

    private fun getOrCreateAesKey(): SecretKey? {
        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing

            val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGen.init(spec)
            keyGen.generateKey()
        } catch (_: Exception) {
            null
        }
    }

    private fun encryptString(plainText: String): String {
        val key = getOrCreateAesKey() ?: return "$PREFIX_FALLBACK${Base64.encodeToString(plainText.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)}"
        return try {
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(1 + iv.size + cipherText.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(cipherText, 0, combined, 1 + iv.size, cipherText.size)
            "$PREFIX_KEYSTORE${Base64.encodeToString(combined, Base64.NO_WRAP)}"
        } catch (_: Exception) {
            "$PREFIX_FALLBACK${Base64.encodeToString(plainText.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)}"
        }
    }

    private fun decryptString(encoded: String): String? {
        return try {
            when {
                encoded.startsWith(PREFIX_KEYSTORE) -> {
                    val key = getOrCreateAesKey() ?: return null
                    val combined = Base64.decode(encoded.removePrefix(PREFIX_KEYSTORE), Base64.NO_WRAP)
                    if (combined.size < 14) return null
                    val ivLength = combined[0].toInt() and 0xFF
                    if (combined.size <= 1 + ivLength) return null
                    val iv = combined.copyOfRange(1, 1 + ivLength)
                    val cipherText = combined.copyOfRange(1 + ivLength, combined.size)
                    val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                    String(cipher.doFinal(cipherText), Charsets.UTF_8)
                }

                encoded.startsWith(PREFIX_FALLBACK) -> {
                    val raw = Base64.decode(encoded.removePrefix(PREFIX_FALLBACK), Base64.NO_WRAP)
                    String(raw, Charsets.UTF_8)
                }

                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val PREFS_NAME = "ZoyaSecureSessionPrefs"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "zoya_license_session_aes_gcm_key"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFIX_KEYSTORE = "ks1:"
        private const val PREFIX_FALLBACK = "b64:"
        private const val KEY_SESSION_TOKEN = "enc_session_token"
        private const val KEY_SESSION_EXPIRES_AT = "session_expires_at"
        private const val KEY_USER_EMAIL = "user_email"
        private const val KEY_LICENSE_KEY = "enc_license_key"
    }
}
