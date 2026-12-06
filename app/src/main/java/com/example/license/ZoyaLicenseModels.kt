package com.example.license

data class ZoyaDeviceIdentity(
    val fingerprint: String,
    val shortId: String,
    val deviceName: String,
    val osVersion: String,
    val appVersion: String,
    val appVersionCode: Int
)

data class ZoyaSubscriptionInfo(
    val planName: String = "Active License",
    val status: String = "active",
    val expiresAt: String? = null,
    val maxDevices: Int? = null,
    val activeDevices: Int? = null,
    val licenseKeyMasked: String? = null
)

data class ZoyaRemoteAnnouncement(
    val id: String,
    val title: String,
    val message: String,
    val category: String = "ANNOUNCEMENT",
    val createdAt: String? = null
)

data class ZoyaRemoteConfig(
    val aiServiceEnabled: Boolean = true,
    val maintenanceMode: Boolean = false,
    val maintenanceMessage: String? = null,
    val minAppVersionCode: Int? = null,
    val latestAppVersion: String? = null,
    val latestAppVersionCode: Int? = null,
    val updatePublished: Boolean = false,
    val updateTitle: String? = null,
    val updateNotes: String? = null,
    val updateUrl: String? = null,
    val updatePublishedAt: String? = null,
    val featureFlags: Map<String, Boolean> = emptyMap(),
    val announcements: List<ZoyaRemoteAnnouncement> = emptyList()
)

sealed interface ZoyaAccessMode {
    data class FullLicense(val state: ZoyaLicenseGateState.Unlocked) : ZoyaAccessMode
    data class FreeVoiceTrial(val remainingMs: Long) : ZoyaAccessMode
}

sealed interface ZoyaLicenseGateState {
    data object Checking : ZoyaLicenseGateState

    data class FreeVoiceTrial(
        val remainingMs: Long
    ) : ZoyaLicenseGateState

    data class NeedsActivation(
        val prefillEmail: String = "",
        val errorCode: String? = null,
        val errorMessage: String? = null
    ) : ZoyaLicenseGateState

    data class NetworkError(
        val message: String
    ) : ZoyaLicenseGateState

    data class Maintenance(
        val message: String,
        val userEmail: String,
        val subscription: ZoyaSubscriptionInfo?,
        val remoteConfig: ZoyaRemoteConfig
    ) : ZoyaLicenseGateState

    data class Unlocked(
        val userEmail: String,
        val subscription: ZoyaSubscriptionInfo,
        val remoteConfig: ZoyaRemoteConfig,
        val announcements: List<ZoyaRemoteAnnouncement>,
        val lastVerifiedAtMs: Long
    ) : ZoyaLicenseGateState
}
