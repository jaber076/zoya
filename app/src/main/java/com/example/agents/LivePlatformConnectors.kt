package com.example.agents

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Base64
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.example.features.ZoyaAutoReplyManager
import com.example.features.ZoyaSmartFeaturesManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

@Serializable
data class LiveConnectionsState(
    val notificationAccessGranted: Boolean = false,
    val autoReplyEnabled: Boolean = false,
    val autoReplyApps: Set<String> = setOf("WhatsApp"),
    val googleClientId: String = "",
    val googleConnected: Boolean = false,
    val googleAccountEmail: String = "",
    val gmailReady: Boolean = false,
    val youtubeReady: Boolean = false,
    val youtubeChannelName: String = "",
    val youtubeSubscribers: String = "",
    val metaAccessToken: String = "",
    val fbPageId: String = "",
    val fbPageName: String = "",
    val fbConnected: Boolean = false,
    val igUserId: String = "",
    val igUsername: String = "",
    val igConnected: Boolean = false,
    val isVerifying: Boolean = false,
    val lastStatusNote: String = ""
) {
    val activePlatformCount: Int
        get() {
            var count = 0
            if (notificationAccessGranted && autoReplyEnabled) count++
            if (gmailReady) count++
            if (youtubeReady) count++
            if (fbConnected) count++
            if (igConnected) count++
            return count
        }
}

object LivePlatformConnectors {
    private const val TAG = "LiveConnectors"
    private const val PREFS_NAME = "ZoyaLiveConnectorsPrefs"

    private const val KEY_GOOGLE_CLIENT_ID = "google_client_id"
    private const val KEY_GOOGLE_ACCESS_TOKEN = "google_access_token"
    private const val KEY_GOOGLE_REFRESH_TOKEN = "google_refresh_token"
    private const val KEY_GOOGLE_EMAIL = "google_email"
    private const val KEY_GMAIL_READY = "gmail_ready"
    private const val KEY_YT_READY = "yt_ready"
    private const val KEY_YT_CHANNEL_NAME = "yt_channel_name"
    private const val KEY_YT_SUBS = "yt_subs"
    private const val KEY_PKCE_VERIFIER = "google_pkce_verifier"

    private const val KEY_META_TOKEN = "meta_access_token"
    private const val KEY_FB_PAGE_ID = "fb_page_id"
    private const val KEY_FB_PAGE_NAME = "fb_page_name"
    private const val KEY_FB_CONNECTED = "fb_connected"
    private const val KEY_IG_USER_ID = "ig_user_id"
    private const val KEY_IG_USERNAME = "ig_username"
    private const val KEY_IG_CONNECTED = "ig_connected"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val _state = MutableStateFlow(LiveConnectionsState())
    val state: StateFlow<LiveConnectionsState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    fun refreshStatus(context: Context) {
        val appCtx = context.applicationContext
        ZoyaAutoReplyManager.syncPreferences(appCtx)
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val notifGranted = isNotificationAccessEnabled(appCtx)
        val accessToken = prefs.getString(KEY_GOOGLE_ACCESS_TOKEN, "").orEmpty().trim()
        val metaToken = prefs.getString(KEY_META_TOKEN, "").orEmpty().trim()
        val fbId = prefs.getString(KEY_FB_PAGE_ID, "").orEmpty().trim()
        val igId = prefs.getString(KEY_IG_USER_ID, "").orEmpty().trim()

        _state.value = _state.value.copy(
            notificationAccessGranted = notifGranted,
            autoReplyEnabled = ZoyaAutoReplyManager.isEnabledFlow.value,
            autoReplyApps = ZoyaAutoReplyManager.allowedAppsFlow.value,
            googleClientId = prefs.getString(KEY_GOOGLE_CLIENT_ID, "").orEmpty(),
            googleConnected = accessToken.isNotEmpty() && (prefs.getBoolean(KEY_GMAIL_READY, false) || prefs.getBoolean(KEY_YT_READY, false)),
            googleAccountEmail = prefs.getString(KEY_GOOGLE_EMAIL, "").orEmpty(),
            gmailReady = accessToken.isNotEmpty() && prefs.getBoolean(KEY_GMAIL_READY, false),
            youtubeReady = accessToken.isNotEmpty() && prefs.getBoolean(KEY_YT_READY, false),
            youtubeChannelName = prefs.getString(KEY_YT_CHANNEL_NAME, "").orEmpty(),
            youtubeSubscribers = prefs.getString(KEY_YT_SUBS, "").orEmpty(),
            metaAccessToken = metaToken,
            fbPageId = fbId,
            fbPageName = prefs.getString(KEY_FB_PAGE_NAME, "").orEmpty(),
            fbConnected = metaToken.isNotEmpty() && fbId.isNotEmpty() && prefs.getBoolean(KEY_FB_CONNECTED, false),
            igUserId = igId,
            igUsername = prefs.getString(KEY_IG_USERNAME, "").orEmpty(),
            igConnected = metaToken.isNotEmpty() && igId.isNotEmpty() && prefs.getBoolean(KEY_IG_CONNECTED, false)
        )
        loaded = true
    }

    fun ensureLoaded(context: Context) {
        if (!loaded) refreshStatus(context)
    }

    fun isNotificationAccessEnabled(context: Context): Boolean {
        return runCatching {
            NotificationManagerCompat.getEnabledListenerPackages(context.applicationContext)
                .contains(context.packageName)
        }.getOrDefault(false)
    }

    fun openNotificationAccessSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun enableAllSocialAutoReply(context: Context, enabled: Boolean): String {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        if (enabled) {
            val allLiveChatApps = setOf("WhatsApp", "Instagram", "Messenger", "Gmail", "Telegram", "SMS")
            prefs.edit()
                .putStringSet(ZoyaAutoReplyManager.KEY_AUTO_REPLY_APPS, allLiveChatApps)
                .apply()
        }
        val msg = ZoyaAutoReplyManager.setAutoReplyEnabled(appCtx, enabled, mode = ZoyaAutoReplyManager.MODE_AI_SMART)
        refreshStatus(appCtx)
        return msg
    }

    // -------------------------------------------------------------------------
    // Google OAuth2 (PKCE Browser Flow + Live Token Verification for Gmail/YT)
    // -------------------------------------------------------------------------

    fun saveGoogleClientId(context: Context, clientId: String) {
        val cleaned = clientId.trim()
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_GOOGLE_CLIENT_ID, cleaned).apply()
        refreshStatus(context)
    }

    fun startGoogleOAuthBrowserFlow(context: Context, clientIdInput: String): Result<String> {
        val cleanedClientId = clientIdInput.trim()
        if (cleanedClientId.isEmpty() || !cleanedClientId.contains(".apps.googleusercontent.com")) {
            return Result.failure(
                IllegalArgumentException("Enter a valid Google OAuth Client ID (...apps.googleusercontent.com) or paste a live OAuth Access Token below.")
            )
        }
        val appCtx = context.applicationContext
        val verifierBytes = ByteArray(32)
        SecureRandom().nextBytes(verifierBytes)
        val codeVerifier = Base64.encodeToString(verifierBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val digest = MessageDigest.getInstance("SHA-256").digest(codeVerifier.toByteArray(Charsets.US_ASCII))
        val codeChallenge = Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_GOOGLE_CLIENT_ID, cleanedClientId)
            .putString(KEY_PKCE_VERIFIER, codeVerifier)
            .apply()

        val redirectUri = "${appCtx.packageName}:/oauth2redirect"
        val scopes = listOf(
            "openid",
            "email",
            "https://www.googleapis.com/auth/gmail.readonly",
            "https://www.googleapis.com/auth/gmail.send",
            "https://www.googleapis.com/auth/youtube.readonly",
            "https://www.googleapis.com/auth/youtube.force-ssl"
        ).joinToString(" ")

        val authUri = Uri.parse("https://accounts.google.com/o/oauth2/v2/auth").buildUpon()
            .appendQueryParameter("client_id", cleanedClientId)
            .appendQueryParameter("redirect_uri", redirectUri)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", scopes)
            .appendQueryParameter("code_challenge", codeChallenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("access_type", "offline")
            .appendQueryParameter("prompt", "consent")
            .build()

        return runCatching {
            val browserIntent = Intent(Intent.ACTION_VIEW, authUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(browserIntent)
            "Google sign-in opened in browser. Complete consent to return to Zoya Agents."
        }
    }

    fun handleOAuthRedirectUri(context: Context, uri: Uri?) {
        if (uri == null) return
        val appCtx = context.applicationContext
        if (!uri.scheme.equals(appCtx.packageName, ignoreCase = true) || uri.path != "/oauth2redirect") return

        val err = uri.getQueryParameter("error")
        if (!err.isNullOrBlank()) {
            _state.value = _state.value.copy(
                isVerifying = false,
                lastStatusNote = "Google OAuth cancelled/failed: $err"
            )
            return
        }
        val code = uri.getQueryParameter("code") ?: return
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val clientId = prefs.getString(KEY_GOOGLE_CLIENT_ID, "").orEmpty().trim()
        val verifier = prefs.getString(KEY_PKCE_VERIFIER, "").orEmpty().trim()
        if (clientId.isEmpty() || verifier.isEmpty()) return

        _state.value = _state.value.copy(isVerifying = true, lastStatusNote = "Exchanging Google OAuth code...")
        scope.launch {
            val form = FormBody.Builder()
                .add("client_id", clientId)
                .add("code", code)
                .add("code_verifier", verifier)
                .add("grant_type", "authorization_code")
                .add("redirect_uri", "${appCtx.packageName}:/oauth2redirect")
                .build()
            val req = Request.Builder()
                .url("https://oauth2.googleapis.com/token")
                .post(form)
                .build()
            val result = runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val msg = runCatching {
                            json.parseToJsonElement(body).jsonObject["error_description"]?.jsonPrimitive?.contentOrNull
                                ?: json.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.contentOrNull
                        }.getOrNull() ?: "HTTP ${resp.code}"
                        return@use Result.failure<String>(IllegalStateException("Token exchange failed: $msg"))
                    }
                    val obj = json.parseToJsonElement(body).jsonObject
                    val access = obj["access_token"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val refresh = obj["refresh_token"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (access.isEmpty()) {
                        return@use Result.failure<String>(IllegalStateException("No access_token returned"))
                    }
                    if (refresh.isNotEmpty()) {
                        prefs.edit().putString(KEY_GOOGLE_REFRESH_TOKEN, refresh).apply()
                    }
                    Result.success(access)
                }
            }.getOrElse { Result.failure(it) }

            result.onSuccess { access ->
                verifyAndConnectGoogleAccessToken(appCtx, access)
            }.onFailure { ex ->
                _state.value = _state.value.copy(
                    isVerifying = false,
                    lastStatusNote = ex.localizedMessage ?: "Google OAuth failed"
                )
            }
        }
    }

    suspend fun verifyAndConnectGoogleAccessToken(
        context: Context,
        rawToken: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val token = rawToken.trim().removePrefix("Bearer ").trim()
        if (token.length < 16) {
            return@withContext Result.failure(IllegalArgumentException("Paste a valid Google OAuth Access Token."))
        }
        _state.value = _state.value.copy(isVerifying = true, lastStatusNote = "Verifying Gmail & YouTube access...")

        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        var email = ""
        var gmailOk = false
        var ytOk = false
        var ytName = ""
        var ytSubs = ""
        val errors = mutableListOf<String>()

        // 1) Userinfo
        runCatching {
            val req = Request.Builder()
                .url("https://www.googleapis.com/oauth2/v3/userinfo")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    email = obj["email"]?.jsonPrimitive?.contentOrNull.orEmpty()
                }
            }
        }

        // 2) Live Gmail Profile Check
        runCatching {
            val req = Request.Builder()
                .url("https://gmail.googleapis.com/gmail/v1/users/me/profile")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val obj = json.parseToJsonElement(body).jsonObject
                    email = obj["emailAddress"]?.jsonPrimitive?.contentOrNull ?: email
                    gmailOk = true
                } else {
                    val err = extractGoogleApiError(body) ?: "HTTP ${resp.code}"
                    errors.add("Gmail: $err")
                }
            }
        }.onFailure { errors.add("Gmail: ${it.message}") }

        // 3) Live YouTube Channel Check
        runCatching {
            val req = Request.Builder()
                .url("https://www.googleapis.com/youtube/v3/channels?part=snippet,statistics&mine=true")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val items = json.parseToJsonElement(body).jsonObject["items"]?.jsonArray.orEmpty()
                    val first = items.firstOrNull()?.jsonObject
                    ytName = first?.get("snippet")?.jsonObject?.get("title")?.jsonPrimitive?.contentOrNull
                        ?: "YouTube Account"
                    ytSubs = first?.get("statistics")?.jsonObject?.get("subscriberCount")?.jsonPrimitive?.contentOrNull
                        ?: "0"
                    ytOk = true
                } else {
                    val err = extractGoogleApiError(body) ?: "HTTP ${resp.code}"
                    errors.add("YouTube: $err")
                }
            }
        }.onFailure { errors.add("YouTube: ${it.message}") }

        if (!gmailOk && !ytOk) {
            val errMsg = errors.joinToString(" | ").ifBlank { "Token invalid or missing Gmail/YouTube scopes." }
            _state.value = _state.value.copy(isVerifying = false, lastStatusNote = errMsg)
            return@withContext Result.failure(IllegalStateException(errMsg))
        }

        prefs.edit()
            .putString(KEY_GOOGLE_ACCESS_TOKEN, token)
            .putString(KEY_GOOGLE_EMAIL, email)
            .putBoolean(KEY_GMAIL_READY, gmailOk)
            .putBoolean(KEY_YT_READY, ytOk)
            .putString(KEY_YT_CHANNEL_NAME, ytName)
            .putString(KEY_YT_SUBS, ytSubs)
            .apply()

        val summary = buildString {
            append("Connected")
            if (email.isNotEmpty()) append(" ($email)")
            append(": ")
            val parts = mutableListOf<String>()
            if (gmailOk) parts.add("Gmail LIVE")
            if (ytOk) parts.add("YouTube LIVE ($ytName • $ytSubs subs)")
            append(parts.joinToString(", "))
        }
        refreshStatus(appCtx)
        _state.value = _state.value.copy(isVerifying = false, lastStatusNote = summary)
        Result.success(summary)
    }

    fun disconnectGoogle(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_GOOGLE_ACCESS_TOKEN)
            .remove(KEY_GOOGLE_REFRESH_TOKEN)
            .remove(KEY_GOOGLE_EMAIL)
            .putBoolean(KEY_GMAIL_READY, false)
            .putBoolean(KEY_YT_READY, false)
            .remove(KEY_YT_CHANNEL_NAME)
            .remove(KEY_YT_SUBS)
            .apply()
        refreshStatus(context)
        _state.value = _state.value.copy(lastStatusNote = "Google (Gmail & YouTube) disconnected.")
    }

    private fun refreshGoogleTokenIfPossible(appCtx: Context): String? {
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val clientId = prefs.getString(KEY_GOOGLE_CLIENT_ID, "").orEmpty().trim()
        val refresh = prefs.getString(KEY_GOOGLE_REFRESH_TOKEN, "").orEmpty().trim()
        if (clientId.isEmpty() || refresh.isEmpty()) return null
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("refresh_token", refresh)
            .add("grant_type", "refresh_token")
            .build()
        val req = Request.Builder()
            .url("https://oauth2.googleapis.com/token")
            .post(form)
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val newAccess = obj["access_token"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                if (newAccess != null) {
                    prefs.edit().putString(KEY_GOOGLE_ACCESS_TOKEN, newAccess).apply()
                }
                newAccess
            }
        }.getOrNull()
    }

    private fun activeGoogleToken(context: Context): String =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_GOOGLE_ACCESS_TOKEN, "").orEmpty().trim()

    suspend fun fetchRecentGmailMessages(
        context: Context,
        maxResults: Int = 5
    ): Result<String> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        var token = activeGoogleToken(appCtx)
        if (token.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Gmail not connected yet. Open Live Apps to connect Google OAuth."))
        }

        fun executeList(bearer: String): okhttp3.Response {
            val req = Request.Builder()
                .url("https://gmail.googleapis.com/gmail/v1/users/me/messages?maxResults=$maxResults")
                .header("Authorization", "Bearer $bearer")
                .get()
                .build()
            return httpClient.newCall(req).execute()
        }

        var listBody = ""
        var code = 0
        executeList(token).use { resp ->
            code = resp.code
            listBody = resp.body?.string().orEmpty()
        }
        if (code == 401) {
            val refreshed = refreshGoogleTokenIfPossible(appCtx)
            if (refreshed != null) {
                token = refreshed
                executeList(token).use { resp ->
                    code = resp.code
                    listBody = resp.body?.string().orEmpty()
                }
            }
        }
        if (code !in 200..299) {
            val err = extractGoogleApiError(listBody) ?: "HTTP $code"
            return@withContext Result.failure(IllegalStateException("Gmail read failed: $err"))
        }

        val ids = json.parseToJsonElement(listBody).jsonObject["messages"]?.jsonArray
            ?.mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull }
            .orEmpty()
            .take(maxResults)

        if (ids.isEmpty()) {
            return@withContext Result.success("Gmail inbox connected, 0 recent emails found.")
        }

        val lines = mutableListOf<String>()
        ids.forEachIndexed { idx, id ->
            runCatching {
                val msgReq = Request.Builder()
                    .url("https://gmail.googleapis.com/gmail/v1/users/me/messages/$id?format=metadata&metadataHeaders=From&metadataHeaders=Subject")
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
                httpClient.newCall(msgReq).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    val headers = obj["payload"]?.jsonObject?.get("headers")?.jsonArray.orEmpty()
                    val from = headers.firstOrNull {
                        it.jsonObject["name"]?.jsonPrimitive?.contentOrNull.equals("From", true)
                    }?.jsonObject?.get("value")?.jsonPrimitive?.contentOrNull ?: "Unknown"
                    val subject = headers.firstOrNull {
                        it.jsonObject["name"]?.jsonPrimitive?.contentOrNull.equals("Subject", true)
                    }?.jsonObject?.get("value")?.jsonPrimitive?.contentOrNull ?: "(No subject)"
                    val snippet = obj["snippet"]?.jsonPrimitive?.contentOrNull.orEmpty().take(90)
                    lines.add("${idx + 1}. From: $from | Subject: $subject | $snippet")
                }
            }
        }
        Result.success(lines.joinToString("\n").ifBlank { "Inbox checked (${ids.size} messages)." })
    }

    suspend fun sendGmailEmail(
        context: Context,
        toEmail: String,
        subject: String,
        bodyText: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val token = activeGoogleToken(appCtx)
        if (token.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Gmail not connected yet. Open Live Apps to connect."))
        }
        val cleanTo = toEmail.trim()
        if (!cleanTo.contains("@")) {
            return@withContext Result.failure(IllegalArgumentException("Valid recipient email required."))
        }
        val rawMime = buildString {
            appendLine("To: $cleanTo")
            appendLine("Subject: ${subject.trim().ifBlank { "Collaboration Inquiry" }}")
            appendLine("Content-Type: text/plain; charset=utf-8")
            appendLine()
            append(bodyText.trim())
        }
        val encoded = Base64.encodeToString(
            rawMime.toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val jsonBody = JSONObject().put("raw", encoded).toString()
        val req = Request.Builder()
            .url("https://gmail.googleapis.com/gmail/v1/users/me/messages/send")
            .header("Authorization", "Bearer $token")
            .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                val respStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = extractGoogleApiError(respStr) ?: "HTTP ${resp.code}"
                    Result.failure<String>(IllegalStateException("Gmail send failed: $err"))
                } else {
                    Result.success("Real Gmail sent to $cleanTo (Subject: $subject).")
                }
            }
        }.getOrElse { Result.failure(it) }
    }

    suspend fun fetchYouTubeLiveSnapshot(context: Context): Result<String> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val token = activeGoogleToken(appCtx)
        if (token.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("YouTube not connected yet. Open Live Apps to connect Google OAuth."))
        }
        runCatching {
            val chReq = Request.Builder()
                .url("https://www.googleapis.com/youtube/v3/channels?part=snippet,statistics,contentDetails&mine=true")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            httpClient.newCall(chReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = extractGoogleApiError(body) ?: "HTTP ${resp.code}"
                    return@use Result.failure<String>(IllegalStateException("YouTube error: $err"))
                }
                val ch = json.parseToJsonElement(body).jsonObject["items"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?: return@use Result.success("YouTube authenticated, no channel found.")
                val channelId = ch["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val title = ch["snippet"]?.jsonObject?.get("title")?.jsonPrimitive?.contentOrNull ?: "Channel"
                val stats = ch["statistics"]?.jsonObject
                val subs = stats?.get("subscriberCount")?.jsonPrimitive?.contentOrNull ?: "0"
                val views = stats?.get("viewCount")?.jsonPrimitive?.contentOrNull ?: "0"
                val videos = stats?.get("videoCount")?.jsonPrimitive?.contentOrNull ?: "0"

                val commentLines = mutableListOf<String>()
                if (channelId.isNotEmpty()) {
                    val cmReq = Request.Builder()
                        .url("https://www.googleapis.com/youtube/v3/commentThreads?part=snippet&allThreadsRelatedToChannelId=$channelId&maxResults=4")
                        .header("Authorization", "Bearer $token")
                        .get()
                        .build()
                    runCatching {
                        httpClient.newCall(cmReq).execute().use { cmResp ->
                            if (cmResp.isSuccessful) {
                                val cItems = json.parseToJsonElement(cmResp.body?.string().orEmpty())
                                    .jsonObject["items"]?.jsonArray.orEmpty()
                                cItems.forEach { item ->
                                    val top = item.jsonObject["snippet"]?.jsonObject
                                        ?.get("topLevelComment")?.jsonObject?.get("snippet")?.jsonObject
                                    val author = top?.get("authorDisplayName")?.jsonPrimitive?.contentOrNull ?: "Viewer"
                                    val text = top?.get("textDisplay")?.jsonPrimitive?.contentOrNull.orEmpty().take(70)
                                    if (text.isNotEmpty()) commentLines.add("- $author: $text")
                                }
                            }
                        }
                    }
                }
                val report = buildString {
                    appendLine("YouTube Live Channel: $title | Subscribers: $subs | Total Views: $views | Videos: $videos")
                    if (commentLines.isNotEmpty()) {
                        appendLine("Recent Comments:")
                        commentLines.forEach { appendLine(it) }
                    }
                }.trim()
                Result.success(report)
            }
        }.getOrElse { Result.failure(it) }
    }

    // -------------------------------------------------------------------------
    // Meta Graph API v21.0 (Facebook Page & Instagram Business Live Connector)
    // -------------------------------------------------------------------------

    suspend fun verifyAndConnectMeta(
        context: Context,
        accessTokenInput: String,
        pageIdInput: String = "",
        igUserIdInput: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val token = accessTokenInput.trim()
        if (token.length < 20) {
            return@withContext Result.failure(IllegalArgumentException("Enter a valid Meta Page or Graph Access Token."))
        }
        _state.value = _state.value.copy(isVerifying = true, lastStatusNote = "Verifying Facebook & Instagram via Meta Graph API...")

        var resolvedPageId = pageIdInput.trim()
        var resolvedPageName = ""
        var resolvedPageToken = token
        var resolvedIgId = igUserIdInput.trim()
        var resolvedIgUser = ""
        val errs = mutableListOf<String>()

        // If Page ID is blank, try auto-detecting managed pages via /me/accounts (or /me for Page tokens)
        if (resolvedPageId.isEmpty()) {
            runCatching {
                val acctReq = Request.Builder()
                    .url("https://graph.facebook.com/v21.0/me/accounts?fields=id,name,access_token,instagram_business_account{id,username}&access_token=$token")
                    .get()
                    .build()
                httpClient.newCall(acctReq).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        val firstPage = json.parseToJsonElement(body).jsonObject["data"]?.jsonArray?.firstOrNull()?.jsonObject
                        if (firstPage != null) {
                            resolvedPageId = firstPage["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            resolvedPageName = firstPage["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            resolvedPageToken = firstPage["access_token"]?.jsonPrimitive?.contentOrNull ?: token
                            val igObj = firstPage["instagram_business_account"]?.jsonObject
                            if (resolvedIgId.isEmpty()) {
                                resolvedIgId = igObj?.get("id")?.jsonPrimitive?.contentOrNull.orEmpty()
                            }
                            resolvedIgUser = igObj?.get("username")?.jsonPrimitive?.contentOrNull.orEmpty()
                        }
                    } else {
                        // Maybe user pasted a Page Access Token directly — query /me
                        val meReq = Request.Builder()
                            .url("https://graph.facebook.com/v21.0/me?fields=id,name,instagram_business_account{id,username}&access_token=$token")
                            .get()
                            .build()
                        httpClient.newCall(meReq).execute().use { meResp ->
                            val meBody = meResp.body?.string().orEmpty()
                            if (meResp.isSuccessful) {
                                val meObj = json.parseToJsonElement(meBody).jsonObject
                                resolvedPageId = meObj["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                resolvedPageName = meObj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                val igObj = meObj["instagram_business_account"]?.jsonObject
                                if (resolvedIgId.isEmpty()) {
                                    resolvedIgId = igObj?.get("id")?.jsonPrimitive?.contentOrNull.orEmpty()
                                }
                                resolvedIgUser = igObj?.get("username")?.jsonPrimitive?.contentOrNull.orEmpty()
                            } else {
                                errs.add(extractMetaError(meBody) ?: "HTTP ${meResp.code}")
                            }
                        }
                    }
                }
            }.onFailure { errs.add(it.message ?: "Network error") }
        }

        // Verify Facebook Page explicitly if we have an ID
        var fbOk = false
        if (resolvedPageId.isNotEmpty()) {
            runCatching {
                val pReq = Request.Builder()
                    .url("https://graph.facebook.com/v21.0/$resolvedPageId?fields=id,name,instagram_business_account{id,username}&access_token=$resolvedPageToken")
                    .get()
                    .build()
                httpClient.newCall(pReq).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        val obj = json.parseToJsonElement(body).jsonObject
                        resolvedPageName = obj["name"]?.jsonPrimitive?.contentOrNull ?: resolvedPageName
                        val igObj = obj["instagram_business_account"]?.jsonObject
                        if (resolvedIgId.isEmpty()) {
                            resolvedIgId = igObj?.get("id")?.jsonPrimitive?.contentOrNull.orEmpty()
                        }
                        if (resolvedIgUser.isEmpty()) {
                            resolvedIgUser = igObj?.get("username")?.jsonPrimitive?.contentOrNull.orEmpty()
                        }
                        fbOk = true
                    } else {
                        errs.add("FB Page: ${extractMetaError(body) ?: "HTTP ${resp.code}"}")
                    }
                }
            }.onFailure { errs.add("FB: ${it.message}") }
        }

        // Verify IG Business Account explicitly if ID present
        var igOk = false
        if (resolvedIgId.isNotEmpty()) {
            runCatching {
                val igReq = Request.Builder()
                    .url("https://graph.facebook.com/v21.0/$resolvedIgId?fields=id,username,followers_count&access_token=$resolvedPageToken")
                    .get()
                    .build()
                httpClient.newCall(igReq).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        val obj = json.parseToJsonElement(body).jsonObject
                        resolvedIgUser = obj["username"]?.jsonPrimitive?.contentOrNull ?: resolvedIgUser
                        igOk = true
                    } else {
                        errs.add("IG: ${extractMetaError(body) ?: "HTTP ${resp.code}"}")
                    }
                }
            }.onFailure { errs.add("IG: ${it.message}") }
        }

        if (!fbOk && !igOk) {
            val errMsg = errs.joinToString(" | ").ifBlank { "Could not verify Meta Page ID or IG Business ID with this token." }
            _state.value = _state.value.copy(isVerifying = false, lastStatusNote = errMsg)
            return@withContext Result.failure(IllegalStateException(errMsg))
        }

        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_META_TOKEN, resolvedPageToken)
            .putString(KEY_FB_PAGE_ID, resolvedPageId)
            .putString(KEY_FB_PAGE_NAME, resolvedPageName)
            .putBoolean(KEY_FB_CONNECTED, fbOk)
            .putString(KEY_IG_USER_ID, resolvedIgId)
            .putString(KEY_IG_USERNAME, resolvedIgUser)
            .putBoolean(KEY_IG_CONNECTED, igOk)
            .apply()

        val summary = buildList {
            if (fbOk) add("FB Page LIVE ($resolvedPageName)")
            if (igOk) add("IG LIVE (@$resolvedIgUser)")
        }.joinToString(" • ")
        refreshStatus(appCtx)
        _state.value = _state.value.copy(isVerifying = false, lastStatusNote = summary)
        Result.success(summary)
    }

    fun disconnectMeta(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_META_TOKEN)
            .remove(KEY_FB_PAGE_ID)
            .remove(KEY_FB_PAGE_NAME)
            .putBoolean(KEY_FB_CONNECTED, false)
            .remove(KEY_IG_USER_ID)
            .remove(KEY_IG_USERNAME)
            .putBoolean(KEY_IG_CONNECTED, false)
            .apply()
        refreshStatus(context)
        _state.value = _state.value.copy(lastStatusNote = "Facebook & Instagram Graph API disconnected.")
    }

    suspend fun publishToFacebookPage(context: Context, message: String): Result<String> = withContext(Dispatchers.IO) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val token = prefs.getString(KEY_META_TOKEN, "").orEmpty().trim()
        val pageId = prefs.getString(KEY_FB_PAGE_ID, "").orEmpty().trim()
        if (token.isEmpty() || pageId.isEmpty() || !prefs.getBoolean(KEY_FB_CONNECTED, false)) {
            return@withContext Result.failure(IllegalStateException("Facebook Page is not connected yet. Open Live Apps to connect."))
        }
        val form = FormBody.Builder()
            .add("message", message.trim())
            .add("access_token", token)
            .build()
        val req = Request.Builder()
            .url("https://graph.facebook.com/v21.0/$pageId/feed")
            .post(form)
            .build()
        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = extractMetaError(body) ?: "HTTP ${resp.code}"
                    Result.failure<String>(IllegalStateException("FB Publish failed: $err"))
                } else {
                    val postId = json.parseToJsonElement(body).jsonObject["id"]?.jsonPrimitive?.contentOrNull ?: "ok"
                    Result.success("Published LIVE to Facebook Page (${prefs.getString(KEY_FB_PAGE_NAME, pageId)})! Post ID: $postId")
                }
            }
        }.getOrElse { Result.failure(it) }
    }

    suspend fun fetchInstagramRecentActivity(context: Context): Result<String> = withContext(Dispatchers.IO) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val token = prefs.getString(KEY_META_TOKEN, "").orEmpty().trim()
        val igId = prefs.getString(KEY_IG_USER_ID, "").orEmpty().trim()
        val igUser = prefs.getString(KEY_IG_USERNAME, "").orEmpty()
        if (token.isEmpty() || igId.isEmpty() || !prefs.getBoolean(KEY_IG_CONNECTED, false)) {
            return@withContext Result.failure(IllegalStateException("Instagram Business Graph API not connected yet."))
        }
        val req = Request.Builder()
            .url("https://graph.facebook.com/v21.0/$igId/media?fields=id,caption,like_count,comments_count,comments.limit(3){id,username,text}&limit=4&access_token=$token")
            .get()
            .build()
        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = extractMetaError(body) ?: "HTTP ${resp.code}"
                    return@use Result.failure<String>(IllegalStateException("IG read failed: $err"))
                }
                val posts = json.parseToJsonElement(body).jsonObject["data"]?.jsonArray.orEmpty()
                if (posts.isEmpty()) {
                    return@use Result.success("Instagram @$igUser connected (0 recent media posts).")
                }
                val lines = posts.mapIndexed { idx, el ->
                    val o = el.jsonObject
                    val cap = o["caption"]?.jsonPrimitive?.contentOrNull.orEmpty().replace("\n", " ").take(45)
                    val likes = o["like_count"]?.jsonPrimitive?.contentOrNull ?: "0"
                    val cmts = o["comments_count"]?.jsonPrimitive?.contentOrNull ?: "0"
                    val latestCmt = o["comments"]?.jsonObject?.get("data")?.jsonArray?.firstOrNull()?.jsonObject?.let { c ->
                        " | Latest comment @${c["username"]?.jsonPrimitive?.contentOrNull ?: "user"}: ${c["text"]?.jsonPrimitive?.contentOrNull.orEmpty().take(50)}"
                    }.orEmpty()
                    "${idx + 1}. \"$cap\" ($likes likes, $cmts comments)$latestCmt"
                }
                Result.success("Instagram @$igUser Live Stats:\n" + lines.joinToString("\n"))
            }
        }.getOrElse { Result.failure(it) }
    }

    // -------------------------------------------------------------------------
    // Live Notification Inbox Report (WhatsApp / IG / Messenger / Gmail / SMS)
    // -------------------------------------------------------------------------

    fun getLiveNotificationInboxReport(context: Context, appFilter: String? = null): String {
        val enabled = isNotificationAccessEnabled(context)
        val captured = ZoyaSmartFeaturesManager.getRecentCapturedNotifications(12)
            .let { list ->
                if (appFilter.isNullOrBlank()) list
                else list.filter { it.appLabel.equals(appFilter, ignoreCase = true) }
            }
        if (!enabled && captured.isEmpty()) {
            return "Notification Access is OFF. Turn ON Notification Access in Live Apps so the team can read & auto-reply to live WhatsApp, Instagram, Messenger & Gmail messages."
        }
        if (captured.isEmpty()) {
            return "Live Notification Listener is ACTIVE, no new ${appFilter ?: "WhatsApp/Instagram/Gmail"} messages received yet since app opened."
        }
        val fmt = SimpleDateFormat("hh:mm a", Locale.getDefault())
        return buildString {
            appendLine("Live Captured ${appFilter ?: "App"} Notifications (${captured.size}):")
            captured.take(6).forEachIndexed { idx, item ->
                appendLine("${idx + 1}. [${item.appLabel} ${fmt.format(Date(item.timestampMs))}] ${item.senderOrTitle}: ${item.messageText}")
            }
        }.trim()
    }

    private fun extractGoogleApiError(body: String): String? = runCatching {
        json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
    }.getOrNull()

    private fun extractMetaError(body: String): String? = runCatching {
        json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
    }.getOrNull()
}
