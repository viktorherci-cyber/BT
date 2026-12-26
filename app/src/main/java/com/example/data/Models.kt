package com.example.data

import java.util.UUID

enum class ReportStatus(val labelRu: String) {
    PENDING("Новый репорт"),
    ACCEPTED_WAITING_ANS("Принят • ждёт /ans"),
    ANS_SENT_WAITING_CHAT_REOPEN("Ответ отправлен • ждёт чат"),
    SP_READY_CONFIRM("Подтвердите /sp"),
    SP_SENT_QUICK_ACTIONS("Быстрые действия активны"),
    COMPLETED("Завершён"),
    SKIPPED("Пропущен")
}

enum class PanelSize(val labelRu: String, val scaleFactor: Float) {
    SMALL("Компакт", 0.86f),
    MEDIUM("Средний", 1.0f),
    LARGE("Крупный", 1.15f)
}

enum class CommandType(val labelRu: String) {
    ANS("/ans"),
    SP("/sp"),
    SLAP("/slap"),
    SPAWN("/spawn"),
    SYSTEM("СИСТЕМА"),
    PARSER("ПАРСЕР")
}

enum class CommandDeliveryState(val labelRu: String) {
    PREPARED("Подготовлена"),
    SENT_AUTO("Отправлена авто"),
    SENT_MANUAL("Подтверждена"),
    BLOCKED_NO_CHAT("Ждёт чат"),
    IGNORED_DUPLICATE("Дубликат"),
    INFO("Инфо")
}

data class ReportItem(
    val queueId: String = UUID.randomUUID().toString(),
    val nick: String,
    val playerId: Int,
    val text: String,
    val rawLine: String,
    val signature: String,
    val status: ReportStatus = ReportStatus.PENDING,
    val timestampMs: Long = System.currentTimeMillis(),
    val lastCommand: String? = null
)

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
    val size: PanelSize = PanelSize.MEDIUM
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
    val errorReason: String? = null
)

data class BaranSettings(
    val replyTemplate: String = DEFAULT_REPLY_TEMPLATE,
    val soundEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val autoSendWhenChatActive: Boolean = true,
    val reliableChatDetection: Boolean = true,
    val duplicateWindowSec: Int = 90,
    val scanAllApps: Boolean = true,
    val scanFullScreen: Boolean = false,
    val targetPackageFilter: String = DEFAULT_TARGET_PACKAGES,
    val showZoneOverlay: Boolean = false,
    val detectionZone: NormalizedRect = DEFAULT_DETECTION_ZONE,
    val panel1Placement: PanelPlacement = DEFAULT_PANEL_1,
    val panel2Placement: PanelPlacement = DEFAULT_PANEL_2
) {
    val allowedPackages: Set<String>
        get() = targetPackageFilter
            .split(",", ";", "\n")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()

    companion object {
        const val DEFAULT_REPLY_TEMPLATE = "Доброго времени, администрация работает по вашему обращению."
        const val DEFAULT_TARGET_PACKAGES = "com.grand.mobile, com.grandmobile, com.grand.rp"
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
            height = 0.34f,
            collapsed = false,
            size = PanelSize.MEDIUM
        )
        val DEFAULT_PANEL_2 = PanelPlacement(
            x = 0.64f,
            y = 0.30f,
            width = 0.33f,
            height = 0.38f,
            collapsed = false,
            size = PanelSize.MEDIUM
        )
    }
}

data class SessionUiState(
    val queue: List<ReportItem> = emptyList(),
    val activeReportId: String? = null,
    val panel2Visible: Boolean = false,
    val panel2ReportId: String? = null,
    val pendingCommand: String? = null,
    val chatInputActive: Boolean = false,
    val lastChatEventLabel: String = "Чат закрыт",
    val lastParseOutcome: ParseOutcome? = null,
    val commandLog: List<CommandEvent> = emptyList(),
    val overlapWarning: String? = null,
    val overlayServiceRunning: Boolean = false,
    val accessibilityConnected: Boolean = false,
    val zoneSelectorActive: Boolean = false,
    val lastForegroundPackage: String? = null,
    val lastScannedPreview: String? = null,
    val detectedChatNodeCount: Int = 0,
    val processedCount: Int = 0,
    val skippedCount: Int = 0,
    val duplicateBlockedCount: Int = 0,
    val settings: BaranSettings = BaranSettings()
) {
    /**
     * Current report shown in Panel 1 (active accepted report, or first pending item in queue).
     */
    val primaryReport: ReportItem?
        get() = queue.firstOrNull { it.queueId == activeReportId }
            ?: queue.firstOrNull { it.status != ReportStatus.COMPLETED && it.status != ReportStatus.SKIPPED }

    /**
     * Pending reports waiting behind the active report.
     */
    val pendingQueue: List<ReportItem>
        get() = queue.filter { it.status == ReportStatus.PENDING }

    /**
     * Strict ID isolation: Panel 2 ALWAYS binds to the active accepted report's own record.
     * It never retains a stale ID from a previous report.
     */
    val panel2Report: ReportItem?
        get() {
            if (!panel2Visible) return null
            val targetId = panel2ReportId ?: return null
            val report = queue.firstOrNull { it.queueId == targetId } ?: return null
            if (report.status != ReportStatus.SP_SENT_QUICK_ACTIONS) return null
            return report
        }
}
