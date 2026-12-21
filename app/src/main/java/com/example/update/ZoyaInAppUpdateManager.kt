package com.example.update

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import com.example.license.ZoyaLicenseController
import com.example.license.ZoyaRemoteConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.TimeUnit

sealed class InAppDownloadState {
    data object Idle : InAppDownloadState()
    data object Starting : InAppDownloadState()
    data class Downloading(
        val percent: Int,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long
    ) : InAppDownloadState()

    data class Downloaded(
        val displayFileName: String,
        val totalBytes: Long,
        val downloadId: Long
    ) : InAppDownloadState()

    data class Failed(val message: String) : InAppDownloadState()
}

/**
 * Centralized Google-Play-Policy-compliant In-App Update Manager:
 * - Checks Owner Panel remote config with automatic GitHub Releases fallback.
 * - Downloads APK updates inside the app using system DownloadManager with live progress,
 *   speed, cancel/retry, and strict HTTPS-only URL verification (zero REQUEST_INSTALL_PACKAGES
 *   or broad storage permissions required).
 * - Supports mandatory updates (`minAppVersionCode`), optional "Later" / "Skip Version",
 *   and auto-check cooldown persistence.
 */
object ZoyaInAppUpdateManager {
    private const val PREFS_NAME = "ZoyaPrefs"
    private const val KEY_LAST_CHECKED_MS = "in_app_update_last_checked_ms"
    private const val KEY_SKIPPED_VERSION = "in_app_update_skipped_version"
    private const val KEY_AUTO_CHECK_ENABLED = "in_app_update_auto_check"
    private const val KEY_ACTIVE_DOWNLOAD_ID = "in_app_update_active_download_id"
    private const val KEY_ACTIVE_DOWNLOAD_FILE = "in_app_update_active_download_file"
    private val AUTO_CHECK_COOLDOWN_MS = TimeUnit.HOURS.toMillis(6)

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var monitorJob: Job? = null
    private var checkJob: Job? = null

    private val _checkResultFlow = MutableStateFlow<UpdateCheckResult>(UpdateCheckResult.Idle)
    val checkResultFlow: StateFlow<UpdateCheckResult> = _checkResultFlow.asStateFlow()

    private val _downloadStateFlow = MutableStateFlow<InAppDownloadState>(InAppDownloadState.Idle)
    val downloadStateFlow: StateFlow<InAppDownloadState> = _downloadStateFlow.asStateFlow()

    private val _lastCheckedAtMsFlow = MutableStateFlow(0L)
    val lastCheckedAtMsFlow: StateFlow<Long> = _lastCheckedAtMsFlow.asStateFlow()

    private val _skippedVersionFlow = MutableStateFlow<String?>(null)
    val skippedVersionFlow: StateFlow<String?> = _skippedVersionFlow.asStateFlow()

    private val _autoCheckEnabledFlow = MutableStateFlow(true)
    val autoCheckEnabledFlow: StateFlow<Boolean> = _autoCheckEnabledFlow.asStateFlow()

    @Volatile
    private var initialized = false

    fun ensureInitialized(context: Context) {
        val appCtx = context.applicationContext
        if (initialized) return
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _lastCheckedAtMsFlow.value = prefs.getLong(KEY_LAST_CHECKED_MS, 0L)
        _skippedVersionFlow.value = prefs.getString(KEY_SKIPPED_VERSION, null)?.takeIf { it.isNotBlank() }
        _autoCheckEnabledFlow.value = prefs.getBoolean(KEY_AUTO_CHECK_ENABLED, true)
        initialized = true

        val savedDownloadId = prefs.getLong(KEY_ACTIVE_DOWNLOAD_ID, -1L)
        val savedFileName = prefs.getString(KEY_ACTIVE_DOWNLOAD_FILE, "Zoya_Update.apk") ?: "Zoya_Update.apk"
        if (savedDownloadId > 0L) {
            monitorDownloadProgress(appCtx, savedDownloadId, savedFileName)
        }
    }

    fun setAutoCheckEnabled(context: Context, enabled: Boolean) {
        ensureInitialized(context)
        _autoCheckEnabledFlow.value = enabled
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_CHECK_ENABLED, enabled)
            .apply()
    }

    fun skipVersion(context: Context, versionTag: String) {
        ensureInitialized(context)
        val clean = versionTag.trim().ifBlank { return }
        _skippedVersionFlow.value = clean
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SKIPPED_VERSION, clean)
            .apply()
    }

    fun isVersionSkipped(context: Context, versionTag: String): Boolean {
        ensureInitialized(context)
        val skipped = _skippedVersionFlow.value ?: return false
        return skipped.equals(versionTag.trim(), ignoreCase = true)
    }

    fun clearSkippedVersion(context: Context) {
        ensureInitialized(context)
        _skippedVersionFlow.value = null
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_SKIPPED_VERSION)
            .apply()
    }

    fun applyRemoteConfigUpdate(context: Context, remoteConfig: ZoyaRemoteConfig): UpdateCheckResult {
        ensureInitialized(context)
        val evaluated = ZoyaLicenseController.evaluateRemoteUpdate(remoteConfig)
        if (evaluated is UpdateCheckResult.Success && evaluated.release.isUpdateAvailable) {
            _checkResultFlow.value = evaluated
        } else if (_checkResultFlow.value !is UpdateCheckResult.Loading) {
            _checkResultFlow.value = evaluated
        }
        return evaluated
    }

    fun checkForUpdates(
        context: Context,
        manual: Boolean,
        onResult: ((UpdateCheckResult) -> Unit)? = null
    ) {
        ensureInitialized(context)
        val appCtx = context.applicationContext
        if (!manual && !_autoCheckEnabledFlow.value) return
        val now = System.currentTimeMillis()
        if (!manual && _lastCheckedAtMsFlow.value > 0L && (now - _lastCheckedAtMsFlow.value) < AUTO_CHECK_COOLDOWN_MS) {
            val existing = _checkResultFlow.value
            if (existing is UpdateCheckResult.Success && existing.release.isUpdateAvailable) {
                onResult?.invoke(existing)
            }
            return
        }

        if (checkJob?.isActive == true && !manual) return
        checkJob?.cancel()

        if (manual) {
            _checkResultFlow.value = UpdateCheckResult.Loading
        }
        checkJob = scope.launch {
            val res = ZoyaLicenseController.checkPublishedUpdate(appCtx)
            val checkedAt = System.currentTimeMillis()
            _lastCheckedAtMsFlow.value = checkedAt
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_LAST_CHECKED_MS, checkedAt)
                .apply()

            _checkResultFlow.value = res
            if (manual && res is UpdateCheckResult.Success && res.release.isUpdateAvailable) {
                // Manual check clears a prior skip so the user can always re-see the update
                clearSkippedVersion(appCtx)
            }
            withContext(Dispatchers.Main) {
                onResult?.invoke(res)
            }
        }
    }

    fun startInAppDownload(
        context: Context,
        release: GitHubReleaseInfo
    ) {
        ensureInitialized(context)
        val appCtx = context.applicationContext
        val downloadUrl = release.apkDownloadUrl?.trim().orEmpty()
        if (downloadUrl.isBlank()) {
            openSafeExternalUrl(appCtx, release.htmlUrl)
            return
        }
        if (!GitHubUpdateChecker.isSafeHttpsUrl(downloadUrl)) {
            _downloadStateFlow.value = InAppDownloadState.Failed(
                "Safe HTTPS download link paoa jayni. Release page khule try koro."
            )
            return
        }

        val fileName = buildSafeApkFileName(release.tagName)
        val dm = appCtx.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
        if (dm == null) {
            openSafeExternalUrl(appCtx, downloadUrl)
            return
        }

        try {
            cancelActiveDownload(appCtx)
            _downloadStateFlow.value = InAppDownloadState.Starting

            val request = DownloadManager.Request(Uri.parse(downloadUrl)).apply {
                setTitle("Zoya ${release.tagName} Update")
                setDescription("Downloading update package...")
                setMimeType("application/vnd.android.package-archive")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setAllowedOverMetered(true)
                setAllowedOverRoaming(true)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }

            val downloadId = dm.enqueue(request)
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_ACTIVE_DOWNLOAD_ID, downloadId)
                .putString(KEY_ACTIVE_DOWNLOAD_FILE, fileName)
                .apply()

            monitorDownloadProgress(appCtx, downloadId, fileName)
        } catch (e: Exception) {
            clearStoredDownloadId(appCtx)
            _downloadStateFlow.value = InAppDownloadState.Failed(
                "Download shuru korte parini: ${e.localizedMessage ?: "Browser diye try koro"}"
            )
        }
    }

    fun cancelActiveDownload(context: Context) {
        val appCtx = context.applicationContext
        monitorJob?.cancel()
        monitorJob = null
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val id = prefs.getLong(KEY_ACTIVE_DOWNLOAD_ID, -1L)
        if (id > 0L) {
            val dm = appCtx.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
            runCatching { dm?.remove(id) }
        }
        clearStoredDownloadId(appCtx)
        _downloadStateFlow.value = InAppDownloadState.Idle
    }

    fun resetDownloadState() {
        if (monitorJob?.isActive != true) {
            _downloadStateFlow.value = InAppDownloadState.Idle
        }
    }

    private fun clearStoredDownloadId(appCtx: Context) {
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_ACTIVE_DOWNLOAD_ID)
            .remove(KEY_ACTIVE_DOWNLOAD_FILE)
            .apply()
    }

    private fun monitorDownloadProgress(
        appCtx: Context,
        downloadId: Long,
        fileName: String
    ) {
        monitorJob?.cancel()
        monitorJob = scope.launch {
            val dm = appCtx.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return@launch
            var prevBytes = 0L
            var prevTimeMs = System.currentTimeMillis()
            var smoothedSpeed = 0L

            while (isActive) {
                val query = DownloadManager.Query().setFilterById(downloadId)
                val cursor = runCatching { dm.query(query) }.getOrNull()
                if (cursor == null || !cursor.moveToFirst()) {
                    cursor?.close()
                    clearStoredDownloadId(appCtx)
                    _downloadStateFlow.value = InAppDownloadState.Idle
                    return@launch
                }

                cursor.use { c ->
                    val statusIdx = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
                    val downloadedIdx = c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                    val totalIdx = c.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                    val reasonIdx = c.getColumnIndex(DownloadManager.COLUMN_REASON)

                    val status = if (statusIdx >= 0) c.getInt(statusIdx) else DownloadManager.STATUS_FAILED
                    val downloaded = if (downloadedIdx >= 0) c.getLong(downloadedIdx).coerceAtLeast(0L) else 0L
                    val total = if (totalIdx >= 0) c.getLong(totalIdx).coerceAtLeast(0L) else 0L
                    val reason = if (reasonIdx >= 0) c.getInt(reasonIdx) else 0

                    when (status) {
                        DownloadManager.STATUS_PENDING -> {
                            _downloadStateFlow.value = InAppDownloadState.Starting
                        }

                        DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PAUSED -> {
                            val now = System.currentTimeMillis()
                            val dtMs = (now - prevTimeMs).coerceAtLeast(1L)
                            val deltaBytes = (downloaded - prevBytes).coerceAtLeast(0L)
                            if (dtMs >= 250L) {
                                val instantSpeed = (deltaBytes * 1000L) / dtMs
                                smoothedSpeed = if (smoothedSpeed == 0L) instantSpeed else (smoothedSpeed * 6 + instantSpeed * 4) / 10
                                prevBytes = downloaded
                                prevTimeMs = now
                            }
                            val percent = if (total > 0L) {
                                ((downloaded * 100L) / total).toInt().coerceIn(0, 99)
                            } else {
                                0
                            }
                            _downloadStateFlow.value = InAppDownloadState.Downloading(
                                percent = percent,
                                downloadedBytes = downloaded,
                                totalBytes = total,
                                speedBytesPerSec = smoothedSpeed
                            )
                        }

                        DownloadManager.STATUS_SUCCESSFUL -> {
                            clearStoredDownloadId(appCtx)
                            _downloadStateFlow.value = InAppDownloadState.Downloaded(
                                displayFileName = fileName,
                                totalBytes = maxOf(total, downloaded),
                                downloadId = downloadId
                            )
                            return@launch
                        }

                        DownloadManager.STATUS_FAILED -> {
                            clearStoredDownloadId(appCtx)
                            val reasonMsg = when (reason) {
                                DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Phone e jayga kom ache. Storage free kore retry koro."
                                DownloadManager.ERROR_CANNOT_RESUME -> "Download resume hoyni. Abar try koro."
                                DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "Ei file already Downloads e ache."
                                else -> "Download complete hoyni. Internet check kore retry koro."
                            }
                            _downloadStateFlow.value = InAppDownloadState.Failed(reasonMsg)
                            return@launch
                        }
                    }
                }
                delay(350L)
            }
        }
    }

    fun openDownloadsApp(context: Context): Boolean {
        val intent = Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Phone-er Files / Downloads app khule APK install koro.", Toast.LENGTH_LONG).show()
            false
        } catch (_: Exception) {
            Toast.makeText(context, "Downloads folder khola jayni.", Toast.LENGTH_SHORT).show()
            false
        }
    }

    fun openSafeExternalUrl(context: Context, rawUrl: String?): Boolean {
        val candidate = rawUrl?.trim().orEmpty()
        if (!GitHubUpdateChecker.isSafeHttpsUrl(candidate)) {
            Toast.makeText(context, "Safe HTTPS link paoa jayni.", Toast.LENGTH_SHORT).show()
            return false
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(candidate)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Browser app paoa jayni.", Toast.LENGTH_SHORT).show()
            false
        } catch (_: Exception) {
            Toast.makeText(context, "Link khola jayni.", Toast.LENGTH_SHORT).show()
            false
        }
    }

    internal fun buildSafeApkFileName(versionTag: String): String {
        val cleaned = versionTag
            .trim()
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .replace(Regex("\\.{2,}"), ".")
            .trim('_', '.')
            .ifBlank { "latest" }
            .take(32)
        return "Zoya_$cleaned.apk"
    }

    internal fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        return if (mb >= 1.0) {
            String.format(Locale.US, "%.1f MB", mb)
        } else {
            String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
        }
    }

    internal fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "Calculating..."
        return "${formatBytes(bytesPerSec)}/s"
    }

    internal fun formatLastChecked(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (timestampMs <= 0L) return "Not checked yet"
        val diffMin = ((nowMs - timestampMs).coerceAtLeast(0L)) / 60_000L
        return when {
            diffMin < 1L -> "Just now"
            diffMin < 60L -> "${diffMin}m ago"
            diffMin < 1440L -> "${diffMin / 60L}h ago"
            else -> "${diffMin / 1440L}d ago"
        }
    }
}
