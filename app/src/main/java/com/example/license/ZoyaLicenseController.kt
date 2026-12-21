package com.example.license

import android.content.Context
import android.content.Intent
import com.example.BuildConfig
import com.example.ZoyaForegroundService
import com.example.live.ZoyaState
import com.example.update.GitHubReleaseInfo
import com.example.update.GitHubUpdateChecker
import com.example.update.UpdateCheckResult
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Central server-authoritative controller for Zoya license verification, first-time
 * 10-minute free voice trial, device binding, Owner AI ON/OFF remote config,
 * maintenance mode, and owner announcements.
 */
object ZoyaLicenseController {

    private const val RESUME_REVERIFY_INTERVAL_MS = 30_000L
    private const val TRIAL_TICK_MS = 1_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val verifyMutex = Mutex()

    @Volatile
    private var initialized = false

    @Volatile
    private var lastVerifyAttemptMs = 0L

    private var trialTickerJob: Job? = null

    private lateinit var appContext: Context
    private lateinit var sessionManager: ZoyaSessionManager
    private lateinit var deviceManager: ZoyaDeviceManager
    private lateinit var trialManager: ZoyaFreeTrialManager
    private lateinit var apiClient: ZoyaLicenseApiClient

    private val _gateState = MutableStateFlow<ZoyaLicenseGateState>(ZoyaLicenseGateState.Checking)
    val gateState: StateFlow<ZoyaLicenseGateState> = _gateState.asStateFlow()

    private val _isActionBusy = MutableStateFlow(false)
    val isActionBusy: StateFlow<Boolean> = _isActionBusy.asStateFlow()

    private val _deviceShortId = MutableStateFlow("")
    val deviceShortId: StateFlow<String> = _deviceShortId.asStateFlow()

    private val _deviceFingerprint = MutableStateFlow("")
    val deviceFingerprint: StateFlow<String> = _deviceFingerprint.asStateFlow()

    private val _remainingTrialMs = MutableStateFlow(ZoyaFreeTrialManager.TOTAL_TRIAL_MS)
    val remainingTrialMs: StateFlow<Long> = _remainingTrialMs.asStateFlow()

    @Synchronized
    fun ensureInitialized(context: Context) {
        if (initialized) return
        appContext = context.applicationContext
        sessionManager = ZoyaSessionManager(appContext)
        deviceManager = ZoyaDeviceManager(appContext)
        trialManager = ZoyaFreeTrialManager(appContext)
        apiClient = ZoyaLicenseApiClient(sessionManager)
        val identity = deviceManager.getDeviceIdentity(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        _deviceShortId.value = identity.shortId
        _deviceFingerprint.value = identity.fingerprint
        _remainingTrialMs.value = trialManager.getRemainingMs()
        initialized = true
        startTrialVoiceTicker()
    }

    private fun startTrialVoiceTicker() {
        if (trialTickerJob?.isActive == true) return
        trialTickerJob = scope.launch {
            while (isActive) {
                delay(TRIAL_TICK_MS)
                val current = _gateState.value
                if (current is ZoyaLicenseGateState.FreeVoiceTrial) {
                    val voiceRunning = ZoyaForegroundService.activeService != null &&
                        !ZoyaForegroundService.isPausedFlow.value &&
                        ZoyaForegroundService.stateFlow.value != ZoyaState.IDLE
                    if (voiceRunning) {
                        val remaining = trialManager.addElapsedMs(TRIAL_TICK_MS)
                        _remainingTrialMs.value = remaining
                        if (remaining <= 0L) {
                            trialManager.flush()
                            stopZoyaServiceSafely()
                            _gateState.value = ZoyaLicenseGateState.NeedsActivation(
                                prefillEmail = sessionManager.getUserEmail(),
                                errorCode = "TRIAL_EXPIRED",
                                errorMessage = "Apnar 10 minute free voice trial shesh hoye geche. Zoya use korte License Key buy kore activate korun."
                            )
                        } else {
                            _gateState.value = ZoyaLicenseGateState.FreeVoiceTrial(remainingMs = remaining)
                        }
                    } else {
                        trialManager.flush()
                    }
                }
            }
        }
    }

    fun startLaunchVerification(context: Context) {
        ensureInitialized(context)
        scope.launch {
            verifySessionInternal(showCheckingState = true, force = true)
        }
    }

    fun refreshLiveStatus(context: Context, force: Boolean = false) {
        ensureInitialized(context)
        scope.launch {
            verifySessionInternal(showCheckingState = false, force = force)
        }
    }

    fun openLicenseActivation(context: Context, reason: String? = null) {
        ensureInitialized(context)
        trialManager.flush()
        stopZoyaServiceSafely()
        _gateState.value = ZoyaLicenseGateState.NeedsActivation(
            prefillEmail = sessionManager.getUserEmail(),
            errorCode = null,
            errorMessage = reason
        )
    }

    fun returnToFreeTrialIfAvailable(context: Context) {
        ensureInitialized(context)
        if (!sessionManager.hasStoredSession() && !trialManager.isTrialExpired()) {
            val remaining = trialManager.getRemainingMs()
            _remainingTrialMs.value = remaining
            _gateState.value = ZoyaLicenseGateState.FreeVoiceTrial(remainingMs = remaining)
        }
    }

    fun activate(
        context: Context,
        licenseKey: String,
        email: String
    ) {
        ensureInitialized(context)
        val integrity = com.example.security.ZoyaIntegrityGuard.verify(appContext)
        if (!integrity.isTrusted) {
            stopZoyaServiceSafely()
            _gateState.value = ZoyaLicenseGateState.NeedsActivation(
                prefillEmail = email.trim().lowercase(),
                errorCode = "TAMPER_DETECTED",
                errorMessage = integrity.reason ?: "Modified APK detected. Official Zoya app install korun."
            )
            return
        }
        val cleanKey = licenseKey.trim().uppercase()
        val cleanEmail = email.trim().lowercase()

        if (cleanKey.length < 4) {
            _gateState.value = ZoyaLicenseGateState.NeedsActivation(
                prefillEmail = cleanEmail,
                errorCode = "INVALID_KEY",
                errorMessage = "Please enter a valid license key."
            )
            return
        }
        if (cleanEmail.isBlank() || !cleanEmail.contains("@") || !cleanEmail.contains(".")) {
            _gateState.value = ZoyaLicenseGateState.NeedsActivation(
                prefillEmail = cleanEmail,
                errorCode = "INVALID_EMAIL",
                errorMessage = "Please enter the registered email address."
            )
            return
        }

        scope.launch {
            verifyMutex.withLock {
                _isActionBusy.value = true
                try {
                    val identity = deviceManager.getDeviceIdentity(
                        BuildConfig.VERSION_NAME,
                        BuildConfig.VERSION_CODE
                    )
                    when (val outcome = apiClient.activateLicense(cleanKey, cleanEmail, identity)) {
                        is LicenseApiOutcome.Activated -> {
                            sessionManager.saveSession(
                                sessionToken = outcome.sessionToken,
                                expiresAt = outcome.sessionExpiresAt,
                                email = outcome.userEmail,
                                licenseKey = cleanKey
                            )
                            lastVerifyAttemptMs = System.currentTimeMillis()
                            applyVerifiedState(
                                userEmail = outcome.userEmail,
                                subscription = outcome.subscription,
                                remoteConfig = outcome.remoteConfig,
                                announcements = outcome.announcements
                            )
                        }

                        is LicenseApiOutcome.Denied -> {
                            stopZoyaServiceSafely()
                            _gateState.value = ZoyaLicenseGateState.NeedsActivation(
                                prefillEmail = cleanEmail,
                                errorCode = outcome.code,
                                errorMessage = outcome.reason
                            )
                        }

                        is LicenseApiOutcome.NetworkError -> {
                            _gateState.value = ZoyaLicenseGateState.NeedsActivation(
                                prefillEmail = cleanEmail,
                                errorCode = "NETWORK_ERROR",
                                errorMessage = outcome.message
                            )
                        }

                        is LicenseApiOutcome.Verified -> Unit
                    }
                } finally {
                    _isActionBusy.value = false
                }
            }
        }
    }

    fun switchToActivationScreen(context: Context) {
        openLicenseActivation(context, reason = null)
    }

    fun logout(context: Context) {
        ensureInitialized(context)
        scope.launch {
            verifyMutex.withLock {
                _isActionBusy.value = true
                try {
                    stopZoyaServiceSafely()
                    apiClient.logout()
                    sessionManager.clearSession(preserveEmail = true)
                    _gateState.value = ZoyaLicenseGateState.NeedsActivation(
                        prefillEmail = sessionManager.getUserEmail(),
                        errorCode = null,
                        errorMessage = null
                    )
                } finally {
                    _isActionBusy.value = false
                }
            }
        }
    }

    fun isLicensedFullAccess(): Boolean {
        return _gateState.value is ZoyaLicenseGateState.Unlocked
    }

    fun isFreeTrialActive(): Boolean {
        val current = _gateState.value
        return current is ZoyaLicenseGateState.FreeVoiceTrial && current.remainingMs > 0L
    }

    fun isAiCurrentlyAllowed(): Boolean {
        if (initialized && !com.example.security.ZoyaIntegrityGuard.isReleaseIntegrityValid(appContext)) {
            return false
        }
        return when (val current = _gateState.value) {
            is ZoyaLicenseGateState.Unlocked ->
                current.remoteConfig.aiServiceEnabled && !current.remoteConfig.maintenanceMode
            is ZoyaLicenseGateState.FreeVoiceTrial ->
                current.remainingMs > 0L && (!initialized || !trialManager.isTrialExpired())
            else -> false
        }
    }

    fun canReturnToFreeTrial(): Boolean {
        if (!initialized) return false
        if (!com.example.security.ZoyaIntegrityGuard.isReleaseIntegrityValid(appContext)) return false
        return !sessionManager.hasStoredSession() && !trialManager.isTrialExpired()
    }

    private suspend fun verifySessionInternal(showCheckingState: Boolean, force: Boolean) {
        verifyMutex.withLock {
            val integrity = com.example.security.ZoyaIntegrityGuard.verify(appContext)
            if (!integrity.isTrusted) {
                stopZoyaServiceSafely()
                _gateState.value = ZoyaLicenseGateState.NeedsActivation(
                    prefillEmail = sessionManager.getUserEmail(),
                    errorCode = "TAMPER_DETECTED",
                    errorMessage = integrity.reason ?: "Modified APK detected. Official Zoya app install korun."
                )
                return
            }
            if (!sessionManager.hasStoredSession()) {
                val remaining = trialManager.getRemainingMs()
                _remainingTrialMs.value = remaining
                val current = _gateState.value

                if (!trialManager.isTrialExpired()) {
                    // First-time user with remaining free voice trial -> allow Voice-only trial
                    // unless they explicitly opened the Activation screen.
                    if (current !is ZoyaLicenseGateState.NeedsActivation) {
                        _gateState.value = ZoyaLicenseGateState.FreeVoiceTrial(remainingMs = remaining)
                    }
                } else {
                    stopZoyaServiceSafely()
                    if (current !is ZoyaLicenseGateState.NeedsActivation) {
                        _gateState.value = ZoyaLicenseGateState.NeedsActivation(
                            prefillEmail = sessionManager.getUserEmail(),
                            errorCode = "TRIAL_EXPIRED",
                            errorMessage = "Apnar 10 minute free voice trial shesh hoye geche. License Key buy kore activate korun."
                        )
                    }
                }
                return
            }

            val now = System.currentTimeMillis()
            val alreadyUnlocked = _gateState.value is ZoyaLicenseGateState.Unlocked
            if (!force && alreadyUnlocked && (now - lastVerifyAttemptMs) < RESUME_REVERIFY_INTERVAL_MS) {
                return
            }

            if (showCheckingState) {
                _gateState.value = ZoyaLicenseGateState.Checking
            }
            _isActionBusy.value = true
            try {
                lastVerifyAttemptMs = now
                val identity = deviceManager.getDeviceIdentity(
                    BuildConfig.VERSION_NAME,
                    BuildConfig.VERSION_CODE
                )

                when (val outcome = apiClient.verifyLicense(identity)) {
                    is LicenseApiOutcome.Verified -> {
                        val resolvedEmail = outcome.userEmail ?: sessionManager.getUserEmail()
                        applyVerifiedState(
                            userEmail = resolvedEmail,
                            subscription = outcome.subscription,
                            remoteConfig = outcome.remoteConfig,
                            announcements = outcome.announcements
                        )
                    }

                    is LicenseApiOutcome.Denied -> {
                        stopZoyaServiceSafely()
                        if (outcome.shouldClearSession) {
                            sessionManager.clearSession(preserveEmail = true)
                        }
                        _gateState.value = ZoyaLicenseGateState.NeedsActivation(
                            prefillEmail = sessionManager.getUserEmail(),
                            errorCode = outcome.code,
                            errorMessage = outcome.reason
                        )
                    }

                    is LicenseApiOutcome.NetworkError -> {
                        // Never unlock licensed access from local state on cold launch.
                        if (_gateState.value !is ZoyaLicenseGateState.Unlocked) {
                            stopZoyaServiceSafely()
                            _gateState.value = ZoyaLicenseGateState.NetworkError(outcome.message)
                        }
                    }

                    is LicenseApiOutcome.Activated -> Unit
                }
            } finally {
                _isActionBusy.value = false
            }
        }
    }

    private fun applyVerifiedState(
        userEmail: String,
        subscription: ZoyaSubscriptionInfo,
        remoteConfig: ZoyaRemoteConfig,
        announcements: List<ZoyaRemoteAnnouncement>
    ) {
        if (remoteConfig.maintenanceMode) {
            stopZoyaServiceSafely()
            _gateState.value = ZoyaLicenseGateState.Maintenance(
                message = remoteConfig.maintenanceMessage?.takeIf { it.isNotBlank() }
                    ?: "Zoya is currently under scheduled maintenance by the owner. Please check back shortly.",
                userEmail = userEmail,
                subscription = subscription,
                remoteConfig = remoteConfig
            )
            return
        }

        if (!remoteConfig.aiServiceEnabled) {
            stopZoyaServiceSafely()
        }

        val dismissedIds = getDismissedAnnouncementIds()
        val visibleAnnouncements = announcements.filterNot { it.id in dismissedIds }

        _gateState.value = ZoyaLicenseGateState.Unlocked(
            userEmail = userEmail,
            subscription = subscription,
            remoteConfig = remoteConfig,
            announcements = visibleAnnouncements,
            lastVerifiedAtMs = System.currentTimeMillis()
        )
    }

    fun dismissAnnouncement(context: Context, announcementId: String) {
        ensureInitialized(context)
        if (announcementId.isBlank()) return
        val prefs = appContext.getSharedPreferences(NOTIF_PREFS_NAME, Context.MODE_PRIVATE)
        val updated = getDismissedAnnouncementIds().toMutableSet().apply {
            add(announcementId)
        }
        prefs.edit().putStringSet(KEY_DISMISSED_IDS, updated).apply()

        val current = _gateState.value
        if (current is ZoyaLicenseGateState.Unlocked) {
            _gateState.value = current.copy(
                announcements = current.announcements.filterNot { it.id == announcementId }
            )
        }
    }

    fun clearAllAnnouncements(context: Context) {
        ensureInitialized(context)
        val current = _gateState.value
        if (current is ZoyaLicenseGateState.Unlocked) {
            val prefs = appContext.getSharedPreferences(NOTIF_PREFS_NAME, Context.MODE_PRIVATE)
            val updated = getDismissedAnnouncementIds().toMutableSet().apply {
                addAll(current.announcements.map { it.id })
            }
            prefs.edit().putStringSet(KEY_DISMISSED_IDS, updated).apply()
            _gateState.value = current.copy(announcements = emptyList())
        }
    }

    private fun getDismissedAnnouncementIds(): Set<String> {
        if (!initialized) return emptySet()
        val prefs = appContext.getSharedPreferences(NOTIF_PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_DISMISSED_IDS, emptySet())?.toSet() ?: emptySet()
    }

    suspend fun checkPublishedUpdate(context: Context): UpdateCheckResult = withContext(Dispatchers.IO) {
        ensureInitialized(context)
        val cachedUnlockedConfig = (_gateState.value as? ZoyaLicenseGateState.Unlocked)?.remoteConfig
        val fetchedResult = apiClient.fetchRemoteConfigResult()
        val remoteConfig = fetchedResult.getOrNull() ?: cachedUnlockedConfig

        if (remoteConfig != null) {
            val initialEval = evaluateRemoteUpdate(remoteConfig)
            if (initialEval is UpdateCheckResult.Success && initialEval.release.isUpdateAvailable) {
                val safeRemoteUrl = remoteConfig.updateUrl?.takeIf { GitHubUpdateChecker.isSafeHttpsUrl(it) }
                val resolvedApkUrl = safeRemoteUrl
                    ?: GitHubUpdateChecker.findApkDownloadUrlForTag(initialEval.release.tagName)
                        ?.takeIf { GitHubUpdateChecker.isSafeHttpsUrl(it) }
                return@withContext UpdateCheckResult.Success(
                    initialEval.release.copy(
                        apkDownloadUrl = resolvedApkUrl,
                        htmlUrl = resolvedApkUrl ?: GitHubUpdateChecker.REPO_RELEASES_URL
                    )
                )
            }
        }

        // Seamless fallback to GitHub releases so in-app updates work even if owner panel is offline or unset
        val githubResult = GitHubUpdateChecker.checkForUpdate(BuildConfig.VERSION_NAME)
        when {
            githubResult is UpdateCheckResult.Success -> githubResult
            remoteConfig != null -> UpdateCheckResult.NoReleases(GitHubUpdateChecker.REPO_RELEASES_URL)
            githubResult is UpdateCheckResult.NoReleases -> githubResult
            else -> UpdateCheckResult.Error(
                message = "Update server er sathe connect kora jayni. Internet check kore abar try koro.",
                repoUrl = GitHubUpdateChecker.REPO_RELEASES_URL
            )
        }
    }

    fun evaluateRemoteUpdate(remoteConfig: ZoyaRemoteConfig): UpdateCheckResult {
        val isMandatory = (remoteConfig.minAppVersionCode ?: 0) > BuildConfig.VERSION_CODE
        if (!remoteConfig.updatePublished && !isMandatory) {
            return UpdateCheckResult.NoReleases(ZoyaLicenseApiClient.DEFAULT_BASE_URL)
        }

        val rawVersion = remoteConfig.latestAppVersion?.trim().orEmpty()
        val hasNewerCode = (remoteConfig.latestAppVersionCode ?: 0) > BuildConfig.VERSION_CODE
        val hasNewerName = rawVersion.isNotBlank() &&
            GitHubUpdateChecker.isNewerVersion(remote = rawVersion, current = BuildConfig.VERSION_NAME)

        if (!hasNewerCode && !hasNewerName && !isMandatory) {
            return UpdateCheckResult.NoReleases(ZoyaLicenseApiClient.DEFAULT_BASE_URL)
        }

        val displayTag = when {
            rawVersion.isBlank() -> "v${BuildConfig.VERSION_NAME}"
            rawVersion.startsWith("v", ignoreCase = true) -> rawVersion
            else -> "v$rawVersion"
        }
        val title = remoteConfig.updateTitle?.takeIf { it.isNotBlank() } ?: "Zoya $displayTag"
        val notes = remoteConfig.updateNotes?.takeIf { it.isNotBlank() }
            ?: if (isMandatory) {
                "Ei version ta mandatory update. Notun security o stability fix pete ekhoni update koro."
            } else {
                "Owner panel theke notun update publish kora hoyeche."
            }
        val safeUrl = remoteConfig.updateUrl?.takeIf { GitHubUpdateChecker.isSafeHttpsUrl(it) }

        return UpdateCheckResult.Success(
            GitHubReleaseInfo(
                tagName = displayTag,
                title = title,
                releaseNotes = notes,
                htmlUrl = safeUrl ?: GitHubUpdateChecker.REPO_RELEASES_URL,
                apkDownloadUrl = safeUrl,
                publishedDate = remoteConfig.updatePublishedAt?.take(10),
                isUpdateAvailable = true,
                isMandatory = isMandatory,
                source = "Owner Panel"
            )
        )
    }

    private fun stopZoyaServiceSafely() {
        if (!initialized) return
        runCatching {
            if (ZoyaForegroundService.activeService != null) {
                appContext.stopService(Intent(appContext, ZoyaForegroundService::class.java))
            }
        }
    }

    private const val NOTIF_PREFS_NAME = "ZoyaPrefs"
    private const val KEY_DISMISSED_IDS = "dismissed_announcement_ids"
}
