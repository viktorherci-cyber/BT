package com.example.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Single source of truth coordinating report parsing, deduplication, multi-report queue,
 * strict per-report ID isolation, Panel 1 & Panel 2 lifecycles, and Grand Mobile chat state.
 *
 * Shared across:
 * - Main UI & Test Mode
 * - BaranOverlayService (real WindowManager floating windows)
 * - BaranAccessibilityService (real chat reading & safe command injection)
 */
class BaranSessionEngine(
    initialSettings: BaranSettings = BaranSettings(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val onHistoryRecord: ((ReportItem) -> Unit)? = null,
    private val onNewReportAlert: ((ReportItem, BaranSettings) -> Unit)? = null,
    private val onSettingsPersist: ((BaranSettings) -> Unit)? = null,
    private val onCommandReadyForGame: ((String, Boolean) -> Unit)? = null
) {

    private val _state = MutableStateFlow(SessionUiState(settings = initialSettings))
    val state: StateFlow<SessionUiState> = _state.asStateFlow()

    // Tracks recently seen normalized signatures to prevent duplicate reports inside window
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
        val shouldAlert = true

        _state.update { current ->
            val newQueue = current.queue + parsed
            val newActiveId = current.activeReportId ?: parsed.queueId
            current.copy(
                queue = newQueue,
                activeReportId = newActiveId,
                lastParseOutcome = outcome,
                commandLog = prependLog(
                    current.commandLog,
                    CommandEvent(
                        timestampMs = now,
                        type = CommandType.PARSER,
                        command = "${parsed.nick}[${parsed.playerId}]: ${parsed.text}",
                        playerId = parsed.playerId,
                        nick = parsed.nick,
                        delivery = CommandDeliveryState.INFO,
                        note = "Добавлен в очередь #${newQueue.count { it.status != ReportStatus.COMPLETED && it.status != ReportStatus.SKIPPED }} ($sourceLabel)"
                    )
                )
            )
        }

        if (shouldAlert) {
            onNewReportAlert?.invoke(parsed, _state.value.settings)
        }
        return outcome
    }

    fun acceptReport(queueId: String? = null) {
        val current = _state.value
        val target = if (queueId != null) {
            current.queue.firstOrNull { it.queueId == queueId }
        } else {
            current.primaryReport
        } ?: return

        if (target.status == ReportStatus.COMPLETED || target.status == ReportStatus.SKIPPED) return

        val ansCommand = ReportParser.buildAnsCommand(target.playerId, current.settings.replyTemplate)
        val canAutoSend = current.chatInputActive && current.settings.autoSendWhenChatActive
        val nextStatus = if (canAutoSend) {
            ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN
        } else {
            ReportStatus.ACCEPTED_WAITING_ANS
        }

        val now = clock()
        // Strictly reset Panel 2 whenever switching/accepting a report so old IDs can NEVER leak
        _state.update { st ->
            val updatedQueue = st.queue.map { item ->
                when {
                    item.queueId == target.queueId -> item.copy(
                        status = nextStatus,
                        lastCommand = ansCommand
                    )
                    // Demote any previously active incomplete item? No — preserve pending items;
                    // if a different report was in active quick-actions, mark it completed cleanly.
                    st.activeReportId != null &&
                        st.activeReportId != target.queueId &&
                        item.queueId == st.activeReportId &&
                        item.status != ReportStatus.PENDING &&
                        item.status != ReportStatus.SKIPPED &&
                        item.status != ReportStatus.COMPLETED -> item.copy(status = ReportStatus.COMPLETED)
                    else -> item
                }
            }
            val delivery = if (canAutoSend) {
                CommandDeliveryState.SENT_AUTO
            } else {
                CommandDeliveryState.PREPARED
            }
            val note = if (canAutoSend) {
                "Чат активен: /ans отправлена автоматически. После закрытия и повторного открытия чата будет /sp ${target.playerId}"
            } else {
                "Принят ID ${target.playerId}. Откройте чат игры для отправки /ans"
            }

            st.copy(
                queue = updatedQueue,
                activeReportId = target.queueId,
                panel2Visible = false,
                panel2ReportId = null,
                pendingCommand = if (canAutoSend) null else ansCommand,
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
        onHistoryRecord?.invoke(completedItem)
    }

    /**
     * Called when Grand Mobile chat input becomes active (either from AccessibilityService or Test Mode).
     */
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
                val ansCmd = ReportParser.buildAnsCommand(active.playerId, current.settings.replyTemplate)
                val autoSend = reliableDetection && current.settings.autoSendWhenChatActive
                _state.update { st ->
                    st.copy(
                        chatInputActive = true,
                        lastChatEventLabel = if (autoSend) "Чат открыт • /ans отправлен" else "Чат открыт • подтвердите /ans",
                        pendingCommand = ansCmd,
                        queue = if (autoSend) {
                            st.queue.map {
                                if (it.queueId == active.queueId) {
                                    it.copy(status = ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN, lastCommand = ansCmd)
                                } else it
                            }
                        } else st.queue,
                        commandLog = prependLog(
                            st.commandLog,
                            CommandEvent(
                                timestampMs = now,
                                type = CommandType.ANS,
                                command = ansCmd,
                                playerId = active.playerId,
                                nick = active.nick,
                                delivery = if (autoSend) CommandDeliveryState.SENT_AUTO else CommandDeliveryState.PREPARED,
                                note = if (autoSend) {
                                    "Поле ввода активно: /ans отправлена"
                                } else {
                                    "Ненадёжное определение чата — подтвердите отправку вручную"
                                }
                            )
                        )
                    )
                }
                onCommandReadyForGame?.invoke(ansCmd, autoSend)
            }

            ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN,
            ReportStatus.SP_READY_CONFIRM -> {
                val spCmd = ReportParser.buildSpCommand(active.playerId)
                if (!reliableDetection) {
                    // Safety rule: if chat reopen cannot be reliably verified,
                    // show "ПОДГОТОВИТЬ /SP" instead of sending blindly.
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
                onCommandReadyForGame?.invoke(spCmd, autoSend)
            }

            else -> {
                _state.update {
                    it.copy(chatInputActive = true, lastChatEventLabel = "Чат открыт")
                }
            }
        }
    }

    /**
     * Called when Grand Mobile closes the chat input after sending a message.
     */
    fun onChatInputClosed() {
        val current = _state.value
        val active = current.primaryReport
        val now = clock()
        _state.update { st ->
            val updatedQueue = if (active != null && active.status == ReportStatus.ACCEPTED_WAITING_ANS && st.pendingCommand?.startsWith("/ans") == true) {
                // If user manually sent /ans and Grand Mobile closed chat, advance to waiting reopen
                st.queue
            } else {
                st.queue
            }
            st.copy(
                chatInputActive = false,
                lastChatEventLabel = when (active?.status) {
                    ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN -> "Чат закрыт • откройте снова для /sp ${active.playerId}"
                    ReportStatus.SP_SENT_QUICK_ACTIONS -> "Чат закрыт • быстрые действия готовы"
                    else -> "Чат закрыт"
                },
                queue = updatedQueue,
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

    /**
     * Manual confirmation for /ans (when chat was closed or auto-send was disabled).
     */
    fun confirmAnsSent() {
        val current = _state.value
        val active = current.primaryReport ?: return
        val ansCmd = ReportParser.buildAnsCommand(active.playerId, current.settings.replyTemplate)
        val now = clock()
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
                        note = "Отправка /ans подтверждена вручную"
                    )
                )
            )
        }
        onCommandReadyForGame?.invoke(ansCmd, true)
    }

    /**
     * Explicit fallback button "ПОДГОТОВИТЬ /SP" (used when chat reopen detection isn't reliable
     * or user wants to prepare /sp manually without guessing).
     */
    fun prepareAndConfirmSp() {
        val current = _state.value
        val active = current.primaryReport ?: return
        val spCmd = ReportParser.buildSpCommand(active.playerId)
        val now = clock()

        _state.update { st ->
            st.copy(
                queue = st.queue.map {
                    if (it.queueId == active.queueId) {
                        it.copy(status = ReportStatus.SP_SENT_QUICK_ACTIONS, lastCommand = spCmd)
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
        onCommandReadyForGame?.invoke(spCmd, current.chatInputActive)
    }

    /**
     * Executes /slap <ID> strictly using the active Panel 2 report's ID.
     */
    fun triggerSlap(): String? {
        val target = _state.value.panel2Report ?: return null
        val cmd = ReportParser.buildSlapCommand(target.playerId)
        recordQuickAction(target, CommandType.SLAP, cmd)
        return cmd
    }

    /**
     * Executes /spawn <ID> strictly using the active Panel 2 report's ID.
     */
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
        onCommandReadyForGame?.invoke(cmd, canAuto)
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

    fun setZoneSelectorActive(active: Boolean) {
        _state.update { it.copy(zoneSelectorActive = active) }
    }

    fun updateForegroundContext(
        packageName: String?,
        chatNodeCount: Int,
        lastScannedPreview: String? = _state.value.lastScannedPreview
    ) {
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
