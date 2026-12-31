package com.example.velox

import kotlinx.serialization.Serializable

@Serializable
enum class VeloxControlMode(val label: String, val description: String) {
    AUTO(
        "AUTO MODE",
        "Quality Check পাস করলে অনুমোদিত Official API প্ল্যাটফর্মে অটো-পাবলিশ করবে।"
    ),
    APPROVAL(
        "APPROVAL MODE",
        "ভিডিও ও Quality Check শেষে আপনার অনুমোদনের জন্য অপেক্ষা করবে।"
    ),
    MANUAL(
        "MANUAL MODE",
        "আপনার নির্দেশ ছাড়া কোনো অটো জেনারেশন বা পোস্ট করবে না।"
    )
}

@Serializable
enum class VeloxVoiceGender(val label: String, val geminiVoiceName: String) {
    FEMALE("Female (Kore)", "Kore"),
    MALE("Male (Fenrir)", "Fenrir")
}

@Serializable
enum class VeloxVideoCategory(
    val index: Int,
    val title: String,
    val defaultSlot: String,
    val targetSeconds: Int,
    val focusSummary: String
) {
    CINEMATIC_GAMING_AD(
        1,
        "Cinematic Gaming Advertisement",
        "08:00 AM",
        15,
        "High-intensity cinematic esports hook showcasing Velox Touch Tactical Engine"
    ),
    REALISTIC_GAMEPLAY_PROMO(
        2,
        "Realistic Gameplay Promotion",
        "09:30 AM",
        14,
        "Tactical HUD & smooth touch responsiveness paired with real/licensed gameplay"
    ),
    FEATURE_SHOWCASE(
        3,
        "Velox Touch Feature Showcase",
        "11:00 AM",
        16,
        "Overview of Game Mode, Crosshair Assistant & Tactical Engine tools"
    ),
    SENSITIVITY_DPI_TUTORIAL(
        4,
        "Sensitivity & DPI Tutorial",
        "12:30 PM",
        18,
        "Sensitivity & DPI Studio + Red Dot to Sniper Scope tuning step-by-step"
    ),
    CUSTOM_TRIGGER_TUTORIAL(
        5,
        "Custom Trigger Tutorial",
        "02:00 PM",
        18,
        "Custom Trigger Settings layout & fast-tap setup tutorial"
    ),
    SHIZUKU_SETUP_TUTORIAL(
        6,
        "Shizuku Setup Tutorial",
        "04:00 PM",
        20,
        "Safe Shizuku Integration & Resolution/DPI Changer workflow (device-dependent)"
    ),
    FPS_RAM_CPU_SHOWCASE(
        7,
        "FPS, RAM & CPU Monitoring Showcase",
        "05:30 PM",
        16,
        "Live FPS, RAM, CPU & Temperature Monitoring + RAM Cleaner demonstration"
    ),
    PRO_GAMING_TIPS(
        8,
        "Professional Gaming Tips",
        "07:00 PM",
        15,
        "Recoil consistency, scope sensitivity balance & heat-control pro habits"
    ),
    APP_INSTALL_SETUP_GUIDE(
        9,
        "App Installation & Setup Guide",
        "08:30 PM",
        18,
        "Official Download Link install + clean first-time Game Mode configuration"
    ),
    BRAND_ADVERTISEMENT(
        10,
        "Velox Touch Brand Advertisement",
        "10:00 PM",
        12,
        "Velox Touch Gaming Booster identity, Purple-Black-Cyan power CTA"
    )
}

data class VeloxVerifiedFeature(
    val name: String,
    val summary: String,
    val deviceDependent: Boolean = false
)

object VeloxTouchCatalog {
    const val BRAND_NAME = "Velox Touch"

    val VERIFIED_FEATURES: List<VeloxVerifiedFeature> = listOf(
        VeloxVerifiedFeature("Custom Trigger Settings", "Customizable touch trigger zones for fast tactical actions"),
        VeloxVerifiedFeature("Sensitivity & DPI Studio", "Scoped sensitivity & touch-scaling presets"),
        VeloxVerifiedFeature("Red Dot থেকে Sniper Scope Settings", "Separate optic tuning from Red Dot to 8x Sniper Scope"),
        VeloxVerifiedFeature("Refresh Rate Lock", "Supports higher display refresh rate where device hardware permits", deviceDependent = true),
        VeloxVerifiedFeature("Game Mode", "Distraction-free tactical gaming launch profile"),
        VeloxVerifiedFeature("Resolution ও DPI Changer", "Adjusts display density/resolution via supported system or Shizuku bridge", deviceDependent = true),
        VeloxVerifiedFeature("Live FPS Monitoring", "Real-time frame-rate overlay telemetry"),
        VeloxVerifiedFeature("RAM Monitoring", "Live memory usage inspection"),
        VeloxVerifiedFeature("CPU Monitoring", "Real-time processor load indicator"),
        VeloxVerifiedFeature("Temperature Monitoring", "Live device thermal readout to help avoid throttling"),
        VeloxVerifiedFeature("RAM Cleaner", "Clears background memory pressure before matches"),
        VeloxVerifiedFeature("Crosshair Assistant", "Customizable on-screen tactical crosshair overlay"),
        VeloxVerifiedFeature("Shizuku Integration", "Optional ADB-level bridge for advanced system tweaks on supported Android devices", deviceDependent = true)
    )

    val FEATURE_NAMES_TEXT: String = VERIFIED_FEATURES.joinToString("\n") { f ->
        if (f.deviceDependent) "- ${f.name} (Device/Shizuku dependent — never claim 100% universal on all phones)"
        else "- ${f.name}: ${f.summary}"
    }
}

@Serializable
enum class VeloxVideoStatus {
    GENERATING,
    QC_FAILED,
    AWAITING_APPROVAL,
    QUEUED,
    PUBLISHING,
    PUBLISHED,
    UPLOAD_FAILED
}

@Serializable
data class VeloxQualityChecklist(
    val videoIntegrityOk: Boolean = false,
    val audioQualityOk: Boolean = false,
    val subtitleAccuracyOk: Boolean = false,
    val brandConsistencyOk: Boolean = false,
    val featureAccuracyOk: Boolean = false,
    val noDuplicateOk: Boolean = false,
    val platformCompatibilityOk: Boolean = false,
    val downloadLinkOk: Boolean = false,
    val issues: List<String> = emptyList()
) {
    val coreProductionPassed: Boolean
        get() = videoIntegrityOk &&
            audioQualityOk &&
            subtitleAccuracyOk &&
            brandConsistencyOk &&
            featureAccuracyOk &&
            noDuplicateOk &&
            platformCompatibilityOk

    val passedAll: Boolean
        get() = coreProductionPassed && downloadLinkOk && issues.isEmpty()
}

@Serializable
data class VeloxPlatformPublishState(
    val platform: String, // "TikTok" | "Facebook Reels" | "Instagram Reels" | "YouTube Shorts"
    val title: String,
    val description: String,
    val caption: String,
    val hashtags: String,
    val status: String = "PENDING", // "PENDING" | "PUBLISHED" | "FAILED" | "UNSUPPORTED_LOCAL"
    val detail: String = ""
)

@Serializable
data class VeloxRealMediaAsset(
    val id: String,
    val path: String,
    val kind: String, // "SCREENSHOT" | "GAMEPLAY"
    val label: String,
    val addedAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class VeloxCampaignVideoItem(
    val id: String,
    val dateKey: String,
    val indexInDay: Int,
    val category: VeloxVideoCategory,
    val scheduledSlotLabel: String,
    val title: String,
    val topicHook: String,
    val script: String,
    val sceneCaptions: List<String> = emptyList(),
    val voiceLanguage: String = "Banglish",
    val voiceGender: VeloxVoiceGender = VeloxVoiceGender.MALE,
    val thumbnailPath: String? = null,
    val videoPath: String? = null,
    val modelUsed: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val durationSec: Float = 0f,
    val hasAudioTrack: Boolean = false,
    val usedRealAppMedia: Boolean = false,
    val scoutReasoning: String = "",
    val qc: VeloxQualityChecklist = VeloxQualityChecklist(),
    val platformStates: List<VeloxPlatformPublishState> = emptyList(),
    val status: VeloxVideoStatus = VeloxVideoStatus.GENERATING,
    val statusNote: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class VeloxDailyReport(
    val dateKey: String,
    val targetCount: Int = 10,
    val generatedCount: Int = 0,
    val completedCount: Int = 0,
    val awaitingApprovalCount: Int = 0,
    val publishedCount: Int = 0,
    val failedCount: Int = 0,
    val scoutTrendSummary: String = "",
    val aruhiQcSummary: String = "",
    val uploadSummary: String = "",
    val liveAnalyticsNote: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)
