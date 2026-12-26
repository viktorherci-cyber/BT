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
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.BaranSettings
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
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.OnAmber
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SignalEmeraldContainer

@Composable
fun HistorySettingsScreen(
    state: SessionUiState,
    history: List<ReportHistoryEntity>,
    onUpdateSettings: ((BaranSettings) -> BaranSettings) -> Unit,
    onSelectPreset: (String) -> Unit,
    onAddPreset: (title: String, text: String, enterSpec: Boolean) -> Unit,
    onTogglePresetSpec: (presetId: String, enterSpec: Boolean) -> Unit,
    onDeletePreset: (String) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = state.settings
    var newTitle by remember { mutableStateOf("") }
    var newText by remember { mutableStateOf("") }
    var newEnterSpec by remember { mutableStateOf(true) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Custom Replies & enterSpec Checkbox Manager
        item {
            SectionHeader(
                title = "Свои ответы и вход в спек",
                subtitle = "Отметьте галочку, если после ответа нужно заходить в /sp"
            )
        }

        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(),
                shape = RoundedCornerShape(18.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, AmberPrimary.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Добавить свой ответ",
                        style = MaterialTheme.typography.titleSmall,
                        color = AmberBright
                    )
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("preset_title_input"),
                        label = { Text("Короткое название (например: Иду в спек)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AmberPrimary,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedLabelColor = AmberBright,
                            cursorColor = AmberPrimary
                        )
                    )
                    OutlinedTextField(
                        value = newText,
                        onValueChange = { newText = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("preset_text_input"),
                        label = { Text("Текст ответа для /ans <ID>") },
                        maxLines = 3,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AmberPrimary,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedLabelColor = AmberBright,
                            cursorColor = AmberPrimary
                        )
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { newEnterSpec = !newEnterSpec }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = newEnterSpec,
                            onCheckedChange = { newEnterSpec = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = SignalEmerald,
                                checkmarkColor = ObsidianBg,
                                uncheckedColor = InkMuted
                            ),
                            modifier = Modifier.testTag("new_preset_spec_checkbox")
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "После ответа заходить в спек (/sp)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = InkPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (newEnterSpec) {
                                    "Включено: после /ans откроется /sp и панель быстрых действий"
                                } else {
                                    "Выключено: репорт закроется сразу после /ans без входа в /sp"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (newEnterSpec) SignalEmerald else InkMuted
                            )
                        }
                    }

                    Button(
                        onClick = {
                            if (newTitle.isNotBlank() && newText.isNotBlank()) {
                                onAddPreset(newTitle, newText, newEnterSpec)
                                newTitle = ""
                                newText = ""
                                newEnterSpec = true
                            }
                        },
                        enabled = newTitle.isNotBlank() && newText.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("add_preset_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AmberPrimary,
                            contentColor = OnAmber
                        )
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Сохранить ответ", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // Existing saved presets with live checkbox & active selection
        items(s.replyPresets, key = { it.id }) { preset ->
            val isSelected = preset.id == s.selectedPresetId
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize()
                    .clickable { onSelectPreset(preset.id) }
                    .testTag("preset_card_${preset.id}"),
                shape = RoundedCornerShape(16.dp),
                color = if (isSelected) AmberContainer.copy(alpha = 0.55f) else ObsidianSurface,
                border = BorderStroke(
                    1.dp,
                    if (isSelected) AmberPrimary else ObsidianBorder
                )
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = if (isSelected) "Выбран" else "Выбрать ответ",
                                tint = if (isSelected) AmberBright else InkMuted,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = preset.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = InkPrimary,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (s.replyPresets.size > 1) {
                            IconButton(
                                onClick = { onDeletePreset(preset.id) },
                                modifier = Modifier.testTag("delete_preset_${preset.id}")
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = "Удалить ответ",
                                    tint = SignalCrimson,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = "/ans 38 ${preset.text}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = InkSecondary
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onTogglePresetSpec(preset.id, !preset.enterSpec) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = preset.enterSpec,
                                onCheckedChange = { checked -> onTogglePresetSpec(preset.id, checked) },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = SignalEmerald,
                                    checkmarkColor = ObsidianBg,
                                    uncheckedColor = InkMuted
                                ),
                                modifier = Modifier.testTag("preset_spec_checkbox_${preset.id}")
                            )
                            Text(
                                text = "Заходить в спек (/sp)",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (preset.enterSpec) SignalEmerald else InkMuted,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        StatusPill(
                            label = if (preset.enterSpec) "СО СПЕКОМ" else "БЕЗ СПЕКА",
                            activeColor = if (preset.enterSpec) SignalEmerald else InkMuted,
                            containerColor = if (preset.enterSpec) SignalEmeraldContainer else ObsidianSurfaceHigh
                        )
                    }
                }
            }
        }

        // General settings
        item {
            Spacer(modifier = Modifier.height(4.dp))
            SectionHeader(
                title = "Настройки защиты и звуков",
                subtitle = "Охват приложений, звуковые эффекты и дубликаты"
            )
        }

        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SettingToggleRow(
                        title = "Ловить во всех приложениях",
                        subtitle = "Работает в Google, Chrome, Telegram, заметках и Grand Mobile",
                        checked = s.scanAllApps,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(scanAllApps = checked) }
                        }
                    )
                    SettingToggleRow(
                        title = "Искать по всему экрану",
                        subtitle = "Игнорировать рамку выбранной зоны",
                        checked = s.scanFullScreen,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(scanFullScreen = checked) }
                        }
                    )

                    OutlinedTextField(
                        value = s.targetPackageFilter,
                        onValueChange = { value ->
                            onUpdateSettings { it.copy(targetPackageFilter = value) }
                        },
                        enabled = !s.scanAllApps,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("package_filter_input"),
                        label = {
                            Text(
                                if (s.scanAllApps) "Фильтр пакетов (отключён — ловятся все)"
                                else "Пакеты игры (через запятую)"
                            )
                        },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AmberPrimary,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedLabelColor = AmberBright,
                            cursorColor = AmberPrimary
                        )
                    )

                    SettingToggleRow(
                        title = "Автозаполнение при открытом чате",
                        subtitle = "Вставляет команду только если поле ввода активно",
                        checked = s.autoSendWhenChatActive,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(autoSendWhenChatActive = checked) }
                        }
                    )
                    SettingToggleRow(
                        title = "Звуковые эффекты",
                        subtitle = "Синтезированные сигналы для репортов, команд и ошибок",
                        checked = s.soundEnabled,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(soundEnabled = checked) }
                        }
                    )
                    SettingToggleRow(
                        title = "Вибрация",
                        subtitle = "Тактильный отклик при поступлении репорта",
                        checked = s.vibrationEnabled,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(vibrationEnabled = checked) }
                        }
                    )

                    Column {
                        Text(
                            text = "Окно блокировки дубликатов: ${s.duplicateWindowSec} сек",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                        Slider(
                            value = s.duplicateWindowSec.toFloat(),
                            onValueChange = { v ->
                                onUpdateSettings { it.copy(duplicateWindowSec = v.toInt()) }
                            },
                            valueRange = 15f..300f,
                            colors = SliderDefaults.colors(
                                thumbColor = AmberPrimary,
                                activeTrackColor = AmberPrimary
                            )
                        )
                    }
                }
            }
        }

        // Local history section
        item {
            Spacer(modifier = Modifier.height(4.dp))
            SectionHeader(
                title = "История обращений (${history.size})",
                subtitle = "Хранится локально на устройстве",
                trailing = {
                    if (history.isNotEmpty()) {
                        OutlinedButton(
                            onClick = onClearHistory,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("clear_history_button"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Очистить", color = SignalCrimson, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            )
        }

        if (history.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianBorder)
                ) {
                    Text(
                        text = "Завершённые и пропущенные репорты появятся здесь автоматически.",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkMuted,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(history, key = { it.queueId }) { entry ->
                val status = ReportStatus.entries.firstOrNull { it.name == entry.status } ?: ReportStatus.COMPLETED
                val (fg, bg) = statusColors(status)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${entry.nick} • ID ${entry.playerId}",
                                style = MaterialTheme.typography.titleSmall,
                                color = InkPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            StatusPill(label = status.labelRu, activeColor = fg, containerColor = bg)
                        }
                        Text(
                            text = entry.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = entry.lastCommand ?: "—",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = AmberBright,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = formatTime(entry.timestampMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = InkMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, color = InkPrimary)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = InkMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianBg,
                checkedTrackColor = SignalEmerald
            )
        )
    }
}
