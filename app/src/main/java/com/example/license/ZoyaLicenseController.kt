package com.example.license

import android.content.Context
import android.content.Intent
import com.example.BuildConfig
import com.example.ZoyaForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Central server-authoritative controller for Zoya license verification, device binding,
 * Owner AI ON/OFF remote config, maintenance mode, and owner announcements.
 */
object ZoyaLicenseController {

    private const val RESUME_REVERIFY_INTERVAL_MS = 30_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val verifyMutex = Mutex()

    @Volatile
    private var initialized = false

    @Volatile
    private var lastVerifyAttemptMs = 0L

    private lateinit var appContext: Context
    private lateinit var sessionManager: ZoyaSessionManager
    private lateinit var deviceManager: ZoyaDeviceManager
    private lateinit var apiClient: ZoyaLicenseApiClient

    private val _gateState = MutableStateFlow<ZoyaLicenseGateState>(ZoyaLicenseGateState.Checking)
    val gateState: StateFlow<ZoyaLicenseGateState> = _gateState.asStateFlow()

    private val _isActionBusy = MutableStateFlow(false)
    val isActionBusy: StateFlow<Boolean> = _isActionBusy.asStateFlow()

    private val _deviceShortId = MutableStateFlow("")
    val deviceShortId: StateFlow<String> = _deviceShortId.asStateFlow()

    private val _deviceFingerprint = MutableStateFlow("")
    val deviceFingerprint: StateFlow<String> = _deviceFingerprint.asStateFlow()

    @Synchronized
    fun ensureInitialized(context: Context) {
        if (initialized) return
        appContext = context.applicationContext
        sessionManager = ZoyaSessionManager(appContext)
        deviceManager = ZoyaDeviceManager(appContext)
        apiClient = ZoyaLicenseApiClient(sessionManager)
        val identity = deviceManager.getDeviceIdentity(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        _deviceShortId.value = identity.shortId
        _deviceFingerprint.value = identity.fingerprint
        initialized = true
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

    fun activate(
        context: Context,
        licenseKey: String,
        email: String
    ) {
        ensureInitialized(context)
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
        ensureInitialized(context)
        stopZoyaServiceSafely()
        _gateState.value = ZoyaLicenseGateState.NeedsActivation(
            prefillEmail = sessionManager.getUserEmail()
        )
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

    fun isAiCurrentlyAllowed(): Boolean {
        val current = _gateState.value
        return current is ZoyaLicenseGateState.Unlocked &&
            current.remoteConfig.aiServiceEnabled &&
            !current.remoteConfig.maintenanceMode
    }

    private suspend fun verifySessionInternal(showCheckingState: Boolean, force: Boolean) {
        verifyMutex.withLock {
            if (!sessionManager.hasStoredSession()) {
                stopZoyaServiceSafely()
                val current = _gateState.value
                if (current !is ZoyaLicenseGateState.NeedsActivation) {
                    _gateState.value = ZoyaLicenseGateState.NeedsActivation(
                        prefillEmail = sessionManager.getUserEmail()
                    )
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
                        // Never unlock from local state on cold launch.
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

        _gateState.value = ZoyaLicenseGateState.Unlocked(
            userEmail = userEmail,
            subscription = subscription,
            remoteConfig = remoteConfig,
            announcements = announcements,
            lastVerifiedAtMs = System.currentTimeMillis()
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
}
