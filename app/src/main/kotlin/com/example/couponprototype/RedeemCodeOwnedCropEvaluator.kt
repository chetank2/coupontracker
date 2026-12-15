package com.example.couponprototype

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import org.json.JSONArray
import org.json.JSONObject

internal class RedeemCodeOwnedCropEvaluator(private val context: Context) {
    internal fun observe(ocr: CropOcr, band: Bitmap, bounds: Rect): List<RedeemCodeProbeObservation> {
        val prepared = RedeemCodeProbeVariant.entries.associateWith { prepare(band, it) }
        return try {
            buildList {
                MLKIT_VARIANTS.forEach { variant ->
                    val image = prepared.getValue(variant)
                    val read = ocr.probeMlKit(image.bitmap)
                    add(observation(CropOcr.MLKIT_ID, variant, null, read, image, bounds))
                }
                RedeemCodeProbeVariant.entries.forEach { variant ->
                    RedeemCodeProbePageMode.entries.forEach { pageMode ->
                        val image = prepared.getValue(variant)
                        val read = ocr.probeTesseract(
                            image.bitmap, pageMode, RedeemCodeOcrProbe.TOKEN_WHITELIST
                        )
                        add(observation(CropOcr.TESSERACT_ID, variant, pageMode, read, image, bounds))
                    }
                }
            }
        } finally {
            prepared.values.forEach { if (!it.bitmap.isRecycled) it.bitmap.recycle() }
        }
    }

    private fun observation(
        engine: String,
        variant: RedeemCodeProbeVariant,
        pageMode: RedeemCodeProbePageMode?,
        read: RedeemCodeProbeRawRead,
        image: Prepared,
        bounds: Rect
    ): RedeemCodeProbeObservation {
        val parsedToken = RedeemCodeOcrProbe.parseToken(read.text)
        val capture = RedeemCodeOcrProbe.captureSymbols(
            read, image.bitmap.width, image.bitmap.height, bounds, parsedToken
        )
        return RedeemCodeProbeObservation(
            engine, variant, pageMode, read.text, parsedToken, image.parameters, Rect(bounds),
            read.elapsedMs, capture.symbols, capture.status, capture.issues
        )
    }

    private data class Prepared(val bitmap: Bitmap, val parameters: JSONObject)

    private fun prepare(source: Bitmap, variant: RedeemCodeProbeVariant): Prepared {
        val pixels = IntArray(source.width * source.height)
        source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        val luminance = IntArray(pixels.size) { index -> luminance(pixels[index]) }
        val histogram = RedeemCodeOcrProbe.histogram(luminance)
        val parameters = JSONObject().put("algorithm", variant.name)
        val transformed = when (variant) {
            RedeemCodeProbeVariant.ORIGINAL -> pixels
            RedeemCodeProbeVariant.GRAYSCALE -> IntArray(pixels.size) { gray(luminance[it]) }
            RedeemCodeProbeVariant.CONTRAST_STRETCH -> {
                val low = RedeemCodeOcrProbe.percentile(histogram, pixels.size, 5)
                val high = RedeemCodeOcrProbe.percentile(histogram, pixels.size, 95)
                parameters.put("luminance_p5", low).put("luminance_p95", high)
                IntArray(pixels.size) { index ->
                    gray(if (high <= low) luminance[index] else
                        ((luminance[index] - low) * 255 / (high - low)).coerceIn(0, 255))
                }
            }
            RedeemCodeProbeVariant.OTSU_BINARY -> {
                val threshold = RedeemCodeOcrProbe.otsuThreshold(histogram, pixels.size)
                parameters.put("otsu_threshold", threshold)
                IntArray(pixels.size) { gray(if (luminance[it] > threshold) 255 else 0) }
            }
        }
        val base = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        base.setPixels(transformed, 0, source.width, 0, 0, source.width, source.height)
        val longest = maxOf(source.width, source.height)
        val targetLongest = minOf(MAX_LONGEST_EDGE, longest * MAX_SCALE)
        val targetWidth = maxOf(1, source.width * targetLongest / longest)
        val targetHeight = maxOf(1, source.height * targetLongest / longest)
        val scaled = if (targetWidth == source.width && targetHeight == source.height) base else {
            Bitmap.createScaledBitmap(base, targetWidth, targetHeight, true).also { base.recycle() }
        }
        parameters.put("source_width", source.width).put("source_height", source.height)
            .put("output_width", targetWidth).put("output_height", targetHeight)
            .put("max_scale", MAX_SCALE).put("max_longest_edge", MAX_LONGEST_EDGE)
        return Prepared(scaled, parameters)
    }

    private fun luminance(color: Int): Int =
        (Color.red(color) * 77 + Color.green(color) * 150 + Color.blue(color) * 29) shr 8

    private fun gray(value: Int): Int = Color.rgb(value, value, value)

    private fun Rect.offsetBy(parent: Rect): Rect = Rect(
        left + parent.left, top + parent.top, right + parent.left, bottom + parent.top
    )

    private companion object {
        const val MAX_SCALE = 6
        const val MAX_LONGEST_EDGE = 1900
        val MLKIT_VARIANTS = listOf(
            RedeemCodeProbeVariant.ORIGINAL,
            RedeemCodeProbeVariant.GRAYSCALE,
            RedeemCodeProbeVariant.CONTRAST_STRETCH
        )
    }
}
