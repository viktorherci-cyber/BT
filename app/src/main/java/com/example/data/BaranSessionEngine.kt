package com.example.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

enum class SoundCue { NEW_REPORT, ACCEPT, SKIP, COMMAND, SUCCESS, ERROR }

/**
 * Unified command engine for Baran Tools:
 * - Single reliable commandQueue for ALL commands (/ans, /sp, /spoff, ME, АДМИН, Spec Actions, Punishments)
 * - Always checks if chat is open before sending; if closed, prompts "Открой чат" and triggers auto-clicker
 * - Multi-step chains work automatically (e.g. ["/ans ID text", "/sp ID"] and ["/spoff", "/goto ID"])
 * - Clean separation:
 *   - СЛЕДИТЬ (`followReport`) -> sends `/ans <ID> Доброго времени, администрация работает по вашему обращению.`, then shows «ЗАЙТИ В SPEC»
 *   - ЗАЙТИ В SPEC (`enterSpecForReport`) -> opens chat and sends `/sp <ID>` and opens Spec Actions panel
 *   - ДРУГИЕ ОТВЕТЫ (`sendCustomReply`) -> sends `/pm <ID> <preset.text>`, then auto-`/sp <ID>` ONLY if `preset.enterSpec == true`
 */
class BaranSessionEngine(
    initialSettings: BaranSettings = BaranSettings(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val onHistoryRecord: ((ReportItem) -> Unit)? = null,
    private val onNewReportAlert: ((ReportItem, BaranSettings) -> Unit)? = null,
    private val onSettingsPersist: ((BaranSettings) -> Unit)? = null,
    private val onCommandReadyForGame: ((String, Boolean) -> Unit)? = null,
    private val onRequestAutoClickChat: ((Long) -> Unit)? = null,
    @Suppress("UNUSED_PARAMETER") private val onSoundCue: ((SoundCue, BaranSettings) -> Unit)? = null
) {

    private val _state = MutableStateFlow(SessionUiState(settings = initialSettings))
    val state: StateFlow<SessionUiState> = _state.asStateFlow()

    private val recentSignatures = LinkedHashMap<String, Long>()

    fun ingestRawLine(rawLine: String, sourceLabel: String = "чат"): ParseOutcome {
        val now = clock()
        val outcome = ReportParser.parseLine(rawLine, now)
        val parsed = outcome.report

        if (parsed == null) {
            _state.update { current ->
                current.copy(
                    lastParseOutcome = outcome,
                    filteredBlockedCount = if (outcome.isFilteredOut) current.filteredBlockedCount + 1 else current.filteredBlockedCount,
                    commandLog = prependLog(
                        current.commandLog,
                        CommandEvent(
                            timestampMs = now,
                            type = CommandType.PARSER,
                            command = rawLine.trim().take(80),
                            playerId = null,
                            nick = null,
                            delivery = if (outcome.isFilteredOut) CommandDeliveryState.IGNORED_FILTER else CommandDeliveryState.INFO,
                            note = outcome.errorReason ?: "Строка не распознана"
                        )
                    )
                )
            }
            return outcome
        }

        pruneOldSignatures(now)
        val windowMs = _state.value.settings.duplicateWindowSec * 1000L
        val lastSeen = recentSignatures[parsed.signature]
        val alreadyQueued = _state.value.queue.any {
            it.signature == parsed.signature &&
                it.status != ReportStatus.COMPLETED &&
                it.status != ReportStatus.SKIPPED
        }

        if (alreadyQueued || (lastSeen != null && (now - lastSeen) < windowMs)) {
            val dupOutcome = outcome.copy(isDuplicate = true)
            _state.update { current ->
                current.copy(
                    lastParseOutcome = dupOutcome,
                    duplicateBlockedCount = current.duplicateBlockedCount + 1,
                    commandLog = prependLog(
                        current.commandLog,
                        CommandEvent(
                            timestampMs = now,
                            type = CommandType.PARSER,
                            command = "${parsed.nick}[${parsed.playerId}]: ${parsed.text}",
                            playerId = parsed.playerId,
                            nick = parsed.nick,
                            delivery = CommandDeliveryState.IGNORED_DUPLICATE,
                            note = "Повтор заблокирован ($sourceLabel)"
                        )
                    )
                )
            }
            return dupOutcome
        }

        recentSignatures[parsed.signature] = now
        _state.update { current ->
            val newQueue = current.queue + parsed
            val newActiveId = current.activeReportId ?: parsed.queueId
            current.copy(
                queue = newQueue,
                activeReportId = newActiveId,
                lastParseOutcome = outcome.copy(report = parsed),
                commandLog = prependLog(
                    current.commandLog,
                    CommandEvent(
                        timestampMs = now,
                        type = CommandType.PARSER,
                        command = "${parsed.nick}[${parsed.playerId}]: ${parsed.text}",
                        playerId = parsed.playerId,
                        nick = parsed.nick,
                        delivery = CommandDeliveryState.INFO,
                        note = "Добавлен в очередь ($sourceLabel)"
                    )
                )
            )
        }
        onNewReportAlert?.invoke(parsed, _state.value.settings)
        return outcome.copy(report = parsed)
    }

    // ---- Core unified command queue ----

    private fun enqueueCommands(commands: List<QueuedCommand>) {
        if (commands.isEmpty()) return
        if (_state.value.chatInputActive) {
            val head = commands.first()
            val rest = commands.drop(1)
            dispatchQueuedHead(head, rest)
        } else {
            val first = commands.first()
            _state.update { st ->
                st.copy(
                    commandQueue = commands,
                    pendingCommand = first.command,
                    chatPromptMessage = "Открой чат",
                    lastChatEventLabel = "Открой чат для ${first.command}",
                    commandLog = prependLog(
                        st.commandLog,
                        CommandEvent(
                            timestampMs = clock(),
                            type = first.type,
                            command = first.command,
                            playerId = first.playerId,
                            nick = first.nick,
                            delivery = CommandDeliveryState.BLOCKED_NO_CHAT,
                            note = "Ожидает открытия чата"
                        )
                    )
                )
            }
            if (_state.value.settings.autoClickEnabled) {
                onRequestAutoClickChat?.invoke(0L)
            }
        }
    }

    private fun dispatchQueuedHead(head: QueuedCommand, remaining: List<QueuedCommand>) {
        val now = clock()
        var completedRecord: ReportItem? = null

        _state.update { st ->
            var updatedQueue = st.queue
            var nextActiveId = st.activeReportId
            var nextPanel2Visible = st.panel2Visible
            var nextPanel2ReportId = st.panel2ReportId
            var nextManualSpecId = st.manualSpecTargetId
            var nextManualSpecNick = st.manualSpecTargetNick
            var processedInc = 0

            if (head.openSpecForReportId != null) {
                updatedQueue = updatedQueue.map {
                    if (it.queueId == head.openSpecForReportId) {
                        it.copy(status = ReportStatus.SP_SENT_QUICK_ACTIONS, lastCommand = head.command)
                    } else it
                }
                nextActiveId = head.openSpecForReportId
                nextPanel2Visible = true
                nextPanel2ReportId = head.openSpecForReportId
                nextManualSpecId = head.openSpecForPlayerId
                nextManualSpecNick = head.nick
            } else if (head.openSpecForPlayerId != null) {
                nextPanel2Visible = true
                nextPanel2ReportId = null
                nextManualSpecId = head.openSpecForPlayerId
                nextManualSpecNick = head.nick ?: "ID ${head.openSpecForPlayerId}"
            }

            if (head.type == CommandType.ANS && head.playerId != null && head.completeReportId == null) {
                val targetId = head.reportId ?: remaining.firstOrNull()?.openSpecForReportId ?: st.activeReportId
                if (targetId != null) {
                    updatedQueue = updatedQueue.map {
                        if (it.queueId == targetId) {
                            it.copy(status = ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN, lastCommand = head.command)
                        } else it
                    }
                }
            }

            if (head.completeReportId != null) {
                val found = updatedQueue.firstOrNull { it.queueId == head.completeReportId }
                if (found != null) {
                    completedRecord = found.copy(status = ReportStatus.COMPLETED, lastCommand = head.command)
                    updatedQueue = updatedQueue.map { if (it.queueId == head.completeReportId) completedRecord!! else it }
                    processedInc = 1
                    if (nextActiveId == head.completeReportId) {
                        nextActiveId = updatedQueue.firstOrNull {
                            it.status != ReportStatus.COMPLETED && it.status != ReportStatus.SKIPPED
                        }?.queueId
                    }
                }
            }

            if (head.closeSpecAfter) {
                val specReportId = st.panel2ReportId
                if (specReportId != null) {
                    val found = updatedQueue.firstOrNull { it.queueId == specReportId }
                    if (found != null && found.status != ReportStatus.COMPLETED) {
                        completedRecord = found.copy(status = ReportStatus.COMPLETED, lastCommand = head.command)
                        updatedQueue = updatedQueue.map { if (it.queueId == specReportId) completedRecord!! else it }
                        processedInc = 1
                    }
                    if (nextActiveId == specReportId) {
                        nextActiveId = updatedQueue.firstOrNull {
                            it.status != ReportStatus.COMPLETED && it.status != ReportStatus.SKIPPED
                        }?.queueId
                    }
                }
                nextPanel2Visible = false
                nextPanel2ReportId = null
                nextManualSpecId = null
                nextManualSpecNick = null
            }

            val nextCmd = remaining.firstOrNull()?.command
            st.copy(
                queue = updatedQueue,
                activeReportId = nextActiveId,
                panel2Visible = nextPanel2Visible,
                panel2ReportId = nextPanel2ReportId,
                manualSpecTargetId = nextManualSpecId,
                manualSpecTargetNick = nextManualSpecNick,
                commandQueue = remaining,
                pendingCommand = nextCmd,
                chatPromptMessage = if (nextCmd != null) "Открой чат — далее: $nextCmd" else null,
                lastChatEventLabel = when {
                    nextCmd != null -> "Отправлено ${head.command} • далее $nextCmd"
                    head.type == CommandType.ANS && head.completeReportId == null -> "Ответ отправлен • нажмите «Зайти в Spec»"
                    else -> "Отправлено ${head.command}"
                },
                processedCount = st.processedCount + processedInc,
                commandLog = prependLog(
                    st.commandLog,
                    CommandEvent(
                        timestampMs = now,
                        type = head.type,
                        command = head.command,
                        playerId = head.playerId,
                        nick = head.nick,
                        delivery = CommandDeliveryState.SENT_AUTO,
                        note = if (nextCmd != null) "Далее автоматически: $nextCmd" else "Отправлено"
                    )
                )
            )
        }

        completedRecord?.let { onHistoryRecord?.invoke(it) }
        onCommandReadyForGame?.invoke(head.command, true)

        if (remaining.isNotEmpty() && _state.value.settings.autoClickEnabled) {
            onRequestAutoClickChat?.invoke(380L)
        }
    }

    /**
     * Button 1 on Panel 1: "СЛЕДИТЬ".
     * Step 1: Sends `/ans <ID> Доброго времени, администрация работает по вашему обращению.`
     * After sending, the button turns into "ЗАЙТИ В SPEC" (`enterSpecForReport`).
     */
    fun followReport(queueId: String? = null) {
        val current = _state.value
        val target = (if (queueId != null) current.queue.firstOrNull { it.queueId == queueId } else current.primaryReport)
            ?: return
        if (target.status == ReportStatus.COMPLETED || target.status == ReportStatus.SKIPPED) return

        // If greeting was already sent (or already waiting for /sp), tapping enters spec
        if (target.status == ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN || target.status == ReportStatus.SP_READY_CONFIRM) {
            enterSpecForReport(target.queueId)
            return
        }

        val ansCmd = ReportParser.buildAnsCommand(target.playerId, ReportParser.DEFAULT_FOLLOW_ANS_TEXT)
        _state.update { st ->
            st.copy(
                activeReportId = target.queueId,
                queue = st.queue.map {
                    if (it.queueId == target.queueId) {
                        it.copy(
                            status = if (st.chatInputActive) ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN else ReportStatus.ACCEPTED_WAITING_ANS,
                            lastCommand = ansCmd
                        )
                    } else it
                }
            )
        }
        enqueueCommands(
            listOf(
                QueuedCommand(
                    command = ansCmd,
                    type = CommandType.ANS,
                    playerId = target.playerId,
                    nick = target.nick,
                    reportId = target.queueId
                )
            )
        )
    }

    /**
     * Step 2 button on Panel 1: "ЗАЙТИ В SPEC" (appears where "СЛЕДИТЬ" was after /ans is sent).
     * Auto-clicker opens chat and sends `/sp <ID>`, then opens Spec Actions panel.
     */
    fun enterSpecForReport(queueId: String? = null) {
        val current = _state.value
        val target = (if (queueId != null) current.queue.firstOrNull { it.queueId == queueId } else current.primaryReport)
            ?: return
        if (target.status == ReportStatus.COMPLETED || target.status == ReportStatus.SKIPPED) return

        val spCmd = ReportParser.buildSpCommand(target.playerId)
        _state.update { st ->
            st.copy(
                activeReportId = target.queueId,
                queue = st.queue.map {
                    if (it.queueId == target.queueId) {
                        it.copy(
                            status = if (st.chatInputActive) ReportStatus.SP_SENT_QUICK_ACTIONS else ReportStatus.SP_READY_CONFIRM,
                            lastCommand = spCmd
                        )
                    } else it
                }
            )
        }
        enqueueCommands(
            listOf(
                QueuedCommand(
                    command = spCmd,
                    type = CommandType.SP,
                    playerId = target.playerId,
                    nick = target.nick,
                    reportId = target.queueId,
                    openSpecForReportId = target.queueId,
                    openSpecForPlayerId = target.playerId
                )
            )
        )
    }

    /**
     * "ДРУГИЕ ОТВЕТЫ" -> User taps one of their own custom reply presets.
     * - ALWAYS sends `/ans <ID> <preset.text>` first!
     * - If `preset.enterSpec == true`, automatically queues `/sp <ID>` right after so it sends on next chat open!
     * - If `preset.enterSpec == false`, completes the report right after `/ans` is sent!
     */
    fun sendCustomReply(presetId: String, queueId: String? = null) {
        val current = _state.value
        val target = (if (queueId != null) current.queue.firstOrNull { it.queueId == queueId } else current.primaryReport)
            ?: return
        val preset = current.settings.replyPresets.firstOrNull { it.id == presetId } ?: return
        val pmCmd = ReportParser.buildPmCommand(target.playerId, preset.text)
        if (pmCmd.isEmpty()) return

        _state.update { st ->
            st.copy(
                activeReportId = target.queueId,
                queue = st.queue.map {
                    if (it.queueId == target.queueId) {
                        it.copy(
                            status = if (st.chatInputActive && !preset.enterSpec) ReportStatus.COMPLETED else ReportStatus.ACCEPTED_WAITING_ANS,
                            enterSpec = preset.enterSpec,
                            selectedReplyText = preset.text,
                            lastCommand = pmCmd
                        )
                    } else it
                }
            )
        }

        val chain = mutableListOf(
            QueuedCommand(
                command = pmCmd,
                type = CommandType.ANS,
                playerId = target.playerId,
                nick = target.nick,
                reportId = target.queueId,
                completeReportId = if (!preset.enterSpec) target.queueId else null
            )
        )
        if (preset.enterSpec) {
            chain += QueuedCommand(
                command = ReportParser.buildSpCommand(target.playerId),
                type = CommandType.SP,
                playerId = target.playerId,
                nick = target.nick,
                openSpecForReportId = target.queueId,
                openSpecForPlayerId = target.playerId
            )
        }
        enqueueCommands(chain)
    }

    fun acceptReport(queueId: String? = null, presetId: String? = null) {
        if (presetId != null) sendCustomReply(presetId, queueId) else followReport(queueId)
    }

    fun skipReport(queueId: String? = null) {
        val current = _state.value
        val target = (if (queueId != null) current.queue.firstOrNull { it.queueId == queueId } else current.primaryReport)
            ?: return
        val skipped = target.copy(status = ReportStatus.SKIPPED)
        _state.update { st ->
            val updatedQueue = st.queue.map { if (it.queueId == target.queueId) skipped else it }
            val nextPending = updatedQueue.firstOrNull { it.status != ReportStatus.COMPLETED && it.status != ReportStatus.SKIPPED }
            val hidePanel2 = st.panel2ReportId == target.queueId
            st.copy(
                queue = updatedQueue,
                activeReportId = if (st.activeReportId == target.queueId) nextPending?.queueId else st.activeReportId,
                panel2Visible = if (hidePanel2) false else st.panel2Visible,
                panel2ReportId = if (hidePanel2) null else st.panel2ReportId,
                commandQueue = if (st.activeReportId == target.queueId) emptyList() else st.commandQueue,
                pendingCommand = if (st.activeReportId == target.queueId) null else st.pendingCommand,
                chatPromptMessage = if (st.activeReportId == target.queueId) null else st.chatPromptMessage,
                skippedCount = st.skippedCount + 1
            )
        }
        onHistoryRecord?.invoke(skipped)
    }

    fun completeActiveReport(queueId: String? = null) {
        val current = _state.value
        val target = (if (queueId != null) current.queue.firstOrNull { it.queueId == queueId } else current.primaryReport)
            ?: return
        val completed = target.copy(status = ReportStatus.COMPLETED)
        _state.update { st ->
            val updatedQueue = st.queue.map { if (it.queueId == target.queueId) completed else it }
            val nextPending = updatedQueue.firstOrNull { it.status != ReportStatus.COMPLETED && it.status != ReportStatus.SKIPPED }
            val hidePanel2 = st.panel2ReportId == target.queueId
            st.copy(
                queue = updatedQueue,
                activeReportId = if (st.activeReportId == target.queueId) nextPending?.queueId else st.activeReportId,
                panel2Visible = if (hidePanel2) false else st.panel2Visible,
                panel2ReportId = if (hidePanel2) null else st.panel2ReportId,
                commandQueue = if (hidePanel2) emptyList() else st.commandQueue,
                pendingCommand = if (hidePanel2) null else st.pendingCommand,
                chatPromptMessage = if (hidePanel2) null else st.chatPromptMessage,
                processedCount = st.processedCount + 1
            )
        }
        onHistoryRecord?.invoke(completed)
    }

    /** Instant trigger fired by BaranInputMethodService when game chat input opens. */
    fun onChatInputOpened(@Suppress("UNUSED_PARAMETER") reliableDetection: Boolean = true) {
        val current = _state.value
        if (current.commandQueue.isNotEmpty()) {
            val head = current.commandQueue.first()
            val rest = current.commandQueue.drop(1)
            _state.update { it.copy(chatInputActive = true) }
            dispatchQueuedHead(head, rest)
        } else {
            _state.update { it.copy(chatInputActive = true, chatPromptMessage = null, lastChatEventLabel = "Чат открыт") }
        }
    }

    fun onChatInputClosed() {
        val next = _state.value.commandQueue.firstOrNull()
        _state.update { st ->
            val prompt = if (next != null) "Открой чат — далее: ${next.command}" else null
            st.copy(
                chatInputActive = false,
                chatPromptMessage = prompt,
                lastChatEventLabel = prompt ?: "Чат закрыт"
            )
        }
        // Reliably reopen chat via auto-clicker right after game closes chat for chained commands (/ans -> /sp, /spoff -> /goto)
        if (next != null && _state.value.settings.autoClickEnabled) {
            onRequestAutoClickChat?.invoke(160L)
        }
    }

    // ---- Spec Player Actions (Panel 2) ----

    fun triggerSlap(): String? {
        val id = _state.value.activeSpecPlayerId ?: return null
        val cmd = ReportParser.buildSlapCommand(id)
        enqueueCommands(listOf(QueuedCommand(cmd, CommandType.SLAP, id, _state.value.activeSpecNick)))
        return cmd
    }

    fun triggerSpawn(): String? {
        val id = _state.value.activeSpecPlayerId ?: return null
        val cmd = ReportParser.buildSpawnCommand(id)
        enqueueCommands(listOf(QueuedCommand(cmd, CommandType.SPAWN, id, _state.value.activeSpecNick)))
        return cmd
    }

    fun triggerActivePunishments(): String? {
        val id = _state.value.activeSpecPlayerId ?: return null
        val cmd = "/getinfo $id"
        enqueueCommands(listOf(QueuedCommand(cmd, CommandType.GETINFO, id, _state.value.activeSpecNick)))
        return cmd
    }

    /** ТП К ИГРОКУ while in spec: first `/spoff` (closes spec), then `/goto <ID>`! */
    fun triggerGotoTarget(): List<String>? {
        val id = _state.value.activeSpecPlayerId ?: return null
        val nick = _state.value.activeSpecNick
        val spoff = "/spoff"
        val gotoCmd = "/goto $id"
        enqueueCommands(
            listOf(
                QueuedCommand(spoff, CommandType.SPOFF, id, nick, closeSpecAfter = true),
                QueuedCommand(gotoCmd, CommandType.GOTO, id, nick)
            )
        )
        return listOf(spoff, gotoCmd)
    }

    fun triggerUnjail(): String? {
        val id = _state.value.activeSpecPlayerId ?: return null
        val cmd = "/unjail $id"
        enqueueCommands(listOf(QueuedCommand(cmd, CommandType.UNJAIL, id, _state.value.activeSpecNick)))
        return cmd
    }

    fun triggerUnmute(): String? {
        val id = _state.value.activeSpecPlayerId ?: return null
        val cmd = "/unmute $id"
        enqueueCommands(listOf(QueuedCommand(cmd, CommandType.UNMUTE, id, _state.value.activeSpecNick)))
        return cmd
    }

    fun triggerSpoff(): String? {
        val id = _state.value.activeSpecPlayerId ?: return null
        val cmd = ReportParser.buildSpoffCommand()
        enqueueCommands(listOf(QueuedCommand(cmd, CommandType.SPOFF, id, _state.value.activeSpecNick, closeSpecAfter = true)))
        return cmd
    }

    fun triggerPunishment(template: PunishmentTemplate): String? {
        val id = _state.value.activeSpecPlayerId ?: return null
        val cmd = template.buildCommand(id)
        val cmdType = when (template.type) {
            PunishmentType.JAIL -> CommandType.JAIL
            PunishmentType.MUTE -> CommandType.MUTE
            PunishmentType.WARN -> CommandType.WARN
            PunishmentType.BAN -> CommandType.BAN
        }
        enqueueCommands(listOf(QueuedCommand(cmd, cmdType, id, _state.value.activeSpecNick)))
        return cmd
    }

    // ---- ME Panel Commands ----

    fun sendQuickCommand(command: String, type: CommandType, playerId: Int? = null, openSpecPlayerId: Int? = null) {
        enqueueCommands(
            listOf(
                QueuedCommand(
                    command = command,
                    type = type,
                    playerId = playerId ?: openSpecPlayerId,
                    openSpecForPlayerId = openSpecPlayerId
                )
            )
        )
    }

    fun setMyPlayerId(id: String) {
        val digits = id.filter { it.isDigit() }.take(5)
        if (_state.value.settings.myPlayerId == digits) return
        updateSettings { it.copy(myPlayerId = digits) }
    }

    // ---- Custom Reply Presets CRUD ----

    fun selectReplyPreset(presetId: String) {
        updateSettings { st ->
            val target = st.replyPresets.firstOrNull { it.id == presetId } ?: return@updateSettings st
            st.copy(selectedPresetId = target.id, replyTemplate = target.text)
        }
    }

    fun addReplyPreset(title: String, text: String, enterSpec: Boolean): ReplyPreset? {
        val cleanTitle = title.trim()
        val cleanText = text.trim()
        if (cleanTitle.isEmpty() || cleanText.isEmpty()) return null
        val created = ReplyPreset(title = cleanTitle, text = cleanText, enterSpec = enterSpec)
        updateSettings { st ->
            st.copy(replyPresets = st.replyPresets + created, selectedPresetId = created.id, replyTemplate = created.text)
        }
        return created
    }

    fun updateReplyPresetSpec(presetId: String, enterSpec: Boolean) {
        updateSettings { st ->
            st.copy(replyPresets = st.replyPresets.map { if (it.id == presetId) it.copy(enterSpec = enterSpec) else it })
        }
    }

    fun deleteReplyPreset(presetId: String) {
        updateSettings { st ->
            val remaining = st.replyPresets.filterNot { it.id == presetId }
            val nextSelected = if (st.selectedPresetId == presetId) remaining.firstOrNull() else st.activePreset
            st.copy(replyPresets = remaining, selectedPresetId = nextSelected?.id, replyTemplate = nextSelected?.text.orEmpty())
        }
    }

    // ---- Custom Punishment Templates CRUD ----

    fun addPunishmentTemplate(type: PunishmentType, durationText: String, reason: String): PunishmentTemplate? {
        val cleanReason = reason.trim()
        if (cleanReason.isEmpty()) return null
        val duration = if (type.requiresDuration) {
            durationText.filter { it.isDigit() }.toIntOrNull()?.takeIf { it > 0 } ?: return null
        } else null
        val created = PunishmentTemplate(type = type, duration = duration, reason = cleanReason)
        updateSettings { st -> st.copy(punishmentTemplates = st.punishmentTemplates + created) }
        return created
    }

    fun deletePunishmentTemplate(id: String) {
        updateSettings { st -> st.copy(punishmentTemplates = st.punishmentTemplates.filterNot { it.id == id }) }
    }

    // ---- Panel visibility, drag, lock & independent WxH resize ----

    fun toggleMePanelVisible() = updateSettings { it.copy(mePanelVisible = !it.mePanelVisible) }
    fun setMePanelVisible(visible: Boolean) = updateSettings { it.copy(mePanelVisible = visible) }
    fun toggleAdminPanelVisible() = updateSettings { it.copy(adminPanelVisible = !it.adminPanelVisible) }
    fun setAdminPanelVisible(visible: Boolean) = updateSettings { it.copy(adminPanelVisible = visible) }

    fun updatePanel1Placement(placement: PanelPlacement) = updateSettings { it.copy(panel1Placement = placement) }
    fun updatePanel2Placement(placement: PanelPlacement) = updateSettings { it.copy(panel2Placement = placement) }
    fun updateMePanelPlacement(placement: PanelPlacement) = updateSettings { it.copy(mePanelPlacement = placement) }
    fun updateAdminPanelPlacement(placement: PanelPlacement) = updateSettings { it.copy(adminPanelPlacement = placement) }

    fun togglePanel1Collapsed() = updateSettings { it.copy(panel1Placement = it.panel1Placement.copy(collapsed = !it.panel1Placement.collapsed)) }
    fun togglePanel2Collapsed() = updateSettings { it.copy(panel2Placement = it.panel2Placement.copy(collapsed = !it.panel2Placement.collapsed)) }
    fun toggleMePanelCollapsed() = updateSettings { it.copy(mePanelPlacement = it.mePanelPlacement.copy(collapsed = !it.mePanelPlacement.collapsed)) }
    fun toggleAdminPanelCollapsed() = updateSettings { it.copy(adminPanelPlacement = it.adminPanelPlacement.copy(collapsed = !it.adminPanelPlacement.collapsed)) }
    fun togglePanel1Locked() = updateSettings { it.copy(panel1Placement = it.panel1Placement.copy(locked = !it.panel1Placement.locked)) }
    fun togglePanel2Locked() = updateSettings { it.copy(panel2Placement = it.panel2Placement.copy(locked = !it.panel2Placement.locked)) }
    fun toggleMePanelLocked() = updateSettings { it.copy(mePanelPlacement = it.mePanelPlacement.copy(locked = !it.mePanelPlacement.locked)) }
    fun toggleAdminPanelLocked() = updateSettings { it.copy(adminPanelPlacement = it.adminPanelPlacement.copy(locked = !it.adminPanelPlacement.locked)) }

    fun updateDetectionZone(newZone: NormalizedRect) = updateSettings { it.copy(detectionZone = newZone.clamped()) }
    fun updateMyIdZone(newZone: NormalizedRect) = updateSettings {
        it.copy(myIdZone = newZone.clampedSmall(), myIdZoneConfigured = true)
    }

    fun saveAutoClickPoints(chatPoint: NormalizedPoint, inputPoint: NormalizedPoint, enable: Boolean = true) {
        updateSettings { it.copy(autoClickEnabled = enable, autoClickChatPoint = chatPoint.clamped(), autoClickInputPoint = inputPoint.clamped()) }
    }

    fun requestManualAutoClickChat() {
        if (_state.value.settings.autoClickEnabled) onRequestAutoClickChat?.invoke(0L)
    }

    fun resetLayout() = updateSettings {
        it.copy(
            detectionZone = BaranSettings.DEFAULT_DETECTION_ZONE,
            panel1Placement = BaranSettings.DEFAULT_PANEL_1,
            panel2Placement = BaranSettings.DEFAULT_PANEL_2,
            mePanelPlacement = BaranSettings.DEFAULT_ME_PANEL,
            adminPanelPlacement = BaranSettings.DEFAULT_ADMIN_PANEL
        )
    }

    fun clearQueue() {
        _state.update {
            it.copy(
                queue = emptyList(),
                activeReportId = null,
                panel2Visible = false,
                panel2ReportId = null,
                manualSpecTargetId = null,
                manualSpecTargetNick = null,
                commandQueue = emptyList(),
                pendingCommand = null,
                chatPromptMessage = null,
                lastChatEventLabel = "Чат закрыт"
            )
        }
        recentSignatures.clear()
    }

    fun updateSettings(transform: (BaranSettings) -> BaranSettings) {
        _state.update { st ->
            val updated = transform(st.settings).copy(soundEnabled = false)
            onSettingsPersist?.invoke(updated)
            st.copy(settings = updated)
        }
    }

    fun setOverlayServiceRunning(running: Boolean) = _state.update { it.copy(overlayServiceRunning = running) }
    fun setAccessibilityConnected(connected: Boolean) = _state.update { it.copy(accessibilityConnected = connected) }
    fun setCustomKeyboardConnected(connected: Boolean) = _state.update { it.copy(customKeyboardConnected = connected) }
    fun setZoneSelectorActive(active: Boolean) = _state.update {
        it.copy(
            zoneSelectorActive = active,
            myIdZoneSelectorActive = if (active) false else it.myIdZoneSelectorActive,
            autoClickSetupActive = if (active) false else it.autoClickSetupActive
        )
    }

    fun setMyIdZoneSelectorActive(active: Boolean) = _state.update {
        it.copy(
            myIdZoneSelectorActive = active,
            zoneSelectorActive = if (active) false else it.zoneSelectorActive,
            autoClickSetupActive = if (active) false else it.autoClickSetupActive
        )
    }

    fun setAutoClickSetupActive(active: Boolean) = _state.update {
        it.copy(
            autoClickSetupActive = active,
            zoneSelectorActive = if (active) false else it.zoneSelectorActive,
            myIdZoneSelectorActive = if (active) false else it.myIdZoneSelectorActive
        )
    }

    fun updateForegroundContext(packageName: String?, chatNodeCount: Int, lastScannedPreview: String? = _state.value.lastScannedPreview) {
        val current = _state.value
        if (current.lastForegroundPackage == packageName &&
            current.detectedChatNodeCount == chatNodeCount &&
            current.lastScannedPreview == lastScannedPreview
        ) return
        _state.update {
            it.copy(lastForegroundPackage = packageName, detectedChatNodeCount = chatNodeCount, lastScannedPreview = lastScannedPreview)
        }
    }

    private fun pruneOldSignatures(nowMs: Long) {
        val windowMs = _state.value.settings.duplicateWindowSec * 1000L
        val iterator = recentSignatures.entries.iterator()
        while (iterator.hasNext()) {
            if (nowMs - iterator.next().value > windowMs) iterator.remove()
        }
    }

    private fun prependLog(log: List<CommandEvent>, event: CommandEvent): List<CommandEvent> {
        return (listOf(event) + log).take(MAX_LOG_ITEMS)
    }

    companion object {
        private const val MAX_LOG_ITEMS = 80
    }
}
