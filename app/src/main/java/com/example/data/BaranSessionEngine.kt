package com.example.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

enum class SoundCue {
    NEW_REPORT,
    ACCEPT,
    SKIP,
    COMMAND,
    SUCCESS,
    ERROR
}

/**
 * Single source of truth for:
 * - Strict Grand Mobile report queue (AntiCheat/VIP/Admin filtered out)
 * - Chat-open verification BEFORE sending /ans, /sp, /slap, /spawn, /spoff
 * - Automatic /sp <ID> sending the instant chat reopens after /ans (no extra tap!)
 * - Optional fast 2-point auto-clicker callback when chat is closed
 * - Zero unsolicited default reply presets & zero annoying sounds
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
        val preset = _state.value.settings.activePreset
        val itemWithDefaults = parsed.copy(
            enterSpec = preset?.enterSpec ?: true,
            selectedReplyText = preset?.text
        )

        _state.update { current ->
            val newQueue = current.queue + itemWithDefaults
            val newActiveId = current.activeReportId ?: itemWithDefaults.queueId
            current.copy(
                queue = newQueue,
                activeReportId = newActiveId,
                lastParseOutcome = outcome.copy(report = itemWithDefaults),
                commandLog = prependLog(
                    current.commandLog,
                    CommandEvent(
                        timestampMs = now,
                        type = CommandType.PARSER,
                        command = "${itemWithDefaults.nick}[${itemWithDefaults.playerId}]: ${itemWithDefaults.text}",
                        playerId = itemWithDefaults.playerId,
                        nick = itemWithDefaults.nick,
                        delivery = CommandDeliveryState.INFO,
                        note = "Добавлен в очередь ($sourceLabel)"
                    )
                )
            )
        }

        onNewReportAlert?.invoke(itemWithDefaults, _state.value.settings)
        return outcome.copy(report = itemWithDefaults)
    }

    /**
     * Primary button on Panel 1: "СЛЕДИТЬ".
     * - Checks if admin chat is currently open BEFORE sending any command!
     * - If user configured NO custom reply preset -> sends `/sp <ID>` (directly when chat opens).
     * - If user HAS a custom reply preset -> sends `/ans <ID> <text>`, then on next chat open
     *   auto-sends `/sp <ID>` (when `enterSpec == true`) without pressing anything else!
     */
    fun acceptReport(queueId: String? = null, presetId: String? = null) {
        val current = _state.value
        val target = if (queueId != null) {
            current.queue.firstOrNull { it.queueId == queueId }
        } else {
            current.primaryReport
        } ?: return

        if (target.status == ReportStatus.COMPLETED || target.status == ReportStatus.SKIPPED) return

        val preset = if (presetId != null) {
            current.settings.replyPresets.firstOrNull { it.id == presetId }
        } else {
            current.settings.activePreset
        }

        val replyText = preset?.text?.trim().orEmpty()
        val hasReply = replyText.isNotEmpty()
        val shouldEnterSpec = if (hasReply) preset!!.enterSpec else true
        val now = clock()
        val chatOpen = current.chatInputActive

        // Case A: No custom reply configured -> go straight to /sp <ID>
        if (!hasReply) {
            val spCmd = ReportParser.buildSpCommand(target.playerId)
            if (chatOpen) {
                _state.update { st ->
                    st.copy(
                        queue = st.queue.map {
                            if (it.queueId == target.queueId) {
                                it.copy(status = ReportStatus.SP_SENT_QUICK_ACTIONS, lastCommand = spCmd, enterSpec = true, selectedReplyText = null)
                            } else it
                        },
                        activeReportId = target.queueId,
                        panel2Visible = true,
                        panel2ReportId = target.queueId,
                        pendingCommand = null,
                        pendingQuickCommand = null,
                        pendingQuickCommandType = null,
                        chatPromptMessage = null,
                        lastChatEventLabel = "Отправлено $spCmd",
                        commandLog = prependLog(
                            st.commandLog,
                            CommandEvent(
                            timestampMs = now,
                            type = CommandType.SP,
                            command = spCmd,
                            playerId = target.playerId,
                            nick = target.nick,
                            delivery = CommandDeliveryState.SENT_AUTO,
                            note = "Чат открыт — /sp отправлен сразу"
                            )
                        )
                    )
                }
                onCommandReadyForGame?.invoke(spCmd, true)
            } else {
                _state.update { st ->
                    st.copy(
                        queue = st.queue.map {
                            if (it.queueId == target.queueId) {
                                it.copy(status = ReportStatus.SP_READY_CONFIRM, lastCommand = spCmd, enterSpec = true, selectedReplyText = null)
                            } else it
                        },
                        activeReportId = target.queueId,
                        panel2Visible = false,
                        panel2ReportId = null,
                        pendingCommand = spCmd,
                        pendingQuickCommand = null,
                        pendingQuickCommandType = null,
                        chatPromptMessage = "Открой чат",
                        lastChatEventLabel = "Открой чат для $spCmd",
                        commandLog = prependLog(
                            st.commandLog,
                            CommandEvent(
                                timestampMs = now,
                                type = CommandType.SP,
                                command = spCmd,
                                playerId = target.playerId,
                                nick = target.nick,
                                delivery = CommandDeliveryState.BLOCKED_NO_CHAT,
                                note = "Чат закрыт — ждём открытия чата"
                            )
                        )
                    )
                }
                if (current.settings.autoClickEnabled) {
                    onRequestAutoClickChat?.invoke(0L)
                }
            }
            return
        }

        // Case B: User added their own reply preset -> send /ans first (only when chat is open!)
        val ansCommand = ReportParser.buildAnsCommand(target.playerId, replyText)
        val finishedWithoutSpec = chatOpen && !shouldEnterSpec
        val nextStatus = when {
            finishedWithoutSpec -> ReportStatus.COMPLETED
            chatOpen && shouldEnterSpec -> ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN
            else -> ReportStatus.ACCEPTED_WAITING_ANS
        }

        var completedRecord: ReportItem? = null
        _state.update { st ->
            val updatedQueue = st.queue.map { item ->
                if (item.queueId == target.queueId) {
                    val updated = item.copy(
                        status = nextStatus,
                        lastCommand = ansCommand,
                        enterSpec = shouldEnterSpec,
                        selectedReplyText = replyText
                    )
                    if (finishedWithoutSpec) completedRecord = updated
                    updated
                } else item
            }
            val nextPendingAfterFinish = if (finishedWithoutSpec) {
                updatedQueue.firstOrNull {
                    it.status != ReportStatus.COMPLETED && it.status != ReportStatus.SKIPPED
                }
            } else null

            val prompt = when {
                finishedWithoutSpec -> null
                chatOpen && shouldEnterSpec -> "Открой чат — /sp ${target.playerId} уйдёт сам"
                else -> "Открой чат"
            }

            st.copy(
                queue = updatedQueue,
                activeReportId = if (finishedWithoutSpec) nextPendingAfterFinish?.queueId else target.queueId,
                panel2Visible = false,
                panel2ReportId = null,
                pendingCommand = when {
                    finishedWithoutSpec -> null
                    chatOpen -> ReportParser.buildSpCommand(target.playerId)
                    else -> ansCommand
                },
                pendingQuickCommand = null,
                pendingQuickCommandType = null,
                chatPromptMessage = prompt,
                processedCount = if (finishedWithoutSpec) st.processedCount + 1 else st.processedCount,
                lastChatEventLabel = when {
                    finishedWithoutSpec -> "Ответ отправлен • ID ${target.playerId} завершён"
                    chatOpen -> "Ответ отправлен • откройте чат для /sp ${target.playerId}"
                    else -> "Открой чат для ответа ID ${target.playerId}"
                },
                settings = if (presetId != null && preset != null && preset.id != st.settings.selectedPresetId) {
                    st.settings.copy(selectedPresetId = preset.id, replyTemplate = preset.text)
                        .also { onSettingsPersist?.invoke(it) }
                } else st.settings,
                commandLog = prependLog(
                    st.commandLog,
                    CommandEvent(
                        timestampMs = now,
                        type = CommandType.ANS,
                        command = ansCommand,
                        playerId = target.playerId,
                        nick = target.nick,
                        delivery = if (chatOpen) CommandDeliveryState.SENT_AUTO else CommandDeliveryState.BLOCKED_NO_CHAT,
                        note = prompt ?: "Ответ отправлен без входа в спек"
                    )
                )
            )
        }

        completedRecord?.let { onHistoryRecord?.invoke(it) }
        if (chatOpen) {
            onCommandReadyForGame?.invoke(ansCommand, true)
            if (shouldEnterSpec && current.settings.autoClickEnabled) {
                onRequestAutoClickChat?.invoke(380L)
            }
        } else if (current.settings.autoClickEnabled) {
            onRequestAutoClickChat?.invoke(0L)
        }
    }

    fun followReport(queueId: String? = null) = acceptReport(queueId = queueId)

    fun skipReport(queueId: String? = null) {
        val current = _state.value
        val target = if (queueId != null) {
            current.queue.firstOrNull { it.queueId == queueId }
        } else {
            current.primaryReport
        } ?: return

        val skippedItem = target.copy(status = ReportStatus.SKIPPED)
        val now = clock()

        _state.update { st ->
            val updatedQueue = st.queue.map { if (it.queueId == target.queueId) skippedItem else it }
            val nextPending = updatedQueue.firstOrNull {
                it.status != ReportStatus.COMPLETED && it.status != ReportStatus.SKIPPED
            }
            val hidePanel2 = st.panel2ReportId == target.queueId
            st.copy(
                queue = updatedQueue,
                activeReportId = if (st.activeReportId == target.queueId) nextPending?.queueId else st.activeReportId,
                panel2Visible = if (hidePanel2) false else st.panel2Visible,
                panel2ReportId = if (hidePanel2) null else st.panel2ReportId,
                pendingCommand = if (st.activeReportId == target.queueId) null else st.pendingCommand,
                pendingQuickCommand = if (hidePanel2) null else st.pendingQuickCommand,
                pendingQuickCommandType = if (hidePanel2) null else st.pendingQuickCommandType,
                chatPromptMessage = if (st.activeReportId == target.queueId) null else st.chatPromptMessage,
                skippedCount = st.skippedCount + 1,
                commandLog = prependLog(
                    st.commandLog,
                    CommandEvent(
                        timestampMs = now,
                        type = CommandType.SYSTEM,
                        command = "ПРОПУЩЕН ${target.nick}[${target.playerId}]",
                        playerId = target.playerId,
                        nick = target.nick,
                        delivery = CommandDeliveryState.INFO
                    )
                )
            )
        }
        onHistoryRecord?.invoke(skippedItem)
    }

    fun completeActiveReport(queueId: String? = null) {
        val current = _state.value
        val target = if (queueId != null) {
            current.queue.firstOrNull { it.queueId == queueId }
        } else {
            current.primaryReport
        } ?: return

        val completedItem = target.copy(status = ReportStatus.COMPLETED)
        val now = clock()

        _state.update { st ->
            val updatedQueue = st.queue.map { if (it.queueId == target.queueId) completedItem else it }
            val nextPending = updatedQueue.firstOrNull {
                it.status != ReportStatus.COMPLETED && it.status != ReportStatus.SKIPPED
            }
            val hidePanel2 = st.panel2ReportId == target.queueId
            st.copy(
                queue = updatedQueue,
                activeReportId = if (st.activeReportId == target.queueId) nextPending?.queueId else st.activeReportId,
                panel2Visible = if (hidePanel2) false else st.panel2Visible,
                panel2ReportId = if (hidePanel2) null else st.panel2ReportId,
                pendingCommand = if (st.activeReportId == target.queueId) null else st.pendingCommand,
                pendingQuickCommand = if (hidePanel2) null else st.pendingQuickCommand,
                pendingQuickCommandType = if (hidePanel2) null else st.pendingQuickCommandType,
                chatPromptMessage = if (st.activeReportId == target.queueId) null else st.chatPromptMessage,
                processedCount = st.processedCount + 1,
                commandLog = prependLog(
                    st.commandLog,
                    CommandEvent(
                        timestampMs = now,
                        type = CommandType.SYSTEM,
                        command = "ЗАВЕРШЁН ${target.nick}[${target.playerId}]",
                        playerId = target.playerId,
                        nick = target.nick,
                        delivery = CommandDeliveryState.INFO
                    )
                )
            )
        }
        onHistoryRecord?.invoke(completedItem)
    }

    /**
     * Triggered the instant our transparent buttonless keyboard (BaranInputMethodService)
     * detects that the game chat input opened.
     * Automatically sends any waiting command (/slap, /spawn, /spoff, /ans, or /sp)
     * with ZERO extra button presses!
     */
    fun onChatInputOpened(@Suppress("UNUSED_PARAMETER") reliableDetection: Boolean = true) {
        val now = clock()
        val current = _state.value

        // 1. Priority: pending Panel 2 quick command (/slap, /spawn, /spoff)
        val quickCmd = current.pendingQuickCommand
        val quickType = current.pendingQuickCommandType
        if (quickCmd != null && quickType != null) {
            val target = current.panel2Report ?: current.primaryReport
            val isSpoff = quickType == CommandType.SPOFF
            val completedRecord = if (isSpoff && target != null) {
                target.copy(status = ReportStatus.COMPLETED, lastCommand = quickCmd)
            } else null

            _state.update { st ->
                val updatedQueue = if (isSpoff && target != null) {
                    st.queue.map { if (it.queueId == target.queueId) completedRecord!! else it }
                } else if (target != null) {
                    st.queue.map { if (it.queueId == target.queueId) it.copy(lastCommand = quickCmd) else it }
                } else st.queue

                val nextPending = if (isSpoff) {
                    updatedQueue.firstOrNull {
                        it.status != ReportStatus.COMPLETED && it.status != ReportStatus.SKIPPED
                    }
                } else null

                st.copy(
                    chatInputActive = true,
                    chatPromptMessage = null,
                    pendingQuickCommand = null,
                    pendingQuickCommandType = null,
                    panel2Visible = if (isSpoff) false else st.panel2Visible,
                    panel2ReportId = if (isSpoff) null else st.panel2ReportId,
                    activeReportId = if (isSpoff) nextPending?.queueId else st.activeReportId,
                    processedCount = if (isSpoff && target != null) st.processedCount + 1 else st.processedCount,
                    queue = updatedQueue,
                    lastChatEventLabel = "Отправлено $quickCmd",
                    commandLog = prependLog(
                        st.commandLog,
                        CommandEvent(
                            timestampMs = now,
                            type = quickType,
                            command = quickCmd,
                            playerId = target?.playerId,
                            nick = target?.nick,
                            delivery = CommandDeliveryState.SENT_AUTO,
                            note = if (isSpoff) "Выход из слежки • панель закрыта" else "Отправлено автоматически"
                        )
                    )
                )
            }
            completedRecord?.let { onHistoryRecord?.invoke(it) }
            onCommandReadyForGame?.invoke(quickCmd, true)
            return
        }

        val active = current.primaryReport
        if (active == null) {
            _state.update {
                it.copy(chatInputActive = true, chatPromptMessage = null, lastChatEventLabel = "Чат открыт")
            }
            return
        }

        when (active.status) {
            ReportStatus.ACCEPTED_WAITING_ANS -> {
                val replyText = active.selectedReplyText?.trim()
                    ?.ifEmpty { null }
                    ?: current.settings.activePreset?.text?.trim()?.ifEmpty { null }

                // Fallback: if preset was deleted while waiting, jump directly to /sp
                if (replyText == null) {
                    dispatchAutoSp(active, now)
                    return
                }

                val ansCmd = ReportParser.buildAnsCommand(active.playerId, replyText)
                val finishNow = !active.enterSpec
                var completedRecord: ReportItem? = null

                _state.update { st ->
                    val updatedQueue = st.queue.map {
                        if (it.queueId == active.queueId) {
                            val nextStatus = if (finishNow) ReportStatus.COMPLETED else ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN
                            val updated = it.copy(status = nextStatus, lastCommand = ansCmd)
                            if (finishNow) completedRecord = updated
                            updated
                        } else it
                    }
                    val nextPending = if (finishNow) {
                        updatedQueue.firstOrNull {
                            it.status != ReportStatus.COMPLETED && it.status != ReportStatus.SKIPPED
                        }
                    } else null

                    st.copy(
                        chatInputActive = true,
                        chatPromptMessage = if (finishNow) null else "Открой чат — /sp ${active.playerId} уйдёт сам",
                        lastChatEventLabel = if (finishNow) "Ответ отправлен • завершён" else "Ответ отправлен • ждём чат для /sp",
                        pendingCommand = if (finishNow) null else ReportParser.buildSpCommand(active.playerId),
                        activeReportId = if (finishNow) nextPending?.queueId else st.activeReportId,
                        processedCount = if (finishNow) st.processedCount + 1 else st.processedCount,
                        queue = updatedQueue,
                        commandLog = prependLog(
                            st.commandLog,
                            CommandEvent(
                                timestampMs = now,
                                type = CommandType.ANS,
                                command = ansCmd,
                                playerId = active.playerId,
                                nick = active.nick,
                                delivery = CommandDeliveryState.SENT_AUTO,
                                note = if (finishNow) "Без входа в спек" else "После закрытия чата откройте снова для /sp"
                            )
                        )
                    )
                }
                completedRecord?.let { onHistoryRecord?.invoke(it) }
                onCommandReadyForGame?.invoke(ansCmd, true)
                if (!finishNow && current.settings.autoClickEnabled) {
                    onRequestAutoClickChat?.invoke(380L)
                }
            }

            ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN,
            ReportStatus.SP_READY_CONFIRM -> {
                if (!active.enterSpec) {
                    _state.update {
                        it.copy(chatInputActive = true, chatPromptMessage = null, lastChatEventLabel = "Чат открыт")
                    }
                    return
                }
                dispatchAutoSp(active, now)
            }

            else -> {
                _state.update {
                    it.copy(chatInputActive = true, chatPromptMessage = null, lastChatEventLabel = "Чат открыт")
                }
            }
        }
    }

    private fun dispatchAutoSp(active: ReportItem, now: Long) {
        val spCmd = ReportParser.buildSpCommand(active.playerId)
        _state.update { st ->
            st.copy(
                chatInputActive = true,
                chatPromptMessage = null,
                lastChatEventLabel = "Вход в слежку: $spCmd",
                pendingCommand = null,
                panel2Visible = true,
                panel2ReportId = active.queueId,
                queue = st.queue.map {
                    if (it.queueId == active.queueId) {
                        it.copy(status = ReportStatus.SP_SENT_QUICK_ACTIONS, lastCommand = spCmd)
                    } else it
                },
                commandLog = prependLog(
                    st.commandLog,
                    CommandEvent(
                        timestampMs = now,
                        type = CommandType.SP,
                        command = spCmd,
                        playerId = active.playerId,
                        nick = active.nick,
                        delivery = CommandDeliveryState.SENT_AUTO,
                        note = "Автоотправка /sp при открытии чата"
                    )
                )
            )
        }
        onCommandReadyForGame?.invoke(spCmd, true)
    }

    fun onChatInputClosed() {
        val active = _state.value.primaryReport
        val pendingQuick = _state.value.pendingQuickCommand
        _state.update { st ->
            val prompt = when {
                pendingQuick != null -> "Открой чат"
                active?.status == ReportStatus.ACCEPTED_WAITING_ANS -> "Открой чат"
                active?.status == ReportStatus.SP_READY_CONFIRM -> "Открой чат"
                active?.status == ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN -> "Открой чат — /sp ${active.playerId} уйдёт сам"
                else -> null
            }
            st.copy(
                chatInputActive = false,
                chatPromptMessage = prompt,
                lastChatEventLabel = prompt ?: "Чат закрыт"
            )
        }
    }

    fun confirmAnsSent() {
        val current = _state.value
        val active = current.primaryReport ?: return
        if (!current.chatInputActive) {
            _state.update { it.copy(chatPromptMessage = "Открой чат", lastChatEventLabel = "Открой чат") }
            if (current.settings.autoClickEnabled) onRequestAutoClickChat?.invoke(0L)
            return
        }
        onChatInputOpened(true)
    }

    fun prepareAndConfirmSp() {
        val current = _state.value
        val active = current.primaryReport ?: return
        val now = clock()
        if (!current.chatInputActive) {
            val spCmd = ReportParser.buildSpCommand(active.playerId)
            _state.update { st ->
                st.copy(
                    queue = st.queue.map {
                        if (it.queueId == active.queueId) {
                            it.copy(status = ReportStatus.SP_READY_CONFIRM, lastCommand = spCmd, enterSpec = true)
                        } else it
                    },
                    pendingCommand = spCmd,
                    chatPromptMessage = "Открой чат",
                    lastChatEventLabel = "Открой чат для $spCmd"
                )
            }
            if (current.settings.autoClickEnabled) onRequestAutoClickChat?.invoke(0L)
            return
        }
        dispatchAutoSp(active, now)
    }

    fun triggerSlap(): String? {
        val target = _state.value.panel2Report ?: return null
        val cmd = ReportParser.buildSlapCommand(target.playerId)
        executeOrQueueQuickAction(target, CommandType.SLAP, cmd)
        return cmd
    }

    fun triggerSpawn(): String? {
        val target = _state.value.panel2Report ?: return null
        val cmd = ReportParser.buildSpawnCommand(target.playerId)
        executeOrQueueQuickAction(target, CommandType.SPAWN, cmd)
        return cmd
    }

    /**
     * Exits spectate mode (`/spoff`):
     * - Checks if chat is open first; if closed, prompts "Открой чат" (and auto-clicks if enabled).
     * - Once `/spoff` is sent, closes Panel 2 and leaves only Panel 1 active for reports.
     */
    fun triggerSpoff(): String? {
        val target = _state.value.panel2Report ?: return null
        val cmd = ReportParser.buildSpoffCommand()
        executeOrQueueQuickAction(target, CommandType.SPOFF, cmd)
        return cmd
    }

    private fun executeOrQueueQuickAction(target: ReportItem, type: CommandType, cmd: String) {
        val now = clock()
        val current = _state.value
        val chatOpen = current.chatInputActive
        val isSpoff = type == CommandType.SPOFF

        if (!chatOpen) {
            _state.update { st ->
                st.copy(
                    pendingQuickCommand = cmd,
                    pendingQuickCommandType = type,
                    chatPromptMessage = "Открой чат",
                    lastChatEventLabel = "Открой чат для $cmd",
                    commandLog = prependLog(
                        st.commandLog,
                        CommandEvent(
                            timestampMs = now,
                            type = type,
                            command = cmd,
                            playerId = target.playerId,
                            nick = target.nick,
                            delivery = CommandDeliveryState.BLOCKED_NO_CHAT,
                            note = "Чат закрыт — ждём открытия чата"
                        )
                    )
                )
            }
            if (current.settings.autoClickEnabled) {
                onRequestAutoClickChat?.invoke(0L)
            }
            return
        }

        val completedRecord = if (isSpoff) target.copy(status = ReportStatus.COMPLETED, lastCommand = cmd) else null
        _state.update { st ->
            val updatedQueue = if (isSpoff) {
                st.queue.map { if (it.queueId == target.queueId) completedRecord!! else it }
            } else {
                st.queue.map { if (it.queueId == target.queueId) it.copy(lastCommand = cmd) else it }
            }
            val nextPending = if (isSpoff) {
                updatedQueue.firstOrNull {
                    it.status != ReportStatus.COMPLETED && it.status != ReportStatus.SKIPPED
                }
            } else null

            st.copy(
                pendingQuickCommand = null,
                pendingQuickCommandType = null,
                chatPromptMessage = null,
                panel2Visible = if (isSpoff) false else st.panel2Visible,
                panel2ReportId = if (isSpoff) null else st.panel2ReportId,
                activeReportId = if (isSpoff) nextPending?.queueId else st.activeReportId,
                processedCount = if (isSpoff) st.processedCount + 1 else st.processedCount,
                queue = updatedQueue,
                lastChatEventLabel = "Отправлено $cmd",
                commandLog = prependLog(
                    st.commandLog,
                    CommandEvent(
                        timestampMs = now,
                        type = type,
                        command = cmd,
                        playerId = target.playerId,
                        nick = target.nick,
                        delivery = CommandDeliveryState.SENT_AUTO,
                        note = if (isSpoff) "Выход из слежки • меню закрыто" else "Команда отправлена"
                    )
                )
            )
        }
        completedRecord?.let { onHistoryRecord?.invoke(it) }
        onCommandReadyForGame?.invoke(cmd, true)
    }

    // ---- Custom Reply Presets CRUD (empty by default) ----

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
        val created = ReplyPreset(
            id = UUID.randomUUID().toString(),
            title = cleanTitle,
            text = cleanText,
            enterSpec = enterSpec
        )
        updateSettings { st ->
            st.copy(
                replyPresets = st.replyPresets + created,
                selectedPresetId = created.id,
                replyTemplate = created.text
            )
        }
        return created
    }

    fun updateReplyPresetSpec(presetId: String, enterSpec: Boolean) {
        updateSettings { st ->
            st.copy(
                replyPresets = st.replyPresets.map {
                    if (it.id == presetId) it.copy(enterSpec = enterSpec) else it
                }
            )
        }
    }

    fun deleteReplyPreset(presetId: String) {
        updateSettings { st ->
            val remaining = st.replyPresets.filterNot { it.id == presetId }
            val nextSelected = if (st.selectedPresetId == presetId) remaining.firstOrNull() else st.activePreset
            st.copy(
                replyPresets = remaining,
                selectedPresetId = nextSelected?.id,
                replyTemplate = nextSelected?.text.orEmpty()
            )
        }
    }

    fun clearQueue() {
        _state.update {
            it.copy(
                queue = emptyList(),
                activeReportId = null,
                panel2Visible = false,
                panel2ReportId = null,
                pendingCommand = null,
                pendingQuickCommand = null,
                pendingQuickCommandType = null,
                chatPromptMessage = null,
                lastChatEventLabel = "Чат закрыт"
            )
        }
        recentSignatures.clear()
    }

    fun clearLog() {
        _state.update { it.copy(commandLog = emptyList()) }
    }

    fun updateDetectionZone(newZone: NormalizedRect) {
        val safeZone = newZone.clamped()
        updateSettings { settings ->
            val p1Clamped = DetectionZoneGeometry.clampOutsideZone(settings.panel1Placement.toRect(), safeZone)
            val p2Clamped = DetectionZoneGeometry.clampOutsideZone(settings.panel2Placement.toRect(), safeZone)
            settings.copy(
                detectionZone = safeZone,
                panel1Placement = settings.panel1Placement.copy(
                    x = p1Clamped.rect.left,
                    y = p1Clamped.rect.top,
                    width = p1Clamped.rect.width,
                    height = p1Clamped.rect.height
                ),
                panel2Placement = settings.panel2Placement.copy(
                    x = p2Clamped.rect.left,
                    y = p2Clamped.rect.top,
                    width = p2Clamped.rect.width,
                    height = p2Clamped.rect.height
                )
            )
        }
    }

    fun updatePanel1Placement(placement: PanelPlacement) {
        val zone = _state.value.settings.detectionZone
        val clamped = DetectionZoneGeometry.clampOutsideZone(placement.toRect(), zone)
        val safePlacement = placement.copy(
            x = clamped.rect.left,
            y = clamped.rect.top,
            width = clamped.rect.width,
            height = clamped.rect.height
        )
        _state.update { st ->
            val updated = st.settings.copy(panel1Placement = safePlacement)
            onSettingsPersist?.invoke(updated)
            st.copy(
                settings = updated,
                overlapWarning = if (clamped.wasRepositioned) {
                    "Панель сдвинута: не перекрывает зону чата"
                } else null
            )
        }
    }

    fun updatePanel2Placement(placement: PanelPlacement) {
        val zone = _state.value.settings.detectionZone
        val clamped = DetectionZoneGeometry.clampOutsideZone(placement.toRect(), zone)
        val safePlacement = placement.copy(
            x = clamped.rect.left,
            y = clamped.rect.top,
            width = clamped.rect.width,
            height = clamped.rect.height
        )
        _state.update { st ->
            val updated = st.settings.copy(panel2Placement = safePlacement)
            onSettingsPersist?.invoke(updated)
            st.copy(
                settings = updated,
                overlapWarning = if (clamped.wasRepositioned) {
                    "Меню действий сдвинуто: не перекрывает зону чата"
                } else null
            )
        }
    }

    fun dismissOverlapWarning() {
        _state.update { it.copy(overlapWarning = null) }
    }

    fun togglePanel1Collapsed() {
        updateSettings { st ->
            st.copy(panel1Placement = st.panel1Placement.copy(collapsed = !st.panel1Placement.collapsed))
        }
    }

    fun togglePanel1Locked() {
        updateSettings { st ->
            st.copy(panel1Placement = st.panel1Placement.copy(locked = !st.panel1Placement.locked))
        }
    }

    fun togglePanel2Locked() {
        updateSettings { st ->
            st.copy(panel2Placement = st.panel2Placement.copy(locked = !st.panel2Placement.locked))
        }
    }

    fun adjustPanel1Scale(delta: Float) {
        updateSettings { st ->
            val newScale = (st.panel1Placement.scale + delta).coerceIn(0.75f, 1.65f)
            st.copy(panel1Placement = st.panel1Placement.copy(scale = newScale))
        }
    }

    fun cyclePanel1Size() {
        updateSettings { st ->
            val nextScale = when {
                st.panel1Placement.scale < 0.95f -> 1.0f
                st.panel1Placement.scale < 1.15f -> 1.25f
                st.panel1Placement.scale < 1.40f -> 1.45f
                else -> 0.85f
            }
            val nextSize = when {
                nextScale < 0.95f -> PanelSize.SMALL
                nextScale < 1.2f -> PanelSize.MEDIUM
                else -> PanelSize.LARGE
            }
            st.copy(panel1Placement = st.panel1Placement.copy(size = nextSize, scale = nextScale))
        }
    }

    fun saveAutoClickPoints(chatPoint: NormalizedPoint, inputPoint: NormalizedPoint, enable: Boolean = true) {
        updateSettings { st ->
            st.copy(
                autoClickEnabled = enable,
                autoClickChatPoint = chatPoint.clamped(),
                autoClickInputPoint = inputPoint.clamped()
            )
        }
    }

    fun requestManualAutoClickChat() {
        if (_state.value.settings.autoClickEnabled) {
            onRequestAutoClickChat?.invoke(0L)
        }
    }

    fun resetLayout() {
        updateSettings { st ->
            st.copy(
                detectionZone = BaranSettings.DEFAULT_DETECTION_ZONE,
                panel1Placement = BaranSettings.DEFAULT_PANEL_1,
                panel2Placement = BaranSettings.DEFAULT_PANEL_2
            )
        }
    }

    fun updateSettings(transform: (BaranSettings) -> BaranSettings) {
        _state.update { st ->
            val updated = transform(st.settings).copy(soundEnabled = false)
            onSettingsPersist?.invoke(updated)
            st.copy(settings = updated)
        }
    }

    fun setOverlayServiceRunning(running: Boolean) {
        _state.update { it.copy(overlayServiceRunning = running) }
    }

    fun setAccessibilityConnected(connected: Boolean) {
        _state.update { it.copy(accessibilityConnected = connected) }
    }

    fun setCustomKeyboardConnected(connected: Boolean) {
        _state.update { it.copy(customKeyboardConnected = connected) }
    }

    fun setZoneSelectorActive(active: Boolean) {
        _state.update { it.copy(zoneSelectorActive = active, autoClickSetupActive = if (active) false else it.autoClickSetupActive) }
    }

    fun setAutoClickSetupActive(active: Boolean) {
        _state.update { it.copy(autoClickSetupActive = active, zoneSelectorActive = if (active) false else it.zoneSelectorActive) }
    }

    fun updateForegroundContext(
        packageName: String?,
        chatNodeCount: Int,
        lastScannedPreview: String? = _state.value.lastScannedPreview
    ) {
        val current = _state.value
        if (current.lastForegroundPackage == packageName &&
            current.detectedChatNodeCount == chatNodeCount &&
            current.lastScannedPreview == lastScannedPreview
        ) {
            return
        }
        _state.update {
            it.copy(
                lastForegroundPackage = packageName,
                detectedChatNodeCount = chatNodeCount,
                lastScannedPreview = lastScannedPreview
            )
        }
    }

    private fun pruneOldSignatures(nowMs: Long) {
        val windowMs = _state.value.settings.duplicateWindowSec * 1000L
        val iterator = recentSignatures.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (nowMs - entry.value > windowMs) {
                iterator.remove()
            }
        }
    }

    private fun prependLog(log: List<CommandEvent>, event: CommandEvent): List<CommandEvent> {
        return (listOf(event) + log).take(MAX_LOG_ITEMS)
    }

    companion object {
        private const val MAX_LOG_ITEMS = 80
    }
}
