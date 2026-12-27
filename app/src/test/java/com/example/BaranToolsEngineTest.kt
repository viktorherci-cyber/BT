package com.example

import com.example.data.BaranSessionEngine
import com.example.data.CommandType
import com.example.data.DetectionZoneGeometry
import com.example.data.NormalizedRect
import com.example.data.PunishmentTemplate
import com.example.data.PunishmentType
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
    fun defaultsAreEmpty_andSoundsDisabled() {
        val engine = BaranSessionEngine()
        assertTrue(engine.state.value.settings.replyPresets.isEmpty())
        assertTrue(engine.state.value.settings.punishmentTemplates.isEmpty())
        assertNull(engine.state.value.settings.activePreset)
        assertFalse(engine.state.value.settings.soundEnabled)
    }

    @Test
    fun followReport_sendsAnsFirst_thenEntersSpecOnSecondTap() {
        val sent = mutableListOf<String>()
        var autoClicks = 0
        val engine = BaranSessionEngine(
            onCommandReadyForGame = { cmd, inject -> if (inject) sent += cmd },
            onRequestAutoClickChat = { autoClicks++ }
        )
        engine.updateSettings { it.copy(autoClickEnabled = true) }
        engine.addReplyPreset("Иду", "Уже иду на помощь!", enterSpec = true)
        engine.ingestRawLine("Viktor_Baran[38]: помогите")

        // Step 1: Pressing СЛЕДИТЬ sends /ans greeting first (NOT /sp yet!)
        engine.followReport()
        assertTrue(sent.isEmpty())
        assertEquals("Открой чат", engine.state.value.chatPromptMessage)
        assertEquals(1, autoClicks)

        // Chat opens -> /ans greeting is dispatched; status transitions to waiting for user to press "ЗАЙТИ В SPEC"
        engine.onChatInputOpened()
        assertEquals(
            listOf("/ans 38 Доброго времени, администрация работает по вашему обращению."),
            sent
        )
        assertEquals(ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN, engine.state.value.primaryReport?.status)
        assertFalse(engine.state.value.panel2Visible)
        assertTrue(engine.state.value.commandQueue.isEmpty())

        // Step 2: User closes chat and taps "ЗАЙТИ В SPEC" -> auto-clicker opens chat & sends /sp 38
        engine.onChatInputClosed()
        engine.enterSpecForReport()
        assertEquals(2, autoClicks)
        engine.onChatInputOpened()
        assertEquals(
            listOf(
                "/ans 38 Доброго времени, администрация работает по вашему обращению.",
                "/sp 38"
            ),
            sent
        )
        assertTrue(engine.state.value.panel2Visible)
        assertEquals(38, engine.state.value.activeSpecPlayerId)
    }

    @Test
    fun customReplyWithAndWithoutSpec_chainsCorrectly() {
        val sent = mutableListOf<String>()
        val engine = BaranSessionEngine(
            onCommandReadyForGame = { cmd, inject -> if (inject) sent += cmd }
        )
        val specPreset = engine.addReplyPreset("Иду", "Уже иду на помощь!", enterSpec = true)!!
        val noSpecPreset = engine.addReplyPreset("Форум", "Напишите жалобу на форум.", enterSpec = false)!!

        engine.ingestRawLine("Alex_Miller[125]: дм")
        engine.sendCustomReply(specPreset.id)
        assertTrue(sent.isEmpty())

        // 1st chat open -> /pm sent automatically
        engine.onChatInputOpened()
        assertEquals(listOf("/pm 125 Уже иду на помощь!"), sent)
        assertEquals(ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN, engine.state.value.primaryReport?.status)
        assertFalse(engine.state.value.panel2Visible)

        // 2nd chat open -> /sp 125 sent automatically
        engine.onChatInputClosed()
        engine.onChatInputOpened()
        assertEquals(listOf("/pm 125 Уже иду на помощь!", "/sp 125"), sent)
        assertTrue(engine.state.value.panel2Visible)

        // Preset WITHOUT spec -> sends /pm only and completes report
        engine.ingestRawLine("Ivan_One[77]: вопрос")
        val r2 = engine.state.value.queue.last()
        engine.onChatInputClosed()
        engine.sendCustomReply(noSpecPreset.id, r2.queueId)
        engine.onChatInputOpened()
        assertEquals("/pm 77 Напишите жалобу на форум.", sent.last())
        assertEquals(ReportStatus.COMPLETED, engine.state.value.queue.last().status)
    }

    @Test
    fun extractOwnPlayerId_handlesNickDateAndIdFormats() {
        assertEquals("229", ReportParser.extractOwnPlayerId("Viktor_Baran 26.12.2026 ID: 229"))
        assertEquals("40", ReportParser.extractOwnPlayerId("26.12 14:30 ID: (40)"))
        assertEquals("17", ReportParser.extractOwnPlayerId("Admin_One[17] 26.12.2026"))
        assertEquals("312", ReportParser.extractOwnPlayerId("Ник: Player ID 312"))
        assertNull(ReportParser.extractOwnPlayerId("26.12.2026 14:30"))
    }

    @Test
    fun gotoTargetInSpec_chainsSpoffThenGoto_andClosesPanel2() {
        val sent = mutableListOf<String>()
        val engine = BaranSessionEngine(
            onCommandReadyForGame = { cmd, inject -> if (inject) sent += cmd }
        )
        engine.onChatInputOpened()
        engine.sendQuickCommand("/sp 40", CommandType.SP, playerId = 40, openSpecPlayerId = 40)
        assertTrue(engine.state.value.panel2Visible)
        assertEquals(40, engine.state.value.activeSpecPlayerId)

        engine.onChatInputClosed()
        engine.triggerGotoTarget()
        assertEquals(listOf("/sp 40"), sent)

        // 1st chat open -> /spoff and closes Panel 2
        engine.onChatInputOpened()
        assertEquals(listOf("/sp 40", "/spoff"), sent)
        assertFalse(engine.state.value.panel2Visible)

        // 2nd chat open -> /goto 40
        engine.onChatInputClosed()
        engine.onChatInputOpened()
        assertEquals(listOf("/sp 40", "/spoff", "/goto 40"), sent)
    }

    @Test
    fun punishmentTemplates_formatExactCommands() {
        val mute = PunishmentTemplate(type = PunishmentType.MUTE, duration = 25, reason = "2.1 ОП")
        val jail = PunishmentTemplate(type = PunishmentType.JAIL, duration = 30, reason = "ДМ")
        val warn = PunishmentTemplate(type = PunishmentType.WARN, duration = null, reason = "НонРП")
        val ban = PunishmentTemplate(type = PunishmentType.BAN, duration = 7, reason = "Оск родных")

        assertEquals("/mute 40 25 2.1 ОП", mute.buildCommand(40))
        assertEquals("/jail 40 30 ДМ", jail.buildCommand(40))
        assertEquals("/warn 40 НонРП", warn.buildCommand(40))
        assertEquals("/ban 40 7 Оск родных", ban.buildCommand(40))

        val sent = mutableListOf<String>()
        val engine = BaranSessionEngine(
            onCommandReadyForGame = { cmd, inject -> if (inject) sent += cmd }
        )
        engine.onChatInputOpened()
        engine.sendQuickCommand("/sp 40", CommandType.SP, playerId = 40, openSpecPlayerId = 40)
        engine.triggerPunishment(mute)
        engine.triggerActivePunishments()
        engine.triggerUnjail()
        engine.triggerUnmute()
        assertEquals(listOf("/sp 40", "/mute 40 25 2.1 ОП", "/getinfo 40", "/unjail 40", "/unmute 40"), sent)
    }

    @Test
    fun meAndAdminCommands_requireChatOpen() {
        val sent = mutableListOf<String>()
        var autoClicks = 0
        val engine = BaranSessionEngine(
            onCommandReadyForGame = { cmd, inject -> if (inject) sent += cmd },
            onRequestAutoClickChat = { autoClicks++ }
        )
        engine.updateSettings { it.copy(autoClickEnabled = true) }
        engine.setMyPlayerId("229")
        engine.sendQuickCommand("/hp 229 100", CommandType.HP, playerId = 229)
        assertTrue(sent.isEmpty())
        assertEquals(1, autoClicks)
        engine.onChatInputOpened()
        assertEquals(listOf("/hp 229 100"), sent)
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
