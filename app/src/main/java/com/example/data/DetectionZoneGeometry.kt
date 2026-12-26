package com.example.data

import kotlin.math.abs

data class ClampResult(
    val rect: NormalizedRect,
    val wasRepositioned: Boolean
)

/**
 * Pure geometry helper guaranteeing that floating panels NEVER overlap the
 * configured report detection zone. Shared between the in-app layout editor,
 * Test Mode simulator, and real WindowManager overlay dragging.
 */
object DetectionZoneGeometry {

    private const val GAP = 0.015f

    fun clampOutsideZone(
        candidate: NormalizedRect,
        zone: NormalizedRect
    ): ClampResult {
        val safeW = candidate.width.coerceIn(0.14f, 0.85f)
        val safeH = candidate.height.coerceIn(0.06f, 0.65f)
        val bounded = NormalizedRect(
            left = candidate.left.coerceIn(0f, 1f - safeW),
            top = candidate.top.coerceIn(0f, 1f - safeH),
            width = safeW,
            height = safeH
        )

        if (!bounded.intersects(zone, padding = 0.004f)) {
            return ClampResult(bounded, wasRepositioned = false)
        }

        val options = mutableListOf<NormalizedRect>()

        // Option 1: Above zone
        val aboveTop = zone.top - GAP - bounded.height
        if (aboveTop >= 0f) {
            options += bounded.copy(top = aboveTop)
        }

        // Option 2: Below zone
        val belowTop = zone.bottom + GAP
        if (belowTop + bounded.height <= 1f) {
            options += bounded.copy(top = belowTop)
        }

        // Option 3: Left of zone
        val leftX = zone.left - GAP - bounded.width
        if (leftX >= 0f) {
            options += bounded.copy(left = leftX)
        }

        // Option 4: Right of zone
        val rightX = zone.right + GAP
        if (rightX + bounded.width <= 1f) {
            options += bounded.copy(left = rightX)
        }

        if (options.isNotEmpty()) {
            val best = options.minByOrNull { opt ->
                val dx = opt.left - bounded.left
                val dy = opt.top - bounded.top
                dx * dx + dy * dy
            } ?: options.first()
            return ClampResult(best, wasRepositioned = true)
        }

        // Fallback if the panel is larger than any single free band:
        // shrink gently and place in the roomiest side around the zone.
        val spaceTop = zone.top - GAP
        val spaceBottom = 1f - zone.bottom - GAP
        val spaceLeft = zone.left - GAP
        val spaceRight = 1f - zone.right - GAP

        val maxBand = maxOf(spaceTop, spaceBottom, spaceLeft, spaceRight)
        val fallback = when (maxBand) {
            spaceTop -> NormalizedRect(
                left = bounded.left,
                top = 0f,
                width = bounded.width,
                height = spaceTop.coerceAtLeast(0.06f)
            )
            spaceBottom -> NormalizedRect(
                left = bounded.left,
                top = (zone.bottom + GAP).coerceAtMost(0.94f),
                width = bounded.width,
                height = spaceBottom.coerceAtLeast(0.06f)
            )
            spaceRight -> NormalizedRect(
                left = (zone.right + GAP).coerceAtMost(0.86f),
                top = bounded.top,
                width = spaceRight.coerceAtLeast(0.14f),
                height = bounded.height
            )
            else -> NormalizedRect(
                left = 0f,
                top = bounded.top,
                width = spaceLeft.coerceAtLeast(0.14f),
                height = bounded.height
            )
        }
        return ClampResult(fallback, wasRepositioned = true)
    }

    /**
     * Integer pixel overload for WindowManager overlays.
     */
    fun clampPixelsOutsideZone(
        x: Int,
        y: Int,
        panelWidth: Int,
        panelHeight: Int,
        screenWidth: Int,
        screenHeight: Int,
        zone: NormalizedRect
    ): Triple<Int, Int, Boolean> {
        if (screenWidth <= 0 || screenHeight <= 0) return Triple(x, y, false)
        val candidate = NormalizedRect(
            left = x.toFloat() / screenWidth,
            top = y.toFloat() / screenHeight,
            width = (panelWidth.toFloat() / screenWidth).coerceIn(0.14f, 0.85f),
            height = (panelHeight.toFloat() / screenHeight).coerceIn(0.06f, 0.65f)
        )
        val clamped = clampOutsideZone(candidate, zone)
        val newX = (clamped.rect.left * screenWidth).toInt().coerceIn(0, (screenWidth - panelWidth).coerceAtLeast(0))
        val newY = (clamped.rect.top * screenHeight).toInt().coerceIn(0, (screenHeight - panelHeight).coerceAtLeast(0))
        val moved = clamped.wasRepositioned || abs(newX - x) > 1 || abs(newY - y) > 1
        return Triple(newX, newY, moved)
    }

    fun overlaps(panel: NormalizedRect, zone: NormalizedRect): Boolean {
        return panel.intersects(zone, padding = 0.004f)
    }
}
