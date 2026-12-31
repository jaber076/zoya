package com.example.agents

import android.content.Context
import android.content.Intent
import android.util.Base64
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.live.VoicePreviewPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class ImageGenResult(
    val path: String?,
    val modelUsed: String,
    val isRealAiImage: Boolean,
    val fallbackReason: String? = null
)

data class VeoVideoResult(
    val accepted: Boolean,
    val modelUsed: String,
    val operationName: String? = null,
    val filePath: String? = null,
    val isRealVideoFile: Boolean = false,
    val statusNote: String
)

/**
 * Dispatches specialized real Google AI model calls for creative design (Nano Banana 2 Lite)
 * and end-to-end AI video generation (Veo 3.1 Fast with polling + real MP4 download),
 * reporting failures honestly without ever faking generated media.
 */
object ZoyaAgentModelEngine {

    private const val THUMB_FOLDER = "agent_thumbnails"
    const val VIDEO_FOLDER = "agent_videos"
    private val json = Json { ignoreUnknownKeys = true }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Generates a real visual asset using Mimi's assigned image model (Nano Banana 2 Lite).
     * Falls back honestly to the local high-contrast studio PNG renderer if the API key
     * does not have access to the image generation endpoint.
     */
    suspend fun generateImageWithNanoBanana(
        context: Context,
        apiKey: String,
        postId: String,
        imagePrompt: String,
        fallbackHeadline: String,
        fallbackBadge: String,
        fallbackSlot: String,
        paletteSeed: Int,
        allowLocalFallback: Boolean = false
    ): ImageGenResult = withContext(Dispatchers.IO) {
        val cleanedKey = VoicePreviewPlayer.sanitizeApiKey(apiKey)
        val candidates = ZoyaAgentRoster.MIMI.let { listOf(it.primaryModelId) + it.fallbackModelIds }
            .filter { it.contains("image", ignoreCase = true) }
            .distinct()
            .ifEmpty {
                listOf(
                    "gemini-2.5-flash-image",
                    "gemini-3.1-flash-image-preview",
                    "gemini-3.1-flash-image",
                    "gemini-2.0-flash-exp-image-generation"
                )
            }

        val cfCreds = resolveCloudflareCredentials(context)
        var lastErr: String? = null

        // 1. Free-tier Cloudflare Workers AI (FLUX.1 Schnell — 10,000 neurons/day free, no billing)
        if (cfCreds != null) {
            val cfResult = generateImageWithCloudflareFlux(
                context = context,
                accountId = cfCreds.first,
                apiToken = cfCreds.second,
                postId = postId,
                imagePrompt = imagePrompt,
                steps = 6
            )
            if (cfResult.path != null) {
                return@withContext cfResult
            }
            lastErr = cfResult.fallbackReason
        }

        // 2. Gemini Image Models (Nano Banana / Gemini 2.5 Flash Image — works on billing-enabled keys)
        if (cleanedKey.isNotEmpty()) {
            for (modelId in candidates) {
                val url = buildGeminiUrl("models/$modelId:generateContent", cleanedKey)
                val payload = buildJsonObject {
                    putJsonArray("contents") {
                        addJsonObject {
                            putJsonArray("parts") {
                                addJsonObject { put("text", imagePrompt) }
                            }
                        }
                    }
                    putJsonObject("generationConfig") {
                        putJsonArray("responseModalities") {
                            add("IMAGE")
                            add("TEXT")
                        }
                    }
                }.toString()

                val req = Request.Builder()
                    .url(url)
                    .header("x-goog-api-key", cleanedKey)
                    .header("Accept", "application/json")
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                val savedPath = runCatching {
                    client.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            lastErr = extractApiError(body) ?: "HTTP ${resp.code}"
                            return@use null
                        }
                        val root = json.parseToJsonElement(body).jsonObject
                        val parts = root["candidates"]?.jsonArray?.firstOrNull()
                            ?.jsonObject?.get("content")?.jsonObject?.get("parts")?.jsonArray.orEmpty()
                        val inline = parts.firstNotNullOfOrNull { p ->
                            runCatching { p.jsonObject["inlineData"]?.jsonObject }.getOrNull()
                                ?: runCatching { p.jsonObject["inline_data"]?.jsonObject }.getOrNull()
                        }
                        val b64 = inline?.get("data")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                            ?: run {
                                lastErr = "No image bytes returned"
                                return@use null
                            }
                        val mime = inline["mimeType"]?.jsonPrimitive?.contentOrNull
                            ?: inline["mime_type"]?.jsonPrimitive?.contentOrNull
                            ?: "image/png"
                        val ext = if (mime.contains("jpeg") || mime.contains("jpg")) "jpg" else "png"
                        val bytes = Base64.decode(b64, Base64.DEFAULT)
                        saveBytes(context, THUMB_FOLDER, "$postId.$ext", bytes, maxFiles = 30)
                    }
                }.onFailure { lastErr = it.localizedMessage ?: "Network error" }.getOrNull()

                if (savedPath != null) {
                    val friendlyModel = when {
                        modelId.contains("3.1-flash-image") -> "Nano Banana 2 ($modelId)"
                        modelId.contains("2.5-flash-image") -> "Nano Banana ($modelId)"
                        else -> modelId
                    }
                    return@withContext ImageGenResult(
                        path = savedPath,
                        modelUsed = friendlyModel,
                        isRealAiImage = true,
                        fallbackReason = null
                    )
                }
            }
        } else if (lastErr == null) {
            lastErr = "API key missing (configure Cloudflare or Billing Gemini key in Settings)"
        }

        val friendlyErr = when {
            lastErr == null -> "Image model unavailable on this API key"
            lastErr!!.contains("limit: 0", ignoreCase = true) ||
                lastErr!!.contains("quota", ignoreCase = true) ||
                lastErr!!.contains("429", ignoreCase = true) ||
                lastErr!!.contains("billing", ignoreCase = true) ->
                "Free-tier Gemini quota is 0 — add Cloudflare Free Credentials in Studio Settings for unlimited free FLUX images."
            else -> lastErr!!.take(145)
        }

        if (!allowLocalFallback) {
            return@withContext ImageGenResult(
                path = null,
                modelUsed = "Failed (No AI Image)",
                isRealAiImage = false,
                fallbackReason = friendlyErr.take(150)
            )
        }

        val localPng = AgentThumbnailGenerator.generateThumbnailPng(
            context = context,
            postId = postId,
            headline = fallbackHeadline,
            badgeText = fallbackBadge,
            slotLabel = fallbackSlot,
            paletteSeed = paletteSeed
        )
        ImageGenResult(
            path = localPng,
            modelUsed = "Local Draft Template",
            isRealAiImage = false,
            fallbackReason = lastErr?.take(95) ?: "Image model unavailable on this key"
        )
    }

    fun resolveCloudflareCredentials(context: Context): Pair<String, String>? {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val savedId = prefs.getString("cf_account_id", "").orEmpty().trim()
        val savedToken = prefs.getString("cf_api_token", "").orEmpty().trim()
        val builtId = BuildConfig.CLOUDFLARE_ACCOUNT_ID.trim()
        val builtToken = BuildConfig.CLOUDFLARE_API_TOKEN.trim()

        val id = savedId.takeIf { isValidCfValue(it) } ?: builtId.takeIf { isValidCfValue(it) }
        val token = savedToken.takeIf { isValidCfValue(it) } ?: builtToken.takeIf { isValidCfValue(it) }
        return if (!id.isNullOrBlank() && !token.isNullOrBlank()) id to token else null
    }

    private fun isValidCfValue(v: String): Boolean {
        if (v.length < 12) return false
        val upper = v.uppercase()
        return !upper.contains("MY_CLOUDFLARE") && !upper.contains("PLACEHOLDER")
    }

    suspend fun generateImageWithCloudflareFlux(
        context: Context,
        accountId: String,
        apiToken: String,
        postId: String,
        imagePrompt: String,
        steps: Int = 6
    ): ImageGenResult = withContext(Dispatchers.IO) {
        val models = listOf(
            "@cf/black-forest-labs/flux-1-schnell" to "Cloudflare FLUX.1 Schnell (Free)",
            "@cf/stabilityai/stable-diffusion-xl-base-1.0" to "Cloudflare SDXL Base (Free)"
        )
        var lastCfErr: String? = null

        for ((modelSlug, label) in models) {
            val endpoint = "https://api.cloudflare.com/client/v4/accounts/$accountId/ai/run/$modelSlug"
            val payload = buildJsonObject {
                put("prompt", imagePrompt.take(1200))
                if (modelSlug.contains("flux-1")) {
                    put("steps", steps.coerceIn(1, 8))
                }
            }.toString()

            val req = Request.Builder()
                .url(endpoint)
                .header("Authorization", "Bearer $apiToken")
                .header("Content-Type", "application/json")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            val savedPath = runCatching {
                client.newCall(req).execute().use { resp ->
                    val contentType = resp.header("Content-Type").orEmpty()
                    if (!resp.isSuccessful) {
                        val errBody = resp.body?.string().orEmpty()
                        lastCfErr = parseCloudflareError(errBody) ?: "Cloudflare HTTP ${resp.code}"
                        return@use null
                    }
                    if (contentType.contains("image/", ignoreCase = true)) {
                        val bytes = resp.body?.bytes() ?: return@use null
                        if (bytes.size < 256) return@use null
                        val ext = if (contentType.contains("png")) "png" else "jpg"
                        saveBytes(context, THUMB_FOLDER, "$postId.$ext", bytes, maxFiles = 30)
                    } else {
                        val body = resp.body?.string().orEmpty()
                        val root = json.parseToJsonElement(body).jsonObject
                        val ok = root["success"]?.jsonPrimitive?.booleanOrNull ?: true
                        if (!ok) {
                            lastCfErr = parseCloudflareError(body) ?: "Cloudflare generation failed"
                            return@use null
                        }
                        val b64 = root["result"]?.jsonObject?.get("image")?.jsonPrimitive?.contentOrNull
                            ?.takeIf { it.isNotBlank() }
                            ?: run {
                                lastCfErr = "Cloudflare returned empty image"
                                return@use null
                            }
                        val bytes = Base64.decode(b64, Base64.DEFAULT)
                        saveBytes(context, THUMB_FOLDER, "$postId.jpg", bytes, maxFiles = 30)
                    }
                }
            }.onFailure { lastCfErr = "Cloudflare error: ${it.localizedMessage?.take(90) ?: "network"}" }.getOrNull()

            if (savedPath != null) {
                return@withContext ImageGenResult(
                    path = savedPath,
                    modelUsed = label,
                    isRealAiImage = true,
                    fallbackReason = null
                )
            }
        }

        ImageGenResult(
            path = null,
            modelUsed = "Failed (Cloudflare AI)",
            isRealAiImage = false,
            fallbackReason = lastCfErr ?: "Cloudflare image generation failed"
        )
    }

    private fun parseCloudflareError(body: String): String? = runCatching {
        val obj = json.parseToJsonElement(body).jsonObject
        val firstErr = obj["errors"]?.jsonArray?.firstOrNull()?.jsonObject
        firstErr?.get("message")?.jsonPrimitive?.contentOrNull
            ?: obj["error"]?.jsonPrimitive?.contentOrNull
    }.getOrNull()

    fun resolveAgnesApiKey(context: Context): String? {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val savedKey = prefs.getString("agnes_api_key", "").orEmpty().trim()
        val builtKey = BuildConfig.AGNES_API_KEY.trim()
        return savedKey.takeIf { isValidThirdPartyKey(it, "MY_AGNES") }
            ?: builtKey.takeIf { isValidThirdPartyKey(it, "MY_AGNES") }
    }

    private fun isValidThirdPartyKey(value: String, placeholderMarker: String): Boolean {
        if (value.length < 12) return false
        val upper = value.uppercase()
        return !upper.contains(placeholderMarker.uppercase()) && !upper.contains("PLACEHOLDER")
    }

    /**
     * Generates a real MP4 video using Agnes AI (`agnes-video-2.5-flash`):
     * 1. POST https://apihub.agnes-ai.com/v1/videos
     * 2. Poll GET https://apihub.agnes-ai.com/agnesapi?video_id=...&model_name=agnes-video-2.5-flash
     * 3. Download the completed MP4 into internal app storage.
     */
    suspend fun generateVideoWithAgnesAi(
        context: Context,
        agnesKey: String,
        videoPrompt: String,
        assetId: String = "agnes_${System.currentTimeMillis()}",
        targetSeconds: Int = 10,
        spokenScript: String = "",
        geminiKey: String = "",
        voiceName: String = "Fenrir",
        maxPollAttempts: Int = 28,
        pollDelayMs: Long = 4500L,
        onProgress: (String) -> Unit = {}
    ): VeoVideoResult = withContext(Dispatchers.IO) {
        val modelName = "agnes-video-2.5-flash"
        onProgress("Submitting ${targetSeconds}s Reel to Agnes Video 2.5 Flash...")

        var videoId: String? = null
        var immediateUrl: String? = null
        var submitErr: String? = null
        val requestedDurations = if (targetSeconds != 5) listOf(targetSeconds, 5) else listOf(5)

        for (secTry in requestedDurations) {
            videoId = null
            immediateUrl = null
            submitErr = null
            val createPayload = buildJsonObject {
                put("model", modelName)
                put("prompt", videoPrompt.take(1000))
                put("seconds", secTry)
            }.toString()

            val createReq = Request.Builder()
                .url("https://apihub.agnes-ai.com/v1/videos")
                .header("Authorization", "Bearer $agnesKey")
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .post(createPayload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            runCatching {
                client.newCall(createReq).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        submitErr = parseGenericError(body) ?: "Agnes HTTP ${resp.code}"
                    } else {
                        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                        val dataObj = root?.get("data")?.let { runCatching { it.jsonObject }.getOrNull() }
                        videoId = root?.get("video_id")?.jsonPrimitive?.contentOrNull
                            ?: dataObj?.get("video_id")?.jsonPrimitive?.contentOrNull
                            ?: root?.get("task_id")?.jsonPrimitive?.contentOrNull
                            ?: dataObj?.get("task_id")?.jsonPrimitive?.contentOrNull
                            ?: root?.get("id")?.jsonPrimitive?.contentOrNull
                            ?: dataObj?.get("id")?.jsonPrimitive?.contentOrNull
                        immediateUrl = extractAgnesVideoUrl(root)
                        if (videoId.isNullOrBlank() && immediateUrl.isNullOrBlank()) {
                            submitErr = parseGenericError(body) ?: "Agnes did not return a video_id."
                        }
                    }
                }
            }.onFailure { ex ->
                submitErr = "Agnes submit failed: ${ex.localizedMessage?.take(85) ?: "network"}"
            }

            if (submitErr == null) break
            val shouldRetry5s = secTry != 5 && (
                submitErr.orEmpty().contains("second", ignoreCase = true) ||
                    submitErr.orEmpty().contains("duration", ignoreCase = true) ||
                    submitErr.orEmpty().contains("400")
                )
            if (!shouldRetry5s) break
        }

        if (!submitErr.isNullOrBlank()) {
            return@withContext VeoVideoResult(
                accepted = false,
                modelUsed = "Agnes Video 2.5 Flash",
                isRealVideoFile = false,
                statusNote = submitErr!!.take(140)
            )
        }

        var completedUrl = immediateUrl
        var renderErr: String? = null
        val encodedId = URLEncoder.encode(videoId.orEmpty(), "UTF-8")
        val encodedModel = URLEncoder.encode(modelName, "UTF-8")

        if (completedUrl.isNullOrBlank() && !videoId.isNullOrBlank()) {
            for (attempt in 1..maxPollAttempts) {
                onProgress("Rendering Agnes 2.5 Flash MP4 ($attempt/$maxPollAttempts)...")
                delay(pollDelayMs)

                val pollReq = Request.Builder()
                    .url("https://apihub.agnes-ai.com/agnesapi?video_id=$encodedId&model_name=$encodedModel")
                    .header("Authorization", "Bearer $agnesKey")
                    .header("Accept", "application/json")
                    .get()
                    .build()

                val stopPolling = runCatching {
                    client.newCall(pollReq).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            // Keep polling on transient 5xx, stop on 401/403/400
                            val err = parseGenericError(body) ?: "Agnes poll HTTP ${resp.code}"
                            if (resp.code in 400..499 && resp.code != 404 && resp.code != 429) {
                                renderErr = err
                                return@use true
                            }
                            return@use false
                        }
                        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                            ?: return@use false
                        val dataObj = root["data"]?.let { runCatching { it.jsonObject }.getOrNull() }
                        val status = (root["status"]?.jsonPrimitive?.contentOrNull
                            ?: dataObj?.get("status")?.jsonPrimitive?.contentOrNull
                            ?: "").lowercase()

                        val foundUrl = extractAgnesVideoUrl(root)
                        if (!foundUrl.isNullOrBlank()) {
                            completedUrl = foundUrl
                            return@use true
                        }
                        if (status == "failed" || status == "error" || status == "cancelled") {
                            renderErr = parseGenericError(body) ?: "Agnes video generation $status"
                            return@use true
                        }
                        false
                    }
                }.getOrElse { ex ->
                    renderErr = "Agnes poll error: ${ex.localizedMessage?.take(70) ?: "network"}"
                    false
                }

                if (stopPolling) break
            }
        }

        if (!renderErr.isNullOrBlank()) {
            return@withContext VeoVideoResult(
                accepted = true,
                modelUsed = "Agnes Video 2.5 Flash",
                operationName = videoId,
                isRealVideoFile = false,
                statusNote = "Agnes render error: ${renderErr!!.take(120)}"
            )
        }

        val finalVideoUrl = completedUrl
        if (finalVideoUrl.isNullOrBlank()) {
            return@withContext VeoVideoResult(
                accepted = true,
                modelUsed = "Agnes Video 2.5 Flash",
                operationName = videoId,
                isRealVideoFile = false,
                statusNote = "Agnes task queued (ID: ${videoId?.takeLast(12)}), timed out waiting for MP4 URL."
            )
        }

        onProgress("Downloading Agnes 2.5 Flash MP4...")
        val savedPath = downloadExternalVideoUri(context, finalVideoUrl, agnesKey, assetId)
        if (savedPath != null) {
            var finalPath = savedPath
            var hasVoiceAudio = false
            val lineToSpeak = spokenScript.trim()
            if (lineToSpeak.isNotBlank()) {
                onProgress("Synthesizing Reel voiceover audio...")
                val voicePcm = VoicePreviewPlayer.synthesizeScriptVoiceoverPcm24k(
                    context = context,
                    apiKey = geminiKey,
                    scriptText = lineToSpeak,
                    voiceName = voiceName
                )
                if (voicePcm != null) {
                    val rawFile = File(savedPath)
                    val voicedFile = File(rawFile.parentFile, "${assetId}_voiced.mp4")
                    onProgress("Muxing voiceover into Agnes MP4...")
                    val muxed = KoraVideoComposer.muxVoiceoverOntoMp4(
                        rawVideoFile = rawFile,
                        voiceoverPcm24k = voicePcm,
                        outputFile = voicedFile,
                        minDurationSeconds = targetSeconds.toFloat()
                    )
                    if (muxed && voicedFile.exists() && voicedFile.length() > 2048) {
                        runCatching { rawFile.delete() }
                        if (voicedFile.renameTo(rawFile)) {
                            finalPath = rawFile.absolutePath
                        } else {
                            finalPath = voicedFile.absolutePath
                        }
                        hasVoiceAudio = true
                    } else {
                        runCatching { if (voicedFile.exists()) voicedFile.delete() }
                    }
                }
            }
            val sizeKb = File(finalPath).length() / 1024
            VeoVideoResult(
                accepted = true,
                modelUsed = "Agnes Video 2.5 Flash",
                operationName = videoId,
                filePath = finalPath,
                isRealVideoFile = true,
                statusNote = if (hasVoiceAudio) {
                    "Agnes ${targetSeconds}s MP4 with Voice Audio saved ($sizeKb KB)."
                } else {
                    "Agnes MP4 rendered & saved ($sizeKb KB — visual only, no voice track)."
                }
            )
        } else {
            VeoVideoResult(
                accepted = true,
                modelUsed = "Agnes Video 2.5 Flash",
                operationName = videoId,
                isRealVideoFile = false,
                statusNote = "Agnes returned video URL, but MP4 download failed."
            )
        }
    }

    private fun extractAgnesVideoUrl(root: kotlinx.serialization.json.JsonObject?): String? {
        if (root == null) return null
        val dataObj = root["data"]?.let { runCatching { it.jsonObject }.getOrNull() }
        val resultObj = root["result"]?.let { runCatching { it.jsonObject }.getOrNull() }
        val outputObj = root["output"]?.let { runCatching { it.jsonObject }.getOrNull() }
        val candidates = listOfNotNull(
            root["url"]?.jsonPrimitive?.contentOrNull,
            root["video_url"]?.jsonPrimitive?.contentOrNull,
            root["output_url"]?.jsonPrimitive?.contentOrNull,
            dataObj?.get("url")?.jsonPrimitive?.contentOrNull,
            dataObj?.get("video_url")?.jsonPrimitive?.contentOrNull,
            resultObj?.get("url")?.jsonPrimitive?.contentOrNull,
            resultObj?.get("video_url")?.jsonPrimitive?.contentOrNull,
            outputObj?.get("url")?.jsonPrimitive?.contentOrNull
        )
        return candidates.firstOrNull { it.startsWith("http", ignoreCase = true) }
    }

    private fun parseGenericError(body: String): String? = runCatching {
        val obj = json.parseToJsonElement(body).jsonObject
        val errEl = obj["error"]
        val errMsg = when {
            errEl == null -> null
            runCatching { errEl.jsonObject }.isSuccess ->
                errEl.jsonObject["message"]?.jsonPrimitive?.contentOrNull
                    ?: errEl.jsonObject["error"]?.jsonPrimitive?.contentOrNull
            else -> runCatching { errEl.jsonPrimitive.contentOrNull }.getOrNull()
        }
        errMsg
            ?: obj["message"]?.jsonPrimitive?.contentOrNull
            ?: obj["detail"]?.jsonPrimitive?.contentOrNull
    }.getOrNull()

    private fun downloadExternalVideoUri(
        context: Context,
        rawUri: String,
        bearerToken: String,
        assetId: String
    ): String? {
        // First try clean GET (standard for pre-signed S3 / CDN MP4 URLs)
        val firstTry = runCatching {
            val req = Request.Builder().url(rawUri).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bytes = resp.body?.bytes() ?: return@use null
                if (bytes.size < 2048) return@use null
                saveBytes(context, VIDEO_FOLDER, "$assetId.mp4", bytes, maxFiles = 20)
            }
        }.getOrNull()
        if (firstTry != null) return firstTry

        // Fallback with Bearer token if Agnes endpoint gates download behind auth
        return runCatching {
            val req = Request.Builder()
                .url(rawUri)
                .header("Authorization", "Bearer $bearerToken")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bytes = resp.body?.bytes() ?: return@use null
                if (bytes.size < 2048) return@use null
                saveBytes(context, VIDEO_FOLDER, "$assetId.mp4", bytes, maxFiles = 20)
            }
        }.getOrNull()
    }

    /**
     * End-to-end real portrait 9:16 AI video generation:
     * 1. Priority 1: Agnes AI (`agnes-video-2.5-flash`) when an Agnes API key is configured.
     * 2. Priority 2: Veo 3.1 Fast (`:predictLongRunning`) when a billing-enabled Gemini key is active.
     * 3. Priority 3: 3 vivid AI scenes via Cloudflare Workers AI (FLUX.1 Schnell free) compiled into
     *    a genuine playable H.264 9:16 MP4 Reel using MediaCodec + MediaMuxer.
     * Reports failures honestly — never pretends a script is a generated video!
     */
    suspend fun requestVeoFastVideoGeneration(
        context: Context,
        apiKey: String,
        videoPrompt: String,
        assetId: String = "vid_${System.currentTimeMillis()}",
        maxPollAttempts: Int = 22,
        pollDelayMs: Long = 4500L,
        sceneSpecs: List<Pair<String, String>> = emptyList(),
        spokenScript: String = "",
        targetSeconds: Int = 10,
        voiceName: String = "Fenrir",
        titleBadge: String = "SHERU REELS",
        presetSceneImages: List<Pair<String, String>> = emptyList(),
        resolutionWidth: Int = 544,
        resolutionHeight: Int = 960,
        themeStyle: String = "DEFAULT",
        brandWatermark: String = "",
        outroCtaText: String = "",
        addGamingSfxBed: Boolean = false,
        onProgress: (String) -> Unit = {}
    ): VeoVideoResult = withContext(Dispatchers.IO) {
        val cleanedKey = VoicePreviewPlayer.sanitizeApiKey(apiKey)
        val cfCreds = resolveCloudflareCredentials(context)
        val agnesKey = resolveAgnesApiKey(context)

        if (cleanedKey.isEmpty() && cfCreds == null && agnesKey == null) {
            return@withContext VeoVideoResult(
                accepted = false,
                modelUsed = "Not Generated (No API Key)",
                statusNote = "Add Agnes AI Key, Cloudflare credentials, or Veo Gemini key in Studio Settings."
            )
        }

        var lastErr = "Video generation endpoint rejected the request."

        // Priority 1: Agnes AI (`agnes-video-2.5-flash`)
        if (!agnesKey.isNullOrBlank()) {
            val agnesRes = generateVideoWithAgnesAi(
                context = context,
                agnesKey = agnesKey,
                videoPrompt = videoPrompt,
                assetId = assetId,
                targetSeconds = targetSeconds,
                spokenScript = spokenScript,
                geminiKey = cleanedKey,
                voiceName = voiceName,
                onProgress = onProgress
            )
            if (agnesRes.isRealVideoFile) {
                return@withContext agnesRes
            }
            lastErr = agnesRes.statusNote
        }

        val candidates = listOf(
            "veo-3.1-fast-generate-001" to "Veo 3.1 Fast",
            "veo-2.0-generate-001" to "Veo 2.0"
        )

        val payload = buildJsonObject {
            putJsonArray("instances") {
                addJsonObject {
                    put("prompt", videoPrompt)
                }
            }
            putJsonObject("parameters") {
                put("aspectRatio", "9:16")
            }
        }.toString()

        var submittedOpName: String? = null
        var submittedLabel: String = "Veo 3.1 Fast"

        if (cleanedKey.isNotEmpty()) {
            for ((modelId, modelLabel) in candidates) {
                onProgress("Checking $modelLabel...")
                val req = Request.Builder()
                    .url(buildGeminiUrl("models/$modelId:predictLongRunning", cleanedKey))
                    .header("x-goog-api-key", cleanedKey)
                    .header("Accept", "application/json")
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                val submitPair = runCatching {
                    client.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            val errMsg = extractApiError(body) ?: "HTTP ${resp.code}"
                            Pair(null, "$modelLabel: ${errMsg.take(100)}")
                        } else {
                            val opName = runCatching {
                                json.parseToJsonElement(body).jsonObject["name"]?.jsonPrimitive?.contentOrNull
                            }.getOrNull()
                            if (!opName.isNullOrBlank()) {
                                Pair(opName, null)
                            } else {
                                Pair(null, "$modelLabel did not return an operation ID.")
                            }
                        }
                    }
                }.getOrElse { ex ->
                    Pair(null, "$modelLabel error: ${ex.localizedMessage?.take(80) ?: "network"}")
                }

                if (submitPair.first != null) {
                    submittedOpName = submitPair.first
                    submittedLabel = modelLabel
                    break
                } else {
                    lastErr = submitPair.second ?: lastErr
                    val canTryNext = lastErr.contains("404") ||
                        lastErr.contains("not found", ignoreCase = true) ||
                        lastErr.contains("not supported", ignoreCase = true)
                    if (!canTryNext) break
                }
            }
        }

        if (submittedOpName == null && (cfCreds != null || presetSceneImages.isNotEmpty())) {
            val renderedScenes = mutableListOf<KoraVideoScene>()
            var sceneFailReason: String? = null

            // Real attached Velox Touch screenshots / gameplay frames first (never fabricated UI)
            presetSceneImages.forEach { (imgPath, caption) ->
                if (File(imgPath).exists()) {
                    renderedScenes.add(KoraVideoScene(imgPath, caption))
                }
            }

            if (cfCreds != null) {
                val plannedScenes = if (sceneSpecs.isNotEmpty()) {
                    sceneSpecs.take(4)
                } else {
                    listOf(
                        "Vertical 9:16 3D Pixar-style cartoon lion wearing royal coat & sunglasses (Sheru Bhai swagger style) + cute comical companion creature, dramatic scene: $videoPrompt" to "Sheru Bhai • Hook",
                        "Vertical 9:16 close-up expressive 3D cartoon lion & funny Koraadi reaction face, rich colorful cinema lighting: $videoPrompt" to "Story Twist",
                        "Vertical 9:16 hilarious finale 3D cartoon pose, golden rim lighting, viral TikTok Reels comedy frame: $videoPrompt" to "Viral Finale"
                    )
                }
                val aiQuota = if (renderedScenes.isEmpty()) plannedScenes.size else (plannedScenes.size - renderedScenes.size).coerceAtLeast(1)
                plannedScenes.take(aiQuota).forEachIndexed { idx, (scenePrompt, caption) ->
                    onProgress("Rendering Scene ${idx + 1}/$aiQuota (FLUX.1 Free)...")
                    val sceneImg = generateImageWithCloudflareFlux(
                        context = context,
                        accountId = cfCreds.first,
                        apiToken = cfCreds.second,
                        postId = "${assetId}_s${idx + 1}",
                        imagePrompt = scenePrompt,
                        steps = 4
                    )
                    if (sceneImg.path != null) {
                        renderedScenes.add(KoraVideoScene(sceneImg.path, caption))
                    } else {
                        sceneFailReason = sceneImg.fallbackReason
                    }
                }
            }

            if (renderedScenes.isNotEmpty()) {
                val scriptForVoice = spokenScript.trim().ifBlank {
                    renderedScenes.joinToString(". ") { it.caption }.ifBlank { videoPrompt.take(140) }
                }
                onProgress("Synthesizing Voiceover Audio...")
                val voicePcm = VoicePreviewPlayer.synthesizeScriptVoiceoverPcm24k(
                    context = context,
                    apiKey = cleanedKey,
                    scriptText = scriptForVoice,
                    voiceName = voiceName
                )

                onProgress("Compiling ${resolutionWidth}x${resolutionHeight} 9:16 MP4...")
                val videoDir = File(context.applicationContext.filesDir, VIDEO_FOLDER).apply {
                    if (!exists()) mkdirs()
                    listFiles()?.sortedByDescending { it.lastModified() }?.drop(36)?.forEach { it.delete() }
                }
                val outMp4 = File(videoDir, "$assetId.mp4")
                val composeRes = KoraVideoComposer.composePortraitMp4(
                    context = context,
                    scenes = renderedScenes,
                    titleBadge = titleBadge,
                    outputFile = outMp4,
                    voiceoverPcm24k = voicePcm,
                    targetSeconds = targetSeconds.toFloat(),
                    width = resolutionWidth,
                    height = resolutionHeight,
                    themeStyle = themeStyle,
                    brandWatermark = brandWatermark,
                    outroCtaText = outroCtaText,
                    addGamingSfxBed = addGamingSfxBed,
                    onProgress = onProgress
                )
                if (composeRes.success && outMp4.exists() && outMp4.length() > 2048) {
                    val durLabel = "${composeRes.durationSeconds.toInt()}s"
                    val resLabel = "${composeRes.width}x${composeRes.height}"
                    val audioLabel = if (composeRes.hasAudioTrack) "with Voiceover & SFX" else "visual-only (voice synth unavailable)"
                    return@withContext VeoVideoResult(
                        accepted = true,
                        modelUsed = if (cfCreds != null) "FLUX.1 + Kora ${resLabel} MP4" else "Real Media + Kora ${resLabel} MP4",
                        filePath = outMp4.absolutePath,
                        isRealVideoFile = true,
                        statusNote = "${durLabel} ${resLabel} 9:16 MP4 rendered from ${renderedScenes.size} scenes $audioLabel (${outMp4.length() / 1024} KB)."
                    )
                }
                lastErr = "Android MP4 encoder failed on scenes."
            } else {
                lastErr = sceneFailReason ?: "Cloudflare AI scenes failed"
            }
        }

        val opName = submittedOpName ?: run {
            val friendlyNote = if (agnesKey == null && cfCreds == null) {
                "Agnes AI key (`agnes-video-2.5-flash`) is not saved yet — add it in Studio Settings → Agnes AI Video Key (or AI Studio Secrets)."
            } else {
                "$lastErr — real MP4 not created (verify Agnes AI Key or Cloudflare credentials in Studio Settings)."
            }
            return@withContext VeoVideoResult(
                accepted = false,
                modelUsed = if (agnesKey == null && cfCreds == null) "Agnes Video 2.5 Flash (Key Needed)" else "Failed (No Video Created)",
                statusNote = friendlyNote
            )
        }

        // Poll the long-running operation until completion
        var videoUri: String? = null
        var videoBase64: String? = null
        var opError: String? = null

        for (attempt in 1..maxPollAttempts) {
            onProgress("Rendering $submittedLabel MP4 ($attempt/$maxPollAttempts)...")
            delay(pollDelayMs)

            val pollPath = opName.trimStart('/')
            val pollReq = Request.Builder()
                .url(buildGeminiUrl(pollPath, cleanedKey))
                .header("x-goog-api-key", cleanedKey)
                .header("Accept", "application/json")
                .get()
                .build()

            val shouldStop = runCatching {
                client.newCall(pollReq).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        opError = extractApiError(body) ?: "Poll HTTP ${resp.code}"
                        return@use true
                    }
                    val root = json.parseToJsonElement(body).jsonObject
                    val done = root["done"]?.jsonPrimitive?.booleanOrNull == true
                    if (!done) return@use false

                    val errObj = root["error"]?.jsonObject
                    if (errObj != null) {
                        opError = errObj["message"]?.jsonPrimitive?.contentOrNull ?: "Render failed"
                        return@use true
                    }

                    // Extract URI or inline base64 from either Gemini Veo schema
                    val respObj = root["response"]?.jsonObject
                    val sampleVideo = respObj?.get("generateVideoResponse")?.jsonObject
                        ?.get("generatedSamples")?.jsonArray?.firstOrNull()
                        ?.jsonObject?.get("video")?.jsonObject
                    val genVideos = respObj?.get("generatedVideos")?.jsonArray?.firstOrNull()
                        ?.jsonObject?.get("video")?.jsonObject
                    val pred0 = respObj?.get("predictions")?.jsonArray?.firstOrNull()?.jsonObject

                    videoUri = sampleVideo?.get("uri")?.jsonPrimitive?.contentOrNull
                        ?: genVideos?.get("uri")?.jsonPrimitive?.contentOrNull
                        ?: pred0?.get("uri")?.jsonPrimitive?.contentOrNull
                    videoBase64 = sampleVideo?.get("bytesBase64Encoded")?.jsonPrimitive?.contentOrNull
                        ?: genVideos?.get("bytesBase64Encoded")?.jsonPrimitive?.contentOrNull
                        ?: pred0?.get("bytesBase64Encoded")?.jsonPrimitive?.contentOrNull
                    true
                }
            }.getOrElse { ex ->
                opError = "Poll failed: ${ex.localizedMessage?.take(70) ?: "network"}"
                false
            }

            if (shouldStop) break
        }

        if (!opError.isNullOrBlank()) {
            return@withContext VeoVideoResult(
                accepted = true,
                modelUsed = submittedLabel,
                operationName = opName,
                isRealVideoFile = false,
                statusNote = "$submittedLabel render error: ${opError!!.take(110)}"
            )
        }

        // Save decoded base64 MP4 if returned inline
        val savedPath: String? = when {
            !videoBase64.isNullOrBlank() -> {
                runCatching {
                    val bytes = Base64.decode(videoBase64, Base64.DEFAULT)
                    if (bytes.size > 1024) saveBytes(context, VIDEO_FOLDER, "$assetId.mp4", bytes, maxFiles = 20) else null
                }.getOrNull()
            }
            !videoUri.isNullOrBlank() -> {
                onProgress("Downloading MP4 video...")
                downloadVideoUri(context, videoUri!!, cleanedKey, assetId)
            }
            else -> null
        }

        if (savedPath != null) {
            var finalPath = savedPath
            var hasVoiceAudio = false
            val lineToSpeak = spokenScript.trim()
            if (lineToSpeak.isNotBlank()) {
                val voicePcm = VoicePreviewPlayer.synthesizeScriptVoiceoverPcm24k(
                    context = context,
                    apiKey = cleanedKey,
                    scriptText = lineToSpeak,
                    voiceName = voiceName
                )
                if (voicePcm != null) {
                    val rawFile = File(savedPath)
                    val voicedFile = File(rawFile.parentFile, "${assetId}_voiced.mp4")
                    if (KoraVideoComposer.muxVoiceoverOntoMp4(rawFile, voicePcm, voicedFile, targetSeconds.toFloat()) &&
                        voicedFile.exists() && voicedFile.length() > 2048
                    ) {
                        runCatching { rawFile.delete() }
                        finalPath = if (voicedFile.renameTo(rawFile)) rawFile.absolutePath else voicedFile.absolutePath
                        hasVoiceAudio = true
                    } else {
                        runCatching { if (voicedFile.exists()) voicedFile.delete() }
                    }
                }
            }
            VeoVideoResult(
                accepted = true,
                modelUsed = submittedLabel,
                operationName = opName,
                filePath = finalPath,
                isRealVideoFile = true,
                statusNote = if (hasVoiceAudio) {
                    "$submittedLabel ${targetSeconds}s MP4 with Voice Audio saved (${File(finalPath).length() / 1024} KB)."
                } else {
                    "$submittedLabel MP4 rendered & saved (${File(finalPath).length() / 1024} KB)."
                }
            )
        } else {
            VeoVideoResult(
                accepted = true,
                modelUsed = submittedLabel,
                operationName = opName,
                isRealVideoFile = false,
                statusNote = "$submittedLabel queued (Op: ${opName.takeLast(12)}), MP4 download pending or timed out."
            )
        }
    }

    private fun downloadVideoUri(
        context: Context,
        rawUri: String,
        apiKey: String,
        assetId: String
    ): String? = runCatching {
        val isGoogleApi = rawUri.contains("googleapis.com", ignoreCase = true)
        val finalUrl = if (isGoogleApi && !rawUri.contains("key=") && !VoicePreviewPlayer.isAqApiKey(apiKey)) {
            val sep = if (rawUri.contains("?")) "&" else "?"
            "$rawUri${sep}key=$apiKey"
        } else rawUri

        val reqBuilder = Request.Builder().url(finalUrl).get()
        if (isGoogleApi && apiKey.isNotBlank()) {
            reqBuilder.header("x-goog-api-key", apiKey)
        }
        val req = reqBuilder.build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val bytes = resp.body?.bytes() ?: return@use null
            if (bytes.size < 1024) return@use null
            saveBytes(context, VIDEO_FOLDER, "$assetId.mp4", bytes, maxFiles = 20)
        }
    }.getOrNull()

    fun openMediaFile(context: Context, filePath: String, mimeType: String): Boolean = runCatching {
        val file = File(filePath)
        if (!file.exists()) return false
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    fun shareMediaFile(
        context: Context,
        filePath: String,
        mimeType: String,
        caption: String = "",
        targetPackage: String? = null
    ): Boolean = runCatching {
        val file = File(filePath)
        if (!file.exists()) return false
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            if (caption.isNotBlank()) putExtra(Intent.EXTRA_TEXT, caption)
            if (!targetPackage.isNullOrBlank()) setPackage(targetPackage)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (!targetPackage.isNullOrBlank()) {
            context.startActivity(intent)
        } else {
            context.startActivity(
                Intent.createChooser(intent, "Share Studio Media").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        true
    }.getOrDefault(false)

    private fun buildGeminiUrl(path: String, cleanedKey: String): String {
        val cleanPath = path.trimStart('/')
        return if (VoicePreviewPlayer.isAqApiKey(cleanedKey)) {
            "https://generativelanguage.googleapis.com/v1beta/$cleanPath"
        } else {
            "https://generativelanguage.googleapis.com/v1beta/$cleanPath?key=$cleanedKey"
        }
    }

    private fun extractApiError(body: String): String? = runCatching {
        json.parseToJsonElement(body).jsonObject["error"]
            ?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
    }.getOrNull()

    private fun saveBytes(
        context: Context,
        folder: String,
        fileName: String,
        bytes: ByteArray,
        maxFiles: Int
    ): String? = runCatching {
        val dir = File(context.applicationContext.filesDir, folder)
        if (!dir.exists()) dir.mkdirs()
        dir.listFiles()
            ?.sortedByDescending { it.lastModified() }
            ?.drop(maxFiles)
            ?.forEach { it.delete() }
        val outFile = File(dir, fileName)
        FileOutputStream(outFile).use { fos ->
            fos.write(bytes)
            fos.flush()
        }
        outFile.absolutePath
    }.getOrNull()
}
