package com.example.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.example.data.NormalizedPoint
import com.example.data.NormalizedRect
import kotlin.math.hypot

/**
 * Interactive full-screen overlay placed directly over Grand Mobile to configure the 2-button
 * fast chat auto-clicker:
 * - Button 1 ("1 ЧАТ"): opens the chat (defaults inside the detection zone).
 * - Button 2 ("2 ПОЛЕ"): taps the input field so the transparent keyboard opens.
 */
@SuppressLint("ViewConstructor")
class AutoClickSetupOverlayView(
    context: Context,
    private val detectionZone: NormalizedRect,
    initialChatPoint: NormalizedPoint,
    initialInputPoint: NormalizedPoint,
    private val onSave: (NormalizedPoint, NormalizedPoint) -> Unit,
    private val onTest: (NormalizedPoint, NormalizedPoint) -> Unit,
    private val onCancel: () -> Unit
) : FrameLayout(context) {

    private var chatPt = initialChatPoint.clamped()
    private var inputPt = initialInputPoint.clamped()
    private var activeTarget = 0 // 0 = none, 1 = chatPt, 2 = inputPt

    private val canvasView = TargetCanvasView(context)

    init {
        addView(
            canvasView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )

        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#E613182B"))
                setStroke(dp(1), Color.parseColor("#FF8B5CF6"))
            }
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }

        val info = TextView(context).apply {
            text = "1 — ЧАТ  •  2 — ПОЛЕ"
            setTextColor(Color.parseColor("#FFF4F7FF"))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        topBar.addView(info)

        topBar.addView(makeBtn("ТЕСТ", "#FF1C2340", "#FF22D3EE") {
            onTest(chatPt, inputPt)
        })
        topBar.addView(makeBtn("ОТМЕНА", "#FF3B1424", "#FFF43F5E") {
            onCancel()
        })
        topBar.addView(makeBtn("ГОТОВО", "#FF14E0A3", "#FF05201A") {
            onSave(chatPt, inputPt)
        })

        addView(
            topBar,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP).apply {
                setMargins(dp(12), dp(36), dp(12), 0)
            }
        )
    }

    private fun makeBtn(label: String, bgHex: String, textHex: String, onClick: () -> Unit): Button {
        return Button(context).apply {
            text = label
            isAllCaps = false
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(textHex))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(8).toFloat()
                setColor(Color.parseColor(bgHex))
            }
            setPadding(dp(10), dp(4), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(36)
            ).apply { marginStart = dp(6) }
            setOnClickListener { onClick() }
        }
    }

    private inner class TargetCanvasView(ctx: Context) : View(ctx) {

        private val scrimPaint = Paint().apply { color = Color.parseColor("#44060A18") }
        private val zoneFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1822D3EE") }
        private val zoneStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1).toFloat()
            color = Color.parseColor("#8822D3EE")
            pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
        }
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#99A78BFA")
            strokeWidth = dp(2).toFloat()
            pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
        }
        private val fill1 = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#CC0E7490") }
        private val stroke1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(3).toFloat()
            color = Color.parseColor("#FF22D3EE")
        }
        private val fill2 = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#CC6D28D9") }
        private val stroke2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(3).toFloat()
            color = Color.parseColor("#FFA78BFA")
        }
        private val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = dp(16).toFloat()
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = dp(10).toFloat()
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            canvas.drawRect(0f, 0f, w, h, scrimPaint)

            // Subtle reference of detection zone where Point 1 normally lives
            val zl = detectionZone.left * w
            val zt = detectionZone.top * h
            val zr = detectionZone.right * w
            val zb = detectionZone.bottom * h
            canvas.drawRoundRect(zl, zt, zr, zb, dp(8).toFloat(), dp(8).toFloat(), zoneFill)
            canvas.drawRoundRect(zl, zt, zr, zb, dp(8).toFloat(), dp(8).toFloat(), zoneStroke)

            val x1 = chatPt.x * w
            val y1 = chatPt.y * h
            val x2 = inputPt.x * w
            val y2 = inputPt.y * h

            canvas.drawLine(x1, y1, x2, y2, linePaint)

            val r = dp(28).toFloat()
            // Point 1
            canvas.drawCircle(x1, y1, r, fill1)
            canvas.drawCircle(x1, y1, r, stroke1)
            canvas.drawText("1", x1, y1 + dp(2).toFloat(), numPaint)
            canvas.drawText("ЧАТ", x1, y1 + dp(15).toFloat(), labelPaint)

            // Point 2
            canvas.drawCircle(x2, y2, r, fill2)
            canvas.drawCircle(x2, y2, r, stroke2)
            canvas.drawText("2", x2, y2 + dp(2).toFloat(), numPaint)
            canvas.drawText("ПОЛЕ", x2, y2 + dp(15).toFloat(), labelPaint)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val w = width.toFloat().coerceAtLeast(1f)
            val h = height.toFloat().coerceAtLeast(1f)
            val hitRadius = dp(48).toFloat()

            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    val d1 = hypot(event.x - chatPt.x * w, event.y - chatPt.y * h)
                    val d2 = hypot(event.x - inputPt.x * w, event.y - inputPt.y * h)
                    activeTarget = when {
                        d1 <= hitRadius && d1 <= d2 -> 1
                        d2 <= hitRadius -> 2
                        else -> 0
                    }
                    return activeTarget != 0
                }
                MotionEvent.ACTION_MOVE -> {
                    val norm = NormalizedPoint(event.x / w, event.y / h).clamped()
                    if (activeTarget == 1) {
                        chatPt = norm
                        invalidate()
                        return true
                    } else if (activeTarget == 2) {
                        inputPt = norm
                        invalidate()
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    activeTarget = 0
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics
    ).toInt()
}
