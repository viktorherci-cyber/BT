package com.example.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.example.BaranApplication
import com.example.MainActivity
import com.example.R
import com.example.data.BaranSessionEngine
import com.example.data.DetectionZoneGeometry
import com.example.data.PanelSize
import com.example.data.ReportItem
import com.example.data.ReportStatus
import com.example.data.SessionUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Foreground service hosting Cyber Indigo floating panels over any app
 * (Grand Mobile, Google, Chrome, Telegram, etc.):
 * - Panel 1 ("BARAN TOOLS"): custom reply preset chips with enterSpec indicator,
 *   draggable, collapsible, resizable, quick Zone button.
 * - Panel 2 ("БЫСТРЫЕ ДЕЙСТВИЯ"): independent simultaneous window with SLAP & SPAWN.
 * - Optional translucent frame marking the selected report detection zone.
 * - Full-screen interactive Zone Selector overlay with corner resize handles.
 */
class BaranOverlayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private var collectorJob: Job? = null

    private var panel1View: View? = null
    private var panel1Params: WindowManager.LayoutParams? = null
    private var panel2View: View? = null
    private var panel2Params: WindowManager.LayoutParams? = null
    private var zoneOverlayView: View? = null
    private var zoneOverlayParams: WindowManager.LayoutParams? = null
    private var zoneSelectorView: View? = null

    private var isDraggingPanel1 = false
    private var isDraggingPanel2 = false
    private var lastPanel1Key: String? = null
    private var lastPanel2Key: String? = null
    private var lastZoneKey: String? = null

    private val engine: BaranSessionEngine
        get() = (application as BaranApplication).sessionEngine

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundNotification()

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        engine.setOverlayServiceRunning(true)

        if (collectorJob == null) {
            collectorJob = serviceScope.launch {
                engine.state.collectLatest { state ->
                    if (state.zoneSelectorActive) {
                        hideFloatingPanelsTemporarily()
                        showZoneSelector(state)
                    } else {
                        hideZoneSelector()
                        syncZoneOverlay(state)
                        syncPanel1(state)
                        syncPanel2(state)
                    }
                }
            }
        }

        if (intent?.action == ACTION_OPEN_ZONE_SELECTOR) {
            engine.setZoneSelectorActive(true)
        }

        return START_STICKY
    }

    private fun startForegroundNotification() {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val zoneIntent = Intent(this, BaranOverlayService::class.java).apply {
            action = ACTION_OPEN_ZONE_SELECTOR
        }
        val zonePending = PendingIntent.getService(
            this,
            2,
            zoneIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, BaranOverlayService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, AlertNotifier.CHANNEL_SERVICE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.service_notification_title))
            .setContentText(getString(R.string.service_notification_text))
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .setShowWhen(false)
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(0, "Выбрать зону", zonePending)
            .addAction(0, getString(R.string.action_stop_service), stopPending)
            .build()

        startForeground(AlertNotifier.SERVICE_NOTIFICATION_ID, notification)
    }

    private fun showZoneSelector(state: SessionUiState) {
        if (zoneSelectorView != null) return

        val selector = ZoneSelectorOverlayView(
            context = this,
            initialZone = state.settings.detectionZone,
            onSave = { newZone ->
                engine.updateDetectionZone(newZone)
                engine.updateSettings { it.copy(scanFullScreen = false) }
                engine.setZoneSelectorActive(false)
            },
            onCancel = {
                engine.setZoneSelectorActive(false)
            }
        )

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        zoneSelectorView = selector
        runCatching { windowManager.addView(selector, params) }
    }

    private fun hideZoneSelector() {
        if (zoneSelectorView != null) {
            removeViewSafely(zoneSelectorView)
            zoneSelectorView = null
        }
    }

    private fun hideFloatingPanelsTemporarily() {
        removeViewSafely(panel1View)
        panel1View = null
        panel1Params = null
        lastPanel1Key = null

        removeViewSafely(panel2View)
        panel2View = null
        panel2Params = null
        lastPanel2Key = null

        removeViewSafely(zoneOverlayView)
        zoneOverlayView = null
        zoneOverlayParams = null
        lastZoneKey = null
    }

    private fun getScreenSize(): Pair<Int, Int> {
        val dm = DisplayMetrics()
        val displayManager = getSystemService(DisplayManager::class.java)
        val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
        @Suppress("DEPRECATION")
        display?.getRealMetrics(dm)
        return if (dm.widthPixels > 0 && dm.heightPixels > 0) {
            dm.widthPixels to dm.heightPixels
        } else {
            resources.displayMetrics.widthPixels to resources.displayMetrics.heightPixels
        }
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics
    ).toInt()

    private fun overlayType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun roundedBg(fillHex: String, strokeHex: String, strokeDp: Int = 1, radiusDp: Int = 14): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(fillHex))
            setStroke(dp(strokeDp), Color.parseColor(strokeHex))
        }
    }

    private fun syncZoneOverlay(state: SessionUiState) {
        if (!state.settings.showZoneOverlay || state.settings.scanFullScreen) {
            if (zoneOverlayView != null) {
                removeViewSafely(zoneOverlayView)
                zoneOverlayView = null
                zoneOverlayParams = null
                lastZoneKey = null
            }
            return
        }

        val z = state.settings.detectionZone
        val key = "${z.left}:${z.top}:${z.width}:${z.height}"
        if (zoneOverlayView != null && key == lastZoneKey) return
        lastZoneKey = key

        val (sw, sh) = getScreenSize()
        val params = zoneOverlayParams ?: WindowManager.LayoutParams(
            (z.width * sw).toInt().coerceAtLeast(dp(80)),
            (z.height * sh).toInt().coerceAtLeast(dp(60)),
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        params.x = (z.left * sw).toInt()
        params.y = (z.top * sh).toInt()
        params.width = (z.width * sw).toInt().coerceAtLeast(dp(80))
        params.height = (z.height * sh).toInt().coerceAtLeast(dp(60))

        if (zoneOverlayView == null) {
            val frame = FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(6).toFloat()
                    setColor(Color.parseColor("#0622D3EE"))
                    setStroke(dp(1), Color.parseColor("#4D22D3EE"), dp(6).toFloat(), dp(6).toFloat())
                }
                val label = TextView(this@BaranOverlayService).apply {
                    text = "зона"
                    setTextColor(Color.parseColor("#88E0F2FE"))
                    textSize = 8f
                    setBackgroundColor(Color.parseColor("#441C2340"))
                    setPadding(dp(5), dp(1), dp(5), dp(1))
                }
                addView(
                    label,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP or Gravity.START
                    )
                )
            }
            zoneOverlayView = frame
            zoneOverlayParams = params
            runCatching { windowManager.addView(frame, params) }
        } else {
            runCatching { windowManager.updateViewLayout(zoneOverlayView, params) }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun syncPanel1(state: SessionUiState) {
        if (isDraggingPanel1) return

        val p1 = state.settings.panel1Placement
        val report = state.primaryReport
        val pendingCount = state.pendingQueue.size
        val presetsHash = state.settings.replyPresets.joinToString(",") { "${it.id}:${it.enterSpec}:${it.title}" }
        val key = listOf(
            report?.queueId,
            report?.status?.name,
            report?.enterSpec,
            report?.text,
            pendingCount,
            p1.collapsed,
            p1.size.name,
            p1.x,
            p1.y,
            state.settings.scanAllApps,
            state.settings.scanFullScreen,
            state.settings.selectedPresetId,
            presetsHash
        ).joinToString("|")

        if (panel1View != null && key == lastPanel1Key) return
        lastPanel1Key = key

        val (sw, sh) = getScreenSize()
        val container = buildPanel1Content(state, report, pendingCount)
        val widthPx = if (p1.collapsed) {
            WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            val baseDp = when (p1.size) {
                PanelSize.SMALL -> 244
                PanelSize.MEDIUM -> 284
                PanelSize.LARGE -> 324
            }
            dp(baseDp).coerceAtMost((sw * 0.88f).toInt())
        }

        val params = panel1Params ?: WindowManager.LayoutParams(
            widthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        params.width = widthPx
        val estW = if (p1.collapsed) dp(164) else widthPx
        val estH = if (p1.collapsed) dp(52) else dp(248)
        val clamped = if (state.settings.scanFullScreen) {
            Triple(
                (p1.x * sw).toInt().coerceIn(0, (sw - estW).coerceAtLeast(0)),
                (p1.y * sh).toInt().coerceIn(0, (sh - estH).coerceAtLeast(0)),
                false
            )
        } else {
            DetectionZoneGeometry.clampPixelsOutsideZone(
                x = (p1.x * sw).toInt(),
                y = (p1.y * sh).toInt(),
                panelWidth = estW,
                panelHeight = estH,
                screenWidth = sw,
                screenHeight = sh,
                zone = state.settings.detectionZone
            )
        }
        params.x = clamped.first
        params.y = clamped.second

        attachDragBehavior(
            dragHandle = container,
            params = params,
            onDragStateChange = { dragging -> isDraggingPanel1 = dragging },
            onPositionCommitted = { newX, newY ->
                val (curW, curH) = getScreenSize()
                val viewW = container.width.takeIf { it > 0 } ?: estW
                val viewH = container.height.takeIf { it > 0 } ?: estH
                val safe = if (engine.state.value.settings.scanFullScreen) {
                    Triple(
                        newX.coerceIn(0, (curW - viewW).coerceAtLeast(0)),
                        newY.coerceIn(0, (curH - viewH).coerceAtLeast(0)),
                        false
                    )
                } else {
                    DetectionZoneGeometry.clampPixelsOutsideZone(
                        x = newX,
                        y = newY,
                        panelWidth = viewW,
                        panelHeight = viewH,
                        screenWidth = curW,
                        screenHeight = curH,
                        zone = engine.state.value.settings.detectionZone
                    )
                }
                params.x = safe.first
                params.y = safe.second
                runCatching { windowManager.updateViewLayout(container, params) }
                engine.updatePanel1Placement(
                    engine.state.value.settings.panel1Placement.copy(
                        x = safe.first.toFloat() / curW,
                        y = safe.second.toFloat() / curH,
                        width = (viewW.toFloat() / curW).coerceIn(0.14f, 0.85f),
                        height = (viewH.toFloat() / curH).coerceIn(0.06f, 0.65f)
                    )
                )
            }
        )

        removeViewSafely(panel1View)
        panel1View = container
        panel1Params = params
        runCatching { windowManager.addView(container, params) }
    }

    private fun buildPanel1Content(
        state: SessionUiState,
        report: ReportItem?,
        pendingCount: Int
    ): LinearLayout {
        val collapsed = state.settings.panel1Placement.collapsed
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#F013182B", if (report != null) "#FF8B5CF6" else "#FF313D66", strokeDp = 2, radiusDp = 16)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        header.addView(TextView(this).apply {
            text = if (pendingCount > 0 && collapsed) "BARAN ($pendingCount)" else "BARAN TOOLS"
            setTextColor(Color.parseColor("#FFA78BFA"))
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })

        if (!collapsed) {
            header.addView(TextView(this).apply {
                text = " ЗОНА "
                setTextColor(Color.parseColor("#FF22D3EE"))
                textSize = 10f
                typeface = Typeface.DEFAULT_BOLD
                background = roundedBg("#FF0B2D3D", "#FF22D3EE", 1, 6)
                setPadding(dp(7), dp(6), dp(7), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(5) }
                setOnClickListener { engine.setZoneSelectorActive(true) }
            })

            header.addView(TextView(this).apply {
                text = when (state.settings.panel1Placement.size) {
                    PanelSize.SMALL -> " S "
                    PanelSize.MEDIUM -> " M "
                    PanelSize.LARGE -> " L "
                }
                setTextColor(Color.parseColor("#FFBCC6E0"))
                textSize = 11f
                typeface = Typeface.MONOSPACE
                background = roundedBg("#FF1C2340", "#FF46568E", 1, 6)
                setPadding(dp(8), dp(6), dp(8), dp(6))
                setOnClickListener { engine.cyclePanel1Size() }
            })
        }

        header.addView(TextView(this).apply {
            text = if (collapsed) " + " else " − "
            setTextColor(Color.parseColor("#FFF4F7FF"))
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            background = roundedBg("#FF1C2340", "#FF46568E", 1, 6)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(5) }
            setOnClickListener { engine.togglePanel1Collapsed() }
        })
        root.addView(header)

        if (collapsed) return root

        val scopeText = when {
            state.settings.scanFullScreen && state.settings.scanAllApps -> "ВЕСЬ ЭКРАН • ВСЕ ПРИЛ."
            state.settings.scanAllApps -> "ЗОНА • ВСЕ ПРИЛ."
            else -> "ТОЛЬКО ИГРА"
        }

        root.addView(TextView(this).apply {
            val qInfo = if (pendingCount > 1) "  •  +$pendingCount" else ""
            text = if (report != null) "${report.status.labelRu.uppercase()}$qInfo" else "ОЖИДАНИЕ ($scopeText)"
            setTextColor(
                when (report?.status) {
                    ReportStatus.PENDING -> Color.parseColor("#FFA78BFA")
                    ReportStatus.SP_READY_CONFIRM -> Color.parseColor("#FF22D3EE")
                    ReportStatus.SP_SENT_QUICK_ACTIONS -> Color.parseColor("#FF14E0A3")
                    else -> Color.parseColor("#FF7F8DB2")
                }
            )
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(6), 0, dp(4))
        })

        if (report == null) {
            root.addView(TextView(this).apply {
                text = "Ловим Nick[ID]: текст везде (Google, Chrome, Grand Mobile)"
                setTextColor(Color.parseColor("#FFBCC6E0"))
                textSize = 12f
                setPadding(0, dp(4), 0, dp(4))
            })
            return root
        }

        root.addView(TextView(this).apply {
            text = "Игрок: ${report.nick}"
            setTextColor(Color.parseColor("#FFF4F7FF"))
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
        })

        root.addView(TextView(this).apply {
            text = "ID: ${report.playerId}"
            setTextColor(Color.parseColor("#FF22D3EE"))
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(1), 0, dp(4))
        })

        root.addView(TextView(this).apply {
            text = report.text
            setTextColor(Color.parseColor("#FFE4ECFF"))
            textSize = 12f
            background = roundedBg("#FF0B0E1A", "#FF313D66", 1, 8)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        })

        // Preset selector strip when report is PENDING
        if (report.status == ReportStatus.PENDING) {
            val activePreset = state.settings.activePreset
            val scroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                setPadding(0, dp(6), 0, 0)
            }
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            state.settings.replyPresets.forEach { preset ->
                val isSelected = preset.id == activePreset.id
                val badge = if (preset.enterSpec) " • SP" else ""
                row.addView(TextView(this).apply {
                    text = "${preset.title}$badge"
                    textSize = 10f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(
                        when {
                            isSelected -> Color.parseColor("#FFFFFFFF")
                            else -> Color.parseColor("#FFBCC6E0")
                        }
                    )
                    background = roundedBg(
                        fillHex = if (isSelected) "#FF8B5CF6" else "#FF1C2340",
                        strokeHex = if (preset.enterSpec) "#FF14E0A3" else "#FF46568E",
                        strokeDp = 1,
                        radiusDp = 8
                    )
                    setPadding(dp(8), dp(5), dp(8), dp(5))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = dp(5) }
                    setOnClickListener { engine.selectReplyPreset(preset.id) }
                })
            }
            scroll.addView(row)
            root.addView(scroll)
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }

        when (report.status) {
            ReportStatus.PENDING -> {
                val activePreset = state.settings.activePreset
                val acceptLabel = if (activePreset.enterSpec) "ПРИНЯТЬ + SP" else "ОТВЕТИТЬ"
                btnRow.addView(createOverlayButton(acceptLabel, "#FF14E0A3", "#FF05201A") {
                    engine.acceptReport(report.queueId, activePreset.id)
                }, weightedLp(marginEndDp = 6))
                btnRow.addView(createOverlayButton("ПРОПУСК", "#FF3B1424", "#FFF43F5E") {
                    engine.skipReport(report.queueId)
                }, weightedLp())
            }
            ReportStatus.ACCEPTED_WAITING_ANS -> {
                val ansLabel = if (report.enterSpec) "ОТПР. /ANS → SP" else "ОТПР. /ANS"
                btnRow.addView(createOverlayButton(ansLabel, "#FF8B5CF6", "#FFFFFFFF") {
                    engine.confirmAnsSent()
                }, weightedLp(marginEndDp = 6))
                btnRow.addView(createOverlayButton("ПРОПУСК", "#FF3B1424", "#FFF43F5E") {
                    engine.skipReport(report.queueId)
                }, weightedLp())
            }
            ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN,
            ReportStatus.SP_READY_CONFIRM -> {
                btnRow.addView(createOverlayButton("ПОДГОТОВИТЬ /SP", "#FF22D3EE", "#FF061B24") {
                    engine.prepareAndConfirmSp()
                }, weightedLp(marginEndDp = 6))
                btnRow.addView(createOverlayButton("ЗАВЕРШИТЬ", "#FF1C2340", "#FFF4F7FF") {
                    engine.completeActiveReport(report.queueId)
                }, weightedLp())
            }
            ReportStatus.SP_SENT_QUICK_ACTIONS -> {
                btnRow.addView(createOverlayButton("ЗАВЕРШИТЬ #${report.playerId}", "#FF1C2340", "#FF14E0A3") {
                    engine.completeActiveReport(report.queueId)
                }, weightedLp())
            }
            else -> Unit
        }

        root.addView(btnRow)
        return root
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun syncPanel2(state: SessionUiState) {
        if (isDraggingPanel2) return

        val target = state.panel2Report
        if (target == null) {
            if (panel2View != null) {
                removeViewSafely(panel2View)
                panel2View = null
                panel2Params = null
                lastPanel2Key = null
            }
            return
        }

        val p2 = state.settings.panel2Placement
        val key = "${target.queueId}|${target.playerId}|${p2.x}|${p2.y}|${state.settings.scanFullScreen}"
        if (panel2View != null && key == lastPanel2Key) return
        lastPanel2Key = key

        val (sw, sh) = getScreenSize()
        val widthPx = dp(172).coerceAtMost((sw * 0.48f).toInt())

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#F013182B", "#FF22D3EE", strokeDp = 2, radiusDp = 16)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        container.addView(TextView(this).apply {
            text = "БЫСТРЫЕ ДЕЙСТВИЯ"
            setTextColor(Color.parseColor("#FF22D3EE"))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
        })
        container.addView(TextView(this).apply {
            text = target.nick
            setTextColor(Color.parseColor("#FFF4F7FF"))
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(4), 0, 0)
        })
        container.addView(TextView(this).apply {
            text = "ID: ${target.playerId}"
            setTextColor(Color.parseColor("#FFA78BFA"))
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(1), 0, dp(8))
        })
        container.addView(createOverlayButton("SLAP  /${target.playerId}", "#FFF43F5E", "#FFFFFFFF") {
            engine.triggerSlap()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)).apply {
            bottomMargin = dp(6)
        })
        container.addView(createOverlayButton("SPAWN  /${target.playerId}", "#FF14E0A3", "#FF05201A") {
            engine.triggerSpawn()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)))

        val params = panel2Params ?: WindowManager.LayoutParams(
            widthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        params.width = widthPx
        val clamped = if (state.settings.scanFullScreen) {
            Triple(
                (p2.x * sw).toInt().coerceIn(0, (sw - widthPx).coerceAtLeast(0)),
                (p2.y * sh).toInt().coerceIn(0, (sh - dp(186)).coerceAtLeast(0)),
                false
            )
        } else {
            DetectionZoneGeometry.clampPixelsOutsideZone(
                x = (p2.x * sw).toInt(),
                y = (p2.y * sh).toInt(),
                panelWidth = widthPx,
                panelHeight = dp(186),
                screenWidth = sw,
                screenHeight = sh,
                zone = state.settings.detectionZone
            )
        }
        params.x = clamped.first
        params.y = clamped.second

        attachDragBehavior(
            dragHandle = container,
            params = params,
            onDragStateChange = { dragging -> isDraggingPanel2 = dragging },
            onPositionCommitted = { newX, newY ->
                val (curW, curH) = getScreenSize()
                val viewW = container.width.takeIf { it > 0 } ?: widthPx
                val viewH = container.height.takeIf { it > 0 } ?: dp(186)
                val safe = if (engine.state.value.settings.scanFullScreen) {
                    Triple(
                        newX.coerceIn(0, (curW - viewW).coerceAtLeast(0)),
                        newY.coerceIn(0, (curH - viewH).coerceAtLeast(0)),
                        false
                    )
                } else {
                    DetectionZoneGeometry.clampPixelsOutsideZone(
                        x = newX,
                        y = newY,
                        panelWidth = viewW,
                        panelHeight = viewH,
                        screenWidth = curW,
                        screenHeight = curH,
                        zone = engine.state.value.settings.detectionZone
                    )
                }
                params.x = safe.first
                params.y = safe.second
                runCatching { windowManager.updateViewLayout(container, params) }
                engine.updatePanel2Placement(
                    engine.state.value.settings.panel2Placement.copy(
                        x = safe.first.toFloat() / curW,
                        y = safe.second.toFloat() / curH,
                        width = (viewW.toFloat() / curW).coerceIn(0.14f, 0.85f),
                        height = (viewH.toFloat() / curH).coerceIn(0.06f, 0.65f)
                    )
                )
            }
        )

        removeViewSafely(panel2View)
        panel2View = container
        panel2Params = params
        runCatching { windowManager.addView(container, params) }
    }

    private fun createOverlayButton(
        label: String,
        bgHex: String,
        textHex: String,
        onClick: () -> Unit
    ): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(textHex))
            background = roundedBg(bgHex, "#33FFFFFF", 1, 10)
            minimumHeight = dp(42)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setOnClickListener { onClick() }
        }
    }

    private fun weightedLp(marginEndDp: Int = 0): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(0, dp(42), 1f).apply {
            marginEnd = dp(marginEndDp)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragBehavior(
        dragHandle: View,
        params: WindowManager.LayoutParams,
        onDragStateChange: (Boolean) -> Unit,
        onPositionCommitted: (Int, Int) -> Unit
    ) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        dragHandle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    onDragStateChange(true)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 6 || abs(dy) > 6) {
                        moved = true
                    }
                    params.x = initialX + dx
                    params.y = initialY + dy
                    runCatching { windowManager.updateViewLayout(dragHandle, params) }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    onDragStateChange(false)
                    if (moved) {
                        onPositionCommitted(params.x, params.y)
                    }
                    moved
                }
                else -> false
            }
        }
    }

    private fun removeViewSafely(view: View?) {
        if (view != null) {
            runCatching { windowManager.removeView(view) }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        engine.setZoneSelectorActive(false)
        serviceScope.cancel()
        hideZoneSelector()
        hideFloatingPanelsTemporarily()
        engine.setOverlayServiceRunning(false)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.example.ACTION_STOP_OVERLAY"
        const val ACTION_OPEN_ZONE_SELECTOR = "com.example.ACTION_OPEN_ZONE_SELECTOR"

        fun start(context: Context) {
            val intent = Intent(context, BaranOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun openZoneSelector(context: Context) {
            val intent = Intent(context, BaranOverlayService::class.java).apply {
                action = ACTION_OPEN_ZONE_SELECTOR
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, BaranOverlayService::class.java))
        }
    }
}
