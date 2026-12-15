package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import java.io.Closeable
import kotlin.math.ceil
import kotlin.math.floor

data class LayoutInferenceTransform(
    val sourceWidth: Int,
    val sourceHeight: Int,
    val inferenceWidth: Int,
    val inferenceHeight: Int
) {
    init {
        require(sourceWidth > 0 && sourceHeight > 0)
        require(inferenceWidth > 0 && inferenceHeight > 0)
    }

    fun sourceToInference(bounds: PixelBounds): PixelBounds {
        require(bounds.right <= sourceWidth && bounds.bottom <= sourceHeight)
        return mapBounds(bounds, sourceWidth, sourceHeight, inferenceWidth, inferenceHeight)
    }

    fun inferenceToSource(bounds: PixelBounds): PixelBounds {
        require(bounds.right <= inferenceWidth && bounds.bottom <= inferenceHeight)
        return mapBounds(bounds, inferenceWidth, inferenceHeight, sourceWidth, sourceHeight)
    }

    fun normalizedInferenceToSource(bounds: NormalizedBounds): PixelBounds {
        requireNormalized(bounds)
        val inferenceBounds = PixelBounds(
            left = floor(bounds.left * inferenceWidth).toInt().coerceIn(0, inferenceWidth - 1),
            top = floor(bounds.top * inferenceHeight).toInt().coerceIn(0, inferenceHeight - 1),
            right = ceil(bounds.right * inferenceWidth).toInt().coerceIn(1, inferenceWidth),
            bottom = ceil(bounds.bottom * inferenceHeight).toInt().coerceIn(1, inferenceHeight)
        )
        return inferenceToSource(inferenceBounds)
    }

    private fun mapBounds(
        bounds: PixelBounds,
        fromWidth: Int,
        fromHeight: Int,
        toWidth: Int,
        toHeight: Int
    ): PixelBounds {
        val left = floor(bounds.left.toDouble() * toWidth / fromWidth)
            .toInt().coerceIn(0, toWidth - 1)
        val top = floor(bounds.top.toDouble() * toHeight / fromHeight)
            .toInt().coerceIn(0, toHeight - 1)
        val right = ceil(bounds.right.toDouble() * toWidth / fromWidth)
            .toInt().coerceIn(left + 1, toWidth)
        val bottom = ceil(bounds.bottom.toDouble() * toHeight / fromHeight)
            .toInt().coerceIn(top + 1, toHeight)
        return PixelBounds(left, top, right, bottom)
    }

    private fun requireNormalized(bounds: NormalizedBounds) {
        require(bounds.left.isFinite() && bounds.top.isFinite())
        require(bounds.right.isFinite() && bounds.bottom.isFinite())
        require(bounds.left >= 0.0 && bounds.top >= 0.0)
        require(bounds.right <= 1.0 && bounds.bottom <= 1.0)
        require(bounds.left < bounds.right && bounds.top < bounds.bottom)
    }
}

/**
 * Owns only a scaled bitmap created for inference. If no scaling was needed,
 * [bitmap] aliases the caller-owned source and [close] deliberately leaves it intact.
 */
class LayoutInferenceArtifact private constructor(
    val bitmap: Bitmap,
    val transform: LayoutInferenceTransform,
    private val ownsBitmap: Boolean
) : Closeable {
    val maxImageEdge: Int = maxOf(bitmap.width, bitmap.height)

    override fun close() {
        if (ownsBitmap && !bitmap.isRecycled) bitmap.recycle()
    }

    companion object {
        fun create(source: Bitmap, maxImageEdge: Int): LayoutInferenceArtifact {
            require(!source.isRecycled) { "Source bitmap is recycled" }
            require(maxImageEdge > 0) { "maxImageEdge must be positive" }
            val sourceWidth = source.width
            val sourceHeight = source.height
            val longest = maxOf(sourceWidth, sourceHeight)
            val target = if (longest <= maxImageEdge) {
                source
            } else {
                val scale = maxImageEdge.toDouble() / longest.toDouble()
                val targetWidth = (sourceWidth * scale).toInt().coerceAtLeast(1)
                val targetHeight = (sourceHeight * scale).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
            }
            return LayoutInferenceArtifact(
                bitmap = target,
                transform = LayoutInferenceTransform(
                    sourceWidth = sourceWidth,
                    sourceHeight = sourceHeight,
                    inferenceWidth = target.width,
                    inferenceHeight = target.height
                ),
                ownsBitmap = target !== source
            )
        }
    }
}
