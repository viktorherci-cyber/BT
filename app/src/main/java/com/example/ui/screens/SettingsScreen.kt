package com.example.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.example.R
import com.example.data.BaranSettings
import com.example.data.PunishmentType
import com.example.data.ReportHistoryEntity
import com.example.data.ReportStatus
import com.example.data.SessionUiState
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.formatTime
import com.example.ui.components.statusColors
import com.example.ui.theme.AmberBright
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberPrimary
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.OnAmber
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalCrimsonContainer
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SignalEmeraldContainer

@Composable
fun SettingsScreen(
    state: SessionUiState,
    history: List<ReportHistoryEntity>,
    onUpdateSettings: ((BaranSettings) -> BaranSettings) -> Unit,
    onOpenMyIdZoneSelector: () -> Unit,
    onSelectPreset: (String) -> Unit,
    onAddPreset: (title: String, text: String, enterSpec: Boolean) -> Unit,
    onTogglePresetSpec: (presetId: String, enterSpec: Boolean) -> Unit,
    onDeletePreset: (String) -> Unit,
    onAddPunishmentTemplate: (type: PunishmentType, durationText: String, reason: String) -> Unit,
    onDeletePunishmentTemplate: (String) -> Unit,
    onTestReportLine: (String) -> Unit,
    onOpenAutoClickSetup: () -> Unit,
    onResetLayout: () -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = state.settings
    var newTitle by remember { mutableStateOf("") }
    var newText by remember { mutableStateOf("") }
    var newEnterSpec by remember { mutableStateOf(true) }
    var selectedPunishType by remember { mutableStateOf(PunishmentType.MUTE) }
    var punishDuration by remember { mutableStateOf("") }
    var punishReason by remember { mutableStateOf("") }
    var testLine by remember { mutableStateOf("") }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Auto-clicker fine tuning
        item {
            SectionHeader(
                title = "Автокликер чата",
                subtitle = "Две точки: 1 открывает чат, 2 открывает поле ввода"
            )
        }
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Пауза между нажатием 1 и 2: ${s.autoClickDelayMs} мс",
                        style = MaterialTheme.typography.titleSmall,
                        color = InkPrimary
                    )
                    Slider(
                        value = s.autoClickDelayMs.toFloat(),
                        onValueChange = { v -> onUpdateSettings { it.copy(autoClickDelayMs = v.toInt().coerceIn(40, 300)) } },
                        valueRange = 40f..300f,
                        colors = SliderDefaults.colors(thumbColor = SignalEmerald, activeTrackColor = SignalEmerald)
                    )
                    Button(
                        onClick = onOpenAutoClickSetup,
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AmberContainer, contentColor = AmberBright)
                    ) {
                        Icon(painterResource(R.drawable.ic_ui_touch_app), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Настроить точки поверх игры", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 2. Custom replies (EMPTY BY DEFAULT — only user's own replies!)
        item {
            SectionHeader(
                title = "Свои ответы (по желанию)",
                subtitle = "Если пусто — кнопка «СЛЕДИТЬ» сразу отправляет /sp ID"
            )
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth().animateContentSize(),
                shape = RoundedCornerShape(18.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, AmberPrimary.copy(alpha = 0.4f))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        label = { Text("Название") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("preset_title_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AmberPrimary,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedTextColor = InkPrimary,
                            unfocusedTextColor = InkPrimary
                        )
                    )
                    OutlinedTextField(
                        value = newText,
                        onValueChange = { newText = it },
                        label = { Text("Текст ответа (/pm ID ...)") },
                        modifier = Modifier.fillMaxWidth().testTag("preset_text_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AmberPrimary,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedTextColor = InkPrimary,
                            unfocusedTextColor = InkPrimary
                        )
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { newEnterSpec = !newEnterSpec },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = newEnterSpec,
                            onCheckedChange = { newEnterSpec = it },
                            colors = CheckboxDefaults.colors(checkedColor = SignalEmerald, checkmarkColor = ObsidianBg)
                        )
                        Text("После ответа заходить в спек (/sp)", color = InkPrimary, style = MaterialTheme.typography.bodySmall)
                    }
                    Button(
                        onClick = {
                            onAddPreset(newTitle, newText, newEnterSpec)
                            newTitle = ""
                            newText = ""
                        },
                        enabled = newTitle.isNotBlank() && newText.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(46.dp).testTag("add_preset_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AmberPrimary, contentColor = OnAmber)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Добавить ответ", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (s.replyPresets.isNotEmpty()) {
            items(s.replyPresets, key = { it.id }) { preset ->
                val selected = preset.id == s.activePreset?.id
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) SignalEmeraldContainer.copy(alpha = 0.25f) else ObsidianSurface,
                    border = BorderStroke(1.dp, if (selected) SignalEmerald else ObsidianBorder)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { onSelectPreset(preset.id) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = SignalEmerald,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else {
                                Icon(
                                    painter = painterResource(R.drawable.ic_ui_radio_unchecked),
                                    contentDescription = null,
                                    tint = InkMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(preset.title, color = InkPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            IconButton(onClick = { onDeletePreset(preset.id) }) {
                                Icon(painterResource(R.drawable.ic_ui_delete_outline), contentDescription = "Удалить", tint = SignalCrimson)
                            }
                        }
                        Text(preset.text, color = InkSecondary, style = MaterialTheme.typography.bodySmall)
                        Row(
                            modifier = Modifier.clickable { onTogglePresetSpec(preset.id, !preset.enterSpec) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = preset.enterSpec,
                                onCheckedChange = { onTogglePresetSpec(preset.id, it) },
                                colors = CheckboxDefaults.colors(checkedColor = SignalEmerald, checkmarkColor = ObsidianBg)
                            )
                            Text("Заходить в спек (/sp)", color = InkSecondary, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        // 2.5 My ID small zone reader for ME panel
        item {
            SectionHeader(
                title = "Зона моего ID (панель ME)",
                subtitle = "Выделите маленькую область с вашим ником, датой и ID"
            )
        }
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, if (s.myPlayerId.isNotEmpty()) SignalEmerald.copy(alpha = 0.45f) else ObsidianBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (s.myPlayerId.isNotEmpty()) "Обнаружен ID: ${s.myPlayerId}" else "ID пока не обнаружен",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (s.myPlayerId.isNotEmpty()) SignalEmerald else AmberBright,
                            fontWeight = FontWeight.Bold
                        )
                        StatusPill(
                            label = if (s.myIdZoneConfigured) "ЗОНА ЗАДАНА" else "НЕ НАСТРОЕНА",
                            activeColor = if (s.myIdZoneConfigured) SignalCyan else InkMuted,
                            containerColor = ObsidianSurfaceHigh
                        )
                    }
                    Button(
                        onClick = onOpenMyIdZoneSelector,
                        modifier = Modifier.fillMaxWidth().height(46.dp).testTag("select_my_id_zone_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = SignalEmeraldContainer, contentColor = SignalEmerald)
                    ) {
                        Text("Выбрать зону ID поверх игры", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 2.6 Custom Punishment Templates (EMPTY BY DEFAULT!)
        item {
            SectionHeader(
                title = "Шаблоны наказаний",
                subtitle = "Показываются в кнопке «НАКАЗАТЬ» при слежке (пусто по умолчанию)"
            )
        }
        item {
            Surface(
                modifier = Modifier.fillMaxWidth().animateContentSize(),
                shape = RoundedCornerShape(18.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, SignalCrimson.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PunishmentType.entries.forEach { type ->
                            val selected = selectedPunishType == type
                            Button(
                                onClick = { selectedPunishType = type },
                                modifier = Modifier.weight(1f).height(40.dp),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (selected) SignalCrimson else ObsidianSurfaceHigh,
                                    contentColor = if (selected) ObsidianBg else InkSecondary
                                )
                            ) {
                                Text(type.label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (selectedPunishType.requiresDuration) {
                        OutlinedTextField(
                            value = punishDuration,
                            onValueChange = { punishDuration = it.filter { ch -> ch.isDigit() }.take(4) },
                            label = {
                                Text(
                                    if (selectedPunishType == PunishmentType.BAN) "Срок (дней)"
                                    else "Срок (минут)"
                                )
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth().testTag("punish_duration_input"),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = SignalCrimson,
                                unfocusedBorderColor = ObsidianBorder,
                                focusedTextColor = InkPrimary,
                                unfocusedTextColor = InkPrimary
                            )
                        )
                    }

                    OutlinedTextField(
                        value = punishReason,
                        onValueChange = { punishReason = it },
                        label = { Text("Причина (например: 2.1 ОП)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("punish_reason_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SignalCrimson,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedTextColor = InkPrimary,
                            unfocusedTextColor = InkPrimary
                        )
                    )

                    val previewCmd = when {
                        selectedPunishType == PunishmentType.WARN ->
                            "/warn 40 ${punishReason.ifBlank { "Причина" }}"
                        selectedPunishType == PunishmentType.BAN ->
                            "/ban 40 ${punishDuration.ifBlank { "7" }} ${punishReason.ifBlank { "Причина" }}"
                        else ->
                            "${selectedPunishType.commandPrefix} 40 ${punishDuration.ifBlank { "25" }} ${punishReason.ifBlank { "2.1 ОП" }}"
                    }
                    Text(
                        text = "Пример: $previewCmd",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkMuted
                    )

                    val canAdd = punishReason.isNotBlank() &&
                        (!selectedPunishType.requiresDuration || (punishDuration.toIntOrNull() ?: 0) > 0)
                    Button(
                        onClick = {
                            onAddPunishmentTemplate(selectedPunishType, punishDuration, punishReason)
                            punishDuration = ""
                            punishReason = ""
                        },
                        enabled = canAdd,
                        modifier = Modifier.fillMaxWidth().height(46.dp).testTag("add_punish_template_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SignalCrimsonContainer,
                            contentColor = SignalCrimson
                        )
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Добавить шаблон ${selectedPunishType.label}", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (s.punishmentTemplates.isNotEmpty()) {
            items(s.punishmentTemplates, key = { "pun_${it.id}" }) { tpl ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianBorder)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(tpl.type.label, SignalCrimson, SignalCrimsonContainer)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(tpl.displayLabel(), color = InkPrimary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                            Text(tpl.buildCommand(40), color = InkMuted, style = MaterialTheme.typography.labelSmall)
                        }
                        IconButton(onClick = { onDeletePunishmentTemplate(tpl.id) }) {
                            Icon(painterResource(R.drawable.ic_ui_delete_outline), contentDescription = "Удалить", tint = SignalCrimson)
                        }
                    }
                }
            }
        }

        // 3. Report Filter Check (verify AntiCheat / VIP / Admin replies are blocked)
        item {
            SectionHeader(
                title = "Проверка фильтра репортов",
                subtitle = "Отсеиваются античит, VIP-чат, ответы админов и системные чаты"
            )
        }
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = testLine,
                        onValueChange = { testLine = it },
                        label = { Text("Вставьте строку чата") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("filter_test_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SignalCyan,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedTextColor = InkPrimary,
                            unfocusedTextColor = InkPrimary
                        )
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onTestReportLine(testLine) },
                            enabled = testLine.isNotBlank(),
                            modifier = Modifier.weight(1f).height(44.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = SignalCyan, contentColor = ObsidianBg)
                        ) { Text("Проверить", fontWeight = FontWeight.Bold) }
                        OutlinedButton(
                            onClick = { onTestReportLine("Viktor_Baran[38]: помогите, меня убивают") },
                            modifier = Modifier.weight(1f).height(44.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SignalEmerald.copy(alpha = 0.6f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalEmerald)
                        ) { Text("Тест репорт", fontWeight = FontWeight.Bold) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { onTestReportLine("[VIP] Alex_Rich[12]: куплю авто") },
                            modifier = Modifier.weight(1f).height(40.dp),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) { Text("VIP", style = MaterialTheme.typography.labelSmall, color = InkSecondary) }
                        OutlinedButton(
                            onClick = { onTestReportLine("[AC] AntiCheat[0]: подозрение на чит") },
                            modifier = Modifier.weight(1f).height(40.dp),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) { Text("Античит", style = MaterialTheme.typography.labelSmall, color = InkSecondary) }
                        OutlinedButton(
                            onClick = { onTestReportLine("Администратор Ivan[5] ответил Viktor_Baran[38]: иду") },
                            modifier = Modifier.weight(1f).height(40.dp),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) { Text("Админ", style = MaterialTheme.typography.labelSmall, color = InkSecondary) }
                    }
                    state.lastParseOutcome?.let { outcome ->
                        val color = when {
                            outcome.isFilteredOut -> SignalCyan
                            outcome.report != null -> SignalEmerald
                            else -> AmberBright
                        }
                        val label = when {
                            outcome.isFilteredOut -> "ОТСЕЯНО: ${outcome.errorReason}"
                            outcome.isDuplicate -> "ДУБЛИКАТ заблокирован"
                            outcome.report != null -> "ПОЙМАН: ${outcome.report.nick} [ID: ${outcome.report.playerId}]"
                            else -> outcome.errorReason.orEmpty()
                        }
                        Text(label, color = color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 4. General toggles (no sounds!)
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingSwitchRow("Ловить во всех приложениях", "Grand Mobile, Google, Chrome и др.", s.scanAllApps) { v ->
                        onUpdateSettings { it.copy(scanAllApps = v) }
                    }
                    SettingSwitchRow("Сканировать весь экран", "Без ограничения рамкой зоны", s.scanFullScreen) { v ->
                        onUpdateSettings { it.copy(scanFullScreen = v) }
                    }
                    SettingSwitchRow("Тихая вибрация на репорт", "Звуки полностью отключены", s.vibrationEnabled) { v ->
                        onUpdateSettings { it.copy(vibrationEnabled = v) }
                    }
                    OutlinedButton(
                        onClick = onResetLayout,
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, ObsidianBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = InkSecondary)
                    ) {
                        Icon(painterResource(R.drawable.ic_ui_restart_alt), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Сбросить позиции панелей и зоны")
                    }
                }
            }
        }

        // 5. History
        item {
            SectionHeader(
                title = "История (${history.size})",
                trailing = if (history.isNotEmpty()) {
                    {
                        OutlinedButton(
                            onClick = onClearHistory,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, SignalCrimson.copy(alpha = 0.5f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalCrimson)
                        ) { Text("Очистить", style = MaterialTheme.typography.labelSmall) }
                    }
                } else null
            )
        }
        items(history.take(30), key = { it.queueId }) { row ->
            val st = ReportStatus.entries.firstOrNull { it.name == row.status } ?: ReportStatus.COMPLETED
            val (fg, bg) = statusColors(st)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ObsidianSurfaceHigh,
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("${row.nick} [${row.playerId}]", color = InkPrimary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                        StatusPill(st.labelRu, fg, bg)
                    }
                    Text(row.text, color = InkSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(formatTime(row.timestampMs), color = InkMuted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = InkPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = InkMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedTrackColor = SignalEmerald, checkedThumbColor = ObsidianBg)
        )
    }
}
