package com.example

import com.example.data.BaranSessionEngine
import com.example.data.BaranSettings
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
    fun parseExampleReports_extractsNickIdAndMessageAccurately() {
        val r1 = ReportParser.parseLine("Viktor_Baran[38]: помогите, меня убивают")
        assertNotNull(r1.report)
        assertEquals("Viktor_Baran", r1.report?.nick)
        assertEquals(38, r1.report?.playerId)
        assertEquals("помогите, меня убивают", r1.report?.text)

        val r2 = ReportParser.parseLine("Alex_Miller[125]: игрок нарушает правила")
        assertNotNull(r2.report)
        assertEquals("Alex_Miller", r2.report?.nick)
        assertEquals(125, r2.report?.playerId)
        assertEquals("игрок нарушает правила", r2.report?.text)

        val r3 = ReportParser.parseLine("Player_Test[7]: здравствуйте, нужна помощь")
        assertNotNull(r3.report)
        assertEquals("Player_Test", r3.report?.nick)
        assertEquals(7, r3.report?.playerId)
        assertEquals("здравствуйте, нужна помощь", r3.report?.text)
    }

    @Test
    fun parseWithPrefixesAndIgnoreSystemEchoes() {
        val prefixed = ReportParser.parseLine("[12:40:12] [РЕПОРТ] Viktor_Baran[38]: помогите, меня убивают")
        assertNotNull(prefixed.report)
        assertEquals("Viktor_Baran", prefixed.report?.nick)
        assertEquals(38, prefixed.report?.playerId)
        assertEquals("помогите, меня убивают", prefixed.report?.text)

        val echo = ReportParser.parseLine("/ans 38 Доброго времени, администрация работает по вашему обращению.")
        assertNull(echo.report)
    }

    @Test
    fun duplicateReports_areBlockedInsideWindow() {
        var now = 1_000L
        val engine = BaranSessionEngine(clock = { now })

        val first = engine.ingestRawLine("Viktor_Baran[38]: помогите, меня убивают")
        assertFalse(first.isDuplicate)
        assertEquals(1, engine.state.value.queue.size)

        now += 5_000L
        val second = engine.ingestRawLine("Viktor_Baran[38]: помогите, меня убивают")
        assertTrue(second.isDuplicate)
        assertEquals(1, engine.state.value.queue.size)
        assertEquals(1, engine.state.value.duplicateBlockedCount)
    }

    @Test
    fun fullScenario_ansThenChatReopenThenSpThenPanel2QuickActions() {
        val engine = BaranSessionEngine()
        val sentCommands = mutableListOf<String>()

        engine.ingestRawLine("Viktor_Baran[38]: помогите")
        val initial = engine.state.value.primaryReport
        assertNotNull(initial)
        assertEquals(38, initial?.playerId)

        // Step 1: accept report
        engine.acceptReport()
        assertEquals(ReportStatus.ACCEPTED_WAITING_ANS, engine.state.value.primaryReport?.status)
        assertEquals(
            "/ans 38 ${BaranSettings.DEFAULT_REPLY_TEMPLATE}",
            engine.state.value.pendingCommand
        )
        assertFalse(engine.state.value.panel2Visible)

        // Step 2: chat opens -> /ans sent automatically
        engine.onChatInputOpened(reliableDetection = true)
        assertEquals(ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN, engine.state.value.primaryReport?.status)

        // Step 3: Grand Mobile closes chat
        engine.onChatInputClosed()
        assertFalse(engine.state.value.chatInputActive)
        assertFalse(engine.state.value.panel2Visible)

        // Step 4: User reopens chat -> /sp 38 and Panel 2 opens simultaneously with Panel 1
        engine.onChatInputOpened(reliableDetection = true)
        assertEquals(ReportStatus.SP_SENT_QUICK_ACTIONS, engine.state.value.primaryReport?.status)
        assertTrue(engine.state.value.panel2Visible)
        assertEquals(38, engine.state.value.panel2Report?.playerId)

        // Step 5: Quick actions use exact ID 38
        val slapCmd = engine.triggerSlap()
        val spawnCmd = engine.triggerSpawn()
        sentCommands.addAll(listOfNotNull(slapCmd, spawnCmd))
        assertEquals(listOf("/slap 38", "/spawn 38"), sentCommands)
    }

    @Test
    fun unreliableChatDetection_requiresManualPrepareSpInsteadOfGuessing() {
        val engine = BaranSessionEngine(
            initialSettings = BaranSettings(reliableChatDetection = false)
        )
        engine.ingestRawLine("Viktor_Baran[38]: помогите")
        engine.acceptReport()
        engine.confirmAnsSent()

        // Even if chat opens ambiguously, reliableDetection = false must NOT auto-open Panel 2
        engine.onChatInputOpened(reliableDetection = false)
        assertEquals(ReportStatus.SP_READY_CONFIRM, engine.state.value.primaryReport?.status)
        assertFalse(engine.state.value.panel2Visible)
        assertEquals("/sp 38", engine.state.value.pendingCommand)

        // User explicitly clicks "ПОДГОТОВИТЬ /SP"
        engine.prepareAndConfirmSp()
        assertEquals(ReportStatus.SP_SENT_QUICK_ACTIONS, engine.state.value.primaryReport?.status)
        assertTrue(engine.state.value.panel2Visible)
        assertEquals(38, engine.state.value.panel2Report?.playerId)
    }

    @Test
    fun queuePreservation_andStrictIdIsolationAcrossReports() {
        val engine = BaranSessionEngine()
        engine.ingestRawLine("Viktor_Baran[38]: помогите")
        engine.ingestRawLine("Alex_Miller[125]: застрял в текстурах")
        engine.ingestRawLine("Player_Test[7]: нужна помощь")

        assertEquals(3, engine.state.value.pendingQueue.size)

        // Process report #1 (ID 38)
        engine.acceptReport()
        engine.confirmAnsSent()
        engine.prepareAndConfirmSp()
        assertEquals(38, engine.state.value.panel2Report?.playerId)
        assertEquals(2, engine.state.value.pendingQueue.size) // Reports 125 and 7 must stay intact

        // Complete #1 -> moves to #2 (ID 125) and Panel 2 MUST NOT keep old ID 38
        engine.completeActiveReport()
        assertNull(engine.state.value.panel2Report)
        assertEquals(125, engine.state.value.primaryReport?.playerId)

        // Accept #2 (ID 125) -> commands must use 125, NEVER 38
        engine.acceptReport()
        assertEquals(
            "/ans 125 ${BaranSettings.DEFAULT_REPLY_TEMPLATE}",
            engine.state.value.pendingCommand
        )
        engine.confirmAnsSent()
        engine.prepareAndConfirmSp()
        assertEquals(125, engine.state.value.panel2Report?.playerId)
        assertEquals("/slap 125", engine.triggerSlap())
        assertEquals("/spawn 125", engine.triggerSpawn())
    }

    @Test
    fun detectionZoneGeometry_preventsPanelOverlap() {
        val zone = NormalizedRect(left = 0.03f, top = 0.56f, width = 0.58f, height = 0.30f)
        val overlappingPanel = NormalizedRect(left = 0.10f, top = 0.60f, width = 0.40f, height = 0.20f)

        val result = DetectionZoneGeometry.clampOutsideZone(overlappingPanel, zone)
        assertTrue(result.wasRepositioned)
        assertFalse(DetectionZoneGeometry.overlaps(result.rect, zone))
    }

    @Test
    fun universalScanningDefaultsEnabled_andZoneSelectorStateToggles() {
        val engine = BaranSessionEngine()
        assertTrue(engine.state.value.settings.scanAllApps)
        assertFalse(engine.state.value.settings.scanFullScreen)
        assertFalse(engine.state.value.zoneSelectorActive)

        engine.setZoneSelectorActive(true)
        assertTrue(engine.state.value.zoneSelectorActive)

        engine.setZoneSelectorActive(false)
        assertFalse(engine.state.value.zoneSelectorActive)
    }

    @Test
    fun customReplyPreset_specToggleControlsSpFlow() {
        val engine = BaranSessionEngine()
        val noSpec = engine.addReplyPreset(
            title = "На форум",
            text = "Подайте жалобу на форум с доказательствами.",
            enterSpec = false
        )
        assertNotNull(noSpec)

        engine.ingestRawLine("Viktor_Baran[38]: игрок мешает")
        engine.acceptReport(presetId = noSpec!!.id)
        assertEquals("/ans 38 Подайте жалобу на форум с доказательствами.", engine.state.value.pendingCommand)

        // Confirm /ans -> with enterSpec=false it MUST complete directly without entering /sp or Panel 2
        engine.confirmAnsSent()
        assertFalse(engine.state.value.panel2Visible)
        assertNull(engine.state.value.panel2Report)
        assertEquals(1, engine.state.value.processedCount)
        assertNull(engine.state.value.primaryReport)

        // Toggle enterSpec ON for that same preset and test again
        engine.updateReplyPresetSpec(noSpec.id, enterSpec = true)
        engine.ingestRawLine("Alex_Miller[125]: нужна помощь")
        engine.acceptReport(presetId = noSpec.id)
        engine.confirmAnsSent()
        assertEquals(ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN, engine.state.value.primaryReport?.status)
        engine.onChatInputOpened(reliableDetection = true)
        assertTrue(engine.state.value.panel2Visible)
        assertEquals(125, engine.state.value.panel2Report?.playerId)
    }
}
