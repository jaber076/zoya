package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.agents.KoraVideoComposer
import com.example.velox.VeloxCampaignVideoItem
import com.example.velox.VeloxControlMode
import com.example.velox.VeloxPlatformPublishState
import com.example.velox.VeloxTouchCampaignManager
import com.example.velox.VeloxTouchCatalog
import com.example.velox.VeloxVideoCategory
import com.example.velox.VeloxVoiceGender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VeloxTouchCampaignTest {

    private fun sampleValidItem(
        id: String = "vx_1_test",
        category: VeloxVideoCategory = VeloxVideoCategory.CINEMATIC_GAMING_AD,
        title: String = "Velox Touch Tactical FPS Showcase",
        script: String = "Lag chhara pro level control chan? Velox Touch Tactical Gaming Engine ব্যবহার করুন — Live FPS, RAM ও CPU মনিটরিং সহ।"
    ): VeloxCampaignVideoItem = VeloxCampaignVideoItem(
        id = id,
        dateKey = "2026-12-30",
        indexInDay = category.index,
        category = category,
        scheduledSlotLabel = category.defaultSlot,
        title = title,
        topicHook = "Boost tactical touch accuracy with Velox Touch",
        script = script,
        sceneCaptions = listOf("Velox Touch Engine", "Live FPS & CPU", "Download Official App"),
        voiceLanguage = "Banglish",
        voiceGender = VeloxVoiceGender.MALE,
        width = 1080,
        height = 1920,
        durationSec = 14f,
        hasAudioTrack = true,
        platformStates = listOf(
            VeloxPlatformPublishState("TikTok", title, "Desc TT", "TikTok unique gaming hook!", "#veloxtouch"),
            VeloxPlatformPublishState("Facebook Reels", title, "Desc FB", "Facebook Reels pro guide!", "#VeloxTouch"),
            VeloxPlatformPublishState("Instagram Reels", title, "Desc IG", "IG Reels sensitivity setup!", "#veloxtouch"),
            VeloxPlatformPublishState("YouTube Shorts", "$title #Shorts", "Desc YT", "YT Shorts tactical walkthrough #Shorts", "#Shorts")
        )
    )

    @Test
    fun `daily campaign defines ten distinct video categories and thirteen verified features`() {
        val categories = VeloxVideoCategory.entries
        assertEquals(10, categories.size)
        assertEquals((1..10).toList(), categories.map { it.index })
        assertEquals(10, categories.map { it.title }.distinct().size)
        assertEquals(10, categories.map { it.defaultSlot }.distinct().size)

        val features = VeloxTouchCatalog.VERIFIED_FEATURES
        assertEquals(13, features.size)
        assertTrue(features.any { it.name == "Custom Trigger Settings" })
        assertTrue(features.any { it.name == "Sensitivity & DPI Studio" })
        assertTrue(features.any { it.name == "Shizuku Integration" && it.deviceDependent })
        assertTrue(features.any { it.name == "Refresh Rate Lock" && it.deviceDependent })
        assertTrue(features.any { it.name == "Resolution ও DPI Changer" && it.deviceDependent })
    }

    @Test
    fun `official download url validation rejects fake placeholders and accepts valid https links`() {
        assertFalse(VeloxTouchCampaignManager.isValidOfficialDownloadUrl(""))
        assertFalse(VeloxTouchCampaignManager.isValidOfficialDownloadUrl("https://example.com/velox"))
        assertFalse(VeloxTouchCampaignManager.isValidOfficialDownloadUrl("https://placeholder.app/download"))
        assertFalse(VeloxTouchCampaignManager.isValidOfficialDownloadUrl("not-a-url"))

        assertTrue(
            VeloxTouchCampaignManager.isValidOfficialDownloadUrl(
                "https://play.google.com/store/apps/details?id=com.veloxtouch.engine"
            )
        )
    }

    @Test
    fun `quality control validates 1080x1920 mp4 brand non-duplication overclaims and official link`() {
        val validMp4 = KoraVideoComposer.Mp4Inspection(
            valid = true,
            hasVideoTrack = true,
            hasAudioTrack = true,
            width = 1080,
            height = 1920,
            durationSec = 14f
        )
        val validUrl = "https://play.google.com/store/apps/details?id=com.veloxtouch.engine"
        val cleanItem = sampleValidItem()

        val passQc = VeloxTouchCampaignManager.evaluateQualityControl(
            candidate = cleanItem,
            existingItems = emptyList(),
            officialDownloadUrl = validUrl,
            mp4InspectionOverride = validMp4
        )
        assertTrue(passQc.passedAll)
        assertTrue(passQc.issues.isEmpty())

        // Missing Velox Touch brand fails QC
        val missingBrandQc = VeloxTouchCampaignManager.evaluateQualityControl(
            candidate = cleanItem.copy(
                title = "Generic FPS Booster",
                topicHook = "Boost speed",
                script = "Use this booster app for smoother gaming frames and sensitivity setup."
            ),
            existingItems = emptyList(),
            officialDownloadUrl = validUrl,
            mp4InspectionOverride = validMp4
        )
        assertFalse(missingBrandQc.brandConsistencyOk)
        assertFalse(missingBrandQc.coreProductionPassed)

        // Universal hardware overclaim fails Feature Accuracy QC
        val overclaimQc = VeloxTouchCampaignManager.evaluateQualityControl(
            candidate = cleanItem.copy(
                script = "Velox Touch 100% সব ফোনে 120 FPS lock করেই ছাড়বে গ্যারান্টি।"
            ),
            existingItems = emptyList(),
            officialDownloadUrl = validUrl,
            mp4InspectionOverride = validMp4
        )
        assertFalse(overclaimQc.featureAccuracyOk)
        assertFalse(overclaimQc.coreProductionPassed)

        // Duplicate same-day category fails Zero Duplicate QC
        val dupQc = VeloxTouchCampaignManager.evaluateQualityControl(
            candidate = cleanItem.copy(id = "vx_1_dup"),
            existingItems = listOf(cleanItem),
            officialDownloadUrl = validUrl,
            mp4InspectionOverride = validMp4
        )
        assertFalse(dupQc.noDuplicateOk)
        assertFalse(dupQc.coreProductionPassed)

        // Missing download URL flags downloadLinkOk = false cleanly without faking URL
        val missingLinkQc = VeloxTouchCampaignManager.evaluateQualityControl(
            candidate = cleanItem,
            existingItems = emptyList(),
            officialDownloadUrl = "",
            mp4InspectionOverride = validMp4
        )
        assertTrue(missingLinkQc.coreProductionPassed)
        assertFalse(missingLinkQc.downloadLinkOk)
    }

    @Test
    fun `owner control mode persists across manager calls`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        VeloxTouchCampaignManager.ensureLoaded(context)

        VeloxTouchCampaignManager.setControlMode(context, VeloxControlMode.MANUAL)
        assertEquals(VeloxControlMode.MANUAL, VeloxTouchCampaignManager.controlMode.value)

        VeloxTouchCampaignManager.setControlMode(context, VeloxControlMode.AUTO)
        assertEquals(VeloxControlMode.AUTO, VeloxTouchCampaignManager.controlMode.value)

        VeloxTouchCampaignManager.setControlMode(context, VeloxControlMode.APPROVAL)
        assertEquals(VeloxControlMode.APPROVAL, VeloxTouchCampaignManager.controlMode.value)
    }
}
