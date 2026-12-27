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
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.example.BaranApplication
import com.example.MainActivity
import com.example.R
import com.example.data.BaranSessionEngine
import com.example.data.DetectionZoneGeometry
import com.example.data.ReplyPreset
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
 * Flicker-free persistent overlay service over Grand Mobile (and any app):
 * - Panel 1 ("BARAN TOOLS"): СЛЕДИТЬ (/sp ID), ПРОПУСТИТЬ, ДРУГИЕ ОТВЕТЫ (user presets),
 *   ME & АДМ panel toggles, ЗОНА, КЛИК, lock/unlock, collapse, and independent WxH corner resize.
 * - SecondaryOverlayPanels: ME panel, АДМИН panel, and PC-Tools-style Spec Actions panel (ДЕЙСТВИЯ).
 * - Built-in translucent NumericIdKeypadOverlayView for instant ID entry.
 * - Strictly vector icons only — zero emojis.
 */
class BaranOverlayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private lateinit var secondaryPanels: SecondaryOverlayPanels
    private var collectorJob: Job? = null

    private var p1Holder: Panel1Holder? = null
    private var p1Params: WindowManager.LayoutParams? = null
    private var isDraggingPanel1 = false
    private var otherRepliesExpanded = false
    private var lastRenderedRepliesKey: String? = null
    private var lastP1BorderKey: String? = null
    private var lastP1ChipsKey: String? = null

    private var zoneOverlayView: View? = null
    private var zoneOverlayParams: WindowManager.LayoutParams? = null
    private var lastZoneKey: String? = null

    private var zoneSelectorView: View? = null
    private var myIdZoneSelectorView: View? = null
    private var autoClickSetupView: View? = null
    private var numericKeypadView: View? = null

    private val engine: BaranSessionEngine
        get() = (application as BaranApplication).sessionEngine

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        secondaryPanels = SecondaryOverlayPanels(
            context = this,
            windowManager = windowManager,
            engine = engine,
            overlayType = ::overlayType,
            getScreenSize = ::getScreenSize,
            onRequestNumericInput = ::showNumericKeypad
        )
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
                    when {
                        state.zoneSelectorActive -> {
                            hideAutoClickSetup()
                            hideNumericKeypad()
                            hideMyIdZoneSelector()
                            setPanelsVisibility(false)
                            showZoneSelector(state)
                        }
                        state.myIdZoneSelectorActive -> {
                            hideAutoClickSetup()
                            hideNumericKeypad()
                            hideZoneSelector()
                            setPanelsVisibility(false)
                            showMyIdZoneSelector(state)
                        }
                        state.autoClickSetupActive -> {
                            hideZoneSelector()
                            hideMyIdZoneSelector()
                            hideNumericKeypad()
                            setPanelsVisibility(false)
                            showAutoClickSetup(state)
                        }
                        else -> {
                            hideZoneSelector()
                            hideMyIdZoneSelector()
                            hideAutoClickSetup()
                            setPanelsVisibility(true)
                            syncZoneOverlay(state)
                            syncPanel1InPlace(state)
                            secondaryPanels.syncAll(state)
                        }
                    }
                }
            }
        }

        when (intent?.action) {
            ACTION_OPEN_ZONE_SELECTOR -> engine.setZoneSelectorActive(true)
            ACTION_OPEN_MY_ID_ZONE_SELECTOR -> engine.setMyIdZoneSelectorActive(true)
            ACTION_OPEN_AUTOCLICK_SETUP -> engine.setAutoClickSetupActive(true)
        }

        return START_STICKY
    }

    private fun startForegroundNotification() {
        val openPending = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPending = PendingIntent.getService(
            this, 1,
            Intent(this, BaranOverlayService::class.java).apply { action = ACTION_STOP },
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
            .addAction(0, getString(R.string.action_stop_service), stopPending)
            .build()

        startForeground(AlertNotifier.SERVICE_NOTIFICATION_ID, notification)
    }

    private fun setPanelsVisibility(visible: Boolean) {
        val vis = if (visible) View.VISIBLE else View.GONE
        p1Holder?.root?.visibility = vis
        secondaryPanels.setAllVisible(visible)
        if (!visible) {
            zoneOverlayView?.visibility = View.GONE
        }
    }

    private fun showNumericKeypad(
        title: String,
        initialValue: String,
        confirmLabel: String,
        onConfirm: (String) -> Unit
    ) {
        hideNumericKeypad()
        val keypad = NumericIdKeypadOverlayView(
            context = this,
            title = title,
            initialValue = initialValue,
            confirmLabel = confirmLabel,
            onConfirm = { entered ->
                hideNumericKeypad()
                onConfirm(entered)
            },
            onCancel = { hideNumericKeypad() }
        )
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        numericKeypadView = keypad
        runCatching { windowManager.addView(keypad, params) }
    }

    private fun hideNumericKeypad() {
        if (numericKeypadView != null) {
            removeViewSafely(numericKeypadView)
            numericKeypadView = null
        }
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
            onCancel = { engine.setZoneSelectorActive(false) }
        )
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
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

    private fun showMyIdZoneSelector(state: SessionUiState) {
        if (myIdZoneSelectorView != null) return
        val selector = ZoneSelectorOverlayView(
            context = this,
            initialZone = state.settings.myIdZone,
            titleText = "ЗОНА ВАШЕГО ID (ME)",
            subtitleText = "Выделите область, где написано: ник, дата и ID: (ваш ID)",
            tagText = "МОЙ ID",
            smallMode = true,
            onSave = { newZone ->
                engine.updateMyIdZone(newZone)
                engine.setMyIdZoneSelectorActive(false)
            },
            onCancel = { engine.setMyIdZoneSelectorActive(false) }
        )
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        myIdZoneSelectorView = selector
        runCatching { windowManager.addView(selector, params) }
    }

    private fun hideMyIdZoneSelector() {
        if (myIdZoneSelectorView != null) {
            removeViewSafely(myIdZoneSelectorView)
            myIdZoneSelectorView = null
        }
    }

    private fun showAutoClickSetup(state: SessionUiState) {
        if (autoClickSetupView != null) return
        val view = AutoClickSetupOverlayView(
            context = this,
            detectionZone = state.settings.detectionZone,
            initialChatPoint = state.settings.autoClickChatPoint,
            initialInputPoint = state.settings.autoClickInputPoint,
            onSave = { chatPt, inputPt ->
                engine.saveAutoClickPoints(chatPt, inputPt, enable = true)
                engine.setAutoClickSetupActive(false)
            },
            onTest = { chatPt, inputPt ->
                val delayMs = engine.state.value.settings.autoClickDelayMs.toLong()
                BaranAccessibilityService.instance?.performFastChatOpenSequence(chatPt, inputPt, delayMs)
            },
            onCancel = { engine.setAutoClickSetupActive(false) }
        )
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        autoClickSetupView = view
        runCatching { windowManager.addView(view, params) }
    }

    private fun hideAutoClickSetup() {
        if (autoClickSetupView != null) {
            removeViewSafely(autoClickSetupView)
            autoClickSetupView = null
        }
    }

    private fun destroyAllWindows() {
        hideNumericKeypad()
        removeViewSafely(p1Holder?.root)
        p1Holder = null
        p1Params = null
        lastP1BorderKey = null
        lastP1ChipsKey = null

        secondaryPanels.destroyAll()

        removeViewSafely(zoneOverlayView)
        zoneOverlayView = null
        zoneOverlayParams = null
        lastZoneKey = null
    }

    private fun syncZoneOverlay(state: SessionUiState) {
        if (!state.settings.showZoneOverlay || state.settings.scanFullScreen) {
            zoneOverlayView?.visibility = View.GONE
            return
        }

        val z = state.settings.detectionZone
        val key = "${z.left}:${z.top}:${z.width}:${z.height}"
        val (sw, sh) = getScreenSize()
        val params = zoneOverlayParams ?: WindowManager.LayoutParams(
            (z.width * sw).toInt().coerceAtLeast(dp(80)),
            (z.height * sh).toInt().coerceAtLeast(dp(60)),
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }

        if (zoneOverlayView == null) {
            val frame = FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(6).toFloat()
                    setColor(Color.parseColor("#0622D3EE"))
                    setStroke(dp(1), Color.parseColor("#4422D3EE"), dp(6).toFloat(), dp(6).toFloat())
                }
            }
            params.x = (z.left * sw).toInt()
            params.y = (z.top * sh).toInt()
            params.width = (z.width * sw).toInt().coerceAtLeast(dp(80))
            params.height = (z.height * sh).toInt().coerceAtLeast(dp(60))
            zoneOverlayView = frame
            zoneOverlayParams = params
            lastZoneKey = key
            runCatching { windowManager.addView(frame, params) }
        } else {
            zoneOverlayView?.visibility = View.VISIBLE
            if (key != lastZoneKey) {
                lastZoneKey = key
                params.x = (z.left * sw).toInt()
                params.y = (z.top * sh).toInt()
                params.width = (z.width * sw).toInt().coerceAtLeast(dp(80))
                params.height = (z.height * sh).toInt().coerceAtLeast(dp(60))
                runCatching { windowManager.updateViewLayout(zoneOverlayView, params) }
            }
        }
    }

    // ---- Persistent Zero-Flicker Panel 1 (BARAN TOOLS) ----

    private class Panel1Holder(
        val root: LinearLayout,
        val header: LinearLayout,
        val title: TextView,
        val lockIcon: ImageView,
        val zoneIcon: ImageView,
        val clickIcon: ImageView,
        val mePill: TextView,
        val admPill: TextView,
        val collapseIcon: ImageView,
        val scroll: ScrollView,
        val statusText: TextView,
        val chatPromptBanner: LinearLayout,
        val chatPromptText: TextView,
        val chatAutoClickBtn: TextView,
        val waitingHint: TextView,
        val reportBox: LinearLayout,
        val nickText: TextView,
        val idText: TextView,
        val msgText: TextView,
        val btnRow: LinearLayout,
        val primaryBtn: Button,
        val secondaryBtn: Button,
        val otherRepliesBtn: Button,
        val otherRepliesList: LinearLayout,
        val footerRow: View,
        val resizeGrip: ImageView
    )

    @SuppressLint("ClickableViewAccessibility")
    private fun createPanel1Holder(): Panel1Holder {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(OverlayColors.PANEL_BG, OverlayColors.PANEL_BORDER, strokeDp = 2, radiusDp = 12)
            setPadding(dp(9), dp(7), dp(9), dp(5))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = TextView(this).apply {
            text = "BARAN"
            setTextColor(Color.parseColor(OverlayColors.PURPLE_TEXT))
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(title)

        val mePill = textPillChip("ME", OverlayColors.TILE_BG, OverlayColors.TILE_BORDER, OverlayColors.CYAN_TEXT) {
            engine.toggleMePanelVisible()
        }
        val admPill = textPillChip("АДМ", OverlayColors.TILE_BG, OverlayColors.TILE_BORDER, OverlayColors.AMBER_TEXT) {
            engine.toggleAdminPanelVisible()
        }
        val lockIcon = iconChip(R.drawable.ic_ov_unlock, "Закрепить") { engine.togglePanel1Locked() }
        val zoneIcon = iconChip(R.drawable.ic_ov_zone, "Зона чата", OverlayColors.CYAN_BG, OverlayColors.CYAN_STROKE, OverlayColors.CYAN_TEXT) {
            engine.setZoneSelectorActive(true)
        }
        val clickIcon = iconChip(R.drawable.ic_ov_click, "Автокликер", OverlayColors.PURPLE_BG, OverlayColors.PURPLE_STROKE, OverlayColors.PURPLE_TEXT) {
            engine.setAutoClickSetupActive(true)
        }
        val collapseIcon = iconChip(R.drawable.ic_ov_collapse, "Свернуть") { engine.togglePanel1Collapsed() }

        listOf(mePill, admPill, lockIcon, zoneIcon, clickIcon, collapseIcon).forEach { header.addView(it) }
        root.addView(header)

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val statusText = TextView(this).apply {
            textSize = 9.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(4), 0, dp(3))
        }
        body.addView(statusText)

        val chatPromptBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg(OverlayColors.AMBER_BG, OverlayColors.AMBER_STROKE, 1, 7)
            setPadding(dp(7), dp(4), dp(5), dp(4))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(4) }
        }
        val chatPromptText = TextView(this).apply {
            text = "Открой чат"
            setTextColor(Color.parseColor(OverlayColors.AMBER_TEXT))
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val chatAutoClickBtn = TextView(this).apply {
            text = "ОТКРЫТЬ"
            setTextColor(Color.parseColor(OverlayColors.ON_EMERALD))
            textSize = 9f
            typeface = Typeface.DEFAULT_BOLD
            background = roundedBg(OverlayColors.EMERALD_SOLID, OverlayColors.EMERALD_STROKE, 0, 5)
            setPadding(dp(6), dp(3), dp(6), dp(3))
            setOnClickListener { engine.requestManualAutoClickChat() }
        }
        chatPromptBanner.addView(chatPromptText)
        chatPromptBanner.addView(chatAutoClickBtn)
        body.addView(chatPromptBanner)

        val waitingHint = TextView(this).apply {
            text = "Ожидание репорта..."
            setTextColor(Color.parseColor(OverlayColors.MUTED_TEXT))
            textSize = 10.5f
            setPadding(0, dp(2), 0, dp(2))
        }
        body.addView(waitingHint)

        val reportBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val nickText = TextView(this).apply {
            setTextColor(Color.parseColor(OverlayColors.TILE_TEXT))
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
        }
        val idText = TextView(this).apply {
            setTextColor(Color.parseColor(OverlayColors.CYAN_TEXT))
            textSize = 11f
            typeface = Typeface.MONOSPACE
        }
        val msgText = TextView(this).apply {
            setTextColor(Color.parseColor("#FFE2E8F0"))
            textSize = 11.5f
            background = roundedBg(OverlayColors.BODY_BG, OverlayColors.PANEL_BORDER, 1, 8)
            setPadding(dp(7), dp(5), dp(7), dp(5))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(3) }
        }
        reportBox.addView(nickText)
        reportBox.addView(idText)
        reportBox.addView(msgText)
        body.addView(reportBox)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(0, dp(6), 0, 0)
        }
        val primaryBtn = hudButton(
            "СЛЕДИТЬ", OverlayColors.EMERALD_SOLID, OverlayColors.EMERALD_STROKE, OverlayColors.ON_EMERALD,
            textSizeSp = 10.5f, heightDp = 38
        ) {
            val report = engine.state.value.primaryReport ?: return@hudButton
            when (report.status) {
                ReportStatus.SP_SENT_QUICK_ACTIONS -> engine.completeActiveReport(report.queueId)
                ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN, ReportStatus.SP_READY_CONFIRM -> engine.enterSpecForReport(report.queueId)
                else -> engine.followReport(report.queueId)
            }
        }
        val secondaryBtn = hudButton(
            "ПРОПУСТИТЬ", OverlayColors.CRIMSON_BG, OverlayColors.CRIMSON_STROKE, OverlayColors.CRIMSON_TEXT,
            textSizeSp = 10.5f, heightDp = 38
        ) {
            val report = engine.state.value.primaryReport ?: return@hudButton
            otherRepliesExpanded = false
            engine.skipReport(report.queueId)
        }
        btnRow.addView(primaryBtn, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(5) })
        btnRow.addView(secondaryBtn, LinearLayout.LayoutParams(0, dp(38), 1f))
        body.addView(btnRow)

        val otherRepliesBtn = hudButton(
            "ДРУГИЕ ОТВЕТЫ",
            OverlayColors.TILE_BG,
            OverlayColors.TILE_BORDER,
            OverlayColors.TILE_TEXT,
            textSizeSp = 10f,
            heightDp = 32
        ) {
            otherRepliesExpanded = !otherRepliesExpanded
            lastRenderedRepliesKey = null
            syncPanel1InPlace(engine.state.value)
        }.apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(32)
            ).apply { topMargin = dp(5) }
        }
        body.addView(otherRepliesBtn)

        val otherRepliesList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = roundedBg(OverlayColors.BODY_BG, OverlayColors.TILE_BORDER, 1, 8)
            setPadding(dp(5), dp(5), dp(5), dp(3))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        body.addView(otherRepliesList)

        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val footerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, 0)
        }
        val footerHint = TextView(this).apply {
            text = "Угол — размер"
            setTextColor(Color.parseColor("#8894A3B8"))
            textSize = 8.5f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val resizeGrip = resizeGripIcon()
        footerRow.addView(footerHint)
        footerRow.addView(resizeGrip, LinearLayout.LayoutParams(dp(24), dp(24)))
        root.addView(footerRow)

        return Panel1Holder(
            root, header, title, lockIcon, zoneIcon, clickIcon, mePill, admPill, collapseIcon,
            scroll, statusText, chatPromptBanner, chatPromptText, chatAutoClickBtn, waitingHint,
            reportBox, nickText, idText, msgText, btnRow, primaryBtn, secondaryBtn,
            otherRepliesBtn, otherRepliesList, footerRow, resizeGrip
        )
    }

    private fun renderOtherRepliesIfNeeded(
        holder: Panel1Holder,
        presets: List<ReplyPreset>,
        showSection: Boolean
    ) {
        holder.otherRepliesBtn.visibility = if (showSection) View.VISIBLE else View.GONE
        if (!showSection) {
            otherRepliesExpanded = false
            holder.otherRepliesList.visibility = View.GONE
            return
        }
        holder.otherRepliesBtn.text = if (otherRepliesExpanded) "СКРЫТЬ ОТВЕТЫ" else "ДРУГИЕ ОТВЕТЫ (${presets.size})"
        holder.otherRepliesList.visibility = if (otherRepliesExpanded) View.VISIBLE else View.GONE
        if (!otherRepliesExpanded) return

        val key = presets.joinToString(";") { "${it.id}:${it.title}:${it.enterSpec}" }
        if (key == lastRenderedRepliesKey) return
        lastRenderedRepliesKey = key

        holder.otherRepliesList.removeAllViews()
        if (presets.isEmpty()) {
            holder.otherRepliesList.addView(TextView(this).apply {
                text = "Нет своих ответов. Добавьте в Настройках."
                setTextColor(Color.parseColor(OverlayColors.MUTED_TEXT))
                textSize = 9.5f
                setPadding(dp(4), dp(4), dp(4), dp(4))
            })
        } else {
            presets.forEach { preset ->
                val label = if (preset.enterSpec) "${preset.title}  [SP]" else preset.title
                val bg = if (preset.enterSpec) OverlayColors.EMERALD_BG else OverlayColors.TILE_BG
                val stroke = if (preset.enterSpec) OverlayColors.EMERALD_STROKE else OverlayColors.TILE_BORDER
                val fg = if (preset.enterSpec) OverlayColors.EMERALD_TEXT else OverlayColors.TILE_TEXT
                val btn = hudButton(label, bg, stroke, fg, textSizeSp = 10f, heightDp = 32) {
                    val report = engine.state.value.primaryReport ?: return@hudButton
                    otherRepliesExpanded = false
                    engine.sendCustomReply(preset.id, report.queueId)
                }
                holder.otherRepliesList.addView(
                    btn,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(32)).apply {
                        bottomMargin = dp(3)
                    }
                )
            }
        }
    }

    private fun syncPanel1InPlace(state: SessionUiState) {
        if (isDraggingPanel1) return
        val p1 = state.settings.panel1Placement
        val report = state.primaryReport
        val pendingCount = state.pendingQueue.size
        val (sw, sh) = getScreenSize()

        val holder = p1Holder ?: createPanel1Holder().also { created ->
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
            p1Holder = created
            p1Params = params

            val commitPos: (Int, Int) -> Unit = { newX, newY ->
                val (curW, curH) = getScreenSize()
                val vw = created.root.width.takeIf { it > 0 } ?: dp(270)
                val vh = created.root.height.takeIf { it > 0 } ?: dp(140)
                val (cx, cy) = clampPx(newX, newY, vw, vh, curW, curH, engine.state.value)
                params.x = cx
                params.y = cy
                runCatching { windowManager.updateViewLayout(created.root, params) }
                engine.updatePanel1Placement(
                    engine.state.value.settings.panel1Placement.copy(
                        x = cx.toFloat() / curW,
                        y = cy.toFloat() / curH,
                        width = (vw.toFloat() / curW).coerceIn(0.14f, 0.90f),
                        height = (vh.toFloat() / curH).coerceIn(0.06f, 0.85f)
                    )
                )
            }
            attachOverlayDragBehavior(windowManager, created.root, created.header, params, { engine.state.value.settings.panel1Placement.locked }, { isDraggingPanel1 = it }, commitPos)
            attachOverlayDragBehavior(windowManager, created.root, created.root, params, { engine.state.value.settings.panel1Placement.locked }, { isDraggingPanel1 = it }, commitPos)

            attachOverlayResizeBehavior(
                windowManager = windowManager,
                windowRoot = created.root,
                resizeHandle = created.resizeGrip,
                params = params,
                minWidthPx = dp(210),
                maxWidthPx = { (getScreenSize().first * 0.94f).toInt() },
                minHeightPx = dp(120),
                maxHeightPx = { (getScreenSize().second * 0.86f).toInt() },
                isLocked = { engine.state.value.settings.panel1Placement.locked },
                onResizeStateChange = { isDraggingPanel1 = it },
                onResizeStart = {
                    val slp = created.scroll.layoutParams as LinearLayout.LayoutParams
                    if (slp.height != 0 || slp.weight != 1f) {
                        slp.height = 0
                        slp.weight = 1f
                        created.scroll.layoutParams = slp
                    }
                },
                onSizeCommitted = { wPx, hPx ->
                    val (curW, curH) = getScreenSize()
                    engine.updatePanel1Placement(
                        engine.state.value.settings.panel1Placement.copy(
                            widthDp = pxToDp(wPx).coerceIn(210, 680),
                            heightDp = pxToDp(hPx).coerceIn(120, 620),
                            width = (wPx.toFloat() / curW).coerceIn(0.14f, 0.90f),
                            height = (hPx.toFloat() / curH).coerceIn(0.06f, 0.85f)
                        )
                    )
                }
            )
            runCatching { windowManager.addView(created.root, params) }
        }

        val params = p1Params ?: return
        val collapsed = p1.collapsed

        val borderKey = "${p1.locked}:${report != null}"
        if (borderKey != lastP1BorderKey) {
            lastP1BorderKey = borderKey
            holder.root.background = roundedBg(
                OverlayColors.PANEL_BG,
                when {
                    p1.locked -> OverlayColors.PANEL_BORDER_LOCKED
                    report != null -> OverlayColors.PANEL_BORDER_REPORT
                    else -> OverlayColors.PANEL_BORDER
                },
                strokeDp = 2,
                radiusDp = 12
            )
        }

        holder.title.text = when {
            collapsed && pendingCount > 0 -> "BARAN ($pendingCount)"
            collapsed -> "BARAN"
            pendingCount > 1 -> "BARAN +$pendingCount"
            else -> "BARAN"
        }

        val chipsKey = "${state.settings.mePanelVisible}:${state.settings.adminPanelVisible}:${p1.locked}:${state.settings.autoClickEnabled}:$collapsed"
        if (chipsKey != lastP1ChipsKey) {
            lastP1ChipsKey = chipsKey
            holder.mePill.background = roundedBg(
                if (state.settings.mePanelVisible) OverlayColors.CYAN_BG else OverlayColors.TILE_BG,
                if (state.settings.mePanelVisible) OverlayColors.CYAN_STROKE else OverlayColors.TILE_BORDER,
                1, 7
            )
            holder.admPill.background = roundedBg(
                if (state.settings.adminPanelVisible) OverlayColors.AMBER_BG else OverlayColors.TILE_BG,
                if (state.settings.adminPanelVisible) OverlayColors.AMBER_STROKE else OverlayColors.TILE_BORDER,
                1, 7
            )

            holder.lockIcon.setImageResource(if (p1.locked) R.drawable.ic_ov_lock else R.drawable.ic_ov_unlock)
            holder.lockIcon.setColorFilter(Color.parseColor(if (p1.locked) OverlayColors.AMBER_TEXT else OverlayColors.TILE_TEXT))
            holder.lockIcon.visibility = if (collapsed) View.GONE else View.VISIBLE
            holder.zoneIcon.visibility = if (collapsed) View.GONE else View.VISIBLE
            holder.clickIcon.visibility = if (collapsed) View.GONE else View.VISIBLE
            holder.clickIcon.background = roundedBg(
                if (state.settings.autoClickEnabled) OverlayColors.EMERALD_BG else OverlayColors.PURPLE_BG,
                if (state.settings.autoClickEnabled) OverlayColors.EMERALD_STROKE else OverlayColors.PURPLE_STROKE,
                1, 7
            )
            holder.clickIcon.setColorFilter(
                Color.parseColor(if (state.settings.autoClickEnabled) OverlayColors.EMERALD_TEXT else OverlayColors.PURPLE_TEXT)
            )
            holder.collapseIcon.setImageResource(if (collapsed) R.drawable.ic_ov_expand else R.drawable.ic_ov_collapse)
        }

        holder.scroll.visibility = if (collapsed) View.GONE else View.VISIBLE
        holder.footerRow.visibility = if (collapsed) View.GONE else View.VISIBLE

        if (!collapsed) {
            val showPrompt = state.chatPromptMessage != null && !state.chatInputActive &&
                (report == null || report.status != ReportStatus.SP_SENT_QUICK_ACTIONS)
            holder.chatPromptBanner.visibility = if (showPrompt) View.VISIBLE else View.GONE
            if (showPrompt) {
                holder.chatPromptText.text = state.chatPromptMessage
                holder.chatAutoClickBtn.visibility = if (state.settings.autoClickEnabled) View.VISIBLE else View.GONE
            }

            if (report == null) {
                holder.statusText.text = "ОЖИДАНИЕ РЕПОРТОВ"
                holder.statusText.setTextColor(Color.parseColor(OverlayColors.MUTED_TEXT))
                holder.waitingHint.visibility = View.VISIBLE
                holder.reportBox.visibility = View.GONE
                holder.btnRow.visibility = View.GONE
                renderOtherRepliesIfNeeded(holder, state.settings.replyPresets, showSection = false)
            } else {
                holder.waitingHint.visibility = View.GONE
                holder.reportBox.visibility = View.VISIBLE
                holder.btnRow.visibility = View.VISIBLE

                holder.statusText.text = report.status.labelRu.uppercase()
                holder.statusText.setTextColor(
                    Color.parseColor(
                        when (report.status) {
                            ReportStatus.PENDING -> OverlayColors.PURPLE_TEXT
                            ReportStatus.SP_SENT_QUICK_ACTIONS -> OverlayColors.EMERALD_TEXT
                            else -> OverlayColors.AMBER_TEXT
                        }
                    )
                )
                holder.nickText.text = report.nick
                holder.idText.text = "ID: ${report.playerId}"
                holder.msgText.text = report.text

                when (report.status) {
                    ReportStatus.SP_SENT_QUICK_ACTIONS -> {
                        holder.primaryBtn.text = "ЗАВЕРШИТЬ"
                        holder.primaryBtn.background = roundedBg(OverlayColors.EMERALD_BG, OverlayColors.EMERALD_STROKE, 1, 8)
                        holder.primaryBtn.setTextColor(Color.parseColor(OverlayColors.EMERALD_TEXT))
                        holder.secondaryBtn.visibility = View.GONE
                        renderOtherRepliesIfNeeded(holder, state.settings.replyPresets, showSection = false)
                    }
                    ReportStatus.ANS_SENT_WAITING_CHAT_REOPEN, ReportStatus.SP_READY_CONFIRM -> {
                        holder.primaryBtn.text = "ЗАЙТИ В SPEC"
                        holder.primaryBtn.background = roundedBg(OverlayColors.CYAN_BG, OverlayColors.CYAN_STROKE, 1, 8)
                        holder.primaryBtn.setTextColor(Color.parseColor(OverlayColors.CYAN_TEXT))
                        holder.secondaryBtn.text = "ПРОПУСТИТЬ"
                        holder.secondaryBtn.visibility = View.VISIBLE
                        renderOtherRepliesIfNeeded(holder, state.settings.replyPresets, showSection = false)
                    }
                    else -> {
                        holder.primaryBtn.text = "СЛЕДИТЬ"
                        holder.primaryBtn.background = roundedBg(OverlayColors.EMERALD_SOLID, OverlayColors.EMERALD_STROKE, 1, 8)
                        holder.primaryBtn.setTextColor(Color.parseColor(OverlayColors.ON_EMERALD))
                        holder.secondaryBtn.text = "ПРОПУСТИТЬ"
                        holder.secondaryBtn.visibility = View.VISIBLE
                        renderOtherRepliesIfNeeded(holder, state.settings.replyPresets, showSection = true)
                    }
                }
            }
        }

        val targetWidth = if (collapsed) {
            WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            dp((p1.widthDp.takeIf { it > 0 } ?: 292).coerceIn(210, 680)).coerceAtMost((sw * 0.94f).toInt())
        }
        val targetHeight = if (collapsed || p1.heightDp <= 0) {
            WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            dp(p1.heightDp.coerceIn(120, 620)).coerceAtMost((sh * 0.86f).toInt())
        }
        val estW = if (collapsed) dp(180) else targetWidth
        val estH = if (collapsed) dp(42) else if (targetHeight > 0) targetHeight else dp(180)
        val (cx, cy) = clampPx((p1.x * sw).toInt(), (p1.y * sh).toInt(), estW, estH, sw, sh, state)

        if (params.width != targetWidth || params.height != targetHeight || abs(params.x - cx) > 1 || abs(params.y - cy) > 1) {
            params.width = targetWidth
            params.height = targetHeight
            params.x = cx
            params.y = cy
            val slp = holder.scroll.layoutParams as LinearLayout.LayoutParams
            if (targetHeight == WindowManager.LayoutParams.WRAP_CONTENT) {
                slp.height = LinearLayout.LayoutParams.WRAP_CONTENT
                slp.weight = 0f
            } else {
                slp.height = 0
                slp.weight = 1f
            }
            holder.scroll.layoutParams = slp
            runCatching { windowManager.updateViewLayout(holder.root, params) }
        }
    }

    private fun clampPx(xPx: Int, yPx: Int, wPx: Int, hPx: Int, sw: Int, sh: Int, state: SessionUiState): Pair<Int, Int> {
        return if (state.settings.scanFullScreen) {
            xPx.coerceIn(0, (sw - wPx).coerceAtLeast(0)) to yPx.coerceIn(0, (sh - hPx).coerceAtLeast(0))
        } else {
            val res = DetectionZoneGeometry.clampPixelsOutsideZone(xPx, yPx, wPx, hPx, sw, sh, state.settings.detectionZone)
            res.first to res.second
        }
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

    private fun overlayType(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    } else {
        @Suppress("DEPRECATION")
        WindowManager.LayoutParams.TYPE_PHONE
    }

    private fun removeViewSafely(view: View?) {
        if (view != null) runCatching { windowManager.removeView(view) }
    }

    override fun onDestroy() {
        super.onDestroy()
        engine.setZoneSelectorActive(false)
        engine.setMyIdZoneSelectorActive(false)
        engine.setAutoClickSetupActive(false)
        serviceScope.cancel()
        hideZoneSelector()
        hideMyIdZoneSelector()
        hideAutoClickSetup()
        destroyAllWindows()
        engine.setOverlayServiceRunning(false)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.example.ACTION_STOP_OVERLAY"
        const val ACTION_OPEN_ZONE_SELECTOR = "com.example.ACTION_OPEN_ZONE_SELECTOR"
        const val ACTION_OPEN_MY_ID_ZONE_SELECTOR = "com.example.ACTION_OPEN_MY_ID_ZONE_SELECTOR"
        const val ACTION_OPEN_AUTOCLICK_SETUP = "com.example.ACTION_OPEN_AUTOCLICK_SETUP"

        fun start(context: Context) {
            val intent = Intent(context, BaranOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun openZoneSelector(context: Context) {
            val intent = Intent(context, BaranOverlayService::class.java).apply {
                action = ACTION_OPEN_ZONE_SELECTOR
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun openMyIdZoneSelector(context: Context) {
            val intent = Intent(context, BaranOverlayService::class.java).apply {
                action = ACTION_OPEN_MY_ID_ZONE_SELECTOR
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun openAutoClickSetup(context: Context) {
            val intent = Intent(context, BaranOverlayService::class.java).apply {
                action = ACTION_OPEN_AUTOCLICK_SETUP
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, BaranOverlayService::class.java))
        }
    }
}
