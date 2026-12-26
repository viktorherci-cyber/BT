package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.ReportStatus
import com.example.data.SessionUiState
import com.example.ui.PermissionStatus
import com.example.ui.components.BaranEmblem
import com.example.ui.components.CommandPreviewPill
import com.example.ui.components.MetricTile
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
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
import com.example.ui.theme.SignalCyanContainer
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SignalEmeraldContainer

@Composable
fun DashboardScreen(
    state: SessionUiState,
    permissions: PermissionStatus,
    onToggleService: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenKeyboardSettings: () -> Unit,
    onShowKeyboardPicker: () -> Unit,
    onNotificationsResult: (Boolean) -> Unit,
    onNavigateToTestMode: () -> Unit,
    onNavigateToZoneConfig: () -> Unit,
    onOpenOnScreenZoneSelector: () -> Unit,
    onAcceptActive: () -> Unit,
    onSkipActive: () -> Unit,
    onPrepareSp: () -> Unit,
    onCopyCommand: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onNotificationsResult(granted)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Hero Command Banner
        item {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = ObsidianSurface,
                border = BorderStroke(
                    1.dp,
                    if (state.overlayServiceRunning) SignalEmerald.copy(alpha = 0.55f) else AmberPrimary.copy(alpha = 0.35f)
                )
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    AmberContainer.copy(alpha = 0.55f),
                                    ObsidianSurface,
                                    ObsidianBg
                                )
                            )
                        )
                        .padding(20.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            BaranEmblem(size = 54.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "BARAN TOOLS",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = InkPrimary,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Text(
                                    text = "Помощник администратора Grand Mobile",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSecondary
                                )
                            }
                            StatusPill(
                                label = if (state.overlayServiceRunning) "АКТИВЕН" else "ГОТОВ",
                                activeColor = if (state.overlayServiceRunning) SignalEmerald else AmberBright,
                                containerColor = if (state.overlayServiceRunning) SignalEmeraldContainer else AmberContainer,
                                pulse = state.overlayServiceRunning
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onToggleService,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("toggle_overlay_service_button"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (state.overlayServiceRunning) SignalCrimson else AmberPrimary,
                                    contentColor = if (state.overlayServiceRunning) InkPrimary else OnAmber
                                )
                            ) {
                                Icon(
                                    imageVector = if (state.overlayServiceRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (state.overlayServiceRunning) "СТОП ПАНЕЛЕЙ" else "ЗАПУСТИТЬ ПАНЕЛИ",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onNavigateToTestMode,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("open_test_mode_button"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = ObsidianSurfaceHigh,
                                    contentColor = SignalCyan
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Science,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Тест-режим", style = MaterialTheme.typography.labelLarge)
                            }
                            FilledTonalButton(
                                onClick = onOpenOnScreenZoneSelector,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("open_zone_config_button"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = ObsidianSurfaceHigh,
                                    contentColor = AmberBright
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CropFree,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Выбрать зону", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }

        // Metrics Strip
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    value = state.pendingQueue.size.toString(),
                    label = "В очереди",
                    accent = AmberBright,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    value = state.processedCount.toString(),
                    label = "Обработано",
                    accent = SignalEmerald,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    value = state.duplicateBlockedCount.toString(),
                    label = "Дубликатов",
                    accent = SignalCyan,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Active Report Card
        item {
            SectionHeader(
                title = "Текущий репорт",
                subtitle = if (state.panel2Report != null) "Панель быстрых действий активна одновременно" else "Ожидание или активная обработка"
            )
            Spacer(modifier = Modifier.height(8.dp))
            val active = state.primaryReport
            if (active == null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(ObsidianSurfaceHigh),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Layers,
                                contentDescription = null,
                                tint = InkMuted
                            )
                        }
                        Text(
                            text = "Очередь репортов пуста",
                            style = MaterialTheme.typography.titleSmall,
                            color = InkPrimary
                        )
                        Text(
                            text = "Проверьте распознавание и команды без игры в «Тест-режиме»",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkMuted
                        )
                    }
                }
            } else {
                val (fg, bg) = statusColors(active.status)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, fg.copy(alpha = 0.55f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = active.nick,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = InkPrimary
                                )
                                Text(
                                    text = "ID игрока: ${active.playerId}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AmberBright
                                )
                            }
                            StatusPill(
                                label = active.status.labelRu,
                                activeColor = fg,
                                containerColor = bg
                            )
                        }
                        Text(
                            text = active.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSecondary
                        )
                        state.pendingCommand?.let { cmd ->
                            CommandPreviewPill(
                                command = cmd,
                                onCopy = { onCopyCommand(cmd) }
                            )
                        }
                        val activePreset = state.settings.activePreset
                        Text(
                            text = "Ответ: «${activePreset.title}» • ${if (activePreset.enterSpec) "со входом в /sp" else "без входа в /sp"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (activePreset.enterSpec) SignalEmerald else InkMuted
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            when (active.status) {
                                ReportStatus.PENDING -> {
                                    Button(
                                        onClick = onAcceptActive,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = SignalEmerald,
                                            contentColor = ObsidianBg
                                        )
                                    ) {
                                        Text(if (activePreset.enterSpec) "ПРИНЯТЬ + SP" else "ОТВЕТИТЬ")
                                    }
                                    OutlinedButton(
                                        onClick = onSkipActive,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, SignalCrimson.copy(alpha = 0.6f))
                                    ) {
                                        Text("ПРОПУСТИТЬ", color = SignalCrimson)
                                    }
                                }
                                ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN,
                                ReportStatus.SP_READY_CONFIRM -> {
                                    Button(
                                        onClick = onPrepareSp,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = SignalCyan,
                                            contentColor = ObsidianBg
                                        )
                                    ) {
                                        Text("ПОДГОТОВИТЬ /SP")
                                    }
                                }
                                else -> {
                                    FilledTonalButton(
                                        onClick = onNavigateToTestMode,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text("Управлять в тест-режиме")
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Permissions Checklist
        item {
            SectionHeader(
                title = "Системные разрешения Android",
                subtitle = "Используются только разрешённые механизмы ОС"
            )
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PermissionCard(
                    icon = Icons.Rounded.Layers,
                    title = "Поверх других окон",
                    description = "Нужно для показа обеих независимых плавающих панелей поверх Grand Mobile.",
                    granted = permissions.canDrawOverlays,
                    actionLabel = if (permissions.canDrawOverlays) "Готово" else "Разрешить",
                    onClick = onOpenOverlaySettings,
                    testTag = "permission_overlay_card"
                )
                PermissionCard(
                    icon = Icons.Rounded.AccessibilityNew,
                    title = "Специальные возможности",
                    description = "Чтение текста в зоне экрана и автоматическая вставка команд без буфера обмена.",
                    granted = permissions.accessibilityEnabled || state.accessibilityConnected,
                    actionLabel = if (permissions.accessibilityEnabled || state.accessibilityConnected) "Включено" else "Открыть",
                    onClick = onOpenAccessibilitySettings,
                    testTag = "permission_accessibility_card"
                )
                PermissionCard(
                    icon = Icons.Rounded.Keyboard,
                    title = "Прозрачная клавиатура (без кнопок)",
                    description = if (permissions.customKeyboardSelected) {
                        "Активна: не закрывает экран игры, точно видит открытие/закрытие чата и вставляет команды напрямую."
                    } else if (permissions.customKeyboardEnabled) {
                        "Включена — нажмите «Выбрать», чтобы переключиться на неё перед игрой."
                    } else {
                        "Невидимая клавиатура без кнопок: чат остаётся открыт, /ans и /sp вставляются автоматически без копирования."
                    },
                    granted = permissions.customKeyboardSelected || state.customKeyboardConnected,
                    actionLabel = when {
                        permissions.customKeyboardSelected -> "Активна"
                        permissions.customKeyboardEnabled -> "Выбрать"
                        else -> "Включить"
                    },
                    onClick = {
                        if (permissions.customKeyboardEnabled) {
                            onShowKeyboardPicker()
                        } else {
                            onOpenKeyboardSettings()
                        }
                    },
                    testTag = "permission_keyboard_card"
                )
            }
        }

        // Quick 3-step guide
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Цепочка обработки репорта",
                        style = MaterialTheme.typography.titleSmall,
                        color = AmberBright
                    )
                    Text(
                        text = "1. Распознаём Nick[ID]: текст внутри выбранной зоны.\n2. При нажатии «ПРИНЯТЬ» готовим /ans ID ...\n3. После закрытия и повторного открытия чата — /sp ID (или «ПОДГОТОВИТЬ /SP»).\n4. Одновременно открывается вторая панель: SLAP и SPAWN с точным ID.",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(
    icon: ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        shape = RoundedCornerShape(16.dp),
        color = ObsidianSurface,
        border = BorderStroke(
            1.dp,
            if (granted) SignalEmerald.copy(alpha = 0.4f) else ObsidianBorder
        )
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (granted) SignalEmeraldContainer else AmberContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                    contentDescription = title,
                    tint = if (granted) SignalEmerald else AmberBright,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = InkPrimary
                    )
                    if (!granted) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = "Требуется настройка",
                            tint = AmberPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = InkMuted
                )
            }
            FilledTonalButton(
                onClick = onClick,
                modifier = Modifier.height(48.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = if (granted) SignalEmeraldContainer else AmberContainer,
                    contentColor = if (granted) SignalEmerald else AmberBright
                ),
                contentPadding = PaddingValues(horizontal = 12.dp)
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}
