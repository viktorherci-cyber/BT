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
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.example.BaranApplication
import com.example.MainActivity
import com.example.R
import com.example.data.BaranSessionEngine
import com.example.data.DetectionZoneGeometry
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
 * - Panel 1 ("BARAN TOOLS"): updated IN-PLACE (zero remove/add flashes!), only СЛЕДИТЬ & ПРОПУСТИТЬ,
 *   plus direct on-screen lock (pin), size (-/+), ЗОНА, КЛИК (auto-clicker setup), and collapse.
 * - Panel 2 ("БЫСТРЫЕ ДЕЙСТВИЯ"): updated IN-PLACE, with SLAP, SPAWN, and /spoff (closes Panel 2!).
 * - Subtle faint zone overlay frame + full-screen Zone Selector + 2-point Auto-Clicker Setup.
 */
class BaranOverlayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private var collectorJob: Job? = null

    private var p1Holder: Panel1Holder? = null
    private var p1Params: WindowManager.LayoutParams? = null
    private var p2Holder: Panel2Holder? = null
    private var p2Params: WindowManager.LayoutParams? = null
    private var zoneOverlayView: View? = null
    private var zoneOverlayParams: WindowManager.LayoutParams? = null
    private var zoneSelectorView: View? = null
    private var autoClickSetupView: View? = null

    private var isDraggingPanel1 = false
    private var isDraggingPanel2 = false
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
                    when {
                        state.zoneSelectorActive -> {
                            hideAutoClickSetup()
                            setPanelsVisibility(false)
                            showZoneSelector(state)
                        }
                        state.autoClickSetupActive -> {
                            hideZoneSelector()
                            setPanelsVisibility(false)
                            showAutoClickSetup(state)
                        }
                        else -> {
                            hideZoneSelector()
                            hideAutoClickSetup()
                            setPanelsVisibility(true)
                            syncZoneOverlay(state)
                            syncPanel1InPlace(state)
                            syncPanel2InPlace(state)
                        }
                    }
                }
            }
        }

        when (intent?.action) {
            ACTION_OPEN_ZONE_SELECTOR -> engine.setZoneSelectorActive(true)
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
        if (!visible) {
            p2Holder?.root?.visibility = View.GONE
            zoneOverlayView?.visibility = View.GONE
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
        removeViewSafely(p1Holder?.root)
        p1Holder = null
        p1Params = null

        removeViewSafely(p2Holder?.root)
        p2Holder = null
        p2Params = null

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

    // ---- Persistent Zero-Flicker Panel 1 ----

    private class Panel1Holder(
        val root: LinearLayout,
        val title: TextView,
        val lockBtn: TextView,
        val scaleDownBtn: TextView,
        val scaleUpBtn: TextView,
        val zoneBtn: TextView,
        val clickBtn: TextView,
        val collapseBtn: TextView,
        val bodyContainer: LinearLayout,
        val statusText: TextView,
        val chatPromptBanner: LinearLayout,
        val chatPromptText: TextView,
        val chatAutoClickBtn: TextView,
        val reportBox: LinearLayout,
        val nickText: TextView,
        val idText: TextView,
        val msgText: TextView,
        val waitingHint: TextView,
        val btnRow: LinearLayout,
        val primaryBtn: Button,
        val secondaryBtn: Button
    )

    @SuppressLint("ClickableViewAccessibility")
    private fun createPanel1Holder(): Panel1Holder {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#EE13182B", "#FF313D66", strokeDp = 2, radiusDp = 16)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = TextView(this).apply {
            text = "BARAN TOOLS"
            setTextColor(Color.parseColor("#FFA78BFA"))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(title)

        val lockBtn = miniChip("🔓", "#FF1C2340", "#FFBCC6E0") { engine.togglePanel1Locked() }
        val scaleDownBtn = miniChip("−", "#FF1C2340", "#FFBCC6E0") { engine.adjustPanel1Scale(-0.12f) }
        val scaleUpBtn = miniChip("+", "#FF1C2340", "#FFBCC6E0") { engine.adjustPanel1Scale(0.12f) }
        val zoneBtn = miniChip("ЗОНА", "#FF0B2D3D", "#FF22D3EE") { engine.setZoneSelectorActive(true) }
        val clickBtn = miniChip("КЛИК", "#FF221A40", "#FFA78BFA") { engine.setAutoClickSetupActive(true) }
        val collapseBtn = miniChip("▾", "#FF1C2340", "#FFF4F7FF") { engine.togglePanel1Collapsed() }

        listOf(lockBtn, scaleDownBtn, scaleUpBtn, zoneBtn, clickBtn, collapseBtn).forEach {
            header.addView(it)
        }
        root.addView(header)

        val bodyContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val statusText = TextView(this).apply {
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(5), 0, dp(3))
        }
        bodyContainer.addView(statusText)

        // Bright "Открой чат" banner (hidden unless waiting for chat open)
        val chatPromptBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg("#FF2A1806", "#FFF59E0B", 1, 8)
            setPadding(dp(8), dp(5), dp(6), dp(5))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(4) }
        }
        val chatPromptText = TextView(this).apply {
            text = "Открой чат"
            setTextColor(Color.parseColor("#FFFCD34D"))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val chatAutoClickBtn = TextView(this).apply {
            text = "ОТКРЫТЬ"
            setTextColor(Color.parseColor("#FF05201A"))
            textSize = 9f
            typeface = Typeface.DEFAULT_BOLD
            background = roundedBg("#FF14E0A3", "#FF14E0A3", 0, 6)
            setPadding(dp(7), dp(3), dp(7), dp(3))
            setOnClickListener { engine.requestManualAutoClickChat() }
        }
        chatPromptBanner.addView(chatPromptText)
        chatPromptBanner.addView(chatAutoClickBtn)
        bodyContainer.addView(chatPromptBanner)

        val waitingHint = TextView(this).apply {
            text = "Ожидание репорта..."
            setTextColor(Color.parseColor("#FF8F9CC2"))
            textSize = 11f
            setPadding(0, dp(2), 0, dp(2))
        }
        bodyContainer.addView(waitingHint)

        val reportBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val nickText = TextView(this).apply {
            setTextColor(Color.parseColor("#FFF4F7FF"))
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
        }
        val idText = TextView(this).apply {
            setTextColor(Color.parseColor("#FF22D3EE"))
            textSize = 12f
            typeface = Typeface.MONOSPACE
        }
        val msgText = TextView(this).apply {
            setTextColor(Color.parseColor("#FFE4ECFF"))
            textSize = 12f
            background = roundedBg("#FF0B0E1A", "#FF313D66", 1, 8)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        reportBox.addView(nickText)
        reportBox.addView(idText)
        reportBox.addView(msgText)
        bodyContainer.addView(reportBox)

        // ONLY two clean buttons: СЛЕДИТЬ & ПРОПУСТИТЬ
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(0, dp(7), 0, 0)
        }
        val primaryBtn = createOverlayButton("СЛЕДИТЬ", "#FF14E0A3", "#FF05201A") {
            val report = engine.state.value.primaryReport ?: return@createOverlayButton
            when (report.status) {
                ReportStatus.SP_SENT_QUICK_ACTIONS -> engine.completeActiveReport(report.queueId)
                else -> engine.followReport(report.queueId)
            }
        }
        val secondaryBtn = createOverlayButton("ПРОПУСТИТЬ", "#FF3B1424", "#FFF43F5E") {
            val report = engine.state.value.primaryReport ?: return@createOverlayButton
            engine.skipReport(report.queueId)
        }
        btnRow.addView(primaryBtn, weightedLp(marginEndDp = 6))
        btnRow.addView(secondaryBtn, weightedLp())
        bodyContainer.addView(btnRow)

        root.addView(bodyContainer)

        return Panel1Holder(
            root = root,
            title = title,
            lockBtn = lockBtn,
            scaleDownBtn = scaleDownBtn,
            scaleUpBtn = scaleUpBtn,
            zoneBtn = zoneBtn,
            clickBtn = clickBtn,
            collapseBtn = collapseBtn,
            bodyContainer = bodyContainer,
            statusText = statusText,
            chatPromptBanner = chatPromptBanner,
            chatPromptText = chatPromptText,
            chatAutoClickBtn = chatAutoClickBtn,
            reportBox = reportBox,
            nickText = nickText,
            idText = idText,
            msgText = msgText,
            waitingHint = waitingHint,
            btnRow = btnRow,
            primaryBtn = primaryBtn,
            secondaryBtn = secondaryBtn
        )
    }

    private fun syncPanel1InPlace(state: SessionUiState) {
        if (isDraggingPanel1) return
        val p1 = state.settings.panel1Placement
        val scale = p1.scale.coerceIn(0.75f, 1.65f)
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

            attachDragBehavior(
                dragHandle = created.root,
                params = params,
                isLocked = { engine.state.value.settings.panel1Placement.locked },
                onDragStateChange = { isDraggingPanel1 = it },
                onPositionCommitted = { newX, newY ->
                    val (curW, curH) = getScreenSize()
                    val vw = created.root.width.takeIf { it > 0 } ?: dp(260)
                    val vh = created.root.height.takeIf { it > 0 } ?: dp(140)
                    val safe = if (engine.state.value.settings.scanFullScreen) {
                        Triple(
                            newX.coerceIn(0, (curW - vw).coerceAtLeast(0)),
                            newY.coerceIn(0, (curH - vh).coerceAtLeast(0)),
                            false
                        )
                    } else {
                        DetectionZoneGeometry.clampPixelsOutsideZone(
                            newX, newY, vw, vh, curW, curH, engine.state.value.settings.detectionZone
                        )
                    }
                    params.x = safe.first
                    params.y = safe.second
                    runCatching { windowManager.updateViewLayout(created.root, params) }
                    engine.updatePanel1Placement(
                        engine.state.value.settings.panel1Placement.copy(
                            x = safe.first.toFloat() / curW,
                            y = safe.second.toFloat() / curH,
                            width = (vw.toFloat() / curW).coerceIn(0.14f, 0.85f),
                            height = (vh.toFloat() / curH).coerceIn(0.06f, 0.65f)
                        )
                    )
                }
            )
            runCatching { windowManager.addView(created.root, params) }
        }

        val params = p1Params ?: return

        // Update UI IN-PLACE (zero flashing / zero removeView!)
        val collapsed = p1.collapsed
        holder.root.background = roundedBg(
            "#EE13182B",
            if (p1.locked) "#FFF59E0B" else if (report != null) "#FF8B5CF6" else "#FF313D66",
            strokeDp = 2,
            radiusDp = 16
        )

        holder.title.text = when {
            collapsed && pendingCount > 0 -> "BARAN ($pendingCount)"
            collapsed -> "BARAN"
            pendingCount > 1 -> "BARAN TOOLS • +$pendingCount"
            else -> "BARAN TOOLS"
        }
        holder.lockBtn.text = if (p1.locked) "🔒" else "🔓"
        holder.lockBtn.visibility = if (collapsed) View.GONE else View.VISIBLE
        holder.scaleDownBtn.visibility = if (collapsed) View.GONE else View.VISIBLE
        holder.scaleUpBtn.visibility = if (collapsed) View.GONE else View.VISIBLE
        holder.zoneBtn.visibility = if (collapsed) View.GONE else View.VISIBLE
        holder.clickBtn.visibility = if (collapsed) View.GONE else View.VISIBLE
        holder.clickBtn.background = roundedBg(
            if (state.settings.autoClickEnabled) "#FF0B2D26" else "#FF221A40",
            if (state.settings.autoClickEnabled) "#FF14E0A3" else "#FFA78BFA",
            1, 6
        )
        holder.collapseBtn.text = if (collapsed) "▸" else "▾"

        holder.bodyContainer.visibility = if (collapsed) View.GONE else View.VISIBLE

        if (!collapsed) {
            // Scale text & controls cleanly right on the overlay
            holder.nickText.textSize = 13f * scale
            holder.idText.textSize = 12f * scale
            holder.msgText.textSize = 12f * scale
            holder.primaryBtn.textSize = (11f * scale).coerceAtMost(15f)
            holder.secondaryBtn.textSize = (11f * scale).coerceAtMost(15f)

            val showPrompt = state.chatPromptMessage != null && report != null &&
                report.status != ReportStatus.SP_SENT_QUICK_ACTIONS
            holder.chatPromptBanner.visibility = if (showPrompt) View.VISIBLE else View.GONE
            if (showPrompt) {
                holder.chatPromptText.text = state.chatPromptMessage
                holder.chatAutoClickBtn.visibility = if (state.settings.autoClickEnabled) View.VISIBLE else View.GONE
            }

            if (report == null) {
                holder.statusText.text = "ОЖИДАНИЕ РЕПОРТОВ"
                holder.statusText.setTextColor(Color.parseColor("#FF7F8DB2"))
                holder.waitingHint.visibility = View.VISIBLE
                holder.reportBox.visibility = View.GONE
                holder.btnRow.visibility = View.GONE
            } else {
                holder.waitingHint.visibility = View.GONE
                holder.reportBox.visibility = View.VISIBLE
                holder.btnRow.visibility = View.VISIBLE

                holder.statusText.text = report.status.labelRu.uppercase()
                holder.statusText.setTextColor(
                    when (report.status) {
                        ReportStatus.PENDING -> Color.parseColor("#FFA78BFA")
                        ReportStatus.SP_SENT_QUICK_ACTIONS -> Color.parseColor("#FF14E0A3")
                        else -> Color.parseColor("#FFFCD34D")
                    }
                )
                holder.nickText.text = report.nick
                holder.idText.text = "ID: ${report.playerId}"
                holder.msgText.text = report.text

                if (report.status == ReportStatus.SP_SENT_QUICK_ACTIONS) {
                    holder.primaryBtn.text = "ЗАВЕРШИТЬ"
                    holder.primaryBtn.background = roundedBg("#FF1C2340", "#FF14E0A3", 1, 10)
                    holder.primaryBtn.setTextColor(Color.parseColor("#FF14E0A3"))
                    holder.secondaryBtn.visibility = View.GONE
                } else {
                    holder.primaryBtn.text = "СЛЕДИТЬ"
                    holder.primaryBtn.background = roundedBg("#FF14E0A3", "#33FFFFFF", 1, 10)
                    holder.primaryBtn.setTextColor(Color.parseColor("#FF05201A"))
                    holder.secondaryBtn.text = "ПРОПУСТИТЬ"
                    holder.secondaryBtn.visibility = View.VISIBLE
                }
            }
        }

        // Only update WindowManager layout if dimensions or coordinates actually changed
        val targetWidth = if (collapsed) {
            WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            (dp(278) * scale).toInt().coerceIn(dp(210), (sw * 0.94f).toInt())
        }
        val estW = if (collapsed) dp(128) else targetWidth
        val estH = if (collapsed) dp(42) else (dp(186) * scale).toInt()
        val clamped = if (state.settings.scanFullScreen) {
            Triple(
                (p1.x * sw).toInt().coerceIn(0, (sw - estW).coerceAtLeast(0)),
                (p1.y * sh).toInt().coerceIn(0, (sh - estH).coerceAtLeast(0)),
                false
            )
        } else {
            DetectionZoneGeometry.clampPixelsOutsideZone(
                (p1.x * sw).toInt(), (p1.y * sh).toInt(), estW, estH, sw, sh, state.settings.detectionZone
            )
        }

        if (params.width != targetWidth || abs(params.x - clamped.first) > 1 || abs(params.y - clamped.second) > 1) {
            params.width = targetWidth
            params.x = clamped.first
            params.y = clamped.second
            runCatching { windowManager.updateViewLayout(holder.root, params) }
        }
    }

    // ---- Persistent Zero-Flicker Panel 2 (Quick Actions with /spoff) ----

    private class Panel2Holder(
        val root: LinearLayout,
        val lockBtn: TextView,
        val nickText: TextView,
        val idText: TextView,
        val chatPromptText: TextView,
        val slapBtn: Button,
        val spawnBtn: Button,
        val spoffBtn: Button
    )

    @SuppressLint("ClickableViewAccessibility")
    private fun createPanel2Holder(): Panel2Holder {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#EE13182B", "#FF22D3EE", strokeDp = 2, radiusDp = 16)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "ДЕЙСТВИЯ"
            setTextColor(Color.parseColor("#FF22D3EE"))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val lockBtn = miniChip("🔓", "#FF1C2340", "#FFBCC6E0") { engine.togglePanel2Locked() }
        header.addView(lockBtn)
        root.addView(header)

        val nickText = TextView(this).apply {
            setTextColor(Color.parseColor("#FFF4F7FF"))
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(3), 0, 0)
        }
        val idText = TextView(this).apply {
            setTextColor(Color.parseColor("#FFA78BFA"))
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(1), 0, dp(6))
        }
        val chatPromptText = TextView(this).apply {
            text = "Открой чат"
            setTextColor(Color.parseColor("#FFFCD34D"))
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            background = roundedBg("#FF2A1806", "#FFF59E0B", 1, 6)
            setPadding(dp(6), dp(3), dp(6), dp(3))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(5) }
        }
        val slapBtn = createOverlayButton("SLAP", "#FFF43F5E", "#FFFFFFFF") { engine.triggerSlap() }
        val spawnBtn = createOverlayButton("SPAWN", "#FF14E0A3", "#FF05201A") { engine.triggerSpawn() }
        val spoffBtn = createOverlayButton("/spoff (выход)", "#FF3B1424", "#FFFCD34D") { engine.triggerSpoff() }

        root.addView(nickText)
        root.addView(idText)
        root.addView(chatPromptText)
        root.addView(slapBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40)).apply { bottomMargin = dp(5) })
        root.addView(spawnBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40)).apply { bottomMargin = dp(5) })
        root.addView(spoffBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40)))

        return Panel2Holder(root, lockBtn, nickText, idText, chatPromptText, slapBtn, spawnBtn, spoffBtn)
    }

    private fun syncPanel2InPlace(state: SessionUiState) {
        if (isDraggingPanel2) return
        val target = state.panel2Report
        if (target == null) {
            p2Holder?.root?.visibility = View.GONE
            return
        }

        val p2 = state.settings.panel2Placement
        val (sw, sh) = getScreenSize()
        val widthPx = dp(170).coerceAtMost((sw * 0.48f).toInt())

        val holder = p2Holder ?: createPanel2Holder().also { created ->
            val params = WindowManager.LayoutParams(
                widthPx,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
            p2Holder = created
            p2Params = params

            attachDragBehavior(
                dragHandle = created.root,
                params = params,
                isLocked = { engine.state.value.settings.panel2Placement.locked },
                onDragStateChange = { isDraggingPanel2 = it },
                onPositionCommitted = { newX, newY ->
                    val (curW, curH) = getScreenSize()
                    val vw = created.root.width.takeIf { it > 0 } ?: widthPx
                    val vh = created.root.height.takeIf { it > 0 } ?: dp(210)
                    val safe = if (engine.state.value.settings.scanFullScreen) {
                        Triple(
                            newX.coerceIn(0, (curW - vw).coerceAtLeast(0)),
                            newY.coerceIn(0, (curH - vh).coerceAtLeast(0)),
                            false
                        )
                    } else {
                        DetectionZoneGeometry.clampPixelsOutsideZone(
                            newX, newY, vw, vh, curW, curH, engine.state.value.settings.detectionZone
                        )
                    }
                    params.x = safe.first
                    params.y = safe.second
                    runCatching { windowManager.updateViewLayout(created.root, params) }
                    engine.updatePanel2Placement(
                        engine.state.value.settings.panel2Placement.copy(
                            x = safe.first.toFloat() / curW,
                            y = safe.second.toFloat() / curH,
                            width = (vw.toFloat() / curW).coerceIn(0.14f, 0.85f),
                            height = (vh.toFloat() / curH).coerceIn(0.06f, 0.65f)
                        )
                    )
                }
            )
            runCatching { windowManager.addView(created.root, params) }
        }

        holder.root.visibility = View.VISIBLE
        holder.root.background = roundedBg("#EE13182B", if (p2.locked) "#FFF59E0B" else "#FF22D3EE", strokeDp = 2, radiusDp = 16)
        holder.lockBtn.text = if (p2.locked) "🔒" else "🔓"
        holder.nickText.text = target.nick
        holder.idText.text = "ID: ${target.playerId}"
        holder.slapBtn.text = "SLAP /${target.playerId}"
        holder.spawnBtn.text = "SPAWN /${target.playerId}"
        holder.spoffBtn.text = "/spoff"

        val waitingChat = state.pendingQuickCommand != null && !state.chatInputActive
        holder.chatPromptText.visibility = if (waitingChat) View.VISIBLE else View.GONE

        val params = p2Params ?: return
        val clamped = if (state.settings.scanFullScreen) {
            Triple(
                (p2.x * sw).toInt().coerceIn(0, (sw - widthPx).coerceAtLeast(0)),
                (p2.y * sh).toInt().coerceIn(0, (sh - dp(215)).coerceAtLeast(0)),
                false
            )
        } else {
            DetectionZoneGeometry.clampPixelsOutsideZone(
                (p2.x * sw).toInt(), (p2.y * sh).toInt(), widthPx, dp(215), sw, sh, state.settings.detectionZone
            )
        }

        if (params.width != widthPx || abs(params.x - clamped.first) > 1 || abs(params.y - clamped.second) > 1) {
            params.width = widthPx
            params.x = clamped.first
            params.y = clamped.second
            runCatching { windowManager.updateViewLayout(holder.root, params) }
        }
    }

    private fun miniChip(label: String, bgHex: String, textHex: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.parseColor(textHex))
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            background = roundedBg(bgHex, "#FF46568E", 1, 6)
            setPadding(dp(6), dp(4), dp(6), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(4) }
            setOnClickListener { onClick() }
        }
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
            minimumHeight = dp(40)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setOnClickListener { onClick() }
        }
    }

    private fun weightedLp(marginEndDp: Int = 0): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(marginEndDp) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragBehavior(
        dragHandle: View,
        params: WindowManager.LayoutParams,
        isLocked: () -> Boolean,
        onDragStateChange: (Boolean) -> Unit,
        onPositionCommitted: (Int, Int) -> Unit
    ) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        dragHandle.setOnTouchListener { _, event ->
            if (isLocked()) return@setOnTouchListener false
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
                    if (abs(dx) > 6 || abs(dy) > 6) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    runCatching { windowManager.updateViewLayout(dragHandle, params) }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    onDragStateChange(false)
                    if (moved) onPositionCommitted(params.x, params.y)
                    moved
                }
                else -> false
            }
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

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics
    ).toInt()

    private fun overlayType(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    } else {
        @Suppress("DEPRECATION")
        WindowManager.LayoutParams.TYPE_PHONE
    }

    private fun roundedBg(fillHex: String, strokeHex: String, strokeDp: Int = 1, radiusDp: Int = 14): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(fillHex))
            if (strokeDp > 0) setStroke(dp(strokeDp), Color.parseColor(strokeHex))
        }
    }

    private fun removeViewSafely(view: View?) {
        if (view != null) runCatching { windowManager.removeView(view) }
    }

    override fun onDestroy() {
        super.onDestroy()
        engine.setZoneSelectorActive(false)
        engine.setAutoClickSetupActive(false)
        serviceScope.cancel()
        hideZoneSelector()
        hideAutoClickSetup()
        destroyAllWindows()
        engine.setOverlayServiceRunning(false)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.example.ACTION_STOP_OVERLAY"
        const val ACTION_OPEN_ZONE_SELECTOR = "com.example.ACTION_OPEN_ZONE_SELECTOR"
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
