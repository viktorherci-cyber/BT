package com.example.data

import java.util.UUID

enum class ReportStatus(val labelRu: String) {
    PENDING("Новый репорт"),
    ACCEPTED_WAITING_ANS("Ждёт открытия чата (/ans)"),
    ANS_SENT_WAITING_CHAT_REOPEN("Откройте чат для /sp"),
    SP_READY_CONFIRM("Ждёт открытия чата (/sp)"),
    SP_SENT_QUICK_ACTIONS("Слежка активна"),
    COMPLETED("Завершён"),
    SKIPPED("Пропущен")
}

enum class PanelSize(val labelRu: String, val scaleFactor: Float) {
    SMALL("Компакт", 0.85f),
    MEDIUM("Средний", 1.0f),
    LARGE("Крупный", 1.2f)
}

enum class CommandType(val labelRu: String) {
    ANS("/ans"),
    SP("/sp"),
    SPOFF("/spoff"),
    SLAP("/slap"),
    SPAWN("/spawn"),
    SYSTEM("СИСТЕМА"),
    PARSER("ПАРСЕР")
}

enum class CommandDeliveryState(val labelRu: String) {
    PREPARED("Подготовлена"),
    SENT_AUTO("Отправлена"),
    SENT_MANUAL("Подтверждена"),
    BLOCKED_NO_CHAT("Открой чат"),
    IGNORED_DUPLICATE("Дубликат"),
    IGNORED_FILTER("Фильтр"),
    INFO("Инфо")
}

data class ReplyPreset(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val text: String,
    val enterSpec: Boolean = true
)

data class ReportItem(
    val queueId: String = UUID.randomUUID().toString(),
    val nick: String,
    val playerId: Int,
    val text: String,
    val rawLine: String,
    val signature: String,
    val status: ReportStatus = ReportStatus.PENDING,
    val timestampMs: Long = System.currentTimeMillis(),
    val lastCommand: String? = null,
    val enterSpec: Boolean = true,
    val selectedReplyText: String? = null
)

data class NormalizedPoint(
    val x: Float,
    val y: Float
) {
    fun clamped(): NormalizedPoint = NormalizedPoint(
        x = x.coerceIn(0.02f, 0.98f),
        y = y.coerceIn(0.02f, 0.98f)
    )
}

data class NormalizedRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height

    fun clamped(): NormalizedRect {
        val safeW = width.coerceIn(0.12f, 0.90f)
        val safeH = height.coerceIn(0.10f, 0.75f)
        val safeL = left.coerceIn(0f, 1f - safeW)
        val safeT = top.coerceIn(0f, 1f - safeH)
        return NormalizedRect(safeL, safeT, safeW, safeH)
    }

    fun intersects(other: NormalizedRect, padding: Float = 0.01f): Boolean {
        return left < (other.right + padding) &&
            (right + padding) > other.left &&
            top < (other.bottom + padding) &&
            (bottom + padding) > other.top
    }
}

data class PanelPlacement(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val collapsed: Boolean = false,
    val size: PanelSize = PanelSize.MEDIUM,
    val scale: Float = 1.0f,
    val locked: Boolean = false
) {
    fun toRect(): NormalizedRect = NormalizedRect(x, y, width, height)
}

data class CommandEvent(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val type: CommandType,
    val command: String,
    val playerId: Int?,
    val nick: String?,
    val delivery: CommandDeliveryState,
    val note: String = ""
)

data class ParseOutcome(
    val rawInput: String,
    val report: ReportItem? = null,
    val isDuplicate: Boolean = false,
    val isFilteredOut: Boolean = false,
    val errorReason: String? = null
)

data class BaranSettings(
    val replyTemplate: String = "",
    val replyPresets: List<ReplyPreset> = emptyList(),
    val selectedPresetId: String? = null,
    val soundEnabled: Boolean = false,
    val vibrationEnabled: Boolean = true,
    val autoSendWhenChatActive: Boolean = true,
    val reliableChatDetection: Boolean = true,
    val duplicateWindowSec: Int = 90,
    val scanAllApps: Boolean = true,
    val scanFullScreen: Boolean = false,
    val targetPackageFilter: String = DEFAULT_TARGET_PACKAGES,
    val showZoneOverlay: Boolean = false,
    val autoClickEnabled: Boolean = false,
    val autoClickChatPoint: NormalizedPoint = DEFAULT_AUTOCLICK_CHAT_POINT,
    val autoClickInputPoint: NormalizedPoint = DEFAULT_AUTOCLICK_INPUT_POINT,
    val autoClickDelayMs: Int = DEFAULT_AUTOCLICK_DELAY_MS,
    val detectionZone: NormalizedRect = DEFAULT_DETECTION_ZONE,
    val panel1Placement: PanelPlacement = DEFAULT_PANEL_1,
    val panel2Placement: PanelPlacement = DEFAULT_PANEL_2
) {
    /**
     * Currently selected user-authored reply preset, or null if user has not added/selected any.
     * Never invents unwanted default replies.
     */
    val activePreset: ReplyPreset?
        get() = replyPresets.firstOrNull { it.id == selectedPresetId }
            ?: replyPresets.firstOrNull()

    val allowedPackages: Set<String>
        get() = targetPackageFilter
            .split(",", ";", "\n")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()

    companion object {
        const val DEFAULT_TARGET_PACKAGES = "com.grand.mobile, com.grandmobile, com.grand.rp"
        const val DEFAULT_AUTOCLICK_DELAY_MS = 90
        val LEGACY_DEFAULT_PRESET_IDS = setOf(
            "preset_work_spec",
            "preset_help_nospec",
            "preset_forum_nospec"
        )
        val DEFAULT_AUTOCLICK_CHAT_POINT = NormalizedPoint(x = 0.22f, y = 0.72f)
        val DEFAULT_AUTOCLICK_INPUT_POINT = NormalizedPoint(x = 0.48f, y = 0.88f)
        val DEFAULT_DETECTION_ZONE = NormalizedRect(
            left = 0.03f,
            top = 0.56f,
            width = 0.58f,
            height = 0.30f
        )
        val DEFAULT_PANEL_1 = PanelPlacement(
            x = 0.04f,
            y = 0.04f,
            width = 0.56f,
            height = 0.32f,
            collapsed = false,
            size = PanelSize.MEDIUM,
            scale = 1.0f,
            locked = false
        )
        val DEFAULT_PANEL_2 = PanelPlacement(
            x = 0.64f,
            y = 0.26f,
            width = 0.33f,
            height = 0.38f,
            collapsed = false,
            size = PanelSize.MEDIUM,
            scale = 1.0f,
            locked = false
        )
    }
}

data class SessionUiState(
    val queue: List<ReportItem> = emptyList(),
    val activeReportId: String? = null,
    val panel2Visible: Boolean = false,
    val panel2ReportId: String? = null,
    val pendingCommand: String? = null,
    val pendingQuickCommand: String? = null,
    val pendingQuickCommandType: CommandType? = null,
    val chatInputActive: Boolean = false,
    val chatPromptMessage: String? = null,
    val lastChatEventLabel: String = "Чат закрыт",
    val lastParseOutcome: ParseOutcome? = null,
    val commandLog: List<CommandEvent> = emptyList(),
    val overlapWarning: String? = null,
    val overlayServiceRunning: Boolean = false,
    val accessibilityConnected: Boolean = false,
    val customKeyboardConnected: Boolean = false,
    val zoneSelectorActive: Boolean = false,
    val autoClickSetupActive: Boolean = false,
    val lastForegroundPackage: String? = null,
    val lastScannedPreview: String? = null,
    val detectedChatNodeCount: Int = 0,
    val processedCount: Int = 0,
    val skippedCount: Int = 0,
    val duplicateBlockedCount: Int = 0,
    val filteredBlockedCount: Int = 0,
    val settings: BaranSettings = BaranSettings()
) {
    val primaryReport: ReportItem?
        get() = queue.firstOrNull { it.queueId == activeReportId }
            ?: queue.firstOrNull { it.status != ReportStatus.COMPLETED && it.status != ReportStatus.SKIPPED }

    val pendingQueue: List<ReportItem>
        get() = queue.filter { it.status == ReportStatus.PENDING }

    val panel2Report: ReportItem?
        get() {
            if (!panel2Visible) return null
            val targetId = panel2ReportId ?: return null
            val report = queue.firstOrNull { it.queueId == targetId } ?: return null
            if (report.status != ReportStatus.SP_SENT_QUICK_ACTIONS) return null
            return report
        }
}
