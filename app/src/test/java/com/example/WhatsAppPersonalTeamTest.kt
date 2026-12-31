package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.agents.ZoyaAgentRoster
import com.example.agents.ZoyaAgentTeamManager
import com.example.whatsapp.WhatsAppCloudApiClient
import com.example.whatsapp.WhatsAppCloudConfig
import com.example.whatsapp.WhatsAppConnectionStatus
import com.example.whatsapp.WhatsAppMessageDirection
import com.example.whatsapp.WhatsAppNotificationPrefs
import com.example.whatsapp.WhatsAppPersonalMemory
import com.example.whatsapp.WhatsAppPersonalTeamManager
import com.example.whatsapp.WhatsAppSecureVault
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WhatsAppPersonalTeamTest {

    @Test
    fun `slash commands switch active agent and preserve inline prompts`() {
        val koraRoute = WhatsAppPersonalTeamManager.parseIncomingAgentCommand(
            "/kora একটি নতুন ভিডিও তৈরি করো",
            ZoyaAgentRoster.ARUHI.id
        )
        assertEquals(ZoyaAgentRoster.KORA.id, koraRoute.targetAgent.id)
        assertEquals("একটি নতুন ভিডিও তৈরি করো", koraRoute.cleanedPrompt)
        assertTrue(koraRoute.explicitSwitch)
        assertEquals("/kora", koraRoute.commandUsed)

        val aruhiOnly = WhatsAppPersonalTeamManager.parseIncomingAgentCommand(
            "/aruhi",
            ZoyaAgentRoster.KORA.id
        )
        assertEquals(ZoyaAgentRoster.ARUHI.id, aruhiOnly.targetAgent.id)
        assertEquals("", aruhiOnly.cleanedPrompt)
        assertTrue(aruhiOnly.explicitSwitch)

        val allIds = listOf("aruhi", "scout", "finn", "mimi", "kora", "bablu")
        allIds.forEach { id ->
            val route = WhatsAppPersonalTeamManager.parseIncomingAgentCommand("/$id check status", "aruhi")
            assertEquals(id, route.targetAgent.id)
            assertEquals("check status", route.cleanedPrompt)
        }
    }

    @Test
    fun `bengali and banglish direct addressing routes accurately while preserving fallback`() {
        val bnAruhi = WhatsAppPersonalTeamManager.parseIncomingAgentCommand(
            "আৰুহি, আজকে কী কাজ চলছে?",
            ZoyaAgentRoster.KORA.id
        )
        assertEquals(ZoyaAgentRoster.ARUHI.id, bnAruhi.targetAgent.id)
        assertTrue(bnAruhi.explicitSwitch)

        val scout = WhatsAppPersonalTeamManager.parseIncomingAgentCommand(
            "Scout, Velox Touch-এর জন্য আজকের ট্রেন্ডিং বিষয় খুঁজে দাও।",
            ZoyaAgentRoster.ARUHI.id
        )
        assertEquals(ZoyaAgentRoster.SCOUT.id, scout.targetAgent.id)

        val finn = WhatsAppPersonalTeamManager.parseIncomingAgentCommand(
            "Finn, Facebook-এর জন্য একটি পোস্ট তৈরি করো।",
            ZoyaAgentRoster.ARUHI.id
        )
        assertEquals(ZoyaAgentRoster.FINN.id, finn.targetAgent.id)

        val mimi = WhatsAppPersonalTeamManager.parseIncomingAgentCommand(
            "Mimi, Velox Touch-এর জন্য Thumbnail তৈরি করো।",
            ZoyaAgentRoster.ARUHI.id
        )
        assertEquals(ZoyaAgentRoster.MIMI.id, mimi.targetAgent.id)

        val bablu = WhatsAppPersonalTeamManager.parseIncomingAgentCommand(
            "Bablu, আজকের পারফরম্যান্স রিপোর্ট দাও।",
            ZoyaAgentRoster.ARUHI.id
        )
        assertEquals(ZoyaAgentRoster.BABLU.id, bablu.targetAgent.id)

        val followUp = WhatsAppPersonalTeamManager.parseIncomingAgentCommand(
            "এটার শর্ট ভার্সন দাও তো",
            ZoyaAgentRoster.KORA.id
        )
        assertEquals(ZoyaAgentRoster.KORA.id, followUp.targetAgent.id)
        assertFalse(followUp.explicitSwitch)
    }

    @Test
    fun `all six agents maintain distinct voice identities`() {
        assertEquals(6, ZoyaAgentRoster.all.size)
        val voices = ZoyaAgentRoster.all.map { it.voiceName }.distinct()
        assertEquals(6, voices.size)
        assertEquals("Aoede", ZoyaAgentRoster.ARUHI.voiceName)
        assertEquals("Kore", ZoyaAgentRoster.KORA.voiceName)
        assertEquals("Charon", ZoyaAgentRoster.BABLU.voiceName)
    }

    @Test
    fun `secure vault encrypts secrets and verifies meta hmac sha256 signatures`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        WhatsAppSecureVault.saveAccessToken(context, "EAAG_test_access_token_xyz")
        WhatsAppSecureVault.saveAppSecret(context, "meta_app_secret_987")
        WhatsAppSecureVault.saveVerifyToken(context, "zynex_verify_token_abc")

        assertEquals("EAAG_test_access_token_xyz", WhatsAppSecureVault.readAccessToken(context))
        assertEquals("meta_app_secret_987", WhatsAppSecureVault.readAppSecret(context))
        assertEquals("zynex_verify_token_abc", WhatsAppSecureVault.readVerifyToken(context))

        val payload = """{"object":"whatsapp_business_account","entry":[]}""".toByteArray(Charsets.UTF_8)
        val sig = WhatsAppSecureVault.computeMetaSignature256(payload, "meta_app_secret_987")
        assertTrue(WhatsAppSecureVault.verifyMetaSignature256(payload, sig, "meta_app_secret_987"))
        assertFalse(WhatsAppSecureVault.verifyMetaSignature256(payload, sig, "wrong_secret"))
        assertFalse(
            WhatsAppSecureVault.verifyMetaSignature256(
                """{"object":"tampered"}""".toByteArray(Charsets.UTF_8),
                sig,
                "meta_app_secret_987"
            )
        )
        assertFalse(WhatsAppSecureVault.verifyMetaSignature256(payload, "md5=1234", "meta_app_secret_987"))

        WhatsAppSecureVault.clearAllSecrets(context)
        assertEquals("", WhatsAppSecureVault.readAccessToken(context))
        assertEquals("", WhatsAppSecureVault.readAppSecret(context))
        assertEquals("", WhatsAppSecureVault.readVerifyToken(context))
    }

    @Test
    fun `owner allowlist and ssrf url validation protect against unauthorized access`() {
        assertTrue(WhatsAppSecureVault.isAuthorizedOwner("+8801711223344", "8801711223344"))
        assertTrue(WhatsAppSecureVault.isAuthorizedOwner("8801711223344", "+8801711223344"))
        assertFalse(WhatsAppSecureVault.isAuthorizedOwner("+8801999888777", "+8801711223344"))
        assertFalse(WhatsAppSecureVault.isAuthorizedOwner("123", "+8801711223344"))

        assertTrue(WhatsAppCloudApiClient.isSafePublicHttpsUrl("https://relay.zynex.example.org/wa/events"))
        assertFalse(WhatsAppCloudApiClient.isSafePublicHttpsUrl("http://relay.zynex.example.org/wa/events"))
        assertFalse(WhatsAppCloudApiClient.isSafePublicHttpsUrl("https://localhost:8443/hook"))
        assertFalse(WhatsAppCloudApiClient.isSafePublicHttpsUrl("https://127.0.0.1/hook"))
        assertFalse(WhatsAppCloudApiClient.isSafePublicHttpsUrl("https://169.254.169.254/latest/meta-data/"))
        assertFalse(WhatsAppCloudApiClient.isSafePublicHttpsUrl("https://192.168.1.10/hook"))
        assertFalse(WhatsAppCloudApiClient.isSafePublicHttpsUrl("https://10.0.0.5/hook"))

        val context: Context = ApplicationProvider.getApplicationContext()
        val unsafeSave = WhatsAppPersonalTeamManager.saveConfiguration(
            context = context,
            phoneNumberId = "1234567890",
            wabaId = "999888777",
            businessDisplayNumber = "+8801800000000",
            authorizedOwnerPhone = "+8801711223344",
            webhookRelayUrl = "https://127.0.0.1/internal",
            metaAppId = "112233",
            accessTokenInput = null,
            appSecretInput = null,
            verifyTokenInput = null
        )
        assertTrue(unsafeSave.isFailure)
    }

    @Test
    fun `webhook processing enforces hmac signature owner allowlist and deduplication`() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        WhatsAppPersonalTeamManager.clearConversationHistory(context)
        val saveRes = WhatsAppPersonalTeamManager.saveConfiguration(
            context = context,
            phoneNumberId = "555000111",
            wabaId = "555000222",
            businessDisplayNumber = "+8801800111222",
            authorizedOwnerPhone = "+8801711223344",
            webhookRelayUrl = "",
            metaAppId = "102030",
            accessTokenInput = "EAAG_dummy_token",
            appSecretInput = "hook_secret_555",
            verifyTokenInput = "verify_555"
        )
        assertTrue(saveRes.isSuccess)

        val validWebhookJson = """
            {
              "object": "whatsapp_business_account",
              "entry": [{
                "id": "555000222",
                "changes": [{
                  "field": "messages",
                  "value": {
                    "messages": [
                      {
                        "from": "8801999888777",
                        "id": "wamid.unauthorized_1",
                        "type": "text",
                        "text": { "body": "/kora hack test" }
                      },
                      {
                        "from": "8801711223344",
                        "id": "wamid.boss_switch_1",
                        "type": "text",
                        "text": { "body": "/kora" }
                      }
                    ]
                  }
                }]
              }]
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)

        // Invalid signature must be blocked
        val badSigRes = WhatsAppPersonalTeamManager.processIncomingMetaWebhook(
            context = context,
            rawBodyBytes = validWebhookJson,
            signatureHeader = "sha256=0000000000000000000000000000000000000000000000000000000000000000",
            sendLiveReply = false
        )
        assertTrue(badSigRes.isFailure)

        // Valid signature processes Boss's switch command and ignores unauthorized sender
        val validSig = WhatsAppSecureVault.computeMetaSignature256(validWebhookJson, "hook_secret_555")
        val okRes = WhatsAppPersonalTeamManager.processIncomingMetaWebhook(
            context = context,
            rawBodyBytes = validWebhookJson,
            signatureHeader = validSig,
            sendLiveReply = false
        )
        assertTrue(okRes.isSuccess)
        val replies = okRes.getOrThrow()
        assertEquals(1, replies.size)
        assertEquals(ZoyaAgentRoster.KORA.id, replies.first().activeAgentId)
        assertEquals(WhatsAppMessageDirection.OUTGOING_AGENT, replies.first().direction)

        // Replay of the exact same webhook must produce 0 replies due to deduplication
        val dupRes = WhatsAppPersonalTeamManager.processIncomingMetaWebhook(
            context = context,
            rawBodyBytes = validWebhookJson,
            signatureHeader = validSig,
            sendLiveReply = false
        )
        assertTrue(dupRes.isSuccess)
        assertEquals(0, dupRes.getOrThrow().size)
    }

    @Test
    fun `personal memory edits persist and clear resets custom entries`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        WhatsAppPersonalTeamManager.updatePersonalMemory(
            context,
            WhatsAppPersonalMemory(
                ownerName = "Boss",
                addressStyle = "Boss",
                activeProjects = listOf("Velox Touch", "ZYNEX AGENT"),
                customInstructions = listOf("Keep Bengali natural")
            )
        )
        assertEquals(2, WhatsAppPersonalTeamManager.personalMemory.value.activeProjects.size)
        assertEquals("Keep Bengali natural", WhatsAppPersonalTeamManager.personalMemory.value.customInstructions.first())

        WhatsAppPersonalTeamManager.clearPersonalMemory(context)
        assertTrue(WhatsAppPersonalTeamManager.personalMemory.value.activeProjects.isEmpty())
        assertTrue(WhatsAppPersonalTeamManager.personalMemory.value.customInstructions.isEmpty())
    }

    @Test
    fun `24h customer service window check blocks unsolicited session messages cleanly`() {
        val expiredCfg = WhatsAppCloudConfig(
            phoneNumberId = "123",
            authorizedOwnerPhone = "+8801711223344",
            hasAccessToken = true,
            lastCustomerWindowAtMs = System.currentTimeMillis() - (25L * 60L * 60L * 1000L)
        )
        assertFalse(expiredCfg.isWithinCustomerServiceWindow)

        val openCfg = expiredCfg.copy(
            lastCustomerWindowAtMs = System.currentTimeMillis() - (1L * 60L * 60L * 1000L)
        )
        assertTrue(openCfg.isWithinCustomerServiceWindow)
    }

    @Test
    fun `ten point verification suite never fakes production ready without verified live connection`() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        WhatsAppPersonalTeamManager.disconnectWhatsApp(context)
        WhatsAppPersonalTeamManager.updatePersonalMemory(context, WhatsAppPersonalMemory())
        WhatsAppPersonalTeamManager.updateNotificationPrefs(context, WhatsAppNotificationPrefs())

        val report = WhatsAppPersonalTeamManager.runTenPointVerificationSuite(context)
        assertEquals(10, report.results.size)
        assertEquals(10, report.totalCount)
        assertFalse(report.productionReady)
        assertEquals(WhatsAppConnectionStatus.DISCONNECTED, WhatsAppPersonalTeamManager.cloudConfig.value.connectionStatus)
    }

    @Test
    fun `agent team voice remains permanently unmuted even if prefs stored muted`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val prefs = context.getSharedPreferences("ZoyaAgentTeamPrefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("speaker_enabled", false).commit()

        ZoyaAgentTeamManager.ensureLoaded(context)
        assertTrue(ZoyaAgentTeamManager.speakerEnabled.value)
    }
}
