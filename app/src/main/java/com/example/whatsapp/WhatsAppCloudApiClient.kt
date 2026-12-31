package com.example.whatsapp

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.util.Base64
import com.example.live.VoicePreviewPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.TimeUnit

data class WhatsAppNumberVerification(
    val verified: Boolean,
    val displayPhoneNumber: String = "",
    val verifiedName: String = "",
    val platformType: String = "",
    val coexistenceStatus: CoexistenceStatus = CoexistenceStatus.UNKNOWN,
    val statusDetail: String = ""
)

object WhatsAppCloudApiClient {

    private const val GRAPH_BASE = "https://graph.facebook.com/v21.0"
    private const val MIN_SEND_INTERVAL_MS = 1200L
    private const val MAX_SENDS_PER_MINUTE = 18

    private val json = Json { ignoreUnknownKeys = true }
    private val sendTimestamps = ArrayDeque<Long>()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(18, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Validates an HTTPS Webhook Relay URL and rejects local/private SSRF targets.
     */
    fun isSafePublicHttpsUrl(rawUrl: String): Boolean {
        val clean = rawUrl.trim()
        if (!clean.startsWith("https://", ignoreCase = true)) return false
        return runCatching {
            val url = URL(clean)
            val host = url.host.lowercase()
            if (host.isBlank() ||
                host == "localhost" ||
                host.endsWith(".local") ||
                host == "127.0.0.1" ||
                host == "0.0.0.0" ||
                host == "169.254.169.254" ||
                host.startsWith("10.") ||
                host.startsWith("192.168.")
            ) {
                return@runCatching false
            }
            if (host.startsWith("172.")) {
                val second = host.removePrefix("172.").substringBefore('.').toIntOrNull()
                if (second != null && second in 16..31) return@runCatching false
            }
            val addr = runCatching { InetAddress.getByName(host) }.getOrNull()
            if (addr != null && (addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress)) {
                return@runCatching false
            }
            true
        }.getOrDefault(false)
    }

    fun buildMetaWhatsAppOAuthUrl(metaAppId: String, redirectUri: String): String {
        val cleanAppId = metaAppId.trim()
        return Uri.Builder()
            .scheme("https")
            .authority("www.facebook.com")
            .path("/v21.0/dialog/oauth")
            .appendQueryParameter("client_id", cleanAppId)
            .appendQueryParameter("redirect_uri", redirectUri)
            .appendQueryParameter("response_type", "token")
            .appendQueryParameter(
                "scope",
                "whatsapp_business_management,whatsapp_business_messaging,business_management"
            )
            .build()
            .toString()
    }

    /**
     * Verifies the Meta WhatsApp Cloud API Phone Number ID & Token and checks whether
     * Meta Business App + Cloud API Coexistence is indicated on the number.
     */
    suspend fun verifyPhoneNumberAndCoexistence(
        context: Context,
        phoneNumberId: String,
        accessToken: String
    ): Result<WhatsAppNumberVerification> = withContext(Dispatchers.IO) {
        val cleanId = phoneNumberId.trim()
        val cleanToken = accessToken.trim()
        if (cleanId.isEmpty() || cleanToken.isEmpty()) {
            return@withContext Result.failure(
                IllegalArgumentException("Phone Number ID and Meta Access Token are both required.")
            )
        }
        val url = "$GRAPH_BASE/$cleanId?fields=display_phone_number,verified_name,quality_rating,code_verification_status,platform_type,is_official_business_account"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $cleanToken")
            .get()
            .build()

        return@withContext try {
            httpClient.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errMsg = extractMetaError(bodyStr) ?: "Meta API HTTP ${resp.code}"
                    WhatsAppSecureVault.recordAudit(context, "AUTH", "ERROR", "Phone verify failed: $errMsg")
                    return@withContext Result.failure(IllegalStateException(errMsg))
                }
                val obj = json.parseToJsonElement(bodyStr).jsonObject
                val displayNum = obj["display_phone_number"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val verifiedName = obj["verified_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val platformType = obj["platform_type"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val quality = obj["quality_rating"]?.jsonPrimitive?.contentOrNull.orEmpty()

                val coexistence = when {
                    platformType.contains("SMB", ignoreCase = true) ||
                        platformType.contains("COEXIST", ignoreCase = true) -> CoexistenceStatus.SUPPORTED
                    else -> CoexistenceStatus.SEPARATE_NUMBER_REQUIRED
                }
                WhatsAppSecureVault.recordAudit(
                    context,
                    "AUTH",
                    "VERIFIED",
                    "Verified Meta Business number ${displayNum.ifBlank { cleanId }} (${coexistence.label})"
                )
                Result.success(
                    WhatsAppNumberVerification(
                        verified = true,
                        displayPhoneNumber = displayNum,
                        verifiedName = verifiedName,
                        platformType = platformType,
                        coexistenceStatus = coexistence,
                        statusDetail = buildString {
                            append("Verified: ${verifiedName.ifBlank { displayNum }}")
                            if (quality.isNotBlank()) append(" • Quality: $quality")
                            if (platformType.isNotBlank()) append(" • Platform: $platformType")
                        }
                    )
                )
            }
        } catch (t: Throwable) {
            WhatsAppSecureVault.recordAudit(context, "AUTH", "ERROR", "Network verify error: ${t.message}")
            Result.failure(t)
        }
    }

    /**
     * Checks rate limit, authorized owner policy, and 24-hour Customer Service Window before
     * sending a real WhatsApp Cloud API text message.
     */
    suspend fun sendTextMessage(
        context: Context,
        config: WhatsAppCloudConfig,
        accessToken: String,
        recipientPhone: String,
        text: String,
        enforceCustomerWindow: Boolean = true
    ): Result<String> = withContext(Dispatchers.IO) {
        val preflightError = checkOutboundPolicy(context, config, accessToken, recipientPhone, enforceCustomerWindow)
        if (preflightError != null) {
            return@withContext Result.failure(IllegalStateException(preflightError))
        }
        val toDigits = WhatsAppSecureVault.normalizePhoneDigits(recipientPhone)
        val payload = buildJsonObject {
            put("messaging_product", "whatsapp")
            put("recipient_type", "individual")
            put("to", toDigits)
            put("type", "text")
            putJsonObject("text") {
                put("preview_url", false)
                put("body", text.take(4096))
            }
        }.toString()

        executeSendRequest(context, config.phoneNumberId, accessToken, payload, "TEXT")
    }

    /**
     * Sends an approved Meta Message Template (allowed even outside the 24-hour Customer Service Window).
     */
    suspend fun sendTemplateMessage(
        context: Context,
        config: WhatsAppCloudConfig,
        accessToken: String,
        recipientPhone: String,
        templateName: String,
        languageCode: String = "en_US",
        bodyParams: List<String> = emptyList()
    ): Result<String> = withContext(Dispatchers.IO) {
        val preflightError = checkOutboundPolicy(
            context = context,
            config = config,
            accessToken = accessToken,
            recipientPhone = recipientPhone,
            enforceCustomerWindow = false // Approved templates are valid outside 24h window
        )
        if (preflightError != null) {
            return@withContext Result.failure(IllegalStateException(preflightError))
        }
        val cleanTemplate = templateName.trim().ifEmpty { "hello_world" }
        val toDigits = WhatsAppSecureVault.normalizePhoneDigits(recipientPhone)
        val payload = buildJsonObject {
            put("messaging_product", "whatsapp")
            put("to", toDigits)
            put("type", "template")
            putJsonObject("template") {
                put("name", cleanTemplate)
                putJsonObject("language") { put("code", languageCode.ifBlank { "en_US" }) }
                if (bodyParams.isNotEmpty()) {
                    putJsonArray("components") {
                        add(buildJsonObject {
                            put("type", "body")
                            putJsonArray("parameters") {
                                bodyParams.forEach { param ->
                                    add(buildJsonObject {
                                        put("type", "text")
                                        put("text", param.take(320))
                                    })
                                }
                            }
                        })
                    }
                }
            }
        }.toString()

        executeSendRequest(context, config.phoneNumberId, accessToken, payload, "TEMPLATE:$cleanTemplate")
    }

    /**
     * Uploads an AAC .m4a voice note to Meta Cloud API /media and sends it as a native WhatsApp voice reply.
     */
    suspend fun uploadAndSendVoiceAudio(
        context: Context,
        config: WhatsAppCloudConfig,
        accessToken: String,
        recipientPhone: String,
        audioFile: File
    ): Result<String> = withContext(Dispatchers.IO) {
        val preflightError = checkOutboundPolicy(context, config, accessToken, recipientPhone, enforceCustomerWindow = true)
        if (preflightError != null) {
            return@withContext Result.failure(IllegalStateException(preflightError))
        }
        if (!audioFile.exists() || audioFile.length() < 256L) {
            return@withContext Result.failure(IllegalStateException("Voice reply file missing or empty."))
        }

        val mime = if (audioFile.name.endsWith(".m4a", true) || audioFile.name.endsWith(".mp4", true)) {
            "audio/mp4"
        } else {
            "audio/mpeg"
        }
        val uploadBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("messaging_product", "whatsapp")
            .addFormDataPart("type", mime)
            .addFormDataPart("file", audioFile.name, audioFile.asRequestBody(mime.toMediaType()))
            .build()

        val uploadReq = Request.Builder()
            .url("$GRAPH_BASE/${config.phoneNumberId.trim()}/media")
            .header("Authorization", "Bearer ${accessToken.trim()}")
            .post(uploadBody)
            .build()

        val mediaId = runCatching {
            httpClient.newCall(uploadReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = extractMetaError(raw) ?: "Media upload failed (HTTP ${resp.code})"
                    return@withContext Result.failure(IllegalStateException(err))
                }
                json.parseToJsonElement(raw).jsonObject["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
            }
        }.getOrElse { return@withContext Result.failure(it) }

        if (mediaId.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Meta /media returned no media id."))
        }

        val toDigits = WhatsAppSecureVault.normalizePhoneDigits(recipientPhone)
        val payload = buildJsonObject {
            put("messaging_product", "whatsapp")
            put("recipient_type", "individual")
            put("to", toDigits)
            put("type", "audio")
            putJsonObject("audio") {
                put("id", mediaId)
            }
        }.toString()

        executeSendRequest(context, config.phoneNumberId, accessToken, payload, "VOICE_AUDIO")
    }

    /**
     * Downloads incoming WhatsApp voice media via Meta Graph API (requires Bearer token).
     */
    suspend fun downloadIncomingMedia(
        mediaId: String,
        accessToken: String
    ): Result<Pair<ByteArray, String>> = withContext(Dispatchers.IO) {
        val cleanId = mediaId.trim()
        val cleanToken = accessToken.trim()
        if (cleanId.isEmpty() || cleanToken.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Missing mediaId or Meta Access Token"))
        }
        runCatching {
            val metaReq = Request.Builder()
                .url("$GRAPH_BASE/$cleanId")
                .header("Authorization", "Bearer $cleanToken")
                .get()
                .build()
            val (downloadUrl, mimeType) = httpClient.newCall(metaReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error(extractMetaError(raw) ?: "Meta media lookup failed (${resp.code})")
                val obj = json.parseToJsonElement(raw).jsonObject
                val u = obj["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val m = obj["mime_type"]?.jsonPrimitive?.contentOrNull ?: "audio/ogg"
                u to m
            }
            if (!downloadUrl.startsWith("https://")) error("Invalid Meta media download URL")
            val bytesReq = Request.Builder()
                .url(downloadUrl)
                .header("Authorization", "Bearer $cleanToken")
                .get()
                .build()
            val bytes = httpClient.newCall(bytesReq).execute().use { resp ->
                if (!resp.isSuccessful) error("Media binary download failed (${resp.code})")
                resp.body?.bytes() ?: ByteArray(0)
            }
            if (bytes.isEmpty()) error("Empty media payload")
            bytes to mimeType
        }
    }

    /**
     * Polls Boss's HTTPS Webhook Relay (Cloudflare Worker / Cloud Run / Backend) if configured.
     * Supports JSON array of raw Meta webhook payloads or { "events": [ ... ] }.
     */
    suspend fun pollWebhookRelay(
        relayUrl: String,
        verifyToken: String
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        if (!isSafePublicHttpsUrl(relayUrl)) {
            return@withContext Result.failure(
                IllegalArgumentException("Webhook Relay URL must be a valid public https:// URL.")
            )
        }
        runCatching {
            val req = Request.Builder()
                .url(relayUrl.trim())
                .apply {
                    if (verifyToken.isNotBlank()) header("Authorization", "Bearer ${verifyToken.trim()}")
                }
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("Webhook relay HTTP ${resp.code}")
                val trimmed = raw.trim()
                if (trimmed.isEmpty() || trimmed == "[]" || trimmed == "{}") return@use emptyList()
                val elem = json.parseToJsonElement(trimmed)
                when {
                    elem is JsonArray -> elem.map { it.toString() }
                    elem is JsonObject && elem["events"] is JsonArray ->
                        elem["events"]!!.jsonArray.map { it.toString() }
                    elem is JsonObject && elem["object"] != null -> listOf(trimmed)
                    else -> emptyList()
                }
            }
        }
    }

    /**
     * Uses Gemini multimodal audio understanding to transcribe incoming WhatsApp voice messages
     * in Bengali, English, or Banglish.
     */
    suspend fun transcribeAudioWithGemini(
        apiKey: String,
        audioBytes: ByteArray,
        mimeType: String = "audio/ogg"
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = VoicePreviewPlayer.sanitizeApiKey(apiKey)
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Gemini API Key missing for voice transcription."))
        }
        if (audioBytes.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Audio payload is empty."))
        }
        val b64 = Base64.encodeToString(audioBytes, Base64.NO_WRAP)
        val cleanMime = mimeType.substringBefore(';').trim().ifBlank { "audio/ogg" }
        val payload = buildJsonObject {
            putJsonArray("contents") {
                add(buildJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        add(buildJsonObject {
                            put("text", "Transcribe this WhatsApp voice message accurately verbatim. It may be in Bengali (বাংলা), Banglish, or English, and may include slash commands like /aruhi, /scout, /finn, /mimi, /kora, /bablu. Return ONLY the clean spoken transcript.")
                        })
                        add(buildJsonObject {
                            putJsonObject("inlineData") {
                                put("mimeType", cleanMime)
                                put("data", b64)
                            }
                        })
                    }
                })
            }
            putJsonObject("generationConfig") {
                put("temperature", 0.1)
                put("maxOutputTokens", 300)
            }
        }.toString()

        for (model in listOf("gemini-2.5-flash", "gemini-2.5-flash-lite")) {
            val url = if (VoicePreviewPlayer.isAqApiKey(cleanKey)) {
                "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
            } else {
                "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$cleanKey"
            }
            val req = Request.Builder()
                .url(url)
                .header("x-goog-api-key", cleanKey)
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            val text = runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string().orEmpty()
                    json.parseToJsonElement(body).jsonObject["candidates"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("content")?.jsonObject
                        ?.get("parts")?.jsonArray?.firstOrNull()?.jsonObject
                        ?.get("text")?.jsonPrimitive?.contentOrNull?.trim()
                }
            }.getOrNull()
            if (!text.isNullOrBlank()) return@withContext Result.success(text)
        }
        Result.failure(IllegalStateException("Gemini audio transcription failed."))
    }

    /**
     * Encodes synthesized 24kHz mono PCM16 into an AAC .m4a file compatible with WhatsApp Cloud API.
     */
    fun encodePcm24kToM4a(pcm24k: ByteArray, outputFile: File): Boolean {
        if (pcm24k.size < 64) return false
        return runCatching {
            val sampleRate = 24_000
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
            }
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            if (outputFile.exists()) outputFile.delete()
            outputFile.parentFile?.mkdirs()
            val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1
            var muxerStarted = false

            try {
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
                val info = MediaCodec.BufferInfo()
                var offset = 0
                var fedSamples = 0L
                var inputDone = false
                var outputDone = false

                while (!outputDone) {
                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)
                            if (inBuf == null || offset >= pcm24k.size) {
                                val eosPts = (fedSamples * 1_000_000L) / sampleRate
                                codec.queueInputBuffer(inIdx, 0, 0, eosPts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                inBuf.clear()
                                val chunk = minOf(inBuf.remaining(), pcm24k.size - offset)
                                val aligned = chunk - (chunk and 1)
                                if (aligned <= 0) {
                                    val eosPts = (fedSamples * 1_000_000L) / sampleRate
                                    codec.queueInputBuffer(inIdx, 0, 0, eosPts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    inBuf.put(pcm24k, offset, aligned)
                                    val pts = (fedSamples * 1_000_000L) / sampleRate
                                    codec.queueInputBuffer(inIdx, 0, aligned, pts, 0)
                                    offset += aligned
                                    fedSamples += aligned / 2L
                                }
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                                info.size = 0
                            }
                            if (info.size > 0 && muxerStarted && outBuf != null) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                muxer.writeSampleData(trackIndex, outBuf, info)
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
                if (muxerStarted) runCatching { muxer.stop() }
                runCatching { muxer.release() }
            }
            outputFile.exists() && outputFile.length() > 128L
        }.getOrDefault(false)
    }

    private fun checkOutboundPolicy(
        context: Context,
        config: WhatsAppCloudConfig,
        accessToken: String,
        recipientPhone: String,
        enforceCustomerWindow: Boolean
    ): String? {
        if (config.phoneNumberId.isBlank() || accessToken.isBlank()) {
            return "WhatsApp Business Cloud API credentials missing (connect in Settings)."
        }
        if (!WhatsAppSecureVault.isAuthorizedOwner(recipientPhone, config.authorizedOwnerPhone)) {
            WhatsAppSecureVault.recordAudit(
                context,
                "POLICY",
                "BLOCK",
                "Blocked outbound message to non-owner number (Messaging Policy: owner-only)"
            )
            return "Blocked: Only your authorized personal WhatsApp number may receive ZYNEX AI messages."
        }
        if (enforceCustomerWindow && !config.isWithinCustomerServiceWindow) {
            WhatsAppSecureVault.recordAudit(
                context,
                "POLICY",
                "BLOCK",
                "24h Customer Service Window closed — send approved template or message ZYNEX Business Number first"
            )
            return "24-hour Meta Customer Service Window closed. Send a message from your WhatsApp first or use an approved Message Template."
        }
        synchronized(sendTimestamps) {
            val now = System.currentTimeMillis()
            val last = sendTimestamps.lastOrNull() ?: 0L
            if (now - last < MIN_SEND_INTERVAL_MS) {
                return "Rate limit guard active — waiting between consecutive messages."
            }
            while (sendTimestamps.isNotEmpty() && now - sendTimestamps.first() > 60_000L) {
                sendTimestamps.removeFirst()
            }
            if (sendTimestamps.size >= MAX_SENDS_PER_MINUTE) {
                WhatsAppSecureVault.recordAudit(context, "RATE_LIMIT", "BLOCK", "Outbound rate limit reached ($MAX_SENDS_PER_MINUTE/min)")
                return "Meta messaging rate limit guard reached ($MAX_SENDS_PER_MINUTE/min)."
            }
            sendTimestamps.addLast(now)
        }
        return null
    }

    private fun executeSendRequest(
        context: Context,
        phoneNumberId: String,
        accessToken: String,
        payloadJson: String,
        auditTag: String
    ): Result<String> {
        val req = Request.Builder()
            .url("$GRAPH_BASE/${phoneNumberId.trim()}/messages")
            .header("Authorization", "Bearer ${accessToken.trim()}")
            .post(payloadJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        return try {
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = extractMetaError(raw) ?: "WhatsApp Cloud API HTTP ${resp.code}"
                    WhatsAppSecureVault.recordAudit(context, "SEND", "ERROR", "$auditTag failed: $err")
                    return Result.failure(IllegalStateException(err))
                }
                val msgId = runCatching {
                    json.parseToJsonElement(raw).jsonObject["messages"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull.orEmpty()
                }.getOrDefault("")
                WhatsAppSecureVault.recordAudit(
                    context,
                    "SEND",
                    "ALLOW",
                    "Sent $auditTag via Meta Cloud API (${msgId.ifBlank { "ok" }})"
                )
                Result.success(msgId.ifBlank { "sent_ok" })
            }
        } catch (t: Throwable) {
            WhatsAppSecureVault.recordAudit(context, "SEND", "ERROR", "$auditTag exception: ${t.message}")
            Result.failure(t)
        }
    }

    private fun extractMetaError(body: String): String? = runCatching {
        val err = json.parseToJsonElement(body).jsonObject["error"]?.jsonObject ?: return null
        val msg = err["message"]?.jsonPrimitive?.contentOrNull
        val code = err["code"]?.jsonPrimitive?.contentOrNull
        listOfNotNull(msg, code?.let { "(code $it)" }).joinToString(" ").ifBlank { null }
    }.getOrNull()
}
