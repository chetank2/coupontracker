package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import java.io.Closeable
import kotlin.math.ceil
import kotlin.math.floor

data class LayoutInferenceTransform(
    val sourceWidth: Int,
    val sourceHeight: Int,
    val inferenceWidth: Int,
    val inferenceHeight: Int,
    val content: PixelBounds = PixelBounds(0, 0, inferenceWidth, inferenceHeight)
) {
    init {
        require(sourceWidth > 0 && sourceHeight > 0)
        require(content.right <= inferenceWidth && content.bottom <= inferenceHeight)
    }

    fun sourceToInference(bounds: PixelBounds): PixelBounds {
        require(bounds.right <= sourceWidth && bounds.bottom <= sourceHeight)
        return mapBounds(bounds, sourceWidth, sourceHeight, content.width, content.height)
            .translate(content.left, content.top)
    }

    fun inferenceToSource(bounds: PixelBounds): PixelBounds {
        require(content.contains(bounds))
        return mapBounds(bounds.translate(-content.left, -content.top),
            content.width, content.height, sourceWidth, sourceHeight)
    }

    fun normalizedInferenceToSource(bounds: NormalizedBounds): PixelBounds {
        requireNormalized(bounds)
        val inferenceBounds = PixelBounds(
            left = floor(bounds.left * content.width).toInt().coerceIn(0, content.width - 1),
            top = floor(bounds.top * content.height).toInt().coerceIn(0, content.height - 1),
            right = ceil(bounds.right * content.width).toInt().coerceIn(1, content.width),
            bottom = ceil(bounds.bottom * content.height).toInt().coerceIn(1, content.height)
        )
        return mapBounds(inferenceBounds, content.width, content.height, sourceWidth, sourceHeight)
    }

    private fun PixelBounds.translate(x: Int, y: Int) =
        PixelBounds(left + x, top + y, right + x, bottom + y)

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
    private val ownsBitmap: Boolean,
    internal val markers: RoughLayoutEdgeMarkers? = null
) : Closeable {
    val maxImageEdge: Int = maxOf(bitmap.width, bitmap.height)

    override fun close() {
        if (ownsBitmap && !bitmap.isRecycled) bitmap.recycle()
    }

    companion object {
        internal fun framed(
            source: Bitmap,
            frame: Bitmap,
            content: PixelBounds,
            markers: RoughLayoutEdgeMarkers
        ) = LayoutInferenceArtifact(
            frame, LayoutInferenceTransform(source.width, source.height, frame.width, frame.height, content),
            ownsBitmap = true, markers = markers
        )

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
