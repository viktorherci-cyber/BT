package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import com.example.data.PanelPlacement
import com.example.data.ReportStatus
import com.example.data.SessionUiState
import com.example.ui.components.CommandPreviewPill
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.deliveryColor
import com.example.ui.components.formatTime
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
import com.example.ui.theme.SignalCrimsonContainer
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalCyanContainer
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SignalEmeraldContainer
import kotlin.math.roundToInt

@Composable
fun TestModeScreen(
    state: SessionUiState,
    onSendReportLine: (String) -> Unit,
    onLoadBatch3: () -> Unit,
    onAccept: (String?) -> Unit,
    onSkip: (String?) -> Unit,
    onComplete: (String?) -> Unit,
    onConfirmAns: () -> Unit,
    onChatOpen: () -> Unit,
    onChatClose: () -> Unit,
    onPrepareSp: () -> Unit,
    onSlap: () -> Unit,
    onSpawn: () -> Unit,
    onToggleCollapseP1: () -> Unit,
    onCycleSizeP1: () -> Unit,
    onMovePanel1: (PanelPlacement) -> Unit,
    onMovePanel2: (PanelPlacement) -> Unit,
    onDismissWarning: () -> Unit,
    onCopyCommand: (String) -> Unit,
    onUpdateSettings: ((BaranSettings) -> BaranSettings) -> Unit,
    onClearQueue: () -> Unit,
    onSelectPreset: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var inputText by remember { mutableStateOf("Viktor_Baran[38]: помогите, меня убивают") }
    val density = LocalDensity.current

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Тестовый режим (без Grand Mobile)",
                subtitle = "Проверка парсера, очереди, ID и обеих плавающих панелей"
            )
        }

        // Manual input & presets
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("test_report_input"),
                        label = { Text("Строка из игрового чата") },
                        placeholder = { Text("Nick_Name[ID]: текст репорта") },
                        singleLine = false,
                        maxLines = 2,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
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
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SampleChip("Viktor_Baran [38]") {
                            inputText = "Viktor_Baran[38]: помогите, меня убивают"
                        }
                        SampleChip("Alex_Miller [125]") {
                            inputText = "Alex_Miller[125]: игрок нарушает правила"
                        }
                        SampleChip("Player_Test [7]") {
                            inputText = "Player_Test[7]: здравствуйте, нужна помощь"
                        }
                        SampleChip("С префиксом [12:40]") {
                            inputText = "[12:40:12] [РЕПОРТ] Viktor_Baran[38]: помогите, меня убивают"
                        }
                    }

                    // Active reply preset selector showing enterSpec status
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        state.settings.replyPresets.forEach { preset ->
                            val selected = preset.id == state.settings.selectedPresetId
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectPreset(preset.id) },
                                label = {
                                    Text(
                                        text = "${preset.title} ${if (preset.enterSpec) "• /sp" else "• без /sp"}",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = ObsidianSurfaceHigh,
                                    selectedContainerColor = AmberContainer,
                                    labelColor = InkSecondary,
                                    selectedLabelColor = if (preset.enterSpec) SignalEmerald else AmberBright
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = ObsidianBorder,
                                    selectedBorderColor = if (preset.enterSpec) SignalEmerald else AmberPrimary
                                )
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onSendReportLine(inputText) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("send_test_report_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AmberPrimary,
                                contentColor = OnAmber
                            )
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("В чат", style = MaterialTheme.typography.labelLarge)
                        }
                        FilledTonalButton(
                            onClick = onLoadBatch3,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("load_batch_reports_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = SignalCyanContainer,
                                contentColor = SignalCyan
                            )
                        ) {
                            Icon(Icons.Rounded.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Очередь x3", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }

        // Parser diagnostics banner
        state.lastParseOutcome?.let { parsed ->
            item {
                val isOk = parsed.report != null && !parsed.isDuplicate
                val accent = when {
                    parsed.isDuplicate -> AmberPrimary
                    isOk -> SignalEmerald
                    else -> SignalCrimson
                }
                val bg = when {
                    parsed.isDuplicate -> AmberContainer
                    isOk -> SignalEmeraldContainer
                    else -> SignalCrimsonContainer
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = bg,
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = when {
                                parsed.isDuplicate -> "ПОВТОР ЗАБЛОКИРОВАН"
                                isOk -> "ПАРСЕР: РАСПОЗНАНО УСПЕШНО"
                                else -> "ОШИБКА РАСПОЗНАВАНИЯ"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            fontWeight = FontWeight.Bold
                        )
                        if (parsed.report != null) {
                            Text(
                                text = "Nick: ${parsed.report.nick}   •   ID: ${parsed.report.playerId}\nТекст: ${parsed.report.text}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = InkPrimary
                            )
                        } else {
                            Text(
                                text = parsed.errorReason ?: "Неверный формат",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkPrimary
                            )
                        }
                    }
                }
            }
        }

        // Overlap safety warning
        item {
            AnimatedVisibility(visible = state.overlapWarning != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = AmberContainer,
                    border = BorderStroke(1.dp, AmberPrimary)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = AmberBright,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = state.overlapWarning.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = AmberBright,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismissWarning) {
                            Icon(Icons.Rounded.Close, contentDescription = "Закрыть", tint = AmberBright, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // Simulated Grand Mobile Viewport with real draggable Panel 1 & Panel 2
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Симулятор экрана Grand Mobile",
                            style = MaterialTheme.typography.titleSmall,
                            color = InkPrimary
                        )
                        StatusPill(
                            label = if (state.chatInputActive) "ЧАТ ОТКРЫТ" else "ЧАТ ЗАКРЫТ",
                            activeColor = if (state.chatInputActive) SignalEmerald else InkMuted,
                            containerColor = ObsidianBg
                        )
                    }

                    // Landscape game-screen mock canvas (16:10 for comfortable mobile preview)
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1.22f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(ObsidianBg)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                    ) {
                        val boxWpx = with(density) { maxWidth.toPx() }
                        val boxHpx = with(density) { maxHeight.toPx() }

                        // Subtle tactical grid background
                        val zone = state.settings.detectionZone
                        val zoneLeftPx = (zone.left * boxWpx).roundToInt()
                        val zoneTopPx = (zone.top * boxHpx).roundToInt()
                        val zoneW = maxWidth * zone.width
                        val zoneH = maxHeight * zone.height

                        // Detection Zone Frame
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(zoneLeftPx, zoneTopPx) }
                                .width(zoneW)
                                .height(zoneH)
                                .clip(RoundedCornerShape(10.dp))
                                .background(SignalCyan.copy(alpha = 0.08f))
                                .border(1.5.dp, SignalCyan.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                                .padding(6.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "ЗОНА РЕПОРТОВ (не перекрывать)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SignalCyan,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 8.sp
                                )
                                state.pendingQueue.take(3).forEach { q ->
                                    Text(
                                        text = "${q.nick}[${q.playerId}]: ${q.text}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                                        color = InkSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        // Draggable Panel 1 ("BARAN TOOLS")
                        val p1 = state.settings.panel1Placement
                        val p1W = if (p1.collapsed) 118.dp else (maxWidth * p1.width.coerceIn(0.46f, 0.72f))
                        val p1LeftPx = (p1.x * boxWpx).roundToInt()
                        val p1TopPx = (p1.y * boxHpx).roundToInt()
                        val activeReport = state.primaryReport

                        Surface(
                            modifier = Modifier
                                .offset { IntOffset(p1LeftPx, p1TopPx) }
                                .width(p1W)
                                .pointerInput(boxWpx, boxHpx, p1, zone) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        val nextX = p1.x + (dragAmount.x / boxWpx)
                                        val nextY = p1.y + (dragAmount.y / boxHpx)
                                        onMovePanel1(p1.copy(x = nextX, y = nextY))
                                    }
                                }
                                .testTag("sim_panel_1"),
                            shape = RoundedCornerShape(12.dp),
                            color = ObsidianSurface.copy(alpha = 0.96f),
                            border = BorderStroke(
                                1.5.dp,
                                if (activeReport != null) AmberPrimary else ObsidianBorder
                            ),
                            tonalElevation = 8.dp
                        ) {
                            Column(
                                modifier = Modifier
                                    .animateContentSize()
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = if (p1.collapsed) "BARAN (${state.pendingQueue.size})" else "BARAN TOOLS",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AmberBright,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        if (!p1.collapsed) {
                                            IconButton(
                                                onClick = onCycleSizeP1,
                                                modifier = Modifier
                                                    .testTag("sim_panel_1_resize")
                                            ) {
                                                Icon(
                                                    Icons.Rounded.OpenInFull,
                                                    contentDescription = "Изменить размер",
                                                    tint = InkSecondary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = onToggleCollapseP1,
                                            modifier = Modifier
                                                .testTag("sim_panel_1_collapse")
                                        ) {
                                            Icon(
                                                if (p1.collapsed) Icons.Rounded.Add else Icons.Rounded.Remove,
                                                contentDescription = if (p1.collapsed) "Развернуть" else "Свернуть",
                                                tint = InkPrimary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }

                                if (!p1.collapsed) {
                                    if (activeReport == null) {
                                        Text(
                                            text = "Нет активных репортов",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = InkMuted
                                        )
                                    } else {
                                        Text(
                                            text = "${activeReport.nick} • ID ${activeReport.playerId}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = InkPrimary,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = activeReport.text,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                            color = InkSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            when (activeReport.status) {
                                                ReportStatus.PENDING -> {
                                                    val p = state.settings.activePreset
                                                    MiniPanelButton(
                                                        text = if (p.enterSpec) "ПРИНЯТЬ + SP" else "ОТВЕТИТЬ",
                                                        bg = SignalEmerald,
                                                        fg = ObsidianBg,
                                                        onClick = { onAccept(activeReport.queueId) },
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .testTag("sim_accept_button")
                                                    )
                                                    MiniPanelButton(
                                                        text = "ПРОПУСК",
                                                        bg = SignalCrimsonContainer,
                                                        fg = SignalCrimson,
                                                        onClick = { onSkip(activeReport.queueId) },
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .testTag("sim_skip_button")
                                                    )
                                                }
                                                ReportStatus.ACCEPTED_WAITING_ANS -> {
                                                    MiniPanelButton(
                                                        text = if (activeReport.enterSpec) "ОТПР. /ANS → SP" else "ОТПР. /ANS",
                                                        bg = AmberPrimary,
                                                        fg = OnAmber,
                                                        onClick = onConfirmAns,
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .testTag("sim_confirm_ans_button")
                                                    )
                                                }
                                                ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN,
                                                ReportStatus.SP_READY_CONFIRM -> {
                                                    MiniPanelButton(
                                                        text = "ПОДГОТОВИТЬ /SP",
                                                        bg = SignalCyan,
                                                        fg = ObsidianBg,
                                                        onClick = onPrepareSp,
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .testTag("sim_prepare_sp_button")
                                                    )
                                                }
                                                ReportStatus.SP_SENT_QUICK_ACTIONS -> {
                                                    MiniPanelButton(
                                                        text = "ЗАВЕРШИТЬ #${activeReport.playerId}",
                                                        bg = ObsidianSurfaceHigh,
                                                        fg = SignalEmerald,
                                                        onClick = { onComplete(activeReport.queueId) },
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .testTag("sim_complete_button")
                                                    )
                                                }
                                                else -> Unit
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Independent Simultaneous Panel 2 ("БЫСТРЫЕ ДЕЙСТВИЯ")
                        val p2Report = state.panel2Report
                        if (p2Report != null) {
                            val p2 = state.settings.panel2Placement
                            val p2LeftPx = (p2.x * boxWpx).roundToInt()
                            val p2TopPx = (p2.y * boxHpx).roundToInt()
                            val p2W = maxWidth * 0.34f

                            Surface(
                                modifier = Modifier
                                    .offset { IntOffset(p2LeftPx, p2TopPx) }
                                    .width(p2W)
                                    .pointerInput(boxWpx, boxHpx, p2, zone) {
                                        detectDragGestures { change, dragAmount ->
                                            change.consume()
                                            val nextX = p2.x + (dragAmount.x / boxWpx)
                                            val nextY = p2.y + (dragAmount.y / boxHpx)
                                            onMovePanel2(p2.copy(x = nextX, y = nextY))
                                        }
                                    }
                                    .testTag("sim_panel_2"),
                                shape = RoundedCornerShape(12.dp),
                                color = ObsidianSurface.copy(alpha = 0.96f),
                                border = BorderStroke(1.5.dp, SignalCyan),
                                tonalElevation = 8.dp
                            ) {
                                Column(
                                    modifier = Modifier.padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = "БЫСТРЫЕ ДЕЙСТВИЯ",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                                        color = SignalCyan,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "${p2Report.nick}\nID: ${p2Report.playerId}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                        color = InkPrimary,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2
                                    )
                                    MiniPanelButton(
                                        text = "SLAP ${p2Report.playerId}",
                                        bg = SignalCrimson,
                                        fg = InkPrimary,
                                        onClick = onSlap,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("sim_slap_button")
                                    )
                                    MiniPanelButton(
                                        text = "SPAWN ${p2Report.playerId}",
                                        bg = SignalCyan,
                                        fg = ObsidianBg,
                                        onClick = onSpawn,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("sim_spawn_button")
                                    )
                                }
                            }
                        }
                    }

                    // Simulated Grand Mobile Chat Input Lifecycle Controls
                    Text(
                        text = state.lastChatEventLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onChatOpen,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("sim_open_chat_button"),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SignalEmerald,
                                contentColor = ObsidianBg
                            )
                        ) {
                            Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Открыть чат", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onChatClose,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("sim_close_chat_button"),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ObsidianBorder)
                        ) {
                            Text("Закрыть чат", color = InkPrimary, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        }
                    }

                    // Toggle reliable chat detection to test the "ПОДГОТОВИТЬ /SP" safety fallback
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Надёжное определение открытия чата",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkPrimary
                            )
                            Text(
                                text = "Выключите, чтобы проверить безопасную кнопку «ПОДГОТОВИТЬ /SP»",
                                style = MaterialTheme.typography.labelSmall,
                                color = InkMuted
                            )
                        }
                        Switch(
                            checked = state.settings.reliableChatDetection,
                            onCheckedChange = { checked ->
                                onUpdateSettings { it.copy(reliableChatDetection = checked) }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ObsidianBg,
                                checkedTrackColor = SignalEmerald
                            ),
                            modifier = Modifier.testTag("reliable_chat_switch")
                        )
                    }

                    state.pendingCommand?.let { cmd ->
                        CommandPreviewPill(command = cmd, onCopy = { onCopyCommand(cmd) })
                    }
                }
            }
        }

        // Queue snapshot
        item {
            SectionHeader(
                title = "Очередь (${state.queue.count { it.status != ReportStatus.COMPLETED && it.status != ReportStatus.SKIPPED }})",
                subtitle = "Каждое обращение хранит собственный ID и состояние",
                trailing = {
                    if (state.queue.isNotEmpty()) {
                        OutlinedButton(
                            onClick = onClearQueue,
                            modifier = Modifier.height(48.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Очистить", style = MaterialTheme.typography.labelLarge, color = SignalCrimson)
                        }
                    }
                }
            )
        }

        item {
            val activeList = state.queue.filter { it.status != ReportStatus.COMPLETED && it.status != ReportStatus.SKIPPED }
            if (activeList.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianBorder)
                ) {
                    Text(
                        text = "Нажмите «В чат» или «Очередь x3», чтобы проверить сохранение порядка и ID.",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkMuted,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    activeList.forEachIndexed { idx, item ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = ObsidianSurface,
                            border = BorderStroke(
                                1.dp,
                                if (item.queueId == state.activeReportId) AmberPrimary else ObsidianBorder
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "#${idx + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AmberBright
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${item.nick} — ID ${item.playerId}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = InkPrimary
                                    )
                                    Text(
                                        text = item.text,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = InkSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = item.status.labelRu,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (item.queueId == state.activeReportId) SignalEmerald else InkMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Command sequence log
        item {
            SectionHeader(
                title = "Журнал последовательности команд",
                subtitle = "Контроль порядка: /ans → чат → /sp → /slap / /spawn"
            )
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.commandLog.isEmpty()) {
                        Text(
                            text = "Журнал пока пуст — отправьте тестовый репорт выше.",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkMuted
                        )
                    } else {
                        state.commandLog.take(12).forEach { ev ->
                            val c = deliveryColor(ev.delivery)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(ObsidianBg)
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${formatTime(ev.timestampMs)} • ${ev.type.labelRu}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = ev.delivery.labelRu,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = InkMuted
                                    )
                                }
                                Text(
                                    text = ev.command,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = InkPrimary
                                )
                                if (ev.note.isNotEmpty()) {
                                    Text(
                                        text = ev.note,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = InkMuted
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

@Composable
private fun SampleChip(label: String, onClick: () -> Unit) {
    FilterChip(
        selected = false,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.bodySmall) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = ObsidianSurfaceHigh,
            labelColor = InkSecondary
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = false,
            borderColor = ObsidianBorder
        )
    )
}

@Composable
private fun MiniPanelButton(
    text: String,
    bg: androidx.compose.ui.graphics.Color,
    fg: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(34.dp),
        shape = RoundedCornerShape(8.dp),
        color = bg
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
