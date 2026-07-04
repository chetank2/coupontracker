package com.example.coupontracker.extraction.ownership

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.example.coupontracker.ocr.OcrTextSpan
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class VisualOwnershipDetector {
    fun detectForegroundSurface(source: Bitmap, spans: List<OcrTextSpan>): OwnershipProof? {
        if (source.width <= 0 || source.height <= 0) return null
        val step = max(
            OwnershipGeometryConfig.SURFACE_GRID_MIN_STEP,
            min(source.width, source.height) / OwnershipGeometryConfig.SURFACE_GRID_DIVISOR
        )
        val gridWidth = (source.width + step - 1) / step
        val gridHeight = (source.height + step - 1) / step
        val candidates = mutableListOf<OwnershipProof>()
        for (mode in SurfaceMode.entries) {
            val foreground = BooleanArray(gridWidth * gridHeight)
            for (gy in 0 until gridHeight) {
                for (gx in 0 until gridWidth) {
                    val x = min(source.width - 1, gx * step + step / 2)
                    val y = min(source.height - 1, gy * step + step / 2)
                    foreground[gy * gridWidth + gx] = mode.matches(source.getPixel(x, y))
                }
            }

            val visited = BooleanArray(foreground.size)
            for (gy in 0 until gridHeight) {
                for (gx in 0 until gridWidth) {
                    val index = gy * gridWidth + gx
                    if (!foreground[index] || visited[index]) continue
                    val rect = floodFillComponent(gx, gy, gridWidth, gridHeight, foreground, visited, step, source)
                    buildProof(source, spans, rect, mode)?.let(candidates::add)
                }
            }
        }
        return candidates.maxByOrNull { it.confidence }
    }

    private fun floodFillComponent(
        startX: Int,
        startY: Int,
        gridWidth: Int,
        gridHeight: Int,
        bright: BooleanArray,
        visited: BooleanArray,
        step: Int,
        source: Bitmap
    ): Rect {
        val queue = ArrayDeque<Pair<Int, Int>>()
        queue.add(startX to startY)
        visited[startY * gridWidth + startX] = true
        var minX = startX
        var maxX = startX
        var minY = startY
        var maxY = startY
        while (!queue.isEmpty()) {
            val (x, y) = queue.removeFirst()
            minX = min(minX, x)
            maxX = max(maxX, x)
            minY = min(minY, y)
            maxY = max(maxY, y)
            for ((nx, ny) in neighbors(x, y)) {
                if (nx !in 0 until gridWidth || ny !in 0 until gridHeight) continue
                val index = ny * gridWidth + nx
                if (!bright[index] || visited[index]) continue
                visited[index] = true
                queue.add(nx to ny)
            }
        }
        return Rect(
            (minX * step).coerceIn(0, source.width - 1),
            (minY * step).coerceIn(0, source.height - 1),
            ((maxX + 1) * step).coerceIn(1, source.width),
            ((maxY + 1) * step).coerceIn(1, source.height)
        )
    }

    private fun neighbors(x: Int, y: Int): List<Pair<Int, Int>> {
        return listOf(
            x - 1 to y,
            x + 1 to y,
            x to y - 1,
            x to y + 1
        )
    }

    private fun buildProof(
        source: Bitmap,
        spans: List<OcrTextSpan>,
        rect: Rect,
        mode: SurfaceMode
    ): OwnershipProof? {
        if (rect.width() <= 0 || rect.height() <= 0) return null
        val widthRatio = rect.width().toFloat() / source.width.toFloat()
        val heightRatio = rect.height().toFloat() / source.height.toFloat()
        val areaRatio = widthRatio * heightRatio
        if (widthRatio !in OwnershipGeometryConfig.MIN_WIDTH_RATIO..OwnershipGeometryConfig.MAX_WIDTH_RATIO) return null
        if (heightRatio !in OwnershipGeometryConfig.MIN_HEIGHT_RATIO..OwnershipGeometryConfig.MAX_HEIGHT_RATIO) return null
        if (areaRatio !in OwnershipGeometryConfig.MIN_AREA_RATIO..OwnershipGeometryConfig.MAX_AREA_RATIO) return null

        val centerX = (rect.left + rect.right).toFloat() / 2f / source.width.toFloat()
        val centerY = (rect.top + rect.bottom).toFloat() / 2f / source.height.toFloat()
        val bottomSheet = isBottomSheetSurface(rect, source, widthRatio, heightRatio)
        if (!bottomSheet && (centerX !in OwnershipGeometryConfig.CENTER_X_RANGE ||
                centerY !in OwnershipGeometryConfig.CENTER_Y_RANGE)
        ) {
            return null
        }

        val containedSpans = spans.count { rect.contains(centerX(it.boundingBox), centerY(it.boundingBox)) }
        if (containedSpans < OwnershipGeometryConfig.MIN_CONTAINED_TEXT_SPANS) return null

        val centerScore = 1f - (abs(centerX - 0.5f) + abs(centerY - 0.5f)).coerceAtMost(1f)
        val textScore = (containedSpans / 6f).coerceAtMost(1f)
        val areaScore = (areaRatio / OwnershipGeometryConfig.TARGET_AREA_RATIO).coerceAtMost(1f)
        val confidence = (0.45f + centerScore * 0.2f + textScore * 0.25f + areaScore * 0.1f)
            .coerceIn(
                CouponOwnershipConfig.MIN_PROOF_CONFIDENCE,
                CouponOwnershipConfig.HIGH_CONFIDENCE_BOUND
            )
        return OwnershipProof(
            source = CouponOwnershipSignal.DETECTOR_REGION,
            groupType = CouponGroupType.MODAL,
            bounds = rect,
            confidence = confidence,
            reason = buildString {
                append(mode.reason)
                if (bottomSheet) append("_bottom_sheet")
                append("_with_owned_text")
            },
            containedSpanCount = containedSpans
        )
    }

    private fun isBottomSheetSurface(
        rect: Rect,
        source: Bitmap,
        widthRatio: Float,
        heightRatio: Float
    ): Boolean {
        val topRatio = rect.top.toFloat() / source.height.toFloat()
        val bottomRatio = rect.bottom.toFloat() / source.height.toFloat()
        return widthRatio >= 0.5f &&
            heightRatio >= OwnershipGeometryConfig.MIN_HEIGHT_RATIO &&
            topRatio >= 0.42f &&
            bottomRatio >= 0.9f
    }

    private fun centerX(rect: Rect): Int = (rect.left + rect.right) / 2
    private fun centerY(rect: Rect): Int = (rect.top + rect.bottom) / 2
}

private enum class SurfaceMode(val reason: String) {
    BRIGHT_NEUTRAL("bright_foreground_surface"),
    DARK_NEUTRAL("dark_foreground_surface"),
    COLORED_CARD("colored_foreground_surface");

    fun matches(pixel: Int): Boolean {
        val red = Color.red(pixel)
        val green = Color.green(pixel)
        val blue = Color.blue(pixel)
        val maxChannel = max(red, max(green, blue))
        val minChannel = min(red, min(green, blue))
        val luminance = (0.299f * red + 0.587f * green + 0.114f * blue)
        val saturation = if (maxChannel == 0) 0f else (maxChannel - minChannel).toFloat() / maxChannel.toFloat()
        return when (this) {
            BRIGHT_NEUTRAL -> luminance >= OwnershipGeometryConfig.MIN_SURFACE_LUMINANCE &&
                saturation <= OwnershipGeometryConfig.MAX_SURFACE_SATURATION
            DARK_NEUTRAL -> luminance in 24f..92f && saturation <= 0.35f
            COLORED_CARD -> luminance in 70f..230f && saturation >= 0.32f
        }
    }
}
