package com.example.data

import java.util.Locale

/**
 * Deterministic parser for Grand Mobile report chat messages.
 *
 * Examples supported:
 * - Viktor_Baran[38]: помогите, меня убивают
 * - Alex_Miller[125]: игрок нарушает правила
 * - Player_Test[7]: здравствуйте, нужна помощь
 * - [12:40:12] [РЕПОРТ] Viktor_Baran[38]: помогите, меня убивают
 * - Репорт от Alex_Miller [125] : застрял в текстурах
 */
object ReportParser {

    // Matches optional prefix tags/timestamps, then Nick (Latin/Cyrillic/digits/._-),
    // then [ID] (1..5 digits), then colon and report message body.
    private val REPORT_REGEX = Regex(
        pattern = """(?:^|\s)([A-Za-zА-Яа-яЁё][A-Za-zА-Яа-яЁё0-9_.]{1,31})\s*\[(\d{1,5})]\s*:\s*(.+)$"""
    )

    // Removes leading timestamps like [12:34:56] or (12:34) and tags like [РЕПОРТ] / [R]
    private val PREFIX_CLEAN_REGEX = Regex(
        pattern = """^(?:\[\d{1,2}:\d{2}(?::\d{2})?]\s*|\(\d{1,2}:\d{2}\)\s*|\[(?:РЕПОРТ|REPORT|ЖАЛОБА|REP|R)]\s*|(?:Репорт|Жалоба|Report)\s+от\s+)+""",
        option = RegexOption.IGNORE_CASE
    )

    // Filters out system echoes so our own /ans /sp /slap /spawn lines are never parsed as reports
    private val SYSTEM_IGNORE_PREFIXES = listOf(
        "/ans", "/sp", "/slap", "/spawn", "администратор ", "вы ответили ", "вы телепортировали"
    )

    fun parseLine(rawLine: String, nowMs: Long = System.currentTimeMillis()): ParseOutcome {
        val trimmed = rawLine
            .replace('\u00A0', ' ')
            .replace(Regex("""\s+"""), " ")
            .trim()

        if (trimmed.isEmpty()) {
            return ParseOutcome(rawInput = rawLine, errorReason = "Пустая строка")
        }

        val lower = trimmed.lowercase(Locale.ROOT)
        if (SYSTEM_IGNORE_PREFIXES.any { lower.startsWith(it) }) {
            return ParseOutcome(
                rawInput = rawLine,
                errorReason = "Системное сообщение или команда администратора"
            )
        }

        val cleaned = trimmed.replace(PREFIX_CLEAN_REGEX, "").trim()
        val match = REPORT_REGEX.find(cleaned)
            ?: return ParseOutcome(
                rawInput = rawLine,
                errorReason = "Формат не распознан. Ожидается: Nick_Name[ID]: текст"
            )

        val nick = match.groupValues[1].trim()
        val idString = match.groupValues[2].trim()
        val body = match.groupValues[3].trim()

        val playerId = idString.toIntOrNull()
        if (playerId == null || playerId < 0 || playerId > 99999) {
            return ParseOutcome(rawInput = rawLine, errorReason = "Некорректный ID игрока: $idString")
        }
        if (body.isEmpty()) {
            return ParseOutcome(rawInput = rawLine, errorReason = "Пустой текст обращения")
        }

        val signature = buildSignature(nick, playerId, body)
        val item = ReportItem(
            nick = nick,
            playerId = playerId,
            text = body,
            rawLine = trimmed,
            signature = signature,
            timestampMs = nowMs
        )
        return ParseOutcome(rawInput = rawLine, report = item)
    }

    fun parseMultiline(block: String, nowMs: Long = System.currentTimeMillis()): List<ParseOutcome> {
        return block
            .split('\n', '\r')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { parseLine(it, nowMs) }
    }

    fun buildSignature(nick: String, playerId: Int, text: String): String {
        val normNick = nick.lowercase(Locale.ROOT).trim()
        val normText = text.lowercase(Locale.ROOT)
            .replace(Regex("""\s+"""), " ")
            .trim()
        return "$normNick|$playerId|$normText"
    }

    fun buildAnsCommand(playerId: Int, template: String): String {
        val cleanTemplate = template.trim().ifEmpty { BaranSettings.DEFAULT_REPLY_TEMPLATE }
        return "/ans $playerId $cleanTemplate"
    }

    fun buildSpCommand(playerId: Int): String = "/sp $playerId"

    fun buildSlapCommand(playerId: Int): String = "/slap $playerId"

    fun buildSpawnCommand(playerId: Int): String = "/spawn $playerId"
}
