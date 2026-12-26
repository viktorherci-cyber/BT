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
 * Single source of truth coordinating report parsing, deduplication, multi-report queue,
 * custom reply presets with per-reply enterSpec checkbox, strict per-report ID isolation,
 * Panel 1 & Panel 2 lifecycles, and Grand Mobile chat state.
 */
class BaranSessionEngine(
    initialSettings: BaranSettings = BaranSettings(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val onHistoryRecord: ((ReportItem) -> Unit)? = null,
    private val onNewReportAlert: ((ReportItem, BaranSettings) -> Unit)? = null,
    private val onSettingsPersist: ((BaranSettings) -> Unit)? = null,
    private val onCommandReadyForGame: ((String, Boolean) -> Unit)? = null,
    private val onSoundCue: ((SoundCue, BaranSettings) -> Unit)? = null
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
                    commandLog = prependLog(
                        current.commandLog,
                        CommandEvent(
                            timestampMs = now,
                            type = CommandType.PARSER,
                            command = rawLine.trim().take(80),
                            playerId = null,
                            nick = null,
                            delivery = CommandDeliveryState.INFO,
                            note = outcome.errorReason ?: "Строка не распознана"
                        )
                    )
                )
            }
            onSoundCue?.invoke(SoundCue.ERROR, _state.value.settings)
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
            onSoundCue?.invoke(SoundCue.ERROR, _state.value.settings)
            return dupOutcome
        }

        recentSignatures[parsed.signature] = now
        val preset = _state.value.settings.activePreset
        val itemWithDefaults = parsed.copy(
            enterSpec = preset.enterSpec,
            selectedReplyText = preset.text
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
                        note = "Добавлен в очередь #${newQueue.count { it.status != ReportStatus.COMPLETED && it.status != ReportStatus.SKIPPED }} ($sourceLabel)"
                    )
                )
            )
        }

        onNewReportAlert?.invoke(itemWithDefaults, _state.value.settings)
        return outcome.copy(report = itemWithDefaults)
    }

    /**
     * Accepts a report using either the specified [presetId] or the currently active preset.
     * Each report strictly captures its own `enterSpec` flag and `selectedReplyText`.
     * - If `enterSpec == true`: after `/ans`, waits for chat reopen -> `/sp <ID>` -> Panel 2.
     * - If `enterSpec == false`: after `/ans`, completes directly without entering `/sp`.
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
            current.settings.replyPresets.firstOrNull { it.id == presetId } ?: current.settings.activePreset
        } else {
            current.settings.activePreset
        }

        val replyText = preset.text.ifBlank { BaranSettings.DEFAULT_REPLY_TEMPLATE }
        val shouldEnterSpec = preset.enterSpec
        val ansCommand = ReportParser.buildAnsCommand(target.playerId, replyText)
        val canAutoSend = current.chatInputActive && current.settings.autoSendWhenChatActive
        val now = clock()

        val finishedWithoutSpec = canAutoSend && !shouldEnterSpec
        val nextStatus = when {
            finishedWithoutSpec -> ReportStatus.COMPLETED
            canAutoSend && shouldEnterSpec -> ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN
            else -> ReportStatus.ACCEPTED_WAITING_ANS
        }

        var completedRecord: ReportItem? = null

        _state.update { st ->
            val updatedQueue = st.queue.map { item ->
                when {
                    item.queueId == target.queueId -> {
                        val updated = item.copy(
                            status = nextStatus,
                            lastCommand = ansCommand,
                            enterSpec = shouldEnterSpec,
                            selectedReplyText = replyText
                        )
                        if (finishedWithoutSpec) completedRecord = updated
                        updated
                    }
                    st.activeReportId != null &&
                        st.activeReportId != target.queueId &&
                        item.queueId == st.activeReportId &&
                        item.status != ReportStatus.PENDING &&
                        item.status != ReportStatus.SKIPPED &&
                        item.status != ReportStatus.COMPLETED -> item.copy(status = ReportStatus.COMPLETED)
                    else -> item
                }
            }

            val nextPendingAfterFinish = if (finishedWithoutSpec) {
                updatedQueue.firstOrNull {
                    it.status != ReportStatus.COMPLETED && it.status != ReportStatus.SKIPPED
                }
            } else null

            val delivery = if (canAutoSend) {
                CommandDeliveryState.SENT_AUTO
            } else {
                CommandDeliveryState.PREPARED
            }
            val specHint = if (shouldEnterSpec) "далее вход в /sp ${target.playerId}" else "без входа в спек"
            val note = when {
                finishedWithoutSpec -> "Чат активен: /ans отправлена ($specHint). Репорт завершён."
                canAutoSend -> "Чат активен: /ans отправлена ($specHint). Откройте чат снова для /sp ${target.playerId}"
                else -> "Принят ID ${target.playerId} • «${preset.title}» ($specHint)"
            }

            st.copy(
                queue = updatedQueue,
                activeReportId = if (finishedWithoutSpec) nextPendingAfterFinish?.queueId else target.queueId,
                panel2Visible = false,
                panel2ReportId = null,
                pendingCommand = if (canAutoSend) null else ansCommand,
                processedCount = if (finishedWithoutSpec) st.processedCount + 1 else st.processedCount,
                lastChatEventLabel = if (finishedWithoutSpec) {
                    "Ответ отправлен без спека • ID ${target.playerId} завершён"
                } else st.lastChatEventLabel,
                settings = if (presetId != null && preset.id != st.settings.selectedPresetId) {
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
                        delivery = delivery,
                        note = note
                    )
                )
            )
        }

        completedRecord?.let { onHistoryRecord?.invoke(it) }
        onSoundCue?.invoke(if (finishedWithoutSpec) SoundCue.SUCCESS else SoundCue.ACCEPT, _state.value.settings)
        onCommandReadyForGame?.invoke(ansCommand, canAutoSend)
    }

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
                skippedCount = st.skippedCount + 1,
                commandLog = prependLog(
                    st.commandLog,
                    CommandEvent(
                        timestampMs = now,
                        type = CommandType.SYSTEM,
                        command = "ПРОПУЩЕН ${target.nick}[${target.playerId}]",
                        playerId = target.playerId,
                        nick = target.nick,
                        delivery = CommandDeliveryState.INFO,
                        note = if (nextPending != null) {
                            "Следующий в очереди: ${nextPending.nick}[${nextPending.playerId}]"
                        } else {
                            "Очередь пуста"
                        }
                    )
                )
            )
        }
        onSoundCue?.invoke(SoundCue.SKIP, _state.value.settings)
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
                processedCount = st.processedCount + 1,
                commandLog = prependLog(
                    st.commandLog,
                    CommandEvent(
                        timestampMs = now,
                        type = CommandType.SYSTEM,
                        command = "ЗАВЕРШЁН ${target.nick}[${target.playerId}]",
                        playerId = target.playerId,
                        nick = target.nick,
                        delivery = CommandDeliveryState.INFO,
                        note = if (nextPending != null) {
                            "Переход к ${nextPending.nick}[${nextPending.playerId}]"
                        } else {
                            "Все обращения обработаны"
                        }
                    )
                )
            )
        }
        onSoundCue?.invoke(SoundCue.SUCCESS, _state.value.settings)
        onHistoryRecord?.invoke(completedItem)
    }

    fun onChatInputOpened(reliableDetection: Boolean = _state.value.settings.reliableChatDetection) {
        val now = clock()
        val current = _state.value
        val active = current.primaryReport

        if (active == null) {
            _state.update {
                it.copy(chatInputActive = true, lastChatEventLabel = "Чат открыт")
            }
            return
        }

        when (active.status) {
            ReportStatus.ACCEPTED_WAITING_ANS -> {
                val replyText = active.selectedReplyText ?: current.settings.activePreset.text
                val ansCmd = ReportParser.buildAnsCommand(active.playerId, replyText)
                val autoSend = reliableDetection && current.settings.autoSendWhenChatActive
                val finishNow = autoSend && !active.enterSpec

                var completedRecord: ReportItem? = null
                _state.update { st ->
                    val updatedQueue = if (autoSend) {
                        st.queue.map {
                            if (it.queueId == active.queueId) {
                                val nextStatus = if (finishNow) ReportStatus.COMPLETED else ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN
                                val updated = it.copy(status = nextStatus, lastCommand = ansCmd)
                                if (finishNow) completedRecord = updated
                                updated
                            } else it
                        }
                    } else st.queue

                    val nextPending = if (finishNow) {
                        updatedQueue.firstOrNull {
                            it.status != ReportStatus.COMPLETED && it.status != ReportStatus.SKIPPED
                        }
                    } else null

                    st.copy(
                        chatInputActive = true,
                        lastChatEventLabel = when {
                            finishNow -> "Чат открыт • /ans отправлен (без спека)"
                            autoSend -> "Чат открыт • /ans отправлен"
                            else -> "Чат открыт • подтвердите /ans"
                        },
                        pendingCommand = if (finishNow) null else ansCmd,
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
                                delivery = if (autoSend) CommandDeliveryState.SENT_AUTO else CommandDeliveryState.PREPARED,
                                note = when {
                                    finishNow -> "Ответ отправлен без входа в спек — репорт завершён"
                                    autoSend -> "Поле ввода активно: /ans отправлена"
                                    else -> "Ненадёжное определение чата — подтвердите отправку вручную"
                                }
                            )
                        )
                    )
                }
                completedRecord?.let { onHistoryRecord?.invoke(it) }
                if (autoSend) {
                    onSoundCue?.invoke(if (finishNow) SoundCue.SUCCESS else SoundCue.COMMAND, _state.value.settings)
                }
                onCommandReadyForGame?.invoke(ansCmd, autoSend)
            }

            ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN,
            ReportStatus.SP_READY_CONFIRM -> {
                if (!active.enterSpec) {
                    _state.update {
                        it.copy(chatInputActive = true, lastChatEventLabel = "Чат открыт (спек отключён для этого ответа)")
                    }
                    return
                }
                val spCmd = ReportParser.buildSpCommand(active.playerId)
                if (!reliableDetection) {
                    _state.update { st ->
                        st.copy(
                            chatInputActive = true,
                            lastChatEventLabel = "Чат под вопросом • нажмите «ПОДГОТОВИТЬ /SP»",
                            pendingCommand = spCmd,
                            queue = st.queue.map {
                                if (it.queueId == active.queueId) {
                                    it.copy(status = ReportStatus.SP_READY_CONFIRM, lastCommand = spCmd)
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
                                    delivery = CommandDeliveryState.BLOCKED_NO_CHAT,
                                    note = "Надёжность определения низкая: показана кнопка «ПОДГОТОВИТЬ /SP»"
                                )
                            )
                        )
                    }
                    return
                }

                val autoSend = current.settings.autoSendWhenChatActive
                _state.update { st ->
                    st.copy(
                        chatInputActive = true,
                        lastChatEventLabel = if (autoSend) "Чат повторно открыт • /sp ${active.playerId}" else "Чат открыт • ждёт подтверждения /sp",
                        pendingCommand = if (autoSend) null else spCmd,
                        panel2Visible = autoSend,
                        panel2ReportId = if (autoSend) active.queueId else null,
                        queue = st.queue.map {
                            if (it.queueId == active.queueId) {
                                it.copy(
                                    status = if (autoSend) ReportStatus.SP_SENT_QUICK_ACTIONS else ReportStatus.SP_READY_CONFIRM,
                                    lastCommand = spCmd
                                )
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
                                delivery = if (autoSend) CommandDeliveryState.SENT_AUTO else CommandDeliveryState.PREPARED,
                                note = if (autoSend) {
                                    "Панель «БЫСТРЫЕ ДЕЙСТВИЯ» открыта для ID ${active.playerId}"
                                } else {
                                    "Подтвердите отправку /sp ${active.playerId}"
                                }
                            )
                        )
                    )
                }
                if (autoSend) onSoundCue?.invoke(SoundCue.COMMAND, _state.value.settings)
                onCommandReadyForGame?.invoke(spCmd, autoSend)
            }

            else -> {
                _state.update {
                    it.copy(chatInputActive = true, lastChatEventLabel = "Чат открыт")
                }
            }
        }
    }

    fun onChatInputClosed() {
        val current = _state.value
        val active = current.primaryReport
        val now = clock()
        _state.update { st ->
            st.copy(
                chatInputActive = false,
                lastChatEventLabel = when (active?.status) {
                    ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN -> "Чат закрыт • откройте снова для /sp ${active.playerId}"
                    ReportStatus.SP_SENT_QUICK_ACTIONS -> "Чат закрыт • быстрые действия готовы"
                    else -> "Чат закрыт"
                },
                commandLog = prependLog(
                    st.commandLog,
                    CommandEvent(
                        timestampMs = now,
                        type = CommandType.SYSTEM,
                        command = "CHAT_CLOSED",
                        playerId = active?.playerId,
                        nick = active?.nick,
                        delivery = CommandDeliveryState.INFO,
                        note = if (active?.status == ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN) {
                            "Ожидаем повторного открытия чата для /sp ${active.playerId}"
                        } else {
                            "Поле ввода чата закрыто"
                        }
                    )
                )
            )
        }
    }

    fun confirmAnsSent() {
        val current = _state.value
        val active = current.primaryReport ?: return
        val replyText = active.selectedReplyText ?: current.settings.activePreset.text
        val ansCmd = ReportParser.buildAnsCommand(active.playerId, replyText)
        val now = clock()

        if (!active.enterSpec) {
            val completedItem = active.copy(status = ReportStatus.COMPLETED, lastCommand = ansCmd)
            _state.update { st ->
                val updatedQueue = st.queue.map {
                    if (it.queueId == active.queueId) completedItem else it
                }
                val nextPending = updatedQueue.firstOrNull {
                    it.status != ReportStatus.COMPLETED && it.status != ReportStatus.SKIPPED
                }
                st.copy(
                    queue = updatedQueue,
                    activeReportId = nextPending?.queueId,
                    panel2Visible = false,
                    panel2ReportId = null,
                    pendingCommand = null,
                    chatInputActive = false,
                    processedCount = st.processedCount + 1,
                    lastChatEventLabel = "Ответ отправлен без входа в спек • ID ${active.playerId} завершён",
                    commandLog = prependLog(
                        st.commandLog,
                        CommandEvent(
                            timestampMs = now,
                            type = CommandType.ANS,
                            command = ansCmd,
                            playerId = active.playerId,
                            nick = active.nick,
                            delivery = CommandDeliveryState.SENT_MANUAL,
                            note = "Галочка «Заходить в спек» выключена — репорт закрыт без /sp"
                        )
                    )
                )
            }
            onHistoryRecord?.invoke(completedItem)
            onSoundCue?.invoke(SoundCue.SUCCESS, _state.value.settings)
            onCommandReadyForGame?.invoke(ansCmd, true)
            return
        }

        val nextStatus = if (current.settings.reliableChatDetection) {
            ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN
        } else {
            ReportStatus.SP_READY_CONFIRM
        }
        val nextPending = if (nextStatus == ReportStatus.SP_READY_CONFIRM) {
            ReportParser.buildSpCommand(active.playerId)
        } else null

        _state.update { st ->
            st.copy(
                queue = st.queue.map {
                    if (it.queueId == active.queueId) {
                        it.copy(status = nextStatus, lastCommand = ansCmd)
                    } else it
                },
                pendingCommand = nextPending,
                chatInputActive = false,
                lastChatEventLabel = if (nextStatus == ReportStatus.SP_READY_CONFIRM) {
                    "Подтверждён /ans • нажмите «ПОДГОТОВИТЬ /SP»"
                } else {
                    "Чат закрыт • откройте снова для /sp ${active.playerId}"
                },
                commandLog = prependLog(
                    st.commandLog,
                    CommandEvent(
                        timestampMs = now,
                        type = CommandType.ANS,
                        command = ansCmd,
                        playerId = active.playerId,
                        nick = active.nick,
                        delivery = CommandDeliveryState.SENT_MANUAL,
                        note = "Отправка /ans подтверждена • далее вход в /sp ${active.playerId}"
                    )
                )
            )
        }
        onSoundCue?.invoke(SoundCue.COMMAND, _state.value.settings)
        onCommandReadyForGame?.invoke(ansCmd, true)
    }

    fun prepareAndConfirmSp() {
        val current = _state.value
        val active = current.primaryReport ?: return
        val spCmd = ReportParser.buildSpCommand(active.playerId)
        val now = clock()

        _state.update { st ->
            st.copy(
                queue = st.queue.map {
                    if (it.queueId == active.queueId) {
                        it.copy(status = ReportStatus.SP_SENT_QUICK_ACTIONS, lastCommand = spCmd, enterSpec = true)
                    } else it
                },
                pendingCommand = spCmd,
                panel2Visible = true,
                panel2ReportId = active.queueId,
                lastChatEventLabel = "/sp ${active.playerId} подготовлен • быстрые действия открыты",
                commandLog = prependLog(
                    st.commandLog,
                    CommandEvent(
                        timestampMs = now,
                        type = CommandType.SP,
                        command = spCmd,
                        playerId = active.playerId,
                        nick = active.nick,
                        delivery = CommandDeliveryState.SENT_MANUAL,
                        note = "Подготовлен /sp ${active.playerId}. Панель «БЫСТРЫЕ ДЕЙСТВИЯ» активирована."
                    )
                )
            )
        }
        onSoundCue?.invoke(SoundCue.SUCCESS, _state.value.settings)
        onCommandReadyForGame?.invoke(spCmd, current.chatInputActive)
    }

    fun triggerSlap(): String? {
        val target = _state.value.panel2Report ?: return null
        val cmd = ReportParser.buildSlapCommand(target.playerId)
        recordQuickAction(target, CommandType.SLAP, cmd)
        return cmd
    }

    fun triggerSpawn(): String? {
        val target = _state.value.panel2Report ?: return null
        val cmd = ReportParser.buildSpawnCommand(target.playerId)
        recordQuickAction(target, CommandType.SPAWN, cmd)
        return cmd
    }

    private fun recordQuickAction(target: ReportItem, type: CommandType, cmd: String) {
        val now = clock()
        val canAuto = _state.value.chatInputActive && _state.value.settings.autoSendWhenChatActive
        _state.update { st ->
            st.copy(
                pendingCommand = cmd,
                queue = st.queue.map {
                    if (it.queueId == target.queueId) it.copy(lastCommand = cmd) else it
                },
                commandLog = prependLog(
                    st.commandLog,
                    CommandEvent(
                        timestampMs = now,
                        type = type,
                        command = cmd,
                        playerId = target.playerId,
                        nick = target.nick,
                        delivery = if (canAuto) CommandDeliveryState.SENT_AUTO else CommandDeliveryState.PREPARED,
                        note = if (canAuto) {
                            "Команда отправлена для ID ${target.playerId} (${target.nick})"
                        } else {
                            "Команда готова (буфер/подтверждение) для ID ${target.playerId} (${target.nick})"
                        }
                    )
                )
            )
        }
        onSoundCue?.invoke(SoundCue.COMMAND, _state.value.settings)
        onCommandReadyForGame?.invoke(cmd, canAuto)
    }

    // ---- Custom Reply Presets CRUD ----

    fun selectReplyPreset(presetId: String) {
        updateSettings { st ->
            val target = st.replyPresets.firstOrNull { it.id == presetId } ?: return@updateSettings st
            st.copy(selectedPresetId = target.id, replyTemplate = target.text)
        }
        onSoundCue?.invoke(SoundCue.COMMAND, _state.value.settings)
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
        onSoundCue?.invoke(SoundCue.SUCCESS, _state.value.settings)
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
        onSoundCue?.invoke(SoundCue.COMMAND, _state.value.settings)
    }

    fun deleteReplyPreset(presetId: String) {
        updateSettings { st ->
            if (st.replyPresets.size <= 1) return@updateSettings st
            val remaining = st.replyPresets.filterNot { it.id == presetId }
            val nextSelected = if (st.selectedPresetId == presetId) remaining.first() else st.activePreset
            st.copy(
                replyPresets = remaining,
                selectedPresetId = nextSelected.id,
                replyTemplate = nextSelected.text
            )
        }
        onSoundCue?.invoke(SoundCue.SKIP, _state.value.settings)
    }

    fun clearQueue() {
        _state.update {
            it.copy(
                queue = emptyList(),
                activeReportId = null,
                panel2Visible = false,
                panel2ReportId = null,
                pendingCommand = null,
                lastChatEventLabel = "Чат закрыт"
            )
        }
        recentSignatures.clear()
        onSoundCue?.invoke(SoundCue.SKIP, _state.value.settings)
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
                    "Панель 1 сдвинута: запрещено перекрывать зону отслеживания репортов"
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
                    "Панель 2 сдвинута: запрещено перекрывать зону отслеживания репортов"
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

    fun cyclePanel1Size() {
        updateSettings { st ->
            val next = when (st.panel1Placement.size) {
                PanelSize.SMALL -> PanelSize.MEDIUM
                PanelSize.MEDIUM -> PanelSize.LARGE
                PanelSize.LARGE -> PanelSize.SMALL
            }
            val (w, h) = when (next) {
                PanelSize.SMALL -> 0.46f to 0.28f
                PanelSize.MEDIUM -> 0.56f to 0.34f
                PanelSize.LARGE -> 0.68f to 0.40f
            }
            val clamped = DetectionZoneGeometry.clampOutsideZone(
                NormalizedRect(st.panel1Placement.x, st.panel1Placement.y, w, h),
                st.detectionZone
            ).rect
            st.copy(
                panel1Placement = st.panel1Placement.copy(
                    x = clamped.left,
                    y = clamped.top,
                    width = clamped.width,
                    height = clamped.height,
                    size = next
                )
            )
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
        onSoundCue?.invoke(SoundCue.SUCCESS, _state.value.settings)
    }

    fun updateSettings(transform: (BaranSettings) -> BaranSettings) {
        _state.update { st ->
            val updated = transform(st.settings)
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
        _state.update { it.copy(zoneSelectorActive = active) }
    }

    fun updateForegroundContext(
        packageName: String?,
        chatNodeCount: Int,
        lastScannedPreview: String? = _state.value.lastScannedPreview
    ) {
        val current = _state.value
        // Skip redundant emissions for better performance while scanning Google/games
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
