package com.example.data

import java.util.Locale

/**
 * Strict deterministic parser for Grand Mobile player reports.
 *
 * Accepts real reports:
 * - Viktor_Baran[38]: помогите, меня убивают
 * - Alex_Miller[125]: игрок нарушает правила
 * - [12:40:12] [РЕПОРТ] Player_Test[7]: здравствуйте, нужна помощь
 * - Репорт от Alex_Miller[125]: застрял в текстурах
 *
 * Strictly ignores non-report chats:
 * - AntiCheat / Античит alerts
 * - Other admins' replies & admin chat / punishment broadcasts
 * - VIP chat / Premium / Gold / Sponsor / etc.
 * - Family, org, faction, radio, news, ads, OOC/IC/RP/system messages
 * - Unknown bracketed chat tags like [VIP], [A], [AC], [FAM], [ORG], [R], [F], [AD], etc.
 */
object ReportParser {

    // Must start directly with Nick[ID]: message (after stripping timestamps and explicit report tags).
    private val REPORT_REGEX = Regex(
        pattern = """^([A-Za-zА-Яа-яЁё][A-Za-zА-Яа-яЁё0-9_.]{1,31})\s*\[(\d{1,5})]\s*:\s*(.+)$"""
    )

    // Allowed leading prefixes ONLY: bare or bracketed timestamps and explicit report labels.
    private val ALLOWED_PREFIX_REGEX = Regex(
        pattern = """^(?:\d{1,2}:\d{2}(?::\d{2})?\s+|\[\d{1,2}:\d{2}(?::\d{2})?]\s*|\(\d{1,2}:\d{2}\)\s*|\[(?:РЕПОРТ|REPORT|ЖАЛОБА|ЖБ|REP)]\s*|(?:Репорт|Жалоба|Report)\s*(?:от\s+|:?\s+))+""",
        option = RegexOption.IGNORE_CASE
    )

    // Detects ANY remaining bracket tag ([Elite VIP], [VIP], [Античит-Warning], [FAM], etc.)
    // OR angle-bracket tag (<ADM>, <HELPER>, etc.) OR admin level badge like "(3) " or "(6) ".
    private val DISALLOWED_TAG_REGEX = Regex(
        pattern = """^(?:[^\p{L}\p{N}\s]+\s*)*(?:\[[^]]+]|<[^>]+>|\(\d{1,2}\))\s*"""
    )

    // Detects bare/embedded VIP or AntiCheat bracket tags even if OCR adds leading icons/chars.
    private val DISALLOWED_ANY_VIP_OR_AC_TAG = Regex(
        pattern = """\[[^]]*(?:vip|вип|античит|anticheat|warning|админ|admin|adm|fam|org|gov|news|helper|mod)[^]]*]|<\s*(?:adm|admin|a|vip|ac|mod|helper|spec|event)[^>]*>""",
        option = RegexOption.IGNORE_CASE
    )

    // Substrings anywhere in line that mark AntiCheat, VIP chat, admin replies, or system logs.
    private val BLOCKED_SUBSTRINGS = listOf(
        // Commands & echoes
        "/ans", "/spoff", "/sp ", "/slap", "/spawn", "/pm ", "/ban ", "/mute ", "/jail ", "/kick ", "/warn ",
        // AntiCheat
        "античит", "античит-warning", "anti-cheat", "anticheat", "автокик", "подозрение на чит",
        "подозревается в чит", "подозревается в использовании", "кикнут за подозрение",
        "обнаружен чит", "speedhack", "flyhack", "aimbot", "airbreak", "gm hack", "wallhack",
        "cheat detected", "сработал античит", "анти-чит", "код кика", "код ошибки античита",
        "warning]",
        // Admin replies, admin chat & admin bot actions
        "<adm>", ">>>", "grd_bot", "grnd_bot", "администратор", "мл. администратор", "ст. администратор", "гл. администратор",
        "куратор администрации", "ответ от ", "ответил ", "ответила ", "ответил игроку",
        "ответила игроку", "ответ на репорт", "на ваш репорт", "админ чат", "админ-чат",
        "admin chat", "вы ответили", "вы телепортировали", "вы зашли в слежку", "вы вышли из слежки",
        "вы выдали", "вы наказали", "вы посадили", "вы замутили", "вы забанили", "вы кикнули",
        "вы подбросили", "подбросил игрока", "заспавнил игрока", "забанил игрока", "замутил игрока",
        "посадил игрока", "кикнул игрока", "выдал предупреждение", "принял репорт", "взял репорт",
        "следит за ", "answered ", "replied to ", "->", "=>", "»", "→",
        "по вашему обращению", "работаем по вашему", "работает по вашему", "иду на помощь",
        "приятной игры", "киллов за ",
        // VIP & donor chats
        "elite vip", "premium vip", "gold vip", "platinum vip", "diamond vip", "titan vip",
        "sponsor vip", "vip чат", "vip-чат", "вип чат", "вип-чат", "vip:", "вип:", "[vip]", "[вип]",
        "[vip+", "[premium]", "[премиум]", "[gold]", "[silver]", "[bronze]", "[platinum]",
        "[diamond]", "[titan]", "[sponsor]", "[спонсор]", "[legend]", "[легенда]", "[elite]",
        // Other chats & system channels
        "семейный чат", "чат семьи", "чат фракции", "фракционный чат", "объявление:",
        "реклама:", "рация", "департамент", "новости", "мероприятие", "гос. новост",
        "сервер ", "внимание! ", "системное уведомление", "вы подключились", "соединение установлено",
        "игрок покинул", "игрок вышел", "телепортировал вас", "получил мут", "получил бан",
        "получил джаил", "получил варн", "отправил объявление", "ожидайте ответа"
    )

    // Blocked bracket prefixes (case-insensitive) even if embedded cleanly.
    private val BLOCKED_PREFIXES = listOf(
        "[a]", "[adm]", "[admin]", "[адм]", "[админ]", "[ac]", "[античит]", "[vip]", "[вип]", "[v]",
        "[fam]", "[family]", "[семья]", "[org]", "[орг]", "[frac]", "[фрак]", "[f]", "[r]", "[d]",
        "[g]", "[b]", "[s]", "[w]", "[c]", "[n]", "[ooc]", "[ic]", "[me]", "[do]", "[try]",
        "[news]", "[ad]", "[gov]", "[event]", "[мп]", "[server]", "[sys]", "[system]", "[info]",
        "[warn]", "[mute]", "[jail]", "[ban]", "[kick]", "[market]", "[trade]", "[global]", "[local]",
        "[helper]", "[хелпер]", "[mod]", "[модер]", "[spec]", "[спек]"
    )

    // Reserved/system nick names that are never players sending a report.
    private val BLOCKED_NICKS = setOf(
        "anticheat", "античит", "admin", "админ", "администратор", "administrator",
        "system", "система", "server", "сервер", "vip", "вип", "news", "новости",
        "helper", "хелпер", "bot", "бот", "console", "консоль", "support", "поддержка",
        "moderator", "модератор", "event", "ивент", "info", "инфо", "reklama", "реклама"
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

        // Check blocked prefixes first
        if (BLOCKED_PREFIXES.any { lower.startsWith(it) || lower.contains(" $it") }) {
            return ParseOutcome(
                rawInput = rawLine,
                isFilteredOut = true,
                errorReason = "Чат отфильтрован (VIP / античит / админ / фракция)"
            )
        }

        // Block any VIP/AntiCheat/Admin bracket or angle-bracket tags anywhere in line
        if (DISALLOWED_ANY_VIP_OR_AC_TAG.containsMatchIn(trimmed)) {
            return ParseOutcome(
                rawInput = rawLine,
                isFilteredOut = true,
                errorReason = "Отфильтровано: VIP / античит / админ-чат"
            )
        }

        // Check blocked keywords (AntiCheat, Admin reply, VIP, etc.)
        if (BLOCKED_SUBSTRINGS.any { lower.contains(it) }) {
            return ParseOutcome(
                rawInput = rawLine,
                isFilteredOut = true,
                errorReason = "Отфильтровано (античит / ответ админа / VIP / система)"
            )
        }

        // Strip only bare/bracketed timestamps and explicit report prefixes
        val cleaned = trimmed.replace(ALLOWED_PREFIX_REGEX, "").trim()

        // Any other leading bracket tag ([Elite VIP], [Античит-Warning]), <ADM>, or (lvl) badge is NOT a report!
        if (DISALLOWED_TAG_REGEX.containsMatchIn(cleaned)) {
            return ParseOutcome(
                rawInput = rawLine,
                isFilteredOut = true,
                errorReason = "Отфильтровано: посторонний тег чата"
            )
        }

        val match = REPORT_REGEX.find(cleaned)
            ?: return ParseOutcome(
                rawInput = rawLine,
                errorReason = "Не формат репорта. Нужно: Nick_Name[ID]: текст"
            )

        val nick = match.groupValues[1].trim()
        val idString = match.groupValues[2].trim()
        val body = match.groupValues[3].trim()

        val nickLower = nick.lowercase(Locale.ROOT)
        if (nickLower in BLOCKED_NICKS || nickLower.startsWith("admin_") || nickLower.startsWith("adm_") ||
            nickLower.contains("anticheat") || nickLower.contains("античит") || nickLower.contains("vip")
        ) {
            return ParseOutcome(
                rawInput = rawLine,
                isFilteredOut = true,
                errorReason = "Отфильтровано: системный/служебный ник ($nick)"
            )
        }

        val playerId = idString.toIntOrNull()
        if (playerId == null || playerId < 0 || playerId > 99999) {
            return ParseOutcome(rawInput = rawLine, errorReason = "Некорректный ID игрока: $idString")
        }
        if (body.length < 2) {
            return ParseOutcome(rawInput = rawLine, errorReason = "Слишком короткий текст репорта")
        }

        // Ignore commands accidentally typed inside text like "/ans 38 ok"
        val bodyLower = body.lowercase(Locale.ROOT)
        if (bodyLower.startsWith("/ans") || bodyLower.startsWith("/sp") ||
            bodyLower.startsWith("/slap") || bodyLower.startsWith("/spawn")
        ) {
            return ParseOutcome(
                rawInput = rawLine,
                isFilteredOut = true,
                errorReason = "Отфильтровано: команда администратора"
            )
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

    const val DEFAULT_FOLLOW_ANS_TEXT = "Доброго времени, администрация работает по вашему обращению."

    fun buildPmCommand(playerId: Int, template: String): String {
        val cleanTemplate = template.trim()
        return if (cleanTemplate.isEmpty()) "" else "/pm $playerId $cleanTemplate"
    }

    fun buildAnsCommand(playerId: Int, template: String): String {
        val cleanTemplate = template.trim()
        return if (cleanTemplate.isEmpty()) "" else "/ans $playerId $cleanTemplate"
    }

    fun buildSpCommand(playerId: Int): String = "/sp $playerId"

    fun buildSpoffCommand(): String = "/spoff"

    fun buildSlapCommand(playerId: Int): String = "/slap $playerId"

    fun buildSpawnCommand(playerId: Int): String = "/spawn $playerId"

    private val OWN_ID_LABEL_REGEX = Regex(
        pattern = """(?:\bID\b|\bид\b|№)\s*[:=\-]?\s*\(?\s*(\d{1,5})\s*\)?""",
        option = RegexOption.IGNORE_CASE
    )
    private val OWN_ID_BRACKET_REGEX = Regex(
        pattern = """(?:\[|\()\s*(\d{1,5})\s*(?:\]|\))"""
    )
    private val DATE_OR_TIME_REGEX = Regex(
        pattern = """\b\d{1,2}[./:-]\d{1,2}(?:[./:-]\d{2,4})?\b"""
    )

    /**
     * Extracts the player's own ID from text inside the user-selected small ID zone
     * (usually contains nick, date, and "ID: 229" or "ID: (229)").
     */
    fun extractOwnPlayerId(rawText: String): String? {
        if (rawText.isBlank()) return null
        val normalized = rawText.replace('\u00A0', ' ').trim()

        // Priority 1: explicit "ID: 229" / "ID: (229)" / "ИД 229"
        OWN_ID_LABEL_REGEX.find(normalized)?.groupValues?.getOrNull(1)?.let { digits ->
            if (digits.toIntOrNull() != null) return digits
        }

        // Strip dates/times (e.g. 26.12.2026, 14:15) before fallback checks
        val withoutDates = normalized.replace(DATE_OR_TIME_REGEX, " ").trim()

        // Priority 2: bracketed/parenthesized ID like "Nick (229)" or "Nick[229]"
        OWN_ID_BRACKET_REGEX.find(withoutDates)?.groupValues?.getOrNull(1)?.let { digits ->
            if (digits.toIntOrNull() != null) return digits
        }

        return null
    }
}
