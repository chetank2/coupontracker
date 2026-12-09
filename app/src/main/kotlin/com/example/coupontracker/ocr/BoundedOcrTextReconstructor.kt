package com.example.coupontracker.ocr

import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.max

data class BoundedOcrLine(
    val text: String,
    val bounds: Rect,
    val spanIndexes: List<Int>
)

/** Reconstructs reading lines from bounded OCR tokens without changing exact text. */
object BoundedOcrTextReconstructor {
    fun reconstruct(spans: List<OcrTextSpan>): String =
        rows(spans).joinToString("\n") { it.readingText() }

    fun lines(spans: List<OcrTextSpan>): List<BoundedOcrLine> =
        rows(spans).map { sorted ->
            BoundedOcrLine(
                text = sorted.readingText(),
                bounds = Rect(
                    sorted.minOf { it.value.boundingBox.left },
                    sorted.minOf { it.value.boundingBox.top },
                    sorted.maxOf { it.value.boundingBox.right },
                    sorted.maxOf { it.value.boundingBox.bottom }
                ),
                spanIndexes = sorted.map { it.index }
            )
        }

    private fun rows(spans: List<OcrTextSpan>): List<List<IndexedValue<OcrTextSpan>>> {
        val valid = spans.withIndex().filter { (_, span) ->
            span.text.isNotBlank() &&
                span.boundingBox.right > span.boundingBox.left &&
                span.boundingBox.bottom > span.boundingBox.top
        }
        val rows = mutableListOf<MutableList<IndexedValue<OcrTextSpan>>>()
        valid.sortedWith(
            compareBy<IndexedValue<OcrTextSpan>> { it.value.boundingBox.top }
                .thenBy { it.value.boundingBox.left }
        ).forEach { indexed ->
            val box = indexed.value.boundingBox
            val centerY = (box.top + box.bottom) / 2
            val row = rows.lastOrNull { existing ->
                val existingTop = existing.minOf { it.value.boundingBox.top }
                val existingBottom = existing.maxOf { it.value.boundingBox.bottom }
                val existingCenterY = (existingTop + existingBottom) / 2
                val tolerance = max(box.bottom - box.top, existingBottom - existingTop).coerceAtLeast(1)
                abs(centerY - existingCenterY) <= tolerance * LINE_CENTER_TOLERANCE
            }
            if (row == null) rows += mutableListOf(indexed) else row += indexed
        }
        return rows.map { members -> members.sortedBy { it.value.boundingBox.left } }
    }

    private fun List<IndexedValue<OcrTextSpan>>.readingText(): String =
        joinToString(" ") { it.value.text.trim() }

    private const val LINE_CENTER_TOLERANCE = 0.65
}
