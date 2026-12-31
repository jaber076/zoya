package com.example.whatsapp

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale
import java.util.concurrent.TimeUnit

data class WasenderStatusResult(
    val connected: Boolean,
    val status: WasenderConnectionStatus,
    val rawStatus: String,
    val sessionPhone: String = "",
    val detail: String = ""
)

/**
 * Separate backend HTTP client for WasenderAPI (https://www.wasenderapi.com/api).
 * Keeps Meta Cloud API integration 100% isolated and untouched.
 */
object WasenderApiClient {

    private const val BASE_URL = "https://www.wasenderapi.com/api"
    private const val MIN_SEND_INTERVAL_MS = 1100L
    private const val MAX_SENDS_PER_MINUTE = 20

    private val json = Json { ignoreUnknownKeys = true }
    private val sendTimestamps = ArrayDeque<Long>()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(18, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Queries GET https://www.wasenderapi.com/api/status using Bearer Session API Key
     * from the encrypted backend vault to verify live WhatsApp session state.
     */
    suspend fun checkSessionStatus(
        context: Context,
        sessionApiKey: String
    ): Result<WasenderStatusResult> = withContext(Dispatchers.IO) {
        val cleanKey = sessionApiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(
                IllegalArgumentException("WasenderAPI Session API Key is missing.")
            )
        }
        val req = Request.Builder()
            .url("$BASE_URL/status")
            .header("Authorization", "Bearer $cleanKey")
            .header("Accept", "application/json")
            .get()
            .build()

        return@withContext try {
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = extractError(raw) ?: "WasenderAPI HTTP ${resp.code}"
                    WhatsAppSecureVault.recordAudit(context, "WASENDER_AUTH", "ERROR", "Status check failed: $err")
                    return@withContext Result.failure(IllegalStateException(err))
                }
                val parsed = parseStatusResponse(raw)
                WhatsAppSecureVault.recordAudit(
                    context,
                    "WASENDER_AUTH",
                    if (parsed.connected) "VERIFIED" else "INFO",
                    "WasenderAPI status: ${parsed.status.label} (${parsed.rawStatus})"
                )
                Result.success(parsed)
            }
        } catch (t: Throwable) {
            WhatsAppSecureVault.recordAudit(
                context,
                "WASENDER_AUTH",
                "ERROR",
                "WasenderAPI network error: ${t.message}"
            )
            Result.failure(t)
        }
    }

    fun parseStatusResponse(rawJson: String): WasenderStatusResult {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
        val dataObj = runCatching { root?.get("data")?.jsonObject }.getOrNull()
        val sessionObj = runCatching { root?.get("session")?.jsonObject }.getOrNull()

        val rawStatus = (
            root?.get("status")?.jsonPrimitive?.contentOrNull
                ?: dataObj?.get("status")?.jsonPrimitive?.contentOrNull
                ?: sessionObj?.get("status")?.jsonPrimitive?.contentOrNull
                ?: ""
            ).trim().lowercase(Locale.ROOT)

        val phone = (
            dataObj?.get("phone")?.jsonPrimitive?.contentOrNull
                ?: dataObj?.get("phoneNumber")?.jsonPrimitive?.contentOrNull
                ?: root?.get("phone")?.jsonPrimitive?.contentOrNull
                ?: sessionObj?.get("phone")?.jsonPrimitive?.contentOrNull
                ?: ""
            ).trim()

        val mapped = mapRawStatus(rawStatus)
        val connected = mapped == WasenderConnectionStatus.CONNECTED
        val detail = when (mapped) {
            WasenderConnectionStatus.CONNECTED ->
                "Session connected${if (phone.isNotBlank()) " ($phone)" else ""} • Ready for Aruhi commands & notifications"
            WasenderConnectionStatus.NEED_SCAN ->
                "WasenderAPI session requires QR scan in your Wasender dashboard."
            WasenderConnectionStatus.NEED_PASSKEY ->
                "WasenderAPI session requires Passkey approval in WhatsApp."
            WasenderConnectionStatus.CONNECTING ->
                "WasenderAPI session is currently connecting..."
            WasenderConnectionStatus.DISCONNECTED ->
                "WasenderAPI session is disconnected (${rawStatus.ifBlank { "offline" }})."
            WasenderConnectionStatus.ERROR ->
                "Unable to verify WasenderAPI session status."
        }
        return WasenderStatusResult(
            connected = connected,
            status = mapped,
            rawStatus = rawStatus.ifBlank { mapped.label },
            sessionPhone = phone,
            detail = detail
        )
    }

    fun mapRawStatus(rawStatus: String): WasenderConnectionStatus {
        return when (rawStatus.trim().lowercase(Locale.ROOT)) {
            "connected", "open", "ready", "authenticated" -> WasenderConnectionStatus.CONNECTED
            "connecting", "starting", "initializing" -> WasenderConnectionStatus.CONNECTING
            "need_scan", "qr", "qr_ready", "scan_qr" -> WasenderConnectionStatus.NEED_SCAN
            "need_passkey", "passkey_required" -> WasenderConnectionStatus.NEED_PASSKEY
            "disconnected", "logged_out", "expired", "close", "closed", "" -> WasenderConnectionStatus.DISCONNECTED
            else -> WasenderConnectionStatus.ERROR
        }
    }

    /**
     * Sends a text message to Boss's authorized WhatsApp number via POST https://www.wasenderapi.com/api/send-message.
     */
    suspend fun sendTextMessage(
        context: Context,
        sessionApiKey: String,
        authorizedOwnerPhone: String,
        recipientPhone: String,
        text: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = sessionApiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("WasenderAPI Session API Key not configured."))
        }
        if (!WhatsAppSecureVault.isAuthorizedOwner(recipientPhone, authorizedOwnerPhone)) {
            WhatsAppSecureVault.recordAudit(
                context,
                "WASENDER_POLICY",
                "BLOCK",
                "Blocked WasenderAPI outbound message to non-owner number"
            )
            return@withContext Result.failure(
                IllegalStateException("Blocked: WasenderAPI sends only to your Authorized Owner WhatsApp number.")
            )
        }
        val rateErr = checkRateLimit(context)
        if (rateErr != null) {
            return@withContext Result.failure(IllegalStateException(rateErr))
        }

        val toDigits = WhatsAppSecureVault.normalizePhoneDigits(recipientPhone)
        val payload = buildJsonObject {
            put("to", toDigits)
            put("text", text.take(4096))
        }.toString()

        val req = Request.Builder()
            .url("$BASE_URL/send-message")
            .header("Authorization", "Bearer $cleanKey")
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        return@withContext try {
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = extractError(raw) ?: "WasenderAPI HTTP ${resp.code}"
                    WhatsAppSecureVault.recordAudit(context, "WASENDER_SEND", "ERROR", "Wasender send failed: $err")
                    return@withContext Result.failure(IllegalStateException(err))
                }
                val msgId = runCatching {
                    val obj = json.parseToJsonElement(raw).jsonObject
                    obj["data"]?.jsonObject?.get("msgId")?.jsonPrimitive?.contentOrNull
                        ?: obj["data"]?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
                        ?: obj["id"]?.jsonPrimitive?.contentOrNull
                        ?: ""
                }.getOrDefault("")
                WhatsAppSecureVault.recordAudit(
                    context,
                    "WASENDER_SEND",
                    "ALLOW",
                    "Sent reply via WasenderAPI (${msgId.ifBlank { "ok" }})"
                )
                Result.success(msgId.ifBlank { "wasender_sent" })
            }
        } catch (t: Throwable) {
            WhatsAppSecureVault.recordAudit(context, "WASENDER_SEND", "ERROR", "Wasender send error: ${t.message}")
            Result.failure(t)
        }
    }

    /**
     * Polls Boss's public HTTPS Webhook URL / Relay for queued WasenderAPI webhook events.
     */
    suspend fun pollWebhookEvents(
        webhookUrl: String,
        webhookSecret: String
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        if (!WhatsAppCloudApiClient.isSafePublicHttpsUrl(webhookUrl)) {
            return@withContext Result.failure(
                IllegalArgumentException("Webhook URL must be a valid public https:// URL.")
            )
        }
        return@withContext try {
            val req = Request.Builder()
                .url(webhookUrl.trim())
                .apply {
                    if (webhookSecret.isNotBlank()) {
                        header("X-Webhook-Signature", webhookSecret.trim())
                        header("Authorization", "Bearer ${webhookSecret.trim()}")
                    }
                }
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Webhook HTTP ${resp.code}"))
                }
                val trimmed = raw.trim()
                if (trimmed.isEmpty() || trimmed == "[]" || trimmed == "{}") {
                    return@withContext Result.success(emptyList())
                }
                val elem = json.parseToJsonElement(trimmed)
                val items = when {
                    elem is JsonArray -> elem.map { it.toString() }
                    elem is JsonObject && elem["events"] is JsonArray ->
                        elem["events"]!!.jsonArray.map { it.toString() }
                    elem is JsonObject && elem["event"] != null -> listOf(trimmed)
                    else -> emptyList()
                }
                Result.success(items)
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun checkRateLimit(context: Context): String? {
        synchronized(sendTimestamps) {
            val now = System.currentTimeMillis()
            val last = sendTimestamps.lastOrNull() ?: 0L
            if (now - last < MIN_SEND_INTERVAL_MS) {
                return "WasenderAPI rate guard active — waiting briefly between messages."
            }
            while (sendTimestamps.isNotEmpty() && now - sendTimestamps.first() > 60_000L) {
                sendTimestamps.removeFirst()
            }
            if (sendTimestamps.size >= MAX_SENDS_PER_MINUTE) {
                WhatsAppSecureVault.recordAudit(
                    context,
                    "RATE_LIMIT",
                    "BLOCK",
                    "WasenderAPI outbound rate limit reached ($MAX_SENDS_PER_MINUTE/min)"
                )
                return "WasenderAPI outbound limit reached ($MAX_SENDS_PER_MINUTE/min)."
            }
            sendTimestamps.addLast(now)
        }
        return null
    }

    private fun extractError(rawBody: String): String? = runCatching {
        val obj = json.parseToJsonElement(rawBody).jsonObject
        obj["message"]?.jsonPrimitive?.contentOrNull
            ?: obj["error"]?.jsonPrimitive?.contentOrNull
            ?: obj["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
    }.getOrNull()?.takeIf { it.isNotBlank() }
}
