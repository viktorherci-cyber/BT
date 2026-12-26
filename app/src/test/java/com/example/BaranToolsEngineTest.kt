package com.example

import com.example.data.BaranSessionEngine
import com.example.data.DetectionZoneGeometry
import com.example.data.NormalizedRect
import com.example.data.ReportParser
import com.example.data.ReportStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BaranToolsEngineTest {

    @Test
    fun parseRealReports_acceptsValidAndBlocksSpam() {
        val r1 = ReportParser.parseLine("Viktor_Baran[38]: помогите, меня убивают")
        assertNotNull(r1.report)
        assertEquals("Viktor_Baran", r1.report?.nick)
        assertEquals(38, r1.report?.playerId)

        val prefixed = ReportParser.parseLine("[12:40:12] [РЕПОРТ] Alex_Miller[125]: застрял")
        assertNotNull(prefixed.report)
        assertEquals(125, prefixed.report?.playerId)

        // Must strictly block VIP chat, Elite VIP, AntiCheat-Warning, <ADM>, Grnd_Bot, Admin replies, and system tags
        val spamSamples = listOf(
            "14:15 [Elite VIP] Milf_Sosicka[67]: Богдан жир",
            "14:15 [Elite VIP] Mike_Zenterro[337]: ПРОДАМ ТОНИ ФЕРНЮСОНА",
            "14:15 [VIP] Sergey_Revenge[114]: Кому нужен лицензия на оружие ждем вас в здании правительства",
            "14:14 [Elite VIP] Vlad_Pravishin[39]: ПРОДАМ МАКЛАРЕН МОГНУ ЦЕНА ДОГОВОРНАЯ ТЕЛ 387 078",
            "14:14 [Elite VIP] TELOXRANITEL[143]: ПРОДАМ БМВ М5 Ф90 КАК АСКО НА БЕЛЫХ СТРАБАХ ФТ 3-5",
            "14:15 [Античит-Warning] Vadya_Delistroy[386]: Пакеты",
            "14:15 [Античит-Warning] Lev_Holmanskih[246]: Пакеты",
            "14:14 [Античит-Warning] ENOTSKAYA[248]: Пакеты",
            "14:14 <ADM> (3) Draco_BlackStyle[115]: бля тулс не туда наал юоже",
            "14:14 <ADM> (6) Grnd_Bot[162]: >>> Xzz_Xzczxz(432) - ДМ: 5 киллов за 5 мин",
            "[VIP] Alex_Rich[12]: куплю авто",
            "[ВИП] Player_Test[4]: привет всем",
            "[AC] AntiCheat[0]: подозрение на чит",
            "Античит: игрок кикнут за speedhack",
            "Администратор Ivan_Admin[5] ответил Viktor_Baran[38]: иду",
            "[A] Admin_Top[1]: выдаю наказание",
            "[FAM] Bro_Test[22]: го на капт",
            "[ORG] Boss[9]: строй у базы",
            "[GOLD] Rich_Guy[88]: продам дом",
            "/ans 38 привет",
            "/spoff",
            "Администратор Nick[2] -> Player[9]: приятной игры"
        )
        spamSamples.forEach { sample ->
            val outcome = ReportParser.parseLine(sample)
            assertNull("Expected blocked: $sample", outcome.report)
            assertTrue("Expected filtered flag: $sample", outcome.isFilteredOut)
        }
    }

    @Test
    fun defaultPresetsAreEmpty_andSoundsDisabled() {
        val engine = BaranSessionEngine()
        assertTrue(engine.state.value.settings.replyPresets.isEmpty())
        assertNull(engine.state.value.settings.activePreset)
        assertFalse(engine.state.value.settings.soundEnabled)
    }

    @Test
    fun followWithoutPreset_checksChatFirst_thenAutoSendsSpAndOpensPanel2() {
        val sent = mutableListOf<String>()
        var autoClicks = 0
        val engine = BaranSessionEngine(
            onCommandReadyForGame = { cmd, inject -> if (inject) sent += cmd },
            onRequestAutoClickChat = { autoClicks++ }
        )
        engine.updateSettings { it.copy(autoClickEnabled = true) }
        engine.ingestRawLine("Viktor_Baran[38]: помогите")

        // Chat is CLOSED -> must NOT send yet; must prompt "Открой чат" and trigger auto-clicker
        engine.followReport()
        assertTrue(sent.isEmpty())
        assertEquals("Открой чат", engine.state.value.chatPromptMessage)
        assertEquals(1, autoClicks)
        assertFalse(engine.state.value.panel2Visible)

        // Chat OPENS -> /sp 38 sent automatically & Panel 2 opens!
        engine.onChatInputOpened()
        assertEquals(listOf("/sp 38"), sent)
        assertTrue(engine.state.value.panel2Visible)
        assertEquals(38, engine.state.value.panel2Report?.playerId)
        assertNull(engine.state.value.chatPromptMessage)
    }

    @Test
    fun customPresetWithSpec_waitsForChat_sendsAns_thenAutoSendsSpOnReopen_andSpoffClosesPanel2() {
        val sent = mutableListOf<String>()
        val engine = BaranSessionEngine(
            onCommandReadyForGame = { cmd, inject -> if (inject) sent += cmd }
        )
        val preset = engine.addReplyPreset("Иду", "Уже иду на помощь!", enterSpec = true)
        assertNotNull(preset)

        engine.ingestRawLine("Alex_Miller[125]: дм")
        engine.followReport()
        // Chat is closed -> waits!
        assertTrue(sent.isEmpty())
        assertEquals("Открой чат", engine.state.value.chatPromptMessage)

        // First chat open -> /ans sent automatically
        engine.onChatInputOpened()
        assertEquals(listOf("/ans 125 Уже иду на помощь!"), sent)
        assertEquals(ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN, engine.state.value.primaryReport?.status)
        assertFalse(engine.state.value.panel2Visible)

        // Game closes chat after /ans
        engine.onChatInputClosed()
        assertFalse(engine.state.value.chatInputActive)

        // Second chat open -> /sp 125 sent automatically without tapping anything!
        engine.onChatInputOpened()
        assertEquals(listOf("/ans 125 Уже иду на помощь!", "/sp 125"), sent)
        assertTrue(engine.state.value.panel2Visible)

        // Game closes chat again; pressing /spoff while closed MUST wait for chat open!
        engine.onChatInputClosed()
        engine.triggerSpoff()
        assertEquals(2, sent.size)
        assertEquals("Открой чат", engine.state.value.chatPromptMessage)
        assertTrue(engine.state.value.panel2Visible)

        // Chat opens -> /spoff sent AND Panel 2 closes!
        engine.onChatInputOpened()
        assertEquals(listOf("/ans 125 Уже иду на помощь!", "/sp 125", "/spoff"), sent)
        assertFalse(engine.state.value.panel2Visible)
        assertNull(engine.state.value.panel2Report)
    }

    @Test
    fun slapAndSpawn_alsoWaitForChatOpen() {
        val sent = mutableListOf<String>()
        val engine = BaranSessionEngine(
            onCommandReadyForGame = { cmd, inject -> if (inject) sent += cmd }
        )
        engine.ingestRawLine("Player_Test[7]: помогите")
        engine.onChatInputOpened()
        engine.followReport()
        assertTrue(engine.state.value.panel2Visible)
        engine.onChatInputClosed()

        engine.triggerSlap()
        assertEquals(listOf("/sp 7"), sent) // blocked until chat opens!
        assertEquals("Открой чат", engine.state.value.chatPromptMessage)

        engine.onChatInputOpened()
        assertEquals(listOf("/sp 7", "/slap 7"), sent)
        assertTrue(engine.state.value.panel2Visible)

        engine.onChatInputClosed()
        engine.triggerSpawn()
        assertEquals(listOf("/sp 7", "/slap 7"), sent)
        engine.onChatInputOpened()
        assertEquals(listOf("/sp 7", "/slap 7", "/spawn 7"), sent)
    }

    @Test
    fun detectionZoneGeometry_preventsPanelOverlap() {
        val zone = NormalizedRect(left = 0.03f, top = 0.56f, width = 0.58f, height = 0.30f)
        val overlappingPanel = NormalizedRect(left = 0.10f, top = 0.60f, width = 0.40f, height = 0.20f)
        val result = DetectionZoneGeometry.clampOutsideZone(overlappingPanel, zone)
        assertTrue(result.wasRepositioned)
        assertFalse(DetectionZoneGeometry.overlaps(result.rect, zone))
    }
}
