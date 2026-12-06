package com.example.license

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

sealed interface LicenseApiOutcome {
    data class Activated(
        val sessionToken: String,
        val sessionExpiresAt: String?,
        val userEmail: String,
        val subscription: ZoyaSubscriptionInfo,
        val remoteConfig: ZoyaRemoteConfig,
        val announcements: List<ZoyaRemoteAnnouncement>
    ) : LicenseApiOutcome

    data class Verified(
        val userEmail: String?,
        val subscription: ZoyaSubscriptionInfo,
        val remoteConfig: ZoyaRemoteConfig,
        val announcements: List<ZoyaRemoteAnnouncement>
    ) : LicenseApiOutcome

    data class Denied(
        val httpCode: Int,
        val code: String,
        val reason: String,
        val shouldClearSession: Boolean
    ) : LicenseApiOutcome

    data class NetworkError(
        val message: String
    ) : LicenseApiOutcome
}

class ZoyaLicenseApiClient(
    private val sessionManager: ZoyaSessionManager,
    baseUrl: String = DEFAULT_BASE_URL
) {
    private val normalizedBaseUrl: String = baseUrl.trim().trimEnd('/').also {
        require(it.startsWith("https://")) {
            "Zoya license backend requires HTTPS."
        }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val token = sessionManager.getSessionToken()
            val builder = chain.request().newBuilder()
                .header("Accept", "application/json")
                .header("X-Requested-With", "ZoyaAndroidClient")
            if (!token.isNullOrBlank()) {
                builder.header("Authorization", "Bearer $token")
            }
            chain.proceed(builder.build())
        }
        .build()

    suspend fun activateLicense(
        licenseKey: String,
        email: String,
        identity: ZoyaDeviceIdentity
    ): LicenseApiOutcome = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("licenseKey", licenseKey.trim().uppercase())
            put("email", email.trim().lowercase())
            put("deviceFingerprint", identity.fingerprint)
            put("deviceName", identity.deviceName)
            put("osVersion", identity.osVersion)
            put("appVersion", identity.appVersion)
            put("appVersionCode", identity.appVersionCode)
        }

        try {
            val request = Request.Builder()
                .url("$normalizedBaseUrl/api/v1/android/activate")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            client.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                val obj = parseJsonObjectOrNull(rawBody)

                if (response.isSuccessful && obj != null) {
                    val isSuccess = obj.boolOrNull("success", "valid") ?: true
                    val sessionToken = obj.strOrNull("sessionToken", "session_token", "token").orEmpty()
                    if (isSuccess && sessionToken.isNotBlank()) {
                        val userObj = obj.objOrNull("user")
                        val resolvedEmail = userObj?.strOrNull("email")
                            ?: obj.strOrNull("email")
                            ?: email.trim().lowercase()
                        val expiresAt = obj.strOrNull("sessionExpiresAt", "session_expires_at", "expiresAt", "expires_at")
                        val subscription = parseSubscription(
                            obj.objOrNull("subscription", "license"),
                            fallbackMask = maskKey(licenseKey)
                        )
                        val remoteConfig = parseRemoteConfig(obj.objOrNull("remoteConfig", "remote_config", "config"))
                        val announcements = parseAnnouncements(
                            obj.arrOrNull("announcements")
                        ).ifEmpty { remoteConfig.announcements }

                        return@withContext LicenseApiOutcome.Activated(
                            sessionToken = sessionToken,
                            sessionExpiresAt = expiresAt,
                            userEmail = resolvedEmail,
                            subscription = subscription,
                            remoteConfig = remoteConfig.copy(announcements = announcements),
                            announcements = announcements
                        )
                    }
                }

                val code = obj?.strOrNull("code", "errorCode", "error_code")
                    ?: "ACTIVATION_FAILED_${response.code}"
                val reason = extractErrorReason(
                    obj = obj,
                    httpCode = response.code,
                    fallback = "License activation denied by server."
                )
                LicenseApiOutcome.Denied(
                    httpCode = response.code,
                    code = code,
                    reason = reason,
                    shouldClearSession = true
                )
            }
        } catch (ex: Exception) {
            LicenseApiOutcome.NetworkError(
                "Zoya server se connect nahi ho paya. Internet check karke dobara try karo."
            )
        }
    }

    suspend fun verifyLicense(
        identity: ZoyaDeviceIdentity
    ): LicenseApiOutcome = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("deviceFingerprint", identity.fingerprint)
            put("appVersionCode", identity.appVersionCode)
            put("appVersion", identity.appVersion)
        }

        try {
            val request = Request.Builder()
                .url("$normalizedBaseUrl/api/v1/android/verify")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            client.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                val obj = parseJsonObjectOrNull(rawBody)

                if (response.code == 401 || response.code == 403) {
                    val code = obj?.strOrNull("code", "errorCode", "error_code") ?: "ACCESS_REVOKED"
                    val reason = extractErrorReason(
                        obj = obj,
                        httpCode = response.code,
                        fallback = "Access revoked by server. Please sign in with an active license key."
                    )
                    val shouldClear = response.code == 401 || code in REVOCATION_CODES
                    return@withContext LicenseApiOutcome.Denied(
                        httpCode = response.code,
                        code = code,
                        reason = reason,
                        shouldClearSession = shouldClear
                    )
                }

                if (response.isSuccessful && obj != null) {
                    val isValid = obj.boolOrNull("valid", "success") ?: false
                    if (isValid) {
                        val subscription = parseSubscription(
                            obj.objOrNull("subscription", "license"),
                            fallbackMask = sessionManager.getMaskedLicenseKey()
                        )
                        val remoteConfig = parseRemoteConfig(obj.objOrNull("remoteConfig", "remote_config", "config"))
                        val announcements = parseAnnouncements(
                            obj.arrOrNull("announcements")
                        ).ifEmpty { remoteConfig.announcements }
                        val resolvedEmail = obj.objOrNull("user")?.strOrNull("email")
                            ?: obj.strOrNull("email")

                        return@withContext LicenseApiOutcome.Verified(
                            userEmail = resolvedEmail,
                            subscription = subscription,
                            remoteConfig = remoteConfig.copy(announcements = announcements),
                            announcements = announcements
                        )
                    }
                }

                val code = obj?.strOrNull("code", "errorCode", "error_code")
                    ?: "VERIFICATION_FAILED_${response.code}"
                val reason = extractErrorReason(
                    obj = obj,
                    httpCode = response.code,
                    fallback = "License verification failed."
                )
                val shouldClear = code in REVOCATION_CODES || response.code in listOf(401, 403, 404)
                LicenseApiOutcome.Denied(
                    httpCode = response.code,
                    code = code,
                    reason = reason,
                    shouldClearSession = shouldClear
                )
            }
        } catch (ex: Exception) {
            LicenseApiOutcome.NetworkError(
                "License server se verify nahi ho paya. Internet connection check karke Retry karo."
            )
        }
    }

    suspend fun fetchRemoteConfig(): ZoyaRemoteConfig? = fetchRemoteConfigResult().getOrNull()

    suspend fun fetchRemoteConfigResult(): Result<ZoyaRemoteConfig> = withContext(Dispatchers.IO) {
        val endpoints = listOf(
            "$normalizedBaseUrl/api/v1/android/remote-config",
            "$normalizedBaseUrl/api/v1/android/app-update"
        )
        var lastError: Exception? = null
        var mergedConfig: ZoyaRemoteConfig? = null

        for (url in endpoints) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .get()
                    .build()

                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        if (response.code != 404) {
                            lastError = IllegalStateException("HTTP ${response.code}")
                        }
                        return@use
                    }
                    val obj = parseJsonObjectOrNull(response.body?.string().orEmpty()) ?: return@use
                    val configObj = obj.objOrNull("remoteConfig", "remote_config", "config") ?: obj
                    val parsed = parseRemoteConfig(configObj, parentObj = obj)
                    val topAnnouncements = parseAnnouncements(obj.arrOrNull("announcements"))
                    val resolved = if (topAnnouncements.isNotEmpty() && parsed.announcements.isEmpty()) {
                        parsed.copy(announcements = topAnnouncements)
                    } else {
                        parsed
                    }

                    mergedConfig = if (mergedConfig == null) {
                        resolved
                    } else {
                        val existing = mergedConfig!!
                        existing.copy(
                            latestAppVersion = existing.latestAppVersion ?: resolved.latestAppVersion,
                            latestAppVersionCode = existing.latestAppVersionCode ?: resolved.latestAppVersionCode,
                            updatePublished = existing.updatePublished || resolved.updatePublished,
                            updateTitle = existing.updateTitle ?: resolved.updateTitle,
                            updateNotes = existing.updateNotes ?: resolved.updateNotes,
                            updateUrl = existing.updateUrl ?: resolved.updateUrl,
                            updatePublishedAt = existing.updatePublishedAt ?: resolved.updatePublishedAt
                        )
                    }

                    // If primary endpoint already includes a published update or explicit update status, stop early.
                    val hasUpdateBlock = obj.objOrNull("appUpdate", "app_update", "update") != null ||
                        configObj.objOrNull("appUpdate", "app_update", "update") != null ||
                        resolved.updatePublished ||
                        !resolved.latestAppVersion.isNullOrBlank()
                    if (hasUpdateBlock) {
                        return@withContext Result.success(mergedConfig!!)
                    }
                }
            } catch (ex: Exception) {
                lastError = ex
            }
        }

        val finalConfig = mergedConfig
        if (finalConfig != null) {
            Result.success(finalConfig)
        } else {
            Result.failure(lastError ?: IllegalStateException("Owner panel server se connect nahi ho paya."))
        }
    }

    suspend fun logout(): Boolean = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("$normalizedBaseUrl/api/v1/android/logout")
                .post("{}".toRequestBody(JSON_MEDIA_TYPE))
                .build()
            client.newCall(request).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    private fun parseJsonObjectOrNull(raw: String): JsonObject? {
        if (raw.isBlank()) return null
        return runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
    }

    private fun parseSubscription(obj: JsonObject?, fallbackMask: String?): ZoyaSubscriptionInfo {
        if (obj == null) {
            return ZoyaSubscriptionInfo(licenseKeyMasked = fallbackMask)
        }
        val plan = obj.strOrNull("planName", "plan_name", "plan", "tier") ?: "Pro License"
        val status = obj.strOrNull("status") ?: "active"
        val expiresAt = obj.strOrNull("expiresAt", "expires_at", "expiryDate", "expiry_date", "validUntil", "valid_until")
        val maxDevices = obj.intOrNull("maxDevices", "max_devices", "deviceLimit", "device_limit")
        val activeDevices = obj.intOrNull("activeDevices", "active_devices", "usedDevices", "used_devices")
        val keyMasked = obj.strOrNull("licenseKeyMasked", "license_key_masked", "keyMasked") ?: fallbackMask

        return ZoyaSubscriptionInfo(
            planName = plan,
            status = status,
            expiresAt = expiresAt,
            maxDevices = maxDevices,
            activeDevices = activeDevices,
            licenseKeyMasked = keyMasked
        )
    }

    private fun parseRemoteConfig(obj: JsonObject?, parentObj: JsonObject? = null): ZoyaRemoteConfig {
        if (obj == null) return ZoyaRemoteConfig()
        val aiEnabled = obj.boolOrNull("aiServiceEnabled", "ai_service_enabled", "aiEnabled", "ai_enabled") ?: true
        val maintenance = obj.boolOrNull("maintenanceMode", "maintenance_mode") ?: false
        val maintenanceMsg = obj.strOrNull("maintenanceMessage", "maintenance_message", "maintenanceReason")
        val minVersion = obj.intOrNull("minAppVersionCode", "min_app_version_code")

        val updateObj = obj.objOrNull("appUpdate", "app_update", "update")
            ?: parentObj?.objOrNull("appUpdate", "app_update", "update")

        val latestVersion = updateObj?.strOrNull(
            "version", "versionName", "version_name", "tagName", "tag_name", "latestAppVersion", "latest_app_version"
        ) ?: obj.strOrNull("latestAppVersion", "latest_app_version", "updateVersion", "update_version")

        val latestVersionCode = updateObj?.intOrNull(
            "versionCode", "version_code", "latestAppVersionCode", "latest_app_version_code"
        ) ?: obj.intOrNull("latestAppVersionCode", "latest_app_version_code", "updateVersionCode", "update_version_code")

        val rawUpdateUrl = updateObj?.strOrNull(
            "apkUrl", "apk_url", "apkDownloadUrl", "apk_download_url", "downloadUrl", "download_url", "updateUrl", "update_url"
        ) ?: obj.strOrNull("updateUrl", "update_url", "apkUrl", "apk_url", "apkDownloadUrl", "apk_download_url")
        val safeUpdateUrl = rawUpdateUrl?.takeIf { it.startsWith("https://", ignoreCase = true) }

        val updateTitle = updateObj?.strOrNull("title", "updateTitle", "update_title")
            ?: obj.strOrNull("updateTitle", "update_title")
        val updateNotes = updateObj?.strOrNull(
            "notes", "updateNotes", "update_notes", "releaseNotes", "release_notes", "changelog", "description", "message"
        ) ?: obj.strOrNull("updateNotes", "update_notes", "releaseNotes", "release_notes", "changelog")
        val updatePublishedAt = updateObj?.strOrNull("publishedAt", "published_at", "updatedAt", "updated_at")
            ?: obj.strOrNull("updatePublishedAt", "update_published_at")

        val explicitBoolPublish = updateObj?.boolOrNull("isPublished", "is_published", "published", "updatePublished", "update_published")
            ?: obj.boolOrNull("updatePublished", "update_published", "isUpdatePublished", "is_update_published", "isPublished", "is_published")
        val statusString = (
            updateObj?.strOrNull("status", "state")
                ?: obj.strOrNull("updateStatus", "update_status")
            )?.lowercase()
        val explicitStatusPublish = when (statusString) {
            "published", "live", "active", "released" -> true
            "draft", "pending", "unpublished", "hidden", "review" -> false
            else -> null
        }

        val isUpdatePublished = when {
            explicitBoolPublish != null -> explicitBoolPublish
            explicitStatusPublish != null -> explicitStatusPublish
            else -> !latestVersion.isNullOrBlank() && (!safeUpdateUrl.isNullOrBlank() || !updateNotes.isNullOrBlank())
        }

        val flagsObj = obj.objOrNull("featureFlags", "feature_flags")
        val flags = buildMap {
            flagsObj?.forEach { (key, value) ->
                val boolVal = (value as? JsonPrimitive)?.booleanOrNull
                if (boolVal != null) put(key, boolVal)
            }
        }
        val announcements = parseAnnouncements(obj.arrOrNull("announcements"))

        return ZoyaRemoteConfig(
            aiServiceEnabled = aiEnabled,
            maintenanceMode = maintenance,
            maintenanceMessage = maintenanceMsg,
            minAppVersionCode = minVersion,
            latestAppVersion = latestVersion,
            latestAppVersionCode = latestVersionCode,
            updatePublished = isUpdatePublished,
            updateTitle = updateTitle,
            updateNotes = updateNotes,
            updateUrl = safeUpdateUrl,
            updatePublishedAt = updatePublishedAt,
            featureFlags = flags,
            announcements = announcements
        )
    }

    private fun parseAnnouncements(array: JsonArray?): List<ZoyaRemoteAnnouncement> {
        if (array == null) return emptyList()
        return array.mapIndexedNotNull { index, element ->
            val item = element as? JsonObject ?: return@mapIndexedNotNull null
            val title = item.strOrNull("title", "heading") ?: return@mapIndexedNotNull null
            val message = item.strOrNull("message", "body", "content").orEmpty()
            val id = item.strOrNull("id", "_id") ?: "ann_$index"
            val category = item.strOrNull("category", "type", "priority") ?: "ANNOUNCEMENT"
            val createdAt = item.strOrNull("createdAt", "created_at", "publishedAt", "published_at")
            ZoyaRemoteAnnouncement(
                id = id,
                title = title,
                message = message,
                category = category.uppercase(),
                createdAt = createdAt
            )
        }
    }

    private fun extractErrorReason(obj: JsonObject?, httpCode: Int, fallback: String): String {
        val fromJson = obj?.strOrNull("reason", "message", "error", "detail")
        if (!fromJson.isNullOrBlank()) return fromJson
        return when (httpCode) {
            400 -> "Invalid license key or email format."
            401 -> "Session expired or invalid license key."
            403 -> "Access blocked or device limit reached."
            404 -> "License key not found on server."
            429 -> "Too many attempts. Please wait a moment and try again."
            in 500..599 -> "Zoya server temporarily unavailable (HTTP $httpCode)."
            else -> "$fallback (HTTP $httpCode)"
        }
    }

    private fun maskKey(key: String): String {
        val clean = key.trim().uppercase()
        return if (clean.length <= 8) "****${clean.takeLast(4)}" else "${clean.take(4)}••••${clean.takeLast(4)}"
    }

    private fun JsonObject.strOrNull(vararg keys: String): String? {
        for (key in keys) {
            val value = this[key] as? JsonPrimitive ?: continue
            val content = value.content.trim()
            if (content.isNotEmpty() && !content.equals("null", ignoreCase = true)) {
                return content
            }
        }
        return null
    }

    private fun JsonObject.boolOrNull(vararg keys: String): Boolean? {
        for (key in keys) {
            val value = this[key] as? JsonPrimitive ?: continue
            val parsed = value.booleanOrNull
            if (parsed != null) return parsed
        }
        return null
    }

    private fun JsonObject.intOrNull(vararg keys: String): Int? {
        for (key in keys) {
            val value = this[key] as? JsonPrimitive ?: continue
            val parsed = value.intOrNull
            if (parsed != null) return parsed
        }
        return null
    }

    private fun JsonObject.objOrNull(vararg keys: String): JsonObject? {
        for (key in keys) {
            val value = this[key] as? JsonObject
            if (value != null) return value
        }
        return null
    }

    private fun JsonObject.arrOrNull(vararg keys: String): JsonArray? {
        for (key in keys) {
            val value = this[key] as? JsonArray
            if (value != null) return value
        }
        return null
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://zoyaowner.ai.studio"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val REVOCATION_CODES = setOf(
            "SESSION_REVOKED",
            "DEVICE_REVOKED",
            "USER_BLOCKED",
            "LICENSE_REVOKED",
            "LICENSE_EXPIRED",
            "INVALID_SESSION",
            "SESSION_EXPIRED",
            "ACCESS_REVOKED"
        )
    }
}
