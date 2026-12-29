package com.example.agents

import android.content.Context
import android.content.Intent
import android.util.Base64
import androidx.core.content.FileProvider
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
            .filter { it.contains("image", ignoreCase = true) || it.contains("banana", ignoreCase = true) }
            .ifEmpty { listOf("gemini-3.1-flash-lite-image", "gemini-nano-banana-2.1") }

        var lastErr: String? = null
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

        if (!allowLocalFallback) {
            return@withContext ImageGenResult(
                path = null,
                modelUsed = "Failed (No AI Image)",
                isRealAiImage = false,
                fallbackReason = lastErr?.take(120) ?: "Image model unavailable on this API key"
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

    /**
     * End-to-end real portrait 9:16 AI video generation via Veo:
     * 1. Submits :predictLongRunning to Veo 3.1 Fast (with veo-2.0 fallback if 404).
     * 2. Polls the returned long-running operation until done or timeout.
     * 3. Downloads real MP4 bytes to internal storage (filesDir/agent_videos/{assetId}.mp4).
     * Reports failures honestly — never pretends a script is a generated video!
     */
    suspend fun requestVeoFastVideoGeneration(
        context: Context,
        apiKey: String,
        videoPrompt: String,
        assetId: String = "vid_${System.currentTimeMillis()}",
        maxPollAttempts: Int = 22,
        pollDelayMs: Long = 4500L,
        onProgress: (String) -> Unit = {}
    ): VeoVideoResult = withContext(Dispatchers.IO) {
        val cleanedKey = VoicePreviewPlayer.sanitizeApiKey(apiKey)
        if (cleanedKey.isEmpty()) {
            return@withContext VeoVideoResult(
                accepted = false,
                modelUsed = "Not Generated (No API Key)",
                statusNote = "Gemini API key missing — real Veo MP4 generation skipped."
            )
        }

        val candidates = listOf(
            ZoyaAgentRoster.KORA.primaryModelId to "Veo 3.1 Fast",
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
        var lastErr = "Veo endpoint rejected the request."

        for ((modelId, modelLabel) in candidates) {
            onProgress("Submitting to $modelLabel...")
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
                // Only try fallback model when model wasn't found / unsupported
                val canTryNext = lastErr.contains("404") ||
                    lastErr.contains("not found", ignoreCase = true) ||
                    lastErr.contains("not supported", ignoreCase = true)
                if (!canTryNext) break
            }
        }

        val opName = submittedOpName ?: return@withContext VeoVideoResult(
            accepted = false,
            modelUsed = "Fallback: Script & Storyboard",
            statusNote = "$lastErr — real MP4 not created (check Veo access/billing on your API key)."
        )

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
            VeoVideoResult(
                accepted = true,
                modelUsed = submittedLabel,
                operationName = opName,
                filePath = savedPath,
                isRealVideoFile = true,
                statusNote = "$submittedLabel MP4 rendered & saved (${File(savedPath).length() / 1024} KB)."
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
        val finalUrl = if (!rawUri.contains("key=") && !VoicePreviewPlayer.isAqApiKey(apiKey)) {
            val sep = if (rawUri.contains("?")) "&" else "?"
            "$rawUri${sep}key=$apiKey"
        } else rawUri

        val req = Request.Builder()
            .url(finalUrl)
            .header("x-goog-api-key", apiKey)
            .get()
            .build()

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
