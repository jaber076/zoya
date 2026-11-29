package com.example.license

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Tracks the first-time 10-minute free voice trial allowance.
 * Persists elapsed usage encrypted with an Android Keystore AES-256-GCM key so
 * restarting the app retains the exact remaining trial balance.
 */
class ZoyaFreeTrialManager(private val appContext: Context) {

    private val prefs by lazy {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    @Volatile
    private var usedMs: Long = loadUsedMs()

    @Volatile
    private var unsavedDeltaMs: Long = 0L

    private val _remainingMs = MutableStateFlow((TOTAL_TRIAL_MS - usedMs).coerceAtLeast(0L))
    val remainingMs: StateFlow<Long> = _remainingMs.asStateFlow()

    @Synchronized
    fun getRemainingMs(): Long {
        return (TOTAL_TRIAL_MS - usedMs).coerceAtLeast(0L)
    }

    @Synchronized
    fun isTrialExpired(): Boolean {
        return usedMs >= TOTAL_TRIAL_MS
    }

    @Synchronized
    fun addElapsedMs(deltaMs: Long): Long {
        if (deltaMs <= 0L) return getRemainingMs()
        usedMs = (usedMs + deltaMs).coerceAtMost(TOTAL_TRIAL_MS)
        unsavedDeltaMs += deltaMs
        val remaining = (TOTAL_TRIAL_MS - usedMs).coerceAtLeast(0L)
        _remainingMs.value = remaining
        if (unsavedDeltaMs >= PERSIST_INTERVAL_MS || remaining == 0L) {
            persistUsedMs(usedMs)
            unsavedDeltaMs = 0L
        }
        return remaining
    }

    @Synchronized
    fun flush() {
        if (unsavedDeltaMs > 0L) {
            persistUsedMs(usedMs)
            unsavedDeltaMs = 0L
        }
    }

    private fun loadUsedMs(): Long {
        val raw = prefs.getString(KEY_USED_MS, null) ?: return 0L
        val decoded = decryptString(raw)?.toLongOrNull() ?: return 0L
        return decoded.coerceIn(0L, TOTAL_TRIAL_MS)
    }

    private fun persistUsedMs(value: Long) {
        val encoded = encryptString(value.toString())
        prefs.edit().putString(KEY_USED_MS, encoded).apply()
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
        val key = getOrCreateAesKey()
            ?: return "$PREFIX_FALLBACK${Base64.encodeToString(plainText.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)}"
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
        const val TOTAL_TRIAL_MS: Long = 10L * 60L * 1000L // 10 minutes
        private const val PERSIST_INTERVAL_MS: Long = 5_000L
        private const val PREFS_NAME = "ZoyaFreeTrialVaultPrefs"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "zoya_trial_vault_aes_gcm_key"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFIX_KEYSTORE = "ks1:"
        private const val PREFIX_FALLBACK = "b64:"
        private const val KEY_USED_MS = "enc_trial_used_ms"

        fun formatCountdown(remainingMs: Long): String {
            val totalSeconds = (remainingMs.coerceAtLeast(0L) + 999L) / 1000L
            val minutes = totalSeconds / 60L
            val seconds = totalSeconds % 60L
            return String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
