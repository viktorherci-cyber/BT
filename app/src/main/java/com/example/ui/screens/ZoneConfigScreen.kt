package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.BaranSettings
import com.example.data.NormalizedRect
import com.example.data.PanelPlacement
import com.example.data.SessionUiState
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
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
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalCyanContainer
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SignalEmeraldContainer
import kotlin.math.roundToInt

@Composable
fun ZoneConfigScreen(
    state: SessionUiState,
    onOpenOnScreenZoneSelector: () -> Unit,
    onUpdateZone: (NormalizedRect) -> Unit,
    onUpdatePanel1: (PanelPlacement) -> Unit,
    onUpdatePanel2: (PanelPlacement) -> Unit,
    onUpdateSettings: ((BaranSettings) -> BaranSettings) -> Unit,
    onResetLayout: () -> Unit,
    modifier: Modifier = Modifier
) {
    val zone = state.settings.detectionZone
    val p1 = state.settings.panel1Placement
    val p2 = state.settings.panel2Placement
    val density = LocalDensity.current

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Зона отслеживания и ловли",
                subtitle = "Выделите область прямо поверх Google, Chrome или Grand Mobile",
                trailing = {
                    OutlinedButton(
                        onClick = onResetLayout,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("reset_layout_button"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp), tint = AmberBright)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Сброс", color = AmberBright, style = MaterialTheme.typography.labelLarge)
                    }
                }
            )
        }

        // Primary real on-screen zone selector CTA
        item {
            Button(
                onClick = onOpenOnScreenZoneSelector,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("open_onscreen_zone_selector_button"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AmberPrimary,
                    contentColor = OnAmber
                )
            ) {
                Icon(Icons.Rounded.CropFree, contentDescription = null, modifier = Modifier.size(22.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "ВЫБРАТЬ ЗОНУ НА ЭКРАНЕ",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }

        // Universal scanning scope card (Google, Chrome, Telegram, Grand Mobile)
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianSurface,
                border = BorderStroke(
                    1.dp,
                    if (state.settings.scanAllApps) SignalEmerald.copy(alpha = 0.5f) else ObsidianBorder
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Public,
                                contentDescription = null,
                                tint = if (state.settings.scanAllApps) SignalEmerald else InkMuted
                            )
                            Column {
                                Text(
                                    text = "Ловить во всех приложениях",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = InkPrimary
                                )
                                Text(
                                    text = "Включая Google, Chrome, Telegram, заметки и Grand Mobile",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkMuted
                                )
                            }
                        }
                        Switch(
                            checked = state.settings.scanAllApps,
                            onCheckedChange = { checked ->
                                onUpdateSettings { it.copy(scanAllApps = checked) }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ObsidianBg,
                                checkedTrackColor = SignalEmerald
                            ),
                            modifier = Modifier.testTag("scan_all_apps_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Искать по всему экрану",
                                style = MaterialTheme.typography.titleSmall,
                                color = InkPrimary
                            )
                            Text(
                                text = "Игнорировать рамку и ловить Nick[ID]: текст в любой точке экрана",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkMuted
                            )
                        }
                        Switch(
                            checked = state.settings.scanFullScreen,
                            onCheckedChange = { checked ->
                                onUpdateSettings { it.copy(scanFullScreen = checked) }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ObsidianBg,
                                checkedTrackColor = SignalCyan
                            ),
                            modifier = Modifier.testTag("scan_full_screen_switch")
                        )
                    }

                    // Live scanning diagnostics
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ObsidianBg,
                        border = BorderStroke(1.dp, ObsidianBorder)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "ПОСЛЕДНЕЕ ОКНО:",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = InkMuted
                                )
                                StatusPill(
                                    label = state.lastForegroundPackage?.substringAfterLast('.') ?: "ожидание",
                                    activeColor = if (state.accessibilityConnected) SignalEmerald else AmberBright,
                                    containerColor = if (state.accessibilityConnected) SignalEmeraldContainer else AmberContainer
                                )
                            }
                            Text(
                                text = state.lastScannedPreview ?: "Откройте Google/чат и напишите Nick[ID]: текст",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = InkSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Interactive screen map preview
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Мини-схема расположения (для быстрой подстройки)",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )

                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1.45f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(ObsidianBg)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                    ) {
                        val wPx = with(density) { maxWidth.toPx() }
                        val hPx = with(density) { maxHeight.toPx() }

                        // Detection Zone (draggable)
                        Box(
                            modifier = Modifier
                                .offset { IntOffset((zone.left * wPx).roundToInt(), (zone.top * hPx).roundToInt()) }
                                .width(maxWidth * zone.width)
                                .height(maxHeight * zone.height)
                                .clip(RoundedCornerShape(10.dp))
                                .background(SignalCyan.copy(alpha = 0.16f))
                                .border(2.dp, SignalCyan, RoundedCornerShape(10.dp))
                                .pointerInput(wPx, hPx, zone) {
                                    detectDragGestures { change, drag ->
                                        change.consume()
                                        onUpdateZone(
                                            zone.copy(
                                                left = zone.left + drag.x / wPx,
                                                top = zone.top + drag.y / hPx
                                            ).clamped()
                                        )
                                    }
                                }
                                .testTag("zone_drag_box"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (state.settings.scanFullScreen) "ВЕСЬ ЭКРАН" else "ЗОНА\nРЕПОРТОВ",
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalCyan,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 12.sp
                            )
                        }

                        // Panel 1 preview box (draggable, clamped outside zone)
                        Box(
                            modifier = Modifier
                                .offset { IntOffset((p1.x * wPx).roundToInt(), (p1.y * hPx).roundToInt()) }
                                .width(maxWidth * p1.width.coerceIn(0.24f, 0.72f))
                                .height(maxHeight * p1.height.coerceIn(0.14f, 0.45f))
                                .clip(RoundedCornerShape(10.dp))
                                .background(AmberContainer.copy(alpha = 0.85f))
                                .border(1.5.dp, AmberPrimary, RoundedCornerShape(10.dp))
                                .pointerInput(wPx, hPx, p1, zone) {
                                    detectDragGestures { change, drag ->
                                        change.consume()
                                        onUpdatePanel1(
                                            p1.copy(
                                                x = p1.x + drag.x / wPx,
                                                y = p1.y + drag.y / hPx
                                            )
                                        )
                                    }
                                }
                                .testTag("config_panel_1_box"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "ПАНЕЛЬ 1\nBARAN TOOLS",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                                color = AmberBright,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 10.sp
                            )
                        }

                        // Panel 2 preview box (draggable, clamped outside zone)
                        Box(
                            modifier = Modifier
                                .offset { IntOffset((p2.x * wPx).roundToInt(), (p2.y * hPx).roundToInt()) }
                                .width(maxWidth * p2.width.coerceIn(0.20f, 0.42f))
                                .height(maxHeight * p2.height.coerceIn(0.18f, 0.50f))
                                .clip(RoundedCornerShape(10.dp))
                                .background(SignalCyanContainer.copy(alpha = 0.85f))
                                .border(1.5.dp, SignalEmerald, RoundedCornerShape(10.dp))
                                .pointerInput(wPx, hPx, p2, zone) {
                                    detectDragGestures { change, drag ->
                                        change.consume()
                                        onUpdatePanel2(
                                            p2.copy(
                                                x = p2.x + drag.x / wPx,
                                                y = p2.y + drag.y / hPx
                                            )
                                        )
                                    }
                                }
                                .testTag("config_panel_2_box"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "ПАНЕЛЬ 2\nSLAP/SPAWN",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                                color = SignalEmerald,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 10.sp
                            )
                        }
                    }

                    // Coordinates readout
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CoordBadge("X", "${(zone.left * 100).roundToInt()}%", Modifier.weight(1f))
                        CoordBadge("Y", "${(zone.top * 100).roundToInt()}%", Modifier.weight(1f))
                        CoordBadge("W", "${(zone.width * 100).roundToInt()}%", Modifier.weight(1f))
                        CoordBadge("H", "${(zone.height * 100).roundToInt()}%", Modifier.weight(1f))
                    }
                }
            }
        }

        // Size sliders & presets
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Размер области распознавания",
                        style = MaterialTheme.typography.titleSmall,
                        color = InkPrimary
                    )
                    Text(
                        text = "Ширина: ${(zone.width * 100).roundToInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                    Slider(
                        value = zone.width,
                        onValueChange = { w -> onUpdateZone(zone.copy(width = w).clamped()) },
                        valueRange = 0.14f..0.90f,
                        colors = SliderDefaults.colors(thumbColor = SignalCyan, activeTrackColor = SignalCyan)
                    )
                    Text(
                        text = "Высота: ${(zone.height * 100).roundToInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                    Slider(
                        value = zone.height,
                        onValueChange = { h -> onUpdateZone(zone.copy(height = h).clamped()) },
                        valueRange = 0.12f..0.75f,
                        colors = SliderDefaults.colors(thumbColor = SignalCyan, activeTrackColor = SignalCyan)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                onUpdateZone(NormalizedRect(0.03f, 0.56f, 0.58f, 0.30f))
                                onUpdateSettings { it.copy(scanFullScreen = false) }
                                onUpdatePanel1(p1.copy(x = 0.04f, y = 0.04f))
                                onUpdatePanel2(p2.copy(x = 0.64f, y = 0.30f))
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = ObsidianSurfaceHigh)
                        ) {
                            Text("Низ слева", style = MaterialTheme.typography.bodySmall, color = InkPrimary)
                        }
                        FilledTonalButton(
                            onClick = {
                                onUpdateZone(NormalizedRect(0.03f, 0.06f, 0.55f, 0.30f))
                                onUpdateSettings { it.copy(scanFullScreen = false) }
                                onUpdatePanel1(p1.copy(x = 0.04f, y = 0.44f))
                                onUpdatePanel2(p2.copy(x = 0.64f, y = 0.14f))
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = ObsidianSurfaceHigh)
                        ) {
                            Text("Верх слева", style = MaterialTheme.typography.bodySmall, color = InkPrimary)
                        }
                        FilledTonalButton(
                            onClick = {
                                onUpdateSettings { it.copy(scanFullScreen = true) }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = SignalCyanContainer)
                        ) {
                            Text("Весь экран", style = MaterialTheme.typography.bodySmall, color = SignalCyan)
                        }
                    }
                }
            }
        }

        // Toggle live overlay frame
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Подсвечивать рамку зоны поверх экрана",
                            style = MaterialTheme.typography.titleSmall,
                            color = InkPrimary
                        )
                        Text(
                            text = "Показывает полупрозрачную границу отслеживаемой области (не мешает нажатиям)",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkMuted
                        )
                    }
                    Switch(
                        checked = state.settings.showZoneOverlay,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(showZoneOverlay = checked) }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = ObsidianBg,
                            checkedTrackColor = SignalCyan
                        ),
                        modifier = Modifier.testTag("show_zone_overlay_switch")
                    )
                }
            }
        }
    }
}

@Composable
private fun CoordBadge(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = ObsidianBg,
        border = BorderStroke(1.dp, ObsidianBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = InkMuted)
            Text(
                value,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                color = SignalCyan
            )
        }
    }
}
