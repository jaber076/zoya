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
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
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
    val googleClientSecret: String = "",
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
    val tiktokConnected: Boolean = false,
    val tiktokHasToken: Boolean = false,
    val tiktokHandle: String = "",
    val tiktokDisplayName: String = "",
    val tiktokFollowerCount: String = "",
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
            if (tiktokConnected) count++
            return count
        }
}

object LivePlatformConnectors {
    private const val TAG = "LiveConnectors"
    private const val PREFS_NAME = "ZoyaLiveConnectorsPrefs"

    private const val KEY_GOOGLE_CLIENT_ID = "google_client_id"
    private const val KEY_GOOGLE_CLIENT_SECRET = "google_client_secret"
    private const val KEY_GOOGLE_ACCESS_TOKEN = "google_access_token"
    private const val KEY_GOOGLE_REFRESH_TOKEN = "google_refresh_token"
    private const val KEY_GOOGLE_EMAIL = "google_email"
    private const val KEY_GMAIL_READY = "gmail_ready"
    private const val KEY_YT_READY = "yt_ready"
    private const val KEY_YT_CHANNEL_NAME = "yt_channel_name"
    private const val KEY_YT_SUBS = "yt_subs"
    private const val KEY_PKCE_VERIFIER = "google_pkce_verifier"

    @Volatile
    private var activeLoopbackSocket: ServerSocket? = null

    private const val KEY_META_TOKEN = "meta_access_token"
    private const val KEY_FB_PAGE_TOKEN = "fb_page_token"
    private const val KEY_FB_PAGE_ID = "fb_page_id"
    private const val KEY_FB_PAGE_NAME = "fb_page_name"
    private const val KEY_FB_CONNECTED = "fb_connected"
    private const val KEY_IG_USER_ID = "ig_user_id"
    private const val KEY_IG_USERNAME = "ig_username"
    private const val KEY_IG_CONNECTED = "ig_connected"
    private const val KEY_TIKTOK_TOKEN = "tiktok_access_token"
    private const val KEY_TIKTOK_HANDLE = "tiktok_handle"
    private const val KEY_TIKTOK_DISPLAY_NAME = "tiktok_display_name"
    private const val KEY_TIKTOK_FOLLOWERS = "tiktok_followers"
    private const val KEY_TIKTOK_CONNECTED = "tiktok_connected"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
    private val videoUploadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .writeTimeout(180, TimeUnit.SECONDS)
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
            googleClientSecret = prefs.getString(KEY_GOOGLE_CLIENT_SECRET, "").orEmpty(),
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
            igConnected = metaToken.isNotEmpty() && igId.isNotEmpty() && prefs.getBoolean(KEY_IG_CONNECTED, false),
            tiktokConnected = prefs.getBoolean(KEY_TIKTOK_CONNECTED, false),
            tiktokHasToken = prefs.getString(KEY_TIKTOK_TOKEN, "").orEmpty().isNotBlank(),
            tiktokHandle = prefs.getString(KEY_TIKTOK_HANDLE, "").orEmpty(),
            tiktokDisplayName = prefs.getString(KEY_TIKTOK_DISPLAY_NAME, "").orEmpty(),
            tiktokFollowerCount = prefs.getString(KEY_TIKTOK_FOLLOWERS, "").orEmpty()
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

    fun startGoogleOAuthBrowserFlow(
        context: Context,
        clientIdInput: String,
        clientSecretInput: String = ""
    ): Result<String> {
        val cleanedClientId = clientIdInput.trim()
        val cleanedSecret = clientSecretInput.trim()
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
            .putString(KEY_GOOGLE_CLIENT_SECRET, cleanedSecret)
            .putString(KEY_PKCE_VERIFIER, codeVerifier)
            .apply()

        val scopes = listOf(
            "openid",
            "email",
            "https://www.googleapis.com/auth/gmail.readonly",
            "https://www.googleapis.com/auth/gmail.send",
            "https://www.googleapis.com/auth/youtube.readonly",
            "https://www.googleapis.com/auth/youtube.force-ssl"
        ).joinToString(" ")

        // If Client Secret is provided (Desktop App OAuth Client — zero SHA-1/package conflict!),
        // spin up a local 127.0.0.1 loopback HTTP listener. Otherwise use Android custom scheme.
        runCatching { activeLoopbackSocket?.close() }
        activeLoopbackSocket = null

        val redirectUri = if (cleanedSecret.isNotEmpty()) {
            val server = runCatching {
                ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).apply {
                    soTimeout = 180_000
                }
            }.getOrElse { ex ->
                return Result.failure(IllegalStateException("Could not open local sign-in listener: ${ex.localizedMessage}"))
            }
            activeLoopbackSocket = server
            val port = server.localPort
            val loopbackRedirect = "http://127.0.0.1:$port/oauth2redirect"
            startLoopbackWaiter(
                appCtx = appCtx,
                server = server,
                clientId = cleanedClientId,
                clientSecret = cleanedSecret,
                codeVerifier = codeVerifier,
                redirectUri = loopbackRedirect
            )
            loopbackRedirect
        } else {
            "${appCtx.packageName}:/oauth2redirect"
        }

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
            "Google sign-in opened in browser. Allow access to return automatically."
        }
    }

    private fun startLoopbackWaiter(
        appCtx: Context,
        server: ServerSocket,
        clientId: String,
        clientSecret: String,
        codeVerifier: String,
        redirectUri: String
    ) {
        scope.launch {
            try {
                server.use { srv ->
                    val client = srv.accept()
                    client.soTimeout = 10_000
                    val reader = BufferedReader(InputStreamReader(client.getInputStream()))
                    val requestLine = reader.readLine().orEmpty() // e.g. GET /oauth2redirect?code=xxx HTTP/1.1
                    val pathPart = requestLine.split(" ").getOrNull(1).orEmpty()
                    val parsed = Uri.parse("http://127.0.0.1$pathPart")
                    val code = parsed.getQueryParameter("code")
                    val err = parsed.getQueryParameter("error")

                    val statusHtml = if (!code.isNullOrBlank()) {
                        "<html><body style='background:#0B0E18;color:#ECFDF5;font-family:sans-serif;text-align:center;padding:48px;'>" +
                            "<h2>Zoya Agents Connected!</h2><p>Returning to app...</p>" +
                            "<script>setTimeout(function(){window.location='${appCtx.packageName}:/oauth2redirect?done=1';},150);</script>" +
                            "</body></html>"
                    } else {
                        "<html><body style='background:#0B0E18;color:#FECACA;font-family:sans-serif;text-align:center;padding:48px;'>" +
                            "<h2>Google Sign-In Cancelled</h2><p>${err ?: "No code returned"}</p>" +
                            "<script>setTimeout(function(){window.location='${appCtx.packageName}:/oauth2redirect?done=1';},400);</script>" +
                            "</body></html>"
                    }
                    val httpResp = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nConnection: close\r\nContent-Length: ${statusHtml.toByteArray().size}\r\n\r\n$statusHtml"
                    runCatching {
                        client.getOutputStream().write(httpResp.toByteArray(Charsets.UTF_8))
                        client.getOutputStream().flush()
                        client.close()
                    }

                    if (!err.isNullOrBlank()) {
                        _state.value = _state.value.copy(isVerifying = false, lastStatusNote = "Google OAuth cancelled: $err")
                        return@launch
                    }
                    if (!code.isNullOrBlank()) {
                        exchangeGoogleCodeForTokens(
                            appCtx = appCtx,
                            clientId = clientId,
                            clientSecret = clientSecret,
                            code = code,
                            verifier = codeVerifier,
                            redirectUri = redirectUri
                        )
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Loopback listener ended: ${e.message}")
            } finally {
                if (activeLoopbackSocket === server) activeLoopbackSocket = null
            }
        }
    }

    fun handleOAuthRedirectUri(context: Context, uri: Uri?) {
        if (uri == null) return
        val appCtx = context.applicationContext
        if (!uri.scheme.equals(appCtx.packageName, ignoreCase = true) || uri.path != "/oauth2redirect") return
        if (uri.getQueryParameter("done") == "1") return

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
        val clientSecret = prefs.getString(KEY_GOOGLE_CLIENT_SECRET, "").orEmpty().trim()
        val verifier = prefs.getString(KEY_PKCE_VERIFIER, "").orEmpty().trim()
        if (clientId.isEmpty() || verifier.isEmpty()) return

        scope.launch {
            exchangeGoogleCodeForTokens(
                appCtx = appCtx,
                clientId = clientId,
                clientSecret = clientSecret,
                code = code,
                verifier = verifier,
                redirectUri = "${appCtx.packageName}:/oauth2redirect"
            )
        }
    }

    private suspend fun exchangeGoogleCodeForTokens(
        appCtx: Context,
        clientId: String,
        clientSecret: String,
        code: String,
        verifier: String,
        redirectUri: String
    ) {
        _state.value = _state.value.copy(isVerifying = true, lastStatusNote = "Exchanging Google OAuth code...")
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val formBuilder = FormBody.Builder()
            .add("client_id", clientId)
            .add("code", code)
            .add("code_verifier", verifier)
            .add("grant_type", "authorization_code")
            .add("redirect_uri", redirectUri)
        if (clientSecret.isNotEmpty()) {
            formBuilder.add("client_secret", clientSecret)
        }
        val req = Request.Builder()
            .url("https://oauth2.googleapis.com/token")
            .post(formBuilder.build())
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
        val clientSecret = prefs.getString(KEY_GOOGLE_CLIENT_SECRET, "").orEmpty().trim()
        val refresh = prefs.getString(KEY_GOOGLE_REFRESH_TOKEN, "").orEmpty().trim()
        if (clientId.isEmpty() || refresh.isEmpty()) return null
        val formBuilder = FormBody.Builder()
            .add("client_id", clientId)
            .add("refresh_token", refresh)
            .add("grant_type", "refresh_token")
        if (clientSecret.isNotEmpty()) {
            formBuilder.add("client_secret", clientSecret)
        }
        val req = Request.Builder()
            .url("https://oauth2.googleapis.com/token")
            .post(formBuilder.build())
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

    private data class MetaMeInspection(
        val id: String = "",
        val name: String = "",
        val category: String = "",
        val isPageToken: Boolean = false,
        val error: String? = null
    )

    private fun inspectMetaMeNode(token: String): MetaMeInspection {
        val enc = Uri.encode(token)
        // Checking fields=id,name,category distinguishes a Page Token (category present) from a User Token (User node rejects category)
        runCatching {
            val catReq = Request.Builder()
                .url("https://graph.facebook.com/v21.0/me?fields=id,name,category&access_token=$enc")
                .get()
                .build()
            httpClient.newCall(catReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val obj = json.parseToJsonElement(body).jsonObject
                    val id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val cat = obj["category"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    return MetaMeInspection(
                        id = id,
                        name = name,
                        category = cat,
                        isPageToken = cat.isNotEmpty()
                    )
                }
            }
        }
        return runCatching {
            val req = Request.Builder()
                .url("https://graph.facebook.com/v21.0/me?fields=id,name&access_token=$enc")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val obj = json.parseToJsonElement(body).jsonObject
                    MetaMeInspection(
                        id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        category = "",
                        isPageToken = false
                    )
                } else {
                    MetaMeInspection(error = extractMetaError(body) ?: "HTTP ${resp.code}")
                }
            }
        }.getOrElse { MetaMeInspection(error = it.message ?: "Network error") }
    }

    private fun fetchMetaGrantedPermissions(token: String): Pair<Boolean, Set<String>> {
        val enc = Uri.encode(token)
        return runCatching<Pair<Boolean, Set<String>>> {
            val req = Request.Builder()
                .url("https://graph.facebook.com/v21.0/me/permissions?access_token=$enc")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use (false to emptySet())
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty())
                    .jsonObject["data"]?.jsonArray.orEmpty()
                val granted = mutableSetOf<String>()
                arr.forEach { el ->
                    val o = el.jsonObject
                    if (o["status"]?.jsonPrimitive?.contentOrNull == "granted") {
                        o["permission"]?.jsonPrimitive?.contentOrNull?.let { granted.add(it) }
                    }
                }
                true to granted.toSet()
            }
        }.getOrDefault(false to emptySet())
    }

    private data class ResolvedPageBundle(
        val pageId: String = "",
        val pageName: String = "",
        val pageToken: String = "",
        val isUserProfileId: Boolean = false,
        val error: String? = null
    )

    private fun exchangeUserTokenForPage(
        userToken: String,
        preferredPageId: String
    ): ResolvedPageBundle {
        val enc = Uri.encode(userToken)
        // 1) Try /me/accounts with access_token so we get the real Page Access Token
        runCatching {
            val acctReq = Request.Builder()
                .url("https://graph.facebook.com/v21.0/me/accounts?fields=id,name,category,access_token&access_token=$enc")
                .get()
                .build()
            httpClient.newCall(acctReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val pagesArr = json.parseToJsonElement(resp.body?.string().orEmpty())
                        .jsonObject["data"]?.jsonArray.orEmpty()
                    val matched = if (preferredPageId.isNotEmpty()) {
                        pagesArr.firstOrNull {
                            it.jsonObject["id"]?.jsonPrimitive?.contentOrNull == preferredPageId
                        }?.jsonObject
                    } else {
                        pagesArr.firstOrNull()?.jsonObject
                    }
                    if (matched != null) {
                        val pid = matched["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val pname = matched["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        var ptok = matched["access_token"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (ptok.isEmpty() && pid.isNotEmpty()) {
                            ptok = fetchDirectPageAccessToken(pid, userToken)
                        }
                        if (pid.isNotEmpty() && ptok.isNotEmpty()) {
                            return ResolvedPageBundle(pageId = pid, pageName = pname, pageToken = ptok)
                        }
                    }
                }
            }
        }

        // 2) If preferredPageId was supplied (e.g., New Pages Experience where /me/accounts is filtered), inspect that node directly
        if (preferredPageId.isNotEmpty()) {
            return runCatching {
                val nodeReq = Request.Builder()
                    .url("https://graph.facebook.com/v21.0/$preferredPageId?fields=id,name,category,access_token&access_token=$enc")
                    .get()
                    .build()
                httpClient.newCall(nodeReq).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        val obj = json.parseToJsonElement(body).jsonObject
                        val cat = obj["category"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val pid = obj["id"]?.jsonPrimitive?.contentOrNull ?: preferredPageId
                        val pname = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        var ptok = obj["access_token"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (cat.isEmpty()) {
                            return@use ResolvedPageBundle(isUserProfileId = true, error = "ID '$preferredPageId' has no Page category (Personal Profile ID cannot receive API posts).")
                        }
                        if (ptok.isEmpty()) {
                            ptok = fetchDirectPageAccessToken(pid, userToken)
                        }
                        ResolvedPageBundle(pageId = pid, pageName = pname, pageToken = ptok)
                    } else {
                        val err = extractMetaError(body) ?: "HTTP ${resp.code}"
                        val isUser = err.contains("node type (User)", ignoreCase = true) ||
                            err.contains("nonexisting field (category)", ignoreCase = true)
                        ResolvedPageBundle(isUserProfileId = isUser, error = err)
                    }
                }
            }.getOrElse { ResolvedPageBundle(error = it.message ?: "Network error") }
        }
        return ResolvedPageBundle()
    }

    private fun fetchDirectPageAccessToken(pageId: String, userToken: String): String {
        val enc = Uri.encode(userToken)
        return runCatching {
            val req = Request.Builder()
                .url("https://graph.facebook.com/v21.0/$pageId?fields=access_token&access_token=$enc")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use ""
                json.parseToJsonElement(resp.body?.string().orEmpty())
                    .jsonObject["access_token"]?.jsonPrimitive?.contentOrNull.orEmpty()
            }
        }.getOrDefault("")
    }

    suspend fun verifyAndConnectMeta(
        context: Context,
        accessTokenInput: String,
        pageIdInput: String = "",
        igUserIdInput: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val token = accessTokenInput.trim().removePrefix("Bearer ").trim()
        if (token.length < 20) {
            return@withContext Result.failure(IllegalArgumentException("Enter a valid Meta Page or Graph Access Token."))
        }
        _state.value = _state.value.copy(isVerifying = true, lastStatusNote = "Verifying Facebook & Instagram via Meta Graph API...")

        val encToken = Uri.encode(token)
        var resolvedPageId = pageIdInput.trim()
        var resolvedPageName = ""
        var resolvedPageToken = ""
        var resolvedIgId = igUserIdInput.trim()
        var resolvedIgUser = ""
        var fbOk = false
        var igOk = false
        val errs = mutableListOf<String>()

        // 0) Handle Instagram Login User Token (IGAA... / graph.instagram.com) if applicable
        if (resolvedPageId.isEmpty() && token.startsWith("IG", ignoreCase = true)) {
            runCatching {
                val igMeReq = Request.Builder()
                    .url("https://graph.instagram.com/v21.0/me?fields=id,username&access_token=$encToken")
                    .get()
                    .build()
                httpClient.newCall(igMeReq).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        val obj = json.parseToJsonElement(body).jsonObject
                        resolvedIgId = obj["id"]?.jsonPrimitive?.contentOrNull ?: resolvedIgId
                        resolvedIgUser = obj["username"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (resolvedIgId.isNotEmpty()) igOk = true
                    } else {
                        errs.add("IG Token: ${extractMetaError(body) ?: "HTTP ${resp.code}"}")
                    }
                }
            }.onFailure { errs.add("IG: ${it.message}") }
        }

        // 1) Identify whether pasted token is a Page Token or User Token & ALWAYS resolve a true Page Access Token
        if (!igOk) {
            val meInfo = inspectMetaMeNode(token)
            if (!meInfo.error.isNullOrBlank()) {
                errs.add(meInfo.error)
            } else if (meInfo.isPageToken) {
                // Pasted token IS already a Page Access Token!
                resolvedPageToken = token
                if (resolvedPageId.isNotEmpty() && resolvedPageId != meInfo.id) {
                    val targetCheck = exchangeUserTokenForPage(token, resolvedPageId)
                    if (targetCheck.isUserProfileId) {
                        errs.add("FB Page ID-তে আপনি Personal Profile ID ($resolvedPageId) দিয়েছেন, কিন্তু আপনার টোকেনটি '${meInfo.name}' পেজের। FB Page ID ঘরটি খালি রেখে Connect করুন।")
                    } else {
                        resolvedPageId = meInfo.id
                        resolvedPageName = meInfo.name
                    }
                } else {
                    resolvedPageId = meInfo.id
                    resolvedPageName = meInfo.name
                }
            } else {
                // Pasted token is a User Access Token (meInfo.id is Personal Profile ID!)
                if (resolvedPageId.isNotEmpty() && resolvedPageId == meInfo.id) {
                    errs.add("আপনি নিজের Personal Profile ID ($resolvedPageId) দিয়েছেন! Facebook Page ID দিন অথবা ঘরটি খালি রাখুন।")
                    resolvedPageId = ""
                } else {
                    val bundle = exchangeUserTokenForPage(token, resolvedPageId)
                    if (bundle.isUserProfileId) {
                        errs.add("আপনি Personal Profile ID ($resolvedPageId) দিয়েছেন — Facebook Page ID দিন! (${bundle.error.orEmpty()})")
                    } else if (bundle.pageId.isNotEmpty() && bundle.pageToken.isNotEmpty()) {
                        resolvedPageId = bundle.pageId
                        resolvedPageName = bundle.pageName
                        resolvedPageToken = bundle.pageToken
                    } else {
                        val (permOk, grantedPerms) = fetchMetaGrantedPermissions(token)
                        val missingPerms = listOf("pages_show_list", "pages_read_engagement", "pages_manage_posts")
                            .filter { it !in grantedPerms }
                        val who = if (meInfo.name.isNotEmpty()) " (${meInfo.name})" else ""
                        if (bundle.pageId.isNotEmpty() && bundle.pageToken.isEmpty()) {
                            errs.add("Token$who একটি User Token এবং '$resolvedPageId' Page-এর Page Access Token পাওয়া যায়নি। Graph API Explorer-এ 'User or Page' থেকে সরাসরি Page-টি সিলেক্ট করে Page Token জেনারেট করুন (Missing: ${missingPerms.joinToString(", ").ifBlank { "Page CREATE_CONTENT access" }})।")
                        } else if (permOk && missingPerms.isNotEmpty()) {
                            errs.add("User Token$who বৈধ, কিন্তু এই পারমিশনগুলো বাদ পড়েছে: ${missingPerms.joinToString(", ")}। Graph API Explorer-এ এগুলো add করে 'User or Page' থেকে Page সিলেক্ট করুন।")
                        } else {
                            errs.add("User Token$who বৈধ, কিন্তু কোনো Facebook Page Access Token পাওয়া যায়নি। Graph API Explorer-এ 'User or Page' ড্রপডাউনে গিয়ে আপনার Page নামটি সিলেক্ট করে টোকেন কপি করুন।")
                        }
                    }
                }
            }
        }

        // 2) Confirm resolvedPageToken really belongs to the Page & can read Page metadata
        val effectivePageToken = resolvedPageToken.ifEmpty { token }
        val encPageToken = Uri.encode(effectivePageToken)
        if (resolvedPageId.isNotEmpty() && resolvedPageToken.isNotEmpty()) {
            runCatching {
                val pReq = Request.Builder()
                    .url("https://graph.facebook.com/v21.0/$resolvedPageId?fields=id,name,category&access_token=$encPageToken")
                    .get()
                    .build()
                httpClient.newCall(pReq).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        val obj = json.parseToJsonElement(body).jsonObject
                        val cat = obj["category"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (cat.isEmpty()) {
                            errs.add("FB Page: '$resolvedPageId' কোনো Facebook Page নয় (Category নেই)।")
                        } else {
                            resolvedPageName = obj["name"]?.jsonPrimitive?.contentOrNull ?: resolvedPageName
                            val (permOk, granted) = fetchMetaGrantedPermissions(effectivePageToken)
                            if (permOk && granted.isNotEmpty() && "pages_manage_posts" !in granted) {
                                errs.add("FB Page ($resolvedPageName) পাওয়া গেছে, কিন্তু টোকেনে 'pages_manage_posts' পারমিশন নেই! Graph API Explorer-এ 'pages_manage_posts' ও 'pages_read_engagement' যোগ করে আবার Generate Access Token দিন।")
                            } else {
                                fbOk = true
                            }
                        }
                    } else {
                        errs.add("FB Page: ${extractMetaError(body) ?: "HTTP ${resp.code}"}")
                    }
                }
            }.onFailure { errs.add("FB: ${it.message}") }

            // Separately try auto-discovering linked Instagram Business account (non-fatal if IG is unlinked)
            if (fbOk && resolvedIgId.isEmpty()) {
                runCatching {
                    val igLinkReq = Request.Builder()
                        .url("https://graph.facebook.com/v21.0/$resolvedPageId?fields=instagram_business_account{id,username}&access_token=$encPageToken")
                        .get()
                        .build()
                    httpClient.newCall(igLinkReq).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val igObj = json.parseToJsonElement(resp.body?.string().orEmpty())
                                .jsonObject["instagram_business_account"]?.jsonObject
                            resolvedIgId = igObj?.get("id")?.jsonPrimitive?.contentOrNull.orEmpty()
                            resolvedIgUser = igObj?.get("username")?.jsonPrimitive?.contentOrNull.orEmpty()
                        }
                    }
                }
            }
        }

        // 3) Verify IG Business Account explicitly if ID present and not already verified via IG token
        if (resolvedIgId.isNotEmpty() && !igOk) {
            runCatching {
                val igReq = Request.Builder()
                    .url("https://graph.facebook.com/v21.0/$resolvedIgId?fields=id,username,followers_count&access_token=$encToken")
                    .get()
                    .build()
                httpClient.newCall(igReq).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        val obj = json.parseToJsonElement(body).jsonObject
                        resolvedIgUser = obj["username"]?.jsonPrimitive?.contentOrNull ?: resolvedIgUser
                        igOk = true
                    } else if (!fbOk) {
                        errs.add("IG: ${extractMetaError(body) ?: "HTTP ${resp.code}"}")
                    }
                }
            }.onFailure { if (!fbOk) errs.add("IG: ${it.message}") }
        }

        if (!fbOk && !igOk) {
            val errMsg = errs.joinToString(" | ").ifBlank {
                "Could not verify Meta Page ID or IG Business ID with this token."
            }
            _state.value = _state.value.copy(isVerifying = false, lastStatusNote = errMsg)
            return@withContext Result.failure(IllegalStateException(errMsg))
        }

        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_META_TOKEN, token)
            .putString(KEY_FB_PAGE_TOKEN, if (fbOk) resolvedPageToken else "")
            .putString(KEY_FB_PAGE_ID, if (fbOk) resolvedPageId else "")
            .putString(KEY_FB_PAGE_NAME, if (fbOk) resolvedPageName else "")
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
            .remove(KEY_FB_PAGE_TOKEN)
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

    suspend fun publishToFacebookPage(
        context: Context,
        message: String,
        imagePath: String? = null,
        videoPath: String? = null,
        videoTitle: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawToken = prefs.getString(KEY_META_TOKEN, "").orEmpty().trim()
        val savedPageToken = prefs.getString(KEY_FB_PAGE_TOKEN, "").orEmpty().trim()
        var activeToken = savedPageToken.ifEmpty { rawToken }
        var pageId = prefs.getString(KEY_FB_PAGE_ID, "").orEmpty().trim()
        var pageName = prefs.getString(KEY_FB_PAGE_NAME, pageId).orEmpty().ifBlank { pageId }
        if (activeToken.isEmpty() || pageId.isEmpty() || !prefs.getBoolean(KEY_FB_CONNECTED, false)) {
            return@withContext Result.failure(IllegalStateException("Facebook Page is not connected yet. Open Live Apps to connect."))
        }

        // Auto-heal legacy saved connections where a User Token or Personal Profile ID might have been saved
        if (savedPageToken.isEmpty()) {
            val meInfo = inspectMetaMeNode(activeToken)
            if (meInfo.isPageToken) {
                if (meInfo.id.isNotEmpty()) {
                    pageId = meInfo.id
                    pageName = meInfo.name.ifBlank { pageName }
                }
                prefs.edit()
                    .putString(KEY_FB_PAGE_TOKEN, activeToken)
                    .putString(KEY_FB_PAGE_ID, pageId)
                    .putString(KEY_FB_PAGE_NAME, pageName)
                    .apply()
            } else if (meInfo.error == null) {
                val bundle = exchangeUserTokenForPage(activeToken, if (pageId == meInfo.id) "" else pageId)
                if (bundle.pageId.isNotEmpty() && bundle.pageToken.isNotEmpty()) {
                    pageId = bundle.pageId
                    pageName = bundle.pageName.ifBlank { pageName }
                    activeToken = bundle.pageToken
                    prefs.edit()
                        .putString(KEY_FB_PAGE_TOKEN, activeToken)
                        .putString(KEY_FB_PAGE_ID, pageId)
                        .putString(KEY_FB_PAGE_NAME, pageName)
                        .apply()
                    refreshStatus(appCtx)
                } else if (bundle.isUserProfileId || pageId == meInfo.id) {
                    return@withContext Result.failure(
                        IllegalStateException(
                            "FB Publish failed: সেভ করা ID ($pageId) একটি Personal Profile ID, Facebook Page নয়! Meta Personal Profile-এ API পোস্ট বন্ধ করেছে — Live Apps-এ গিয়ে Disconnect করে Page সিলেক্ট করে Reconnect করুন।"
                        )
                    )
                }
            }
        }

        val cleanMsg = message.trim()
        val videoFile = videoPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 1024L }
        val imageFile = imagePath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }

        val (req, activeClient, isVideoUpload) = when {
            videoFile != null -> {
                val multipart = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("description", cleanMsg)
                    .apply {
                        if (videoTitle.isNotBlank()) addFormDataPart("title", videoTitle.take(120))
                    }
                    .addFormDataPart("access_token", activeToken)
                    .addFormDataPart(
                        "source",
                        videoFile.name.ifBlank { "zynex_video.mp4" },
                        videoFile.asRequestBody("video/mp4".toMediaType())
                    )
                    .build()
                Triple(
                    Request.Builder()
                        .url("https://graph-video.facebook.com/v21.0/$pageId/videos")
                        .post(multipart)
                        .build(),
                    videoUploadClient,
                    true
                )
            }
            imageFile != null -> {
                val imgMime = if (imageFile.extension.equals("jpg", true) || imageFile.extension.equals("jpeg", true)) {
                    "image/jpeg"
                } else {
                    "image/png"
                }
                val multipart = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("caption", cleanMsg)
                    .addFormDataPart("access_token", activeToken)
                    .addFormDataPart(
                        "source",
                        imageFile.name,
                        imageFile.asRequestBody(imgMime.toMediaType())
                    )
                    .build()
                Triple(
                    Request.Builder()
                        .url("https://graph.facebook.com/v21.0/$pageId/photos")
                        .post(multipart)
                        .build(),
                    httpClient,
                    false
                )
            }
            else -> {
                val form = FormBody.Builder()
                    .add("message", cleanMsg)
                    .add("access_token", activeToken)
                    .build()
                Triple(
                    Request.Builder()
                        .url("https://graph.facebook.com/v21.0/$pageId/feed")
                        .post(form)
                        .build(),
                    httpClient,
                    false
                )
            }
        }

        runCatching {
            activeClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = extractMetaError(body) ?: "HTTP ${resp.code}"
                    val diagHint = buildMetaPublishDiagnosticHint(err, rawToken, activeToken, pageId)
                    Result.failure<String>(IllegalStateException("FB ${if (isVideoUpload) "Video Upload" else "Publish"} failed: $err$diagHint"))
                } else {
                    val obj = json.parseToJsonElement(body).jsonObject
                    val postId = obj["post_id"]?.jsonPrimitive?.contentOrNull
                        ?: obj["id"]?.jsonPrimitive?.contentOrNull
                        ?: "ok"
                    val label = if (isVideoUpload) "Uploaded LIVE Video" else "Published LIVE"
                    val idKind = if (isVideoUpload) "Video ID" else "Post ID"
                    Result.success("$label to Facebook Page ($pageName)! $idKind: $postId")
                }
            }
        }.getOrElse { Result.failure(it) }
    }

    private fun buildMetaPublishDiagnosticHint(
        rawError: String,
        rawToken: String,
        activePostToken: String,
        pageId: String
    ): String {
        if (!rawError.contains("permission", true) && !rawError.contains("#200") && !rawError.contains("publish_actions", true)) {
            return ""
        }
        val postTokenInfo = inspectMetaMeNode(activePostToken)
        if (!postTokenInfo.isPageToken && postTokenInfo.error == null) {
            return " — [আসল কারণ: আপনার টোকেনটি 'User Token', Page Access Token নয়! Live Apps-এ Disconnect করে Graph API Explorer-এ 'User or Page' ড্রপডাউন থেকে আপনার Page সিলেক্ট করে Page Token দিন]"
        }
        if (postTokenInfo.isPageToken && postTokenInfo.id.isNotEmpty() && postTokenInfo.id != pageId) {
            return " — [আসল কারণ: এই Page Token-টি '${postTokenInfo.name}' (${postTokenInfo.id}) পেজের, '$pageId' পেজের নয়! FB Page ID খালি রেখে Reconnect করুন]"
        }
        val (_, granted) = fetchMetaGrantedPermissions(rawToken.ifEmpty { activePostToken })
        val missing = listOf("pages_manage_posts", "pages_read_engagement").filter { it !in granted }
        if (granted.isNotEmpty() && missing.isNotEmpty()) {
            return " — [আসল কারণ: টোকেনে ${missing.joinToString(" + ")} পারমিশন missing আছে!]"
        }
        return " — [আসল কারণ: Meta App-এ পেজটির Full Content/Admin রোল অথবা Graph API Explorer-এ 'User or Page' থেকে ওই পেজের জন্য নতুন Page Token + 'pages_manage_posts' + 'pages_read_engagement' দরকার]"
    }

    suspend fun fetchInstagramRecentActivity(context: Context): Result<String> = withContext(Dispatchers.IO) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val token = prefs.getString(KEY_META_TOKEN, "").orEmpty().trim()
        val igId = prefs.getString(KEY_IG_USER_ID, "").orEmpty().trim()
        val igUser = prefs.getString(KEY_IG_USERNAME, "").orEmpty()
        if (token.isEmpty() || igId.isEmpty() || !prefs.getBoolean(KEY_IG_CONNECTED, false)) {
            return@withContext Result.failure(IllegalStateException("Instagram Business Graph API not connected yet."))
        }
        val encToken = Uri.encode(token)
        val endpointUrl = if (token.startsWith("IG", ignoreCase = true)) {
            "https://graph.instagram.com/v21.0/me/media?fields=id,caption,like_count,comments_count&limit=4&access_token=$encToken"
        } else {
            "https://graph.facebook.com/v21.0/$igId/media?fields=id,caption,like_count,comments_count,comments.limit(3){id,username,text}&limit=4&access_token=$encToken"
        }
        val req = Request.Builder()
            .url(endpointUrl)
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

    // -------------------------------------------------------------------------
    // TikTok Control System (Open API v2 Verify + Direct Share / App Control)
    // -------------------------------------------------------------------------

    fun isTikTokInstalled(context: Context): Boolean {
        val pm = context.applicationContext.packageManager
        return listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill").any { pkg ->
            runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
        }
    }

    private fun resolveTikTokPackage(context: Context): String? {
        val pm = context.applicationContext.packageManager
        return listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill").firstOrNull { pkg ->
            runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
        }
    }

    suspend fun connectTikTok(
        context: Context,
        handleInput: String,
        accessTokenInput: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val cleanHandle = handleInput.trim().removePrefix("@").trim()
        val cleanToken = accessTokenInput.trim().removePrefix("Bearer ").trim()

        if (cleanToken.isEmpty() && cleanHandle.isEmpty()) {
            return@withContext Result.failure(
                IllegalArgumentException("Enter your TikTok @handle (for Direct Share control) or paste a TikTok Open API v2 Access Token.")
            )
        }

        _state.value = _state.value.copy(isVerifying = true, lastStatusNote = "Connecting TikTok control...")
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        // If user supplies an official TikTok Open API v2 token, verify live — never fake success!
        if (cleanToken.isNotEmpty()) {
            val req = Request.Builder()
                .url("https://open.tiktokapis.com/v2/user/info/?fields=open_id,display_name,username,follower_count")
                .header("Authorization", "Bearer $cleanToken")
                .get()
                .build()
            val verifyRes = runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val err = runCatching {
                            json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                        }.getOrNull() ?: "HTTP ${resp.code}"
                        return@use Result.failure<Triple<String, String, String>>(IllegalStateException("TikTok API error: $err"))
                    }
                    val user = json.parseToJsonElement(body).jsonObject["data"]?.jsonObject?.get("user")?.jsonObject
                    val dName = user?.get("display_name")?.jsonPrimitive?.contentOrNull.orEmpty()
                    val uName = user?.get("username")?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { cleanHandle }
                    val followers = user?.get("follower_count")?.jsonPrimitive?.contentOrNull.orEmpty()
                    Result.success(Triple(uName, dName, followers))
                }
            }.getOrElse { Result.failure(it) }

            if (verifyRes.isFailure) {
                val msg = verifyRes.exceptionOrNull()?.localizedMessage ?: "TikTok verification failed"
                _state.value = _state.value.copy(isVerifying = false, lastStatusNote = msg)
                return@withContext Result.failure(IllegalStateException(msg))
            }

            val (uName, dName, followers) = verifyRes.getOrThrow()
            prefs.edit()
                .putString(KEY_TIKTOK_TOKEN, cleanToken)
                .putString(KEY_TIKTOK_HANDLE, uName)
                .putString(KEY_TIKTOK_DISPLAY_NAME, dName)
                .putString(KEY_TIKTOK_FOLLOWERS, followers)
                .putBoolean(KEY_TIKTOK_CONNECTED, true)
                .apply()

            val summary = "TikTok API LIVE (@${uName.ifBlank { dName }}" +
                (if (followers.isNotBlank()) " • $followers followers" else "") + ")"
            refreshStatus(appCtx)
            _state.value = _state.value.copy(isVerifying = false, lastStatusNote = summary)
            return@withContext Result.success(summary)
        }

        // Honest Direct-Share Handle mode (no OAuth token required for 1-tap TikTok Share Sheet control)
        prefs.edit()
            .remove(KEY_TIKTOK_TOKEN)
            .putString(KEY_TIKTOK_HANDLE, cleanHandle)
            .putString(KEY_TIKTOK_DISPLAY_NAME, "@$cleanHandle")
            .putString(KEY_TIKTOK_FOLLOWERS, "")
            .putBoolean(KEY_TIKTOK_CONNECTED, true)
            .apply()

        val summary = "TikTok Direct-Share linked (@$cleanHandle). Note: No API token provided — posts open in TikTok app for final tap."
        refreshStatus(appCtx)
        _state.value = _state.value.copy(isVerifying = false, lastStatusNote = summary)
        Result.success(summary)
    }

    fun disconnectTikTok(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_TIKTOK_TOKEN)
            .remove(KEY_TIKTOK_HANDLE)
            .remove(KEY_TIKTOK_DISPLAY_NAME)
            .remove(KEY_TIKTOK_FOLLOWERS)
            .putBoolean(KEY_TIKTOK_CONNECTED, false)
            .apply()
        refreshStatus(context)
        _state.value = _state.value.copy(lastStatusNote = "TikTok control disconnected.")
    }

    fun openTikTokToPost(
        context: Context,
        caption: String = "",
        mediaPath: String? = null,
        mimeType: String = "video/mp4"
    ): String {
        val appCtx = context.applicationContext
        if (caption.isNotBlank()) {
            runCatching {
                val cm = appCtx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("TikTok Caption", caption))
            }
        }
        val ttPkg = resolveTikTokPackage(appCtx)
        if (!mediaPath.isNullOrBlank() && File(mediaPath).exists()) {
            val shared = ZoyaAgentModelEngine.shareMediaFile(
                context = appCtx,
                filePath = mediaPath,
                mimeType = mimeType,
                caption = caption,
                targetPackage = ttPkg
            )
            if (shared) {
                return if (ttPkg != null) "Opened in TikTok with media & copied caption." else "Opened Share Sheet with media & copied caption."
            }
        }
        if (ttPkg != null) {
            val launch = appCtx.packageManager.getLaunchIntentForPackage(ttPkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (launch != null) {
                runCatching {
                    appCtx.startActivity(launch)
                    return "TikTok opened" + if (caption.isNotBlank()) " (caption copied to clipboard)." else "."
                }
            }
        }
        return runCatching {
            val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.tiktok.com/upload")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appCtx.startActivity(web)
            "TikTok web upload opened" + if (caption.isNotBlank()) " (caption copied)." else "."
        }.getOrDefault("TikTok app is not installed on this device.")
    }

    // -------------------------------------------------------------------------
    // Real Official Multi-Platform Video Uploads (YouTube Shorts, TikTok, IG)
    // -------------------------------------------------------------------------

    suspend fun uploadYouTubeShort(
        context: Context,
        videoPath: String,
        title: String,
        description: String,
        tags: List<String> = listOf("VeloxTouch", "Gaming", "Shorts")
    ): Result<String> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_YT_READY, false)) {
            return@withContext Result.failure(IllegalStateException("YouTube channel not connected. Connect Google OAuth in Live Apps first."))
        }
        val token = activeGoogleToken(appCtx)
        if (token.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("YouTube OAuth token missing or expired. Reconnect in Live Apps."))
        }
        val videoFile = File(videoPath)
        if (!videoFile.exists() || videoFile.length() < 2048L) {
            return@withContext Result.failure(IllegalArgumentException("Video MP4 file missing or invalid ($videoPath)."))
        }

        val cleanTitle = title.trim().ifBlank { "Velox Touch Gaming #Shorts" }.let {
            if (it.contains("#shorts", true)) it else "$it #Shorts"
        }.take(98)

        val metadataJson = JSONObject().apply {
            put("snippet", JSONObject().apply {
                put("title", cleanTitle)
                put("description", description.trim().take(4800))
                put("categoryId", "20") // Gaming
                put("tags", org.json.JSONArray(tags.take(12)))
            })
            put("status", JSONObject().apply {
                put("privacyStatus", "public")
                put("selfDeclaredMadeForKids", false)
            })
        }.toString()

        val initReq = Request.Builder()
            .url("https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status")
            .header("Authorization", "Bearer $token")
            .header("X-Upload-Content-Length", videoFile.length().toString())
            .header("X-Upload-Content-Type", "video/mp4")
            .post(metadataJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        runCatching {
            val uploadUrl = httpClient.newCall(initReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = extractGoogleApiError(body) ?: "HTTP ${resp.code}"
                    return@withContext Result.failure(IllegalStateException("YouTube upload init failed: $err"))
                }
                resp.header("Location")?.trim().orEmpty()
            }
            if (uploadUrl.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("YouTube did not return a resumable upload Location URL."))
            }

            val putReq = Request.Builder()
                .url(uploadUrl)
                .header("Authorization", "Bearer $token")
                .put(videoFile.asRequestBody("video/mp4".toMediaType()))
                .build()

            videoUploadClient.newCall(putReq).execute().use { upResp ->
                val upBody = upResp.body?.string().orEmpty()
                if (!upResp.isSuccessful) {
                    val err = extractGoogleApiError(upBody) ?: "HTTP ${upResp.code}"
                    Result.failure<String>(IllegalStateException("YouTube upload failed: $err"))
                } else {
                    val vidId = runCatching {
                        json.parseToJsonElement(upBody).jsonObject["id"]?.jsonPrimitive?.contentOrNull
                    }.getOrNull() ?: "ok"
                    Result.success("Uploaded LIVE to YouTube Shorts! Video ID: $vidId")
                }
            }
        }.getOrElse { Result.failure(it) }
    }

    suspend fun uploadTikTokVideo(
        context: Context,
        videoPath: String,
        caption: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val token = prefs.getString(KEY_TIKTOK_TOKEN, "").orEmpty().trim()
        if (!prefs.getBoolean(KEY_TIKTOK_CONNECTED, false)) {
            return@withContext Result.failure(IllegalStateException("TikTok not connected. Connect TikTok Open API v2 token in Live Apps."))
        }
        if (token.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("TikTok Direct-Share mode only (no Official Open API v2 token). Add API token in Live Apps or share manually.")
            )
        }
        val videoFile = File(videoPath)
        if (!videoFile.exists() || videoFile.length() < 2048L) {
            return@withContext Result.failure(IllegalArgumentException("TikTok MP4 file missing or invalid."))
        }

        val size = videoFile.length()
        val initJson = JSONObject().apply {
            put("post_info", JSONObject().apply {
                put("title", caption.trim().take(2100))
                put("privacy_level", "PUBLIC_TO_EVERYONE")
                put("disable_duet", false)
                put("disable_comment", false)
                put("disable_stitch", false)
            })
            put("source_info", JSONObject().apply {
                put("source", "FILE_UPLOAD")
                put("video_size", size)
                put("chunk_size", size)
                put("total_chunk_count", 1)
            })
        }.toString()

        val initReq = Request.Builder()
            .url("https://open.tiktokapis.com/v2/post/publish/video/init/")
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json; charset=UTF-8")
            .post(initJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        runCatching {
            val (publishId, uploadUrl) = httpClient.newCall(initReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = runCatching {
                        json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                    }.getOrNull() ?: "HTTP ${resp.code}"
                    return@withContext Result.failure(IllegalStateException("TikTok publish init failed: $err"))
                }
                val data = json.parseToJsonElement(body).jsonObject["data"]?.jsonObject
                val pId = data?.get("publish_id")?.jsonPrimitive?.contentOrNull.orEmpty()
                val uUrl = data?.get("upload_url")?.jsonPrimitive?.contentOrNull.orEmpty()
                pId to uUrl
            }

            if (uploadUrl.isBlank()) {
                return@withContext Result.failure(IllegalStateException("TikTok API did not return an upload_url."))
            }

            val putReq = Request.Builder()
                .url(uploadUrl)
                .header("Content-Type", "video/mp4")
                .header("Content-Range", "bytes 0-${size - 1}/$size")
                .put(videoFile.asRequestBody("video/mp4".toMediaType()))
                .build()

            videoUploadClient.newCall(putReq).execute().use { upResp ->
                if (!upResp.isSuccessful) {
                    Result.failure<String>(IllegalStateException("TikTok binary upload failed: HTTP ${upResp.code}"))
                } else {
                    Result.success("Uploaded LIVE to TikTok! Publish ID: ${publishId.ifBlank { "submitted" }}")
                }
            }
        }.getOrElse { Result.failure(it) }
    }

    suspend fun publishInstagramReel(
        context: Context,
        publicVideoUrl: String?,
        caption: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val token = prefs.getString(KEY_META_TOKEN, "").orEmpty().trim()
        val igId = prefs.getString(KEY_IG_USER_ID, "").orEmpty().trim()
        val igUser = prefs.getString(KEY_IG_USERNAME, "").orEmpty()
        if (!prefs.getBoolean(KEY_IG_CONNECTED, false) || token.isEmpty() || igId.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Instagram Business account not connected. Connect Meta Graph API in Live Apps."))
        }
        val safeUrl = publicVideoUrl?.trim().orEmpty()
        if (!safeUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext Result.failure(
                IllegalStateException("Instagram Graph API requires a publicly hosted HTTPS video_url for Reels upload. Use Direct Share for local MP4 files.")
            )
        }

        val hostBase = if (token.startsWith("IG", ignoreCase = true)) {
            "https://graph.instagram.com/v21.0"
        } else {
            "https://graph.facebook.com/v21.0"
        }

        val createForm = FormBody.Builder()
            .add("media_type", "REELS")
            .add("video_url", safeUrl)
            .add("caption", caption.trim().take(2100))
            .add("access_token", token)
            .build()

        runCatching {
            val containerId = httpClient.newCall(
                Request.Builder().url("$hostBase/$igId/media").post(createForm).build()
            ).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = extractMetaError(body) ?: "HTTP ${resp.code}"
                    return@withContext Result.failure(IllegalStateException("IG container failed: $err"))
                }
                json.parseToJsonElement(body).jsonObject["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
            }
            if (containerId.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("IG did not return a container ID."))
            }

            val publishForm = FormBody.Builder()
                .add("creation_id", containerId)
                .add("access_token", token)
                .build()
            httpClient.newCall(
                Request.Builder().url("$hostBase/$igId/media_publish").post(publishForm).build()
            ).execute().use { pubResp ->
                val pubBody = pubResp.body?.string().orEmpty()
                if (!pubResp.isSuccessful) {
                    val err = extractMetaError(pubBody) ?: "HTTP ${pubResp.code}"
                    Result.failure<String>(IllegalStateException("IG Reel publish failed: $err"))
                } else {
                    val mediaId = json.parseToJsonElement(pubBody).jsonObject["id"]?.jsonPrimitive?.contentOrNull ?: containerId
                    Result.success("Published LIVE Reel to Instagram (@$igUser)! Media ID: $mediaId")
                }
            }
        }.getOrElse { Result.failure(it) }
    }

    data class MultiPlatformLiveAnalytics(
        val fetchedAtMs: Long,
        val facebookStatus: String,
        val youtubeStatus: String,
        val instagramStatus: String,
        val tiktokStatus: String
    )

    suspend fun fetchMultiPlatformLiveAnalytics(context: Context): MultiPlatformLiveAnalytics = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val snap = _state.value

        val fbStatus = if (!snap.fbConnected) {
            "Not Connected — Connect Facebook Page in Live Apps"
        } else {
            val pageToken = prefs.getString(KEY_FB_PAGE_TOKEN, "").orEmpty().ifBlank { snap.metaAccessToken }
            val pageId = snap.fbPageId
            runCatching {
                val req = Request.Builder()
                    .url("https://graph.facebook.com/v21.0/$pageId?fields=name,followers_count,fan_count&access_token=${Uri.encode(pageToken)}")
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        val obj = json.parseToJsonElement(body).jsonObject
                        val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: snap.fbPageName
                        val followers = obj["followers_count"]?.jsonPrimitive?.contentOrNull
                            ?: obj["fan_count"]?.jsonPrimitive?.contentOrNull
                            ?: "available in Insights"
                        "$name • Followers: $followers"
                    } else {
                        "FB API: ${extractMetaError(body) ?: "HTTP ${resp.code}"}"
                    }
                }
            }.getOrElse { "FB error: ${it.localizedMessage ?: "network"}" }
        }

        val ytStatus = if (!snap.youtubeReady) {
            "Not Connected — Connect YouTube OAuth in Live Apps"
        } else {
            fetchYouTubeLiveSnapshot(appCtx).getOrElse { it.localizedMessage ?: "YouTube API error" }
        }

        val igStatus = if (!snap.igConnected) {
            "Not Connected — Connect Instagram Business in Live Apps"
        } else {
            fetchInstagramRecentActivity(appCtx).getOrElse { it.localizedMessage ?: "Instagram API error" }
        }

        val ttStatus = when {
            !snap.tiktokConnected -> "Not Connected — Link TikTok in Live Apps"
            snap.tiktokHasToken -> "@${snap.tiktokHandle} (Open API v2 Active)" +
                if (snap.tiktokFollowerCount.isNotBlank()) " • Followers: ${snap.tiktokFollowerCount}" else ""
            else -> "@${snap.tiktokHandle} (Direct-Share Only — add API v2 token for live metrics & auto-upload)"
        }

        MultiPlatformLiveAnalytics(
            fetchedAtMs = System.currentTimeMillis(),
            facebookStatus = fbStatus,
            youtubeStatus = ytStatus,
            instagramStatus = igStatus,
            tiktokStatus = ttStatus
        )
    }

    private fun extractGoogleApiError(body: String): String? = runCatching {
        json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
    }.getOrNull()

    private fun extractMetaError(body: String): String? = runCatching {
        json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
    }.getOrNull()
}
