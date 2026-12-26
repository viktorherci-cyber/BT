package com.example.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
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
import com.example.data.NormalizedRect
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Full-screen interactive on-screen zone selector overlay.
 * Renders a dimmed scrim with a crisp transparent cutout over the live app (Google, Chrome,
 * Grand Mobile, etc.), allowing the user to move the rectangle by dragging its center or
 * resize it smoothly using 4 large corner handles.
 */
@SuppressLint("ViewConstructor")
class ZoneSelectorOverlayView(
    context: Context,
    initialZone: NormalizedRect,
    private val onSave: (NormalizedRect) -> Unit,
    private val onCancel: () -> Unit
) : FrameLayout(context) {

    private var currentZone: NormalizedRect = initialZone.clamped()
    private val canvasView = ZoneCanvasView(context)
    private val coordsLabel = TextView(context)

    init {
        addView(canvasView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(buildControlBar(), LayoutParams(
            LayoutParams.MATCH_PARENT,
            LayoutParams.WRAP_CONTENT,
            Gravity.TOP
        ).apply {
            topMargin = dp(42)
            marginStart = dp(14)
            marginEnd = dp(14)
        })
        updateCoordsLabel()
    }

    private fun buildControlBar(): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#F0151A22"))
                setStroke(dp(2), Color.parseColor("#FF38BDF8"))
            }
            setPadding(dp(14), dp(12), dp(14), dp(12))

            // Title + live coordinates
            val topRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            topRow.addView(TextView(context).apply {
                text = "ВЫБОР ЗОНЫ НА ЭКРАНЕ"
                setTextColor(Color.parseColor("#FF38BDF8"))
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            coordsLabel.apply {
                setTextColor(Color.parseColor("#FFFBBF24"))
                textSize = 11f
                typeface = Typeface.MONOSPACE
            }
            topRow.addView(coordsLabel)
            addView(topRow)

            addView(TextView(context).apply {
                text = "Тяните внутри рамки или за угловые маркеры"
                setTextColor(Color.parseColor("#FFB4C0D0"))
                textSize = 11f
                setPadding(0, dp(2), 0, dp(8))
            })

            // Quick presets
            val presetsRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            presetsRow.addView(presetChip("Весь экран") {
                setZone(NormalizedRect(0.02f, 0.14f, 0.96f, 0.82f))
            }, weightedLp(marginEndDp = 6))
            presetsRow.addView(presetChip("Низ слева") {
                setZone(NormalizedRect(0.03f, 0.56f, 0.58f, 0.30f))
            }, weightedLp(marginEndDp = 6))
            presetsRow.addView(presetChip("Центр") {
                setZone(NormalizedRect(0.08f, 0.30f, 0.84f, 0.36f))
            }, weightedLp())
            addView(presetsRow)

            // Action buttons
            val actionRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(10), 0, 0)
            }
            actionRow.addView(actionButton("ОТМЕНА", "#FF27303F", "#FFF3F6FA") {
                onCancel()
            }, weightedLp(marginEndDp = 8, heightDp = 44))
            actionRow.addView(actionButton("СОХРАНИТЬ", "#FF10B981", "#FF061A12") {
                onSave(currentZone.clamped())
            }, weightedLp(heightDp = 44))
            addView(actionRow)
        }
    }

    private fun presetChip(label: String, onClick: () -> Unit): Button {
        return actionButton(label, "#FF1D2430", "#FFB4C0D0", onClick = onClick)
    }

    private fun actionButton(
        label: String,
        bgHex: String,
        fgHex: String,
        onClick: () -> Unit
    ): Button {
        return Button(context).apply {
            text = label
            isAllCaps = false
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(fgHex))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor(bgHex))
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            setPadding(dp(6), dp(2), dp(6), dp(2))
            minimumHeight = dp(38)
            setOnClickListener { onClick() }
        }
    }

    private fun weightedLp(marginEndDp: Int = 0, heightDp: Int = 38): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(0, dp(heightDp), 1f).apply {
            marginEnd = dp(marginEndDp)
        }
    }

    private fun setZone(zone: NormalizedRect) {
        currentZone = zone.clamped()
        updateCoordsLabel()
        canvasView.invalidate()
    }

    private fun updateCoordsLabel() {
        val x = (currentZone.left * 100).roundToInt()
        val y = (currentZone.top * 100).roundToInt()
        val w = (currentZone.width * 100).roundToInt()
        val h = (currentZone.height * 100).roundToInt()
        coordsLabel.text = "X:$x% Y:$y% • ${w}×${h}%"
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics
    ).toInt()

    private enum class DragMode {
        NONE, MOVE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT
    }

    private inner class ZoneCanvasView(context: Context) : View(context) {

        private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#990A0D12")
            style = Paint.Style.FILL
        }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FF38BDF8")
            style = Paint.Style.STROKE
            strokeWidth = dp(3).toFloat()
        }
        private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#88F59E0B")
            style = Paint.Style.STROKE
            strokeWidth = dp(1).toFloat()
            pathEffect = DashPathEffect(floatArrayOf(dp(8).toFloat(), dp(6).toFloat()), 0f)
        }
        private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFF59E0B")
            style = Paint.Style.FILL
        }
        private val handleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FF0E1117")
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
        }
        private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CC0F2B3B")
            style = Paint.Style.FILL
        }
        private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFE0F2FE")
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics)
            typeface = Typeface.DEFAULT_BOLD
        }

        private val scrimPath = Path().apply { fillType = Path.FillType.EVEN_ODD }
        private val rectF = RectF()
        private var dragMode = DragMode.NONE
        private var startX = 0f
        private var startY = 0f
        private var startZone = currentZone

        private val handleRadius = dp(13).toFloat()
        private val hitRadius = dp(34).toFloat()
        private val minSize = 0.12f

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            rectF.set(
                currentZone.left * w,
                currentZone.top * h,
                currentZone.right * w,
                currentZone.bottom * h
            )

            // Dim outside with clear cutout inside selected tracking area
            scrimPath.reset()
            scrimPath.addRect(0f, 0f, w, h, Path.Direction.CW)
            scrimPath.addRoundRect(rectF, dp(12).toFloat(), dp(12).toFloat(), Path.Direction.CW)
            canvas.drawPath(scrimPath, scrimPaint)

            // Inner subtle crosshair grid so framing text is easy
            val thirdW = rectF.width() / 3f
            val halfH = rectF.height() / 2f
            canvas.drawLine(rectF.left + thirdW, rectF.top, rectF.left + thirdW, rectF.bottom, dashPaint)
            canvas.drawLine(rectF.right - thirdW, rectF.top, rectF.right - thirdW, rectF.bottom, dashPaint)
            canvas.drawLine(rectF.left, rectF.top + halfH, rectF.right, rectF.top + halfH, dashPaint)

            // Outer sharp cyan frame
            canvas.drawRoundRect(rectF, dp(12).toFloat(), dp(12).toFloat(), borderPaint)

            // Tag label inside top-left of box
            val tag = "ЗОНА ЛОВЛИ РЕПОРТОВ"
            val tw = labelTextPaint.measureText(tag)
            val tagRect = RectF(
                rectF.left + dp(8),
                rectF.top + dp(8),
                rectF.left + tw + dp(20),
                rectF.top + dp(30)
            )
            if (rectF.height() > dp(42) && rectF.width() > tw + dp(28)) {
                canvas.drawRoundRect(tagRect, dp(6).toFloat(), dp(6).toFloat(), labelBgPaint)
                canvas.drawText(tag, tagRect.left + dp(6), tagRect.top + dp(15), labelTextPaint)
            }

            // 4 large corner resize handles
            val corners = arrayOf(
                rectF.left to rectF.top,
                rectF.right to rectF.top,
                rectF.left to rectF.bottom,
                rectF.right to rectF.bottom
            )
            for ((cx, cy) in corners) {
                canvas.drawCircle(cx, cy, handleRadius, handlePaint)
                canvas.drawCircle(cx, cy, handleRadius, handleStrokePaint)
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val w = width.toFloat().coerceAtLeast(1f)
            val h = height.toFloat().coerceAtLeast(1f)

            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    rectF.set(
                        currentZone.left * w,
                        currentZone.top * h,
                        currentZone.right * w,
                        currentZone.bottom * h
                    )
                    dragMode = when {
                        hypot(event.x - rectF.left, event.y - rectF.top) <= hitRadius -> DragMode.TOP_LEFT
                        hypot(event.x - rectF.right, event.y - rectF.top) <= hitRadius -> DragMode.TOP_RIGHT
                        hypot(event.x - rectF.left, event.y - rectF.bottom) <= hitRadius -> DragMode.BOTTOM_LEFT
                        hypot(event.x - rectF.right, event.y - rectF.bottom) <= hitRadius -> DragMode.BOTTOM_RIGHT
                        rectF.contains(event.x, event.y) -> DragMode.MOVE
                        else -> DragMode.NONE
                    }
                    startX = event.x
                    startY = event.y
                    startZone = currentZone
                    return dragMode != DragMode.NONE
                }

                MotionEvent.ACTION_MOVE -> {
                    if (dragMode == DragMode.NONE) return false
                    val dx = (event.x - startX) / w
                    val dy = (event.y - startY) / h

                    val updated = when (dragMode) {
                        DragMode.MOVE -> {
                            val newL = (startZone.left + dx).coerceIn(0f, 1f - startZone.width)
                            val newT = (startZone.top + dy).coerceIn(0f, 1f - startZone.height)
                            startZone.copy(left = newL, top = newT)
                        }
                        DragMode.TOP_LEFT -> {
                            val newL = (startZone.left + dx).coerceIn(0f, startZone.right - minSize)
                            val newT = (startZone.top + dy).coerceIn(0f, startZone.bottom - minSize)
                            NormalizedRect(newL, newT, startZone.right - newL, startZone.bottom - newT)
                        }
                        DragMode.TOP_RIGHT -> {
                            val newR = (startZone.right + dx).coerceIn(startZone.left + minSize, 1f)
                            val newT = (startZone.top + dy).coerceIn(0f, startZone.bottom - minSize)
                            NormalizedRect(startZone.left, newT, newR - startZone.left, startZone.bottom - newT)
                        }
                        DragMode.BOTTOM_LEFT -> {
                            val newL = (startZone.left + dx).coerceIn(0f, startZone.right - minSize)
                            val newB = (startZone.bottom + dy).coerceIn(startZone.top + minSize, 1f)
                            NormalizedRect(newL, startZone.top, startZone.right - newL, newB - startZone.top)
                        }
                        DragMode.BOTTOM_RIGHT -> {
                            val newR = (startZone.right + dx).coerceIn(startZone.left + minSize, 1f)
                            val newB = (startZone.bottom + dy).coerceIn(startZone.top + minSize, 1f)
                            NormalizedRect(startZone.left, startZone.top, newR - startZone.left, newB - startZone.top)
                        }
                        DragMode.NONE -> startZone
                    }
                    setZone(updated)
                    return true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragMode = DragMode.NONE
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }
}
