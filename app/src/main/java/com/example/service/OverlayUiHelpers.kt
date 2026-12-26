package com.example.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.R
import kotlin.math.abs

/**
 * Shared styling, icon, drag, independent WxH corner-resize helpers,
 * and a sleek translucent numeric ID keypad overlay for FLAG_NOT_FOCUSABLE HUD panels.
 * Strictly vector icons only — zero emojis.
 */
object OverlayColors {
    const val PANEL_BG = "#E8141926"
    const val PANEL_BORDER = "#FF3B4768"
    const val PANEL_BORDER_LOCKED = "#FFF59E0B"
    const val PANEL_BORDER_ACTIVE = "#FF22D3EE"
    const val PANEL_BORDER_REPORT = "#FF8B5CF6"

    const val TILE_BG = "#FF262D42"
    const val TILE_BORDER = "#FF404B6B"
    const val TILE_TEXT = "#FFF1F5FF"

    const val EMERALD_BG = "#FF12382F"
    const val EMERALD_STROKE = "#FF14E0A3"
    const val EMERALD_TEXT = "#FF5EEAD4"
    const val EMERALD_SOLID = "#FF14E0A3"
    const val ON_EMERALD = "#FF05201A"

    const val CYAN_BG = "#FF102A3A"
    const val CYAN_STROKE = "#FF22D3EE"
    const val CYAN_TEXT = "#FF67E8F9"

    const val AMBER_BG = "#FF2E1E0B"
    const val AMBER_STROKE = "#FFF59E0B"
    const val AMBER_TEXT = "#FFFCD34D"

    const val CRIMSON_BG = "#FF381622"
    const val CRIMSON_STROKE = "#FFF43F5E"
    const val CRIMSON_TEXT = "#FFFDA4AF"

    const val PURPLE_BG = "#FF251A42"
    const val PURPLE_STROKE = "#FFA78BFA"
    const val PURPLE_TEXT = "#FFC4B5FD"

    const val MUTED_TEXT = "#FF94A3B8"
    const val BODY_BG = "#FF0D1220"
}

fun Context.dp(value: Int): Int = TypedValue.applyDimension(
    TypedValue.COMPLEX_UNIT_DIP,
    value.toFloat(),
    resources.displayMetrics
).toInt()

fun Context.pxToDp(px: Int): Int {
    val density = resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
    return (px / density).toInt()
}

fun Context.roundedBg(
    fillHex: String,
    strokeHex: String,
    strokeDp: Int = 1,
    radiusDp: Int = 10
): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.RECTANGLE
    cornerRadius = dp(radiusDp).toFloat()
    setColor(Color.parseColor(fillHex))
    if (strokeDp > 0) setStroke(dp(strokeDp), Color.parseColor(strokeHex))
}

fun Context.iconChip(
    iconRes: Int,
    contentDesc: String,
    bgHex: String = OverlayColors.TILE_BG,
    strokeHex: String = OverlayColors.TILE_BORDER,
    tintHex: String = OverlayColors.TILE_TEXT,
    sizeDp: Int = 28,
    onClick: () -> Unit
): ImageView = ImageView(this).apply {
    setImageResource(iconRes)
    setColorFilter(Color.parseColor(tintHex))
    contentDescription = contentDesc
    scaleType = ImageView.ScaleType.CENTER_INSIDE
    val pad = dp(5)
    setPadding(pad, pad, pad, pad)
    background = roundedBg(bgHex, strokeHex, 1, 7)
    layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)).apply {
        marginStart = dp(4)
    }
    setOnClickListener { onClick() }
}

fun Context.textPillChip(
    label: String,
    bgHex: String = OverlayColors.TILE_BG,
    strokeHex: String = OverlayColors.TILE_BORDER,
    textHex: String = OverlayColors.TILE_TEXT,
    onClick: () -> Unit
): TextView = TextView(this).apply {
    text = label
    setTextColor(Color.parseColor(textHex))
    textSize = 9.5f
    typeface = Typeface.DEFAULT_BOLD
    gravity = Gravity.CENTER
    background = roundedBg(bgHex, strokeHex, 1, 7)
    setPadding(dp(7), dp(4), dp(7), dp(4))
    minimumHeight = dp(28)
    layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.WRAP_CONTENT,
        dp(28)
    ).apply { marginStart = dp(4) }
    setOnClickListener { onClick() }
}

fun Context.hudButton(
    label: String,
    bgHex: String = OverlayColors.TILE_BG,
    strokeHex: String = OverlayColors.TILE_BORDER,
    textHex: String = OverlayColors.TILE_TEXT,
    textSizeSp: Float = 10.5f,
    heightDp: Int = 34,
    onClick: () -> Unit
): Button = Button(this).apply {
    text = label
    isAllCaps = false
    textSize = textSizeSp
    typeface = Typeface.DEFAULT_BOLD
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
    setTextColor(Color.parseColor(textHex))
    background = roundedBg(bgHex, strokeHex, 1, 8)
    minHeight = dp(heightDp)
    minimumHeight = dp(heightDp)
    minWidth = 0
    minimumWidth = 0
    stateListAnimator = null
    setPadding(dp(6), dp(2), dp(6), dp(2))
    setOnClickListener { onClick() }
}

fun Context.resizeGripIcon(): ImageView = ImageView(this).apply {
    setImageResource(R.drawable.ic_ov_resize)
    setColorFilter(Color.parseColor(OverlayColors.MUTED_TEXT))
    contentDescription = "Изменить размер"
    scaleType = ImageView.ScaleType.CENTER_INSIDE
    val pad = dp(4)
    setPadding(pad, pad, pad, pad)
    background = roundedBg("#441E293B", OverlayColors.TILE_BORDER, 1, 6)
}

fun Context.addFooterResizeRow(root: LinearLayout, hintText: String = ""): ImageView {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(3), 0, 0)
    }
    val hint = TextView(this).apply {
        text = hintText
        setTextColor(Color.parseColor("#8894A3B8"))
        textSize = 8.5f
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    }
    val grip = resizeGripIcon()
    row.addView(hint)
    row.addView(grip, LinearLayout.LayoutParams(dp(24), dp(24)))
    root.addView(row)
    return grip
}

@SuppressLint("ClickableViewAccessibility")
fun attachOverlayDragBehavior(
    windowManager: WindowManager,
    windowRoot: View,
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
                runCatching { windowManager.updateViewLayout(windowRoot, params) }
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

@SuppressLint("ClickableViewAccessibility")
fun attachOverlayResizeBehavior(
    windowManager: WindowManager,
    windowRoot: View,
    resizeHandle: View,
    params: WindowManager.LayoutParams,
    minWidthPx: Int,
    maxWidthPx: () -> Int,
    minHeightPx: Int,
    maxHeightPx: () -> Int,
    isLocked: () -> Boolean,
    onResizeStateChange: (Boolean) -> Unit,
    onResizeStart: () -> Unit = {},
    onSizeCommitted: (newWidthPx: Int, newHeightPx: Int) -> Unit
) {
    var startW = 0
    var startH = 0
    var startTouchX = 0f
    var startTouchY = 0f

    resizeHandle.setOnTouchListener { _, event ->
        if (isLocked()) return@setOnTouchListener false
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                startW = windowRoot.width.takeIf { it > 0 } ?: params.width.takeIf { it > 0 } ?: minWidthPx
                startH = windowRoot.height.takeIf { it > 0 } ?: params.height.takeIf { it > 0 } ?: minHeightPx
                startTouchX = event.rawX
                startTouchY = event.rawY
                onResizeStart()
                onResizeStateChange(true)
                true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - startTouchX).toInt()
                val dy = (event.rawY - startTouchY).toInt()
                val nw = (startW + dx).coerceIn(minWidthPx, maxWidthPx())
                val nh = (startH + dy).coerceIn(minHeightPx, maxHeightPx())
                params.width = nw
                params.height = nh
                runCatching { windowManager.updateViewLayout(windowRoot, params) }
                true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                onResizeStateChange(false)
                val finalW = params.width.takeIf { it > 0 } ?: windowRoot.width.coerceAtLeast(minWidthPx)
                val finalH = params.height.takeIf { it > 0 } ?: windowRoot.height.coerceAtLeast(minHeightPx)
                onSizeCommitted(finalW, finalH)
                true
            }
            else -> false
        }
    }
}

/**
 * Built-in translucent dark-slate numeric keypad overlay for instant ID entry
 * without fighting Grand Mobile focus or BaranInputMethodService.
 */
class NumericIdKeypadOverlayView(
    context: Context,
    title: String,
    initialValue: String,
    confirmLabel: String = "ОТПРАВИТЬ",
    onConfirm: (String) -> Unit,
    onCancel: () -> Unit
) : FrameLayout(context) {

    private val buffer = StringBuilder(initialValue.filter { it.isDigit() }.take(5))
    private val displayText: TextView
    private val confirmBtn: Button

    init {
        setBackgroundColor(Color.parseColor("#66070B14"))
        setOnClickListener { onCancel() }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = context.roundedBg("#F2141926", OverlayColors.CYAN_STROKE, 2, 16)
            setPadding(context.dp(14), context.dp(12), context.dp(14), context.dp(12))
            isClickable = true
            isFocusable = true
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleView = TextView(context).apply {
            text = title
            setTextColor(Color.parseColor(OverlayColors.CYAN_TEXT))
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = context.iconChip(
            iconRes = R.drawable.ic_ov_close,
            contentDesc = "Закрыть",
            bgHex = OverlayColors.TILE_BG,
            strokeHex = OverlayColors.TILE_BORDER,
            tintHex = OverlayColors.TILE_TEXT,
            sizeDp = 30
        ) { onCancel() }
        header.addView(titleView)
        header.addView(closeBtn)
        card.addView(header)

        displayText = TextView(context).apply {
            textSize = 22f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(OverlayColors.TILE_TEXT))
            background = context.roundedBg(OverlayColors.BODY_BG, OverlayColors.PANEL_BORDER, 1, 10)
            setPadding(context.dp(10), context.dp(8), context.dp(10), context.dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = context.dp(8)
                bottomMargin = context.dp(8)
            }
        }
        card.addView(displayText)

        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("C", "0", "⌫")
        )
        rows.forEach { rowKeys ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = context.dp(5) }
            }
            rowKeys.forEachIndexed { idx, key ->
                val bg = if (key == "C" || key == "⌫") "#FF1F273B" else OverlayColors.TILE_BG
                val fg = when (key) {
                    "C" -> OverlayColors.CRIMSON_TEXT
                    "⌫" -> OverlayColors.AMBER_TEXT
                    else -> OverlayColors.TILE_TEXT
                }
                val btn = context.hudButton(key, bg, OverlayColors.TILE_BORDER, fg, textSizeSp = 15f, heightDp = 42) {
                    when (key) {
                        "C" -> buffer.clear()
                        "⌫" -> if (buffer.isNotEmpty()) buffer.deleteCharAt(buffer.lastIndex)
                        else -> if (buffer.length < 5) buffer.append(key)
                    }
                    refreshDisplay()
                }
                row.addView(
                    btn,
                    LinearLayout.LayoutParams(0, context.dp(42), 1f).apply {
                        if (idx < 2) marginEnd = context.dp(5)
                    }
                )
            }
            card.addView(row)
        }

        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, context.dp(3), 0, 0)
        }
        val cancelBtn = context.hudButton(
            "ОТМЕНА",
            OverlayColors.CRIMSON_BG,
            OverlayColors.CRIMSON_STROKE,
            OverlayColors.CRIMSON_TEXT,
            textSizeSp = 11f,
            heightDp = 40
        ) { onCancel() }

        confirmBtn = context.hudButton(
            confirmLabel,
            OverlayColors.EMERALD_SOLID,
            OverlayColors.EMERALD_STROKE,
            OverlayColors.ON_EMERALD,
            textSizeSp = 11f,
            heightDp = 40
        ) {
            val value = buffer.toString()
            if (value.isNotEmpty()) onConfirm(value)
        }
        actionRow.addView(cancelBtn, LinearLayout.LayoutParams(0, context.dp(40), 1f).apply { marginEnd = context.dp(6) })
        actionRow.addView(confirmBtn, LinearLayout.LayoutParams(0, context.dp(40), 1.3f))
        card.addView(actionRow)

        addView(
            card,
            LayoutParams(context.dp(258), LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER
            }
        )
        refreshDisplay()
    }

    private fun refreshDisplay() {
        val text = buffer.toString()
        displayText.text = text.ifEmpty { "—" }
        displayText.setTextColor(
            Color.parseColor(if (text.isEmpty()) OverlayColors.MUTED_TEXT else OverlayColors.TILE_TEXT)
        )
        confirmBtn.isEnabled = text.isNotEmpty()
        confirmBtn.alpha = if (text.isNotEmpty()) 1f else 0.45f
    }
}
