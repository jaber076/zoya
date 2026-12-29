package com.example

import com.example.agents.AgentMemoryEntry
import com.example.agents.AgentTaskItem
import com.example.agents.AgentTaskStatus
import com.example.agents.DailyPostPackage
import com.example.agents.ZoyaAgentRoster
import com.example.agents.ZoyaAgentTeamManager
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DepartmentSystemTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun `six unique agents keep original names avatars voices and distinct departments`() {
        val agents = ZoyaAgentRoster.all
        assertEquals(6, agents.size)
        assertEquals(listOf("aruhi", "scout", "finn", "mimi", "kora", "bablu"), agents.map { it.id })
        assertEquals(listOf("Aruhi", "Scout", "Finn", "Mimi", "Kora", "Bablu"), agents.map { it.name })
        assertEquals(6, agents.map { it.voiceName }.distinct().size)
        assertEquals(6, agents.map { it.department }.distinct().size)
        assertEquals(6, agents.map { it.avatarRes }.distinct().size)

        assertTrue(ZoyaAgentRoster.ARUHI.department.contains("CEO", ignoreCase = true))
        assertTrue(ZoyaAgentRoster.SCOUT.department.contains("Research", ignoreCase = true))
        assertTrue(ZoyaAgentRoster.FINN.department.contains("Marketing", ignoreCase = true))
        assertTrue(ZoyaAgentRoster.MIMI.department.contains("Design", ignoreCase = true))
        assertTrue(ZoyaAgentRoster.KORA.department.contains("Video", ignoreCase = true))
        assertTrue(ZoyaAgentRoster.BABLU.department.contains("Business", ignoreCase = true))
    }

    @Test
    fun `departmental routing maps every specialty strictly to its rightful owner`() {
        assertEquals("scout", ZoyaAgentTeamManager.detectSpecialistForTopic("find trending research and competitor analysis")?.id)
        assertEquals("finn", ZoyaAgentTeamManager.detectSpecialistForTopic("write tiktok captions hashtags and facebook publishing schedule")?.id)
        assertEquals("mimi", ZoyaAgentTeamManager.detectSpecialistForTopic("create youtube thumbnail banner poster and brand logo")?.id)
        assertEquals("kora", ZoyaAgentTeamManager.detectSpecialistForTopic("generate ai video script with voiceover subtitles and scene cuts")?.id)
        assertEquals("bablu", ZoyaAgentTeamManager.detectSpecialistForTopic("check gmail whatsapp sponsor brand deal proposal for client")?.id)
        assertEquals("aruhi", ZoyaAgentTeamManager.detectSpecialistForTopic("approve workflow plan and report team progress")?.id)
    }

    @Test
    fun `addressed agent detection resolves names and specialist titles cleanly`() {
        assertEquals("aruhi", ZoyaAgentTeamManager.detectAddressedAgent("Aruhi check workflow")?.id)
        assertEquals("scout", ZoyaAgentTeamManager.detectAddressedAgent("Research Specialist find trends")?.id)
        assertEquals("finn", ZoyaAgentTeamManager.detectAddressedAgent("Finn schedule TikTok and IG")?.id)
        assertEquals("mimi", ZoyaAgentTeamManager.detectAddressedAgent("Creative Design make a poster")?.id)
        assertEquals("kora", ZoyaAgentTeamManager.detectAddressedAgent("Video Production export reel")?.id)
        assertEquals("bablu", ZoyaAgentTeamManager.detectAddressedAgent("Bablu reply on Gmail")?.id)
    }

    @Test
    fun `tracked task and memory serialization remain backward compatible`() {
        val legacyJson = """{"id":"t1","agentId":"finn","title":"Old Task","platform":"Facebook","output":"Done"}"""
        val decodedLegacy = json.decodeFromString<AgentTaskItem>(legacyJson)
        assertEquals("finn", decodedLegacy.agentId)
        assertEquals(AgentTaskStatus.COMPLETED, decodedLegacy.status)

        val fullTask = AgentTaskItem(
            agentId = "kora",
            department = ZoyaAgentRoster.KORA.department,
            ownerId = "kora",
            ownerName = "Kora",
            delegatedBy = "Aruhi",
            status = AgentTaskStatus.HANDED_OFF,
            title = "Video Cut",
            platform = "Video Production",
            output = "Subtitles & 9:16 export ready",
            handoffFrom = "Mimi",
            handoffTo = "Finn"
        )
        val encoded = json.encodeToString(fullTask)
        val roundTripped = json.decodeFromString<AgentTaskItem>(encoded)
        assertEquals("Kora", roundTripped.ownerName)
        assertEquals("Aruhi", roundTripped.delegatedBy)
        assertEquals(AgentTaskStatus.HANDED_OFF, roundTripped.status)

        val mem = AgentMemoryEntry(agentId = "scout", department = ZoyaAgentRoster.SCOUT.department, summary = "Found 3 viral hooks", status = "COMPLETED")
        val memDecoded = json.decodeFromString<AgentMemoryEntry>(json.encodeToString(mem))
        assertEquals("scout", memDecoded.agentId)
        assertTrue(DailyPostPackage(id = "p1", dateKey = "2026-12-28", slotLabel = "Morning", title = "T", hook = "H", thumbnailHeadline = "TH", thumbnailBadge = "B", script = "S", editNotes = "E", caption = "C", hashtags = "#ai").platforms.contains("TikTok"))
    }

    @Test
    fun `each agent has its exact specialized smart model and distinct capability badge`() {
        val agents = ZoyaAgentRoster.all
        assertEquals(6, agents.map { it.capabilityTag }.distinct().size)
        assertTrue(agents.all { it.primaryModelId.isNotBlank() && it.capabilitySummary.isNotBlank() })

        assertEquals("Gemini Flash", ZoyaAgentRoster.ARUHI.primaryModelLabel)
        assertEquals("CEO", ZoyaAgentRoster.ARUHI.capabilityTag)
        assertEquals("Gemini Deep Research", ZoyaAgentRoster.SCOUT.primaryModelLabel)
        assertEquals("Research", ZoyaAgentRoster.SCOUT.capabilityTag)
        assertEquals("Gemini Flash", ZoyaAgentRoster.FINN.primaryModelLabel)
        assertEquals("Marketing", ZoyaAgentRoster.FINN.capabilityTag)
        assertEquals("Gemini Flash", ZoyaAgentRoster.BABLU.primaryModelLabel)
        assertEquals("Business", ZoyaAgentRoster.BABLU.capabilityTag)
        assertEquals("FLUX.1 Schnell (Free)", ZoyaAgentRoster.MIMI.primaryModelLabel)
        assertEquals("Designer", ZoyaAgentRoster.MIMI.capabilityTag)
        assertEquals("Agnes Video 2.5 Flash", ZoyaAgentRoster.KORA.primaryModelLabel)
        assertEquals("Video", ZoyaAgentRoster.KORA.capabilityTag)
    }

    @Test
    fun `reels studio routes sheru bhai scripts to scout and 10s video production to kora`() {
        assertTrue(ZoyaAgentTeamManager.DEFAULT_REELS_NICHE.contains("Sheru Bhai", ignoreCase = true))
        assertTrue(ZoyaAgentTeamManager.DEFAULT_REELS_NICHE.contains("Koraadi", ignoreCase = true))
        assertEquals("scout", ZoyaAgentTeamManager.detectSpecialistForTopic("sheru bhai koraadi 10s script লেখো")?.id)
        assertEquals("kora", ZoyaAgentTeamManager.detectSpecialistForTopic("এই স্ক্রিপ্টে ১০ সেকেন্ডের রিলস ভিডিও বানাও")?.id)
    }
}
