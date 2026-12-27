package com.example.ui.screens

import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.BaranSettings
import com.example.data.ReportStatus
import com.example.data.SessionUiState
import com.example.ui.PermissionStatus
import com.example.ui.components.BaranEmblem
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
    onOpenZoneSelector: () -> Unit,
    onOpenAutoClickSetup: () -> Unit,
    onToggleMePanel: () -> Unit,
    onToggleAdminPanel: () -> Unit,
    onUpdateSettings: ((BaranSettings) -> BaranSettings) -> Unit,
    onFollowActive: () -> Unit,
    onEnterSpecActive: () -> Unit,
    onSendCustomReply: (String) -> Unit,
    onSkipActive: () -> Unit,
    onCompleteActive: () -> Unit,
    onSlap: () -> Unit,
    onSpawn: () -> Unit,
    onActivePunishments: () -> Unit,
    onGotoTarget: () -> Unit,
    onUnjail: () -> Unit,
    onUnmute: () -> Unit,
    onSpoff: () -> Unit,
    modifier: Modifier = Modifier
) {
    val active = state.primaryReport
    val spectatingId = state.activeSpecPlayerId
    val spectatingNick = state.activeSpecNick
    val s = state.settings

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero card
        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = ObsidianSurface,
                border = BorderStroke(
                    1.dp,
                    if (state.overlayServiceRunning) SignalEmerald.copy(alpha = 0.5f) else AmberPrimary.copy(alpha = 0.35f)
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        BaranEmblem(size = 48.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "BARAN TOOLS",
                                style = MaterialTheme.typography.titleLarge,
                                color = InkPrimary,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "Помощник админа Grand Mobile",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkMuted
                            )
                        }
                        StatusPill(
                            label = if (state.overlayServiceRunning) "АКТИВЕН" else "ВЫКЛ",
                            activeColor = if (state.overlayServiceRunning) SignalEmerald else InkMuted,
                            containerColor = if (state.overlayServiceRunning) SignalEmeraldContainer else ObsidianSurfaceHigh,
                            pulse = state.overlayServiceRunning
                        )
                    }

                    Button(
                        onClick = onToggleService,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("toggle_overlay_service_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.overlayServiceRunning) SignalCrimsonContainer else AmberPrimary,
                            contentColor = if (state.overlayServiceRunning) SignalCrimson else OnAmber
                        )
                    ) {
                        Icon(
                            imageVector = if (state.overlayServiceRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (state.overlayServiceRunning) "ОСТАНОВИТЬ ПАНЕЛИ" else "ЗАПУСТИТЬ ПАНЕЛИ",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Overlay tools right over Grand Mobile: Zone & 2-Button Auto-Clicker
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onOpenZoneSelector,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("open_zone_selector_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = SignalCyanContainer,
                        contentColor = SignalCyan
                    )
                ) {
                    Icon(Icons.Rounded.CropFree, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Зона чата", fontWeight = FontWeight.Bold)
                }

                FilledTonalButton(
                    onClick = onOpenAutoClickSetup,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("open_autoclick_setup_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = AmberContainer,
                        contentColor = AmberBright
                    )
                ) {
                    Icon(Icons.Rounded.TouchApp, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Автокликер", fontWeight = FontWeight.Bold)
                }
            }
        }

        // Extra floating HUD panels: ME & АДМИН
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onToggleMePanel,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("toggle_me_panel_button"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (s.mePanelVisible) SignalCyan else ObsidianBorder
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (s.mePanelVisible) SignalCyanContainer else ObsidianSurface,
                        contentColor = if (s.mePanelVisible) SignalCyan else InkSecondary
                    )
                ) {
                    Text(
                        if (s.mePanelVisible) "Панель ME: ВКЛ" else "Панель ME: ВЫКЛ",
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = onToggleAdminPanel,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("toggle_admin_panel_button"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (s.adminPanelVisible) AmberBright else ObsidianBorder
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (s.adminPanelVisible) AmberContainer else ObsidianSurface,
                        contentColor = if (s.adminPanelVisible) AmberBright else InkSecondary
                    )
                ) {
                    Text(
                        if (s.adminPanelVisible) "Панель АДМИН: ВКЛ" else "Панель АДМИН: ВЫКЛ",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Quick switches
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Автокликер чата", style = MaterialTheme.typography.titleSmall, color = InkPrimary)
                            Text(
                                text = "Быстро жмёт 1 (чат) → 2 (поле), задержка ${s.autoClickDelayMs} мс",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkMuted
                            )
                        }
                        Switch(
                            checked = s.autoClickEnabled,
                            onCheckedChange = { enabled -> onUpdateSettings { it.copy(autoClickEnabled = enabled) } },
                            colors = SwitchDefaults.colors(checkedTrackColor = SignalEmerald, checkedThumbColor = ObsidianBg),
                            modifier = Modifier.testTag("autoclick_switch")
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Подсвечивать рамку зоны", style = MaterialTheme.typography.titleSmall, color = InkPrimary)
                            Text("Тонкий почти незаметный контур поверх игры", style = MaterialTheme.typography.bodySmall, color = InkMuted)
                        }
                        Switch(
                            checked = s.showZoneOverlay,
                            onCheckedChange = { show -> onUpdateSettings { it.copy(showZoneOverlay = show) } },
                            colors = SwitchDefaults.colors(checkedTrackColor = SignalCyan, checkedThumbColor = ObsidianBg),
                            modifier = Modifier.testTag("zone_overlay_switch")
                        )
                    }
                }
            }
        }

        // Active Report / Spec Actions preview
        if (active != null || spectatingId != null) {
            item {
                val reportStatus = active?.status ?: ReportStatus.SP_SENT_QUICK_ACTIONS
                val (badgeColor, badgeBg) = statusColors(reportStatus)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(),
                    shape = RoundedCornerShape(18.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.55f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (spectatingId != null) {
                                    "${spectatingNick ?: "Игрок"} [ID: $spectatingId]"
                                } else {
                                    "${active!!.nick} [ID: ${active.playerId}]"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = InkPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            StatusPill(
                                if (spectatingId != null) "В слежке" else reportStatus.labelRu,
                                badgeColor,
                                badgeBg
                            )
                        }
                        if (active != null) {
                            Text(active.text, style = MaterialTheme.typography.bodyMedium, color = InkSecondary)
                        }

                        if (state.chatPromptMessage != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = AmberContainer,
                                border = BorderStroke(1.dp, AmberBright.copy(alpha = 0.6f))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AmberBright, modifier = Modifier.size(16.dp))
                                    Text(state.chatPromptMessage, color = AmberBright, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        if (spectatingId != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onSlap,
                                    modifier = Modifier.weight(1f).height(42.dp).testTag("slap_button"),
                                    colors = ButtonDefaults.buttonColors(containerColor = SignalCrimson, contentColor = Color.White),
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text("SLAP", fontWeight = FontWeight.Bold) }
                                Button(
                                    onClick = onSpawn,
                                    modifier = Modifier.weight(1f).height(42.dp).testTag("spawn_button"),
                                    colors = ButtonDefaults.buttonColors(containerColor = SignalEmerald, contentColor = ObsidianBg),
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text("SPAWN", fontWeight = FontWeight.Bold) }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onActivePunishments,
                                    modifier = Modifier.weight(1f).height(42.dp),
                                    border = BorderStroke(1.dp, SignalCyan.copy(alpha = 0.6f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalCyan),
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text("АКТИВ.НАКАЗ", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) }
                                OutlinedButton(
                                    onClick = onGotoTarget,
                                    modifier = Modifier.weight(1f).height(42.dp),
                                    border = BorderStroke(1.dp, AmberBright.copy(alpha = 0.6f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AmberBright),
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text("ТП К ИГРОКУ", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onUnjail,
                                    modifier = Modifier.weight(1f).height(40.dp),
                                    shape = RoundedCornerShape(10.dp)
                                ) { Text("UNJAIL", style = MaterialTheme.typography.labelSmall, color = SignalEmerald) }
                                OutlinedButton(
                                    onClick = onUnmute,
                                    modifier = Modifier.weight(1f).height(40.dp),
                                    shape = RoundedCornerShape(10.dp)
                                ) { Text("UNMUTE", style = MaterialTheme.typography.labelSmall, color = SignalEmerald) }
                                OutlinedButton(
                                    onClick = onSpoff,
                                    modifier = Modifier.weight(1f).height(40.dp).testTag("spoff_button"),
                                    border = BorderStroke(1.dp, AmberBright),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AmberBright),
                                    shape = RoundedCornerShape(10.dp)
                                ) { Text("/spoff", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) }
                            }
                        } else if (active != null && active.status == ReportStatus.SP_SENT_QUICK_ACTIONS) {
                            Button(
                                onClick = onCompleteActive,
                                modifier = Modifier.fillMaxWidth().height(44.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = SignalEmeraldContainer, contentColor = SignalEmerald),
                                shape = RoundedCornerShape(12.dp)
                            ) { Text("ЗАВЕРШИТЬ", fontWeight = FontWeight.Bold) }
                        } else if (active != null && (active.status == ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN || active.status == ReportStatus.SP_READY_CONFIRM)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onEnterSpecActive,
                                    modifier = Modifier.weight(1f).height(46.dp).testTag("enter_spec_button"),
                                    colors = ButtonDefaults.buttonColors(containerColor = SignalCyan, contentColor = ObsidianBg),
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text("ЗАЙТИ В SPEC", fontWeight = FontWeight.Bold) }
                                OutlinedButton(
                                    onClick = onSkipActive,
                                    modifier = Modifier.weight(1f).height(46.dp).testTag("skip_button"),
                                    border = BorderStroke(1.dp, SignalCrimson.copy(alpha = 0.6f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalCrimson),
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text("ПРОПУСТИТЬ", fontWeight = FontWeight.Bold) }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onFollowActive,
                                    modifier = Modifier.weight(1f).height(46.dp).testTag("follow_button"),
                                    colors = ButtonDefaults.buttonColors(containerColor = SignalEmerald, contentColor = ObsidianBg),
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text("СЛЕДИТЬ", fontWeight = FontWeight.Bold) }
                                OutlinedButton(
                                    onClick = onSkipActive,
                                    modifier = Modifier.weight(1f).height(46.dp).testTag("skip_button"),
                                    border = BorderStroke(1.dp, SignalCrimson.copy(alpha = 0.6f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalCrimson),
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text("ПРОПУСТИТЬ", fontWeight = FontWeight.Bold) }
                            }
                            if (s.replyPresets.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Другие ответы:", style = MaterialTheme.typography.labelSmall, color = InkMuted)
                                    s.replyPresets.forEach { preset ->
                                        OutlinedButton(
                                            onClick = { onSendCustomReply(preset.id) },
                                            modifier = Modifier.fillMaxWidth().height(40.dp),
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, ObsidianBorder)
                                        ) {
                                            Text(
                                                if (preset.enterSpec) "${preset.title} [SP]" else preset.title,
                                                color = if (preset.enterSpec) SignalEmerald else InkPrimary,
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Compact metrics
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricTile("${state.pendingQueue.size}", "В очереди", AmberBright, Modifier.weight(1f))
                MetricTile("${state.filteredBlockedCount}", "Отсеяно", SignalCyan, Modifier.weight(1f))
                MetricTile("${state.processedCount}", "Готово", SignalEmerald, Modifier.weight(1f))
            }
        }

        // 3 essential permissions
        item {
            SectionHeader(title = "Разрешения", subtitle = "Нужны для панелей, чтения чата и автокликера")
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PermissionRow(
                    icon = Icons.Rounded.Layers,
                    title = "Поверх других окон",
                    granted = permissions.canDrawOverlays,
                    actionLabel = if (permissions.canDrawOverlays) "Готово" else "Включить",
                    onClick = onOpenOverlaySettings,
                    testTag = "perm_overlay_button"
                )
                PermissionRow(
                    icon = Icons.Rounded.AccessibilityNew,
                    title = "Спецвозможности (чат + автокликер)",
                    granted = permissions.accessibilityEnabled,
                    actionLabel = if (permissions.accessibilityEnabled) "Готово" else "Включить",
                    onClick = onOpenAccessibilitySettings,
                    testTag = "perm_accessibility_button"
                )
                PermissionRow(
                    icon = Icons.Rounded.Keyboard,
                    title = "Прозрачная клавиатура Baran",
                    granted = permissions.customKeyboardSelected,
                    actionLabel = when {
                        permissions.customKeyboardSelected -> "Выбрана"
                        permissions.customKeyboardEnabled -> "Выбрать"
                        else -> "Включить"
                    },
                    onClick = {
                        if (permissions.customKeyboardEnabled) onShowKeyboardPicker() else onOpenKeyboardSettings()
                    },
                    testTag = "perm_keyboard_button"
                )
            }
        }
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    granted: Boolean,
    actionLabel: String,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, if (granted) SignalEmerald.copy(alpha = 0.4f) else ObsidianBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                contentDescription = null,
                tint = if (granted) SignalEmerald else AmberBright,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = InkPrimary,
                modifier = Modifier.weight(1f)
            )
            FilledTonalButton(
                onClick = onClick,
                modifier = Modifier.height(40.dp).testTag(testTag),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = if (granted) SignalEmeraldContainer else AmberContainer,
                    contentColor = if (granted) SignalEmerald else AmberBright
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(actionLabel, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}
