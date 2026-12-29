package com.example.agents

import android.content.Context
import android.util.Base64
import com.example.live.VoicePreviewPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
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
    val statusNote: String
)

/**
 * Dispatches specialized real Google AI model calls for creative design (Nano Banana 2 Lite)
 * and AI video generation (Veo 3.1 Fast) with strictly honest fallback reporting.
 */
object ZoyaAgentModelEngine {

    private const val FOLDER_NAME = "agent_thumbnails"
    private val json = Json { ignoreUnknownKeys = true }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(18, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(18, TimeUnit.SECONDS)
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
        paletteSeed: Int
    ): ImageGenResult = withContext(Dispatchers.IO) {
        val cleanedKey = VoicePreviewPlayer.sanitizeApiKey(apiKey)
        val candidates = ZoyaAgentRoster.MIMI.let { listOf(it.primaryModelId) + it.fallbackModelIds }
            .filter { it.contains("image", ignoreCase = true) || it.contains("banana", ignoreCase = true) }
            .ifEmpty { listOf("gemini-3.1-flash-lite-image", "gemini-nano-banana-2.1") }

        var lastErr: String? = null
        if (cleanedKey.isNotEmpty()) {
            for (modelId in candidates) {
                val url = if (VoicePreviewPlayer.isAqApiKey(cleanedKey)) {
                    "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent"
                } else {
                    "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent?key=$cleanedKey"
                }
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
                            val errMsg = runCatching {
                                json.parseToJsonElement(body).jsonObject["error"]
                                    ?.jsonObject?.get("message")?.jsonPrimitive?.content
                            }.getOrNull()
                            lastErr = errMsg ?: "HTTP ${resp.code}"
                            return@use null
                        }
                        val root = json.parseToJsonElement(body).jsonObject
                        val parts = root["candidates"]?.jsonArray?.firstOrNull()
                            ?.jsonObject?.get("content")?.jsonObject?.get("parts")?.jsonArray.orEmpty()
                        val inline = parts.firstNotNullOfOrNull { p ->
                            runCatching { p.jsonObject["inlineData"]?.jsonObject }.getOrNull()
                                ?: runCatching { p.jsonObject["inline_data"]?.jsonObject }.getOrNull()
                        }
                        val b64 = inline?.get("data")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                            ?: run {
                                lastErr = "No image bytes returned"
                                return@use null
                            }
                        val mime = inline["mimeType"]?.jsonPrimitive?.content
                            ?: inline["mime_type"]?.jsonPrimitive?.content
                            ?: "image/png"
                        val ext = if (mime.contains("jpeg") || mime.contains("jpg")) "jpg" else "png"
                        val bytes = Base64.decode(b64, Base64.DEFAULT)
                        saveImageBytes(context, postId, ext, bytes)
                    }
                }.onFailure { lastErr = it.localizedMessage ?: "Network error" }.getOrNull()

                if (savedPath != null) {
                    return@withContext ImageGenResult(
                        path = savedPath,
                        modelUsed = "Nano Banana 2 Lite",
                        isRealAiImage = true,
                        fallbackReason = null
                    )
                }
            }
        } else {
            lastErr = "API key missing"
        }

        // Honest local fallback so user always gets a crisp usable asset without faking AI image gen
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
            modelUsed = "Local Studio Canvas (Fallback)",
            isRealAiImage = false,
            fallbackReason = lastErr?.take(90) ?: "Image model unavailable on this key"
        )
    }

    /**
     * Submits a real portrait 9:16 AI video generation request to Kora's Veo 3.1 Fast endpoint.
     * Reports honestly if accepted (with operation name) or if the API key lacks Veo access.
     */
    suspend fun requestVeoFastVideoGeneration(
        apiKey: String,
        videoPrompt: String
    ): VeoVideoResult = withContext(Dispatchers.IO) {
        val cleanedKey = VoicePreviewPlayer.sanitizeApiKey(apiKey)
        if (cleanedKey.isEmpty()) {
            return@withContext VeoVideoResult(
                accepted = false,
                modelUsed = "Fallback: Gemini Pro/Flash",
                statusNote = "API key missing — Veo 3.1 Fast not called."
            )
        }
        val modelId = ZoyaAgentRoster.KORA.primaryModelId
        val url = if (VoicePreviewPlayer.isAqApiKey(cleanedKey)) {
            "https://generativelanguage.googleapis.com/v1beta/models/$modelId:predictLongRunning"
        } else {
            "https://generativelanguage.googleapis.com/v1beta/models/$modelId:predictLongRunning?key=$cleanedKey"
        }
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

        val req = Request.Builder()
            .url(url)
            .header("x-goog-api-key", cleanedKey)
            .header("Accept", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        runCatching {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errMsg = runCatching {
                        json.parseToJsonElement(body).jsonObject["error"]
                            ?.jsonObject?.get("message")?.jsonPrimitive?.content
                    }.getOrNull() ?: "HTTP ${resp.code}"
                    return@use VeoVideoResult(
                        accepted = false,
                        modelUsed = "Fallback: Gemini 2.5 Pro",
                        statusNote = "Veo 3.1 Fast unavailable (${errMsg.take(85)}); produced script, scenes & export spec instead."
                    )
                }
                val opName = runCatching {
                    json.parseToJsonElement(body).jsonObject["name"]?.jsonPrimitive?.content
                }.getOrNull()
                if (!opName.isNullOrBlank()) {
                    VeoVideoResult(
                        accepted = true,
                        modelUsed = "Veo 3.1 Fast",
                        operationName = opName,
                        statusNote = "Veo 3.1 Fast render queued (Operation: ${opName.takeLast(14)})."
                    )
                } else {
                    VeoVideoResult(
                        accepted = false,
                        modelUsed = "Fallback: Gemini 2.5 Pro",
                        statusNote = "Veo 3.1 Fast did not return a render operation ID."
                    )
                }
            }
        }.getOrElse { ex ->
            VeoVideoResult(
                accepted = false,
                modelUsed = "Fallback: Gemini 2.5 Pro",
                statusNote = "Veo 3.1 Fast request failed (${ex.localizedMessage?.take(70) ?: "network"})."
            )
        }
    }

    private fun saveImageBytes(context: Context, postId: String, ext: String, bytes: ByteArray): String? =
        runCatching {
            val dir = File(context.applicationContext.filesDir, FOLDER_NAME)
            if (!dir.exists()) dir.mkdirs()
            dir.listFiles()
                ?.sortedByDescending { it.lastModified() }
                ?.drop(24)
                ?.forEach { it.delete() }
            val outFile = File(dir, "$postId.$ext")
            FileOutputStream(outFile).use { fos ->
                fos.write(bytes)
                fos.flush()
            }
            outFile.absolutePath
        }.getOrNull()
}
