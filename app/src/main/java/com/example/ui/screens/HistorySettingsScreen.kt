package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.example.ui.theme.AmberPrimary
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalEmerald

@Composable
fun HistorySettingsScreen(
    state: SessionUiState,
    history: List<ReportHistoryEntity>,
    onUpdateSettings: ((BaranSettings) -> BaranSettings) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = state.settings

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Настройки команд и защиты",
                subtitle = "Конфигурация шаблона /ans, фильтров и сигналов"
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
                    OutlinedTextField(
                        value = s.replyTemplate,
                        onValueChange = { value ->
                            onUpdateSettings { it.copy(replyTemplate = value) }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reply_template_input"),
                        label = { Text("Шаблон ответа /ans <ID>") },
                        maxLines = 3,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AmberPrimary,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedLabelColor = AmberBright,
                            cursorColor = AmberPrimary
                        )
                    )

                    Text(
                        text = "Пример: /ans 38 ${s.replyTemplate.trim()}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = AmberBright
                    )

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
                        subtitle = "Вставляет команду только если поле ввода Grand Mobile активно",
                        checked = s.autoSendWhenChatActive,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(autoSendWhenChatActive = checked) }
                        }
                    )
                    SettingToggleRow(
                        title = "Звуковой сигнал нового репорта",
                        subtitle = "Короткий сигнал при добавлении обращения в очередь",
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
