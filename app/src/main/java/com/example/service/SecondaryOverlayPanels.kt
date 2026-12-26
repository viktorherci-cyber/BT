package com.example.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.R
import com.example.data.BaranSessionEngine
import com.example.data.CommandType
import com.example.data.DetectionZoneGeometry
import com.example.data.PanelPlacement
import com.example.data.PunishmentTemplate
import com.example.data.PunishmentType
import com.example.data.SessionUiState
import kotlin.math.abs

/**
 * Manages the three PC-Tools-inspired floating overlay panels:
 * 1) ME panel (self quick commands using editable myPlayerId)
 * 2) АДМИН panel (always available in/out of spec, numeric keypad for ID commands)
 * 3) ДЕЙСТВИЯ panel (Spec Actions with SLAP, SPAWN, АКТИВ.НАКАЗ, ТП К ИГРОКУ, UNJAIL, UNMUTE, НАКАЗАТЬ, /spoff)
 *
 * Strictly zero emojis — vector icons only. Every panel supports independent WxH corner resizing.
 */
class SecondaryOverlayPanels(
    private val context: Context,
    private val windowManager: WindowManager,
    private val engine: BaranSessionEngine,
    private val overlayType: () -> Int,
    private val getScreenSize: () -> Pair<Int, Int>,
    private val onRequestNumericInput: (
        title: String,
        initialValue: String,
        confirmLabel: String,
        onConfirm: (String) -> Unit
    ) -> Unit
) {
    private var meHolder: MeHolder? = null
    private var meParams: WindowManager.LayoutParams? = null
    private var isDraggingMe = false

    private var adminHolder: AdminHolder? = null
    private var adminParams: WindowManager.LayoutParams? = null
    private var isDraggingAdmin = false

    private var specHolder: SpecHolder? = null
    private var specParams: WindowManager.LayoutParams? = null
    private var isDraggingSpec = false

    private var punishMenuExpanded = false
    private var selectedPunishType: PunishmentType = PunishmentType.MUTE
    private var lastRenderedPunishKey: String? = null

    fun setAllVisible(visible: Boolean) {
        if (!visible) {
            meHolder?.root?.visibility = View.GONE
            adminHolder?.root?.visibility = View.GONE
            specHolder?.root?.visibility = View.GONE
        }
    }

    fun syncAll(state: SessionUiState) {
        syncMePanel(state)
        syncAdminPanel(state)
        syncSpecPanel(state)
    }

    fun destroyAll() {
        removeSafely(meHolder?.root); meHolder = null; meParams = null
        removeSafely(adminHolder?.root); adminHolder = null; adminParams = null
        removeSafely(specHolder?.root); specHolder = null; specParams = null
    }

    private fun removeSafely(view: View?) {
        if (view != null) runCatching { windowManager.removeView(view) }
    }

    private fun clampPlacementPx(
        xPx: Int,
        yPx: Int,
        wPx: Int,
        hPx: Int,
        sw: Int,
        sh: Int,
        state: SessionUiState
    ): Pair<Int, Int> {
        return if (state.settings.scanFullScreen) {
            xPx.coerceIn(0, (sw - wPx).coerceAtLeast(0)) to yPx.coerceIn(0, (sh - hPx).coerceAtLeast(0))
        } else {
            val res = DetectionZoneGeometry.clampPixelsOutsideZone(
                xPx, yPx, wPx, hPx, sw, sh, state.settings.detectionZone
            )
            res.first to res.second
        }
    }

    private fun addTwoColRow(parent: LinearLayout, left: View, right: View? = null, bottomMarginDp: Int = 4) {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(bottomMarginDp) }
        }
        row.addView(left, LinearLayout.LayoutParams(0, context.dp(34), 1f).apply {
            if (right != null) marginEnd = context.dp(4)
        })
        if (right != null) {
            row.addView(right, LinearLayout.LayoutParams(0, context.dp(34), 1f))
        }
        parent.addView(row)
    }

    private fun wireDragAndResize(
        root: View,
        header: View,
        scroll: ScrollView,
        resizeGrip: View,
        params: WindowManager.LayoutParams,
        minWidthDp: Int,
        minHeightDp: Int,
        getPlacement: () -> PanelPlacement,
        setDragging: (Boolean) -> Unit,
        commitPlacement: (PanelPlacement) -> Unit
    ) {
        val commitPosition: (Int, Int) -> Unit = { nx, ny ->
            val (curW, curH) = getScreenSize()
            val vw = root.width.takeIf { it > 0 } ?: params.width.takeIf { it > 0 } ?: context.dp(minWidthDp)
            val vh = root.height.takeIf { it > 0 } ?: context.dp(minHeightDp)
            val (cx, cy) = clampPlacementPx(nx, ny, vw, vh, curW, curH, engine.state.value)
            params.x = cx
            params.y = cy
            runCatching { windowManager.updateViewLayout(root, params) }
            commitPlacement(
                getPlacement().copy(
                    x = cx.toFloat() / curW,
                    y = cy.toFloat() / curH,
                    width = (vw.toFloat() / curW).coerceIn(0.14f, 0.90f),
                    height = (vh.toFloat() / curH).coerceIn(0.08f, 0.85f)
                )
            )
        }

        attachOverlayDragBehavior(
            windowManager, root, header, params,
            isLocked = { getPlacement().locked },
            onDragStateChange = setDragging,
            onPositionCommitted = commitPosition
        )
        attachOverlayDragBehavior(
            windowManager, root, root, params,
            isLocked = { getPlacement().locked },
            onDragStateChange = setDragging,
            onPositionCommitted = commitPosition
        )

        attachOverlayResizeBehavior(
            windowManager = windowManager,
            windowRoot = root,
            resizeHandle = resizeGrip,
            params = params,
            minWidthPx = context.dp(minWidthDp),
            maxWidthPx = { (getScreenSize().first * 0.92f).toInt() },
            minHeightPx = context.dp(minHeightDp),
            maxHeightPx = { (getScreenSize().second * 0.86f).toInt() },
            isLocked = { getPlacement().locked },
            onResizeStateChange = setDragging,
            onResizeStart = {
                val slp = scroll.layoutParams as LinearLayout.LayoutParams
                if (slp.height != 0 || slp.weight != 1f) {
                    slp.height = 0
                    slp.weight = 1f
                    scroll.layoutParams = slp
                }
            },
            onSizeCommitted = { wPx, hPx ->
                val (curW, curH) = getScreenSize()
                commitPlacement(
                    getPlacement().copy(
                        widthDp = context.pxToDp(wPx).coerceIn(minWidthDp, 620),
                        heightDp = context.pxToDp(hPx).coerceIn(minHeightDp, 600),
                        width = (wPx.toFloat() / curW).coerceIn(0.14f, 0.90f),
                        height = (hPx.toFloat() / curH).coerceIn(0.08f, 0.85f)
                    )
                )
            }
        )
    }

    // =========================================================================
    // 1. ME PANEL
    // =========================================================================

    private class MeHolder(
        val root: LinearLayout,
        val header: LinearLayout,
        val title: TextView,
        val lockIcon: ImageView,
        val collapseIcon: ImageView,
        val closeIcon: ImageView,
        val idRow: LinearLayout,
        val idStatusText: TextView,
        val idZoneBtn: Button,
        val scroll: ScrollView,
        val footerView: View,
        val resizeGrip: ImageView
    )

    private fun runMeIdCommand(type: CommandType, buildCmd: (Int) -> String) {
        val currentId = engine.state.value.settings.myPlayerId.filter { it.isDigit() }
        if (currentId.isNotEmpty()) {
            val id = currentId.toIntOrNull() ?: return
            engine.sendQuickCommand(buildCmd(id), type, playerId = id)
        } else {
            // No manual keypad in ME — open small ID zone selector so Baran detects own ID automatically!
            engine.setMyIdZoneSelectorActive(true)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createMeHolder(): MeHolder {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = context.roundedBg(OverlayColors.PANEL_BG, OverlayColors.PANEL_BORDER, 2, 12)
            setPadding(context.dp(8), context.dp(6), context.dp(8), context.dp(5))
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, context.dp(3))
        }
        val title = TextView(context).apply {
            text = "ME"
            setTextColor(Color.parseColor(OverlayColors.CYAN_TEXT))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val lockIcon = context.iconChip(R.drawable.ic_ov_unlock, "Закрепить") { engine.toggleMePanelLocked() }
        val collapseIcon = context.iconChip(R.drawable.ic_ov_collapse, "Спрятать ME") { engine.toggleMePanelCollapsed() }
        val closeIcon = context.iconChip(
            R.drawable.ic_ov_close, "Закрыть ME",
            bgHex = OverlayColors.CRIMSON_BG,
            strokeHex = OverlayColors.CRIMSON_STROKE,
            tintHex = OverlayColors.CRIMSON_TEXT
        ) { engine.setMePanelVisible(false) }
        header.addView(title)
        header.addView(lockIcon)
        header.addView(collapseIcon)
        header.addView(closeIcon)
        root.addView(header)

        val idRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = context.roundedBg(OverlayColors.BODY_BG, OverlayColors.CYAN_STROKE, 1, 8)
            setPadding(context.dp(7), context.dp(4), context.dp(5), context.dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = context.dp(2)
                bottomMargin = context.dp(5)
            }
        }
        val idStatusText = TextView(context).apply {
            text = "ID: не найден"
            setTextColor(Color.parseColor(OverlayColors.AMBER_TEXT))
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val idZoneBtn = context.hudButton(
            "ЗОНА ID",
            OverlayColors.EMERALD_BG,
            OverlayColors.EMERALD_STROKE,
            OverlayColors.EMERALD_TEXT,
            textSizeSp = 9.2f,
            heightDp = 28
        ) {
            engine.setMyIdZoneSelectorActive(true)
        }
        idRow.addView(idStatusText)
        idRow.addView(idZoneBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, context.dp(28)))
        root.addView(idRow)

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
        }
        val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        addTwoColRow(
            grid,
            context.hudButton("SLAP") { runMeIdCommand(CommandType.SLAP) { "/slap $it" } },
            context.hudButton("SPAWN") { runMeIdCommand(CommandType.SPAWN) { "/spawn $it" } }
        )
        addTwoColRow(
            grid,
            context.hudButton("HP", OverlayColors.EMERALD_BG, OverlayColors.EMERALD_STROKE, OverlayColors.EMERALD_TEXT) {
                runMeIdCommand(CommandType.HP) { "/hp $it 100" }
            },
            context.hudButton("ARM", OverlayColors.CYAN_BG, OverlayColors.CYAN_STROKE, OverlayColors.CYAN_TEXT) {
                runMeIdCommand(CommandType.ARM) { "/arm $it 100" }
            }
        )
        addTwoColRow(
            grid,
            context.hudButton("GM") { engine.sendQuickCommand("/gm", CommandType.GM) },
            context.hudButton("DL") { engine.sendQuickCommand("/dl", CommandType.DL) }
        )
        addTwoColRow(
            grid,
            context.hudButton("TEMPFRAC") { engine.sendQuickCommand("/tempfrac", CommandType.TEMPFRAC) },
            context.hudButton("FINFO") { engine.sendQuickCommand("/finfo", CommandType.FINFO) }
        )
        addTwoColRow(
            grid,
            context.hudButton("ADMINS") { engine.sendQuickCommand("/admins", CommandType.ADMINS) },
            context.hudButton("LEADERS") { engine.sendQuickCommand("/leaders", CommandType.LEADERS) },
            bottomMarginDp = 1
        )
        scroll.addView(grid)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val resizeGrip = context.addFooterResizeRow(root, "Авто-ID из зоны")
        val footerView = root.getChildAt(root.childCount - 1)
        return MeHolder(root, header, title, lockIcon, collapseIcon, closeIcon, idRow, idStatusText, idZoneBtn, scroll, footerView, resizeGrip)
    }

    private fun syncMePanel(state: SessionUiState) {
        if (isDraggingMe) return
        if (!state.settings.mePanelVisible) {
            meHolder?.root?.visibility = View.GONE
            return
        }
        val pl = state.settings.mePanelPlacement
        val collapsed = pl.collapsed
        val (sw, sh) = getScreenSize()
        val widthPx = if (collapsed) {
            WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            context.dp((pl.widthDp.takeIf { it > 0 } ?: 232).coerceIn(170, 560))
                .coerceAtMost((sw * 0.92f).toInt())
        }
        val heightPx = if (collapsed || pl.heightDp <= 0) {
            WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            context.dp(pl.heightDp.coerceIn(145, 560)).coerceAtMost((sh * 0.86f).toInt())
        }

        val holder = meHolder ?: createMeHolder().also { created ->
            val params = WindowManager.LayoutParams(
                widthPx, heightPx, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
            meHolder = created
            meParams = params
            wireDragAndResize(
                created.root, created.header, created.scroll, created.resizeGrip, params,
                minWidthDp = 170, minHeightDp = 145,
                getPlacement = { engine.state.value.settings.mePanelPlacement },
                setDragging = { isDraggingMe = it },
                commitPlacement = { engine.updateMePanelPlacement(it) }
            )
            runCatching { windowManager.addView(created.root, params) }
        }

        holder.root.visibility = View.VISIBLE
        holder.root.background = context.roundedBg(
            OverlayColors.PANEL_BG,
            if (pl.locked) OverlayColors.PANEL_BORDER_LOCKED else OverlayColors.PANEL_BORDER,
            2, 12
        )
        val myId = state.settings.myPlayerId
        holder.title.text = if (collapsed && myId.isNotEmpty()) "ME ($myId)" else "ME"
        holder.lockIcon.setImageResource(if (pl.locked) R.drawable.ic_ov_lock else R.drawable.ic_ov_unlock)
        holder.lockIcon.setColorFilter(Color.parseColor(if (pl.locked) OverlayColors.AMBER_TEXT else OverlayColors.TILE_TEXT))
        holder.lockIcon.visibility = if (collapsed) View.GONE else View.VISIBLE
        holder.closeIcon.visibility = if (collapsed) View.GONE else View.VISIBLE
        holder.collapseIcon.setImageResource(if (collapsed) R.drawable.ic_ov_expand else R.drawable.ic_ov_collapse)
        holder.idRow.visibility = if (collapsed) View.GONE else View.VISIBLE
        holder.scroll.visibility = if (collapsed) View.GONE else View.VISIBLE
        holder.footerView.visibility = if (collapsed) View.GONE else View.VISIBLE

        holder.idStatusText.text = if (myId.isNotEmpty()) "ID: $myId" else "ID: не найден"
        holder.idStatusText.setTextColor(
            Color.parseColor(if (myId.isNotEmpty()) OverlayColors.EMERALD_TEXT else OverlayColors.AMBER_TEXT)
        )

        val params = meParams ?: return
        val estW = if (collapsed) context.dp(88) else widthPx
        val estH = if (collapsed) context.dp(40) else if (heightPx > 0) heightPx else context.dp(278)
        val (cx, cy) = clampPlacementPx((pl.x * sw).toInt(), (pl.y * sh).toInt(), estW, estH, sw, sh, state)
        if (params.width != widthPx || params.height != heightPx || abs(params.x - cx) > 1 || abs(params.y - cy) > 1) {
            params.width = widthPx
            params.height = heightPx
            params.x = cx
            params.y = cy
            val slp = holder.scroll.layoutParams as LinearLayout.LayoutParams
            if (heightPx == WindowManager.LayoutParams.WRAP_CONTENT) {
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

    // =========================================================================
    // 2. АДМИН PANEL (always available in spec & outside spec)
    // =========================================================================

    private class AdminHolder(
        val root: LinearLayout,
        val header: LinearLayout,
        val lockIcon: ImageView,
        val collapseIcon: ImageView,
        val closeIcon: ImageView,
        val scroll: ScrollView,
        val footerView: View,
        val resizeGrip: ImageView
    )

    private fun promptIdAndSend(
        title: String,
        type: CommandType,
        openSpec: Boolean = false,
        buildCmd: (Int) -> String
    ) {
        onRequestNumericInput(title, "", "ОТПРАВИТЬ") { entered ->
            val id = entered.toIntOrNull() ?: return@onRequestNumericInput
            engine.sendQuickCommand(
                command = buildCmd(id),
                type = type,
                playerId = id,
                openSpecPlayerId = if (openSpec) id else null
            )
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createAdminHolder(): AdminHolder {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = context.roundedBg(OverlayColors.PANEL_BG, OverlayColors.PANEL_BORDER, 2, 12)
            setPadding(context.dp(8), context.dp(6), context.dp(8), context.dp(5))
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, context.dp(3))
        }
        header.addView(TextView(context).apply {
            text = "АДМИН"
            setTextColor(Color.parseColor(OverlayColors.AMBER_TEXT))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val lockIcon = context.iconChip(R.drawable.ic_ov_unlock, "Закрепить") { engine.toggleAdminPanelLocked() }
        val collapseIcon = context.iconChip(R.drawable.ic_ov_collapse, "Спрятать АДМИН") { engine.toggleAdminPanelCollapsed() }
        val closeIcon = context.iconChip(
            R.drawable.ic_ov_close, "Закрыть АДМИН",
            bgHex = OverlayColors.CRIMSON_BG,
            strokeHex = OverlayColors.CRIMSON_STROKE,
            tintHex = OverlayColors.CRIMSON_TEXT
        ) { engine.setAdminPanelVisible(false) }
        header.addView(lockIcon)
        header.addView(collapseIcon)
        header.addView(closeIcon)
        root.addView(header)

        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        addTwoColRow(
            grid,
            context.hudButton("SPEC", OverlayColors.EMERALD_BG, OverlayColors.EMERALD_STROKE, OverlayColors.EMERALD_TEXT) {
                promptIdAndSend("ID для /sp (слежка)", CommandType.SP, openSpec = true) { "/sp $it" }
            },
            context.hudButton("ГОСКА", OverlayColors.AMBER_BG, OverlayColors.AMBER_STROKE, OverlayColors.AMBER_TEXT) {
                engine.sendQuickCommand("/acceptgnews", CommandType.GNEWS)
            }
        )
        addTwoColRow(
            grid,
            context.hudButton("SPAWN") { promptIdAndSend("ID для /spawn", CommandType.SPAWN) { "/spawn $it" } },
            context.hudButton("SLAP") { promptIdAndSend("ID для /slap", CommandType.SLAP) { "/slap $it" } }
        )
        addTwoColRow(
            grid,
            context.hudButton("GETINFO", OverlayColors.CYAN_BG, OverlayColors.CYAN_STROKE, OverlayColors.CYAN_TEXT) {
                promptIdAndSend("ID для /getinfo", CommandType.GETINFO) { "/getinfo $it" }
            },
            context.hudButton("ТП К СЕБЕ") { promptIdAndSend("ID для /gethere", CommandType.GETHERE) { "/gethere $it" } }
        )
        addTwoColRow(
            grid,
            context.hudButton("ТП К ИГРОКУ") { promptIdAndSend("ID для /goto", CommandType.GOTO) { "/goto $it" } },
            context.hudButton("ТП ТС") { promptIdAndSend("ID для /getcar", CommandType.GETCAR) { "/getcar $it" } }
        )
        addTwoColRow(
            grid,
            context.hudButton("ТП К ТС") { promptIdAndSend("ID для /gotocar", CommandType.GOTOCAR) { "/gotocar $it" } },
            null,
            bottomMarginDp = 1
        )
        scroll.addView(grid)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val resizeGrip = context.addFooterResizeRow(root, "Цифровой ввод ID")
        val footerView = root.getChildAt(root.childCount - 1)
        return AdminHolder(root, header, lockIcon, collapseIcon, closeIcon, scroll, footerView, resizeGrip)
    }

    private fun syncAdminPanel(state: SessionUiState) {
        if (isDraggingAdmin) return
        if (!state.settings.adminPanelVisible) {
            adminHolder?.root?.visibility = View.GONE
            return
        }
        val pl = state.settings.adminPanelPlacement
        val collapsed = pl.collapsed
        val (sw, sh) = getScreenSize()
        val widthPx = if (collapsed) {
            WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            context.dp((pl.widthDp.takeIf { it > 0 } ?: 248).coerceIn(180, 560))
                .coerceAtMost((sw * 0.92f).toInt())
        }
        val heightPx = if (collapsed || pl.heightDp <= 0) {
            WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            context.dp(pl.heightDp.coerceIn(145, 560)).coerceAtMost((sh * 0.86f).toInt())
        }

        val holder = adminHolder ?: createAdminHolder().also { created ->
            val params = WindowManager.LayoutParams(
                widthPx, heightPx, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
            adminHolder = created
            adminParams = params
            wireDragAndResize(
                created.root, created.header, created.scroll, created.resizeGrip, params,
                minWidthDp = 180, minHeightDp = 145,
                getPlacement = { engine.state.value.settings.adminPanelPlacement },
                setDragging = { isDraggingAdmin = it },
                commitPlacement = { engine.updateAdminPanelPlacement(it) }
            )
            runCatching { windowManager.addView(created.root, params) }
        }

        holder.root.visibility = View.VISIBLE
        holder.root.background = context.roundedBg(
            OverlayColors.PANEL_BG,
            if (pl.locked) OverlayColors.PANEL_BORDER_LOCKED else OverlayColors.PANEL_BORDER,
            2, 12
        )
        holder.lockIcon.setImageResource(if (pl.locked) R.drawable.ic_ov_lock else R.drawable.ic_ov_unlock)
        holder.lockIcon.setColorFilter(Color.parseColor(if (pl.locked) OverlayColors.AMBER_TEXT else OverlayColors.TILE_TEXT))
        holder.lockIcon.visibility = if (collapsed) View.GONE else View.VISIBLE
        holder.closeIcon.visibility = if (collapsed) View.GONE else View.VISIBLE
        holder.collapseIcon.setImageResource(if (collapsed) R.drawable.ic_ov_expand else R.drawable.ic_ov_collapse)
        holder.scroll.visibility = if (collapsed) View.GONE else View.VISIBLE
        holder.footerView.visibility = if (collapsed) View.GONE else View.VISIBLE

        val params = adminParams ?: return
        val estW = if (collapsed) context.dp(106) else widthPx
        val estH = if (collapsed) context.dp(40) else if (heightPx > 0) heightPx else context.dp(246)
        val (cx, cy) = clampPlacementPx((pl.x * sw).toInt(), (pl.y * sh).toInt(), estW, estH, sw, sh, state)
        if (params.width != widthPx || params.height != heightPx || abs(params.x - cx) > 1 || abs(params.y - cy) > 1) {
            params.width = widthPx
            params.height = heightPx
            params.x = cx
            params.y = cy
            val slp = holder.scroll.layoutParams as LinearLayout.LayoutParams
            if (heightPx == WindowManager.LayoutParams.WRAP_CONTENT) {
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

    // =========================================================================
    // 3. SPEC ACTIONS PANEL (PC Tools Style — shown while spectating target ID)
    // =========================================================================

    private class SpecHolder(
        val root: LinearLayout,
        val header: LinearLayout,
        val title: TextView,
        val lockIcon: ImageView,
        val collapseIcon: ImageView,
        val targetText: TextView,
        val chatBannerRow: LinearLayout,
        val chatBannerText: TextView,
        val chatBannerBtn: TextView,
        val scroll: ScrollView,
        val punishBtn: Button,
        val punishContainer: LinearLayout,
        val punishTabRow: LinearLayout,
        val punishList: LinearLayout,
        val footerView: View,
        val resizeGrip: ImageView
    )

    @SuppressLint("ClickableViewAccessibility")
    private fun createSpecHolder(): SpecHolder {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = context.roundedBg(OverlayColors.PANEL_BG, OverlayColors.PANEL_BORDER_ACTIVE, 2, 12)
            setPadding(context.dp(8), context.dp(6), context.dp(8), context.dp(5))
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, context.dp(3))
        }
        val title = TextView(context).apply {
            text = "ДЕЙСТВИЯ"
            setTextColor(Color.parseColor(OverlayColors.CYAN_TEXT))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val lockIcon = context.iconChip(R.drawable.ic_ov_unlock, "Закрепить") { engine.togglePanel2Locked() }
        val collapseIcon = context.iconChip(R.drawable.ic_ov_collapse, "Спрятать ДЕЙСТВИЯ") { engine.togglePanel2Collapsed() }
        header.addView(title)
        header.addView(lockIcon)
        header.addView(collapseIcon)
        root.addView(header)

        val targetText = TextView(context).apply {
            setTextColor(Color.parseColor(OverlayColors.TILE_TEXT))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, context.dp(4))
        }
        root.addView(targetText)

        val chatBannerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = context.roundedBg(OverlayColors.AMBER_BG, OverlayColors.AMBER_STROKE, 1, 7)
            setPadding(context.dp(6), context.dp(4), context.dp(5), context.dp(4))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(4) }
        }
        val chatBannerText = TextView(context).apply {
            text = "Открой чат"
            setTextColor(Color.parseColor(OverlayColors.AMBER_TEXT))
            textSize = 9.5f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val chatBannerBtn = TextView(context).apply {
            text = "ОТКРЫТЬ"
            setTextColor(Color.parseColor(OverlayColors.ON_EMERALD))
            textSize = 8.5f
            typeface = Typeface.DEFAULT_BOLD
            background = context.roundedBg(OverlayColors.EMERALD_SOLID, OverlayColors.EMERALD_STROKE, 0, 5)
            setPadding(context.dp(6), context.dp(3), context.dp(6), context.dp(3))
            setOnClickListener { engine.requestManualAutoClickChat() }
        }
        chatBannerRow.addView(chatBannerText)
        chatBannerRow.addView(chatBannerBtn)
        root.addView(chatBannerRow)

        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        addTwoColRow(
            body,
            context.hudButton("SLAP") { engine.triggerSlap() },
            context.hudButton("SPAWN") { engine.triggerSpawn() }
        )
        addTwoColRow(
            body,
            context.hudButton("АКТИВ.НАКАЗ", OverlayColors.CYAN_BG, OverlayColors.CYAN_STROKE, OverlayColors.CYAN_TEXT, textSizeSp = 9.2f) {
                engine.triggerActivePunishments()
            },
            context.hudButton("ТП К ИГРОКУ", OverlayColors.PURPLE_BG, OverlayColors.PURPLE_STROKE, OverlayColors.PURPLE_TEXT, textSizeSp = 9.2f) {
                engine.triggerGotoTarget()
            }
        )
        addTwoColRow(
            body,
            context.hudButton("UNJAIL", OverlayColors.EMERALD_BG, OverlayColors.EMERALD_STROKE, OverlayColors.EMERALD_TEXT) {
                engine.triggerUnjail()
            },
            context.hudButton("UNMUTE", OverlayColors.EMERALD_BG, OverlayColors.EMERALD_STROKE, OverlayColors.EMERALD_TEXT) {
                engine.triggerUnmute()
            }
        )

        val punishContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = context.roundedBg(OverlayColors.BODY_BG, OverlayColors.CRIMSON_STROKE, 1, 8)
            setPadding(context.dp(5), context.dp(5), context.dp(5), context.dp(5))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(4) }
        }
        val punishTabRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(4) }
        }
        val punishList = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        punishContainer.addView(punishTabRow)
        punishContainer.addView(punishList)

        val punishBtn = context.hudButton(
            "НАКАЗАТЬ",
            OverlayColors.CRIMSON_BG,
            OverlayColors.CRIMSON_STROKE,
            OverlayColors.CRIMSON_TEXT,
            textSizeSp = 10.5f,
            heightDp = 34
        ) {
            punishMenuExpanded = !punishMenuExpanded
            lastRenderedPunishKey = null
            syncSpecPanel(engine.state.value)
        }
        body.addView(punishBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, context.dp(34)).apply {
            bottomMargin = context.dp(4)
        })
        body.addView(punishContainer)

        val spoffBtn = context.hudButton(
            "/spoff (выйти из спека)",
            OverlayColors.AMBER_BG,
            OverlayColors.AMBER_STROKE,
            OverlayColors.AMBER_TEXT,
            textSizeSp = 10f,
            heightDp = 34
        ) {
            punishMenuExpanded = false
            engine.triggerSpoff()
        }
        body.addView(spoffBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, context.dp(34)))

        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val resizeGrip = context.addFooterResizeRow(root, "Слежка за игроком")
        val footerView = root.getChildAt(root.childCount - 1)
        return SpecHolder(root, header, title, lockIcon, collapseIcon, targetText, chatBannerRow, chatBannerText, chatBannerBtn, scroll, punishBtn, punishContainer, punishTabRow, punishList, footerView, resizeGrip)
    }

    private fun renderPunishMenuIfNeeded(holder: SpecHolder, templates: List<PunishmentTemplate>, targetId: Int) {
        holder.punishContainer.visibility = if (punishMenuExpanded) View.VISIBLE else View.GONE
        holder.punishBtn.text = if (punishMenuExpanded) "СКРЫТЬ НАКАЗАНИЯ" else "НАКАЗАТЬ"
        if (!punishMenuExpanded) return

        val filtered = templates.filter { it.type == selectedPunishType }
        val key = "${selectedPunishType.name}|$targetId|" + filtered.joinToString(";") { "${it.id}:${it.duration}:${it.reason}" }
        if (key == lastRenderedPunishKey) return
        lastRenderedPunishKey = key

        holder.punishTabRow.removeAllViews()
        PunishmentType.entries.forEachIndexed { idx, type ->
            val selected = type == selectedPunishType
            val bg = if (selected) OverlayColors.CRIMSON_STROKE else OverlayColors.TILE_BG
            val fg = if (selected) "#FF141926" else OverlayColors.TILE_TEXT
            val tab = context.hudButton(type.label, bg, OverlayColors.CRIMSON_STROKE, fg, textSizeSp = 9f, heightDp = 28) {
                selectedPunishType = type
                lastRenderedPunishKey = null
                syncSpecPanel(engine.state.value)
            }
            holder.punishTabRow.addView(
                tab,
                LinearLayout.LayoutParams(0, context.dp(28), 1f).apply {
                    if (idx < PunishmentType.entries.lastIndex) marginEnd = context.dp(3)
                }
            )
        }

        holder.punishList.removeAllViews()
        if (filtered.isEmpty()) {
            holder.punishList.addView(TextView(context).apply {
                text = "Нет шаблонов ${selectedPunishType.label}. Добавьте в Настройках."
                setTextColor(Color.parseColor(OverlayColors.MUTED_TEXT))
                textSize = 9.5f
                setPadding(context.dp(4), context.dp(6), context.dp(4), context.dp(4))
            })
        } else {
            filtered.forEach { tpl ->
                val btn = context.hudButton(
                    tpl.displayLabel(),
                    OverlayColors.TILE_BG,
                    OverlayColors.TILE_BORDER,
                    OverlayColors.TILE_TEXT,
                    textSizeSp = 9.5f,
                    heightDp = 32
                ) {
                    engine.triggerPunishment(tpl)
                }
                holder.punishList.addView(
                    btn,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, context.dp(32)).apply {
                        bottomMargin = context.dp(3)
                    }
                )
            }
        }
    }

    private fun syncSpecPanel(state: SessionUiState) {
        if (isDraggingSpec) return
        val targetId = state.activeSpecPlayerId
        if (targetId == null) {
            punishMenuExpanded = false
            lastRenderedPunishKey = null
            specHolder?.root?.visibility = View.GONE
            return
        }

        val pl = state.settings.panel2Placement
        val collapsed = pl.collapsed
        val (sw, sh) = getScreenSize()
        val widthPx = if (collapsed) {
            WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            context.dp((pl.widthDp.takeIf { it > 0 } ?: 236).coerceIn(190, 560))
                .coerceAtMost((sw * 0.92f).toInt())
        }
        val heightPx = if (collapsed || pl.heightDp <= 0) {
            WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            context.dp(pl.heightDp.coerceIn(160, 560)).coerceAtMost((sh * 0.86f).toInt())
        }

        val holder = specHolder ?: createSpecHolder().also { created ->
            val params = WindowManager.LayoutParams(
                widthPx, heightPx, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
            specHolder = created
            specParams = params
            wireDragAndResize(
                created.root, created.header, created.scroll, created.resizeGrip, params,
                minWidthDp = 190, minHeightDp = 160,
                getPlacement = { engine.state.value.settings.panel2Placement },
                setDragging = { isDraggingSpec = it },
                commitPlacement = { engine.updatePanel2Placement(it) }
            )
            runCatching { windowManager.addView(created.root, params) }
        }

        holder.root.visibility = View.VISIBLE
        holder.root.background = context.roundedBg(
            OverlayColors.PANEL_BG,
            if (pl.locked) OverlayColors.PANEL_BORDER_LOCKED else OverlayColors.PANEL_BORDER_ACTIVE,
            2, 12
        )
        holder.title.text = if (collapsed) "СПЕК ($targetId)" else "ДЕЙСТВИЯ"
        holder.lockIcon.setImageResource(if (pl.locked) R.drawable.ic_ov_lock else R.drawable.ic_ov_unlock)
        holder.lockIcon.setColorFilter(Color.parseColor(if (pl.locked) OverlayColors.AMBER_TEXT else OverlayColors.TILE_TEXT))
        holder.lockIcon.visibility = if (collapsed) View.GONE else View.VISIBLE
        holder.collapseIcon.setImageResource(if (collapsed) R.drawable.ic_ov_expand else R.drawable.ic_ov_collapse)
        holder.targetText.visibility = if (collapsed) View.GONE else View.VISIBLE
        holder.scroll.visibility = if (collapsed) View.GONE else View.VISIBLE
        holder.footerView.visibility = if (collapsed) View.GONE else View.VISIBLE

        val nick = state.activeSpecNick ?: "Игрок"
        holder.targetText.text = "$nick  •  ID: $targetId"

        val waitingChat = !collapsed && state.pendingCommand != null && !state.chatInputActive
        holder.chatBannerRow.visibility = if (waitingChat) View.VISIBLE else View.GONE
        if (waitingChat) {
            holder.chatBannerText.text = state.chatPromptMessage ?: "Открой чат: ${state.pendingCommand}"
            holder.chatBannerBtn.visibility = if (state.settings.autoClickEnabled) View.VISIBLE else View.GONE
        }

        if (!collapsed) {
            renderPunishMenuIfNeeded(holder, state.settings.punishmentTemplates, targetId)
        }

        val params = specParams ?: return
        val estW = if (collapsed) context.dp(110) else widthPx
        val estH = if (collapsed) context.dp(40) else if (heightPx > 0) heightPx else context.dp(265)
        val (cx, cy) = clampPlacementPx((pl.x * sw).toInt(), (pl.y * sh).toInt(), estW, estH, sw, sh, state)
        if (params.width != widthPx || params.height != heightPx || abs(params.x - cx) > 1 || abs(params.y - cy) > 1) {
            params.width = widthPx
            params.height = heightPx
            params.x = cx
            params.y = cy
            val slp = holder.scroll.layoutParams as LinearLayout.LayoutParams
            if (heightPx == WindowManager.LayoutParams.WRAP_CONTENT) {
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
}
