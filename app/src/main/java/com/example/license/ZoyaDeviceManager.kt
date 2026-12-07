package com.example.license

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import java.security.MessageDigest
import java.util.UUID

class ZoyaDeviceManager(private val appContext: Context) {

    private val prefs by lazy {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    @SuppressLint("HardwareIds")
    fun getDeviceIdentity(appVersionName: String, appVersionCode: Int): ZoyaDeviceIdentity {
        val androidId = runCatching {
            Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty().trim()

        val installId = getOrCreateInstallId()
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        val brand = Build.BRAND.orEmpty().trim()
        val hardware = Build.HARDWARE.orEmpty().trim()

        val releaseCertBinding = if (!com.example.BuildConfig.DEBUG) {
            com.example.security.ZoyaIntegrityGuard.getSigningCertSha256(appContext)
        } else {
            ""
        }

        val rawSeed = listOf(
            "zoya-v1",
            appContext.packageName,
            androidId.ifBlank { installId },
            manufacturer,
            model,
            brand,
            hardware,
            releaseCertBinding
        ).joinToString("|")

        val fingerprint = sha256Hex(rawSeed)
        val displayName = when {
            model.startsWith(manufacturer, ignoreCase = true) && model.isNotBlank() -> model
            manufacturer.isNotBlank() && model.isNotBlank() -> "$manufacturer $model"
            model.isNotBlank() -> model
            else -> "Android Device"
        }

        val osVersion = "Android ${Build.VERSION.RELEASE ?: "Unknown"} (API ${Build.VERSION.SDK_INT})"

        return ZoyaDeviceIdentity(
            fingerprint = fingerprint,
            shortId = fingerprint.take(12).uppercase(),
            deviceName = displayName,
            osVersion = osVersion,
            appVersion = appVersionName,
            appVersionCode = appVersionCode
        )
    }

    private fun getOrCreateInstallId(): String {
        val existing = prefs.getString(KEY_INSTALL_ID, null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_INSTALL_ID, created).apply()
        return created
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString(separator = "") { byte -> "%02x".format(byte) }
    }

    companion object {
        private const val PREFS_NAME = "ZoyaDeviceIdentityPrefs"
        private const val KEY_INSTALL_ID = "install_id"
    }
}
