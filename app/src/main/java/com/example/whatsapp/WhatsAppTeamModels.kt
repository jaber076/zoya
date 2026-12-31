package com.example.whatsapp

import kotlinx.serialization.Serializable

@Serializable
enum class WhatsAppConnectionStatus(val label: String) {
    DISCONNECTED("Disconnected"),
    SANDBOX_CONFIGURED("Sandbox Ready"),
    LIVE_CONNECTED("Live Cloud API Connected"),
    ERROR("Connection Error")
}

@Serializable
enum class CoexistenceStatus(val label: String, val detail: String) {
    UNKNOWN("Not Checked", "Verify Meta number to check Business App + Cloud API Coexistence."),
    SUPPORTED("Coexistence Supported", "This number supports Meta WhatsApp Business App & Cloud API Coexistence."),
    SEPARATE_NUMBER_REQUIRED("Dedicated ZYNEX Number Recommended", "Coexistence is unavailable for this account; use a separate ZYNEX Business Number while keeping your personal WhatsApp untouched.")
}

@Serializable
data class WhatsAppCloudConfig(
    val businessDisplayNumber: String = "",
    val phoneNumberId: String = "",
    val wabaId: String = "",
    val authorizedOwnerPhone: String = "",
    val webhookRelayUrl: String = "",
    val metaAppId: String = "",
    val hasAccessToken: Boolean = false,
    val hasAppSecret: Boolean = false,
    val hasVerifyToken: Boolean = false,
    val coexistenceStatus: CoexistenceStatus = CoexistenceStatus.UNKNOWN,
    val connectionStatus: WhatsAppConnectionStatus = WhatsAppConnectionStatus.DISCONNECTED,
    val lastVerifiedName: String = "",
    val lastError: String = "",
    val lastCustomerWindowAtMs: Long = 0L,
    val lastMessageSendAtMs: Long = 0L
) {
    val isWithinCustomerServiceWindow: Boolean
        get() = lastCustomerWindowAtMs > 0L &&
            (System.currentTimeMillis() - lastCustomerWindowAtMs) < 24L * 60L * 60L * 1000L

    val hasCoreCredentials: Boolean
        get() = phoneNumberId.isNotBlank() &&
            authorizedOwnerPhone.isNotBlank() &&
            hasAccessToken
}

@Serializable
data class WhatsAppPersonalMemory(
    val ownerName: String = "Boss",
    val addressStyle: String = "Boss",
    val activeProjects: List<String> = listOf(
        "Velox Touch Gaming Booster & Tactical Gaming Engine",
        "ZYNEX AGENT Personal AI Team"
    ),
    val customInstructions: List<String> = listOf(
        "সব সময় বাস্তব ফলাফল রিপোর্ট করবে, কোনো কাজ সম্পন্ন না হলে মিথ্যা দাবি করবে না।"
    ),
    val ongoingWorkNotes: List<String> = emptyList(),
    val pastDecisions: List<String> = emptyList(),
    val agentTaskHighlights: List<String> = emptyList(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Serializable
enum class WhatsAppMessageDirection {
    INCOMING_BOSS,
    OUTGOING_AGENT,
    SYSTEM_NOTIFICATION
}

@Serializable
enum class WhatsAppMessageType {
    TEXT,
    VOICE_NOTE,
    TEMPLATE,
    SANDBOX_TEST
}

@Serializable
data class WhatsAppChatMessage(
    val id: String,
    val waMessageId: String = "",
    val direction: WhatsAppMessageDirection,
    val senderPhone: String = "",
    val activeAgentId: String = "aruhi",
    val activeAgentName: String = "Aruhi",
    val messageType: WhatsAppMessageType = WhatsAppMessageType.TEXT,
    val text: String,
    val transcriptText: String = "",
    val audioFilePath: String? = null,
    val deliveryStatus: String = "DELIVERED",
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
data class WhatsAppAgentActivityEntry(
    val id: String,
    val agentId: String,
    val agentName: String,
    val action: String,
    val status: String, // STARTED | IN_PROGRESS | COMPLETED | FAILED | SWITCHED | SECURITY
    val detail: String,
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
data class WhatsAppNotificationPrefs(
    val notifyOnStart: Boolean = true,
    val notifyOnProgress: Boolean = true,
    val notifyOnComplete: Boolean = true,
    val notifyOnFailure: Boolean = true,
    val voiceReplyEnabled: Boolean = true,
    val memoryEnabled: Boolean = true,
    val defaultTemplateName: String = "hello_world",
    val defaultTemplateLang: String = "en_US"
)

@Serializable
data class WhatsAppAuditLogEntry(
    val id: String,
    val category: String, // AUTH | WEBHOOK | TOKEN | POLICY | RATE_LIMIT | MEMORY | SEND
    val outcome: String, // ALLOW | BLOCK | VERIFIED | ERROR
    val message: String,
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
data class WhatsAppTestCaseResult(
    val key: String,
    val title: String,
    val passed: Boolean,
    val detail: String
)

@Serializable
data class WhatsAppVerificationReport(
    val runAtMs: Long = System.currentTimeMillis(),
    val results: List<WhatsAppTestCaseResult> = emptyList(),
    val productionReady: Boolean = false,
    val summary: String = "Not tested yet"
) {
    val passedCount: Int get() = results.count { it.passed }
    val totalCount: Int get() = results.size
}

@Serializable
enum class WasenderConnectionStatus(val label: String) {
    DISCONNECTED("Disconnected"),
    CONNECTING("Connecting"),
    NEED_SCAN("QR Scan Required"),
    NEED_PASSKEY("Passkey Approval Required"),
    CONNECTED("Connected"),
    ERROR("Connection Error")
}

@Serializable
data class WasenderApiConfig(
    val hasApiKey: Boolean = false,
    val webhookUrl: String = "",
    val hasWebhookSecret: Boolean = false,
    val connectionStatus: WasenderConnectionStatus = WasenderConnectionStatus.DISCONNECTED,
    val rawStatusLabel: String = "",
    val sessionPhone: String = "",
    val lastCheckedAtMs: Long = 0L,
    val lastError: String = ""
) {
    val isConnected: Boolean
        get() = connectionStatus == WasenderConnectionStatus.CONNECTED && hasApiKey
}

